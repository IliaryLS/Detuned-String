package detunedstring.ai;

import arc.math.Mathf;
import detunedstring.entities.abilities.MissileFuseAbility;
import mindustry.Vars;
import mindustry.ai.types.MissileAI;
import mindustry.entities.Units;
import mindustry.entities.abilities.Ability;
import mindustry.gen.Building;
import mindustry.gen.Healthc;
import mindustry.gen.Teamc;
import mindustry.gen.TimedKillc;
import mindustry.gen.Unit;

/**
 * Custom MissileAI supporting declarative Point Detonation (定点引信) and
 * Guided Proximity (制导引信) fuses configured via MissileFuseAbility.
 */
public class DetunedMissileAI extends MissileAI {
    public boolean hasLockedPoint = false;
    public float lockedX;
    public float lockedY;
    public Teamc guidedTarget;

    public float launchX;
    public float launchY;
    private boolean launchRecorded = false;
    private float minTargetDst = Float.MAX_VALUE;
    private Teamc distanceTarget;

    /**
     * Called by DetunedSpawnBulletType immediately upon spawning the missile unit.
     */
    public void setLaunchTarget(float aimX, float aimY, Teamc target) {
        this.lockedX = aimX;
        this.lockedY = aimY;
        this.hasLockedPoint = true;
        this.guidedTarget = target;
        this.distanceTarget = null;
        this.minTargetDst = Float.MAX_VALUE;
    }

    /** Preserve the distance already flown for arming. Teleportation is not a fly-by. */
    public void onWarp(float dx, float dy) {
        if (launchRecorded) {
            launchX += dx;
            launchY += dy;
        }
        minTargetDst = Float.MAX_VALUE;
    }

    public static MissileFuseAbility findFuse(Unit u) {
        if (u == null || u.type == null || u.type.abilities == null) return null;
        for (Ability ab : u.type.abilities) {
            if (ab instanceof MissileFuseAbility f) {
                return f;
            }
        }
        return null;
    }

    private boolean isValidGuidedTarget(Teamc t) {
        if (t == null || t.team() == unit.team) return false;
        if (t instanceof Healthc h && h.dead()) return false;
        if (t instanceof Building b && !b.isValid()) return false;
        if (t instanceof Unit u && !u.isAdded()) return false;
        return true;
    }

    @Override
    public void updateMovement() {
        if (unit == null || unit.dead) return;

        MissileFuseAbility fuse = findFuse(unit);
        if (fuse == null) {
            super.updateMovement();
            return;
        }

        if (!launchRecorded) {
            launchX = unit.x;
            launchY = unit.y;
            launchRecorded = true;
        }

        float time = (unit instanceof TimedKillc tk) ? tk.time() : 1000000f;

        boolean hasTargetPoint = false;
        Teamc tracked = null;
        float tx = 0f;
        float ty = 0f;

        if (!fuse.isGuided()) {
            // Point detonation mode: lock shooter's aim once if not set by DetunedSpawnBulletType
            if (!hasLockedPoint && shooter != null && !shooter.dead()) {
                lockedX = shooter.aimX;
                lockedY = shooter.aimY;
                hasLockedPoint = true;
            }
            if (hasLockedPoint) {
                hasTargetPoint = true;
                tx = lockedX;
                ty = lockedY;
            }
        } else {
            // Guided proximity mode: track live enemy target -> shooter live aim -> fallback locked point
            if (!isValidGuidedTarget(guidedTarget)) {
                guidedTarget = Units.closestTarget(
                    unit.team,
                    unit.x,
                    unit.y,
                    fuse.seekRange,
                    u -> (!fuse.seekMissilesOnly || (u instanceof TimedKillc))
                        && u.checkTarget(fuse.seekAir, fuse.seekGround),
                    b -> !fuse.seekMissilesOnly && fuse.seekGround
                );
            }
            if (isValidGuidedTarget(guidedTarget)) {
                tracked = guidedTarget;
                hasTargetPoint = true;
                tx = guidedTarget.x();
                ty = guidedTarget.y();
            } else if (shooter != null && !shooter.dead()) {
                tracked = shooter;
                hasTargetPoint = true;
                tx = shooter.aimX;
                ty = shooter.aimY;
            } else if (hasLockedPoint) {
                hasTargetPoint = true;
                tx = lockedX;
                ty = lockedY;
            }
        }

        // Compare distances only along the same track (including aim and locked-point fallbacks).
        if (tracked != distanceTarget) {
            minTargetDst = Float.MAX_VALUE;
            distanceTarget = tracked;
        }
        if (hasTargetPoint && time >= unit.type.homingDelay) {
            unit.lookAt(tx, ty);
        }

        float spd = unit.type.missileAccelTime <= 0f
            ? unit.speed()
            : Mathf.pow(Math.min(time / unit.type.missileAccelTime, 1f), 2f) * unit.speed();
        unit.moveAt(vec.trns(unit.rotation, spd));

        // Authoritative fuse detonation check (server / singleplayer only)
        if (Vars.net.client()) return;

        boolean armed = time >= fuse.armTime && unit.dst(launchX, launchY) >= fuse.armDistance;
        if (!armed) return;

        if (fuse.impactFuse) {
            Building b = unit.buildOn();
            if (b != null && b.team != unit.team && !b.block.underBullets) {
                unit.hasTarget = true;
                unit.kill();
                return;
            }
        }

        if (hasTargetPoint) {
            float dst = Mathf.dst(unit.x, unit.y, tx, ty);
            if (dst <= fuse.detonateRadius) {
                unit.hasTarget = true;
                unit.kill();
                return;
            }
            if (fuse.overshootFuse && minTargetDst <= fuse.detonateRadius * 2.5f && dst > minTargetDst + 1f) {
                unit.hasTarget = true;
                unit.kill();
                return;
            }
            if (dst < minTargetDst) {
                minTargetDst = dst;
            }
        }
    }
}
