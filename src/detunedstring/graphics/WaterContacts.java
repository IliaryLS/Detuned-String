package detunedstring.graphics;

import arc.graphics.Color;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.struct.FloatSeq;
import arc.struct.IntMap;
import mindustry.content.Fx;
import mindustry.entities.Leg;
import mindustry.entities.Puddles;
import mindustry.gen.Groups;
import mindustry.gen.Legsc;
import mindustry.gen.Unit;
import mindustry.world.Tile;

import static mindustry.Vars.world;

/** Frame-local pressure, independent of the finite one-shot ordnance queue. */
final class WaterContacts implements WaterInteraction {
    private final WaterProjection surface;
    private final Rect view;
    final FloatSeq sources = new FloatSeq();
    private final IntMap<Stride> walkers = new IntMap<>();
    final FloatSeq steps = new FloatSeq();
    private int frame, cursor;
    private float now, nextContact;

    WaterContacts(WaterProjection surface, Rect view) {
        this.surface = surface;
        this.view = view;
    }

    void clear() {
        sources.clear();
        steps.clear();
        walkers.clear();
        nextContact = 0f;
        cursor = 0;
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
            var foot = u.type.footRegion;
            float size = foot != null && foot.found() ? foot.width * foot.scl() : u.hitSize * 0.35f;
            float radius = Mathf.clamp(2.8f + size * 0.74f, 4f, 10f);
            float weight = Mathf.clamp((0.29f + size * 0.033f) * u.type.rippleScale, 0.22f, 0.80f);
            steps.add(x, y, radius, weight);
        }
    }

    // Replace stock water sprites before Groups.draw. Unit walking, drowning
    // and liquid deposits emit these independently of LegsComp. A foot that
    // already submitted pressure at this position must not drive it twice.
    void end() {
        var it = walkers.entries();
        while (it.hasNext()) if (it.next().value.seen != frame) it.remove();
        for (int i = Groups.effect.size() - 1; i >= 0; i--) {
            var e = Groups.effect.index(i);
            if ((e.effect != Fx.ripple && e.effect != Fx.bubble) || e.data != null) continue;
            float x = e.x, y = e.y;
            var tile = world.tileWorld(x, y);
            if (tile == null) continue;
            boolean bubble = e.effect == Fx.bubble;
            if (!tile.floor().isLiquid && (bubble || !puddleRipple(tile, e.color))) continue;
            float scale = Mathf.clamp(e.rotation * (bubble ? 0.125f : 1f), 0.5f, 2.5f);
            e.remove();
            // Small puddles on dry land have no connected surface to disturb.
            if (!WaterVisibility.units() || steps.size >= 128 * 4 || !view.contains(x, y) || !surface.liquid(tile.x, tile.y) || covered(x, y)) continue;
            steps.add(x, y, 2.5f + 1.6f * scale, (bubble ? 0.055f : 0.14f) * scale);
        }
    }

    // Puddles.deposit can place the effect halfway between two tiles.
    // A walking unit can also overlap a puddle without standing at its centre.
    private boolean puddleRipple(Tile tile, Color color) {
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
            var p = Puddles.get(world.tile(tile.x + dx, tile.y + dy));
            if (p != null && p.liquid != null && p.liquid.color.equals(color)) return true;
        }
        return false;
    }

    private boolean covered(float x, float y) {
        for (int i = 0; i < steps.size; i += 4) {
            if (Mathf.within(x, y, steps.items[i], steps.items[i + 1], 0.75f)) return true;
        }
        return false;
    }

    // Reuse the limited CPU wave budget when the native liquid shaders
    // are unavailable. Leave room for individual footsteps and impacts.
    void fallback() {
        if (now < nextContact || sources.size == 0) return;
        nextContact = now + 18f;
        for (int n = 0; n < sources.size && steps.size < 4 * 4; n += 4) {
            if (cursor >= sources.size) cursor = 0;
            int i = cursor;
            cursor += 4;
            steps.add(sources.items[i], sources.items[i + 1], Math.min(8f, sources.items[i + 2]),
                0.32f * sources.items[i + 3]);
        }
    }
}
