package detunedstring;

import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;

/** Exercises the deployed marine core with vanilla node links and battery dispatch. */
public final class MarineCorePowerTest {
    private MarineCorePowerTest() {}

    public static void run() throws Exception {
        McvBehaviorTest.resetWorld();
        Block marine = Vars.content.block("detuned-string-core-marine");
        close(Vars.content.unit("detuned-string-breeze").health, 1100f, "vehicle health");
        Building dry = place(marine, 4, 5);
        dry.updateTile();
        close(dry.getPowerProduction(), 0f, "dry core output");
        dry.power.graph.update();
        close(dry.power.graph.getBatteryStored(), 0f, "dry core charge");

        for (int x = 9; x <= 12; x++) for (int y = 9; y <= 12; y++) {
            Vars.world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        }
        Building node = place(Blocks.powerNode, 15, 10);
        Building core = place(marine, 10, 10);
        core.placed();
        close(core.maxHealth, 1800f, "core health");
        check(core.power.links.contains(node.pos()) && node.power.links.contains(core.pos())
            && core.power.graph == node.power.graph, "core did not automatically link to the power node");
        close(core.power.graph.getBatteryStored(), 0f, "initial charge");
        for (int tick = 0; tick < 60; tick++) {
            charge(core);
        }

        // The vanilla shield draws 5 power per tick, more than the current can supply.
        Building load = place(Blocks.shieldProjector, 17, 10);
        load.updateConsumption();
        discharge(core, load);
        float stored = core.power.graph.getBatteryStored();
        core.enabled = false;
        core.updateTile();
        core.power.graph.update();
        close(core.getPowerProduction(), 0f, "disabled output");
        // PowerGraph excludes disabled batteries from getBatteryStored().
        close(core.power.status * marine.consPower.capacity, stored, "disabled battery changed");
        close(load.power.status, 0f, "disabled core supplied the shield");
        core.enabled = true;

        for (int i = 0; i < 3; i++) {
            // Node configuration rebuilds and immediately updates the split graphs.
            node.configured(null, core.pos());
            check(core.power.graph != load.power.graph, "node failed to disconnect");
            charge(core);
            load.power.graph.update();
            close(load.power.status, 0f, "disconnected shield received power");
            node.configured(null, core.pos());
            discharge(core, load);
        }
        System.out.println("[PASS] Marine core current generation, battery dispatch and node reconnection");
    }

    private static Building place(Block block, int x, int y) {
        Vars.world.tile(x, y).setBlock(block, Team.sharded);
        return Vars.world.build(x, y);
    }

    private static void charge(Building core) {
        core.updateTile();
        var graph = core.power.graph;
        float output = core.getPowerProduction();
        check(output >= 0.499f && output <= 1.501f, "unexpected ocean current output " + output);
        close(graph.getTotalBatteryCapacity(), 3000f, "isolated capacity");
        float expected = graph.getBatteryStored() + output;
        graph.update();
        close(graph.getBatteryStored(), expected, "charge after one tick");
    }

    private static void discharge(Building core, Building load) {
        core.updateTile();
        var graph = core.power.graph;
        check(graph == load.power.graph, "shield is outside the core grid");
        close(graph.getTotalBatteryCapacity(), 3000f, "connected capacity");
        close(graph.getPowerProduced(), core.getPowerProduction(), "connected output");
        float demand = graph.getPowerNeeded();
        check(demand > core.getPowerProduction(), "shield must draw from the battery");
        float expected = graph.getBatteryStored() + core.getPowerProduction() - demand;
        graph.update();
        close(graph.getBatteryStored(), expected, "charge after supplying the shield");
        close(load.power.status, 1f, "shield power satisfaction");
    }

    private static void close(float actual, float expected, String message) {
        check(Math.abs(actual - expected) <= 0.001f, message + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("Marine core: " + message);
    }
}
