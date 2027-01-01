package detunedstring.type;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import mindustry.Vars;
import mindustry.content.Planets;
import mindustry.entities.units.StatusEntry;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.StatusEffect;

/** Open-ground arrivals are vulnerable and cannot fire until the status expires. */
public final class WarpDamageStatus extends StatusEffect {
    private static final Color ember = Color.valueOf("ed532c");
    private static final Color flash = Color.valueOf("ffe39b");

    public WarpDamageStatus() {
        super("warp-damage");
        alwaysUnlocked = true;
        shownPlanets.add(Planets.serpulo);
        color = Color.valueOf("ff8a47");
        healthMultiplier = 0.3f;
        reloadMultiplier = 0f;
        disarm = true;
        effectChance = 0f;
    }

    /** Two seconds plus one per 30 tiles, rounded to a tick. */
    public static int durationTicks(float tiles) {
        return Math.min(12 * 60, 2 * 60 + Math.round(tiles * 2f));
    }

    @Override
    public void applied(Unit unit, float time, boolean extend) {
        super.applied(unit, time, extend);
        // A gate can resolve after this unit's status pass. Close that one-tick gap.
        if (!extend) unit.healthMultiplier *= healthMultiplier;
        unit.reloadMultiplier = 0f;
        unit.disarmed = true;
        interruptWeapons(unit, true);
    }

    @Override
    public void update(Unit unit, StatusEntry entry) {
        super.update(unit, entry);
        interruptWeapons(unit, false);
    }

    private static void interruptWeapons(Unit unit, boolean landing) {
        for (var mount : unit.mounts) {
            // Beams can follow the mount while disarmed. Delayed shots already queued
            // by Weapon.shoot also bypass canShoot() when Time.update releases them.
            mount.charging = false;
            var shot = mount.bullet;
            if (shot == null) continue;
            if ((mount.weapon.continuous || (!landing && shot.time == 0f))
                && shot.isAdded() && shot.owner == unit && shot.type == mount.weapon.bullet) {
                shot.hit = true; // suppress despawn splash and fragments
                shot.remove();
            }
            // Leave projectiles already in flight at the entrance untouched.
            mount.bullet = null;
        }
    }

    @Override
    public void draw(Unit unit, float remaining) {
        if (Vars.headless || Vars.player == null || !unit.isValid() || remaining <= 0f) return;
        var viewer = Vars.player.team();
        if (unit.team != viewer && (unit.inFogTo(viewer)
            || unit.type instanceof StealthAircraftType stealth && stealth.concealed(unit, viewer))) return;

        float z = Draw.z();
        Draw.z(Layer.effect - 0.2f);
        float fade = Mathf.clamp(remaining / 24f);
        float beat = Mathf.mod(-remaining, 30f) / 30f;
        float pulse = (1f - beat) * (1f - beat);
        float radius = Mathf.clamp(unit.hitSize * 0.57f + 2f, 5f, 30f);
        float r = radius * (1f + pulse * 0.08f);
        float split = r * (0.05f + pulse * 0.07f);
        float width = Mathf.clamp(radius * 0.105f, 0.7f, 1.65f) * fade;

        // Two offset halves of the diagonal break on the status icon. The
        // break pulses in place, leaving the rotating violet marks to daze.
        for (int side = -1; side <= 1; side += 2) {
            float x = unit.x - side * split, y = unit.y + side * split;
            float angle = side == 1 ? 67.5f : 247.5f;
            Draw.color(ember, color, pulse);
            Draw.alpha((0.58f + pulse * 0.42f) * fade);
            Lines.stroke(width);
            Lines.arc(x, y, r, 3f / 8f, angle, 8);
            Draw.color(color, flash, pulse);
            Draw.alpha(fade);
            Fill.square(x + Mathf.cosDeg(angle) * r, y + Mathf.sinDeg(angle) * r, width * 0.95f, 45f);
            float drift = r + (0.25f + beat * 0.75f) * radius;
            Fill.square(x + side * drift * 0.7071f, y + side * drift * 0.7071f, width * (1f - beat), 45f);
        }
        Draw.reset();
        Draw.z(z);
    }
}
