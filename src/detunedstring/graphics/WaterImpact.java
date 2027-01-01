package detunedstring.graphics;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Interp;
import arc.math.Mathf;
import mindustry.content.Fx;
import mindustry.gen.Unit;

import static mindustry.Vars.world;

/** Client-side snapshot. The wreck keeps its heading and loses momentum in the water. */
final class WaterImpact implements WaterInteraction.Source {
    final float x, y, start, life, size;
    private final float angle, axisX, axisY, beam, length, coastTime, driftX, driftY;
    private final boolean aircraft;
    private final int seed;
    private final TextureRegion hull, slice = new TextureRegion();
    private final Color tint = new Color();

    WaterImpact(Unit u, float start) {
        this.start = start;
        seed = u.id;
        x = u.x;
        y = u.y;
        aircraft = !u.type.naval;
        size = Mathf.clamp(u.hitSize, 4f, 72f);
        life = aircraft ? 132f + size : 150f + size * 4.5f;
        hull = u.type.fullIcon;
        if (hull != null) slice.set(hull);
        beam = hull == null ? size : hull.width * hull.scl();
        length = hull == null ? size : hull.height * hull.scl();
        angle = u.rotation - 90f;
        axisX = -Mathf.sinDeg(angle);
        axisY = Mathf.cosDeg(angle);

        // Match the initial velocity, then brake to rest within the impact area.
        float distance = size * (aircraft ? 1.25f : 0.38f);
        coastTime = Math.min(aircraft ? 28f : 44f, 2f * distance / Math.max(0.01f, u.vel.len()));
        driftX = u.vel.x * coastTime * 0.5f;
        driftY = u.vel.y * coastTime * 0.5f;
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

    // Follow the moving waterline used by the hull slices below. The nose
    // of a falling aircraft goes under first, a ship settles stern first.
    @Override public void contact(WaterInteraction water) {
        float ticks = water.time() - start;
        float age = Mathf.clamp(ticks / life);
        // Midpoint of the currently submerging bands (see draw).
        float first = Mathf.clamp((age - 0.57f) / 0.43f), last = Mathf.clamp(age / 0.43f);
        float along = (aircraft ? 1f : -1f) * length * 0.5f * (1f - first - last);
        float x = sinkX(water.time()) + axisX * along;
        float y = sinkY(water.time()) + axisY * along;
        float load = 0.42f + 0.12f * Mathf.cos(ticks * 0.23f) + 0.32f * (1f - age);
        float fade = Interp.smooth.apply(Mathf.clamp((1f - age) * 3f));
        water.pressure(x, y, Math.max(size * 0.46f, 5f), load * fade);
    }

    void draw(WaterProjection water, float now) {
        float age = (now - start) / life;
        if (age < 0f || age >= 1f || hull == null || !hull.found()) return;
        float cx = sinkX(now), cy = sinkY(now);
        int bands = Mathf.clamp(hull.height / 4, 8, 32);
        float dv = (hull.v2 - hull.v) / bands;
        // The waterline advances from nose to tail on aircraft, stern to bow on ships.
        // Keep the original texels in place and blend them like UnitType.applyColor.
        for (int i = 0; i < bands; i++) {
            float t = (i + 0.5f) / bands;
            float depth = Interp.smooth.apply(Mathf.clamp((age - 0.43f * (aircraft ? t : 1f - t)) / 0.57f));
            if (depth >= 1f) continue;
            float along = length * (0.5f - t);
            float sx = cx + axisX * along, sy = cy + axisY * along;
            var tile = water.waterAt(sx, sy) ? world.tileWorld(sx, sy) : world.tileWorld(x, y);
            tint.set(WaterProjection.color(tile)).mul(0.83f);
            Draw.mixcol(tint, depth * 0.9f);
            Draw.color(Color.white, 1f - depth * depth);
            slice.v = hull.v + dv * i;
            slice.v2 = hull.v + dv * (i + 1);
            water.draw(slice, sx, sy, beam, length / bands, angle);
        }
        Draw.reset();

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
        for (int i = 0; i < 3; i++) {
            float t = ticks - life * (0.44f + 0.18f * i);
            if (t < 0f || t >= Fx.bubble.lifetime) continue;
            float along = (i - 1) * length * (aircraft ? -0.21f : 0.21f);
            float bx = cx + axisX * along, by = cy + axisY * along;
            if (!water.clear(bx, by, 8f)) continue;
            tint.set(WaterProjection.color(world.tileWorld(bx, by))).mul(1.29f);
            Fx.bubble.render(seed + i, tint, t, Fx.bubble.lifetime, 3f, bx, by, null);
        }
        Draw.z(z);
    }
}
