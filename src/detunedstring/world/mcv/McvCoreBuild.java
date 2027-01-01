package detunedstring.world.mcv;

import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.world.blocks.storage.CoreBlock;

/** Shared command, respawn and defeat behavior for all deployable cores. */
public class McvCoreBuild extends CoreBlock.CoreBuild {
    private boolean explicitlySelected;

    public McvCoreBuild(CoreBlock core) {
        core.super();
    }

    @Override
    public void onControlSelect(Unit unit) {
        // Selecting a specific core must still spawn the player at that building.
        explicitlySelected = true;
        try {
            super.onControlSelect(unit);
        } finally {
            explicitlySelected = false;
        }
    }

    @Override
    public void requestSpawn(Player player) {
        if (explicitlySelected || !McvRespawn.request(player, this)) super.requestSpawn(player);
    }

    @Override
    public void onDestroyed() {
        McvVictory.onCoreDestroyed(team, super::onDestroyed);
    }

    @Override
    public boolean isCommandable() {
        // InputHandler validates the issuing player's team. Vars.player belongs to the host.
        return true;
    }
}
