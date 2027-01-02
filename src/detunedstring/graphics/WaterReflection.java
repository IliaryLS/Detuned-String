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
import arc.math.geom.Point2;
import arc.math.geom.Rect;
import arc.struct.FloatSeq;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.environment.StaticWall;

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
    private static final int arms = 5, frozenArms = 6;
    private static final int frozenExhaust = 7;
    private final WaterUnderside underside = new WaterUnderside();
    private final WaterArmament weapons = new WaterArmament(underside);
    private final WaterIce iceSurface = new WaterIce();
    private boolean water, ice, iceRefract;
    private final Seq<Unit> images = new Seq<>();
    private final Seq<ShadowLayer> layers = new Seq<>();
    private final Seq<WaterRipple> waves = new Seq<>();
    private final FloatSeq gains = new FloatSeq();
    private final TextureRegion stencil, circle;
    private TextureRegion sprite, cellSprite, underShadow;
    private Building cover;
    private final Color cellTint = new Color();
    private Color iceOutline = Pal.darkerMetal;
    private int pass, waterReach;
    private final WaterProjection surface;
    private final WaterWaves field;
    private final WaterLight light;
    private final Sunlight sun;
    private final Rect bounds = new Rect();
    private final float[] quad = new float[24];
    private Team viewer;

    WaterReflection(WaterProjection surface, WaterWaves field, Sunlight sun, WaterLight light) {
        super(tree.get("shaders/detuned-string-reflection.vert").readString(),
            tree.get("shaders/detuned-string-reflection.frag").readString().replace("// WAVE_FIELD", WaterWaves.common()));
        this.field = field;
        this.light = light;
        this.sun = sun;
        this.surface = surface;
        // Generated floor edges use the same alpha stencil regardless of their colour.
        stencil = Core.atlas.find("edge-stencil", "stone-edge");
        circle = Core.atlas.find("circle");
    }

    @Override public void dispose() {
        weapons.clear();
        underside.dispose();
        iceSurface.dispose();
        super.dispose();
    }

    void clear() {
        weapons.clear();
        underside.clear();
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
        return receives(tile, false);
    }

    // The mirror is below buildings. Draw through the cutouts of the sprite
    // actually drawn on top, without opening the cell to wakes or impacts.
    private boolean receives(Tile tile, boolean frozen) {
        if (!(frozen ? SurfaceEffects.ice(tile) : SurfaceEffects.water(tile))) return false;
        if (tile.block() == Blocks.air || (tile.build != null && !WaterVisibility.buildings())) {
            return !state.rules.fog || fogControl.isVisibleTile(viewer, tile.x, tile.y);
        }
        return (tile.block().solid || tile.block() instanceof Wall) && Sunlight.shaped(tile)
            && Sunlight.height(tile, viewer) > 0 && Sunlight.profile(tile) != null;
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
        boolean reflected = (water || ice) && underside.body(u.type) != null;
        if (reflected) images.add(u);
        if (!u.isFlying() && u.type.shadowElevation <= 0f) return;
        if (!sun.binary() && !(water && reflected)) return;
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
        this.iceRefract = ice && Core.settings.getBool(WaterSettings.iceRefraction, false);
        underside.begin();
        if (ice) iceSurface.begin();
        clearImages();
        viewer = team;
        float z = Draw.z();
        // Every reflected image belongs to the surface, below ships and wrecks.
        // Only stock shadow compensation follows its caster's drawing layer.
        if (water || ice) {
            Draw.draw(Layer.debris - 0.72f, this::drawBanks);
            Draw.draw(Layer.debris - 0.70f, () -> drawImages(images, false));
        }
        Draw.z(z);
    }

    @Override public void apply() {
        field.uniforms(this);
        if (pass != lift) light.uniforms(this);
        setUniformf("u_time", Time.time);
        setUniformf("u_motion", renderer.animateWater ? 1f : 0f);
        setUniformi("u_pass", pass);
        setUniformf("u_shares", sun.shares);
        float x = UnitType.shadowTX, y = UnitType.shadowTY;
        setUniformf("u_delta", x - y * sun.castA.x, y - y * sun.castA.y,
            x - y * sun.castB.x, y - y * sun.castB.y);
        stencil.texture.bind(1);
        Gl.activeTexture(Gl.texture0);
        setUniformi("u_stencil", 1);
        setUniformf("u_edge", stencil.u, stencil.v, (stencil.u2 - stencil.u) / 3f, (stencil.v2 - stencil.v) / 3f);
        setUniformf("u_tileScale", 1f / tilesize);
        setUniformf("u_iceRefract", iceRefract ? 1f : 0f);
        if (pass == bank || pass == mirror || pass == frozenArms || pass == frozenExhaust) {
            // Bank uses units 2/3/6 for water waves and leaves unit 7 free; ice-only
            // passes leave unit 2 free while preserving unit 7 for underside shadows.
            iceSurface.uniforms(this, pass == bank ? 7 : 2);
        } else {
            setUniformf("u_iceGrid", 0f, 0f, 0f);
        }
        if (pass == lift || pass == bank) {
            // The lift and bank passes both reuse the
            // unused lamp sampler for this building's actual silhouette.
            if (cover == null) {
                setUniformf("u_cover", 0f, 0f, 0f, 0f);
            } else {
                var r = Sunlight.profile(cover.tile);
                r.texture.bind(4);
                Gl.activeTexture(Gl.texture0);
                setUniformi("u_lamp", 4);
                setUniformf("u_cellRect", r.u, r.v, r.u2 - r.u, r.v2 - r.v);
                setUniformf("u_cover", cover.x, cover.y, 1f / (cover.block.size * tilesize),
                    cover.block.rotate && cover.block.rotateDraw ? cover.rotation & 3 : 0);
            }
        }
        if (pass == arms || pass == frozenArms) {
            setUniformf("u_invSize", 1f / weapons.width, 1f / weapons.height);
        } else if (pass == bank) {
            setUniformf("u_outline", iceOutline.r, iceOutline.g, iceOutline.b);
        } else if (sprite != null) {
            // The cell may live on another atlas page or use a cropped canvas.
            if (pass != lift && cellSprite != null) {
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
            if (pass != lift && underShadow != null) {
                underShadow.texture.bind(7);
                Gl.activeTexture(Gl.texture0);
                setUniformi("u_undersideShadow", 7);
                setUniformf("u_undersideShadowRect", underShadow.u, underShadow.v,
                    underShadow.u2 - underShadow.u, underShadow.v2 - underShadow.v);
                float uScale = sprite.scl() / underShadow.scl();
                setUniformf("u_undersideShadowScale",
                    uScale * sprite.width / underShadow.width,
                    uScale * sprite.height / underShadow.height,
                    0.5f / underShadow.width,
                    0.5f / underShadow.height);
            } else {
                setUniformf("u_undersideShadowRect", 0f, 0f, 0f, 0f);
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
        Blending original = Draw.getBlend();
        boolean armed = !restoreShadow && weapons.begin(units, water, ice, viewer);
        if (units.isEmpty() && !armed) return;
        Draw.shader(this);
        try {
            Draw.blend(restoreShadow ? unshadow : Blending.normal);
            if (water || restoreShadow) {
                if (!restoreShadow && !armed) drawExhaust(units, false);
                if (armed) drawArms(false);
                pass = restoreShadow ? lift : silhouette;
                for (Unit u : units) project(u);
                Draw.flush();
            }
            if (ice && !restoreShadow) {
                if (!armed) drawExhaust(units, true);
                if (armed) drawArms(true);
                pass = mirror;
                for (Unit u : units) project(u);
                Draw.flush();
            }
        } finally {
            Draw.shader();
            sprite = cellSprite = underShadow = null;
            cover = null;
            Draw.blend(original);
            original.apply();
            Draw.reset();
            units.clear();
        }
    }

    private void drawExhaust(Seq<Unit> units, boolean frozen) {
        if (!circle.found()) return;
        pass = frozen ? frozenExhaust : exhaust;
        sprite = circle;
        cellSprite = underShadow = null;
        for (Unit u : units) if (!u.type.engines.isEmpty()) project(u);
        Draw.flush();
    }

    private void drawArms(boolean frozen) {
        pass = frozen ? frozenArms : arms;
        var tiles = weapons.tiles.iterator();
        while (tiles.hasNext) {
            int pos = tiles.next(), x = Point2.x(pos), y = Point2.y(pos);
            Tile t = world.tile(x, y);
            if (!receives(t, frozen)) continue;
            int n = frozen ? 1 : density(x, y), shore = shore(x, y, frozen);
            SurfaceEffects.IceSurface iceSpec = frozen ? SurfaceEffects.iceSurface(t) : null;
            float gloss = !frozen ? 0.49f : iceSpec != null ? iceSpec.gloss : SurfaceEffects.defaultIceGloss;
            float tint = Color.toFloatBits(1f, 1f, 1f, gloss);
            int iceSlot = frozen ? iceSurface.slot(t) : -1;
            for (int cell = 0; cell < n * n; cell++) {
                grid(x, y, n, cell, 0, 0, shore, iceSlot);
                for (int q = 0; q < quad.length; q += 6) {
                    quad[q + 2] = tint;
                    quad[q + 3] = (quad[q] - weapons.x0) / weapons.width;
                    quad[q + 4] = (quad[q + 1] - weapons.y0) / weapons.height;
                }
                Draw.vert(weapons.buffer.getTexture(), quad, 0, quad.length);
            }
        }
        Draw.flush();
    }

    private void project(Unit u) {
        var type = u.type;
        boolean stock = u.isFlying() || type.shadowElevation > 0f;
        if (pass == lift && !stock) return;
        float alpha = stock ? u.shadowAlpha : 1f;
        if (alpha <= 0f) return;
        float elevation = Mathf.clamp(u.elevation, type.shadowElevation, 1f) * type.shadowElevationScl * (1f - u.drownTime);
        boolean frozen = pass == mirror, undo = pass == lift;
        TextureRegion body = underside.body(type);
        float drop = WaterUnderside.drop(u);
        float x = undo ? u.x + UnitType.shadowTX * elevation : u.x;
        float y = undo ? u.y + UnitType.shadowTY * elevation : u.y - drop;
        if (pass == exhaust || pass == frozenExhaust) {
            engines(u, x, y, alpha);
            return;
        }
        // Undo the assembled shadow with its original mask. Never sample weapon regions.
        TextureRegion r = undo ? type.shadowRegion : body;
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
        boolean aircraft = WaterUnderside.aircraft(type);
        boolean dedicated = underside.dedicated(type);
        boolean layered = underside.layered(type);
        int finish = undo ? (aircraft ? 255 : 0) : (dedicated ? 128 : (aircraft ? 255 : 0));
        TextureRegion lamp = undo ? null : underside.cell(u);
        TextureRegion shadow = undo ? null : underside.shadow(type);

        // In compatible fallback, a wing light can extend beyond the hull.
        // Dedicated undersides keep cell lighting strictly inside hull cutouts.
        float bodyRy = (Math.abs(s) * w + Math.abs(c) * h) / 2f;
        float width = !layered || lamp == null ? w : Math.max(w, lamp.width * lamp.scl());
        float height = !layered || lamp == null ? h : Math.max(h, lamp.height * lamp.scl());
        // Allow space for both components of the normal and stretched lights,
        // plus optional crystal micro-refraction offset on ice.
        float pad = !frozen && !undo && (field.active() || !waves.isEmpty()) ? 5f
            : (frozen && iceRefract ? 1f : 0f);
        boolean split = undo && sun.binary();
        if (split) {
            float tx = UnitType.shadowTX, ty = UnitType.shadowTY;
            float dx = Math.max(Math.abs(tx - ty * sun.castA.x), Math.abs(tx - ty * sun.castB.x));
            float dy = Math.max(Math.abs(ty - ty * sun.castA.y), Math.abs(ty - ty * sun.castB.y));
            pad = 2f + Math.max(dx, dy) * elevation;
        }
        float rx = (Math.abs(c) * width + Math.abs(s) * height) / 2f + Math.max(2f, pad);
        float ry = (Math.abs(s) * width + Math.abs(c) * height) / 2f + pad;
        int left = World.toTile(x - rx), right = World.toTile(x + rx);
        int bottom = World.toTile(y - ry), top = World.toTile(y + ry);
        boolean prepared = false;
        for (int j = bottom; j <= top; j++) for (int i = left; i <= right; i++) {
            Tile tile = world.tile(i, j);
            boolean wet = water && !frozen && body != null && receives(tile, false);
            if (split && !wet) {
                if (tile == null || !tile.floor().canShadow ||
                    (state.rules.fog && !fogControl.isVisibleTile(viewer, i, j))) continue;
            } else if (frozen ? !receives(tile, true) : !wet) continue;
            if (undo) {
                Building roof = wet && WaterVisibility.buildings() ? tile.build : null;
                if (cover != roof) {
                    Draw.flush();
                    cover = roof;
                }
            }
            if (!prepared) {
                material(r, lamp, shadow, u);
                prepared = true;
            }
            int n = frozen || undo ? 1 : density(i, j), shore = split && !wet ? 0 : shore(i, j, frozen);
            // The lift pass has no hull lighting. Use RG for height and coast coverage.
            int red = undo ? Math.round(Mathf.clamp(elevation / 4f) * 255f) : fore;
            int green = undo ? (wet ? 255 : 0) : side;
            SurfaceEffects.IceSurface iceSpec = frozen ? SurfaceEffects.iceSurface(tile) : null;
            float gloss = undo ? Pal.shadow.a : !frozen ? 0.49f
                : iceSpec != null ? iceSpec.gloss : SurfaceEffects.defaultIceGloss;
            int iceSlot = frozen ? iceSurface.slot(tile) : -1;
            for (int cell = 0; cell < n * n; cell++) {
                grid(i, j, n, cell, cos, sin, shore, iceSlot);
                for (int q = 0; q < quad.length; q += 6) {
                    float dx = quad[q] - x, dy = quad[q + 1] - y;
                    // The reflecting plane reverses altitude, not map Y. Translate
                    // the footprint without changing its bearing or aspect ratio.
                    float fade = undo ? 1f : Mathf.clamp(0.87f + 0.24f * dy / bodyRy);
                    quad[q + 2] = Color.toFloatBits(red, green, finish, (int)(255f * gloss * fade * alpha));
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
        boolean frozen = pass == frozenExhaust;
        float extent = radius + (!frozen && (field.active() || !waves.isEmpty()) ? 5f : (frozen && iceRefract ? 1f : 0.5f));
        int left = World.toTile(x - extent), right = World.toTile(x + extent);
        int bottom = World.toTile(y - extent), top = World.toTile(y + extent);
        // Pass the diameter in 8.8 fixed point through the unused rotation
        // channels. All sizes and colours share a single circle texture batch.
        int diameter = Math.min(65535, Math.round(radius * 512f));
        float tint = Color.toFloatBits(color.r, color.g, color.b, color.a * 0.66f * alpha);
        for (int j = bottom; j <= top; j++) for (int i = left; i <= right; i++) {
            Tile tile = world.tile(i, j);
            if (!receives(tile, frozen)) continue;
            int n = frozen ? 1 : density(i, j), shore = shore(i, j, frozen);
            int iceSlot = frozen ? iceSurface.slot(tile) : -1;
            for (int cell = 0; cell < n * n; cell++) {
                grid(i, j, n, cell, diameter >> 8, diameter & 255, shore, iceSlot);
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
    private void material(TextureRegion body, TextureRegion lamp, TextureRegion shadow, Unit u) {
        int tint = lamp == null ? 0 : u.type.cellColor(u).rgba();
        if (sprite == body && cellSprite == lamp && underShadow == shadow
            && (lamp == null || cellTint.rgba() == tint)) return;
        Draw.flush();
        sprite = body;
        cellSprite = lamp;
        underShadow = shadow;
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
            if (pass != bank && pass != lift) {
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
    // On ice tiles (iceSlot >= 0), wave slope is unused; encode 2 * iceSlot instead.
    private void grid(int x, int y, int n, int cell, int red, int green, int blue, int iceSlot) {
        float step = (float)tilesize / n;
        float left = (x - 0.5f) * tilesize + (cell % n) * step;
        float bottom = (y - 0.5f) * tilesize + (cell / n) * step;
        for (int k = 0; k < 4; k++) {
            float px = k < 2 ? left : left + step;
            float py = k == 1 || k == 2 ? bottom + step : bottom;
            int alphaByte;
            if (iceSlot >= 0) {
                alphaByte = Math.min(254, iceSlot * 2);
            } else {
                float slope = 0f;
                if (n > 1) for (int i = 0; i < waves.size; i++) {
                    slope += waves.get(i).slope(px, py) * gains.get(i);
                }
                alphaByte = 126 + 2 * Math.round(63f * Mathf.clamp(slope * 10f, -1f, 1f));
            }
            quad[k * 6] = px;
            quad[k * 6 + 1] = py;
            quad[k * 6 + 5] = Color.toFloatBits(red, green, blue, alphaByte);
        }
    }

    private void drawBanks() {
        pass = bank;
        // Arc reserves the low alpha bit. Store twice the percentage so
        // every 5% slider step remains distinct, up to a quarter of a tile.
        waterReach = 2 * Mathf.clamp(Core.settings.getInt(
            WaterSettings.bankLength, WaterSettings.defaultBankLength), 0, 100);
        Core.camera.bounds(bounds);
        int left = Math.max(0, World.toTile(bounds.x)), bottom = Math.max(0, World.toTile(bounds.y));
        int right = Math.min(world.width(), World.toTile(bounds.x + bounds.width) + 3);
        int top = Math.min(world.height(), World.toTile(bounds.y + bounds.height) + 3);
        Draw.shader(this);
        try {
            for (int y = bottom; y < top; y++) for (int x = left; x < right; x++) {
                Tile tile = world.tile(x, y);
                var block = tile.block();
                if (!block.solid && !(block instanceof Wall)) continue;
                if (tile.build == null && !(block instanceof StaticWall)) continue;
                // Only the nearest tile of this building submits each receiver.
                // Interior tiles can expose water through a notch in the sprite.
                int size = block.size;
                int ox = tile.build == null ? 0 : tile.x - tile.build.tile.x + (size - 1) / 2;
                int oy = tile.build == null ? 0 : tile.y - tile.build.tile.y + (size - 1) / 2;
                boolean own = Sunlight.shaped(tile) && ((water && SurfaceEffects.water(tile)) || (ice && SurfaceEffects.ice(tile)));
                if (!own && ox != 0 && oy != 0) continue;
                if (Sunlight.height(tile, viewer) == 0) continue;
                TextureRegion r = Sunlight.profile(tile);
                if (r != null) bank(tile, r, ox, oy, own);
            }
        } finally {
            Draw.shader();
            cover = null;
        }
    }

    // A short reflection can cross one tile seam per axis. Stop at another solid
    // or an unseen cell, including when it cuts across a diagonal corner.
    private int blockers(Tile source, Tile receiver) {
        int x = receiver.x, y = receiver.y, mask = 0;
        Building other = source == receiver || !WaterVisibility.buildings() ? null : receiver.build;
        for (int k = 1; k < 4; k++) {
            int tx = x + (k & 1), ty = y + (k >> 1);
            Tile t = world.tile(tx, ty);
            if (t == null || (state.rules.fog && !fogControl.isVisibleTile(viewer, tx, ty))) {
                mask |= 1 << (k - 1);
            } else if (t.build != null && !WaterVisibility.buildings()) {
                continue;
            } else if ((t.solid() || t.block() instanceof Wall) && t != source && (source.build == null || source.build != t.build)) {
                // The same neighbour can cover a corner on both sides of
                // a tile seam. Trace its sprite from either receiver.
                if (source != receiver && other == null && Sunlight.shaped(t) && Sunlight.height(t, viewer) > 0 && Sunlight.profile(t) != null) {
                    other = t.build;
                }
                if (other == null || t.build != other) mask |= 1 << (k - 1);
            }
        }
        if (cover != other) {
            Draw.flush();
            cover = other;
        }
        return mask;
    }

    private void bank(Tile tile, TextureRegion r, int ox, int oy, boolean own) {
        var block = tile.block();
        int size = block.size;
        int rot = tile.build != null && block.rotate && block.rotateDraw ? tile.build.rotation & 3 : 0;
        int spanU = Math.min(255, Math.round((r.u2 - r.u) * 4096 / size));
        int spanV = Math.min(255, Math.round((r.v2 - r.v) * 4096 / size));
        for (int i = 0; i <= (ox == 0 ? 1 : 0); i++) for (int j = 0; j <= (oy == 0 ? 1 : 0); j++) {
            int x = tile.x - i, y = tile.y - j;
            boolean inside = i == 0 && j == 0;
            if (inside && !own) continue;
            Tile receiver = world.tile(x, y);
            boolean frozen = ice && receives(receiver, true);
            int reach = frozen || tile.build == null ? 2 * WaterSettings.defaultBankLength : waterReach;
            if (reach == 0 || (!frozen && !(water && receives(receiver, false)))) continue;
            if (frozen && !iceOutline.equals(block.outlineColor)) {
                Draw.flush();
                iceOutline = block.outlineColor;
            }
            int n = frozen ? 1 : density(x, y), shore = shore(x, y, frozen);
            SurfaceEffects.IceSurface iceSpec = frozen ? SurfaceEffects.iceSurface(receiver) : null;
            int finish = !frozen ? 0 : (iceSpec != null && iceSpec.gloss < 0.70f ? 8 : 4);
            // Low five bits: receiver origin in building coordinates, biased by
            // two. High bits: three possible occluders. B holds size and finish.
            int mask = blockers(tile, receiver);
            float data = Color.toFloatBits(ox - i + 2 + ((mask & 7) << 5), oy - j + 2 + ((mask >> 3) << 5),
                (size - 1) * 16 + finish + rot, reach);
            int iceSlot = frozen ? iceSurface.slot(receiver) : -1;
            for (int cell = 0; cell < n * n; cell++) {
                grid(x, y, n, cell, spanU, spanV, shore, iceSlot);
                for (int q = 0; q < quad.length; q += 6) {
                    quad[q + 2] = data;
                    quad[q + 3] = r.u;
                    quad[q + 4] = r.v2;
                }
                Draw.vert(r.texture, quad, 0, quad.length);
            }
        }
    }
}
