package detunedstring.graphics;

import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.math.Interp;
import arc.math.Mathf;
import mindustry.content.Fx;
import mindustry.gen.Unit;
import mindustry.graphics.Shaders;

import static mindustry.Vars.*;

/** Client-side snapshot. Only pieces survive contact with the water. */
final class WaterImpact implements WaterInteraction.Source {
    final float x, y, start, life, size;
    private final float angle, coastTime, driftX, driftY;
    private final int seed;
    private final TextureRegion hull, cell;
    private final Color team, tint = new Color();
    private final Piece[] pieces;

    private static final class Piece {
        final TextureRegion region;
        final float dx, dy, spin;
        float x, y, rotation, depth;

        Piece(TextureRegion region, float direction, float spin) {
            this.region = region;
            dx = Mathf.cosDeg(direction);
            dy = Mathf.sinDeg(direction);
            this.spin = spin;
        }
    }

    WaterImpact(Unit u, float start) {
        this.start = start;
        seed = u.id;
        x = u.x;
        y = u.y;
        boolean aircraft = !u.type.naval;
        size = Mathf.clamp(u.hitSize, 4f, 72f);
        life = aircraft ? 132f + size : 150f + size * 4.5f;
        hull = u.type.fullIcon;
        cell = u.type.drawCell && usable(u.type.cellRegion) ? u.type.cellRegion : null;
        team = cell == null ? Color.clear : u.team.color.cpy();
        angle = u.rotation - 90f;

        // UnitType.load reserves three slots even when the atlas has no wrecks.
        // Use a complete set, or cut the actual hull into bow, middle and stern.
        TextureRegion[] regions = u.type.wreckRegions;
        int count = 0;
        if (regions != null) for (var r : regions) if (usable(r)) count++;
        boolean nativeArt = count >= 2 && count == regions.length;
        pieces = new Piece[nativeArt ? count : 3];
        float bearing = angle + Mathf.randomSeed(seed, 0f, 360f);
        for (int i = 0; i < pieces.length; i++) {
            float dir = nativeArt ? bearing + 360f * i / count : angle + 90f * (1 - i);
            float spin = (i % 2 == 0 ? 1f : -1f) * (12f + i * 7f);
            pieces[i] = new Piece(nativeArt ? regions[i] : hull, dir, spin);
        }

        float distance = size * (aircraft ? 1.25f : 0.38f);
        coastTime = Math.min(aircraft ? 28f : 44f, 2f * distance / Math.max(0.01f, u.vel.len()));
        driftX = u.vel.x * coastTime * 0.5f;
        driftY = u.vel.y * coastTime * 0.5f;
    }

    private static boolean usable(TextureRegion r) {
        return r != null && r.found() && r.width > 0 && r.height > 0;
    }

    private float coast(float now) {
        float t = Mathf.clamp((now - start) / coastTime);
        return t * (2f - t);
    }

    float sinkX(float now) {
        return x + driftX * coast(now);
    }

    float sinkY(float now) {
        return y + driftY * coast(now);
    }

    // Separate even at tick zero, then brake the outward motion independently
    // of the original velocity. Larger ships take longer to sink, not to break.
    void update(float now) {
        float ticks = now - start, age = Mathf.clamp(ticks / life);
        float t = Mathf.clamp(ticks / 32f);
        float spread = 0.10f + 0.15f * t * (2f - t) + 0.12f * age;
        float cx = sinkX(now), cy = sinkY(now);
        for (int i = 0; i < pieces.length; i++) {
            Piece p = pieces[i];
            p.x = cx + p.dx * size * spread;
            p.y = cy + p.dy * size * spread;
            p.rotation = angle + p.spin * (0.16f + 0.84f * age);
            p.depth = Interp.smooth.apply(Mathf.clamp(age * (1f + i * 0.10f)));
        }
    }

    @Override public void contact(WaterInteraction water) {
        float age = Mathf.clamp((water.time() - start) / life);
        float load = 0.42f + 0.12f * Mathf.cos((water.time() - start) * 0.23f) + 0.32f * (1f - age);
        for (Piece p : pieces) {
            if (p.depth < 1f) water.pressure(p.x, p.y, Math.max(size * 0.32f, 4f),
                load * (1f - p.depth * p.depth) / pieces.length);
        }
    }

    void draw(WaterProjection water, WreckShader shader) {
        for (int i = 0; i < pieces.length; i++) {
            Piece p = pieces[i];
            TextureRegion r = p.region;
            if (p.depth >= 1f || !usable(r)) continue;
            var tile = water.waterAt(p.x, p.y) ? world.tileWorld(p.x, p.y) : world.tileWorld(x, y);
            tint.set(WaterProjection.color(tile)).mul(0.83f);
            float w = r.width * r.scl(), h = r.height * r.scl();
            if (shader != null) {
                shader.prepare(r, cell, team, r == hull ? i : -1);
                Draw.color(tint, p.depth);
            } else {
                Draw.mixcol(tint, 0.06f + 0.84f * p.depth);
                Draw.color(Color.white, 1f - p.depth * p.depth);
                if (r == hull) {
                    // No shader support: separate three bands without duplicating the hull.
                    var band = shaderlessBand;
                    band.set(r);
                    band.v = Mathf.lerp(r.v, r.v2, i / 3f);
                    band.v2 = Mathf.lerp(r.v, r.v2, (i + 1) / 3f);
                    float offset = (1 - i) * h / 3f;
                    water.draw(band, p.x - Mathf.sinDeg(p.rotation) * offset,
                        p.y + Mathf.cosDeg(p.rotation) * offset, w, h / 3f, p.rotation);
                    continue;
                }
            }
            water.draw(r, p.x, p.y, w, h, p.rotation);
        }
    }

    private static final TextureRegion shaderlessBand = new TextureRegion();

    static final class WreckShader extends Shader {
        private TextureRegion part, lamp;
        private Color team;
        private int piece;

        WreckShader() {
            super(Shaders.getShaderFi("default.vert"), tree.get("shaders/detuned-string-wreck.frag"));
        }

        void prepare(TextureRegion part, TextureRegion lamp, Color team, int piece) {
            Draw.flush();
            this.part = part;
            this.lamp = lamp;
            this.team = team;
            this.piece = piece;
        }

        @Override public void apply() {
            setUniformf("u_region", part.u, part.v, part.u2 - part.u, part.v2 - part.v);
            setUniformf("u_piece", (float)piece);
            setUniformf("u_team", team);
            if (lamp == null) return;
            lamp.texture.bind(1);
            Gl.activeTexture(Gl.texture0);
            setUniformi("u_lamp", 1);
            setUniformf("u_cell", lamp.u, lamp.v, lamp.u2 - lamp.u, lamp.v2 - lamp.v);
            float scale = part.scl() / lamp.scl();
            setUniformf("u_scale", scale * part.width / lamp.width, scale * part.height / lamp.height,
                0.5f / lamp.width, 0.5f / lamp.height);
        }
    }

    void drawSplash(WaterProjection water, float now) {
        float cx = sinkX(now), cy = sinkY(now);
        // Replay native particles at game time so pause, fog and map changes also
        // apply to the whole effect. The aircraft splash replaces the explosion.
        float ticks = now - start;
        if (!Fx.ripple.shouldCreate()) return;
        float z = Draw.z();
        if (ticks < Fx.hitLiquid.lifetime && water.clear(x, y, 18f)) {
            tint.set(WaterProjection.color(world.tileWorld(x, y))).mul(1.46f);
            Fx.hitLiquid.render(seed, tint, ticks, Fx.hitLiquid.lifetime, angle + 90f, x, y, null);
        }
        float late = ticks - life * 0.69f;
        float scale = Mathf.clamp(size / 14f, 0.8f, 2.4f);
        if (late >= 0f && late < 30f * scale && water.clear(cx, cy, 6f * scale + 1f)) {
            tint.set(WaterProjection.color(world.tileWorld(cx, cy)));
            Fx.ripple.render(seed, tint, late, 30f * scale, scale, cx, cy, null);
        }
        for (int i = 0; i < pieces.length; i++) {
            float t = ticks - life * (0.44f + 0.18f * i);
            if (t < 0f || t >= Fx.bubble.lifetime) continue;
            Piece p = pieces[i];
            float bx = p.x, by = p.y;
            if (p.depth >= 1f || !water.clear(bx, by, 8f)) continue;
            tint.set(WaterProjection.color(world.tileWorld(bx, by))).mul(1.29f);
            Fx.bubble.render(seed + i, tint, t, Fx.bubble.lifetime, 3f, bx, by, null);
        }
        Draw.z(z);
    }
}
