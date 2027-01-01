package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.struct.IntSet;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Reflect;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.entities.Effect;
import mindustry.entities.EntityCollisions;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.bullet.PointBulletType;
import mindustry.entities.effect.ExplosionEffect;
import mindustry.game.EventType;
import mindustry.gen.Bullet;
import mindustry.gen.EffectState;
import mindustry.gen.Groups;
import mindustry.gen.Unit;

import static mindustry.Vars.*;

/** Observes completed shots on the client. Never changes bullets, effects or damage. */
final class WaterOrdnance {
    private final Rect view = new Rect();
    private final Rect shot = new Rect(), target = new Rect();
    private final Vec2 contact = new Vec2();
    private final IntSet direct = new IntSet(), claimed = new IntSet();
    private IntSet previous = new IntSet(), current = new IntSet();
    private final Seq<?> removed;
    private int consumed;
    // Keep four of the twelve source slots available for sinking hulls.
    private static final int stride = 6;
    private final float[] pending = new float[8 * stride];
    private int count;

    WaterOrdnance() {
        // v160.8 has no bullet removal event. Groups resets the queued objects
        // at the next updatePooling(). Read them in place and retain only numbers.
        Seq<?> queue = null;
        try {
            queue = Reflect.get(Groups.class, "freeQueue");
        } catch (RuntimeException ex) {
            Log.warn("[detuned-string] Only explosion effects can generate impact waves: @", ex.getMessage());
        }
        removed = queue;
        Events.on(EventType.UnitDamageEvent.class, e -> {
            // Direct hitEntity runs after removal. Splash victims are notified
            // earlier and must not turn a surface blast into an air burst.
            Bullet b = e.bullet;
            if (WaterSettings.enabled() && b != null && b.hit && !b.isAdded() && direct.add(b.id)) collision(b, e.unit);
        });
        // Also catch removals between updates, before the queue is recycled.
        Events.run(EventType.Trigger.beforeGameUpdate, () -> collect(consumed));
        Events.run(EventType.Trigger.afterGameUpdate, () -> {
            if (!WaterSettings.enabled()) {
                consumed = removed == null ? 0 : removed.size;
                return;
            }
            collect(0);
            consumed = removed == null ? 0 : removed.size;
            explosions();
            claimed.clear();
            direct.clear();
        });
    }

    void clear() {
        count = 0;
        consumed = removed == null ? 0 : removed.size;
        direct.clear();
        claimed.clear();
        previous.clear();
        current.clear();
    }

    void claim(float x, float y) {
        var tile = world.tileWorld(x, y);
        if (tile != null) claimed.add(tile.pos());
    }

    private void collect(int start) {
        if (!WaterSettings.enabled() || removed == null || start >= removed.size || player == null || !Fx.ripple.shouldCreate()) return;
        Core.camera.bounds(view).grow(96f);
        for (int i = start; i < removed.size; i++) {
            if (removed.get(i) instanceof Bullet b && !direct.contains(b.id) && view.contains(b.x, b.y)) {
                impact(b, b.x, b.y);
            }
        }
    }

    // Fast shots can finish a tile beyond hitEffect. Recover the contact
    // point with the same swept boxes as EntityCollisions.checkCollide.
    private void collision(Bullet b, Unit u) {
        if (player == null || !Fx.ripple.shouldCreate()) return;
        float vx = b.x - b.lastX, vy = b.y - b.lastY;
        float ux = u.x - u.lastX, uy = u.y - u.lastY;
        b.hitbox(shot);
        u.hitbox(target);
        shot.move(-vx, -vy);
        target.move(-ux, -uy);
        contact.set(b.x, b.y);
        if (b.type.collides && !shot.overlaps(target)) {
            EntityCollisions.collide(shot.x, shot.y, shot.width, shot.height, vx, vy,
                target.x, target.y, target.width, target.height, ux, uy, contact);
        }
        if (!Core.camera.bounds(view).grow(96f).contains(contact.x, contact.y)) return;
        if (u.isFlying()) claim(contact.x, contact.y);
        else impact(b, contact.x, contact.y);
    }

    private void impact(Bullet b, float x, float y) {
        BulletType type = b.type;
        if (type == null) return;
        // Suppress accompanying visuals even on interception or air hits.
        claim(x, y);
        if (b.absorbed || !type.collidesGround || (!b.hit && b.time < b.lifetime)) return;
        float diameter = 0f;
        if (type instanceof BasicBulletType shell) {
            diameter = 0.7f * Mathf.sqrt(Math.max(0f, shell.width * shell.height)) + 0.3f * b.hitSize;
        } else if (type instanceof PointBulletType || type.getClass() == BulletType.class && type.speed > 0.1f) {
            diameter = b.hitSize;
        }
        float blast = b.hit || type.despawnHit ? Math.max(0f, type.splashDamageRadius) : 0f;
        if (diameter > 0f || blast > 0f) offer(x, y, diameter, blast, !b.hit && diameter > 0f ? b.rotation() : -1f);
    }

    // Only dynamicExplosion encodes a world-space radius in the rotation
    // field. For standalone visual bursts use the extent of their shock ring.
    private static float radius(EffectState e) {
        Effect fx = e.effect;
        if (fx == Fx.dynamicExplosion) return e.rotation * tilesize;
        if (fx instanceof ExplosionEffect wave) return wave.waveRadBase + wave.waveRad;
        if (fx == Fx.explosion) return 13f;
        if (fx == Fx.blastExplosion) return 18f;
        if (fx == Fx.massiveExplosion) return 34f;
        if (fx == Fx.plasticExplosion) return 27f;
        if (fx == Fx.sapExplosion) return 83f;
        return 0f;
    }

    private void explosions() {
        if (player == null || !Fx.ripple.shouldCreate()) return;
        Core.camera.bounds(view).grow(96f);
        for (int i = 0; i < Groups.effect.size(); i++) {
            EffectState e = Groups.effect.index(i);
            if (e.time > Time.delta + 0.001f) continue;
            float radius = radius(e);
            if (radius <= 0f) continue;
            current.add(e.id);
            if (previous.contains(e.id) || !view.contains(e.x, e.y)) continue;
            var tile = world.tileWorld(e.x, e.y);
            if (tile != null && !claimed.contains(tile.pos())) offer(e.x, e.y, 0f, radius, -1f);
        }
        IntSet swap = previous;
        previous = current;
        current = swap;
        current.clear();
    }

    private void offer(float x, float y, float diameter, float blast, float spray) {
        var tile = world.tileWorld(x, y);
        if (!SurfaceEffects.water(tile) || tile.block() != Blocks.air ||
            (state.rules.fog && !fogControl.isVisible(player.team(), x, y))) return;
        // Saturate gently: small arms stay quiet, large blasts approach
        // hull impact strength. Seed at most one tile to protect thin banks.
        float strength = Math.min(0.95f, 0.52f * diameter / (10f + diameter) + 0.82f * blast / (32f + blast));
        float radius = Mathf.clamp(2.6f + 0.20f * diameter + 0.08f * blast, 3f, tilesize);
        int slot = count, weakest = 0;
        for (int i = 0; i < count; i += stride) {
            if (Mathf.within(x, y, pending[i], pending[i + 1], 3f)) {
                slot = i;
                break;
            }
            if (pending[i + 3] < pending[weakest + 3]) weakest = i;
        }
        if (slot == pending.length) slot = weakest;
        if (slot < count && pending[slot + 3] >= strength) return;
        if (slot == count) count += stride;
        pending[slot] = x;
        pending[slot + 1] = y;
        pending[slot + 2] = Mathf.clamp(Math.max(diameter, blast), 4f, 48f);
        pending[slot + 3] = strength;
        pending[slot + 4] = radius;
        pending[slot + 5] = spray;
    }

    void flush(WaterRenderer renderer) {
        for (int i = 0; i < count; i += stride) {
            renderer.emit(pending[i], pending[i + 1], pending[i + 2], pending[i + 3], pending[i + 4], pending[i + 5]);
        }
        count = 0;
    }
}
