package detunedstring;

import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.entities.Units;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.blocks.power.PowerGenerator;

import java.io.File;

import static mindustry.Vars.*;

public final class OceanCurrentTest {
    private static Block generator, marine;

    public static void main(String[] args) throws Exception {
        HeadlessTestEnv.bootstrap(new File(args[0]), "headless-current-test");
        generator = content.block("detuned-string-current-generator");
        marine = content.block("detuned-string-core-marine");
        check(generator.getClass().getSimpleName().equals("CurrentGenerator") && generator.size == 1, "native block");
        var thermal = (PowerGenerator)Blocks.combustionGenerator;
        check(generator.requirements.length == thermal.requirements.length, "combustion cost");
        for (int i = 0; i < generator.requirements.length; i++) {
            var stack = generator.requirements[i];
            check(stack.item == thermal.requirements[i].item && stack.amount == thermal.requirements[i].amount,
                "unexpected material " + stack);
        }
        reset();
        water(0, 4, 63, 6);
        water(0, 16, 63, 44);
        water(22, 50, 42, 60);
        state.tick = 0;
        check(Build.validPlace(generator, Team.sharded, 32, 5, 0), "deep water placement");
        check(!generator.canPlaceOn(world.tile(4, 14), Team.sharded, 0), "dry placement");
        Building strait = place(generator, 32, 5), open = place(generator, 32, 30);
        Building pond = place(generator, 32, 55);
        double total = 0d;
        float peak = 0f;
        for (int i = 0; i < 24000; i++) {
            state.tick = i * 3600d;
            float power = output(open) * 60f;
            check(power >= 23.999f && power <= 48.001f, "open sea output " + power);
            total += power;
            peak = Math.max(peak, output(strait) * 60f);
        }
        check(Math.abs(total / 24000d - thermal.powerProduction * 60f * .6f) < .01, "mean power vs combustion");
        check(peak > thermal.powerProduction * 60f && peak <= 69.61f, "strait peak");
        System.out.printf("[PASS] Matched combustion costs, ocean mean %.3f/s, channel peak %.3f/s%n", total / 24000d, peak);
        state.tick = 0;
        float sea = output(open), lake = output(pond);
        check(output(strait) > sea * 1.28f && lake < sea * .4f && lake > 0f, "channel and lake strength");
        open.tile.setFloor(content.block("detuned-string-seawater").asFloor());
        check(output(open) < sea * .8f, "Chorda shallows");
        open.tile.setFloor(content.block("detuned-string-deep-seawater").asFloor());
        close(output(open), sea, "Chorda deep sea");
        open.tile.setFloor(Blocks.slag.asFloor());
        check(output(open) == 0f, "liquid other than water");
        open.tile.setFloor(Blocks.deepwater.asFloor());
        water(0, 55, 21, 55);
        check(output(pond) > lake * 2f, "floor changes must reconnect bay");
        world.tile(12, 55).setFloor(Blocks.stone.asFloor());
        close(output(pond), lake, "closed lake");
        System.out.println("[PASS] Deep ocean, strait, changing coastline, enclosed lake and invalid terrain");

        Building east = place(generator, 33, 5);
        boolean flood = output(east) < output(strait);
        Building up = flood ? strait : east, down = flood ? east : strait;
        close(output(down), output(up) * .75f, "adjacent turbine wake");
        up.enabled = false;
        close(output(up), 0f, "disabled");
        float unblocked = output(down);
        up.enabled = true;
        close(output(up), unblocked, "identical undisturbed power");
        Building across = place(generator, up.tileX(), 6);
        float alongside = output(across);
        up.enabled = false;
        close(output(across), alongside, "cross-stream array");
        up.enabled = true;
        int dir = flood ? 1 : -1;
        int x = up.tileX();
        across.tile.setAir();
        down.tile.setAir();
        Building far = place(generator, x + 5 * dir, 5);
        close(output(far), unblocked * .95f, "last wake tile");
        far.tile.setAir();
        Building clear = place(generator, x + 6 * dir, 5);
        close(output(clear), unblocked, "wake cutoff");
        clear.tile.setAir();
        down = place(generator, x + dir, 5);
        boolean reversed = false;
        for (int i = 1; i < 40; i++) {
            state.tick = i * 1800;
            if (output(up) < output(down)) {
                close(output(up), output(down) * .75f, "ebb wake");
                reversed = true;
                break;
            }
        }
        check(reversed, "no tidal reversal");
        float recovered = output(down);
        down.tile.setAir();
        close(output(up), recovered, "removing generator restores power");
        world.tile(x + dir, 5).setBlock(generator, Team.crux);
        close(output(up), recovered, "foreign generator leaked into field");
        up.power.graph.update();
        close(up.power.graph.getPowerProduced(), recovered, "power graph");
        System.out.println("[PASS] Projection, spacing, reversal, shutdown, removal, teams and power graph");

        state.tick = 0;
        Building core = place(marine, 20, 30);
        float normal = core.getPowerProduction();
        check(normal >= .5f && normal <= 1.5f, "marine power");
        core.tile.setFloor(Blocks.water.asFloor());
        check(core.getPowerProduction() < normal, "marine intake uses full footprint");
        world.tile(21,31).setFloor(Blocks.stone.asFloor());
        check(core.getPowerProduction() == 0f, "partially beached core");
        reset();
        water(0, 0, 63, 63);
        close(output(place(generator, 32, 5)), sea, "world reset cleared channel");
        System.out.println("[PASS] Marine intake and world reset");
        checkPowerAndTargeting();
        checkShells();
    }

    private static void checkShells() {
        reset();
        water(10, 10, 11, 10);
        Building turbine = place(generator, 10, 10);
        Building wall = place(Blocks.copperWall, 13, 10);
        check(generator.underBullets, "missile AI must ignore the low turbine");
        var gun = UnitTypes.risso.weapons.first().bullet;
        for (int aim : new int[]{13, 10, -1}) {
            var shell = gun.create(null, Team.crux, 7 * tilesize, turbine.y, 0f);
            shell.aimTile = aim < 0 ? null : world.tile(aim, 10);
            shell.aimX = aim < 0 ? -1f : aim * tilesize;
            shell.aimY = aim < 0 ? -1f : turbine.y;
            float health = wall.health;
            shell.tileRaycast(7, 10, 12, 10);
            check(shell.isAdded() && turbine.health == turbine.maxHealth, "turbine intercepted shell " + aim);
            shell.tileRaycast(12, 10, 15, 10);
            check(!shell.isAdded() && wall.health < health, "shell failed to reach target behind turbine");
        }
        System.out.println("[PASS] Naval fire passes through a turbine with a distant, direct or missing aim point");
    }

    private static void checkPowerAndTargeting() {
        reset();
        water(10, 10, 11, 10);
        Building node = place(Blocks.powerNode, 15, 10);
        Building first = place(generator, 11, 10);
        first.placed();
        check(first.power.links.contains(node.pos()) && node.power.links.contains(first.pos())
            && node.power.graph == first.power.graph, "generator did not auto-link to node");

        Building second = place(generator, 10, 10);
        second.placed();
        Building battery = place(Blocks.battery, 9, 10);
        check(second.power.graph == node.power.graph && battery.power.graph == node.power.graph
            && second.power.links.isEmpty(), "array should conduct without a second node link");
        float generated = output(first) + output(second);
        float stored = battery.power.graph.getBatteryStored();
        battery.power.graph.update();
        check(generated > 0f, "no current generation");
        close(battery.power.graph.getBatteryStored(), stored + generated, "adjacent battery charge");

        check(Units.findEnemyTile(Team.crux, first.x, first.y, 60f, b -> b == node) == node,
            "enemy search must see the power node");
        check(Units.findEnemyTile(Team.crux, first.x, first.y, 60f, b -> b.block == generator) == null,
            "enemy search targeted a current generator");
        check(generator.configurable, "player must still be able to inspect currents");

        reset();
        water(10, 10, 10, 10);
        first = place(generator, 10, 10);
        first.placed();
        Building laterNode = place(Blocks.powerNode, 15, 10);
        laterNode.placed();
        check(laterNode.power.links.contains(first.pos()) && first.power.graph == laterNode.power.graph,
            "new node did not auto-link to existing generator");
        System.out.println("[PASS] Node auto-link in both orders, adjacent conduction and enemy targeting");
    }

    private static void reset() {
        HeadlessTestEnv.resetWorld(64, 64);
    }

    private static void water(int x0, int y0, int x1, int y1) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) {
            world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        }
    }

    private static Building place(Block block, int x, int y) {
        world.tile(x, y).setBlock(block, Team.sharded);
        return world.build(x, y);
    }

    private static float output(Building b) {
        b.updateTile();
        return b.getPowerProduction();
    }

    private static void close(float a, float b, String why) {
        check(Math.abs(a - b) < .001f, why + " " + a + " vs " + b);
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }
}
