package detunedstring;

import arc.struct.Seq;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.entities.Mover;
import mindustry.entities.bullet.ExplosionBulletType;
import mindustry.entities.units.WeaponMount;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Bullet;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.mod.Mods;
import mindustry.type.UnitType;
import mindustry.type.Weapon;
import mindustry.world.Block;
import mindustry.world.Tile;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Headless Mindustry v160.8 behavioral test suite for DetunedWeapon.neutralDamage (Team.derelict / Team 0).
 */
public class NeutralDamageBehaviorTest {
    private static UnitType oblivion;
    private static UnitType requiem;
    private static Class<?> weaponClass;
    private static Field neutralField;
    private static Method bulletMethod;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: NeutralDamageBehaviorTest <path-to-DetunedString.jar>");
        }
        Mods.LoadedMod loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-neutral-damage-test-data");

        oblivion = Vars.content.unit("detuned-string-meridian-missile-oblivion");
        requiem = Vars.content.unit("detuned-string-peregrine-missile-requiem");
        weaponClass = loaded.loader.loadClass("detunedstring.type.DetunedWeapon");
        neutralField = weaponClass.getField("neutralDamage");
        bulletMethod = Weapon.class.getDeclaredMethod(
            "bullet", Unit.class, WeaponMount.class, float.class, float.class, float.class, Mover.class
        );
        bulletMethod.setAccessible(true);

        test1BothNukesConfigured();
        test2RequiemNeutralDamageAndFragInheritance();
        test3OblivionNeutralDamageAndTeamRestore();
        test4NeutralFalsePreservesFriendlyImmunity();

        System.out.println("ALL 4 NEUTRAL DAMAGE BEHAVIORAL TESTS PASSED!");
    }

    private static Building place(Block block, int x, int y, Team team) {
        Tile t = Vars.world.tile(x, y);
        t.setBlock(block, team);
        return t.build;
    }

    private static void fireWeapon0(Weapon w, Unit u) throws Exception {
        WeaponMount mount = (u.mounts != null && u.mounts.length > 0) ? u.mounts[0] : new WeaponMount(w);
        bulletMethod.invoke(w, u, mount, 0f, 0f, 0f, null);
    }

    private static void stepAllBullets(int ticks) {
        Seq<Bullet> copy = new Seq<>();
        for (int t = 0; t < ticks; t++) {
            copy.clear();
            for (Bullet b : Groups.bullet) {
                copy.add(b);
            }
            for (Bullet b : copy) {
                if (b != null && b.isAdded()) {
                    b.update();
                }
            }
            Time.update();
        }
    }

    private static void test1BothNukesConfigured() throws Exception {
        assertTrue(oblivion != null && oblivion.weapons.size > 0, "T1: oblivion must have weapons");
        assertTrue(requiem != null && requiem.weapons.size > 0, "T1: requiem must have weapons");

        Weapon ow = oblivion.weapons.first();
        Weapon rw = requiem.weapons.first();
        assertTrue(weaponClass.isInstance(ow), "T1: oblivion weapon #0 must be DetunedWeapon");
        assertTrue(weaponClass.isInstance(rw), "T1: requiem weapon #0 must be DetunedWeapon");
        assertTrue(neutralField.getBoolean(ow), "T1: oblivion weapon #0 must have neutralDamage=true");
        assertTrue(neutralField.getBoolean(rw), "T1: requiem weapon #0 must have neutralDamage=true");
        System.out.println("[PASS] Test 1: Both nuclear missiles load Weapon #0 as DetunedWeapon(neutralDamage=true)");
    }

    private static void test2RequiemNeutralDamageAndFragInheritance() throws Exception {
        HeadlessTestEnv.resetWorld(40, 40);
        Building allyWall = place(Blocks.surgeWallLarge, 22, 20, Team.sharded);
        Building enemyWall = place(Blocks.surgeWallLarge, 18, 20, Team.crux);
        float allyWallStart = allyWall.health;
        float enemyWallStart = enemyWall.health;

        Unit allyUnit = UnitTypes.fortress.create(Team.sharded);
        allyUnit.set(22 * Vars.tilesize, 22 * Vars.tilesize);
        allyUnit.add();
        allyUnit.team.data().tree().insert(allyUnit);
        Unit enemyUnit = UnitTypes.fortress.create(Team.crux);
        enemyUnit.set(18 * Vars.tilesize, 22 * Vars.tilesize);
        enemyUnit.add();
        enemyUnit.team.data().tree().insert(enemyUnit);
        Vars.state.teams.updateTeamStats();
        float allyUnitStart = allyUnit.health;
        float enemyUnitStart = enemyUnit.health;

        Unit missile = requiem.create(Team.sharded);
        missile.set(20 * Vars.tilesize, 20 * Vars.tilesize);
        missile.add();

        fireWeapon0(requiem.weapons.first(), missile);
        assertTrue(missile.team == Team.sharded, "T2: missile team must be restored to Team.sharded after firing");
        assertTrue(Groups.bullet.size() > 0, "T2: firing must spawn root bullet");

        Bullet root = Groups.bullet.first();
        assertTrue(root.team == Team.derelict, "T2: root bullet must belong to Team.derelict (Team 0)");

        // Force detonation & frag spawning, then flush Time.run(0f, tileDamage)
        root.time = root.lifetime + 1f;
        root.update();
        Time.update();

        int fragCount = 0;
        for (Bullet b : Groups.bullet) {
            assertTrue(b.team == Team.derelict, "T2: every nested frag bullet must inherit Team.derelict (Team 0)");
            fragCount++;
        }
        assertTrue(fragCount > 0, "T2: requiem detonation must spawn frag bullets");

        assertTrue(!allyWall.isValid() || allyWall.health < allyWallStart, "T2: friendly wall must take neutral nuke damage");
        assertTrue(!enemyWall.isValid() || enemyWall.health < enemyWallStart, "T2: enemy wall must take neutral nuke damage");
        assertTrue(allyUnit.dead || allyUnit.health < allyUnitStart, "T2: friendly unit must take neutral nuke damage");
        assertTrue(enemyUnit.dead || enemyUnit.health < enemyUnitStart, "T2: enemy unit must take neutral nuke damage");
        System.out.println("[PASS] Test 2: Requiem damages allies & enemies and all frags inherit Team 0");
    }

    private static void test3OblivionNeutralDamageAndTeamRestore() throws Exception {
        HeadlessTestEnv.resetWorld(40, 40);
        Building allyWall = place(Blocks.surgeWallLarge, 24, 20, Team.sharded);
        Building enemyWall = place(Blocks.surgeWallLarge, 16, 20, Team.crux);
        float allyStart = allyWall.health;
        float enemyStart = enemyWall.health;

        Unit missile = oblivion.create(Team.sharded);
        missile.set(20 * Vars.tilesize, 20 * Vars.tilesize);
        missile.add();

        fireWeapon0(oblivion.weapons.first(), missile);
        assertTrue(missile.team == Team.sharded, "T3: oblivion team must remain Team.sharded (never mutated)");
        assertTrue(Groups.bullet.size() > 0, "T3: firing oblivion must create root bullet");
        for (Bullet b : Groups.bullet) {
            assertTrue(b.team == Team.derelict, "T3: all oblivion bullets must belong to Team.derelict (Team 0)");
        }

        // Advance a few ticks so instantDisappear and nested fragBullet explosions execute
        stepAllBullets(4);
        for (Bullet b : Groups.bullet) {
            assertTrue(b.team == Team.derelict, "T3: all spawned oblivion sub-bullets must stay on Team.derelict (Team 0)");
        }

        assertTrue(!allyWall.isValid() || allyWall.health < allyStart, "T3: friendly wall must take neutral oblivion damage");
        assertTrue(!enemyWall.isValid() || enemyWall.health < enemyStart, "T3: enemy wall must take neutral oblivion damage");
        System.out.println("[PASS] Test 3: Oblivion damages allies & enemies on Team 0 and restores unit team");
    }

    private static void test4NeutralFalsePreservesFriendlyImmunity() throws Exception {
        HeadlessTestEnv.resetWorld(32, 32);
        Building allyWall = place(Blocks.surgeWallLarge, 18, 16, Team.sharded);
        Building enemyWall = place(Blocks.surgeWallLarge, 14, 16, Team.crux);
        float allyStart = allyWall.health;
        float enemyStart = enemyWall.health;

        Weapon w = (Weapon) weaponClass.getConstructor().newInstance();
        neutralField.setBoolean(w, false);
        ExplosionBulletType blast = new ExplosionBulletType(400f, 80f);
        blast.lifetime = 1f;
        blast.instantDisappear = true;
        blast.killShooter = false;
        blast.despawnHit = true;
        blast.init();
        w.bullet = blast;

        Unit shooter = UnitTypes.dagger.create(Team.sharded);
        shooter.set(16 * Vars.tilesize, 16 * Vars.tilesize);
        shooter.add();

        fireWeapon0(w, shooter);
        assertTrue(Groups.bullet.size() > 0, "T4: firing non-neutral weapon must create bullet");
        Bullet b = Groups.bullet.first();
        assertTrue(b.team == Team.sharded, "T4: non-neutral bullet must keep Team.sharded");

        stepAllBullets(2);

        assertTrue(allyWall.isValid() && Math.abs(allyWall.health - allyStart) < 0.01f, "T4: friendly wall must NOT take damage when neutralDamage=false");
        assertTrue(!enemyWall.isValid() || enemyWall.health < enemyStart, "T4: enemy wall must take damage when neutralDamage=false");
        System.out.println("[PASS] Test 4: DetunedWeapon(neutralDamage=false) preserves friendly immunity");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
