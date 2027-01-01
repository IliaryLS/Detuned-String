package detunedstring.graphics;

import arc.Core;
import arc.audio.AudioBus;
import arc.audio.Sound;
import arc.math.geom.Position;
import arc.math.geom.Rect;
import mindustry.content.Fx;
import mindustry.entities.Effect;
import mindustry.gen.Groups;
import mindustry.gen.Sounds;
import mindustry.gen.Unit;

import static mindustry.Vars.*;

/** Replaces the local aircraft impact flash and boom. Unit.destroy still runs in full. */
final class WaterCrash {
    private final Rect view = new Rect(), clip = new Rect();

    private static boolean atSea(Unit u) {
        return u.type.flying && !u.type.naval && SurfaceEffects.impact(u);
    }

    void impact(Unit u) {
        if (headless || !atSea(u)) return;
        // UnitComp.destroy passes the radius in tiles to the effect, directly
        // on core units or through Damage.dynamicExplosion on other aircraft.
        float reach = u.bounds() + (u.spawnedByCore ? 0f : u.type.legLength / 1.7f);
        int index = remove(u, u.type.deathExplosionEffect, reach / 16f, Groups.effect.size());
        if (index < 0 || u.spawnedByCore) return;

        // Explosive cargo adds these rings just before the flash. Don't touch
        // later damage waves, burning cargo or any shootOnDeath weapons.
        float cargo = 2f + u.item().explosiveness * u.stack.amount * 1.53f;
        if (cargo > 30f) index = remove(u, Fx.bigShockwave, 0f, index);
        if (cargo > 15f) remove(u, Fx.shockwave, 0f, index);
    }

    private int remove(Unit u, Effect effect, float rotation, int end) {
        // Mirror Effect.create: an off-camera crash never added an effect.
        if (!effect.shouldCreate() || effect.startDelay > 0f ||
            !Core.camera.bounds(view).overlaps(clip.setCentered(u.x, u.y, effect.clip))) return -1;
        // Effects append synchronously. Match only the newest exact instance,
        // even if another explosion already occupies the same point this tick.
        for (int i = end - 1; i >= 0; i--) {
            var e = Groups.effect.index(i);
            if (e.effect == effect && e.time == 0f && e.data == null &&
                e.x == u.x && e.y == u.y && e.rotation == effect.baseRotation + rotation) {
                e.remove();
                return i;
            }
        }
        return -1;
    }

    void load() {
        if (headless) return;
        for (var type : content.units()) {
            if (!type.flying || type.naval) continue;
            Sound sound = type.deathSound;
            if (sound == Sounds.unitExplode1 || sound == Sounds.unitExplode2 || sound == Sounds.unitExplode3) {
                type.deathSound = new CrashSound(sound);
            }
        }
    }

    void dispose() {
        for (var type : content.units()) {
            if (type.deathSound instanceof CrashSound sound) type.deathSound = sound.original;
        }
    }

    // The sound precedes UnitDestroyEvent. Filter only the stock positional
    // death call. Never stop a shared voice or change the falling sound.
    private static final class CrashSound extends Sound {
        final Sound original;

        CrashSound(Sound original) {
            this.original = original;
            file = original.file;
            bus = original.bus;
        }

        @Override public int at(Position pos, float pitch, float volume) {
            if (pos instanceof Unit u && u.type.deathSound == this && pitch == 1f &&
                volume == u.type.deathSoundVolume && WaterSettings.enabled() && atSea(u)) return -1;
            return original.at(pos, pitch, volume);
        }

        @Override public int play(float volume, float pitch, float pan, boolean loop, boolean check, AudioBus bus) {
            return original.play(volume, pitch, pan, loop, check, bus);
        }
    }
}
