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
import mindustry.Vars;
import mindustry.ai.BlockIndexer;
import mindustry.ai.ControlPathfinder;
import mindustry.ai.Pathfinder;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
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
import mindustry.world.blocks.defense.turrets.Turret;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Headless Mindustry v160.8 behavioral test suite for native Java Peregrine Counterpoint
 * anti-missile interception (replacing scathe-antimissile-wp.mlog v2.8).
 */
public class AntiMissileBehaviorTest {
    private static Block peregrine;
    private static Item einsteinium;
    private static UnitType counterpointMissile;
    private static UnitType scatheMissile;
    private static UnitType fractalMissile;
    private static Method isInterceptableMethod;
    private static Method interceptableCountMethod;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: AntiMissileBehaviorTest <path-to-DetunedString.jar>");
        }
        File jarFile = new File(args[0]);
        File tempData = new File(jarFile.getParentFile(), "headless-antimissile-test-data");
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
        Vars.indexer = new BlockIndexer();
        Vars.pathfinder = new Pathfinder();
        Vars.controlPath = new ControlPathfinder();
        Groups.init();
        CacheLayer.init();

        Vars.mods.load();
        Vars.content.createBaseContent();
        Vars.content.createModContent();
        Vars.content.init();
        Events.fire(new EventType.ContentInitEvent());

        Mods.LoadedMod loaded = Vars.mods.locateMod(DetunedStringMod.MOD_NAME);
        assertTrue(loaded != null && !loaded.hasContentErrors(), "Mod must load with 0 content errors");

        peregrine = Vars.content.block("detuned-string-peregrine");
        einsteinium = Vars.content.item("detuned-string-einsteinium");
        counterpointMissile = Vars.content.unit("detuned-string-peregrine-missile-counterpoint");
        scatheMissile = Vars.content.unit("scathe-missile");
        fractalMissile = Vars.content.unit("detuned-string-peregrine-missile-fractal");

        Class<?> turretClass = loaded.loader.loadClass("detunedstring.world.blocks.defense.PeregrineTurretBlock");
        isInterceptableMethod = turretClass.getMethod("isInterceptableMissile", UnitType.class);
        interceptableCountMethod = turretClass.getMethod("interceptableCount");

        test1MissileRegistry(turretClass);
        test2TargetsNearestEnemyMissile();
        test3ValidateTargetLifecycle();
        test4EinsteiniumDoesNotAutoIntercept();

        System.out.println("ALL 4 ANTI-MISSILE BEHAVIORAL TESTS PASSED!");
    }

    private static void resetWorld() {
        Groups.clear();
        Vars.state.teams = new Teams();
        Vars.state.rules.unitCap = 32;
        Time.delta = 1f;
        int w = 32, h = 32;
        Vars.world.tiles = new Tiles(w, h);
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                Vars.world.tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
            }
        }
        Events.fire(new EventType.WorldLoadEvent());
        Vars.state.set(GameState.State.playing);
    }

    private static Turret.TurretBuild placeTurret(int x, int y, Team team) {
        Tile t = Vars.world.tile(x, y);
        t.setBlock(peregrine, team);
        return (Turret.TurretBuild) t.build;
    }

    private static void loadItem(Building b, Item item, int count) {
        for (int i = 0; i < count; i++) {
            b.handleItem(b, item);
        }
    }

    private static boolean isInterceptable(UnitType t) throws Exception {
        return (boolean) isInterceptableMethod.invoke(null, t);
    }

    private static void test1MissileRegistry(Class<?> turretClass) throws Exception {
        assertTrue(turretClass.isInstance(peregrine), "T1: peregrine must be instance of PeregrineTurretBlock");
        assertEq((int) interceptableCountMethod.invoke(null), 7, "T1: must register all 7 strategic missile types");

        String[] expected = {
            "scathe-missile",
            "scathe-missile-phase",
            "scathe-missile-surge",
            "detuned-string-meridian-missile-oblivion",
            "detuned-string-peregrine-missile-requiem",
            "detuned-string-peregrine-missile-photolysis",
            "detuned-string-peregrine-missile-fractal"
        };
        for (String name : expected) {
            UnitType ut = Vars.content.unit(name);
            assertTrue(ut != null && isInterceptable(ut), "T1: missing or unrecognized missile " + name);
        }
        assertTrue(!isInterceptable(UnitTypes.dagger), "T1: dagger must NOT be interceptable");
        assertTrue(!isInterceptable(counterpointMissile), "T1: counterpoint interceptor must NOT be interceptable");
        System.out.println("[PASS] Test 1: PeregrineTurretBlock type & all 7 strategic missile registrations");
    }

    private static void test2TargetsNearestEnemyMissile() throws Exception {
        resetWorld();
        Turret.TurretBuild gun = placeTurret(10, 10, Team.sharded);
        loadItem(gun, Items.titanium, 20);
        gun.liquids.set(Liquids.oil, 50f);
        gun.updateConsumption();

        // Friendly missile (closer) -> must ignore
        Unit friendly = scatheMissile.create(Team.sharded);
        friendly.set(12 * Vars.tilesize, 10 * Vars.tilesize);
        friendly.add();

        // Enemy dagger (even closer) -> must ignore
        Unit enemyDagger = UnitTypes.dagger.create(Team.crux);
        enemyDagger.set(11 * Vars.tilesize, 10 * Vars.tilesize);
        enemyDagger.add();

        // Out-of-range enemy missile (titanium range is 1800 - 120 = 1680)
        Unit farEnemy = scatheMissile.create(Team.crux);
        farEnemy.set(gun.x + 2000f, gun.y);
        farEnemy.add();

        // Two in-range enemy missiles -> must pick the closer one
        Unit midEnemy = scatheMissile.create(Team.crux);
        midEnemy.set(gun.x + 600f, gun.y);
        midEnemy.add();

        Unit nearEnemy = fractalMissile.create(Team.crux);
        nearEnemy.set(gun.x + 300f, gun.y);
        nearEnemy.add();

        gun.getClass().getMethod("findTarget").invoke(gun);
        assertTrue(gun.target == nearEnemy, "T2: must lock onto nearest in-range enemy strategic missile");
        System.out.println("[PASS] Test 2: Locks nearest in-range enemy missile, ignores friendly/dagger/far");
    }

    private static void test3ValidateTargetLifecycle() throws Exception {
        resetWorld();
        Turret.TurretBuild gun = placeTurret(10, 10, Team.sharded);
        loadItem(gun, Items.titanium, 20);
        gun.liquids.set(Liquids.oil, 50f);
        gun.updateConsumption();

        Unit missile = scatheMissile.create(Team.crux);
        missile.set(gun.x + 400f, gun.y);
        missile.add();

        Method findTarget = gun.getClass().getMethod("findTarget");
        Method validateTarget = gun.getClass().getMethod("validateTarget");

        findTarget.invoke(gun);
        assertTrue(gun.target == missile, "T3: should acquire missile");
        assertTrue((boolean) validateTarget.invoke(gun), "T3: should validate live in-range missile");

        // Move out of range
        missile.set(gun.x + 2000f, gun.y);
        assertTrue(!(boolean) validateTarget.invoke(gun), "T3: out-of-range missile must invalidate");

        // Move back in range -> valid again
        missile.set(gun.x + 400f, gun.y);
        assertTrue((boolean) validateTarget.invoke(gun), "T3: back in range must validate");

        // Kill/remove missile -> invalid
        missile.remove();
        assertTrue(!(boolean) validateTarget.invoke(gun), "T3: removed missile must invalidate");

        // Fresh missile, but empty ammo -> invalid
        Unit missile2 = scatheMissile.create(Team.crux);
        missile2.set(gun.x + 400f, gun.y);
        missile2.add();
        findTarget.invoke(gun);
        assertTrue(gun.target == missile2, "T3: should acquire missile2");
        gun.items.clear();
        ((mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild) gun).ammo.clear();
        assertTrue(!(boolean) validateTarget.invoke(gun), "T3: empty ammo must invalidate missile lock");
        System.out.println("[PASS] Test 3: validateTarget lifecycle (range, removal, ammo clear)");
    }

    private static void test4EinsteiniumDoesNotAutoIntercept() throws Exception {
        resetWorld();
        Turret.TurretBuild gun = placeTurret(10, 10, Team.sharded);
        loadItem(gun, einsteinium, 25);
        gun.liquids.set(Liquids.oil, 50f);
        gun.updateConsumption();

        Unit missile = scatheMissile.create(Team.crux);
        missile.set(gun.x + 400f, gun.y);
        missile.add();

        gun.getClass().getMethod("findTarget").invoke(gun);
        assertTrue(gun.target == null, "T4: einsteinium-loaded peregrine must NOT auto-fire at missiles");
        System.out.println("[PASS] Test 4: Einsteinium ammo does not auto-intercept missiles");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEq(long actual, long expected, String msg) {
        if (actual != expected) throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
    }
}
