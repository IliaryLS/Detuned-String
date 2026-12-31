package detunedstring;

import mindustry.Vars;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.mod.Mods;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.Turret;

import java.io.File;
import java.lang.reflect.Method;

/**
 * Headless Mindustry v160.8 behavioral test suite for native Java Peregrine Counterpoint
 * anti-missile interception (JSON-driven interceptTargetNames & interceptAmmo).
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
        Mods.LoadedMod loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-antimissile-test-data");

        peregrine = Vars.content.block("detuned-string-peregrine");
        einsteinium = Vars.content.item("detuned-string-einsteinium");
        counterpointMissile = Vars.content.unit("detuned-string-peregrine-missile-counterpoint");
        scatheMissile = Vars.content.unit("scathe-missile");
        fractalMissile = Vars.content.unit("detuned-string-peregrine-missile-fractal");

        Class<?> turretClass = loaded.loader.loadClass("detunedstring.world.blocks.defense.PeregrineTurretBlock");
        isInterceptableMethod = turretClass.getMethod("isInterceptable", UnitType.class);
        interceptableCountMethod = turretClass.getMethod("interceptableCount");

        test1MissileRegistry(turretClass);
        test2TargetsNearestEnemyMissile();
        test3ValidateTargetLifecycle();
        test4EinsteiniumDoesNotAutoIntercept();

        System.out.println("ALL 4 ANTI-MISSILE BEHAVIORAL TESTS PASSED!");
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
        return (boolean) isInterceptableMethod.invoke(peregrine, t);
    }

    private static void test1MissileRegistry(Class<?> turretClass) throws Exception {
        assertTrue(turretClass.isInstance(peregrine), "T1: peregrine must be instance of PeregrineTurretBlock");
        assertEq((int) interceptableCountMethod.invoke(peregrine), 7, "T1: must register all 7 strategic missile types from JSON");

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
        System.out.println("[PASS] Test 1: PeregrineTurretBlock JSON-driven interceptTargetNames (7 missiles)");
    }

    private static void test2TargetsNearestEnemyMissile() throws Exception {
        HeadlessTestEnv.resetWorld(32, 32);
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
        HeadlessTestEnv.resetWorld(32, 32);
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
        HeadlessTestEnv.resetWorld(32, 32);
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
