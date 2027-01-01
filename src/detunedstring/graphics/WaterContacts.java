package detunedstring.graphics;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.struct.FloatSeq;
import arc.struct.IntMap;
import mindustry.content.Fx;
import mindustry.entities.Leg;
import mindustry.gen.Groups;
import mindustry.gen.Legsc;
import mindustry.gen.Unit;

import static mindustry.Vars.world;

/** Frame-local pressure, independent of the finite one-shot ordnance queue. */
final class WaterContacts implements WaterInteraction {
    private final WaterProjection surface;
    private final Rect view;
    private final Color tint = new Color();
    final FloatSeq sources = new FloatSeq();
    private final IntMap<Stride> walkers = new IntMap<>();
    final FloatSeq steps = new FloatSeq();
    private int frame, effectEnd;
    private float now;

    WaterContacts(WaterProjection surface, Rect view) {
        this.surface = surface;
        this.view = view;
    }

    void clear() {
        sources.clear();
        steps.clear();
        walkers.clear();
        effectEnd = 0;
    }

    // LegsComp submits its floor effect during the unit update. Effects
    // appended later by render callbacks belong to other sources.
    void afterUpdate() {
        effectEnd = Groups.effect.size();
    }

    void begin(float time) {
        frame++;
        now = time;
        sources.clear();
    }

    @Override public float time() {
        return now;
    }

    @Override public void pressure(float x, float y, float radius, float strength) {
        if (!Float.isFinite(strength) || !(radius > 0f) || !Float.isFinite(radius)
            || Math.abs(strength) < 1f / 255f || !view.contains(x, y) || !surface.waterAt(x, y)) return;
        sources.add(x, y, Mathf.clamp(radius, 2f, 48f), Mathf.clamp(strength, -1f, 1f));
    }

    void hover(Unit u) {
        // Offset the fan cycles so a formation does not pulse in unison.
        float speed = Mathf.clamp(u.vel.len() / Math.max(0.1f, u.type.speed));
        float radius = Mathf.clamp(u.hitSize * 1.32f, 7f, 40f);
        float phase = now / (2.5f + radius * 0.09f) + (u.id & 255);
        float load = 0.44f + 0.27f * Mathf.sin(phase) + 0.06f * Mathf.sin(phase * 1.65f);
        pressure(u.x, u.y, radius, load + 0.22f * speed);
    }

    // LegsComp sets moving for each foot. Its transition to false marks
    // touchdown. On first sight or reset, sample the pose without a splash.
    private static final class Stride {
        final Leg[] legs;
        final boolean[] raised;
        int seen;

        Stride(Leg[] legs) {
            this.legs = legs;
            raised = new boolean[legs.length];
        }
    }

    void walk(Unit u, Legsc walker) {
        Leg[] legs = walker.legs();
        Stride stride = walkers.get(u.id);
        if (stride == null || stride.legs != legs) walkers.put(u.id, stride = new Stride(legs));
        stride.seen = frame;
        for (int i = 0; i < legs.length; i++) {
            Leg leg = legs[i];
            boolean landing = stride.raised[i] && !leg.moving;
            stride.raised[i] = leg.moving;
            if (!landing || (u.type.legContinuousMove && !u.moving())) continue;
            float x = leg.base.x, y = leg.base.y;
            if (!view.contains(x, y) || !surface.waterAt(x, y)) continue;
            removeStepRing(u, x, y);
            var foot = u.type.footRegion;
            float size = foot != null && foot.found() ? foot.width * foot.scl() : u.hitSize * 0.35f;
            float radius = Mathf.clamp(2.8f + size * 0.74f, 4f, 10f);
            float weight = Mathf.clamp((0.29f + size * 0.033f) * u.type.rippleScale, 0.22f, 0.80f);
            steps.add(x, y, radius, weight);
        }
    }

    private void removeStepRing(Unit u, float x, float y) {
        var tile = world.tileWorld(x, y);
        if (tile.floor().walkEffect != Fx.ripple) return;
        // Groups.all updates before Groups.unit, so this foot's ring has
        // not aged yet. Preserve other ripples, the walk sound and dry dust.
        for (int i = Math.min(effectEnd, Groups.effect.size()) - 1; i >= 0; i--) {
            var e = Groups.effect.index(i);
            if (e.effect == Fx.ripple && e.time == 0f && e.data == null && e.x == x && e.y == y
                && e.rotation == Fx.ripple.baseRotation + u.type.rippleScale && e.color.equals(tile.getFloorColor())) {
                e.remove();
                return;
            }
        }
    }

    void end() {
        effectEnd = 0;
        var it = walkers.entries();
        while (it.hasNext()) if (it.next().value.seen != frame) it.remove();
    }

    // No solver or animated water. Replay small native rings without spawning
    // effects, touching the one-shot budget, or advancing while paused.
    void fallback() {
        float z = Draw.z();
        for (int i = 0; i < sources.size; i += 4) {
            float x = sources.items[i], y = sources.items[i + 1], radius = sources.items[i + 2];
            // Fx.ripple derives its own lifetime and radius from rotation.
            float t = (now % 30f) / 30f, scale = radius / 6f, life = 30f * scale;
            if (!surface.clear(x, y, (2f + 4f * t) * scale + 1f)) continue;
            tint.set(WaterProjection.color(world.tileWorld(x, y))).a(Math.abs(sources.items[i + 3]));
            Fx.ripple.render(i, tint, t * life, life, scale, x, y, null);
        }
        Draw.z(z);
    }
}
