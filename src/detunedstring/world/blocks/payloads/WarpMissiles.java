package detunedstring.world.blocks.payloads;

import arc.math.Mathf;
import arc.math.geom.Intersector;
import arc.util.Time;
import detunedstring.DetunedStringMod;
import detunedstring.ai.DetunedMissileAI;
import detunedstring.world.blocks.payloads.WarpGateBlock.WarpGateBuild;
import mindustry.Vars;
import mindustry.ai.types.MissileAI;
import mindustry.entities.Units;
import mindustry.game.Team;
import mindustry.gen.*;

import static mindustry.Vars.tilesize;

/** An in-flight missile crosses the center tile without being removed or respawned. */
final class WarpMissiles {
    private WarpMissiles() {}

    static void scan(WarpGateBuild gate) {
        // The unit spatial index contains pre-movement bounds. Include a full step
        // of even the fastest guided missile, then test the actual swept segment.
        float range = tilesize + 12f * Time.delta;
        Groups.unit.intersect(gate.x - range, gate.y - range, range * 2f, range * 2f, u -> {
            if (!(u instanceof TimedKillc life) || !(u.controller() instanceof MissileAI ai)
                || !u.isValid() || u.team != gate.team || life.time() >= life.lifetime()
                || u.type.speed <= 0f || u.hitSize <= 0f) return;
            float radius = tilesize / 2f;
            if (Mathf.within(u.lastX, u.lastY, gate.x, gate.y, radius)
                || Intersector.distanceSegmentPoint(u.lastX, u.lastY, u.x, u.y, gate.x, gate.y) > radius) return;
            Teamc target = enemyLock(u, ai);
            if (!(target instanceof Healthc live) || !live.isValid() || target.team() == Team.derelict || target.team() == gate.team) return;
            var spent = Vars.content.statusEffect(DetunedStringMod.name("warp-spent"));
            if (u.getDuration(spent) > 0f || u.isImmune(spent)) return;
            WarpGateBuild exit = gate.missileExit(u.hitSize);
            if (exit == null) return;

            // Status entries survive SaveIO and don't occupy the unit's Mlog flag.
            u.apply(spent, Float.MAX_VALUE);
            if (u.getDuration(spent) <= 0f) return;
            if (ai instanceof DetunedMissileAI guided) guided.onWarp(exit.x - u.x, exit.y - u.y);
            u.set(exit);
            u.rotation = u.angleTo(target);
            u.vel.setAngle(u.rotation);
            if (u.trail != null) u.trail.clear();
            u.updateLastPosition();
            u.deltaX = u.deltaY = 0f;
            u.snapInterpolation();
            u.snapSync();
            gate.pay(((WarpGateBlock)gate.block).area(u.hitSize), exit.x, exit.y);
        });
    }

    private static Teamc enemyLock(Unit missile, MissileAI ai) {
        if (ai instanceof DetunedMissileAI guided) return guided.guidedTarget;
        // Vanilla missiles follow the shooter's live aim. A coordinate by itself
        // is not a lock; the reticle must actually cover an enemy.
        Unit shooter = ai.shooter;
        if (shooter == null || shooter.dead || shooter.team != missile.team) return null;
        float x = shooter.aimX, y = shooter.aimY;
        Building b = Vars.world.buildWorld(x, y);
        if (b != null && b.team != missile.team && missile.type.targetGround) return b;
        return Units.closestTarget(missile.team, x, y, tilesize, u ->
            u.checkTarget(missile.type.targetAir, missile.type.targetGround) && u.within(x, y, u.hitSize * 0.5f), other -> false);
    }
}
