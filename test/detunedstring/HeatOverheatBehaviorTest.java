package detunedstring;

import arc.Core;
import arc.Events;
import arc.Settings;
import arc.files.Fi;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureRegion;
import arc.mock.MockApplication;
import arc.mock.MockFiles;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.ai.BlockIndexer;
import mindustry.content.Blocks;
import mindustry.core.ContentLoader;
import mindustry.core.FileTree;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.graphics.CacheLayer;
import mindustry.logic.GlobalVars;
import mindustry.logic.LAccess;
import mindustry.logic.LReadable;
import mindustry.logic.LVar;
import mindustry.logic.LWritable;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.heat.HeatBlock;
import mindustry.world.blocks.power.VariableReactor;
import mindustry.world.blocks.production.HeatCrafter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Headless Mindustry v160.8 behavioral test suite for OverheatSystem
 * and logic-configurable DetunedHeatReleaserBlock (infinite-heat-releaser).
 */
public class HeatOverheatBehaviorTest {
    private static Block releaserBlock;
    private static Block exchangerBlock;
    private static Block infiniteExchangerBlock;
    private static Block stirlingBlock;
    private static Block conductorBlock;
    private static Liquid steamWater;

    private static Method stepMethod;
    private static Method clearAllMethod;
    private static Method computeFullMethod;
    private static Method isOverheatedMethod;
    private static Method getOverheatRatioMethod;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: HeatOverheatBehaviorTest <path-to-DetunedString.jar>");
        }
        File jarFile = new File(args[0]);
        File tempData = new File(jarFile.getParentFile(), "headless-heat-test-data");
        File modsDir = new File(tempData, "mods");
        if (modsDir.exists()) {
            File[] existing = modsDir.listFiles();
            if (existing != null) {
                for (File f : existing) {
                    if (f.isFile()) f.delete();
                }
            }
        }
        modsDir.mkdirs();
        Files.copy(jarFile.toPath(), new File(modsDir, jarFile.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);

        Core.app = new MockApplication();
        Core.audio = new arc.audio.Audio() {
            @Override
            public void initialize() {}
        };
        Core.files = new MockFiles();
        Core.settings = new Settings();
        Core.settings.setDataDirectory(new Fi(tempData));
        Core.atlas = new TextureAtlas() {
            @Override
            public AtlasRegion find(String name) {
                AtlasRegion r = new AtlasRegion();
                r.name = name;
                return r;
            }
            @Override
            public TextureRegion find(String name, TextureRegion def) {
                return find(name);
            }
        };

        Vars.headless = true;
        Vars.net = new Net(null);
        Vars.state = new GameState();
        Vars.world = new World();
        Vars.tree = new FileTree();
        Vars.dataDirectory = new Fi(tempData);
        Vars.modDirectory = new Fi(modsDir);
        Vars.content = new ContentLoader();
        Vars.mods = new Mods();
        Vars.logicVars = new GlobalVars();
        Vars.indexer = new BlockIndexer();
        Groups.init();
        CacheLayer.init();

        Vars.mods.load();
        Vars.content.createBaseContent();
        Vars.content.createModContent();
        Vars.content.init();
        Events.fire(new EventType.ContentInitEvent());

        Mods.LoadedMod loaded = Vars.mods.locateMod(DetunedStringMod.MOD_NAME);
        assertTrue(loaded != null && !loaded.hasContentErrors(), "Mod must load with 0 content errors");

        releaserBlock = Vars.content.block("detuned-string-infinite-heat-releaser");
        exchangerBlock = Vars.content.block("detuned-string-heat-exchanger");
        infiniteExchangerBlock = Vars.content.block("detuned-string-infinite-heat-exchanger");
        stirlingBlock = Vars.content.block("detuned-string-stirling-generator");
        conductorBlock = Vars.content.block("detuned-string-phonon-transmitter");
        steamWater = Vars.content.liquid("detuned-string-steam-water");

        assertTrue(releaserBlock != null, "infinite-heat-releaser missing");
        assertTrue(exchangerBlock instanceof HeatCrafter, "heat-exchanger must be HeatCrafter");
        assertTrue(infiniteExchangerBlock instanceof HeatCrafter, "infinite-heat-exchanger must be HeatCrafter");
        assertTrue(stirlingBlock instanceof VariableReactor, "stirling-generator must be VariableReactor");
        assertTrue(steamWater != null, "steam-water missing");

        Class<?> overheatClass = loaded.loader.loadClass("detunedstring.world.heat.OverheatSystem");
        stepMethod = overheatClass.getMethod("step");
        clearAllMethod = overheatClass.getMethod("clearAll");
        computeFullMethod = overheatClass.getMethod("computeFullEfficiencyHeat", Building.class);
        isOverheatedMethod = overheatClass.getMethod("isOverheated", Building.class);
        getOverheatRatioMethod = overheatClass.getMethod("getOverheatRatio", Building.class);

        test1NormalHeatNoOverheat();
        test2ExcessHeatDamagesAndSlows();
        test3ReleaserAutoModeMatchesConsumers();
        test4ReleaserLogicOverrideAndPersistence();

        System.out.println("ALL 4 HEAT & OVERHEAT BEHAVIORAL TESTS PASSED!");
    }

    private static void resetWorld() throws Exception {
        clearAllMethod.invoke(null);
        Groups.clear();
        Time.delta = 1f;
        int w = 32, h = 32;
        Vars.world.tiles = new Tiles(w, h);
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                Vars.world.tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
            }
        }
        Vars.state.set(GameState.State.playing);
    }

    private static Building place(Block block, int x, int y, Team team, int rotation) {
        Tile tile = Vars.world.tile(x, y);
        tile.setBlock(block, team, rotation);
        return tile.build;
    }

    private static float computeRated(Building b) throws Exception {
        return (float) computeFullMethod.invoke(null, b);
    }

    private static void test1NormalHeatNoOverheat() throws Exception {
        resetWorld();
        HeatCrafter.HeatCrafterBuild ex = (HeatCrafter.HeatCrafterBuild) place(exchangerBlock, 10, 10, Team.sharded, 0);
        HeatCrafter hc = (HeatCrafter) exchangerBlock;
        float expectedRated = hc.heatRequirement + (hc.maxEfficiency - 1f) * hc.heatRequirement / hc.overheatScale;
        float rated = computeRated(ex);
        assertNear(rated, expectedRated, 0.01f, "computeFullEfficiencyHeat must match HeatCrafter max-efficiency heat");

        ex.heat = rated;
        ex.efficiency = 1f;
        float startHp = ex.health;

        stepMethod.invoke(null);

        assertTrue(!((boolean) isOverheatedMethod.invoke(null, ex)), "Exact rated heat must not overheat");
        assertNear(ex.health, startHp, 0.001f, "Normal heat must deal 0 damage");
        assertNear(ex.timeScale(), 1f, 0.001f, "Normal heat must keep timeScale == 1");
        System.out.println("[PASS] Test 1: Normal heat stays at full efficiency with zero damage (rated=" + rated + ")");
    }

    private static void test2ExcessHeatDamagesAndSlows() throws Exception {
        resetWorld();
        HeatCrafter.HeatCrafterBuild ex = (HeatCrafter.HeatCrafterBuild) place(exchangerBlock, 10, 10, Team.sharded, 0);
        float rated = computeRated(ex);
        ex.heat = rated * 2f;
        ex.efficiency = 1f;
        float startHp = ex.health;

        stepMethod.invoke(null);

        assertTrue((boolean) isOverheatedMethod.invoke(null, ex), "2x rated heat must trigger overheat");
        float ratio = (float) getOverheatRatioMethod.invoke(null, ex);
        assertNear(ratio, 1f, 0.01f, "2x rated heat should give excess ratio ~1.0");
        assertTrue(ex.health < startHp, "Overheated building must lose HP (was " + startHp + ", now " + ex.health + ")");
        assertTrue(ex.efficiency < 1f, "Overheated building must suffer efficiency reduction (now " + ex.efficiency + ")");
        assertTrue(ex.timeScale() < 1f, "Overheated building must be slowed via timeScale (now " + ex.timeScale() + ")");

        // Also test VariableReactor overheat
        VariableReactor.VariableReactorBuild st = (VariableReactor.VariableReactorBuild) place(stirlingBlock, 16, 10, Team.sharded, 0);
        float stRated = computeRated(st);
        assertTrue(stRated > 0f, "VariableReactor must have positive rated heat");
        st.heat = stRated * 1.8f;
        st.efficiency = 1f;
        st.productionEfficiency = 1f;
        float stHp = st.health;

        stepMethod.invoke(null);

        assertTrue((boolean) isOverheatedMethod.invoke(null, st), "Overheated VariableReactor must trigger overheat");
        assertTrue(st.health < stHp, "Overheated VariableReactor must lose HP");
        assertTrue(st.productionEfficiency < 1f, "Overheated VariableReactor must lose productionEfficiency");

        System.out.println("[PASS] Test 2: Excess heat reduces efficiency, slows timeScale, and deals continuous damage");
    }

    private static void test3ReleaserAutoModeMatchesConsumers() throws Exception {
        resetWorld();
        // Place heat-exchanger (size 2 at 10,10 -> occupies 10..11, 10..11) and releaser at (9,10) facing right (rot=0)
        HeatCrafter.HeatCrafterBuild ex = (HeatCrafter.HeatCrafterBuild) place(exchangerBlock, 10, 10, Team.sharded, 0);
        Building rel = place(releaserBlock, 9, 10, Team.sharded, 0);
        assertTrue(rel instanceof HeatBlock, "Releaser must implement HeatBlock");
        rel.liquids.add(steamWater, rel.block.liquidCapacity);
        rel.update();

        float expectedEx = computeRated(ex);
        float actualHeat = ((HeatBlock) rel).heat();
        assertNear(actualHeat, expectedEx, 0.05f, "Auto-mode releaser must match heat-exchanger full-efficiency heat");

        ex.updateTile();
        stepMethod.invoke(null);
        assertTrue(!((boolean) isOverheatedMethod.invoke(null, ex)), "Auto-matched releaser must NOT overheat facing HeatCrafter");

        // Test facing VariableReactor (stirling-generator)
        resetWorld();
        VariableReactor.VariableReactorBuild st = (VariableReactor.VariableReactorBuild) place(stirlingBlock, 12, 12, Team.sharded, 0);
        int rx = st.tileX() - (st.block.size + 1) / 2;
        Building rel2 = place(releaserBlock, rx, st.tileY(), Team.sharded, 0);
        assertTrue(rel2.front() == st, "Releaser must face stirling-generator");
        rel2.liquids.add(steamWater, rel2.block.liquidCapacity);
        rel2.update();

        float expectedSt = computeRated(st);
        assertNear(((HeatBlock) rel2).heat(), expectedSt, 0.05f, "Auto-mode releaser must match VariableReactor maxHeat");

        // Test through a HeatConductor hop (size-1 conductor at 10,10 facing size-2 exchanger at 11,10)
        if (conductorBlock != null) {
            resetWorld();
            HeatCrafter.HeatCrafterBuild ex3 = (HeatCrafter.HeatCrafterBuild) place(exchangerBlock, 11, 10, Team.sharded, 0);
            Building cond = place(conductorBlock, 10, 10, Team.sharded, 0);
            Building rel3 = place(releaserBlock, 9, 10, Team.sharded, 0);
            assertTrue(rel3.front() == cond, "Releaser must face conductor");
            assertTrue(cond.front() == ex3, "Conductor must face exchanger");
            rel3.liquids.add(steamWater, rel3.block.liquidCapacity);
            rel3.update();
            assertNear(((HeatBlock) rel3).heat(), computeRated(ex3), 0.05f, "Auto-mode releaser must resolve through HeatConductor hop");
        }

        // Test facing nothing -> idle (0 heat)
        resetWorld();
        Building idleRel = place(releaserBlock, 5, 5, Team.sharded, 0);
        idleRel.liquids.add(steamWater, idleRel.block.liquidCapacity);
        idleRel.update();
        assertNear(((HeatBlock) idleRel).heat(), 0f, 0.01f, "Auto-mode releaser facing nothing must output 0 heat");

        System.out.println("[PASS] Test 3: Auto-mode releaser matches HeatCrafter, VariableReactor, and conductor hops without overheat");
    }

    private static void test4ReleaserLogicOverrideAndPersistence() throws Exception {
        resetWorld();
        HeatCrafter.HeatCrafterBuild ex = (HeatCrafter.HeatCrafterBuild) place(exchangerBlock, 10, 10, Team.sharded, 0);
        Building rel = place(releaserBlock, 9, 10, Team.sharded, 0);
        rel.liquids.add(steamWater, rel.block.liquidCapacity);
        assertTrue(rel instanceof LReadable && rel instanceof LWritable, "Releaser must implement LReadable and LWritable");

        // Override via LAccess.config
        rel.control(LAccess.config, 25.0, 0, 0, 0);
        rel.update();
        assertNear(((HeatBlock) rel).heat(), 25f, 0.05f, "control(LAccess.config, 25) must set output to 25");
        assertNear((float) rel.sense(LAccess.config), 25f, 0.05f, "sense(LAccess.config) must return 25");
        assertNear((float) rel.sense(LAccess.heat), 25f, 0.05f, "sense(LAccess.heat) must return 25");

        // Override via LWritable.write(0, 50)
        LVar addr = new LVar("addr");
        LVar val = new LVar("val");
        LVar out = new LVar("out");
        addr.setnum(0);
        val.setnum(50);
        ((LWritable) rel).write(addr, val);
        rel.update();
        assertNear(((HeatBlock) rel).heat(), 50f, 0.05f, "write(0, 50) must set output to 50");

        // Read addresses 0..3
        addr.setnum(0); ((LReadable) rel).read(addr, out);
        assertNear((float) out.num(), 50f, 0.05f, "read(0) must return current heat");
        addr.setnum(1); ((LReadable) rel).read(addr, out);
        assertNear((float) out.num(), 50f, 0.05f, "read(1) must return configuredHeat");
        addr.setnum(2); ((LReadable) rel).read(addr, out);
        assertNear((float) out.num(), 50f, 0.05f, "read(2) must return targetHeat");
        addr.setnum(3); ((LReadable) rel).read(addr, out);
        assertNear((float) out.num(), 400f, 0.05f, "read(3) must return heatOutput (400)");

        // Save/load persistence
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DataOutputStream dos = new DataOutputStream(baos)) {
            rel.write(new Writes(dos));
        }
        byte ver = rel.version();
        Building relLoaded = place(releaserBlock, 9, 15, Team.sharded, 0);
        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
            relLoaded.read(new Reads(dis), ver);
        }
        assertNear((float) relLoaded.sense(LAccess.config), 50f, 0.05f, "Save/load must preserve configuredHeat=50");

        // Restore Auto mode via write(0, -1)
        addr.setnum(0);
        val.setnum(-1);
        ((LWritable) rel).write(addr, val);
        rel.update();
        assertNear((float) rel.sense(LAccess.config), -1f, 0.05f, "write(0, -1) must restore Auto mode (-1)");
        assertNear(((HeatBlock) rel).heat(), computeRated(ex), 0.05f, "Restored Auto mode must match facing HeatCrafter");

        System.out.println("[PASS] Test 4: Logic config/read/write, Auto restore, and save/load persistence verified");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("ASSERTION FAILED: " + msg);
        }
    }

    private static void assertNear(float actual, float expected, float eps, String msg) {
        if (Math.abs(actual - expected) > eps) {
            throw new AssertionError("ASSERTION FAILED: " + msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }
}
