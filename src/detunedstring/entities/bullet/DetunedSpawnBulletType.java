package detunedstring.entities.bullet;

import detunedstring.ai.DetunedMissileAI;
import mindustry.Vars;
import mindustry.ai.types.MissileAI;
import mindustry.entities.Mover;
import mindustry.entities.Units;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.game.Team;
import mindustry.gen.Bullet;
import mindustry.gen.Entityc;
import mindustry.gen.Healthc;
import mindustry.gen.Teamc;
import mindustry.gen.Unit;
import mindustry.world.blocks.ControlBlock;

/**
 * Spawn-unit bullet that forwards the exact launch-time (aimX, aimY, target) snapshot
 * into DetunedMissileAI so point-fuse missiles do not drift when the shooter re-aims.
 */
public class DetunedSpawnBulletType extends BasicBulletType {
    public DetunedSpawnBulletType() {
        super();
    }

    @Override
    public Bullet create(Entityc owner, Entityc shooter, Team team, float x, float y, float angle,
                         float damage, float velocityScl, float lifetimeScl, Object data,
                         Mover mover, float aimX, float aimY, Teamc target) {
        if (spawnUnit == null) {
            return super.create(owner, shooter, team, x, y, angle, damage, velocityScl, lifetimeScl, data, mover, aimX, aimY, target);
        }

        if (!Vars.net.client()) {
            Unit spawned = spawnUnit.create(team);
            spawned.set(x, y);
            spawned.rotation = angle;
            if (spawnUnit.missileAccelTime <= 0f) {
                spawned.vel.trns(angle, spawnUnit.speed);
            }

            if (spawned.controller() instanceof MissileAI ai) {
                if (shooter instanceof Unit u) {
                    ai.shooter = u;
                } else if (shooter instanceof ControlBlock cb) {
                    ai.shooter = cb.unit();
                }
            }
            if (spawned.controller() instanceof DetunedMissileAI dai) {
                dai.setLaunchTarget(aimX, aimY, target);
            }

            spawned.add();
            Units.notifyUnitSpawn(spawned);
        }

        if (killShooter && owner instanceof Healthc h && !h.dead()) {
            h.kill();
        }
        return null;
    }
}
