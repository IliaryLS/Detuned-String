package detunedstring;

import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.mod.Mods;
import mindustry.type.StatusEffect;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;

import java.io.File;
import java.lang.reflect.Method;

/**
 * Headless Mindustry v160.8 behavioral test suite for native Java Doralia Tiberium
 * Ecology & Mining (attribute-driven assimilation immunity & hover dissolve).
 */
public class DoraliaBehaviorTest {
    private static Block activatedDoralia;
    private static Block oreDoralia;
    private static Block oreNormal;
    private static Block orePoor;
    private static Block oreTrace;
    private static Block resonanceTower;
    private static UnitType doraliaSeed;
    private static UnitType lilium;
    private static UnitType resonanceCrystal;
    private static StatusEffect assimStatus;
    private static StatusEffect dwellStatus;

    private static Method harvestSeedsMethod;
    private static Method stepGlobalAssimMethod;
    private static Method strikeBuildingMethod;
    private static Method clearAllMethod;
    private static Method canDissolveMethod;
    private static Method stepMinersMethod;
    private static Method tryRegrowTileMethod;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: DoraliaBehaviorTest <path-to-DetunedString.jar>");
        }
        Mods.LoadedMod loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-doralia-test-data");

        activatedDoralia = Vars.content.block("detuned-string-activated-doralia");
        oreDoralia = Vars.content.block("detuned-string-ore-doralia");
        oreNormal = Vars.content.block("detuned-string-ore-doralia-normal");
        orePoor = Vars.content.block("detuned-string-ore-doralia-poor");
        oreTrace = Vars.content.block("detuned-string-ore-doralia-trace");
        resonanceTower = Vars.content.block("detuned-string-resonance");
        doraliaSeed = Vars.content.unit("detuned-string-doralia-seed");
        lilium = Vars.content.unit("detuned-string-lilium");
        resonanceCrystal = Vars.content.unit("detuned-string-resonance-crystal");
        assimStatus = Vars.content.statusEffect("detuned-string-assimtherizing");
        dwellStatus = Vars.content.statusEffect("detuned-string-lilium-dwell");

        Class<?> sysClass = loaded.loader.loadClass("detunedstring.world.doralia.DoraliaSystem");
        Class<?> mineClass = loaded.loader.loadClass("detunedstring.world.doralia.DoraliaMiningSystem");

        harvestSeedsMethod = sysClass.getMethod("harvestSeeds");
        stepGlobalAssimMethod = sysClass.getMethod("stepGlobalUnitAssimilation");
        strikeBuildingMethod = sysClass.getMethod("strikeBuilding", Building.class, Building.class, boolean.class);
        clearAllMethod = sysClass.getMethod("clearAll");
        canDissolveMethod = sysClass.getMethod("canDissolveDoralia", Unit.class);
        stepMinersMethod = mineClass.getMethod("stepMiners", boolean.class);
        tryRegrowTileMethod = mineClass.getMethod("tryRegrowTile", Tile.class);

        test1SeedHarvester();
        test2GlobalUnitAssimilationAndImmunityAttribute();
        test3BuildingAssimilationAndProtections();
        test4MiningDepletionLadder();
        test5HoverDissolveAttribute();
        test6OreRegrowthAndMinerProtection();

        System.out.println("ALL 6 DORALIA BEHAVIORAL TESTS PASSED!");
    }

    private static void resetWorld() throws Exception {
        clearAllMethod.invoke(null);
        HeadlessTestEnv.resetWorld(32, 32);
    }

    private static Building place(Block block, int x, int y, Team team) {
        Tile t = Vars.world.tile(x, y);
        t.setBlock(block, team);
        return t.build;
    }

    private static void test1SeedHarvester() throws Exception {
        resetWorld();
        Vars.world.tile(16, 15).setFloor((Floor) Blocks.deepwater);

        Unit seed = doraliaSeed.create(Team.sharded);
        seed.set(15 * Vars.tilesize, 15 * Vars.tilesize);
        seed.add();

        int harvested = (int) harvestSeedsMethod.invoke(null);
        assertEq(harvested, 1, "T1: should harvest 1 seed");
        assertTrue(!seed.isAdded(), "T1: seed must be despawned");

        assertTrue(Vars.world.tile(15, 15).overlay() == oreDoralia, "T1: (15,15) must have ore-doralia");
        assertTrue(Vars.world.tile(14, 15).overlay() == oreDoralia, "T1: (14,15) must have ore-doralia");
        assertTrue(Vars.world.tile(15, 16).overlay() == oreDoralia, "T1: (15,16) must have ore-doralia");
        assertTrue(Vars.world.tile(15, 14).overlay() == oreDoralia, "T1: (15,14) must have ore-doralia");
        assertTrue(Vars.world.tile(16, 15).overlay() != oreDoralia, "T1: deepwater (16,15) must be skipped");

        int nodes = 0;
        for (int x = 13; x <= 17; x++) {
            for (int y = 13; y <= 17; y++) {
                Building b = Vars.world.build(x, y);
                if (b != null && b.block == activatedDoralia && b.team == Team.green) {
                    nodes++;
                }
            }
        }
        assertEq(nodes, 1, "T1: must place exactly 1 activated-doralia node on Team.green");
        System.out.println("[PASS] Test 1: Seed Harvester plants 5-tile cross skipping deepwater + 1 node");
    }

    private static void test2GlobalUnitAssimilationAndImmunityAttribute() throws Exception {
        resetWorld();
        Unit victim = UnitTypes.dagger.create(Team.sharded);
        victim.set(10 * Vars.tilesize, 10 * Vars.tilesize);
        victim.health = victim.maxHealth * 0.15f;
        victim.apply(assimStatus, 600f);
        victim.add();

        // Any unit declaring immunities containing assimtherizing is automatically exempt
        Unit miner = lilium.create(Team.sharded);
        miner.set(12 * Vars.tilesize, 10 * Vars.tilesize);
        miner.health = miner.maxHealth * 0.15f;
        miner.apply(assimStatus, 600f);
        miner.add();

        Unit crystal = resonanceCrystal.create(Team.sharded);
        crystal.set(14 * Vars.tilesize, 10 * Vars.tilesize);
        crystal.health = crystal.maxHealth * 0.15f;
        crystal.apply(assimStatus, 600f);
        crystal.add();

        int converted = (int) stepGlobalAssimMethod.invoke(null);
        assertEq(converted, 1, "T2: only 1 non-immune unit should convert");
        assertTrue(victim.team == Team.green, "T2: low-HP afflicted dagger must convert to Team.green");
        assertTrue(Math.abs(victim.health - victim.maxHealth * 0.5f) < 1f, "T2: converted HP must be 50%");
        assertTrue(victim.getDuration(assimStatus) == 0f, "T2: assimtherizing must be cleared after conversion");
        assertTrue(miner.team == Team.sharded, "T2: lilium (immunities includes assimtherizing) must be exempt");
        assertTrue(crystal.team == Team.sharded, "T2: resonance-crystal (immunities includes assimtherizing) must be exempt");
        System.out.println("[PASS] Test 2: Attribute-driven assimilation immunity (lilium & resonance-crystal exempt)");
    }

    private static void test3BuildingAssimilationAndProtections() throws Exception {
        resetWorld();
        Building node = place(activatedDoralia, 5, 5, Team.green);

        Building wall = place(Blocks.copperWall, 10, 10, Team.sharded);
        wall.health = 10f;
        strikeBuildingMethod.invoke(null, node, wall, false);
        assertTrue(wall.team == Team.green, "T3: low-HP copperWall must assimilate to Team.green");

        Building res = place(resonanceTower, 15, 10, Team.sharded);
        res.health = 10f;
        strikeBuildingMethod.invoke(null, node, res, false);
        assertTrue(res.team != Team.green, "T3: resonance tower must NEVER assimilate to Team.green");

        Building core = place(Blocks.coreShard, 20, 10, Team.sharded);
        core.health = 10f;
        strikeBuildingMethod.invoke(null, node, core, false);
        assertTrue(core.team != Team.green, "T3: core must NEVER assimilate to Team.green");
        System.out.println("[PASS] Test 3: Building assimilation & core/resonance immunity");
    }

    private static void test4MiningDepletionLadder() throws Exception {
        resetWorld();
        Tile t = Vars.world.tile(10, 10);
        t.setOverlay(oreDoralia);

        Unit miner = lilium.create(Team.sharded);
        miner.set(10 * Vars.tilesize, 10 * Vars.tilesize);
        miner.add();
        miner.mineTile(t);

        stepMinersMethod.invoke(null, true);
        assertTrue(t.overlay() == oreNormal, "T4: step 1 must degrade to ore-doralia-normal");
        stepMinersMethod.invoke(null, true);
        assertTrue(t.overlay() == orePoor, "T4: step 2 must degrade to ore-doralia-poor");
        stepMinersMethod.invoke(null, true);
        assertTrue(t.overlay() == oreTrace, "T4: step 3 must degrade to ore-doralia-trace");
        stepMinersMethod.invoke(null, true);
        assertTrue(t.overlay() == Blocks.air, "T4: step 4 must exhaust ore to Blocks.air");
        System.out.println("[PASS] Test 4: Mining depletion ladder (cluster -> normal -> poor -> trace -> air)");
    }

    private static void test5HoverDissolveAttribute() throws Exception {
        resetWorld();
        Building crystal = place(activatedDoralia, 10, 10, Team.green);
        Unit miner = lilium.create(Team.sharded);
        miner.set(12 * Vars.tilesize, 10 * Vars.tilesize); // 2 tiles away (within 5)
        miner.vel.setZero();
        miner.add();

        Unit dagger = UnitTypes.dagger.create(Team.sharded);
        dagger.set(11 * Vars.tilesize, 10 * Vars.tilesize);
        dagger.add();

        assertTrue((boolean) canDissolveMethod.invoke(null, miner), "T5: lilium must expose DoraliaDissolveAbility");
        assertTrue(!(boolean) canDissolveMethod.invoke(null, dagger), "T5: dagger must NOT have DoraliaDissolveAbility");

        // First observation: marks dwell status, does NOT dissolve yet
        stepMinersMethod.invoke(null, true);
        assertTrue(miner.hasEffect(dwellStatus), "T5: 1st hover step must apply lilium-dwell");
        assertTrue(Vars.world.build(10, 10) == crystal, "T5: crystal must survive 1st hover observation");

        // Second observation: dissolves crystal into ore-doralia
        stepMinersMethod.invoke(null, true);
        assertTrue(Vars.world.tile(10, 10).block() == Blocks.air, "T5: 2nd hover step must dissolve crystal block");
        assertTrue(Vars.world.tile(10, 10).overlay() == oreDoralia, "T5: dissolved crystal must leave ore-doralia");
        System.out.println("[PASS] Test 5: DoraliaDissolveAbility hover dissolve");
    }

    private static void test6OreRegrowthAndMinerProtection() throws Exception {
        resetWorld();
        Tile t = Vars.world.tile(10, 10);
        t.setOverlay(oreTrace);

        Unit miner = lilium.create(Team.sharded);
        miner.set(10 * Vars.tilesize, 10 * Vars.tilesize);
        miner.add();
        miner.mineTile(t);

        boolean regrewWhileMined = (boolean) tryRegrowTileMethod.invoke(null, t);
        assertTrue(!regrewWhileMined, "T6: actively mined tile must NOT regrow");
        assertTrue(t.overlay() == oreTrace, "T6: overlay must remain trace while mined");

        miner.mineTile(null);
        assertTrue((boolean) tryRegrowTileMethod.invoke(null, t), "T6: regrow step 1");
        assertTrue(t.overlay() == orePoor, "T6: trace -> poor");
        assertTrue((boolean) tryRegrowTileMethod.invoke(null, t), "T6: regrow step 2");
        assertTrue(t.overlay() == oreNormal, "T6: poor -> normal");
        assertTrue((boolean) tryRegrowTileMethod.invoke(null, t), "T6: regrow step 3");
        assertTrue(t.overlay() == oreDoralia, "T6: normal -> cluster");
        System.out.println("[PASS] Test 6: Ore regrowth ladder & active-miner protection");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEq(long actual, long expected, String msg) {
        if (actual != expected) throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
    }
}
