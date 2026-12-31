package detunedstring.ai;

import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.util.Time;
import detunedstring.world.mcv.McvSystem;
import mindustry.Vars;
import mindustry.ai.types.CommandAI;
import mindustry.entities.units.AIController;
import mindustry.world.Block;

/**
 * Command AI executed when an MCV is ordered to "Deploy Core".
 * Drives within deployment range of command.targetPos (or deploys in place if no target is set),
 * holds briefly while validating terrain/obstacles, then deploys into its matching core block.
 */
public class McvDeployAI extends AIController {
    public float deployTimer = 0f;

    @Override
    public void updateMovement() {
        if (unit == null || unit.dead || Vars.net.client()) return;
        Block coreBlock = McvSystem.coreForUnit(unit.type);
        if (coreBlock == null) return;

        CommandAI cmd = unit.command();
        Vec2 target = (cmd != null && cmd.targetPos != null) ? cmd.targetPos : null;

        if (target != null && !unit.within(target, McvSystem.DEPLOY_AIM_RANGE)) {
            moveTo(target, 4f);
            deployTimer = 0f;
            McvSystem.clearDeployPreview(unit);
            return;
        }

        // In range (or deploying in place): hold position and charge deployment
        float aimX = target != null ? target.x : unit.x;
        float aimY = target != null ? target.y : unit.y;
        int tx = McvSystem.anchorTileX(aimX, coreBlock.size);
        int ty = McvSystem.anchorTileY(aimY, coreBlock.size);

        if (McvSystem.canDeployAt(unit.team, coreBlock, tx, ty, unit)) {
            deployTimer += Time.delta;
            float progress = Mathf.clamp(deployTimer / McvSystem.DEPLOY_HOLD_TICKS);
            McvSystem.recordDeployPreview(unit, tx, ty, coreBlock.size, true, progress);
            if (deployTimer >= McvSystem.DEPLOY_HOLD_TICKS) {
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
