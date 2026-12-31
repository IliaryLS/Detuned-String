package detunedstring.ai;

import mindustry.ai.UnitCommand;

/**
 * Registers the dedicated RTS "Deploy Core" command for MCV units.
 */
public final class McvDeployCommand {
    public static UnitCommand deployCommand;

    private McvDeployCommand() {}

    public static void load() {
        if (deployCommand != null) return;
        deployCommand = new UnitCommand("mcv-deploy", "home", u -> new McvDeployAI());
        deployCommand.switchToMove = false;
        deployCommand.drawTarget = true;
        deployCommand.resetTarget = false;
        deployCommand.exactArrival = true;
    }
}
