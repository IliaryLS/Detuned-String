package detunedstring;

import arc.util.Time;
import mindustry.Vars;
import mindustry.ai.types.MissileAI;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.entities.abilities.Ability;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.units.UnitController;
import mindustry.game.Team;
import mindustry.gen.TimedKillUnit;
import mindustry.gen.TimedKillc;
import mindustry.gen.Unit;
import mindustry.mod.ClassMap;
import mindustry.mod.Mods;
import mindustry.type.UnitType;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Headless Mindustry v160.8 behavioral test suite for MissileFuseAbility,
 * DetunedMissileAI (point & guided fuses), and DetunedSpawnBulletType.
 */
public class MissileFuseBehaviorTest {
    private static Class<?> fuseClass;
    private static Class<?> aiClass;
    private static Class<?> spawnBulletClass;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: MissileFuseBehaviorTest <path-to-DetunedString.jar>");
        }
        Mods.LoadedMod loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-missile-fuse-test-data");

        fuseClass = loaded.loader.loadClass("detunedstring.entities.abilities.MissileFuseAbility");
        aiClass = loaded.loader.loadClass("detunedstring.ai.DetunedMissileAI");
        spawnBulletClass = loaded.loader.loadClass("detunedstring.entities.bullet.DetunedSpawnBulletType");

        test1ClassMapRegistration();
        test2PointFuseLocksAimAndIgnoresInterveningWall();
        test3ArmingGuardPreventsImmediateSelfDetonation();
        test4OvershootFuseDetonatesAfterClosestApproach();
        test5GuidedFuseTracksMovingTargetAndDetonates();
        test6AllModMissilesHaveGuidedFuse();

        System.out.println("ALL 6 MISSILE FUSE BEHAVIORAL TESTS PASSED!");
    }

    private static UnitType createTestMissileType(String name, String mode, float detonateRadius,
                                                  float armTime, float armDistance,
                                                  boolean overshoot, boolean impactFuse) throws Exception {
        UnitType type = new UnitType(name);
        type.constructor = TimedKillUnit::create;
        type.flying = true;
        type.speed = 6f;
        type.rotateSpeed = 720f;
        type.missileAccelTime = 0f;
        type.homingDelay = 0f;
        type.health = 500f;
        type.lifetime = 300f;
        type.targetGround = true;
        type.targetAir = true;
        type.physics = false;
        type.controller = u -> {
            try {
                return (UnitController) aiClass.getConstructor().newInstance();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };

        Ability fuse = (Ability) fuseClass.getConstructor().newInstance();
        fuseClass.getField("mode").set(fuse, mode);
        fuseClass.getField("detonateRadius").setFloat(fuse, detonateRadius);
        fuseClass.getField("armTime").setFloat(fuse, armTime);
        fuseClass.getField("armDistance").setFloat(fuse, armDistance);
        fuseClass.getField("overshootFuse").setBoolean(fuse, overshoot);
        fuseClass.getField("impactFuse").setBoolean(fuse, impactFuse);
        type.abilities.add(fuse);
        return type;
    }

    private static Unit spawnViaDetunedBullet(UnitType missileType, Unit shooter, Team team,
                                              float sx, float sy, float angle,
                                              float aimX, float aimY, mindustry.gen.Teamc target) throws Exception {
        BasicBulletType bt = (BasicBulletType) spawnBulletClass.getConstructor().newInstance();
        bt.spawnUnit = missileType;
        bt.killShooter = false;
        int before = mindustry.gen.Groups.unit.size();
        bt.create(shooter, shooter, team, sx, sy, angle, -1f, 1f, 1f, null, null, aimX, aimY, target);
        assertTrue(mindustry.gen.Groups.unit.size() == before + 1, "Expected 1 spawned missile unit");
        return mindustry.gen.Groups.unit.index(mindustry.gen.Groups.unit.size() - 1);
    }

    private static void stepMissile(Unit missile, float dt) {
        Time.delta = dt;
        if (missile instanceof TimedKillc tk) {
            tk.time(tk.time() + dt);
        }
        if (missile.controller() instanceof MissileAI ai) {
            ai.updateMovement();
        }
        missile.move(missile.vel.x * dt, missile.vel.y * dt);
    }

    private static void test1ClassMapRegistration() {
        assertTrue(ClassMap.classes.get("MissileFuseAbility") == fuseClass, "T1: MissileFuseAbility missing from ClassMap");
        assertTrue(ClassMap.classes.get("DetunedMissileAI") == aiClass, "T1: DetunedMissileAI missing from ClassMap");
        assertTrue(ClassMap.classes.get("DetunedSpawnBulletType") == spawnBulletClass, "T1: DetunedSpawnBulletType missing from ClassMap");
        System.out.println("[PASS] Test 1: ClassMap registers MissileFuseAbility, DetunedMissileAI, DetunedSpawnBulletType");
    }

    private static void test2PointFuseLocksAimAndIgnoresInterveningWall() throws Exception {
        HeadlessTestEnv.resetWorld(40, 40);
        // Enemy wall sits directly along the flight path between (10,20) and (20,20)
        Vars.world.tile(15, 20).setBlock(Blocks.copperWall, Team.crux);

        UnitType mType = createTestMissileType("test-point-missile", "point", 12f, 5f, 16f, true, false);
        Unit shooter = UnitTypes.dagger.create(Team.sharded);
        shooter.set(10 * 8f, 20 * 8f);
        shooter.aimX = 20 * 8f;
        shooter.aimY = 20 * 8f;
        shooter.add();

        Unit missile = spawnViaDetunedBullet(mType, shooter, Team.sharded, 10 * 8f, 20 * 8f, 0f, 20 * 8f, 20 * 8f, null);

        // Immediately shift shooter aim somewhere totally different -> locked point must NOT drift
        shooter.aimX = 2 * 8f;
        shooter.aimY = 38 * 8f;

        boolean passedWallAlive = false;
        for (int i = 0; i < 40 && !missile.dead; i++) {
            stepMissile(missile, 1f);
            if (missile.x > 16 * 8f && !missile.dead) {
                passedWallAlive = true;
            }
        }

        assertTrue(passedWallAlive, "T2: point-fuse missile with impactFuse=false must fly over intervening enemy wall");
        assertTrue(missile.dead, "T2: point-fuse missile must detonate at locked aim point");
        assertTrue(missile.dst(20 * 8f, 20 * 8f) <= 20f, "T2: detonation must occur near original locked aim point (dst=" + missile.dst(20 * 8f, 20 * 8f) + ")");
        System.out.println("[PASS] Test 2: Point fuse locks aim point, ignores intervening wall, detonates at target");
    }

    private static void test3ArmingGuardPreventsImmediateSelfDetonation() throws Exception {
        HeadlessTestEnv.resetWorld(32, 32);
        UnitType mType = createTestMissileType("test-arm-missile", "point", 24f, 15f, 24f, true, false);
        Unit shooter = UnitTypes.dagger.create(Team.sharded);
        shooter.set(16 * 8f, 16 * 8f);
        shooter.add();

        // Aim right on top of spawn point (distance = 0)
        Unit missile = spawnViaDetunedBullet(mType, shooter, Team.sharded, 16 * 8f, 16 * 8f, 0f, 16 * 8f, 16 * 8f, null);
        for (int i = 0; i < 10; i++) {
            stepMissile(missile, 1f);
        }
        assertTrue(!missile.dead, "T3: missile must NOT detonate before armTime/armDistance are satisfied");
        System.out.println("[PASS] Test 3: Arming guard (armTime & armDistance) blocks early self-detonation");
    }

    private static void test4OvershootFuseDetonatesAfterClosestApproach() throws Exception {
        HeadlessTestEnv.resetWorld(40, 40);
        UnitType mType = createTestMissileType("test-overshoot-missile", "point", 8f, 1f, 8f, true, false);
        Unit shooter = UnitTypes.dagger.create(Team.sharded);
        shooter.set(10 * 8f, 20 * 8f);
        shooter.add();

        float targetX = 20 * 8f;
        float targetY = 20 * 8f;
        Unit missile = spawnViaDetunedBullet(mType, shooter, Team.sharded, 10 * 8f, 20 * 8f, 0f, targetX, targetY, null);

        // Prime launch record & arming
        stepMissile(missile, 2f);

        // Approach just outside detonateRadius (dst = 14f, inside 2.5 * 8f = 20f)
        missile.set(targetX, targetY + 14f);
        Field minField = aiClass.getDeclaredField("minTargetDst");
        minField.setAccessible(true);
        if (missile instanceof TimedKillc tk) tk.time(5f);
        ((MissileAI) missile.controller()).updateMovement();
        assertTrue(!missile.dead, "T4: must not detonate while still approaching outside detonateRadius");

        // Now move slightly past closest approach (dst = 18f > 14f + 1f) -> must detonate on overshoot!
        missile.set(targetX, targetY + 18f);
        ((MissileAI) missile.controller()).updateMovement();
        assertTrue(missile.dead, "T4: overshoot fuse must detonate when distance begins increasing past target");
        System.out.println("[PASS] Test 4: Overshoot fuse detonates cleanly after closest approach");
    }

    private static void test5GuidedFuseTracksMovingTargetAndDetonates() throws Exception {
        HeadlessTestEnv.resetWorld(40, 40);
        UnitType mType = createTestMissileType("test-guided-missile", "guided", 14f, 4f, 12f, true, false);
        Unit shooter = UnitTypes.dagger.create(Team.sharded);
        shooter.set(10 * 8f, 20 * 8f);
        shooter.add();

        Unit enemy = UnitTypes.dagger.create(Team.crux);
        enemy.set(20 * 8f, 20 * 8f);
        enemy.add();
        enemy.team.data().tree().insert(enemy);
        Vars.state.teams.updateTeamStats();

        Unit missile = spawnViaDetunedBullet(mType, shooter, Team.sharded, 10 * 8f, 20 * 8f, 0f, 20 * 8f, 20 * 8f, enemy);

        // Move the enemy upward during flight to confirm dynamic guided tracking
        for (int i = 0; i < 60 && !missile.dead; i++) {
            enemy.y += 1.2f;
            stepMissile(missile, 1f);
        }

        assertTrue(missile.dead, "T5: guided-fuse missile must intercept and detonate near moving enemy");
        assertTrue(missile.dst(enemy) <= 24f, "T5: guided detonation must happen near enemy's moved position (dst=" + missile.dst(enemy) + ")");
        assertTrue(missile.y > 20 * 8f + 10f, "T5: missile must have steered upward to track moving enemy (y=" + missile.y + ")");
        System.out.println("[PASS] Test 5: Guided fuse tracks moving enemy and proximity-detonates");
    }

    private static void test6AllModMissilesHaveGuidedFuse() throws Exception {
        String[] missiles = {
            "detuned-string-peregrine-missile-counterpoint",
            "detuned-string-peregrine-missile-fractal",
            "detuned-string-peregrine-missile-photolysis",
            "detuned-string-peregrine-missile-requiem",
            "detuned-string-meridian-missile-oblivion"
        };
        for (String name : missiles) {
            UnitType type = Vars.content.unit(name);
            assertTrue(type != null, "T6: missile UnitType missing: " + name);
            Unit sample = type.create(Team.sharded);
            assertTrue(aiClass.isInstance(sample.controller()),
                "T6: " + name + " controller must be DetunedMissileAI, got " + sample.controller().getClass().getName());

            Ability found = null;
            for (Ability ab : type.abilities) {
                if (fuseClass.isInstance(ab)) {
                    found = ab;
                    break;
                }
            }
            assertTrue(found != null, "T6: " + name + " missing MissileFuseAbility");
            String mode = (String) fuseClass.getField("mode").get(found);
            boolean impactFuse = fuseClass.getField("impactFuse").getBoolean(found);
            assertTrue("guided".equals(mode), "T6: " + name + " mode must be guided, got " + mode);
            assertTrue(!impactFuse, "T6: " + name + " impactFuse must be false");
        }
        System.out.println("[PASS] Test 6: All 5 mod missiles load with DetunedMissileAI + guided MissileFuseAbility");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
