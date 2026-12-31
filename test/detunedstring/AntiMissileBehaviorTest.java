package detunedstring;

import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.entities.abilities.Ability;
import mindustry.entities.abilities.ShieldArcAbility;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.bullet.BulletType;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Bullet;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.mod.Mods;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.Turret;

import java.io.File;
import java.lang.reflect.Method;

/**
 * Headless Mindustry v160.8 behavioral test suite for native Java Peregrine Counterpoint
 * anti-missile interception, silent missile disarming, and ordinary bullet interception.
 */
public class AntiMissileBehaviorTest {
    private static Block peregrine;
    private static Item einsteinium;
    private static UnitType counterpointMissile;
    private static UnitType scatheMissile;
    private static UnitType fractalMissile;
    private static UnitType requiemMissile;
    private static Class<?> spawnBulletClass;
    private static Class<?> explosionBulletClass;
    private static Class<?> fuseAbilityClass;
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
        requiemMissile = Vars.content.unit("detuned-string-peregrine-missile-requiem");

        Class<?> turretClass = loaded.loader.loadClass("detunedstring.world.blocks.defense.PeregrineTurretBlock");
        spawnBulletClass = loaded.loader.loadClass("detunedstring.entities.bullet.DetunedSpawnBulletType");
        explosionBulletClass = loaded.loader.loadClass("detunedstring.entities.bullet.DetunedExplosionBulletType");
        fuseAbilityClass = loaded.loader.loadClass("detunedstring.entities.abilities.MissileFuseAbility");
        isInterceptableMethod = turretClass.getMethod("isInterceptable", UnitType.class);
        interceptableCountMethod = turretClass.getMethod("interceptableCount");

        test1MissileRegistry(turretClass);
        test2TargetsNearestEnemyMissile();
        test3ValidateTargetLifecycle();
        test4EinsteiniumDoesNotAutoIntercept();
        test5CounterpointPipelineConfiguration();
        test6SilentDisarmVsNormalDetonation();
        test7InterceptsOrdinaryAbsorbableBullets();

        System.out.println("ALL 7 ANTI-MISSILE BEHAVIORAL TESTS PASSED!");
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

    private static void detonateCounterpointAt(float x, float y, Team team) {
        Unit cp = counterpointMissile.create(team);
        cp.set(x, y);
        cp.add();
        BulletType bt = counterpointMissile.weapons.first().bullet;
        // Pass null owner so ExplosionBulletType.killShooter does not recursively trigger cp.destroy() a second time
        Bullet b = bt.create(null, team, x, y, 0f);
        if (b != null) {
            bt.createSplashDamage(b, x, y);
            b.remove();
        }
        Time.update();
        cp.remove();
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

        Unit friendly = scatheMissile.create(Team.sharded);
        friendly.set(12 * Vars.tilesize, 10 * Vars.tilesize);
        friendly.add();

        Unit enemyDagger = UnitTypes.dagger.create(Team.crux);
        enemyDagger.set(11 * Vars.tilesize, 10 * Vars.tilesize);
        enemyDagger.add();

        Unit farEnemy = scatheMissile.create(Team.crux);
        farEnemy.set(gun.x + 2000f, gun.y);
        farEnemy.add();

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

        missile.set(gun.x + 2000f, gun.y);
        assertTrue(!(boolean) validateTarget.invoke(gun), "T3: out-of-range missile must invalidate");

        missile.set(gun.x + 400f, gun.y);
        assertTrue((boolean) validateTarget.invoke(gun), "T3: back in range must validate");

        missile.remove();
        assertTrue(!(boolean) validateTarget.invoke(gun), "T3: removed missile must invalidate");

        Unit missile2 = scatheMissile.create(Team.crux);
        missile2.set(gun.x + 400f, gun.y);
        missile2.add();
        findTarget.invoke(gun);
        assertTrue(gun.target == missile2, "T3: should acquire missile2");
        gun.items.clear();
        ((ItemTurret.ItemTurretBuild) gun).ammo.clear();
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

    private static void test5CounterpointPipelineConfiguration() throws Exception {
        BulletType tiAmmo = ((ItemTurret) peregrine).ammoTypes.get(Items.titanium);
        assertTrue(spawnBulletClass.isInstance(tiAmmo), "T5: titanium ammo must be DetunedSpawnBulletType");

        boolean hasFuse = false;
        for (Ability ab : counterpointMissile.abilities) {
            assertTrue(!(ab instanceof ShieldArcAbility), "T5: counterpoint must NOT use ShieldArcAbility anymore");
            if (fuseAbilityClass.isInstance(ab)) {
                hasFuse = true;
                assertTrue("guided".equals(fuseAbilityClass.getField("mode").get(ab)), "T5: fuse mode must be guided");
                assertTrue(fuseAbilityClass.getField("seekMissilesOnly").getBoolean(ab), "T5: seekMissilesOnly must be true");
            }
        }
        assertTrue(hasFuse, "T5: counterpoint must have MissileFuseAbility");

        BulletType warhead = counterpointMissile.weapons.first().bullet;
        assertTrue(explosionBulletClass.isInstance(warhead), "T5: counterpoint weapon #0 must be DetunedExplosionBulletType");
        assertTrue(explosionBulletClass.getField("disarmMissiles").getBoolean(warhead), "T5: disarmMissiles must be true");
        assertTrue(explosionBulletClass.getField("interceptBullets").getBoolean(warhead), "T5: interceptBullets must be true");
        System.out.println("[PASS] Test 5: Full Counterpoint pipeline configured (no shield hack)");
    }

    private static void test6SilentDisarmVsNormalDetonation() {
        HeadlessTestEnv.resetWorld(32, 32);
        Tile wallTile = Vars.world.tile(17, 16);
        wallTile.setBlock(Blocks.surgeWallLarge, Team.sharded);
        Building allyWall = wallTile.build;
        float wallStart = allyWall.health;

        // 1) Intercepted by counterpoint -> silently despawned, ZERO nuclear bullets, ZERO wall damage
        Unit nuke1 = requiemMissile.create(Team.crux);
        nuke1.set(16 * Vars.tilesize, 16 * Vars.tilesize);
        nuke1.add();
        int bulletsBefore = Groups.bullet.size();

        detonateCounterpointAt(16 * Vars.tilesize + 8f, 16 * Vars.tilesize, Team.sharded);

        assertTrue(!nuke1.isAdded(), "T6: requiem must be silently despawned by counterpoint disarm");
        assertEq(Groups.bullet.size(), bulletsBefore, "T6: silent disarm must spawn ZERO nuclear bullets");
        assertTrue(allyWall.isValid() && Math.abs(allyWall.health - wallStart) < 0.01f,
            "T6: nearby wall must take ZERO damage from silently disarmed nuke");

        // 2) Normal destroy() on a second requiem -> MUST still trigger shootOnDeath nuclear bullet
        Unit nuke2 = requiemMissile.create(Team.crux);
        nuke2.set(22 * Vars.tilesize, 22 * Vars.tilesize);
        nuke2.add();
        nuke2.destroy();
        assertTrue(Groups.bullet.size() > bulletsBefore, "T6: normal destroy() on requiem MUST still fire shootOnDeath warhead");
        System.out.println("[PASS] Test 6: Silent disarm despawns nuke without detonation; destroy() still detonates");
    }

    private static void test7InterceptsOrdinaryAbsorbableBullets() {
        HeadlessTestEnv.resetWorld(32, 32);
        Unit enemyShooter = UnitTypes.dagger.create(Team.crux);
        enemyShooter.set(16 * Vars.tilesize, 16 * Vars.tilesize);
        enemyShooter.add();

        BasicBulletType absorbableType = new BasicBulletType(0f, 100f);
        absorbableType.hittable = true;
        absorbableType.absorbable = true;
        absorbableType.lifetime = 120f;
        Bullet absorbable = absorbableType.create(enemyShooter, Team.crux, 16 * Vars.tilesize + 10f, 16 * Vars.tilesize, 0f);

        BasicBulletType unabsorbableType = new BasicBulletType(0f, 100f);
        unabsorbableType.hittable = true;
        unabsorbableType.absorbable = false;
        unabsorbableType.lifetime = 120f;
        Bullet unabsorbable = unabsorbableType.create(enemyShooter, Team.crux, 16 * Vars.tilesize - 10f, 16 * Vars.tilesize, 0f);

        detonateCounterpointAt(16 * Vars.tilesize, 16 * Vars.tilesize, Team.sharded);

        assertTrue(absorbable.absorbed, "T7: ordinary hittable+absorbable enemy bullet must be intercepted/absorbed");
        assertTrue(!unabsorbable.absorbed, "T7: non-absorbable enemy bullet must NOT be absorbed");
        System.out.println("[PASS] Test 7: Intercepts ordinary absorbable enemy bullets and respects absorbable=false");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEq(long actual, long expected, String msg) {
        if (actual != expected) throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
    }
}
