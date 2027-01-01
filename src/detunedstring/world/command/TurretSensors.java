package detunedstring.world.command;

import detunedstring.world.blocks.defense.PeregrineTurretBlock;
import mindustry.gen.Player;
import mindustry.logic.GlobalVars;
import mindustry.logic.LAccess;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;

/** Expose the order issuer to mlog without assigning a player to the turret's
 * BlockUnit. That would detach their real unit and break multi-turret orders. */
final class TurretSensors {
    private TurretSensors() {}

    private static Player issuer(TurretBuild build) {
        if (build.tile == null) return null;
        var order = BuildingCommandSystem.getTurretOrder(build);
        if (order == null || order.issuer == null || order.issuer.team() != build.team
            || build.controlled() || !BuildingCommandSystem.selectable(build)) return null;
        return order.issuer;
    }

    private static double control(TurretBuild build, LAccess access, double original) {
        if (access != LAccess.controlled || build.controlled()) return original;
        if (issuer(build) != null) return GlobalVars.ctrlPlayer;
        return build.logicControlled() ? GlobalVars.ctrlProcessor : original;
    }

    private static Object controller(TurretBuild build, LAccess access, Object original) {
        if (access != LAccess.controller) return original;
        Player player = issuer(build);
        // Logic sees a player's unit. Raw Player instances are not Senseable.
        if (player == null) return original;
        return player.dead() ? null : player.unit();
    }

    /** The concrete build owns ammo, serialization and update behavior. Only
     * decorate known exact factories, leaving third-party subclasses intact. */
    static void install(Turret block) {
        Class<?> type = block.buildType.get().getClass();
        if (type == ItemTurret.ItemTurretBuild.class) {
            block.buildType = () -> ((ItemTurret)block).new ItemTurretBuild() {
                @Override public boolean isCommandable() { return super.isCommandable() && BuildingCommandSystem.selectable(this); }
                @Override public double sense(LAccess a) { return TurretSensors.control(this, a, super.sense(a)); }
                @Override public Object senseObject(LAccess a) { return TurretSensors.controller(this, a, super.senseObject(a)); }
            };
        }
        else if (type == PowerTurret.PowerTurretBuild.class) {
            block.buildType = () -> ((PowerTurret)block).new PowerTurretBuild() {
                @Override public boolean isCommandable() { return super.isCommandable() && BuildingCommandSystem.selectable(this); }
                @Override public double sense(LAccess a) { return TurretSensors.control(this, a, super.sense(a)); }
                @Override public Object senseObject(LAccess a) { return TurretSensors.controller(this, a, super.senseObject(a)); }
            };
        }
        else if (type == LiquidTurret.LiquidTurretBuild.class) {
            block.buildType = () -> ((LiquidTurret)block).new LiquidTurretBuild() {
                @Override public boolean isCommandable() { return super.isCommandable() && BuildingCommandSystem.selectable(this); }
                @Override public double sense(LAccess a) { return TurretSensors.control(this, a, super.sense(a)); }
                @Override public Object senseObject(LAccess a) { return TurretSensors.controller(this, a, super.senseObject(a)); }
            };
        }
        else if (type == ContinuousTurret.ContinuousTurretBuild.class) {
            block.buildType = () -> ((ContinuousTurret)block).new ContinuousTurretBuild() {
                @Override public boolean isCommandable() { return super.isCommandable() && BuildingCommandSystem.selectable(this); }
                @Override public double sense(LAccess a) { return TurretSensors.control(this, a, super.sense(a)); }
                @Override public Object senseObject(LAccess a) { return TurretSensors.controller(this, a, super.senseObject(a)); }
            };
        }
        else if (type == ContinuousLiquidTurret.ContinuousLiquidTurretBuild.class) {
            block.buildType = () -> ((ContinuousLiquidTurret)block).new ContinuousLiquidTurretBuild() {
                @Override public boolean isCommandable() { return super.isCommandable() && BuildingCommandSystem.selectable(this); }
                @Override public double sense(LAccess a) { return TurretSensors.control(this, a, super.sense(a)); }
                @Override public Object senseObject(LAccess a) { return TurretSensors.controller(this, a, super.senseObject(a)); }
            };
        }
        else if (type == LaserTurret.LaserTurretBuild.class) {
            block.buildType = () -> ((LaserTurret)block).new LaserTurretBuild() {
                @Override public boolean isCommandable() { return super.isCommandable() && BuildingCommandSystem.selectable(this); }
                @Override public double sense(LAccess a) { return TurretSensors.control(this, a, super.sense(a)); }
                @Override public Object senseObject(LAccess a) { return TurretSensors.controller(this, a, super.senseObject(a)); }
            };
        }
        else if (type == PayloadAmmoTurret.PayloadTurretBuild.class) {
            block.buildType = () -> ((PayloadAmmoTurret)block).new PayloadTurretBuild() {
                @Override public boolean isCommandable() { return super.isCommandable() && BuildingCommandSystem.selectable(this); }
                @Override public double sense(LAccess a) { return TurretSensors.control(this, a, super.sense(a)); }
                @Override public Object senseObject(LAccess a) { return TurretSensors.controller(this, a, super.senseObject(a)); }
            };
        }
        else if (type == PeregrineTurretBlock.PeregrineTurretBuild.class) {
            block.buildType = () -> ((PeregrineTurretBlock)block).new PeregrineTurretBuild() {
                @Override public boolean isCommandable() { return super.isCommandable() && BuildingCommandSystem.selectable(this); }
                @Override public double sense(LAccess a) { return TurretSensors.control(this, a, super.sense(a)); }
                @Override public Object senseObject(LAccess a) { return TurretSensors.controller(this, a, super.senseObject(a)); }
            };
        }
        else if (type == Turret.TurretBuild.class) {
            block.buildType = () -> ((Turret)block).new TurretBuild() {
                @Override public boolean isCommandable() { return super.isCommandable() && BuildingCommandSystem.selectable(this); }
                @Override public double sense(LAccess a) { return TurretSensors.control(this, a, super.sense(a)); }
                @Override public Object senseObject(LAccess a) { return TurretSensors.controller(this, a, super.senseObject(a)); }
            };
        }
    }
}
