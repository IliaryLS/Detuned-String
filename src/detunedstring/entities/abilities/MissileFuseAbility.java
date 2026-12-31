package detunedstring.entities.abilities;

import arc.Core;
import mindustry.entities.abilities.Ability;

/**
 * Declarative missile fuse configuration for DetunedMissileAI.
 * Supports:
 * - "point": locks the launch aim point and detonates upon arrival (or overshoot).
 * - "guided": continuously tracks a live target (or shooter aim) and proximity-detonates.
 */
public class MissileFuseAbility extends Ability {
    /** Fuse mode: "point" (定点引信) or "guided" (制导引信). */
    public String mode = "point";
    /** Proximity detonation radius in world units (default 2 tiles = 16). */
    public float detonateRadius = 16f;
    /** Minimum ticks after launch before the fuse arms. */
    public float armTime = 15f;
    /** Minimum distance from launch position before the fuse arms. */
    public float armDistance = 24f;
    /** Detonate immediately if distance begins increasing after approaching within 2.5 * detonateRadius. */
    public boolean overshootFuse = true;
    /** Optional early impact detonation against enemy non-underBullets buildings. */
    public boolean impactFuse = false;
    /** Auto-reacquire radius in world units used in "guided" mode. */
    public float seekRange = 240f;
    /** Whether "guided" mode can lock onto air targets. */
    public boolean seekAir = true;
    /** Whether "guided" mode can lock onto ground targets/buildings. */
    public boolean seekGround = true;
    /** When true, "guided" mode only locks onto TimedKillc missile units (ignoring normal units & buildings). */
    public boolean seekMissilesOnly = false;

    public boolean isGuided() {
        return "guided".equalsIgnoreCase(mode);
    }

    @Override
    public String localized() {
        return isGuided()
            ? Core.bundle.get("ability.detuned-string-missile-fuse-guided", "Guided Proximity Fuse")
            : Core.bundle.get("ability.detuned-string-missile-fuse-point", "Point Detonation Fuse");
    }
}
