package detunedstring.ai;

import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.util.Time;
import detunedstring.type.DetunedMcvUnitType;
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
    private static final Vec2 tmpPath = new Vec2();
    public float deployTimer = 0f;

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

        if (!unit.within(target, McvSystem.DEPLOY_AIM_RANGE)) {
            if (Vars.controlPath != null) {
                tmpPath.set(target);
                ControlPathfinder.PathfindResult res = Vars.controlPath.getPathPosition(unit, target, tmpPath);
                if (res.move) {
                    moveTo(res.dest, 4f);
                } else if (!res.unreachable) {
                    moveTo(target, 4f);
                }
            } else {
                moveTo(target, 4f);
            }
            deployTimer = 0f;
            McvSystem.clearDeployPreview(unit);
            return;
        }

        // In range: snap to target blueprint tile and charge deployment
        int tx = McvSystem.anchorTileX(target.x, coreBlock.size);
        int ty = McvSystem.anchorTileY(target.y, coreBlock.size);
        float holdTicks = (unit.type instanceof DetunedMcvUnitType mt && mt.deployHoldSeconds > 0f)
            ? mt.deployHoldSeconds * 60f
            : McvSystem.DEPLOY_HOLD_TICKS;

        if (McvSystem.canDeployAt(unit.team, coreBlock, tx, ty, unit)) {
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
}
