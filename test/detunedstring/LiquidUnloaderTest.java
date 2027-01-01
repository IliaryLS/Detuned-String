package detunedstring;

import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

import static mindustry.content.Liquids.cryofluid;
import static mindustry.content.Liquids.water;

/** Exercise the loaded mod through native building configuration and liquid interfaces. */
public final class LiquidUnloaderTest {
    private LiquidUnloaderTest() {}

    public static void run() throws Exception {
        Block unloader = Vars.content.block("detuned-string-liquid-unloader");
        check(unloader != null && unloader.size == 1 && !unloader.rotate && unloader.configurable,
            "expected a configurable, non-rotating 1x1 unloader");
        filters(unloader);
        balancedFactories(unloader);
        storagePriority(unloader);
        directionAndTeams(unloader);
        sharedCores(unloader);
        splitter();
    }

    private static void splitter() throws Exception {
        Block block = Vars.content.block("detuned-string-copper-junction");
        var steam = Vars.content.liquid("detuned-string-steam-water");
        check(block instanceof mindustry.world.blocks.liquid.LiquidBlock && block.configurable
            && block.rotate && steam != null && block.liquidCapacity == 80, "splitter properties");
        for (int rotation = 0; rotation < 4; rotation++) {
            McvBehaviorTest.resetWorld();
            Building split = place(block, 10, 10, Team.sharded);
            split.rotation = rotation;
            check(split.config() == steam, "legacy steam axis");
            Building[] outlets = new Building[4];
            for (int i = 0; i < 4; i++) {
                var offset = arc.math.geom.Geometry.d4(i);
                outlets[i] = place(Blocks.conduit, 10 + offset.x, 10 + offset.y, Team.sharded);
                outlets[i].rotation = i;
            }
            split.configured(null, cryofluid);
            roundTrip(split);
            for (var liquid : new mindustry.type.Liquid[]{cryofluid, water, steam}) {
                check(split.acceptLiquid(outlets[0], liquid), "refused connected pipe");
                split.handleLiquid(outlets[0], liquid, 12f);
            }
            split.enabled = false;
            split.update();
            close(split.liquids.get(steam), 12, "disabled flow");
            split.enabled = true;
            split.update();
            for (var liquid : new mindustry.type.Liquid[]{cryofluid, water, steam}) {
                float total = split.liquids.get(liquid);
                for (int i = 0; i < 4; i++) {
                    float amount = outlets[i].liquids.get(liquid);
                    boolean straight = (i & 1) == (rotation & 1);
                    if (straight) check((amount > 0) == (liquid == cryofluid), "incorrect straight output");
                    if (!straight) {
                        check(amount == 0 || liquid != cryofluid, "selected liquid escaped on side");
                        check(outlets[i].liquids.currentAmount() > 0f, "empty side output");
                        check(split.canDumpLiquid(outlets[i], liquid) == (liquid != cryofluid), "side filter");
                    }
                    total += amount;
                }
                close(total, 12, "splitter converted or lost liquid");
            }
            split.configured(null, null);
            check(split.config() == steam, "clear must restore steam");
            var enemy = place(Blocks.conduit, 11, 10, Team.crux);
            check(!split.acceptLiquid(enemy, steam) && !split.canDumpLiquid(enemy, steam), "hostile transfer");
            var legacy = new ByteArrayOutputStream();
            var data = new DataOutputStream(legacy);
            data.writeFloat(.45f);
            data.writeFloat(.75f);
            data.writeInt(12345);
            split.configured(null, water);
            var input = new DataInputStream(new ByteArrayInputStream(legacy.toByteArray()));
            split.read(new Reads(input), (byte)0);
            check(split.config() == steam && input.readInt() == 12345, "old crafter record boundary");
        }
        System.out.println("[PASS] Liquid splitter rotations, filters, conservation, enemy, disable and save migration");
    }

    private static void filters(Block unloader) throws Exception {
        McvBehaviorTest.resetWorld();
        Building mixer = place(Blocks.cryofluidMixer, 8, 10, Team.sharded);
        Building pump = place(unloader, 10, 10, Team.sharded);
        Building cold = place(Blocks.conduit, 10, 11, Team.sharded);
        cold.rotation = 1;
        Building pipe = place(Blocks.conduit, 10, 9, Team.sharded);
        pipe.rotation = 3;
        cold.liquids.add(cryofluid, 1f);
        pipe.liquids.add(water, 1f);
        mixer.liquids.add(cryofluid, 8f);
        mixer.liquids.add(water, 8f);
        check(pump.config() == null, "new unloader unexpectedly filtered");
        pump.update();
        close(pipe.liquids.get(water) + cold.liquids.get(cryofluid), 4, "wildcard flow per tick");
        pump.update();
        close(pipe.liquids.get(water), 3, "wildcard missed water");
        close(cold.liquids.get(cryofluid), 3, "wildcard missed cryofluid");

        pump.configured(null, cryofluid);
        roundTrip(pump);
        pump.update();
        pump.update();
        close(cold.liquids.get(cryofluid), 7, "selected liquid flow");
        close(mixer.liquids.get(cryofluid), 2, "mixer debit");
        close(mixer.liquids.get(water), 6, "filtered water extraction");
        pump.configured(null, null);
        check(pump.config() == null, "clear did not restore wildcard mode");
        roundTrip(pump);
        pump.update();
        pump.update();
        close(pipe.liquids.get(water), 5, "cleared filter missed water");
        close(cold.liquids.get(cryofluid), 9, "cleared filter missed cryofluid");
        close(pipe.liquids.get(cryofluid), 0, "mixed cryofluid into water");

        pump.configured(null, water);
        pipe.liquids.clear();
        pipe.liquids.add(water, pipe.block.liquidCapacity - .25f);
        pump.update();
        pump.update();
        close(cold.liquids.get(water), 0, "mixed water into cryofluid");
        close(pipe.liquids.get(water), pipe.block.liquidCapacity, "overfilled pipe");
        close(mixer.liquids.get(water), 3.75, "partial or blocked output lost stock");
        System.out.println("[PASS] Liquid rotation, filter persistence, clearing and partial pipe capacity");
    }

    private static void roundTrip(Building pump) {
        Object selected = pump.config();
        var bytes = new ByteArrayOutputStream();
        pump.writeAll(new Writes(new DataOutputStream(bytes)));
        pump.configured(null, water);
        pump.readAll(new Reads(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))), pump.version());
        check(pump.config() == selected, "saved liquid filter changed on reload");
    }

    private static void balancedFactories(Block unloader) throws Exception {
        McvBehaviorTest.resetWorld();
        Building mixer = place(Blocks.cryofluidMixer, 8, 10, Team.sharded);
        Building pump = place(unloader, 10, 10, Team.sharded);
        Building press = place(Blocks.multiPress, 12, 10, Team.sharded);
        // The press holds less water in absolute terms but has a higher fill ratio.
        float a = mixer.block.liquidCapacity, b = press.block.liquidCapacity;
        mixer.liquids.add(water, a * .5f);
        press.liquids.add(water, b * .5f + 1f);
        pump.configured(null, water);
        double ratio = .5 + 1.0 / (a + b);
        for (int i = 0; i < 10; i++) {
            pump.update();
            close(mixer.liquids.get(water), ratio * a, "large factory fill ratio or oscillation");
            close(press.liquids.get(water), ratio * b, "small factory fill ratio or oscillation");
        }
        System.out.println("[PASS] Liquid balance between unequal factory capacities without oscillation");
    }

    private static void storagePriority(Block unloader) throws Exception {
        McvBehaviorTest.resetWorld();
        // The 3x3 tank must touch the first unloader but not the one at (11,10).
        Building tank = place(Blocks.liquidTank, 9, 8, Team.sharded);
        Building pump = place(unloader, 10, 10, Team.sharded);
        Building mixer = place(Blocks.cryofluidMixer, 8, 10, Team.sharded);
        Building pipe = place(Blocks.conduit, 11, 10, Team.sharded);
        tank.liquids.add(water, 3f);
        mixer.liquids.add(water, 20f);
        pump.configured(null, water);
        pump.update();
        close(tank.liquids.get(water), 1, "tank did not take precedence over fuller mixer");
        close(mixer.liquids.get(water), 20, "bidirectional factory preferred to one-way pipe");
        close(pipe.liquids.get(water), 2, "one-way pipe skipped");

        Vars.world.tile(8, 10).setAir();
        Building second = place(unloader, 11, 10, Team.sharded);
        check(!second.proximity.contains(tank, true), "second unloader directly touches the supplier");
        Building end = place(Blocks.conduit, 12, 10, Team.sharded);
        pump.update();
        second.update();
        close(tank.liquids.get(water), 1, "adjacent unloader accepted stock");
        close(end.liquids.get(water), 0, "chained two unloaders");

        Vars.world.tile(12, 10).setAir();
        Building container = place(Blocks.liquidContainer, 11, 10, Team.sharded);
        pump.update();
        close(container.liquids.get(water), 0, "container accepted unloading");
        tank.liquids.clear();
        container.liquids.add(water, 4f);
        pump.update();
        close(tank.liquids.get(water), 0, "tank accepted unloading");
        Building outlet = place(Blocks.conduit, 10, 11, Team.sharded);
        outlet.rotation = 1;
        pump.update();
        close(container.liquids.get(water), 2, "failed to draw from container");
        close(outlet.liquids.get(water), 2, "failed to turn from east to north");
        System.out.println("[PASS] Liquid storage priority, source-only tanks and no unloader chains");
    }

    private static void directionAndTeams(Block unloader) throws Exception {
        McvBehaviorTest.resetWorld();
        Building tank = place(Blocks.liquidTank, 8, 10, Team.sharded);
        Building pump = place(unloader, 10, 10, Team.sharded);
        tank.liquids.add(water, 7f);
        pump.configured(null, water);
        Building pipe = place(Blocks.conduit, 11, 10, Team.sharded);
        pipe.rotation = 2;
        pump.update();
        close(tank.liquids.get(water), 7, "backwards pipe accepted output");
        place(Blocks.conduit, 11, 10, Team.crux);
        pump.update();
        close(tank.liquids.get(water), 7, "enemy pipe accepted output");

        Building sink = place(Blocks.conduit, 12, 10, Team.sharded);
        place(Blocks.liquidJunction, 11, 10, Team.crux);
        pump.update();
        close(tank.liquids.get(water), 7, "crossed an enemy junction");
        Building junction = place(Blocks.liquidJunction, 11, 10, Team.sharded);
        pump.update();
        close(sink.liquids.get(water), 2, "junction did not forward to pipe");
        close(junction.liquids.get(water), 0, "stock stranded inside junction");
        close(tank.liquids.get(water), 5, "tank debit");
        Building hostile = place(Blocks.liquidTank, 8, 10, Team.crux);
        hostile.liquids.add(water, 6f);
        pump.update();
        close(hostile.liquids.get(water), 6, "theft from enemy tank");
        close(sink.liquids.get(water), 2, "enemy water reached pipe");
        Vars.world.tile(8, 10).setAir();
        Building inlet = place(Blocks.conduit, 10, 11, Team.sharded);
        inlet.rotation = 1;
        inlet.liquids.add(water, 4f);
        pump.update();
        close(inlet.liquids.get(water), 4, "drew against pipe flow");
        inlet.rotation = 3;
        pump.update();
        close(inlet.liquids.get(water), 2, "forward input pipe ignored");
        close(sink.liquids.get(water), 4, "pipe input did not turn through junction");
        System.out.println("[PASS] Pipe orientation, friendly liquid junctions and team isolation");
    }

    private static void sharedCores(Block unloader) throws Exception {
        McvBehaviorTest.resetWorld();
        Block marine = Vars.content.block("detuned-string-core-marine");
        for (int x = 2; x <= 24; x++) for (int y = 8; y <= 24; y++) {
            Vars.world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        }
        Building source = place(marine, 4, 10, Team.sharded);
        Building port = place(marine, 18, 10, Team.sharded);
        Building other = place(marine, 18, 20, Team.crux);
        source.handleLiquid(place(Blocks.conduit, 3, 10, Team.sharded), water, 5f);
        close(port.sense(water), 5, "remote core cannot see shared stock");
        close(other.sense(water), 0, "shared stock visible across teams");
        other.handleLiquid(place(Blocks.conduit, 17, 20, Team.crux), water, 3f);

        Building pump = place(unloader, 20, 10, Team.sharded);
        Building pipe = place(Blocks.conduit, 21, 10, Team.sharded);
        pump.configured(null, water);
        boolean allowed = Vars.state.rules.allowCoreUnloaders;
        try {
            Vars.state.rules.allowCoreUnloaders = false;
            pump.update();
            close(source.sense(water), 5, "disabled core unloading drained stock");
            close(pipe.liquids.get(water), 0, "disabled core unloading supplied pipe");
            Vars.state.rules.allowCoreUnloaders = true;
            for (int i = 0; i < 4; i++) pump.update();
        } finally {
            Vars.state.rules.allowCoreUnloaders = allowed;
        }
        close(pipe.liquids.get(water), 5, "remote stock extraction or exhaustion");
        close(source.sense(water), 0, "source retained withdrawn liquid");
        close(port.sense(water), 0, "remote balance stale after withdrawal");
        Building mixer = place(Blocks.cryofluidMixer, 21, 10, Team.sharded);
        mixer.liquids.add(water, 4f);
        pump.update();
        close(port.sense(water), 0, "core accepted unloading");
        close(mixer.liquids.get(water), 4, "drained mixer into core");

        Building hostile = place(unloader, 20, 20, Team.sharded);
        Building drain = place(Blocks.conduit, 21, 20, Team.sharded);
        hostile.configured(null, water);
        hostile.update();
        close(other.sense(water), 3, "enemy core balance changed");
        close(drain.liquids.get(water), 0, "withdrew from enemy core");
        System.out.println("[PASS] Remote marine-core liquid withdrawal, depletion and isolated enemy balance");
    }

    private static Building place(Block block, int x, int y, Team team) {
        Vars.world.tile(x, y).setBlock(block, team, 0);
        return Vars.world.build(x, y);
    }

    private static void close(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < .0001, message + ", expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("Liquid unloader: " + message);
    }
}
