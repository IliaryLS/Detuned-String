package detunedstring;

import arc.Core;
import arc.Events;
import arc.Settings;
import arc.files.Fi;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureRegion;
import arc.math.geom.Vec2;
import arc.mock.MockApplication;
import arc.mock.MockFiles;
import arc.struct.ObjectIntMap;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.ai.BlockIndexer;
import mindustry.ai.ControlPathfinder;
import mindustry.ai.Pathfinder;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.CommandAI;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.Planets;
import mindustry.content.UnitTypes;
import mindustry.core.ContentLoader;
import mindustry.core.FileTree;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.entities.EntityCollisions;
import mindustry.entities.units.AIController;
import mindustry.entities.units.BuildPlan;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.CacheLayer;
import mindustry.logic.GlobalVars;
import mindustry.logic.LAccess;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.storage.CoreBlock;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Headless Mindustry v160.8 behavioral test suite for native Java MCV mobile cores
 * and the dedicated detuned-string-mcv-deploy UnitCommand.
 */
public class McvBehaviorTest {
    private static UnitType aleph;
    private static UnitType bet;
    private static UnitType gimel;
    private static UnitCommand deployCmd;

    private static Method canDeployAtMethod;
    private static Method packCoreMethod;
    private static Method deployMcvMethod;
    private static Method reserveForMethod;
    private static Method clearAllMethod;
    private static Method isWithinFogBuildZoneMethod;
    private static Method enforceFogBuildZonesMethod;
    private static Method orderDeployMethod;
    private static Class<?> mcvUnitClass;
    private static Class<?> mcvUnitTypeClass;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: McvBehaviorTest <path-to-DetunedString.jar>");
        }
        File jarFile = new File(args[0]);
        File tempData = new File(jarFile.getParentFile(), "headless-mcv-test-data");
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
        Vars.collisions = new EntityCollisions();
        Groups.init();
        CacheLayer.init();

        Vars.mods.load();
        Vars.content.createBaseContent();
        Vars.content.createModContent();
        Vars.content.init();
        Events.fire(new EventType.ContentInitEvent());

        Mods.LoadedMod loaded = Vars.mods.locateMod(DetunedStringMod.MOD_NAME);
        assertTrue(loaded != null && !loaded.hasContentErrors(), "Mod must load with 0 content errors");

        aleph = Vars.content.unit("detuned-string-aleph");
        bet = Vars.content.unit("detuned-string-bet");
        gimel = Vars.content.unit("detuned-string-gimel");
        deployCmd = Vars.content.unitCommand("detuned-string-mcv-deploy");

        Class<?> mcvClass = loaded.loader.loadClass("detunedstring.world.mcv.McvSystem");
        mcvUnitClass = loaded.loader.loadClass("detunedstring.entities.units.DetunedMcvUnit");
        mcvUnitTypeClass = loaded.loader.loadClass("detunedstring.type.DetunedMcvUnitType");
        canDeployAtMethod = mcvClass.getMethod("canDeployAt", Team.class, Block.class, int.class, int.class, Unit.class);
        packCoreMethod = mcvClass.getMethod("packCore", CoreBlock.CoreBuild.class, float.class);
        deployMcvMethod = mcvClass.getMethod("deployMcv", Unit.class, int.class, int.class);
        reserveForMethod = mcvClass.getMethod("reserveFor", Team.class);
        clearAllMethod = mcvClass.getMethod("clearAll");
        isWithinFogBuildZoneMethod = mcvClass.getMethod("isWithinFogBuildZone", Team.class, float.class, float.class);
        enforceFogBuildZonesMethod = mcvClass.getMethod("enforceFogBuildZones");
        Class<?> placementClass = loaded.loader.loadClass("detunedstring.input.McvDeployPlacement");
        orderDeployMethod = placementClass.getMethod("orderDeploy", Unit.class, int.class, int.class);

        test1CommandRegisteredOnAllMcvs();
        test2PackLastAndOverflowReserve();
        test3DeployInPlaceViaCommandAI();
        test4TerrainAndObstacleValidation();
        test5MoveToTargetDeployViaCommandAI();
        test6AllThreeTiersRoundTrip();
        test7CampaignMcvUnlockGate();
        test8DetunedMcvUnitTypeCarrySaveDestroy();
        test9UnitCapRetention();
        test10FogOfWarBuildZone();
        test11CrushSizeAndDatabaseStats();
        test12CenteredDeployment(mcvClass.getMethod("deployProgress", Unit.class, int.class, int.class));
        test13MarineCore();
        test14CoreHealth();
        test15MarineStores();
        MarineCorePowerTest.run();
        LiquidUnloaderTest.run();
        marineConstruction();
        marineQuota();
        attackMobileCore();

        System.out.println("ALL MCV BEHAVIORAL TESTS PASSED!");
    }

    static void resetWorld() throws Exception {
        clearAllMethod.invoke(null);
        Groups.clear();
        Vars.state.teams = new Teams();
        Vars.state.rules.unitCap = 16;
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

    private static Building place(Block block, int x, int y, Team team) {
        Tile t = Vars.world.tile(x, y);
        t.setBlock(block, team);
        return t.build;
    }

    private static boolean canDeploy(Team team, Block coreBlock, int ax, int ay, Unit ignore) throws Exception {
        return (boolean) canDeployAtMethod.invoke(null, team, coreBlock, ax, ay, ignore);
    }

    private static Unit pack(CoreBlock.CoreBuild core, float rot) throws Exception {
        return (Unit) packCoreMethod.invoke(null, core, rot);
    }

    private static CoreBlock.CoreBuild deploy(Unit mcv, int ax, int ay) throws Exception {
        return (CoreBlock.CoreBuild) deployMcvMethod.invoke(null, mcv, ax, ay);
    }

    @SuppressWarnings("unchecked")
    private static ObjectIntMap<Item> reserve(Team team) throws Exception {
        return (ObjectIntMap<Item>) reserveForMethod.invoke(null, team);
    }

    private static void test1CommandRegisteredOnAllMcvs() {
        assertTrue(deployCmd != null, "T1: detuned-string-mcv-deploy UnitCommand must be registered");
        assertTrue(aleph != null && bet != null && gimel != null, "T1: MCV unit types must exist");
        assertTrue(aleph.commands.contains(deployCmd), "T1: aleph must have deploy command");
        assertTrue(bet.commands.contains(deployCmd), "T1: bet must have deploy command");
        assertTrue(gimel.commands.contains(deployCmd), "T1: gimel must have deploy command");
        System.out.println("[PASS] Test 1: detuned-string-mcv-deploy registered on aleph, bet, gimel");
    }

    private static void test2PackLastAndOverflowReserve() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        CoreBlock.CoreBuild c1 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 10, 10, t);
        c1.items.set(Items.lead, 1703);
        Unit last = pack(c1, 0f);
        assertTrue(last != null && t.cores().isEmpty(), "T2: last core did not pack");
        assertEq(carriedItems(last).get(Items.lead, 0), 1703, "T2: lost stock on final pack");
        c1 = deploy(last, 10, 10);
        assertTrue(c1 != null && c1.items.get(Items.lead) == 1703, "T2: stock not restored");

        CoreBlock.CoreBuild c2 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 20, 10, t);
        c1.items.set(Items.copper, 6000);
        c2.health = 500f;

        Unit u = pack(c2, 90f);
        assertTrue(u != null, "T2: packing second core must succeed");
        assertTrue(u.type == aleph, "T2: core-shard must pack into aleph");
        assertTrue(Math.abs(u.health - 500f) < 0.01f, "T2: MCV health must match packed core health");
        assertTrue(Vars.world.tile(20, 10).block() == Blocks.air, "T2: packed core tile must become air");

        int inCore = t.core().items.get(Items.copper);
        int inReserve = reserve(t).get(Items.copper, 0);
        int onUnit = carriedItems(u).get(Items.copper, 0);
        assertTrue(onUnit > 0, "T2: overflow items must be stored on the DetunedMcvUnit");
        assertEq(inCore + inReserve + onUnit, 6000, "T2: copper must be 100% conserved between surviving core, reserve, and MCV");
        System.out.println("[PASS] Test 2: Pack final core, HP transfer, and per-unit overflow item conservation");
    }

    private static void test3DeployInPlaceViaCommandAI() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        CoreBlock.CoreBuild c1 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 6, 6, t);
        c1.items.set(Items.copper, c1.storageCapacity);
        reserve(t).put(Items.copper, 1500);

        Unit mcv = aleph.create(t);
        mcv.set(16 * Vars.tilesize, 16 * Vars.tilesize);
        mcv.health = 420f;
        mcv.add();

        mcv.command().command(deployCmd);
        mcv.command().targetPos = null;

        // Without a placed blueprint target, MCV must wait rather than auto-deploying in place.
        for (int i = 0; i < 70 && mcv.isAdded(); i++) {
            Time.delta = 1f;
            Time.time += 1f;
            mcv.command().updateUnit();
        }
        assertTrue(mcv.isAdded(), "T3: MCV must NOT auto-deploy before a blueprint is placed");

        // Place blueprint via McvDeployPlacement.orderDeploy -> MCV unfolds at (16,16).
        boolean ordered = (boolean) orderDeployMethod.invoke(null, mcv, 16, 16);
        assertTrue(ordered, "T3: orderDeploy must accept valid core footprint");

        for (int i = 0; i < 80 && mcv.isAdded(); i++) {
            Time.delta = 1f;
            Time.time += 1f;
            mcv.command().updateUnit();
        }

        assertTrue(!mcv.isAdded(), "T3: MCV must despawn after placed-blueprint CommandAI deploy");
        Building deployed = Vars.world.build(16, 16);
        assertTrue(deployed instanceof CoreBlock.CoreBuild && deployed.block == Blocks.coreShard,
            "T3: core-shard must be placed at MCV tile");
        assertTrue(Math.abs(deployed.health - 420f) < 0.01f, "T3: deployed core HP must match MCV HP");
        assertEq(t.core().items.get(Items.copper), 4000 + 1500, "T3: reserved overflow items must restore on deploy");
        assertEq(reserve(t).get(Items.copper, 0), 0, "T3: team reserve must drain to 0");

        // Non-commandable unit (e.g. player- or logic-controlled MCV) must fail safely without throwing
        Unit logicMcv = aleph.create(t);
        logicMcv.set(22 * Vars.tilesize, 22 * Vars.tilesize);
        logicMcv.controller(new mindustry.ai.types.LogicAI());
        logicMcv.add();
        assertTrue(!logicMcv.isCommandable(), "T3: LogicAI-controlled MCV must not be commandable");
        boolean logicOrdered = (boolean) orderDeployMethod.invoke(null, logicMcv, 22, 22);
        assertTrue(!logicOrdered, "T3: orderDeploy must return false cleanly for non-commandable MCV");
        logicMcv.remove();

        System.out.println("[PASS] Test 3: Wait-for-blueprint guard, orderDeploy, non-commandable guard, HP transfer, and reserve refill");
    }

    private static void test4TerrainAndObstacleValidation() throws Exception {
        resetWorld();
        Team t = Team.sharded;

        // Plain stone -> valid
        assertTrue(canDeploy(t, Blocks.coreShard, 10, 10, null), "T4: stone must be valid");

        // Shallow water -> valid
        Vars.world.tile(10, 10).setFloor((mindustry.world.blocks.environment.Floor) Blocks.water);
        assertTrue(canDeploy(t, Blocks.coreShard, 10, 10, null), "T4: shallow water must be valid");

        // Friendly non-solid conveyor -> valid
        place(Blocks.conveyor, 10, 10, t);
        assertTrue(canDeploy(t, Blocks.coreShard, 10, 10, null), "T4: friendly conveyor must be valid");

        // Enemy non-solid conveyor -> blocked
        place(Blocks.conveyor, 10, 10, Team.crux);
        assertTrue(!canDeploy(t, Blocks.coreShard, 10, 10, null), "T4: enemy building must block deploy");
        Vars.world.tile(10, 10).setAir();

        // Solid copper wall -> blocked
        place(Blocks.copperWall, 10, 10, t);
        assertTrue(!canDeploy(t, Blocks.coreShard, 10, 10, null), "T4: solid wall must block deploy");
        Vars.world.tile(10, 10).setAir();

        // Deep water -> blocked
        Vars.world.tile(10, 10).setFloor((mindustry.world.blocks.environment.Floor) Blocks.deepwater);
        assertTrue(!canDeploy(t, Blocks.coreShard, 10, 10, null), "T4: deep water must block deploy");

        // Space -> blocked
        Vars.world.tile(10, 10).setFloor((mindustry.world.blocks.environment.Floor) Blocks.space);
        assertTrue(!canDeploy(t, Blocks.coreShard, 10, 10, null), "T4: space must block deploy");

        // Ground unit blocking vs ignoreUnit (place a distant core so unit cap > 0 for dagger)
        Vars.world.tile(10, 10).setFloor((mindustry.world.blocks.environment.Floor) Blocks.stone);
        place(Blocks.coreShard, 25, 25, t);
        Unit blocker = UnitTypes.dagger.create(t);
        blocker.set(10 * Vars.tilesize, 10 * Vars.tilesize);
        blocker.add();
        assertTrue(!canDeploy(t, Blocks.coreShard, 10, 10, null), "T4: ground unit must block deploy");
        assertTrue(canDeploy(t, Blocks.coreShard, 10, 10, blocker), "T4: ignoreUnit must bypass self");
        System.out.println("[PASS] Test 4: Terrain, obstacle, enemy building, and unit clearance checks");
    }

    private static void test5MoveToTargetDeployViaCommandAI() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        Unit mcv = aleph.create(t);
        mcv.set(8 * Vars.tilesize, 16 * Vars.tilesize);
        mcv.add();

        boolean ordered = (boolean) orderDeployMethod.invoke(null, mcv, 14, 16);
        assertTrue(ordered, "T5: orderDeploy must succeed for valid remote core footprint");

        for (int i = 0; i < 240 && mcv.isAdded(); i++) {
            Time.delta = 1f;
            Time.time += 1f;
            mcv.command().updateUnit();
            mcv.move(mcv.vel.x, mcv.vel.y);
            mcv.vel.scl(0.85f);
        }

        assertTrue(!mcv.isAdded(), "T5: MCV must drive to placed blueprint and deploy");
        Building deployed = Vars.world.build(14, 16);
        assertTrue(deployed instanceof CoreBlock.CoreBuild && deployed.block == Blocks.coreShard,
            "T5: core-shard must deploy at placed blueprint tile (14,16)");
        System.out.println("[PASS] Test 5: Placed-blueprint pathfinding Deploy Core CommandAI (6 tiles)");
    }

    private static void test6AllThreeTiersRoundTrip() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        // Anchor core keeps team.cores().size >= 2 while packing each tier
        place(Blocks.coreShard, 5, 5, t);

        Block[] cores = {Blocks.coreShard, Blocks.coreFoundation, Blocks.coreNucleus};
        UnitType[] units = {aleph, bet, gimel};

        for (int i = 0; i < cores.length; i++) {
            CoreBlock.CoreBuild core = (CoreBlock.CoreBuild) place(cores[i], 20, 20, t);
            Unit mcv = pack(core, 0f);
            assertTrue(mcv != null && mcv.type == units[i], "T6: tier " + i + " must pack to " + units[i].name);

            CoreBlock.CoreBuild back = deploy(mcv, 20, 20);
            assertTrue(back != null && back.block == cores[i], "T6: tier " + i + " must deploy back to " + cores[i].name);
            assertTrue(!mcv.isAdded(), "T6: tier " + i + " MCV must despawn cleanly");

            // Clean up deployed core before next tier
            Vars.world.tile(20, 20).setAir();
        }
        System.out.println("[PASS] Test 6: All 3 tiers round-trip (shard<->aleph, foundation<->bet, nucleus<->gimel)");
    }

    private static void test7CampaignMcvUnlockGate() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        place(Blocks.coreShard, 6, 6, t);
        CoreBlock.CoreBuild core2 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 18, 18, t);

        Vars.state.rules.sector = Planets.serpulo.sectors.first();
        try {
            aleph.clearUnlock();
            Unit blocked = pack(core2, 0f);
            assertTrue(blocked == null, "T7: Must NOT pack coreShard before unlocking aleph in campaign");
            assertTrue(core2.isValid() && Vars.world.build(18, 18) == core2, "T7: Core must remain intact when pack is blocked");

            aleph.unlock();
            Unit allowed = pack(core2, 0f);
            assertTrue(allowed != null && allowed.type == aleph, "T7: Must pack coreShard after unlocking aleph in campaign");
        } finally {
            Vars.state.rules.sector = null;
        }
        System.out.println("[PASS] Test 7: Campaign MCV unlock gate blocks packing until unlocked");
    }

    @SuppressWarnings("unchecked")
    private static ObjectIntMap<Item> carriedItems(Unit u) throws Exception {
        Field f = mcvUnitClass.getField("carriedItems");
        return (ObjectIntMap<Item>) f.get(u);
    }

    private static int totalCarried(Unit u) throws Exception {
        Method m = mcvUnitClass.getMethod("totalCarriedItems");
        return (int) m.invoke(u);
    }

    private static void test8DetunedMcvUnitTypeCarrySaveDestroy() throws Exception {
        resetWorld();
        // Verify custom UnitType & metadata
        assertTrue(mcvUnitTypeClass.isInstance(aleph) && mcvUnitTypeClass.isInstance(bet) && mcvUnitTypeClass.isInstance(gimel),
            "T8: all 3 MCVs must use DetunedMcvUnitType");
        assertTrue(!aleph.alwaysUnlocked && !bet.alwaysUnlocked && !gimel.alwaysUnlocked,
            "T8: alwaysUnlocked must be false on all 3 MCVs");
        assertTrue(Math.abs(aleph.targetPriority - 2.0f) < 0.01f
            && Math.abs(bet.targetPriority - 3.5f) < 0.01f
            && Math.abs(gimel.targetPriority - 5.0f) < 0.01f,
            "T8: targetPriority must be 2.0 / 3.5 / 5.0");
        assertTrue(Math.abs(aleph.fogRadius - 38f) < 0.01f
            && Math.abs(bet.fogRadius - 46f) < 0.01f
            && Math.abs(gimel.fogRadius - 56f) < 0.01f,
            "T8: fogRadius must be 38 / 46 / 56");

        Team t = Team.sharded;
        CoreBlock.CoreBuild c1 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 6, 6, t);
        CoreBlock.CoreBuild c2 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 20, 10, t);
        c1.items.set(Items.copper, 6500);
        Unit mcv = pack(c2, 0f);
        assertTrue(mcvUnitClass.isInstance(mcv), "T8: spawned unit must be DetunedMcvUnit");
        assertEq(carriedItems(mcv).get(Items.copper, 0), 2500, "T8: MCV must carry exact overflow (2500)");

        // Verify write/read persistence
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DataOutputStream dos = new DataOutputStream(baos)) {
            mcv.write(new Writes(dos));
        }
        Unit loadedUnit = aleph.create(t);
        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
            loadedUnit.read(new Reads(dis));
        }
        assertEq(carriedItems(loadedUnit).get(Items.copper, 0), 2500, "T8: carriedItems must survive save/load");

        // Deploy restores carried cargo
        CoreBlock.CoreBuild deployed = deploy(mcv, 20, 10);
        assertTrue(deployed != null, "T8: deploy must succeed");
        assertEq(t.core().items.get(Items.copper), 6500, "T8: deploy must restore carriedItems into core");

        // Destroy wipes carried cargo without leaking into reserve
        CoreBlock.CoreBuild c3 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 20, 20, t);
        t.core().items.set(Items.copper, 10000);
        Unit mcv2 = pack(c3, 0f);
        int lostExpected = totalCarried(mcv2);
        assertTrue(lostExpected > 0, "T8: mcv2 must carry overflow before destroy");
        mcv2.destroy();
        assertEq(totalCarried(mcv2), 0, "T8: destroy must wipe carriedItems");
        assertEq(reserve(t).get(Items.copper, 0), 0, "T8: destroyed cargo must not leak into reserve");

        System.out.println("[PASS] Test 8: DetunedMcvUnitType metadata, carry, save/load, deploy restore, and destroy loss");
    }

    private static void test9UnitCapRetention() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        place(Blocks.coreShard, 6, 6, t);
        CoreBlock.CoreBuild c2 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 20, 10, t);
        int capBeforePack = t.data().unitCap;

        Unit mcv = pack(c2, 0f);
        assertEq(t.data().unitCap, capBeforePack, "T9: packing core into MCV must retain unitCap (16 -> 8 + 8 = 16)");

        // Deploy transfers unit cap bonus back to the core seamlessly
        CoreBlock.CoreBuild deployed = deploy(mcv, 20, 10);
        assertTrue(deployed != null, "T9: deploy must succeed");
        assertEq(t.data().unitCap, capBeforePack, "T9: deploying MCV back to core must preserve unitCap");

        // Pack and destroy removes the core+MCV unit cap bonus cleanly
        Unit mcv2 = pack(deployed, 0f);
        assertEq(t.data().unitCap, capBeforePack, "T9: repacked MCV must still retain unitCap");
        mcv2.destroy();
        assertEq(t.data().unitCap, capBeforePack - 8, "T9: destroying MCV must drop team unitCap by coreUnitCapBonus (8)");

        System.out.println("[PASS] Test 9: Unit cap retention verified (pack/deploy conserve, destroy drops)");
    }

    private static void test10FogOfWarBuildZone() throws Exception {
        resetWorld();
        int w = 128, h = 128;
        Vars.world.tiles = new Tiles(w, h);
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                Vars.world.tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
            }
        }
        Vars.state.rules.fog = true;
        Vars.state.rules.enemyCoreBuildRadius = 160f; // 20 tiles
        try {
            Team t = Team.sharded;
            Team enemy = Team.crux;
            place(Blocks.coreShard, 20, 20, t);
            place(Blocks.coreShard, 90, 90, enemy);

            // Near friendly core -> allowed
            assertTrue((boolean) isWithinFogBuildZoneMethod.invoke(null, t, 25 * Vars.tilesize, 20 * Vars.tilesize),
                "T10: within friendly core radius must be buildable");
            // Far away -> denied
            assertTrue(!((boolean) isWithinFogBuildZoneMethod.invoke(null, t, 60 * Vars.tilesize, 60 * Vars.tilesize)),
                "T10: outside friendly core/MCV radius must be denied");
            // Inside enemy core no-build zone -> denied
            assertTrue(!((boolean) isWithinFogBuildZoneMethod.invoke(null, t, 85 * Vars.tilesize, 90 * Vars.tilesize)),
                "T10: inside enemy core radius must be denied");

            // Move an MCV to (60, 60) -> extends buildable zone!
            Unit mcv = aleph.create(t);
            mcv.set(60 * Vars.tilesize, 60 * Vars.tilesize);
            mcv.add();
            assertTrue((boolean) isWithinFogBuildZoneMethod.invoke(null, t, 64 * Vars.tilesize, 60 * Vars.tilesize),
                "T10: within friendly MCV radius must extend buildable zone");

            // Verify enforceFogBuildZones prunes out-of-zone BuildPlans but keeps in-zone & breaking plans
            Unit builder = UnitTypes.poly.create(t);
            builder.set(20 * Vars.tilesize, 20 * Vars.tilesize);
            builder.add();
            builder.plans.add(new BuildPlan(24, 20, 0, Blocks.copperWall)); // in core zone -> keep
            builder.plans.add(new BuildPlan(45, 20, 0, Blocks.copperWall)); // outside zones -> prune
            builder.plans.add(new BuildPlan(62, 60, 0, Blocks.copperWall)); // in MCV zone -> keep
            builder.plans.add(new BuildPlan(45, 25));                       // breaking plan -> keep

            enforceFogBuildZonesMethod.invoke(null);
            assertEq(builder.plans.size, 3, "T10: enforceFogBuildZones must prune only out-of-zone placing plans");

            // Verify MCV cannot deploy inside enemy core no-build zone
            assertTrue(!canDeploy(t, Blocks.coreShard, 88, 90, null),
                "T10: MCV must not deploy inside enemy core no-build zone");
        } finally {
            Vars.state.rules.fog = false;
        }
        System.out.println("[PASS] Test 10: Fog-of-war build zones around Cores/MCVs, enemy no-build guard, and plan pruning");
    }

    private static void test11CrushSizeAndDatabaseStats() throws Exception {
        resetWorld();
        Field crushSizeField = mcvUnitTypeClass.getField("crushSize");
        assertEq(crushSizeField.getInt(aleph), 1, "T11: aleph crushSize must be 1");
        assertEq(crushSizeField.getInt(bet), 2, "T11: bet crushSize must be 2");
        assertEq(crushSizeField.getInt(gimel), 3, "T11: gimel crushSize must be 3");

        // Place enemy 1x1 wall at (10, 10) and enemy 2x2 wall at (12, 10)
        Building wall1 = place(Blocks.copperWall, 10, 10, Team.crux);
        Building wall2 = place(Blocks.copperWallLarge, 12, 10, Team.crux);
        float hp1Start = wall1.health;
        float hp2Start = wall2.health;

        // Drive aleph (crushSize=1) overlapping both 1x1 and 2x2 walls
        Unit a = aleph.create(Team.sharded);
        a.set(11.0f * Vars.tilesize, 10.2f * Vars.tilesize);
        a.vel.set(1f, 0f);
        a.add();
        a.update();

        assertTrue(wall1.health < hp1Start, "T11: aleph (crushSize=1) must crush enemy 1x1 wall (was " + hp1Start + ", now " + wall1.health + ")");
        assertTrue(Math.abs(wall2.health - hp2Start) < 0.001f, "T11: aleph (crushSize=1) must NOT crush enemy 2x2 wall (was " + hp2Start + ", now " + wall2.health + ")");
        a.remove();

        // Drive bet (crushSize=2) overlapping 2x2 wall
        Unit b = bet.create(Team.sharded);
        b.set(12.2f * Vars.tilesize, 10.2f * Vars.tilesize);
        b.vel.set(1f, 0f);
        b.add();
        b.update();

        assertTrue(wall2.health < hp2Start, "T11: bet (crushSize=2) must crush enemy 2x2 wall (was " + hp2Start + ", now " + wall2.health + ")");
        b.remove();

        // Verify checkStats() executes cleanly on units and blocks
        aleph.checkStats();
        bet.checkStats();
        gimel.checkStats();
        Vars.content.block("detuned-string-operator-synthesizer").checkStats();
        Vars.content.block("detuned-string-infinite-heat-releaser").checkStats();
        Vars.content.block("detuned-string-peregrine").checkStats();

        System.out.println("[PASS] Test 11: crushSize enforcement (1x1 vs 2x2) and database checkStats() verified");
    }

    private static void test12CenteredDeployment(Method progress) throws Exception {
        Block[] cores = {Blocks.coreShard, Blocks.coreFoundation, Blocks.coreNucleus};
        UnitType[] types = {aleph, bet, gimel};
        for (int i = 0; i < types.length; i++) {
            resetWorld();
            Unit mcv = types[i].create(Team.sharded);
            float center = 16 * Vars.tilesize + cores[i].offset;
            mcv.set(center - 14f, center - 5f);
            mcv.rotation = 180f;
            mcv.add();
            assertTrue((boolean)orderDeployMethod.invoke(null, mcv, 16, 16), "T12: blueprint rejected for " + mcv.type);

            int charging = 0;
            int interruptedAt = -1;
            for (int tick = 0; tick < 450 && mcv.isAdded(); tick++) {
                Time.time++;
                mcv.command().updateUnit();
                float fill = (float)progress.invoke(null, mcv, 16, 16);
                if (!mcv.isAdded()) {
                    assertTrue(fill == 0f, "T12: stale preview after deployment");
                    break;
                }
                if (interruptedAt >= 0 && tick == interruptedAt + 1) {
                    assertTrue(fill == 0f, "T12: preview survived an interruption");
                    charging = 0;
                    if (i == 1) Vars.world.tile(17, 17).setAir();
                }
                if (fill > 0f) {
                    assertTrue(mcv.within(center, center, 0.01f) && mcv.vel.isZero(),
                        "T12: charging off-center or moving for " + mcv.type);
                    charging++;
                    assertTrue(Math.abs(fill - charging / 60f) < 0.001f, "T12: incorrect or stale deploy progress");
                    if (interruptedAt < 0 && charging == 20) {
                        // A shove or a newly occupied footprint must cancel the partial charge.
                        if (i == 1) place(Blocks.copperWall, 17, 17, Team.sharded);
                        else mcv.set(center - Vars.tilesize, center);
                        interruptedAt = tick;
                    }
                } else {
                    assertEq(charging, 0, "T12: lost charge without an interruption");
                }
                mcv.move(mcv.vel.x, mcv.vel.y);
                mcv.vel.scl(0.85f);
            }
            assertTrue(interruptedAt >= 0 && !mcv.isAdded() && Vars.world.tile(16, 16).block() == cores[i],
                "T12: did not center and deploy " + types[i]);
            assertEq(charging, 59, "T12: must complete on the 60th uninterrupted tick");
        }
        System.out.println("[PASS] Test 12: All tiers center, stop and charge from zero after displacement or blockage");
    }

    private static void test13MarineCore() throws Exception {
        resetWorld();
        Team team = Team.sharded;
        var core = (CoreBlock)Vars.content.block("detuned-string-core-marine");
        UnitType type = Vars.content.unit("detuned-string-breeze");
        assertTrue(type.naval && !type.canDrown && type.commands.contains(deployCmd)
            && type.pathCost == ControlPathfinder.costNaval, "T13: expected naval movement and deployment");
        var base = (CoreBlock.CoreBuild)place(core, 10, 10, team);
        assertTrue(pack(base, 90f) == null && base.isValid(), "T13: packed a dry-docked core onto land");
        for (int x = 6; x <= 19; x++) for (int y = 6; y <= 19; y++) {
            Vars.world.tile(x, y).setFloor((x <= 11 ? Blocks.water : Blocks.deepwater).asFloor());
        }
        Unit ship = pack(base, 90f);
        assertTrue(ship != null && ship.type == type && mcvUnitClass.isInstance(ship), "T13: wrong marine vehicle");
        assertTrue(ship.health == ship.maxHealth, "T13: full marine core packed to " + ship.health + "/" + ship.maxHealth);
        assertEq((int)mcvUnitClass.getMethod("coreUnitCapBonus").invoke(ship), core.unitCapModifier,
            "T13: unit cap changed when packing");
        assertTrue(ship.canPass(11, 10) && ship.canPass(12, 10) && !ship.canPass(20, 10),
            "T13: shallow/deep water or land collision");
        for (int i = 0; i < 60; i++) ship.move(2f, 0f);
        assertTrue(ship.tileX() >= 12 && ship.tileX() <= 19, "T13: sailed onto the beach or never reached deep water");
        assertTrue(!canDeploy(team, core, 19, 10, ship), "T13: second column of 2x2 footprint on shore");
        Vars.world.tile(15, 11).setFloor(Blocks.slag.asFloor());
        assertTrue(!ship.canPass(15, 11) && !canDeploy(team, core, 14, 10, ship),
            "T13: non-water liquid accepted");
        Vars.world.tile(15, 11).setFloor(Blocks.deepwater.asFloor());
        assertTrue((boolean)orderDeployMethod.invoke(null, ship, 14, 10), "T13: rejected deep-water order");
        for (int tick = 0; tick < 400 && ship.isAdded(); tick++) {
            Time.time++;
            ship.command().updateUnit();
            if (!ship.isAdded()) break;
            ship.move(ship.vel.x, ship.vel.y);
            ship.vel.scl(0.85f);
        }
        assertTrue(!ship.isAdded() && team.core() != null && team.core().block == core
            && team.core().tileX() == 14 && team.core().tileY() == 10, "T13: failed to deploy at 2x2 centre");
        assertTrue(team.core().health == team.core().maxHealth, "T13: full marine vehicle lost health on deployment");
        assertTrue(core.solid && !type.create(team).canPass(14, 10) && !canDeploy(team, core, 14, 10, null),
            "T13: a ship can pass through or replace a deployed marine core");
        assertTrue(!core.customShadow && core.displayShadow(team.core().tile) && type.shadowElevation > 0f,
            "T13: marine core or MCV excluded from normal shadows");
        System.out.println("[PASS] Test 13: Marine core mapping, water movement, coastline, deep-water deployment");
    }

    private static void marineConstruction() throws Exception {
        // ConstructBuild updates path costs. Load those services only for this full-world test.
        Vars.pathfinder = new Pathfinder();
        Vars.controlPath = new ControlPathfinder();
        Vars.fogControl = new mindustry.game.FogControl();
        HeadlessTestEnv.resetWorld(32, 32);
        Team team = Team.sharded;
        var marine = Vars.content.block("detuned-string-core-marine");
        var breeze = Vars.content.unit("detuned-string-breeze");
        var home = place(Blocks.coreShard, 5, 5, team);
        var builder = UnitTypes.alpha.create(team);
        var rules = Vars.state.rules;
        var sector = rules.sector;
        boolean infinite = rules.infiniteResources;
        try {
            rules.sector = Planets.serpulo.getStartSector();
            rules.infiniteResources = false;
            marine.clearUnlock();
            breeze.clearUnlock();
            for (int x = 14; x <= 15; x++) for (int y = 14; y <= 15; y++) {
                Vars.world.tile(x, y).setFloor(Blocks.water.asFloor());
            }
            assertTrue(!Build.validPlace(marine, team, 14, 14, 0), "unresearched marine core");
            marine.unlock();
            assertTrue(!Build.validPlace(marine, team, 15, 14, 0), "half-beached marine core");
            assertTrue(Build.validPlace(marine, team, 14, 14, 0), "free water without a core zone");
            for (var cost : marine.requirements) home.items.set(cost.item, cost.amount);
            Build.beginPlace(builder, marine, team, 14, 14, 0, null);
            assertTrue(Vars.world.build(14, 14) instanceof ConstructBuild, "expected a paid build site");
            var site = (ConstructBuild)Vars.world.build(14, 14);
            site.construct(builder, home, 1f, null);
            var base = (CoreBlock.CoreBuild)Vars.world.build(14, 14);
            assertTrue(base.block == marine && marine.requirements.length > 0 && home.items.empty(), "core cost");
            assertTrue(pack(base, 0f) == null && base.isValid(), "missing Breeze research");

            rules.infiniteResources = true;
            for (var land : new Block[]{Blocks.coreShard, Blocks.coreFoundation, Blocks.coreNucleus}) {
                for (int x = 14; x <= 15; x++) for (int y = 14; y <= 15; y++) {
                    assertTrue(!Build.validPlace(land, team, x, y, 0), "upgraded marine core into " + land);
                }
                Build.beginPlace(builder, land, team, 14, 14, 0, null);
                assertTrue(base.isValid(), "marine core replaced by " + land);
            }
            assertTrue(Build.validPlace(Blocks.coreFoundation, team, 5, 5, 0), "normal land upgrade blocked");
            breeze.unlock();
            Unit ship = pack(base, 0f);
            assertTrue(ship != null && ship.type == breeze, "researched Breeze unavailable");
            Vars.world.tile(15, 15).setFloor(Blocks.deepwater.asFloor());
            assertTrue(deploy(ship, 14, 14).block == marine, "Breeze did not restore the marine core");
        } finally {
            rules.sector = sector;
            rules.infiniteResources = infinite;
        }
        System.out.println("[PASS] Paid water construction, separate Breeze research and land-only core upgrades");
    }

    private static void attackMobileCore() throws Exception {
        HeadlessTestEnv.resetWorld(96, 64);
        var rules = Vars.state.rules;
        boolean attack = rules.attackMode, rts = Team.crux.rules().rtsAi;
        try {
            for (var tile : Vars.world.tiles) {
                if (tile.y < 40) tile.setFloor(Blocks.deepwater.asFloor());
            }
            Events.fire(new EventType.WorldLoadEvent());
            rules.attackMode = true;
            Team.crux.rules().rtsAi = false;
            place(Blocks.coreShard, 5, 54, Team.crux);
            var core = (CoreBlock.CoreBuild)place(Vars.content.block("detuned-string-core-marine"), 78, 20, Team.sharded);
            var ship = UnitTypes.risso.spawn(Team.crux, 32 * 8f, 20 * 8f);
            var air = UnitTypes.flare.spawn(Team.crux, 32 * 8f, 20 * 8f);
            var pilot = (AIController)air.controller();
            assertTrue(ship.closestEnemyCore() == core, "missing initial naval objective");
            Unit breeze = pack(core, 90f);
            Vars.state.teams.updateTeamStats();
            assertTrue(Team.sharded.cores().isEmpty() && ship.closestEnemyCore() == null, "mobile-only setup");
            assertTrue(pilot.findMainTarget(air.x, air.y, air.range(), true, true) == breeze,
                "aircraft ignored the last Breeze beyond weapon range");
            assertTrue(pilot.findMainTarget(air.x, air.y, air.range(), true, false) == null,
                "air-only mount targeted a surface vessel");
            awaitPursuit(ship, 1, "ship stalled after the last core packed");
            breeze.set(5 * 8f, 20 * 8f);
            ship.vel.setZero();
            awaitPursuit(ship, -1, "ship pursued a stale position");
            boolean fired = false;
            for (int i = 0; i < 300 && !fired; i++) {
                Time.time++;
                Vars.state.teams.updateTeamStats();
                ship.controller().updateUnit();
                ship.move(ship.vel.x, ship.vel.y);
                for (var mount : ship.mounts) if (mount.shoot && mount.target == breeze) fired = true;
            }
            assertTrue(fired, "ship never closed to firing range on Breeze");
            Team.crux.rules().rtsAi = true;
            var idle = (CommandAI)UnitTypes.risso.spawn(Team.crux, 44 * 8f, 20 * 8f).controller();
            var busy = (CommandAI)UnitTypes.risso.spawn(Team.crux, 46 * 8f, 20 * 8f).controller();
            busy.commandPosition(new Vec2(200f, 150f));
            Vars.state.teams.updateTeamStats();
            Events.fire(EventType.Trigger.afterGameUpdate);
            assertTrue(idle.attackTarget == breeze && busy.attackTarget == null && busy.hasCommand(), "RTS idle orders");
            var deployed = deploy(breeze, 5, 20);
            assertTrue(deployed != null && ship.closestEnemyCore() == deployed
                && pilot.findMainTarget(air.x, air.y, air.range(), true, true) == deployed, "deployment left a stale objective");
            deployed.tile.setAir();
            Team.crux.rules().rtsAi = false;
            var ground = UnitTypes.dagger.spawn(Team.crux, 20 * 8f, 50 * 8f);
            var land = aleph.spawn(Team.sharded, 80 * 8f, 50 * 8f);
            Vars.state.teams.updateTeamStats();
            awaitPursuit(ground, 1, "ground attacker ignored land MCV");
            land.remove();
            ground.vel.setZero();
            ground.controller().updateUnit();
            assertTrue(ground.vel.isZero(), "attacker chased removed MCV");
        } finally {
            rules.attackMode = attack;
            Team.crux.rules().rtsAi = rts;
        }
        System.out.println("[PASS] Enemy ships, aircraft, land waves and idle RTS squads attack the last mobile core");
    }

    private static void awaitPursuit(Unit attacker, int direction, String message) throws InterruptedException {
        // Native path requests are calculated on the Control Pathfinder thread.
        long start = Time.millis();
        while (Time.timeSinceMillis(start) < 3000L) {
            Time.time++;
            attacker.controller().updateUnit();
            if (attacker.vel.x * direction > 0.1f) return;
            Thread.sleep(2);
        }
        throw new AssertionError(message + " " + attacker.controller() + " " + attacker.vel);
    }

    private static void marineQuota() throws Exception {
        HeadlessTestEnv.resetWorld(48, 48);
        Team own = Team.sharded;
        var marine = Vars.content.block("detuned-string-core-marine");
        var breeze = Vars.content.unit("detuned-string-breeze");
        var builder = UnitTypes.alpha.create(own);
        float enemyRadius = Vars.state.rules.enemyCoreBuildRadius;
        for (int x = 12; x <= 28; x++) for (int y = 12; y <= 15; y++) {
            Vars.world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        }
        var rules = Vars.state.rules;
        boolean infinite = rules.infiniteResources;
        try {
            rules.infiniteResources = false;
            place(Blocks.coreShard, 42, 42, Team.crux);
            rules.enemyCoreBuildRadius = 0f;
            assertTrue(!Build.validPlace(marine, own, 12, 12, 0), "foreign land core granted a slot");
            var land = (CoreBlock.CoreBuild)place(Blocks.coreShard, 5, 5, own);
            assertTrue(Build.validPlace(marine, own, 12, 12, 0), "first marine slot unavailable");
            Build.beginPlace(builder, marine, own, 12, 12, 0, null);
            assertTrue(Vars.world.build(12, 12) instanceof ConstructBuild
                && Build.validPlace(marine, own, 12, 12, 0), "cannot resume reserved site");
            Build.beginPlace(builder, marine, own, 16, 12, 0, null);
            assertTrue(Vars.world.build(16, 12) == null, "simultaneous builds bypassed the slot");
            Vars.world.tile(12, 12).setAir();
            assertTrue(Build.validPlace(marine, own, 16, 12, 0), "cancelled site held a slot");
            var sea = (CoreBlock.CoreBuild)place(marine, 12, 12, own);
            assertTrue(!Build.validPlace(marine, own, 16, 12, 0), "marine core funded itself");
            Unit ship = pack(sea, 90f);
            assertTrue(ship != null && !Build.validPlace(marine, own, 16, 12, 0), "packing freed a slot");
            Vars.state.teams.updateTeamStats();
            assertTrue(!Build.validPlace(marine, own, 16, 12, 0), "recount lost Breeze");
            var second = place(Blocks.coreFoundation, 5, 20, own);
            assertTrue(Build.validPlace(marine, own, 16, 12, 0), "second land core gave no slot");
            var extra = breeze.spawn(own, 20 * Vars.tilesize, 12 * Vars.tilesize);
            assertTrue(!Build.validPlace(marine, own, 16, 12, 0), "arriving ship not counted");
            second.tile.setAir();
            Unit mobileLand = pack(land, 0f);
            assertTrue(mobileLand != null && deploy(ship, 12, 12) != null && deploy(extra, 20, 12) != null,
                "lost land cores prevented deployment of existing ships");
            Vars.world.tile(12, 12).setAir();
            Vars.world.tile(20, 12).setAir();
            assertTrue(!Build.validPlace(marine, own, 16, 12, 0), "packed land core supplied a slot");
            assertTrue(deploy(mobileLand, 5, 5) != null && Build.validPlace(marine, own, 16, 12, 0),
                "redeployed land core did not restore its slot");
            var last = breeze.spawn(own, 12 * Vars.tilesize, 12 * Vars.tilesize);
            last.remove();
            assertTrue(Build.validPlace(marine, own, 16, 12, 0), "departed ship retained a slot");
            var conveyor = place(Blocks.payloadConveyor, 32, 12, own);
            conveyor.handlePayload(conveyor, new UnitPayload(last));
            assertTrue(!Build.validPlace(marine, own, 16, 12, 0), "Breeze in payload transit freed a slot");
            conveyor.takePayload();
            assertTrue(Build.validPlace(marine, own, 16, 12, 0), "empty conveyor retained a slot");
            place(marine, 12, 12, own);
            rules.infiniteResources = true;
            assertTrue(Build.validPlace(marine, own, 16, 12, 0), "sandbox quota");
        } finally {
            rules.infiniteResources = infinite;
            rules.enemyCoreBuildRadius = enemyRadius;
        }
        System.out.println("[PASS] Per-team marine quota, construction, cancellation, both MCV forms and reinforcements");
    }

    private static void test14CoreHealth() throws Exception {
        Team team = Team.sharded;
        Block marine = Vars.content.block("detuned-string-core-marine");
        for (Block block : new Block[]{marine, Blocks.coreShard, Blocks.coreFoundation, Blocks.coreNucleus}) {
            resetWorld();
            if (block == marine) {
                for (int x = 9; x <= 12; x++) for (int y = 9; y <= 12; y++) {
                    Vars.world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
                }
            }
            var core = (CoreBlock.CoreBuild)place(block, 10, 10, team);
            core.health = 0f;
            assertTrue(pack(core, 90f) == null && core.isValid(), "T14: packed a destroyed core: " + block);
            core.health = core.maxHealth * .75f;
            Unit vehicle = pack(core, 90f);
            assertTrue(vehicle != null && vehicle.healthf() == .75f, "T14: lost health fraction on pack: " + block);
            vehicle.health = 0f;
            assertTrue(deploy(vehicle, 10, 10) == null && vehicle.isAdded(), "T14: deployed a destroyed MCV: " + block);
            vehicle.health = vehicle.maxHealth * .25f;
            core = deploy(vehicle, 10, 10);
            assertTrue(core != null && core.healthf() == .25f, "T14: ignored damage while moving: " + block);
            assertTrue(Vars.indexer.getDamaged(team).contains(core, true),
                "T14: damaged core missing from repair targets: " + block);
            vehicle = pack(core, 90f);
            vehicle.health = 1f;
            for (int cycle = 0; cycle < 5; cycle++) {
                core = deploy(vehicle, 10, 10);
                assertTrue(core != null && core.health > 0f && Math.abs(core.healthf() - 1f / vehicle.maxHealth) < .000001f,
                    "T14: critical HP rounded or lost on deploy: " + block);
                vehicle = pack(core, 90f);
                assertTrue(vehicle != null && Math.abs(vehicle.health - 1f) < .0001f,
                    "T14: repeated conversion changed critical HP: " + block);
            }
        }
        System.out.println("[PASS] Test 14: Core/MCV health fractions, mobile damage, repair indexing and critical HP");
    }

    private static void test15MarineStores() throws Exception {
        resetWorld();
        Team team = Team.sharded;
        for (int x = 8; x <= 22; x++) for (int y = 8; y <= 12; y++) {
            Vars.world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        }
        var marine = Vars.content.block("detuned-string-core-marine");
        var land = place(Blocks.coreShard, 5, 20, team);
        var first = (CoreBlock.CoreBuild)place(marine, 10, 10, team);
        var second = (CoreBlock.CoreBuild)place(marine, 20, 10, team);
        // Emulate the old plain CoreBuild layout, including the missing power/liquid modules.
        land.health = 120f;
        var bytes = new ByteArrayOutputStream();
        land.writeAll(new Writes(new DataOutputStream(bytes)));
        first.readAll(new Reads(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))), land.version());
        assertTrue(first.health == 1350f && first.version() == 2, "T15: 120/160 HP legacy save migration");
        first.power.status = .4f;
        second.power.status = .9f;
        Building pipe = place(Blocks.conduit, 9, 10, team);
        pipe.liquids.add(Liquids.water, 5f);
        assertTrue(pipe.moveLiquid(first, Liquids.water) == 5f && second.sense(Liquids.water) == 5d,
            "T15: direct pipe did not fill the shared pool");
        first.handleLiquid(pipe, Liquids.water, 1395f);
        first.handleLiquid(pipe, Liquids.oil, 100f);
        first.handleLiquid(pipe, Liquids.cryofluid, 2100f);
        first.setProp(Liquids.oil, 5000d);
        assertTrue(second.sense(Liquids.oil) == 2000d && second.sense(LAccess.totalLiquids) == 5400d,
            "T15: world processor bypassed shared pool limit");
        second.setProp(Liquids.oil, 100d);
        assertTrue(first.sense(LAccess.totalLiquids) == 3500d && second.liquids.get(Liquids.oil) == 50f,
            "T15: world processor only updated one tank");
        assertTrue(second.sense(LAccess.liquidCapacity) == 2000d && second.sense(Liquids.cryofluid) == 2000d
            && !first.acceptLiquid(pipe, Liquids.cryofluid) && first.acceptLiquid(pipe, Liquids.oil)
            && land.liquids == null, "T15: per-liquid capacity or land core isolation");
        Unit a = pack(first, 90f);
        assertTrue(second.sense(Liquids.water) == 1000d && second.sense(Liquids.oil) == 100d
            && second.sense(Liquids.cryofluid) == 1000d && second.power.status == .9f,
            "T15: early pack should only seal excess by liquid kind");
        Unit b = pack(second, 90f);
        first = deploy(a, 10, 10);
        assertTrue(first.power.status == .4f && first.sense(Liquids.water) == 400d
            && first.sense(Liquids.oil) == 0d && first.sense(Liquids.cryofluid) == 1000d,
            "T15: wrong overflow charge or cargo");
        second = deploy(b, 20, 10);
        assertTrue(second.power.status == .9f && first.power.status == .4f
            && second.sense(Liquids.water) == 1400d && first.sense(Liquids.oil) == 100d
            && second.sense(Liquids.cryofluid) == 2000d && first.liquids.get(Liquids.water) == 700f,
            "T15: last marine core cargo was lost or duplicated");
        System.out.println("[PASS] Test 15: Legacy HP, shared marine tanks, per-liquid overflow and sealed energy");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEq(long actual, long expected, String msg) {
        if (actual != expected) throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
    }
}
