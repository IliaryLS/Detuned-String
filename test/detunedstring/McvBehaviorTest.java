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
import mindustry.Vars;
import mindustry.ai.UnitCommand;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Planets;
import mindustry.content.UnitTypes;
import mindustry.core.ContentLoader;
import mindustry.core.FileTree;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.entities.EntityCollisions;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.CacheLayer;
import mindustry.logic.GlobalVars;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.storage.CoreBlock;

import java.io.File;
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
        canDeployAtMethod = mcvClass.getMethod("canDeployAt", Team.class, Block.class, int.class, int.class, Unit.class);
        packCoreMethod = mcvClass.getMethod("packCore", CoreBlock.CoreBuild.class, float.class);
        deployMcvMethod = mcvClass.getMethod("deployMcv", Unit.class, int.class, int.class);
        reserveForMethod = mcvClass.getMethod("reserveFor", Team.class);
        clearAllMethod = mcvClass.getMethod("clearAll");

        test1CommandRegisteredOnAllMcvs();
        test2PackKeepLastAndOverflowReserve();
        test3DeployInPlaceViaCommandAI();
        test4TerrainAndObstacleValidation();
        test5MoveToTargetDeployViaCommandAI();
        test6AllThreeTiersRoundTrip();
        test7CampaignMcvUnlockGate();

        System.out.println("ALL 7 MCV BEHAVIORAL TESTS PASSED!");
    }

    private static void resetWorld() throws Exception {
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

    private static void test2PackKeepLastAndOverflowReserve() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        CoreBlock.CoreBuild c1 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 10, 10, t);
        assertTrue(pack(c1, 0f) == null, "T2: packing the last remaining core must be blocked");
        assertTrue(c1.isValid(), "T2: last core must remain intact");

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
        assertEq(inCore + inReserve, 6000, "T2: copper must be 100% conserved between surviving core and reserve");
        System.out.println("[PASS] Test 2: Pack keep-last guard, HP transfer, and overflow item conservation");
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

        for (int i = 0; i < 80 && mcv.isAdded(); i++) {
            Time.delta = 1f;
            Time.time += 1f;
            mcv.command().updateUnit();
        }

        assertTrue(!mcv.isAdded(), "T3: MCV must despawn after in-place CommandAI deploy");
        Building deployed = Vars.world.build(16, 16);
        assertTrue(deployed instanceof CoreBlock.CoreBuild && deployed.block == Blocks.coreShard,
            "T3: core-shard must be placed at MCV tile");
        assertTrue(Math.abs(deployed.health - 420f) < 0.01f, "T3: deployed core HP must match MCV HP");
        assertEq(t.core().items.get(Items.copper), 4000 + 1500, "T3: reserved overflow items must restore on deploy");
        assertEq(reserve(t).get(Items.copper, 0), 0, "T3: team reserve must drain to 0");
        System.out.println("[PASS] Test 3: In-place Deploy Core CommandAI, HP transfer, and reserve refill");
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

        Vec2 dest = new Vec2(14 * Vars.tilesize, 16 * Vars.tilesize); // 6 tiles away
        mcv.command().commandPosition(dest);
        mcv.command().command(deployCmd);
        mcv.command().targetPos = dest.cpy();

        for (int i = 0; i < 240 && mcv.isAdded(); i++) {
            Time.delta = 1f;
            Time.time += 1f;
            mcv.command().updateUnit();
            mcv.move(mcv.vel.x, mcv.vel.y);
            mcv.vel.scl(0.85f);
        }

        assertTrue(!mcv.isAdded(), "T5: MCV must drive to target and deploy");
        Building deployed = Vars.world.build(14, 16);
        assertTrue(deployed instanceof CoreBlock.CoreBuild && deployed.block == Blocks.coreShard,
            "T5: core-shard must deploy at target tile (14,16)");
        System.out.println("[PASS] Test 5: Move-to-target Deploy Core CommandAI (6 tiles)");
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

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEq(long actual, long expected, String msg) {
        if (actual != expected) throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
    }
}
