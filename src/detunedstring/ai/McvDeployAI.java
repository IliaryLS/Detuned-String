package detunedstring.ai;

import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.util.Time;
import detunedstring.world.mcv.McvSystem;
import mindustry.Vars;
import mindustry.ai.ControlPathfinder;
import mindustry.ai.types.CommandAI;
import mindustry.entities.units.AIController;
import mindustry.world.Block;

/**
 * Command AI executed when an MCV is ordered to "Deploy Core".
 * Waits for a placed core blueprint target (targetPos != null), pathfinds to it
 * using ControlPathfinder, holds briefly while validating terrain/obstacles,
 * then unfolds into its matching core block.
 */
public class McvDeployAI extends AIController {
    private final Vec2 center = new Vec2();
    private final Vec2 steering = new Vec2();
    public float deployTimer = 0f;
    private int chargingX, chargingY;

    @Override
    public void updateMovement() {
        if (unit == null || unit.dead || (Vars.net != null && Vars.net.client())) return;
        Block coreBlock = McvSystem.coreForUnit(unit.type);
        if (coreBlock == null) return;

        CommandAI cmd = unit.isCommandable() ? unit.command() : null;
        Vec2 target = (cmd != null && cmd.targetPos != null) ? cmd.targetPos : null;

        // Wait for player to place a core blueprint; never auto-deploy in place without targetPos.
        if (target == null) {
            deployTimer = 0f;
            McvSystem.clearDeployPreview(unit);
            return;
        }

        int tx = McvSystem.anchorTileX(target.x, coreBlock.size);
        int ty = McvSystem.anchorTileY(target.y, coreBlock.size);
        center.set(tx * Vars.tilesize + coreBlock.offset, ty * Vars.tilesize + coreBlock.offset);
        if (!unit.within(center, McvSystem.DEPLOY_CENTER_TOLERANCE)) {
            driveToCenter();
            deployTimer = 0f;
            McvSystem.clearDeployPreview(unit);
            return;
        }

        unit.vel.setZero();
        float holdTicks = McvSystem.deployHoldTicks(unit);
        if (tx != chargingX || ty != chargingY) {
            chargingX = tx;
            chargingY = ty;
            deployTimer = 0f;
        }

        if (McvSystem.canDeployAt(unit.team, coreBlock, tx, ty, unit)) {
            // Correct only the last fraction of a pixel, after reaching the footprint by movement.
            unit.set(center);
            deployTimer += Time.delta;
            float progress = Mathf.clamp(deployTimer / holdTicks);
            McvSystem.recordDeployPreview(unit, tx, ty, coreBlock.size, true, progress);
            if (deployTimer >= holdTicks) {
                deployTimer = 0f;
                McvSystem.clearDeployPreview(unit);
                McvSystem.deployMcv(unit, tx, ty);
            }
        } else {
            deployTimer = 0f;
            McvSystem.recordDeployPreview(unit, tx, ty, coreBlock.size, false, 0f);
        }
    }

    private void driveToCenter() {
        Vec2 waypoint = center;
        // Within the last tile, steer directly to the exact center, including even-size offsets.
        if (Vars.controlPath != null && !unit.within(center, Vars.tilesize)) {
            ControlPathfinder.PathfindResult path = Vars.controlPath.getPathPosition(unit, center);
            if (path.move) {
                waypoint = path.dest;
            } else if (path.unreachable) {
                unit.approach(steering.setZero());
                return;
            }
        }

        // Tracked units normally keep driving while turning. Brake first to avoid circling
        // a nearby blueprint, then slow down over the last few world units.
        float heading = unit.angleTo(waypoint);
        unit.lookAt(heading);
        float speed = Math.min(unit.speed(), unit.dst(center) / Math.max(3f, Time.delta));
        if (!unit.type.omniMovement && !Angles.within(unit.rotation, heading, 5f)) speed = 0f;
        unit.approach(steering.trns(heading, speed));
    }
}
