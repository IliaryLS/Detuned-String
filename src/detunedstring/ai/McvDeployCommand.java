package detunedstring.ai;

import arc.Core;
import arc.scene.style.TextureRegionDrawable;
import detunedstring.DetunedStringMod;
import mindustry.ai.UnitCommand;
import mindustry.gen.Icon;

/**
 * Registers the dedicated RTS "Deploy Core" command for MCV units.
 */
public final class McvDeployCommand {
    private static final String DEPLOY_ICON = DetunedStringMod.name("mcv-deploy");
    public static final String PACK_ICON = DetunedStringMod.name("mcv-pack");
    public static UnitCommand deployCommand;

    private McvDeployCommand() {}

    public static void load() {
        if (deployCommand != null) return;
        deployCommand = new UnitCommand("mcv-deploy", DEPLOY_ICON, u -> new McvDeployAI());
        deployCommand.switchToMove = false;
        deployCommand.drawTarget = true;
        // A move waypoint is not a confirmed blueprint. InputHandler clears it on command switches.
        deployCommand.resetTarget = true;
        deployCommand.exactArrival = true;
    }

    /** PlacementFragment looks up unit commands by icon key after the client atlas is ready. */
    public static void loadIcons() {
        Icon.icons.put(DEPLOY_ICON, new TextureRegionDrawable(Core.atlas.find(DEPLOY_ICON)));
        Icon.icons.put(PACK_ICON, new TextureRegionDrawable(Core.atlas.find(PACK_ICON)));
    }
}
