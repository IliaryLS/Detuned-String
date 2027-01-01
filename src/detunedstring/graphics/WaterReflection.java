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
import detunedstring.world.water.WaterSurface;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.environment.StaticWall;
import mindustry.world.draw.DrawTurret;

import static mindustry.Vars.*;

/** Stretch just the wet edge of a sprite. Both types of receiver use the same world-space wave. */
final class WaterReflection extends Shader {
    private static final Blending unshadow = new Blending(Gl.dstColor, Gl.one, Gl.zero, Gl.one);
    private static final int bank = 0, lift = 1, silhouette = 2;
    private final Seq<ShadowLayer> layers = new Seq<>();
    private final Seq<WaterRipple> waves = new Seq<>();
    private final FloatSeq gains = new FloatSeq();
    private final TextureRegion stencil;
    private TextureRegion sprite;
    private float landAlpha;
    private int pass;
    private final WaterProjection surface;
    private final Rect bounds = new Rect();
    private final float[] quad = new float[24];
    private Team viewer;
    private boolean sideShadows;

    WaterReflection(WaterProjection surface) {
        super(tree.get("shaders/detuned-string-reflection.vert"), tree.get("shaders/detuned-string-reflection.frag"));
        this.surface = surface;
        // Generated floor edges use the same alpha stencil regardless of their colour.
        stencil = Core.atlas.find("edge-stencil", "stone-edge");
    }

    void clear() {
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

    void add(Unit u) {
        if (u.type.shadowRegion == null || !u.type.shadowRegion.found()) return;
        // Match UnitType.draw. Queue one correction per native layer after all of that
        // layer's stock shadows, but before its units, weapons and cell lights.
        float z = Math.min(Layer.darkness, (u.elevation > 0.5f ? u.type.flyingLayer : u.type.groundLayer) - 1f);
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

    void schedule(Team team, boolean sideShadows) {
        this.sideShadows = sideShadows;
        clear();
        viewer = team;
        float z = Draw.z();
        Draw.draw(Layer.block - 0.94f, this::drawBanks);
        Draw.z(z);
    }

    @Override public void apply() {
        setUniformf("u_time", Time.time);
        setUniformf("u_motion", renderer.animateWater ? 1f : 0f);
        setUniformf("u_slope", Sunlight.sx / Sunlight.sy);
        setUniformi("u_pass", pass);
        if (pass != lift) {
            stencil.texture.bind(1);
            Gl.activeTexture(Gl.texture0);
            setUniformi("u_stencil", 1);
            setUniformf("u_edge", stencil.u, stencil.v, (stencil.u2 - stencil.u) / 3f, (stencil.v2 - stencil.v) / 3f);
            setUniformf("u_tileScale", 1f / tilesize);
        }
        if (pass == silhouette && sprite != null) {
            setUniformf("u_landAlpha", landAlpha);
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
            Blending original = Draw.getBlend();
            Draw.shader(WaterReflection.this);
            try {
                pass = lift;
                Draw.blend(unshadow);
                for (Unit u : members) project(u);
                Draw.flush();
                pass = silhouette;
                Draw.blend(Blending.normal);
                for (Unit u : members) project(u);
                Draw.flush();
            } finally {
                Draw.shader();
                sprite = null;
                Draw.blend(original);
                original.apply();
                Draw.reset();
                members.clear();
            }
        }
    }

    private void project(Unit u) {
        var type = u.type;
        boolean stock = u.isFlying() || type.shadowElevation > 0f;
        if (pass == lift && !stock) return;
        float alpha = stock ? u.shadowAlpha : 1f;
        if (alpha <= 0f) return;
        float elevation = Mathf.clamp(u.elevation, type.shadowElevation, 1f) * type.shadowElevationScl * (1f - u.drownTime);
        if (pass == silhouette && !u.isFlying()) {
            elevation = Math.max(elevation, sideShadows ? Sunlight.reach(u) : 0.11f * (1f - u.drownTime));
        }
        float x = u.x + UnitType.shadowTX * elevation, y = u.y + UnitType.shadowTY * elevation;
        TextureRegion r = type.shadowRegion;
        float w = r.width * r.scl(), h = r.height * r.scl();
        if (w <= 0f || h <= 0f) return;
        if (pass == lift) {
            // Recover the original water before bending the replacement silhouette.
            Draw.color(Color.white, Pal.shadow.a * alpha);
            surface.draw(r, x, y, w, h, u.rotation - 90f);
            return;
        }

        // Use the full shadow mask, including weapons. Colour is per unit even
        // when several types share a region. Leave two world units for refraction.
        Color outline = type.outlineColor;
        float tint = Color.toFloatBits(outline.r, outline.g, outline.b, alpha);
        float shade = stock ? Pal.shadow.a : sideShadows ? 0.28f * (1f - u.drownTime) : 0f;
        float c = Mathf.cosDeg(u.rotation - 90f), s = Mathf.sinDeg(u.rotation - 90f);
        int cos = 127 + Math.round(c * 127f), sin = 127 + Math.round(s * 127f);
        float rx = (Math.abs(c) * w + Math.abs(s) * h) / 2f + 2f;
        float ry = (Math.abs(s) * w + Math.abs(c) * h) / 2f;
        int left = World.toTile(x - rx), right = World.toTile(x + rx);
        int bottom = World.toTile(y - ry), top = World.toTile(y + ry);
        for (int j = bottom; j <= top; j++) for (int i = left; i <= right; i++) {
            if (!surface.water(i, j)) continue;
            if (sprite != r || landAlpha != shade) {
                Draw.flush();
                sprite = r;
                landAlpha = shade;
            }
            int n = density(i, j), shore = shore(i, j);
            for (int cell = 0; cell < n * n; cell++) {
                grid(i, j, n, cell, cos, sin, shore);
                for (int q = 0; q < quad.length; q += 6) {
                    float dx = quad[q] - x, dy = quad[q + 1] - y;
                    quad[q + 2] = tint;
                    quad[q + 3] = 0.5f + (dx * c + dy * s) / w;
                    quad[q + 4] = 0.5f + (dx * s - dy * c) / h;
                }
                Draw.vert(r.texture, quad, 0, quad.length);
            }
        }
    }

    // Floor.drawNonLayer blends the eight surrounding land edges onto the water
    // tile. Follow the actual floors, so two different water types never make a seam.
    private int shore(int x, int y) {
        int mask = 0;
        for (int i = 0; i < Geometry.d8.length; i++) {
            var offset = Geometry.d8[i];
            Tile t = world.tile(x + offset.x, y + offset.y);
            if (t != null && !WaterSurface.water(t)) mask |= 1 << i;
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
        int range = height <= 100 ? 1 : 2;
        for (int i = west ? 1 : 0; i <= range; i++) for (int j = west ? 0 : 1; j <= range; j++) {
            int x = tile.x - i, y = tile.y - j;
            if (!surface.water(x, y)) continue;
            if (i == 2 && !open(x + 1, y) && !open(x + 1, y + 1)) continue;
            if (j == 2 && !open(x, y + 1) && !open(x + 1, y + 1)) continue;
            int n = density(x, y), shore = shore(x, y);
            for (int cell = 0; cell < n * n; cell++) {
                grid(x, y, n, cell, spanU, spanV, shore);
                for (int q = 0; q < quad.length; q += 6) {
                    int a = Math.round((quad[q] / tilesize - tile.x + 2.5f) * WaterRipple.density);
                    int b = Math.round((quad[q + 1] / tilesize - tile.y + 2.5f) * WaterRipple.density);
                    quad[q + 2] = Color.toFloatBits(a, b, rot + (west ? 4 : 0), height);
                    quad[q + 3] = r.u + ox * du;
                    quad[q + 4] = r.v2 - oy * dv;
                }
                Draw.vert(r.texture, quad, 0, quad.length);
            }
        }
    }
}
