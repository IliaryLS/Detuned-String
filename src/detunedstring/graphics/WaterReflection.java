package detunedstring.graphics;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.geom.Geometry;
import arc.math.geom.Rect;
import arc.struct.FloatSeq;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Crawlc;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.environment.StaticWall;
import mindustry.world.draw.DrawTurret;

import static mindustry.Vars.*;

/** Water follows local waves. Ice uses an undistorted image and keeps its own cast shadow. */
final class WaterReflection extends Shader {
    // Eight sprite-lighting keys. Cross-fade the two adjacent keys while
    // the hull itself continues to turn freely, as in Drawf.spinSprite.
    private static final float[] lightKeys = {1f, .7071f, 0f, -.7071f, -1f, -.7071f, 0f, .7071f};
    private static final int sunKey = Math.round(Mathf.angle(-Sunlight.sx, -Sunlight.sy) / 45f);

    private static int shade(int i, float t) {
        float level = Mathf.lerp(lightKeys[i & 7], lightKeys[(i + 1) & 7], t);
        return 127 + Math.round(127f * level);
    }

    private static final Blending unshadow = new Blending(Gl.dstColor, Gl.oneMinusSrcAlpha, Gl.zero, Gl.one);
    private static final int bank = 0, lift = 1, silhouette = 2, mirror = 3, exhaust = 4;
    private boolean water, ice;
    private final Seq<Unit> images = new Seq<>();
    private final Seq<ShadowLayer> layers = new Seq<>();
    private final Seq<WaterRipple> waves = new Seq<>();
    private final FloatSeq gains = new FloatSeq();
    private final TextureRegion stencil, circle;
    private TextureRegion sprite, cellSprite;
    private final Color cellTint = new Color();
    private Color iceOutline = Pal.darkerMetal;
    private int pass;
    private final WaterProjection surface;
    private final WaterWaves field;
    private final WaterLight light = new WaterLight();
    private final Sunlight sun;
    private final Rect bounds = new Rect();
    private final float[] quad = new float[24];
    private Team viewer;

    WaterReflection(WaterProjection surface, WaterWaves field, Sunlight sun) {
        super(tree.get("shaders/detuned-string-reflection.vert").readString(),
            tree.get("shaders/detuned-string-reflection.frag").readString().replace("// WAVE_FIELD", WaterWaves.common()));
        this.field = field;
        this.sun = sun;
        this.surface = surface;
        // Generated floor edges use the same alpha stencil regardless of their colour.
        stencil = Core.atlas.find("edge-stencil", "stone-edge");
        circle = Core.atlas.find("circle");
    }

    void clear() {
        light.clear();
        clearImages();
    }

    private void clearImages() {
        images.clear();
        for (var layer : layers) layer.members.clear();
        waves.clear();
        gains.clear();
        viewer = null;
    }

    // The sorted draw callbacks run after this frame's pulses have advanced.
    void disturb(WaterRipple wave, float gain) {
        waves.add(wave);
        gains.add(gain);
    }

    boolean replaces(Tile tile) {
        return surface.water(tile.x, tile.y);
    }

    // A dead aircraft remains drawable until UnitComp.update destroys it.
    // isFlying() turns false before touchdown. Keep reflecting the actual
    // airframe through that interval, never a snapshot of its last pose.
    void falling(Unit u) {
        if (!u.dead || !u.isAdded() || !u.type.flying || u.type.naval || !u.type.createWreck
            || u.isGrounded() || u.health <= -u.maxHealth * u.type.wreckHealthMultiplier) return;
        add(u);
    }

    void add(Unit u) {
        if (u.type.region == null || !u.type.region.found()) return;
        if (water || ice) images.add(u);
        if ((!water && sun.companion <= 0f) || (!u.isFlying() && u.type.shadowElevation <= 0f)) return;
        // Match UnitType.draw. Queue one correction per native layer after all of that
        // layer's stock shadows, but before its units, weapons and cell lights.
        boolean airborne = u.elevation > 0.5f || (u.type.flying && u.dead);
        float z = Math.min(Layer.darkness, (airborne ? u.type.flyingLayer : u.type.groundLayer) - 1f);
        ShadowLayer target = null;
        for (var layer : layers) if (layer.z == z) {
            target = layer;
            break;
        }
        if (target == null) {
            target = new ShadowLayer(z);
            layers.add(target);
        }
        if (target.members.isEmpty()) {
            float prev = Draw.z();
            Draw.draw(z + 0.015f, target);
            Draw.z(prev);
        }
        target.members.add(u);
    }

    void schedule(Team team, boolean water, boolean ice) {
        this.water = water;
        this.ice = ice;
        clearImages();
        light.begin(water || ice);
        viewer = team;
        float z = Draw.z();
        // Every reflected image belongs to the surface, below ships and wrecks.
        // Only stock shadow compensation follows its caster's drawing layer.
        if (water || ice) Draw.draw(Layer.debris - 0.72f, this::drawBanks);
        Draw.draw(Layer.debris - 0.70f, () -> drawImages(images, false));
        Draw.z(z);
    }

    @Override public void apply() {
        field.uniforms(this);
        if (pass != lift) light.uniforms(this);
        setUniformf("u_time", Time.time);
        setUniformf("u_motion", renderer.animateWater ? 1f : 0f);
        setUniformi("u_pass", pass);
        setUniformf("u_companion", sun.companion);
        float x = UnitType.shadowTX, y = UnitType.shadowTY;
        setUniformf("u_delta", x - y * sun.primary.x, y - y * sun.primary.y,
            x - y * sun.secondary.x, y - y * sun.secondary.y);
        stencil.texture.bind(1);
        Gl.activeTexture(Gl.texture0);
        setUniformi("u_stencil", 1);
        setUniformf("u_edge", stencil.u, stencil.v, (stencil.u2 - stencil.u) / 3f, (stencil.v2 - stencil.v) / 3f);
        setUniformf("u_tileScale", 1f / tilesize);
        if (pass == bank) {
            setUniformf("u_outline", iceOutline.r, iceOutline.g, iceOutline.b);
        } else if (sprite != null) {
            // The cell may live on another atlas page or use a cropped canvas.
            if (cellSprite != null) {
                cellSprite.texture.bind(4);
                Gl.activeTexture(Gl.texture0);
                setUniformi("u_lamp", 4);
                setUniformf("u_cellTint", cellTint);
                setUniformf("u_cellRect", cellSprite.u, cellSprite.v, cellSprite.u2 - cellSprite.u, cellSprite.v2 - cellSprite.v);
                float scale = sprite.scl() / cellSprite.scl();
                setUniformf("u_cellScale", scale * sprite.width / cellSprite.width, scale * sprite.height / cellSprite.height,
                    0.5f / cellSprite.width, 0.5f / cellSprite.height);
            } else {
                setUniformf("u_cellTint", 0f, 0f, 0f, 0f);
            }
            setUniformf("u_pixels", (float)sprite.width, (float)sprite.height);
            setUniformf("u_icon", sprite.u, sprite.v, sprite.u2 - sprite.u, sprite.v2 - sprite.v);
            setUniformf("u_invSize", 1f / (sprite.width * sprite.scl()), 1f / (sprite.height * sprite.scl()));
        }
    }

    // Replace just the water pixels of the stock shadow. No global sprite or palette changes.
    private final class ShadowLayer implements Runnable {
        final float z;
        final Seq<Unit> members = new Seq<>();

        ShadowLayer(float z) {
            this.z = z;
        }

        @Override public void run() {
            drawImages(members, true);
        }
    }

    private void drawImages(Seq<Unit> units, boolean restoreShadow) {
        if (units.isEmpty()) return;
        Blending original = Draw.getBlend();
        Draw.shader(this);
        try {
            Draw.blend(restoreShadow ? unshadow : Blending.normal);
            if (water || restoreShadow) {
                if (!restoreShadow && circle.found()) {
                    pass = exhaust;
                    sprite = circle;
                    for (Unit u : units) if (!u.type.engines.isEmpty()) project(u);
                    Draw.flush();
                }
                pass = restoreShadow ? lift : silhouette;
                for (Unit u : units) project(u);
                Draw.flush();
            }
            if (ice && !restoreShadow) {
                pass = mirror;
                for (Unit u : units) project(u);
                Draw.flush();
            }
        } finally {
            Draw.shader();
            sprite = cellSprite = null;
            Draw.blend(original);
            original.apply();
            Draw.reset();
            units.clear();
        }
    }

    private void project(Unit u) {
        var type = u.type;
        boolean stock = u.isFlying() || type.shadowElevation > 0f;
        if (pass == lift && !stock) return;
        float alpha = stock ? u.shadowAlpha : 1f;
        if (alpha <= 0f) return;
        float elevation = Mathf.clamp(u.elevation, type.shadowElevation, 1f) * type.shadowElevationScl * (1f - u.drownTime);
        // Only the stock shadow follows the light. Both surfaces share the same
        // vertical offset, even across a water/ice boundary. A ship sits
        // lower in the surface than an airborne unit of the same size.
        boolean frozen = pass == mirror, undo = pass == lift;
        float drop = ((type.naval ? 0.32f : 0.47f) * u.hitSize + 9f * u.elevation) * (1f - u.drownTime);
        float x = undo ? u.x + UnitType.shadowTX * elevation : u.x;
        float y = undo ? u.y + UnitType.shadowTY * elevation : u.y - drop;
        if (pass == exhaust) {
            engines(u, x, y, alpha);
            return;
        }
        // Undo the assembled shadow with its original mask. Never sample weapon regions.
        TextureRegion r = undo ? type.shadowRegion : type.region;
        if (r == null || !r.found()) return;
        float w = r.width * r.scl(), h = r.height * r.scl();
        if (w <= 0f || h <= 0f) return;
        float c = Mathf.cosDeg(u.rotation - 90f), s = Mathf.sinDeg(u.rotation - 90f);
        float turn = u.rotation / 45f;
        int index = Mathf.floor(turn);
        float t = turn - index;
        int fore = shade(index - sunKey, t);
        int side = shade(index - sunKey - 2, t);
        int cos = 127 + Math.round(c * 127f), sin = 127 + Math.round(s * 127f);
        // Boosting ground units also report isFlying(). Only aircraft reflect a cell.
        boolean aircraft = type.flying && !type.naval;
        TextureRegion lamp = !undo && aircraft && type.drawCell
            && !(u instanceof Crawlc) ? type.cellRegion : null;
        if (lamp != null && (!lamp.found() || lamp.width <= 0 || lamp.height <= 0 || lamp.scl() <= 0f)) lamp = null;

        // A cell can extend beyond the hull. Expand the tile search, keeping
        // the original body coordinates for rotation and wave displacement.
        // Keep body opacity independent of the size of the cell canvas.
        float bodyRy = (Math.abs(s) * w + Math.abs(c) * h) / 2f;
        float width = lamp == null ? w : Math.max(w, lamp.width * lamp.scl());
        float height = lamp == null ? h : Math.max(h, lamp.height * lamp.scl());
        // Allow space for both components of the normal and stretched lights.
        float pad = !frozen && !undo && (field.active() || !waves.isEmpty()) ? 5f : 0f;
        boolean split = undo && sun.companion > 0f;
        if (split) pad = 2f + 4f * elevation;
        float rx = (Math.abs(c) * width + Math.abs(s) * height) / 2f + Math.max(2f, pad);
        float ry = (Math.abs(s) * width + Math.abs(c) * height) / 2f + pad;
        int left = World.toTile(x - rx), right = World.toTile(x + rx);
        int bottom = World.toTile(y - ry), top = World.toTile(y + ry);
        boolean prepared = false;
        for (int j = bottom; j <= top; j++) for (int i = left; i <= right; i++) {
            boolean wet = water && !frozen && surface.water(i, j);
            if (split && !wet) {
                Tile tile = world.tile(i, j);
                if (tile == null || !tile.floor().canShadow ||
                    (state.rules.fog && !fogControl.isVisibleTile(viewer, i, j))) continue;
            } else if (frozen ? !surface.ice(i, j) : !wet) continue;
            if (!prepared) {
                material(r, lamp, u);
                prepared = true;
            }
            int n = frozen || undo ? 1 : density(i, j), shore = split && !wet ? 0 : shore(i, j, frozen);
            // The lift pass has no hull lighting. Use RG for height and coast coverage.
            int red = undo ? Math.round(Mathf.clamp(elevation / 4f) * 255f) : fore;
            int green = undo ? (wet ? 255 : 0) : side;
            float gloss = undo ? Pal.shadow.a : !frozen ? 0.49f :
                world.tile(i, j).floor() == Blocks.iceSnow ? 0.38f : 0.54f;
            for (int cell = 0; cell < n * n; cell++) {
                grid(i, j, n, cell, cos, sin, shore);
                for (int q = 0; q < quad.length; q += 6) {
                    float dx = quad[q] - x, dy = quad[q + 1] - y;
                    // The reflecting plane reverses altitude, not map Y. Translate
                    // the footprint without changing its bearing or aspect ratio.
                    float fade = undo ? 1f : Mathf.clamp(0.87f + 0.24f * dy / bodyRy);
                    quad[q + 2] = Color.toFloatBits(red, green, aircraft ? 255 : 0, (int)(255f * gloss * fade * alpha));
                    quad[q + 3] = 0.5f + (dx * c + dy * s) / w;
                    quad[q + 4] = 0.5f + (dx * s - dy * c) / h;
                }
                Draw.vert(r.texture, quad, 0, quad.length);
            }
        }
    }

    // UnitEngine.draw uses Fill.circle twice per nozzle. The centre engine,
    // when present, is already included in type.engines by UnitType.init().
    private void engines(Unit u, float x, float y, float alpha) {
        UnitType type = u.type;
        float scale = type.useEngineElevation ? u.elevation : 1f;
        if (scale <= 0.0001f) return;
        float angle = u.rotation - 90f, c = Mathf.cosDeg(angle), s = Mathf.sinDeg(angle);
        Color outer = type.engineColor == null ? u.team.color : type.engineColor;
        for (var e : type.engines) {
            float radius = (e.radius + Mathf.absin(Time.time, 2f, e.radius / 4f)) * scale;
            float px = x + c * e.x - s * e.y, py = y + s * e.x + c * e.y;
            flame(px, py, radius, e.color == null ? outer : e.color, alpha);
            flame(px - Mathf.cosDeg(angle + e.rotation) * radius / 4f,
                py - Mathf.sinDeg(angle + e.rotation) * radius / 4f,
                radius / 2f, type.engineColorInner, alpha);
        }
    }

    private void flame(float x, float y, float radius, Color color, float alpha) {
        if (radius < 0.02f || color == null || color.a <= 0f) return;
        float extent = radius + (field.active() || !waves.isEmpty() ? 5f : 0.5f);
        int left = World.toTile(x - extent), right = World.toTile(x + extent);
        int bottom = World.toTile(y - extent), top = World.toTile(y + extent);
        // Pass the diameter in 8.8 fixed point through the unused rotation
        // channels. All sizes and colours share a single circle texture batch.
        int diameter = Math.min(65535, Math.round(radius * 512f));
        float tint = Color.toFloatBits(color.r, color.g, color.b, color.a * 0.66f * alpha);
        for (int j = bottom; j <= top; j++) for (int i = left; i <= right; i++) {
            if (!surface.water(i, j)) continue;
            int n = density(i, j), shore = shore(i, j, false);
            for (int cell = 0; cell < n * n; cell++) {
                grid(i, j, n, cell, diameter >> 8, diameter & 255, shore);
                for (int q = 0; q < quad.length; q += 6) {
                    quad[q + 2] = tint;
                    quad[q + 3] = quad[q] - x;
                    quad[q + 4] = quad[q + 1] - y;
                }
                Draw.vert(circle.texture, quad, 0, quad.length);
            }
        }
    }

    // Save the tint before flushing. UnitType.cellColor returns a temporary colour.
    private void material(TextureRegion body, TextureRegion lamp, Unit u) {
        int tint = lamp == null ? 0 : u.type.cellColor(u).rgba();
        if (sprite == body && cellSprite == lamp && (lamp == null || cellTint.rgba() == tint)) return;
        Draw.flush();
        sprite = body;
        cellSprite = lamp;
        if (lamp != null) cellTint.rgba8888(tint);
    }

    // Floor.drawNonLayer blends the eight surrounding land edges onto the water
    // tile. Follow the actual floors, so two different water types never make a seam.
    private int shore(int x, int y, boolean frozen) {
        int mask = 0;
        for (int i = 0; i < Geometry.d8.length; i++) {
            var offset = Geometry.d8[i];
            Tile t = world.tile(x + offset.x, y + offset.y);
            if (t == null) continue;
            // A continuous hull must not fade to zero along an ice/water boundary.
            if (pass == mirror || pass == silhouette) {
                if (!SurfaceEffects.ice(t) && !SurfaceEffects.water(t)) mask |= 1 << i;
            } else if (!(frozen ? SurfaceEffects.ice(t) : SurfaceEffects.water(t))) mask |= 1 << i;
        }
        return mask;
    }

    private int density(int x, int y) {
        for (int i = 0; i < waves.size; i++) if (waves.get(i).covers(x, y)) return WaterRipple.density;
        return 1;
    }

    // Calm tiles cost one quad. Subdivide only near active impacts. Arc reserves
    // the low alpha bit, so encode zero slope at 126 and step by two.
    private void grid(int x, int y, int n, int cell, int red, int green, int blue) {
        float step = (float)tilesize / n;
        float left = (x - 0.5f) * tilesize + (cell % n) * step;
        float bottom = (y - 0.5f) * tilesize + (cell / n) * step;
        for (int k = 0; k < 4; k++) {
            float px = k < 2 ? left : left + step;
            float py = k == 1 || k == 2 ? bottom + step : bottom;
            float slope = 0f;
            if (n > 1) for (int i = 0; i < waves.size; i++) {
                slope += waves.get(i).slope(px, py) * gains.get(i);
            }
            quad[k * 6] = px;
            quad[k * 6 + 1] = py;
            quad[k * 6 + 5] = Color.toFloatBits(red, green, blue, 126 + 2 * Math.round(63f * Mathf.clamp(slope * 10f, -1f, 1f)));
        }
    }

    private void drawBanks() {
        pass = bank;
        Core.camera.bounds(bounds);
        int left = Math.max(0, World.toTile(bounds.x)), bottom = Math.max(0, World.toTile(bounds.y));
        int right = Math.min(world.width(), World.toTile(bounds.x + bounds.width) + 3);
        int top = Math.min(world.height(), World.toTile(bounds.y + bounds.height) + 3);
        Draw.shader(this);
        try {
            for (int y = bottom; y < top; y++) for (int x = left; x < right; x++) {
                Tile tile = world.tile(x, y);
                var block = tile.block();
                if (!block.solid || (tile.build == null && !(block instanceof StaticWall))) continue;
                // An exposed side may face sand and still reach water around a diagonal corner.
                // Test water at the destination, not at the foot of the wall.
                boolean south = open(x, y - 1), west = open(x - 1, y);
                if (!south && !west) continue;
                int height = Sunlight.height(tile, viewer);
                if (height == 0) continue;
                // Turret icons include guns. Only the fixed base can meet the waterline.
                TextureRegion r = block.fullIcon;
                if (block instanceof Turret turret && turret.drawer instanceof DrawTurret draw) r = draw.base;
                else if (block.variants > 0 && block.variantRegions != null) {
                    r = block.variantRegions[Mathf.randomSeed(tile.pos(), 0, block.variants - 1)];
                }
                if (r == null || !r.found()) continue;
                if (south) edge(tile, r, height, false);
                if (west) edge(tile, r, height, true);
            }
        } finally {
            Draw.shader();
        }
    }

    private boolean open(int x, int y) {
        Tile t = world.tile(x, y);
        return t != null && (!state.rules.fog || fogControl.isVisibleTile(viewer, x, y)) && !t.solid();
    }

    private void edge(Tile tile, TextureRegion r, int height, boolean west) {
        var block = tile.block();
        int size = block.size;
        int rot = tile.build != null && block.rotate && block.rotateDraw ? tile.build.rotation & 3 : 0;
        float ox = tile.build == null ? 0 : tile.x - tile.build.x / tilesize + (size - 1) * 0.5f;
        float oy = tile.build == null ? 0 : tile.y - tile.build.y / tilesize + (size - 1) * 0.5f;
        for (int i = 0; i < rot; i++) {
            float prev = ox;
            ox = oy;
            oy = size - 1 - prev;
        }
        float du = (r.u2 - r.u) / size, dv = (r.v2 - r.v) / size;
        int spanU = Math.min(255, Math.round(du * 4080)), spanV = Math.min(255, Math.round(dv * 4080));
        // Each fragment traces back to exactly one half-open edge. Adjacent walls share the
        // same displaced boundary, even when the two faces belong to different sprites.
        // The near-vertical image can cross one column and at most two rows.
        int rows = height * 1.54f > 125f ? 2 : 1;
        for (int i = west ? 1 : 0; i <= 1; i++) for (int j = west ? 0 : 1; j <= rows; j++) {
            int x = tile.x - i, y = tile.y - j;
            boolean frozen = ice && surface.ice(x, y);
            if (!frozen && !(water && surface.water(x, y))) continue;
            if (j == 2 && !open(x, y + 1) && !open(x + 1, y + 1)) continue;
            if (frozen && !iceOutline.equals(block.outlineColor)) {
                Draw.flush();
                iceOutline = block.outlineColor;
            }
            int n = frozen ? 1 : density(x, y), shore = shore(x, y, frozen);
            int finish = !frozen ? 0 : world.tile(x, y).floor() == Blocks.iceSnow ? 16 : 8;
            for (int cell = 0; cell < n * n; cell++) {
                grid(x, y, n, cell, spanU, spanV, shore);
                for (int q = 0; q < quad.length; q += 6) {
                    int a = Math.round((quad[q] / tilesize - tile.x + 2.5f) * WaterRipple.density);
                    int b = Math.round((quad[q + 1] / tilesize - tile.y + 2.5f) * WaterRipple.density);
                    quad[q + 2] = Color.toFloatBits(a, b, finish + rot + (west ? 4 : 0), height);
                    quad[q + 3] = r.u + ox * du;
                    quad[q + 4] = r.v2 - oy * dv;
                }
                Draw.vert(r.texture, quad, 0, quad.length);
            }
        }
    }
}
