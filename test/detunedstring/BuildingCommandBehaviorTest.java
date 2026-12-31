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
import arc.util.Time;
import mindustry.Vars;
import mindustry.ai.BlockIndexer;
import mindustry.content.Blocks;
import mindustry.content.Planets;
import mindustry.content.UnitTypes;
import mindustry.core.ContentLoader;
import mindustry.core.FileTree;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.graphics.CacheLayer;
import mindustry.logic.GlobalVars;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.storage.CoreBlock;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Headless Mindustry v160.8 behavioral test suite for RTS commandable Cores (pack)
 * and Turrets (target unit / target building / force-fire ground / clear).
 */
public class BuildingCommandBehaviorTest {
    private static UnitType aleph;
    private static Method handleMethod;
    private static Method stepMethod;
    private static Method clearAllMethod;
    private static Method getOrderMethod;
    private static Method isForceEnabledMethod;
    private static Field orderModeField;
    private static Vec2 cmdEnableForce;
    private static Vec2 cmdDisableForce;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: BuildingCommandBehaviorTest <path-to-DetunedString.jar>");
        }
        File jarFile = new File(args[0]);
        File tempData = new File(jarFile.getParentFile(), "headless-bcmd-test-data");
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

        aleph = Vars.content.unit("detuned-string-aleph");
        Class<?> sysClass = loaded.loader.loadClass("detunedstring.world.command.BuildingCommandSystem");
        Class<?> orderClass = loaded.loader.loadClass("detunedstring.world.command.BuildingCommandSystem$TurretOrder");
        handleMethod = sysClass.getMethod("handleBuildingCommand", Player.class, Building.class, Vec2.class);
        stepMethod = sysClass.getMethod("step");
        clearAllMethod = sysClass.getMethod("clearAll");
        getOrderMethod = sysClass.getMethod("getTurretOrder", Turret.TurretBuild.class);
        isForceEnabledMethod = sysClass.getMethod("isForceAttackEnabled", Turret.TurretBuild.class);
        orderModeField = orderClass.getField("mode");
        cmdEnableForce = (Vec2) sysClass.getField("CMD_ENABLE_FORCE_ATTACK").get(null);
        cmdDisableForce = (Vec2) sysClass.getField("CMD_DISABLE_FORCE_ATTACK").get(null);

        test1CommandableFlags();
        test2CorePackCommand();
        test3TurretTargetUnit();
        test4TurretTargetBuilding();
        test5TurretForcePositionAndClear();

        System.out.println("ALL 5 BUILDING COMMAND BEHAVIORAL TESTS PASSED!");
    }

    private static void resetWorld() throws Exception {
        clearAllMethod.invoke(null);
        Groups.clear();
        Vars.state.teams = new Teams();
        Vars.state.rules.sector = null;
        Time.delta = 1f;
        int w = 48, h = 48;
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

    private static void issueCommand(Building b, float wx, float wy) {
        Events.fire(new EventType.BuildingCommandEvent(null, b, new Vec2(wx, wy)));
    }

    private static String orderMode(Turret.TurretBuild turret) throws Exception {
        Object order = getOrderMethod.invoke(null, turret);
        if (order == null) return null;
        return String.valueOf(orderModeField.get(order));
    }

    private static void test1CommandableFlags() throws Exception {
        resetWorld();
        assertTrue(Blocks.coreShard.commandable, "coreShard must be commandable");
        assertTrue(Blocks.coreFoundation.commandable, "coreFoundation must be commandable");
        assertTrue(Blocks.coreNucleus.commandable, "coreNucleus must be commandable");
        assertTrue(Blocks.duo.commandable, "vanilla duo must be commandable");
        assertTrue(Blocks.spectre.commandable, "vanilla spectre must be commandable");
        assertTrue(Vars.content.block("detuned-string-cutstream").commandable, "mod cutstream must be commandable");
        assertTrue(Vars.content.block("detuned-string-peregrine").commandable, "mod peregrine must be commandable");

        // Crucially verify placed friendly core returns isCommandable()==true during normal gameplay (not editor)
        Vars.state.rules.defaultTeam = Team.sharded;
        Vars.state.rules.editor = false;
        CoreBlock.CoreBuild core = (CoreBlock.CoreBuild) place(Blocks.coreShard, 10, 10, Team.sharded);
        assertTrue(core.isCommandable(), "Placed friendly coreShard must return isCommandable()==true in gameplay");
        System.out.println("[PASS] Test 1: Cores (including CoreBuild.isCommandable()) and turrets are commandable");
    }

    private static void test2CorePackCommand() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        CoreBlock.CoreBuild c1 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 8, 8, t);

        // Last core -> blocked
        issueCommand(c1, c1.x, c1.y);
        assertTrue(c1.isValid() && Vars.world.build(8, 8) == c1, "T2: last core must not pack on command");

        CoreBlock.CoreBuild c2 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 20, 8, t);

        // Campaign locked -> blocked
        Vars.state.rules.sector = Planets.serpulo.sectors.first();
        try {
            aleph.clearUnlock();
            issueCommand(c2, c2.x, c2.y);
            assertTrue(c2.isValid() && Vars.world.build(20, 8) == c2, "T2: locked MCV must block core pack command");

            // Unlock -> in-place pack succeeds
            aleph.unlock();
            issueCommand(c2, c2.x, c2.y);
            assertTrue(Vars.world.tile(20, 8).block() == Blocks.air, "T2: unlocked core must pack in place");
        } finally {
            Vars.state.rules.sector = null;
        }

        // Remote rally point -> packs and orders MCV to move there
        CoreBlock.CoreBuild c3 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 20, 20, t);
        Vec2 rally = new Vec2(32 * Vars.tilesize, 20 * Vars.tilesize);
        issueCommand(c3, rally.x, rally.y);
        assertTrue(Vars.world.tile(20, 20).block() == Blocks.air, "T2: remote command must pack core");

        Unit spawned = null;
        for (Unit u : Groups.unit) {
            if (u != null && u.type == aleph && u.within(20 * Vars.tilesize, 20 * Vars.tilesize, 8f)) {
                spawned = u;
                break;
            }
        }
        assertTrue(spawned != null && spawned.isCommandable(), "T2: spawned MCV must exist and be commandable");
        assertTrue(spawned.command().targetPos != null && spawned.command().targetPos.within(rally, 2f),
            "T2: spawned MCV must receive rally move targetPos");

        System.out.println("[PASS] Test 2: Core pack command (last-core guard, unlock gate, in-place & remote rally)");
    }

    private static void test3TurretTargetUnit() throws Exception {
        resetWorld();
        Turret.TurretBuild turret = (Turret.TurretBuild) place(Blocks.duo, 10, 10, Team.sharded);
        Unit enemy = UnitTypes.dagger.create(Team.crux);
        enemy.set(16 * Vars.tilesize, 10 * Vars.tilesize);
        enemy.add();

        issueCommand(turret, enemy.x, enemy.y);
        assertTrue("TARGET_UNIT".equals(orderMode(turret)), "T3: must enter TARGET_UNIT mode");
        assertTrue(turret.target == enemy && turret.logicShooting && turret.logicControlTime > 0f,
            "T3: turret must aim and shoot in-range enemy unit");

        // Move enemy -> turret tracks it
        enemy.set(18 * Vars.tilesize, 12 * Vars.tilesize);
        stepMethod.invoke(null);
        assertTrue(turret.targetPos.within(enemy.x, enemy.y, 12f), "T3: turret must track moving enemy unit");

        // Enemy dies -> order auto-clears
        enemy.destroy();
        stepMethod.invoke(null);
        assertTrue(orderMode(turret) == null && !turret.logicShooting && turret.logicControlTime == 0f,
            "T3: dead target unit must auto-clear turret order");

        System.out.println("[PASS] Test 3: Turret TARGET_UNIT tracking and auto-clear on death");
    }

    private static void test4TurretTargetBuilding() throws Exception {
        resetWorld();
        Turret.TurretBuild turret = (Turret.TurretBuild) place(Blocks.duo, 10, 10, Team.sharded);
        Building enemyWall = place(Blocks.copperWall, 15, 10, Team.crux);

        issueCommand(turret, enemyWall.x, enemyWall.y);
        assertTrue("TARGET_BUILDING".equals(orderMode(turret)), "T4: must enter TARGET_BUILDING mode");
        assertTrue(turret.target == enemyWall && turret.logicShooting && turret.logicControlTime > 0f,
            "T4: turret must aim and shoot in-range enemy building");

        enemyWall.kill();
        stepMethod.invoke(null);
        assertTrue(orderMode(turret) == null && !turret.logicShooting && turret.logicControlTime == 0f,
            "T4: destroyed building must auto-clear turret order");

        System.out.println("[PASS] Test 4: Turret TARGET_BUILDING focus and auto-clear on destruction");
    }

    private static void test5TurretForcePositionAndClear() throws Exception {
        resetWorld();
        Turret.TurretBuild turret = (Turret.TurretBuild) place(Blocks.duo, 10, 10, Team.sharded);

        // In default Auto/Focus mode, commanding on empty ground must NOT force-fire
        float tx = 16 * Vars.tilesize;
        float ty = 12 * Vars.tilesize;
        issueCommand(turret, tx, ty);
        assertTrue(orderMode(turret) == null && !turret.logicShooting,
            "T5: default mode must NOT force-fire empty ground");

        // Enable Force Attack command explicitly via sentinel
        issueCommand(turret, cmdEnableForce.x, cmdEnableForce.y);
        assertTrue((boolean) isForceEnabledMethod.invoke(null, turret), "T5: Force Attack mode must be enabled");

        // In-range empty ground -> FORCE_POSITION and fires
        issueCommand(turret, tx, ty);
        assertTrue("FORCE_POSITION".equals(orderMode(turret)), "T5: must enter FORCE_POSITION mode");
        assertTrue(turret.target == null && turret.logicShooting && turret.targetPos.within(tx, ty, 0.5f),
            "T5: turret must force-fire exact in-range ground coordinates");

        // Out-of-range empty ground -> aims without wasting ammo
        float fx = 42 * Vars.tilesize;
        float fy = 42 * Vars.tilesize;
        issueCommand(turret, fx, fy);
        assertTrue(!turret.logicShooting && turret.targetPos.within(fx, fy, 0.5f),
            "T5: out-of-range FORCE_POSITION must aim without firing");

        // Disable Force Attack via sentinel -> clears mode and order
        issueCommand(turret, cmdDisableForce.x, cmdDisableForce.y);
        assertTrue(!((boolean) isForceEnabledMethod.invoke(null, turret))
            && orderMode(turret) == null && turret.logicControlTime == 0f && !turret.logicShooting,
            "T5: CMD_DISABLE_FORCE_ATTACK must clear force-attack mode and manual order");

        // Self-tap also clears force-attack mode and order
        issueCommand(turret, cmdEnableForce.x, cmdEnableForce.y);
        issueCommand(turret, tx, ty);
        issueCommand(turret, turret.x, turret.y);
        assertTrue(!((boolean) isForceEnabledMethod.invoke(null, turret))
            && orderMode(turret) == null && turret.logicControlTime == 0f && !turret.logicShooting,
            "T5: self-tap must clear force-attack mode and turret order");

        System.out.println("[PASS] Test 5: Force-attack strictly gated by explicit command, in/out range, disable & self-tap clear");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("ASSERTION FAILED: " + msg);
    }
}
