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
import mindustry.content.Items;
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
import mindustry.gen.ClientBinaryPacketReliableCallPacket;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.graphics.CacheLayer;
import mindustry.logic.GlobalVars;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.net.NetConnection;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.storage.CoreBlock;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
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
    private static Vec2 cmdHoldFire;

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
        cmdHoldFire = (Vec2) sysClass.getField("CMD_HOLD_FIRE").get(null);

        test1CommandableFlags();
        test2CorePackCommand();
        test3TurretTargetUnit();
        test4TurretTargetBuilding();
        test5TurretForcePositionAndClear();
        test6HoldFire();
        test7FocusAndRelease((Vec2)sysClass.getField("CMD_FOCUS_TARGET").get(null), (Vec2)sysClass.getField("CMD_AUTO").get(null));
        test8PackInterruption();
        test9PackAuthorityAndGroup();

        test10ControlOwnership();
        test11PackRecipient();
        System.out.println("ALL 11 BUILDING COMMAND BEHAVIORAL TESTS PASSED!");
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

    private static void ticks(int count) {
        for (int i = 0; i < count; i++) Events.fire(EventType.Trigger.update);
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

    private static void test10ControlOwnership() throws Exception {
        resetWorld();
        var excluded = (Turret.TurretBuild)place(Vars.content.block("detuned-string-annealing"), 8, 8, Team.sharded);
        Building enemy = place(Blocks.copperWall, 14, 8, Team.crux);
        assertTrue(!excluded.isCommandable() && !excluded.canControl(), "T10: non-controllable turret selectable");
        issueCommand(excluded, enemy.x, enemy.y);
        issueCommand(excluded, cmdHoldFire.x, cmdHoldFire.y);
        assertTrue(orderMode(excluded) == null && !excluded.logicControlled(), "T10: excluded turret took order");
        var turret = (Turret.TurretBuild)place(Blocks.duo, 9, 12, Team.sharded);
        issueCommand(turret, enemy.x, enemy.y);
        ticks(2);
        assertTrue(turret.logicShooting && orderMode(turret) != null, "T10: RTS preempted itself");
        turret.control(mindustry.logic.LAccess.shoot, 18d, 19d, 0d, 0d);
        ticks(1);
        assertTrue(orderMode(turret) == null, "T10: processor could not reclaim turret");
        turret.logicControlTime = 1f;
        for (var cmd : new Vec2[]{cmdEnableForce, cmdHoldFire, cmdDisableForce, new Vec2(enemy.x, enemy.y)}) {
            issueCommand(turret, cmd.x, cmd.y);
            assertTrue(orderMode(turret) == null && turret.logicControlTime == 1f && !turret.logicShooting
                && turret.targetPos.within(18 * Vars.tilesize, 19 * Vars.tilesize, 0.01f), "T10: processor command overwritten");
        }
        turret.logicControlTime = 0f;
        issueCommand(turret, enemy.x, enemy.y);
        assertTrue(turret.logicShooting, "T10: turret did not become available again");
        System.out.println("[PASS] Test 10: Non-controllable turrets excluded and processor control retained until timeout");
    }

    private static void test2CorePackCommand() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        CoreBlock.CoreBuild c1 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 8, 8, t);

        issueCommand(c1, c1.x, c1.y);
        ticks(31);
        assertTrue(!c1.isValid() && t.cores().isEmpty() && Groups.unit.size() == 1, "T2: last core must pack");
        resetWorld();
        c1 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 8, 8, t);

        CoreBlock.CoreBuild c2 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 20, 8, t);

        // Campaign locked -> blocked
        Vars.state.rules.sector = Planets.serpulo.sectors.first();
        try {
            aleph.clearUnlock();
            issueCommand(c2, c2.x, c2.y);
            ticks(31);
            assertTrue(c2.isValid() && Vars.world.build(20, 8) == c2, "T2: locked MCV must block core pack command");

            // Unlock -> in-place pack succeeds
            aleph.unlock();
            c2.items.set(Items.copper, 200);
            issueCommand(c2, c2.x, c2.y);
            ticks(29);
            assertTrue(c2.isValid() && c2.items.get(Items.copper) == 200 && Groups.unit.size() == 0,
                "T2: core and inventory must remain intact until the last tick");
            c2.items.set(Items.copper, 300);
            c2.health = 420f;
            ticks(1);
            assertTrue(Vars.world.tile(20, 8).block() == Blocks.air, "T2: unlocked core must pack in place");
            Unit packed = Groups.unit.first();
            assertTrue(packed.command().targetPos == null && packed.within(20 * Vars.tilesize, 8 * Vars.tilesize, 0.01f)
                && packed.health == 420f && c1.items.get(Items.copper) == 300, "T2: use live HP and inventory, no rally for button");
        } finally {
            Vars.state.rules.sector = null;
        }

        // Remote rally point -> packs and orders MCV to move there
        CoreBlock.CoreBuild c3 = (CoreBlock.CoreBuild) place(Blocks.coreShard, 20, 20, t);
        Vec2 rally = new Vec2(32 * Vars.tilesize, 20 * Vars.tilesize);
        issueCommand(c3, 22 * Vars.tilesize, 30 * Vars.tilesize);
        ticks(15);
        Vec2 input = rally.cpy();
        Events.fire(new EventType.BuildingCommandEvent(null, c3, input));
        input.setZero(); // Event coordinates belong to the caller.
        ticks(14);
        assertTrue(c3.isValid() && Groups.unit.size() == 1, "T2: rally must not spawn or move an MCV early");
        ticks(1);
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

        assertTrue(Groups.unit.size() == 2, "T2: retarget must not duplicate the MCV");
        System.out.println("[PASS] Test 2: 30-tick pack, live HP and stock, in-place and updated rally, unlock and final pack");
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

    private static void test6HoldFire() throws Exception {
        resetWorld();
        var turret = (Turret.TurretBuild)place(Blocks.duo, 10, 10, Team.sharded);
        Building wall = place(Blocks.copperWall, 16, 10, Team.crux);
        turret.handleItem(turret, Items.copper);
        turret.updateConsumption();
        assertTrue(turret.hasAmmo(), "T6: loaded turret must be able to consume ammo");
        turret.rotation = 0f;
        turret.reloadCounter = 100f;
        issueCommand(turret, wall.x, wall.y);
        assertTrue(turret.logicShooting, "T6: precondition, focusing a live target");
        issueCommand(turret, cmdHoldFire.x, cmdHoldFire.y);
        assertTrue("HOLD_FIRE".equals(orderMode(turret)) && turret.target == null && !turret.logicShooting,
            "T6: hold must stop the existing order immediately");
        issueCommand(turret, wall.x, wall.y);
        int ammo = turret.totalAmmo;
        for (int i = 0; i < 80; i++) {
            stepMethod.invoke(null);
            turret.target = wall; // Simulate reacquisition even while the turret is fully loaded.
            turret.updateTile();
            assertTrue(turret.logicControlled() && !turret.isShooting() && !turret.logicShooting
                && turret.totalAmmo == ammo && turret.enabled, "T6: must stay idle without disabling the building");
        }
        issueCommand(turret, cmdDisableForce.x, cmdDisableForce.y);
        assertTrue(orderMode(turret) == null && !turret.logicControlled(), "T6: auto must release hold");
        turret.target = wall;
        turret.updateTile();
        assertTrue(turret.totalAmmo < ammo, "T6: loaded turret must resume shooting on auto");
        issueCommand(turret, cmdEnableForce.x, cmdEnableForce.y);
        issueCommand(turret, wall.x, wall.y);
        issueCommand(turret, cmdHoldFire.x, cmdHoldFire.y);
        assertTrue(!(boolean)isForceEnabledMethod.invoke(null, turret) && !turret.logicShooting,
            "T6: hold must replace force attack");
        issueCommand(turret, cmdEnableForce.x, cmdEnableForce.y);
        issueCommand(turret, wall.x, wall.y);
        assertTrue("FORCE_POSITION".equals(orderMode(turret)) && turret.logicShooting, "T6: force must release hold");
        issueCommand(turret, cmdHoldFire.x, cmdHoldFire.y);
        issueCommand(turret, turret.x, turret.y);
        assertTrue(orderMode(turret) == null && !turret.logicControlled(), "T6: self-tap must release hold");
        issueCommand(turret, cmdHoldFire.x, cmdHoldFire.y);
        turret.tile.setAir();
        var replacement = (Turret.TurretBuild)place(Blocks.duo, 10, 10, Team.sharded);
        stepMethod.invoke(null);
        assertTrue(orderMode(replacement) == null && !replacement.logicControlled(),
            "T6: rebuilding at the same position must not inherit hold");
        System.out.println("[PASS] Test 6: Hold fire, ammo conservation, mode switches, self-tap and replacement");
    }

    private static void test7FocusAndRelease(Vec2 focus, Vec2 auto) throws Exception {
        resetWorld();
        var turret = (Turret.TurretBuild)place(Blocks.duo, 10, 10, Team.sharded);
        Building wall = place(Blocks.copperWall, 16, 10, Team.crux);
        issueCommand(turret, cmdHoldFire.x, cmdHoldFire.y);
        issueCommand(turret, focus.x, focus.y);
        assertTrue("FOCUS_READY".equals(orderMode(turret)) && !turret.logicControlled(), "T7: focus must release hold");
        issueCommand(turret, auto.x, auto.y);
        assertTrue(orderMode(turret) == null, "T7: cancel focus before picking a target");
        issueCommand(turret, focus.x, focus.y);
        issueCommand(turret, wall.x, wall.y);
        issueCommand(turret, focus.x, focus.y); // A group order must preserve an existing lock.
        assertTrue(turret.target == wall && turret.logicShooting, "T7: group focus lost the previous target");
        issueCommand(turret, auto.x, auto.y);
        stepMethod.invoke(null);
        assertTrue(orderMode(turret) == null && turret.target == null && !turret.logicControlled() && !turret.logicShooting,
            "T7: restoring auto must release the live target");
        System.out.println("[PASS] Test 7: Cancel pending or locked focus, group focus preserves target");
    }

    private static void test8PackInterruption() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        Building home = place(Blocks.coreShard, 8, 8, t);
        Building core = place(Blocks.coreShard, 20, 8, t);
        issueCommand(core, core.x, core.y);
        ticks(15);
        core.tile.setAir();
        Building replacement = place(Blocks.coreShard, 20, 8, t);
        ticks(30);
        assertTrue(replacement.isValid() && Groups.unit.size() == 0, "T8: replacement inherited the packing order");
        issueCommand(replacement, replacement.x, replacement.y);
        ticks(19);
        home.tile.setAir();
        ticks(11);
        assertTrue(!replacement.isValid() && Groups.unit.size() == 1, "T8: losing the other core blocked packing");
        resetWorld();
        replacement = place(Blocks.coreShard, 20, 8, t);
        issueCommand(replacement, replacement.x, replacement.y);
        ticks(15);
        Events.fire(new EventType.WorldLoadEvent());
        ticks(31);
        assertTrue(replacement.isValid() && Groups.unit.size() == 0, "T8: packing order survived world load");
        System.out.println("[PASS] Test 8: Replacement, loss of another core and world reload during packing");
    }

    private static void test9PackAuthorityAndGroup() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        Building first = place(Blocks.coreShard, 8, 8, t);
        Building second = place(Blocks.coreFoundation, 20, 8, t);
        Building home = place(Blocks.coreNucleus, 32, 8, t);
        Net original = Vars.net;
        try {
            Vars.net = new Net(null) {
                @Override public boolean client() { return true; }
                @Override public boolean active() { return true; }
            };
            issueCommand(first, first.x, first.y);
            ticks(31);
            assertTrue(first.isValid() && Groups.unit.size() == 0, "T9: client committed a forwarded pack");
        } finally {
            Vars.net = original;
        }
        for (Building core : new Building[]{first, second, home}) issueCommand(core, 160f, 200f);
        Vars.state.set(GameState.State.paused);
        ticks(40);
        Vars.state.set(GameState.State.playing);
        ticks(29);
        assertTrue(t.cores().size == 3 && Groups.unit.size() == 0, "T9: pause or batch accelerated packing");
        ticks(1);
        assertTrue(!first.isValid() && !second.isValid() && !home.isValid() && Groups.unit.size() == 3,
            "T9: all eligible cores must pack once in selection order");
        for (Unit u : Groups.unit) {
            assertTrue(u.command().targetPos != null && u.command().targetPos.within(160f, 200f, 0.01f),
                "T9: missing group rally after pack");
        }
        System.out.println("[PASS] Test 9: Client cannot pack, pause freezes progress, batch packs all cores and shares rally");
    }

    private static void test11PackRecipient() throws Exception {
        resetWorld();
        class Peer extends NetConnection {
            int replies;
            ByteBuffer result;

            Peer() {
                super("127.0.0.1");
                player = Player.create();
                player.team(Team.sharded);
                player.con = this;
            }

            @Override public void send(Object message, boolean reliable) {
                if (message instanceof ClientBinaryPacketReliableCallPacket packet
                    && "detuned-string-packed-core".equals(packet.type)) {
                    assertTrue(reliable, "T11: unreliable handoff");
                    replies++;
                    result = ByteBuffer.wrap(packet.contents);
                }
            }
            @Override public void close() {}
        }
        var first = new Peer();
        var last = new Peer();
        Building rally = place(Blocks.coreShard, 10, 10, Team.sharded);
        Building button = place(Blocks.coreFoundation, 20, 10, Team.sharded);
        int position = rally.pos();
        Net original = Vars.net;
        try {
            Vars.net = new Net(null) {
                @Override public boolean active() { return true; }
                @Override public boolean server() { return true; }
                @Override public void send(Object message, boolean reliable) {
                    assertTrue(!(message instanceof ClientBinaryPacketReliableCallPacket packet)
                        || !"detuned-string-packed-core".equals(packet.type), "T11: broadcast selection to other players");
                }
            };
            Events.fire(new EventType.BuildingCommandEvent(first.player, rally, new Vec2(160f, 180f)));
            Events.fire(new EventType.BuildingCommandEvent(first.player, button, new Vec2(button.x, button.y)));
            ticks(15);
            Events.fire(new EventType.BuildingCommandEvent(last.player, rally, new Vec2(192f, 180f)));
            ticks(14);
            assertTrue(first.replies == 0 && last.replies == 0, "T11: premature handoff");
            ticks(1);
            assertTrue(first.replies == 0 && last.replies == 1 && last.result.getInt() == position,
                "T11: notify only the last rally issuer, never the in-place button");
            Unit unit = Groups.unit.getByID(last.result.getInt());
            assertTrue(unit != null && unit.type == aleph && unit.command().targetPos.within(192f, 180f, .01f),
                "T11: handoff did not identify the newly packed vehicle");
        } finally {
            Vars.net = original;
        }
        System.out.println("[PASS] Test 11: Only the last remote rally issuer receives the replacement vehicle ID");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("ASSERTION FAILED: " + msg);
    }
}
