package detunedstring;

import arc.Events;
import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Position;
import arc.math.geom.Vec2;
import arc.struct.ObjectIntMap;
import arc.struct.StringMap;
import arc.util.Time;
import mindustry.Vars;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.MissileAI;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.entities.units.WeaponMount;
import mindustry.world.blocks.payloads.BuildPayload;
import mindustry.world.blocks.payloads.Payload;
import mindustry.world.blocks.payloads.PayloadBlock;
import mindustry.world.blocks.payloads.PayloadBlock.PayloadBlockBuild;
import mindustry.world.blocks.payloads.PayloadConveyor;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.game.EventType;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.input.InputHandler;
import mindustry.io.SaveIO;
import mindustry.net.Net;
import mindustry.logic.GlobalVars;
import mindustry.logic.LAccess;
import mindustry.logic.LVar;
import mindustry.logic.LExecutor;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.io.File;

/** Exercise the game's command, indexing, update and save paths against the actual loaded mod. */
@SuppressWarnings("unchecked")
public class NativeIntegrationTest {
    private static final Team own = Team.sharded;
    private static final String mod = "detuned-string-";
    private static Class<?> mcv, eco;

    public static void main(String[] args) throws Exception {
        var loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-native-integration");
        mcv = loaded.loader.loadClass("detunedstring.world.mcv.McvSystem");
        eco = loaded.loader.loadClass("detunedstring.world.doralia.DoraliaSystem");

        command(own, null);
        command(Team.crux, null);
        command(Team.crux, own);
        System.out.println("[PASS] RTS issuer validation on dedicated and hosted games");
        turretSensors();
        limitedTraverse();
        respawn();
        respawnFallback();
        deploy();
        seedIndex();
        ecology();
        synthesis(1f);
        synthesis(1.5f);
        synthesis(2f);
        System.out.println("[PASS] Passive production with one overdrive factor at 1x/1.5x/2x");
        guided(false);
        guided(true);
        System.out.println("[PASS] Guided retarget and same-target overshoot");
        HeadlessTestEnv.initSaveServices();
        surveyOre();
        mobileVictory();
        saveWithoutCore();
        saveMarineCore();
        saveLogistics();
        warp();
        warpConveyor(false);
        warpConveyor(true);
        warpBackpressure();
        warpNavigation();
        warpTerrain();
        warpFormation();
        warpMissiles();
        mobileWarp();
        groundBatch(true);
        groundBatch(false);
        groundDistance();
        groundWeapons();
        groundCrash();
        storage(4000);
        storage(9000);
        System.out.println("[PASS] Vault separation, packed cargo and deployed reserves across SaveIO reloads");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static Building put(Block b, int x, int y, Team team) {
        Vars.world.tile(x, y).setBlock(b, team);
        return Vars.world.build(x, y);
    }

    private static CoreBuild core(int x, Team team) {
        return (CoreBuild)put(Blocks.coreShard, x, 10, team);
    }

    private static void reset() throws Exception {
        Vars.player = null;
        mcv.getMethod("clearAll").invoke(null);
        eco.getMethod("clearAll").invoke(null);
        Vars.state.gameOver = false;
        Vars.state.rules = new Rules();
        HeadlessTestEnv.resetWorld(80, 80);
    }

    private static void aimAt(Unit ship, WeaponMount mount, float bearing) {
        var gun = mount.weapon;
        float direction = ship.rotation + gun.baseRotation + bearing;
        mount.aimX = ship.x + Angles.trnsx(ship.rotation - 90f, gun.x, gun.y) + Angles.trnsx(direction, 250f);
        mount.aimY = ship.y + Angles.trnsy(ship.rotation - 90f, gun.x, gun.y) + Angles.trnsy(direction, 250f);
    }

    private static void limitedTraverse() throws Exception {
        reset();
        Unit ship = Vars.content.unit(mod + "apex").spawn(own, 320f, 320f);
        int tested = 0;
        for (WeaponMount mount : ship.mounts) {
            var gun = mount.weapon;
            if (gun.rotationLimit != 240f) continue;
            tested++;
            for (int side : new int[]{1, -1}) {
                ship.rotation = side == 1 ? 359f : 1f;
                mount.rotation = gun.baseRotation + side * 120f;
                mount.shoot = true;
                mount.rotate = false;
                mount.reload = 20f;
                aimAt(ship, mount, -side * 110f);
                float x = mount.aimX, y = mount.aimY;
                for (int i = 0; i < 220; i++) {
                    Time.delta = i % 2 == 0 ? .5f : 1.5f;
                    gun.update(ship, mount);
                    float expected = 120f - Math.min(230f, (i + (i % 2 == 0 ? .5f : 1f)) * 1.05f);
                    check(Angles.angleDist(mount.rotation, gun.baseRotation + side * expected) < .03f,
                        "turret stalled or crossed blind arc at tick " + i + " on mount " + tested);
                    check(mount.aimX == x && mount.aimY == y && mount.shoot && !mount.rotate, "aim or order changed");
                    if (i == 19) check(mount.reload == 0f, "reload paused during traverse");
                    if (expected > -107f) check(mount.totalShots == 0, "fired across the hull");
                }
                Time.delta = 1f;
                for (int i = 0; i < 18; i++) Time.update();
                check(mount.totalShots == 3 && mount.reload > 0f, "missing native three-shot salvo");
                mount.totalShots = 0;
            }
            mount.reload = 0f;
            mount.rotation = gun.baseRotation + 120f;
            for (float target : new float[]{121f, 179.9f, -179.9f, 180f}) {
                aimAt(ship, mount, target);
                gun.update(ship, mount);
                check(Angles.angleDist(mount.rotation, gun.baseRotation + 120f) < .01f &&
                    mount.reload == 0f && mount.totalShots == 0, "blind-arc chatter or fire");
            }
            mount.shoot = false;
            aimAt(ship, mount, -115f);
            gun.update(ship, mount);
            check(Angles.angleDist(mount.rotation, gun.baseRotation + 120f) < .01f, "idle turret moved");
            mount.rotate = true;
            gun.update(ship, mount);
            check(Angles.angleDist(mount.rotation, gun.baseRotation + 118.95f) < .01f, "rotate-only order stalled");
        }
        check(tested == 3, "expected two bow turrets and one stern turret");
        System.out.println("[PASS] Apex main battery traverses both ways inside the stops and retains native salvos");
    }

    private static void command(Team issuer, Team host) throws Exception {
        reset();
        if (host != null) {
            Vars.player = Player.create();
            Vars.player.team(host);
        }
        Player p = Player.create();
        p.team(issuer);
        core(10, issuer);
        CoreBuild b = core(30, issuer);
        check((boolean)mcv.getMethod("canPackCore", CoreBuild.class).invoke(null, b), "packing precondition");
        Player other = Player.create();
        other.team(issuer == own ? Team.crux : own);
        InputHandler.commandBuilding(other, new int[]{b.pos()}, new Vec2(b.x, b.y));
        for (int i = 0; i < 30; i++) Events.fire(EventType.Trigger.update);
        check(issuer.cores().size == 2 && Groups.unit.size() == 0, "enemy order accepted");
        InputHandler.commandBuilding(p, new int[]{b.pos()}, new Vec2(b.x, b.y));
        for (int i = 0; i < 29; i++) Events.fire(EventType.Trigger.update);
        check(b.isValid() && issuer.cores().size == 2 && Groups.unit.size() == 0, "packed before the charge finished");
        Events.fire(EventType.Trigger.update);
        check(issuer.cores().size == 1 && Groups.unit.size() == 1
            && Groups.unit.first().team == issuer, "rejected owner " + issuer + " on host " + host);
    }

    private static LVar sensor(Building turret, LAccess access) {
        var source = new LVar("source");
        var type = new LVar("type");
        var result = new LVar("result");
        source.setobj(turret);
        type.setobj(access);
        new LExecutor.SenseI(source, result, type).run(new LExecutor());
        return result;
    }

    private static void turretSensors() throws Exception {
        reset();
        Player host = waitingPlayer(100f, 100f);
        Vars.player = host;
        Player issuer = waitingPlayer(200f, 200f);
        issuer.name = "Commander";
        Unit pilot = mindustry.content.UnitTypes.alpha.create(own);
        pilot.add();
        issuer.unit(pilot);
        var sys = mcv.getClassLoader().loadClass("detunedstring.world.command.BuildingCommandSystem");
        Vec2 hold = (Vec2)sys.getField("CMD_HOLD_FIRE").get(null);
        Vec2 auto = (Vec2)sys.getField("CMD_AUTO").get(null);
        int checked = 0;
        for (Block block : Vars.content.blocks()) {
            if (!(block instanceof Turret type) || !type.playerControllable) continue;
            var b = (Turret.TurretBuild)put(block, 32, 32, own);
            InputHandler.commandBuilding(issuer, new int[]{b.pos()}, hold);
            check(sensor(b, LAccess.controlled).num() == GlobalVars.ctrlPlayer, "not ctrlPlayer: " + block);
            check(sensor(b, LAccess.controller).obj() == pilot && issuer.unit() == pilot && !b.controlled(),
                "RTS stole the unit or reported host for " + block);
            InputHandler.commandBuilding(issuer, new int[]{b.pos()}, auto);
            check(sensor(b, LAccess.controlled).num() == 0 && sensor(b, LAccess.controller).obj() != pilot,
                "stale control sensor after cancel: " + block);
            b.tile.setAir();
            checked++;
        }
        var b = (Turret.TurretBuild)put(Blocks.duo, 32, 32, own);
        var enemy = put(Blocks.copperWall, 38, 32, Team.crux);
        InputHandler.commandBuilding(issuer, new int[]{b.pos()}, new Vec2(enemy.x, enemy.y));
        Unit second = mindustry.content.UnitTypes.beta.create(own);
        second.add();
        issuer.unit(second);
        check(sensor(b, LAccess.controller).obj() == second && b.isCommandable(), "stale unit or RTS filtered itself");
        b.control(LAccess.shoot, 20d, 30d, 0d, 0d);
        Events.fire(EventType.Trigger.update);
        check(sensor(b, LAccess.controlled).num() == GlobalVars.ctrlProcessor && !b.isCommandable()
            && sensor(b, LAccess.controller).obj() != second, "processor takeover not reflected");
        b.logicControlTime = 0f;
        InputHandler.commandBuilding(issuer, new int[]{b.pos()}, hold);
        Events.fire(new EventType.PlayerLeave(issuer));
        check(sensor(b, LAccess.controlled).num() == 0 && !b.logicControlled(), "issuer left, order stayed");
        System.out.println("[PASS] Native mlog sensor for " + checked + " turrets, host/issuer, pilot changes and ownership release");
    }

    private static Player waitingPlayer(float x, float y) {
        Player p = Player.create();
        p.team(own);
        p.set(x, y);
        p.add();
        return p;
    }

    private static Unit vehicle(String name, Team team, float x, float y) {
        Unit unit = Vars.content.unit(mod + name).create(team);
        unit.set(x, y);
        unit.add();
        return unit;
    }

    private static void advancePlayer(Player p, int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            Events.fire(EventType.Trigger.update);
            Events.fire(EventType.Trigger.beforeGameUpdate);
            p.update();
            Events.fire(EventType.Trigger.afterGameUpdate);
        }
    }

    private static void respawn() throws Exception {
        String[] types = {"aleph", "bet", "gimel"};
        Block[] cores = {Blocks.coreShard, Blocks.coreFoundation, Blocks.coreNucleus};
        for (int i = 0; i < types.length; i++) {
            reset();
            CoreBuild home = core(10, own);
            home.items.set(Items.copper, 617);
            Unit truck = vehicle(types[i], own, 300f, 300f);
            var controller = truck.controller();
            var cargo = (ObjectIntMap<Item>)truck.getClass().getField("carriedItems").get(truck);
            cargo.put(Items.copper, 138);
            vehicle("gimel", Team.crux, 310f, 300f);
            vehicle(types[i], own, 480f, 300f);
            Player p = waitingPlayer(310f, 300f);
            advancePlayer(p, 90);
            truck.set(540f, 305f);
            advancePlayer(p, 89);
            check(p.dead(), "spawned before the 3-second build finished");
            advancePlayer(p, 1);
            Unit ship = p.unit();
            check(!p.dead() && ship.type == ((CoreBlock)cores[i]).unitType && ship.spawnedByCore
                && ship.controller() == p && ship.within(truck, 0.01f) && p.within(truck, 0.01f),
                "wrong player unit or spawn location for " + types[i]);
            for (var mount : ship.mounts) check(mount.reload == mount.weapon.reload, "spawn bypassed weapon reload");
            check(truck.isValid() && truck.controller() == controller && own.cores().size == 1
                && home.items.get(Items.copper) == 617 && cargo.get(Items.copper, 0) == 138,
                "respawn changed vehicle, cores or inventory");
            home.onControlSelect(ship);
            check(!p.dead() && p.unit().within(home, 0.01f), "explicitly selected core was overridden");
        }
        System.out.println("[PASS] MCV respawn for all tiers, moving position, 180-tick build, manual core and inventory isolation");
    }

    private static void respawnFallback() throws Exception {
        reset();
        CoreBuild home = core(10, own);
        Unit truck = vehicle("bet", own, 380f, 340f);
        Player p = waitingPlayer(home.x, home.y);
        p.checkSpawn();
        advancePlayer(p, 180);
        check(p.unit().within(truck, 0.01f), "higher-tier MCV did not win");
        p.clearUnit();
        CoreBlock foundation = (CoreBlock)Blocks.coreFoundation;
        boolean allowed = foundation.allowSpawn;
        try {
            foundation.allowSpawn = false;
            p.checkSpawn();
            check(p.unit().within(home, 0.01f), "disabled MCV spawn did not fall back to core");
        } finally {
            foundation.allowSpawn = allowed;
        }
        p.clearUnit();
        p.checkSpawn();
        advancePlayer(p, 40);
        truck.remove();
        advancePlayer(p, 20);
        check(p.unit().within(home, 0.01f), "removed vehicle used as a spawn point");

        reset();
        Vars.state.rules.canGameOver = false;
        truck = vehicle("aleph", own, 230f, 240f);
        p = waitingPlayer(200f, 200f);
        p.deathTimer = 59f;
        Net original = Vars.net;
        try {
            Vars.net = new Net(null) {
                @Override public boolean active() { return true; }
                @Override public boolean client() { return true; }
            };
            advancePlayer(p, 190);
            check(p.dead() && Groups.unit.size() == 1, "client spawned a second player ship");
        } finally {
            Vars.net = original;
        }
        Vars.state.gameOver = true;
        Events.fire(EventType.Trigger.update);
        check(p.dead(), "revived after game over");
        Vars.state.gameOver = false;
        advancePlayer(p, 180);
        check(!p.dead() && p.unit().within(truck, 0.01f) && own.cores().isEmpty() && Groups.unit.size() == 2,
            "wrong number of ships or virtual core registered");
        System.out.println("[PASS] MCV priority, fixed-core fallback, client authority, coreless maps and game over");
    }

    private static void deploy() throws Exception {
        reset();
        Player p = Player.create();
        p.team(own);
        Unit u = Vars.content.unit(mod + "aleph").create(own);
        u.set(160f, 160f);
        u.add();
        u.command().command(UnitCommand.moveCommand);
        u.command().commandPosition(new Vec2(176f, 160f));
        check(u.command().targetPos != null, "initial waypoint missing");
        InputHandler.setUnitCommand(p, new int[]{u.id}, Vars.content.unitCommand(mod + "mcv-deploy"));
        check(u.command().targetPos == null, "deploy inherited old waypoint");
        for (int i = 0; i < 65; i++) u.controller().updateUnit();
        check(u.isAdded() && Vars.world.tile(22, 20).block() == Blocks.air, "deployed without blueprint");
        u.command().commandPosition(new Vec2(160f, 176f));
        for (int i = 0; i < 65 && u.isAdded(); i++) u.controller().updateUnit();
        check(u.isAdded() && Vars.world.tile(20, 22).block() == Blocks.air, "deployed two tiles away without moving");
        for (int i = 0; i < 240 && u.isAdded(); i++) {
            u.controller().updateUnit();
            u.move(u.vel.x, u.vel.y);
            u.vel.scl(0.85f);
        }
        check(!u.isAdded() && Vars.world.tile(20, 22).block() == Blocks.coreShard, "confirmed blueprint ignored");
        check(u.within(160f, 176f, 0.01f), "deployed off center");
        System.out.println("[PASS] MCV waits for a new blueprint after switching from a move order");
    }

    private static void seed(int x, int y) throws Exception {
        Unit seed = Vars.content.unit(mod + "doralia-seed").create(Team.crux);
        seed.set(x * Vars.tilesize, y * Vars.tilesize);
        seed.add();
        eco.getMethod("harvestSeeds").invoke(null);
    }

    private static void seedIndex() throws Exception {
        reset();
        CoreBuild c = core(30, own);
        int cap = own.data().unitCap;
        for (int i = 0; i < 2; i++) {
            seed(30, 10);
            check(own.data().unitCap == cap && own.data().buildings.count(b -> b == c) == 1
                && own.data().getCount(Blocks.coreShard) == 1, "duplicate building registration");
        }
        c.tile.setAir();
        check(own.cores().isEmpty() && own.data().unitCap == 0 && !own.data().buildings.contains(c),
            "removed core left a stale index");
        Item mineral = Vars.content.item(mod + "doralia");
        check(Vars.indexer.findClosestOre(c.x, c.y, mineral) != null, "uncovered ore missing");
        seed(50, 50);
        var nearby = Vars.indexer.findClosestOre(400f, 400f, mineral);
        check(nearby != null && nearby.x >= 49, "seed did not index exposed ore");
        reset();
        var tile = Vars.world.tile(15, 15);
        tile.setOverlay(Blocks.oreCopper);
        Vars.indexer.addIndex(tile);
        check(Vars.indexer.findClosestOre(120f, 120f, Items.copper) == tile, "initial copper missing");
        tile.setOverlay(Vars.content.block(mod + "ore-doralia"));
        check(Vars.indexer.findClosestOre(120f, 120f, Items.copper) == null, "covered copper still indexed");
        check(Vars.indexer.findClosestOre(120f, 120f, mineral) == tile, "converted deposit missing");
        tile.setOverlay(Vars.content.block(mod + "ore-doralia-trace"));
        tile.setOverlay(Blocks.air);
        check(!Vars.indexer.hasOre(mineral) && Vars.indexer.findClosestOre(120f, 120f, mineral) == null,
            "depleted deposit still indexed");
        System.out.println("[PASS] Repeated seeds, core removal and ore discovery");
    }

    private static void ecology() throws Exception {
        reset();
        Vars.state.rules.pvp = true;
        put(Blocks.coreShard, 20, 20, Team.green);
        put(Blocks.coreShard, 50, 50, own);
        Block node = Vars.content.block(mod + "activated-doralia");
        Mathf.rand.setSeed(71);
        var step = eco.getMethod("stepTick", float.class);
        for (int i = 0; i < 180; i++) step.invoke(null, 1f);
        check(Team.green.data().getCount(node) == 0, "green player core spread crystals");
        seed(30, 30);
        Team selected = (Team)eco.getField("doraliaTeam").get(null);
        check(selected != Team.green && selected.data().getCount(node) == 1, "seed assigned to a player");
        core(35, selected);
        step.invoke(null, 1f);
        check(eco.getField("doraliaTeam").get(null) != selected, "automatic team became a player");
        reset();
        Vars.state.rules.tags.put("detuned-string-doralia-team", "7");
        HeadlessTestEnv.resetWorld(80, 80);
        put(Blocks.copperWall, 20, 20, Team.get(7));
        Mathf.rand.setSeed(71);
        for (int i = 0; i < 180; i++) step.invoke(null, 1f);
        check(Team.get(7).data().getCount(node) > 0, "map-reserved team lost WP spread behavior");
        System.out.println("[PASS] Green-player isolation, seed ownership and explicit WP team reservation");
    }

    private static void synthesis(float scale) throws Exception {
        reset();
        Building syn = put(Vars.content.block(mod + "operator-synthesizer"), 20, 20, own);
        put(Blocks.microProcessor, 20, 22, own);
        Item op = Vars.content.item(mod + "entangle-operator");
        syn.items.set(Items.phaseFabric, 60);
        syn.applyBoost(scale, 6000f);
        for (int i = 0; i < 120; i++) {
            Time.time++;
            syn.update();
        }
        float carry = syn.getClass().getField("passiveAccum").getFloat(syn);
        // Original WP: 40 fixed cycles, one microprocessor (weight 2), logScale=40, rateDiv=120.
        double expected = Math.floor(Math.log(3) * 40 * scale) * 40 / 120;
        double actual = syn.items.get(op) + carry;
        check(Math.abs(actual - expected) < 0.001, "at " + scale + "x expected " + expected + ", got " + actual);
    }

    private static void guided(boolean changeTarget) throws Exception {
        reset();
        Building a = put(Blocks.duo, 35, 20, Team.crux);
        core(60, Team.crux);
        Vars.state.teams.updateTeamStats();
        Unit missile = Vars.content.unit(mod + "peregrine-missile-fractal").create(own);
        missile.set(160, 160);
        missile.add();
        MissileAI ai = (MissileAI)missile.controller();
        ai.getClass().getMethod("setLaunchTarget", float.class, float.class, Teamc.class).invoke(ai, a.x, a.y, a);
        ai.updateMovement();
        missile.set(250, 160);
        ((TimedKillc)missile).time(40);
        ai.updateMovement();
        check(!missile.dead, "premature detonation while approaching");
        if (changeTarget) {
            a.tile.setAir();
            ai.updateMovement();
            var next = (Teamc)ai.getClass().getField("guidedTarget").get(ai);
            check(next == Team.crux.core() && missile.dst(next) > 200 && !missile.dead,
                "reacquisition treated as overshoot");
        } else {
            missile.set(240, 160);
            ai.updateMovement();
            check(missile.dead, "same-target overshoot lost");
        }
    }

    private static ObjectIntMap<Item> reserve(Team team) throws Exception {
        return (ObjectIntMap<Item>)mcv.getMethod("reserveFor", Team.class).invoke(null, team);
    }

    private static void reload() {
        var file = Vars.saveDirectory.child("native-integration.msav");
        SaveIO.write(file);
        Vars.logic.reset();
        SaveIO.load(file);
    }

    private static void surveyOre() throws Exception {
        reset();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "survey"));
        Block unknown = Vars.content.block(mod + "unsurveyed-ore");
        Block chrome = Vars.content.block(mod + "ore-chromium"), yttrium = Vars.content.block(mod + "ore-yttrium");
        var drill = (mindustry.world.blocks.production.Drill)Blocks.laserDrill;
        check(unknown != null && unknown.itemDrop == null && unknown.saveData && chrome.saveData && yttrium.saveData
            && !unknown.inEditor && chrome.inEditor && yttrium.inEditor, "survey overlay content");
        check(mindustry.io.MapIO.colorFor(Blocks.air, Blocks.stone, chrome, own) ==
            mindustry.io.MapIO.colorFor(Blocks.air, Blocks.stone, yttrium, own), "map preview shows material");
        Vars.world.loadGenerator(80, 80, tiles -> {
            tiles.fill();
            tiles.getn(10, 10).setBlock(Blocks.coreShard, own);
            tiles.getn(10, 20).setOverlay(Blocks.oreCopper);
            for (int x = 20; x < 40; x++) tiles.getn(x, 20).setOverlay(chrome);
            tiles.getn(40, 21).setOverlay(chrome);
            tiles.getn(41, 21).setOverlay(yttrium);
            tiles.getn(44, 21).setOverlay(chrome);
            tiles.getn(38, 20).setFloor(Blocks.sand.asFloor());
        });
        var first = Vars.world.tile(20, 20);
        var next = Vars.world.tile(41, 21);
        check(first.overlay() == unknown && next.overlay() == unknown && first.drop() == null && !drill.canMine(first)
            && !Vars.indexer.hasOre(chrome.itemDrop) && !Vars.indexer.hasOre(yttrium.itemDrop)
            && Vars.indexer.hasOre(Items.sand) && Vars.world.tile(10, 20).drop() == Items.copper,
            "unsurveyed ore leaked or changed ordinary terrain");
        var pilot = waitingPlayer(first.worldx(), first.worldy());
        var scout = UnitTypes.alpha.spawn(own, first.worldx(), first.worldy());
        for (int i = 0; i < 12; i++) Events.fire(EventType.Trigger.update);
        check(first.overlay() == unknown, "AI unit or spectator revealed ore");
        pilot.unit(scout);
        scout.set(14 * 8, 20 * 8);
        advancePlayer(pilot, 12);
        check(first.overlay() == unknown, "revealed beyond survey range");
        scout.set(15 * 8, 20 * 8);
        Net old = Vars.net;
        try {
            Vars.net = new Net(null) {
                @Override public boolean client() { return true; }
            };
            for (int i = 0; i < 12; i++) Events.fire(EventType.Trigger.update);
            check(first.overlay() == unknown, "client surveyed without server");
        } finally {
            Vars.net = old;
        }
        advancePlayer(pilot, 12);
        check(first.overlay() == chrome && drill.canMine(first), "failed to reveal ore at exactly five tiles");
        check(Vars.world.tile(40, 21).overlay() == chrome, "survey missed a diagonal");
        check(Vars.indexer.hasOre(chrome.itemDrop) && !Vars.indexer.hasOre(Items.sand), "stale survey ore index");
        check(next.overlay() == unknown && Vars.world.tile(44, 21).overlay() == unknown,
            "survey crossed a seam or revealed a disconnected vein");
        pilot.clearUnit();
        pilot.remove();
        reload();
        check(Vars.world.tile(20, 20).drop() == chrome.itemDrop && Vars.world.tile(40, 21).overlay() == chrome
            && Vars.world.tile(41, 21).overlay() == unknown && Vars.world.tile(44, 21).overlay() == unknown,
            "SaveIO confused surveyed and unknown tiles");
        check(Vars.world.tile(41, 21).overlayData == 2 && Vars.world.tile(44, 21).overlayData == 1,
            "SaveIO lost the type codes");
        Vars.state.set(mindustry.core.GameState.State.playing);
        var second = waitingPlayer(41 * 8, 21 * 8);
        second.unit(UnitTypes.alpha.spawn(own, 41 * 8, 21 * 8));
        advancePlayer(second, 12);
        check(Vars.world.tile(41, 21).drop() == yttrium.itemDrop && Vars.world.tile(44, 21).drop() == chrome.itemDrop,
            "save lost buried ore type");
        System.out.println("[PASS] Player survey, connected veins, vanilla drills, ore index, authority and SaveIO");
    }

    private static void checkStock(int stock, int cargo, int held) throws Exception {
        int onUnit = 0;
        for (Unit u : Groups.unit) {
            if (u.type.name.equals(mod + "aleph")) {
                var bag = (ObjectIntMap<Item>)u.getClass().getField("carriedItems").get(u);
                onUnit += bag.get(Items.copper, 0);
            }
        }
        check(own.core().items.get(Items.copper) == stock && own.core().items.get(Items.lead) == 173,
            "surviving pool changed");
        check(Vars.world.build(33, 10).items.empty(), "detached vault kept a duplicate share");
        check(onUnit == cargo && reserve(own).get(Items.copper, 0) == held, "cargo or reserve mismatch");
    }

    private static void victoryTick(Runnable duringUpdate) {
        boolean allowed = Vars.state.rules.canGameOver;
        Events.fire(EventType.Trigger.update);
        Events.fire(EventType.Trigger.beforeGameUpdate);
        check(Vars.state.rules.canGameOver == allowed, "map rules modified during simulation");
        duringUpdate.run();
        Events.fire(EventType.Trigger.afterGameUpdate);
        check(Vars.state.rules.canGameOver == allowed, "map rules left modified");
    }

    private static void mobileVictory() throws Exception {
        Team[] winner = {null};
        Events.on(EventType.GameOverEvent.class, event -> winner[0] = event.winner);
        reset();
        Vars.state.rules.attackMode = true;
        Vars.state.rules.pvp = true;
        Vars.state.rules.cleanupDeadTeams = true;
        Unit red = vehicle("aleph", Team.crux, 420f, 340f);
        Unit blue = vehicle("bet", own, 200f, 210f);
        Unit spare = vehicle("aleph", own, 130f, 140f);
        victoryTick(spare::remove);
        check(!Vars.state.gameOver && winner[0] == null && blue.isValid() && red.isValid(),
            "mobile-only teams eliminated early");
        victoryTick(red::remove);
        check(Vars.state.gameOver && winner[0] == own, "sole mobile PvP team failed to win");

        reset();
        winner[0] = null;
        Vars.state.rules.attackMode = true;
        Unit enemy = vehicle("bet", Team.crux, 450f, 440f);
        CoreBuild home = core(10, own);
        victoryTick(() -> {});
        check(!Vars.state.gameOver, "opponent's MCV ignored in attack mode");
        victoryTick(() -> home.tile.setAir());
        check(Vars.state.gameOver && winner[0] == Team.crux && enemy.isValid(), "attack-mode loss");

        reset();
        winner[0] = null;
        Vars.state.rules.canGameOver = false;
        Unit only = vehicle("aleph", own, 140f, 140f);
        victoryTick(only::remove);
        check(!Vars.state.gameOver && winner[0] == null && !Vars.state.rules.canGameOver, "disabled victory overridden");
        Vars.state.rules.canGameOver = true;
        Vars.state.rules.waves = true;
        Vars.state.rules.winWave = Vars.state.wave = 5;
        Vars.state.enemies = 0;
        vehicle("gimel", own, 180f, 180f);
        victoryTick(() -> {});
        check(Vars.state.gameOver && winner[0] == own, "mobile team blocked wave victory");
        System.out.println("[PASS] MCV-only PvP, attack, multiple vehicles, wave victory and disabled map settlement");
    }

    private static void saveWithoutCore() throws Exception {
        reset();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "mobile-only"));
        CoreBuild home = core(10, own);
        home.items.set(Items.copper, 1493);
        mcv.getMethod("packCore", CoreBuild.class, float.class).invoke(null, home, 90f);
        reload();
        Vars.state.set(mindustry.core.GameState.State.playing);
        Unit truck = Groups.unit.find(u -> u.type.name.equals(mod + "aleph"));
        check(truck != null && own.cores().isEmpty(), "failed to reload mobile team");
        Player player = waitingPlayer(200f, 200f);
        advancePlayer(player, 180);
        check(!player.dead() && !Vars.state.gameOver && player.unit().within(truck, 0.01f), "mobile-only respawn after load");
        truck.set(320f, 320f);
        mcv.getMethod("deployMcv", Unit.class, int.class, int.class).invoke(null, truck, 40, 40);
        check(own.cores().size == 1 && own.core().items.get(Items.copper) == 1493 && !truck.isAdded(),
            "deploy after reload lost cargo");
        System.out.println("[PASS] Last-core SaveIO, mobile respawn, redeploy and recovered inventory");
    }

    private static void saveMarineCore() throws Exception {
        reset();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "marine-mobile-only"));
        for (int x = 8; x <= 24; x++) for (int y = 8; y <= 14; y++) {
            Vars.world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        }
        var marine = (CoreBlock)Vars.content.block(mod + "core-marine");
        var home = (CoreBuild)put(marine, 10, 10, own);
        home.health *= .75f;
        home.power.status = .4f;
        home.handleLiquid(put(Blocks.conduit, 9, 10, own), Liquids.water, 375f);
        float fraction = home.healthf();
        int stock = Math.min(5, home.storageCapacity);
        home.items.set(Items.lead, stock);
        Unit packed = (Unit)mcv.getMethod("packCore", CoreBuild.class, float.class).invoke(null, home, 90f);
        check(packed.type == Vars.content.unit(mod + "breeze") && own.cores().isEmpty(), "marine pack");
        reload();
        Vars.state.set(mindustry.core.GameState.State.playing);
        Unit vessel = Groups.unit.find(u -> u.type == packed.type);
        check(vessel != null && vessel.isValid() && vessel.healthf() == fraction && own.cores().isEmpty()
            && !vessel.canPass(25, 10) && vessel.canPass(20, 10), "SaveIO lost mobile core at sea");
        Player p = waitingPlayer(vessel.x, vessel.y);
        advancePlayer(p, 179);
        check(p.dead() && !Vars.state.gameOver, "marine core failed to keep team alive or spawned early");
        advancePlayer(p, 1);
        check(!p.dead() && p.unit().type == Vars.content.unit(mod + "cyano") && p.unit().spawnedByCore
            && p.unit().within(vessel, .01f) && vessel.isValid(), "marine core did not launch Cyano");
        Unit support = p.unit();
        check(support.collisionLayer() == mindustry.async.PhysicsProcess.layerUnderwater,
            "mobile marine core launched Cyano on the surface");
        vessel.set(20 * Vars.tilesize + marine.offset, 10 * Vars.tilesize + marine.offset);
        support.update();
        check(support.isValid() && support.collisionLayer() != mindustry.async.PhysicsProcess.layerUnderwater,
            "Cyano did not surface clear of the vessel");
        mcv.getMethod("deployMcv", Unit.class, int.class, int.class).invoke(null, vessel, 20, 10);
        check(own.cores().size == 1 && own.core().block == marine && !vessel.isAdded()
            && own.core().healthf() == fraction && own.core().items.get(Items.lead) == stock, "water core lost after SaveIO");
        check(own.core().power.status == .4f && own.core().sense(Liquids.water) == 375d,
            "marine vessel lost its sealed power or water in transit");
        own.core().health = 90f;
        reload();
        check(own.core().health == 90f && own.core().power.status == .4f && own.core().sense(Liquids.water) == 375d,
            "redeployed marine core did not survive a second save");
        System.out.println("[PASS] Marine-only SaveIO, survival, Cyano respawn, power, water and redeployment");
    }

    private static Unit standAt(Building gate, float dx, Team team, boolean enter) {
        Unit unit = UnitTypes.dagger.create(team);
        unit.set(gate.x + dx, gate.y);
        unit.add();
        if (enter) unit.command().command = UnitCommand.enterPayloadCommand;
        return unit;
    }

    private static void groundBatch(boolean rts) throws Exception {
        reset();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "ground-warp"));
        Groups.unit.resize(0f, 0f, 640f, 640f);
        core(10, own);
        Building gate = put(Vars.content.block(mod + "warp-gate"), 20, 20, own);
        Item op = Vars.content.item(mod + "entangle-operator");
        var tile = Vars.world.tile(55, 50);
        gate.configure(tile.pos());
        gate.power.status = 1f;
        for (int i = 0; i < 120; i++) gate.update();
        Unit far = standAt(gate, 17, own, true);
        Unit near = standAt(gate, -10, own, true);
        Unit first = standAt(gate, 0, own, true);
        Unit idle = standAt(gate, 2, own, false);
        Unit enemy = standAt(gate, -4, Team.crux, true);
        Unit outside = standAt(gate, -22, own, true);
        Unit cancelled = standAt(gate, 7, own, true);
        Unit leaving = standAt(gate, -5, own, true);
        for (Unit unit : new Unit[]{first, near, far, idle, enemy, outside, cancelled, leaving})
            unit.addItem(Items.blastCompound, 3);
        int side = Mathf.ceil(first.hitSize / Vars.tilesize);
        int one = side * side;
        gate.items.add(op, one * 2);
        Groups.unit.updatePhysics();
        int quote = (int)gate.getClass().getMethod("previewOperators").invoke(gate);
        check(quote == one * 5 && (int)gate.getClass().getMethod("fundedOperators", int.class).invoke(gate, quote) == one * 2,
            "unexpected group quote " + quote + " for " + one + " each");
        if (rts) {
            Vec2 trigger = (Vec2)gate.block.getClass().getField("batchOrder").get(null);
            InputHandler.commandBuilding(waitingPlayer(0, 0), new int[]{gate.pos()}, trigger);
        } else {
            InputHandler.unitEnteredPayload(first, gate);
        }
        for (int i = 0; i < 40; i++) gate.update();
        cancelled.command().command = UnitCommand.moveCommand;
        leaving.set(gate.x, gate.y + 30);
        Groups.unit.updatePhysics();
        for (int i = 0; i < 139; i++) gate.update();
        var damage = Vars.content.statusEffect(mod + "warp-damage");
        var daze = Vars.content.statusEffect(mod + "daze");
        check(near.within(gate, 21) && gate.items.get(op) == 2 * one && energy(gate) == 9000
            && first.stack.amount == 3 && near.stack.amount == 3
            && near.getDuration(damage) == 0 && first.getDuration(daze) == 0, "batch charged or applied statuses early");
        gate.update();
        check(first.isAdded() && first.within(tile.worldx(), tile.worldy(), 1f)
            && near.within(tile.worldx() - 10f, tile.worldy(), 1f), "nearest units missed ground jump " + rts);
        for (Unit left : new Unit[]{far, idle, enemy, outside, cancelled, leaving}) {
            check(left.isAdded() && left.within(gate, 32) && left.getDuration(damage) == 0 && left.getDuration(daze) == 0
                && left.item() == Items.blastCompound && left.stack.amount == 3,
                "unselected, unaffordable or departed unit moved or received warp statuses");
        }
        // sqrt(35^2 + 30^2) tiles, identical for the center and off-center units.
        check(first.getDuration(damage) == 212f && near.getDuration(damage) == 212f
            && !first.hasItem() && !near.hasItem() && first.item() == Items.copper && near.item() == Items.copper
            && first.getDuration(daze) == 90f && near.getDuration(daze) == 90f && gate.items.get(op) == 0
            && energy(gate) == 9000 - 720 * one, "ground party status or cost mismatch");
        System.out.println("[PASS] Ground-only batch via " + (rts ? "RTS" : "Enter Payload")
            + ", price ticks, command filter, nearest-first limited supply and late cancellation");
        near.apply(damage, 30f);
        float hp = near.health;
        near.damagePierce(3f);
        check(near.getDuration(damage) == 212f && Mathf.equal(near.health, hp - 10f),
            "arrival vulnerability was absent, stacked, or shortened on reapplication");
        if (rts) warpDamageLifetime(first);
    }

    private static void groundDistance() throws Exception {
        reset();
        HeadlessTestEnv.resetWorld(400, 80);
        core(10, own);
        for (String name : new String[]{"warp-gate", "heavy-warp-gate"}) {
            int y = name.equals("warp-gate") ? 20 : 50;
            Building gate = put(Vars.content.block(mod + name), 20, y, own);
            Building feed = belt(20 - gate.block.size / 2 - 2, y, 0, own);
            gate.power.status = 1f;
            gate.items.set(Vars.content.item(mod + "entangle-operator"), 25);
            for (int[] example : new int[][]{{15, 150}, {30, 180}, {90, 300}, {340, 720}}) {
                var end = Vars.world.tile(20 + example[0], y);
                gate.configure(end.pos());
                for (int i = 0; i < 125; i++) gate.update();
                Unit unit = UnitTypes.dagger.create(own);
                unit.addItem(Items.coal, 4);
                var cargo = new UnitPayload(unit);
                check(gate.acceptPayload(feed, cargo), "ground unit refused");
                gate.handlePayload(feed, cargo);
                for (int i = 0; i < 390 && !unit.isAdded(); i++) gate.update();
                check(unit.isAdded() && unit.within(end.worldx(), end.worldy(), 1f) && !unit.hasItem()
                    && unit.getDuration(Vars.content.statusEffect(mod + "warp-damage")) == example[1],
                    name + " wrong exposure for conveyor unit at " + example[0] + " tiles");
                unit.remove();
            }
        }
        System.out.println("[PASS] Both gate sizes strip items on landing and scale disarm by distance up to 12s");
    }

    private static void groundWeapons() throws Exception {
        reset();
        core(10, own);
        Time.setDeltaProvider(() -> 1f);
        var damage = Vars.content.statusEffect(mod + "warp-damage");
        Unit laser = UnitTypes.vela.create(own);
        laser.set(200, 200);
        laser.add();
        var beam = laser.mounts[0];
        check(beam.weapon.continuous, "expected a continuous weapon");
        var fired = beam.bullet = beam.weapon.bullet.create(laser, own, laser.x, laser.y, 0f);
        laser.apply(damage, 180f);
        check(!fired.isAdded() && beam.bullet == null, "active beam followed disarmed unit");

        Unit plane = Vars.content.unit(mod + "skim").spawn(own, 240, 256);
        var bomb = plane.mounts[0];
        plane.rotation = 0f;
        plane.vel.set(2f, 0f);
        plane.lastX = plane.x - 2f;
        plane.lastY = plane.y;
        plane.updateLastPosition();
        plane.aim(350, 256);
        plane.controlWeapons(true, true);
        bomb.weapon.update(plane, bomb);
        check(bomb.charging, "bomb was not armed before the warp");
        plane.apply(damage, 180f);
        for (int tick = 0; tick < 95; tick++) {
            Time.update();
            plane.update();
            check(!bomb.charging && !Groups.bullet.contains(b -> b.type == bomb.weapon.bullet),
                "pre-armed bomb released through disarm");
        }
        System.out.println("[PASS] Ground disarm interrupts continuous fire and a pre-armed delayed bomb");
    }

    private static void groundCrash() throws Exception {
        float empty = crashDamage(false, false), loaded = crashDamage(true, false), warped = crashDamage(true, true);
        check(loaded > empty && Mathf.equal(warped, empty, 0.01f), "ground warp kept explosive cargo damage");
        System.out.printf("[PASS] Core damage from crash, empty %.2f, full %.2f, full after warp %.2f%n", empty, loaded, warped);
    }

    private static float crashDamage(boolean loaded, boolean warp) throws Exception {
        reset();
        Time.clear();
        Vars.state.rules.damageExplosions = true;
        Groups.unit.resize(0f, 0f, 640f, 640f);
        core(10, own);
        Building target = put(Blocks.coreShard, 53, 50, Team.crux);
        Unit ship = UnitTypes.mega.create(own);
        if (loaded) ship.addItem(Items.blastCompound, ship.type.itemCapacity);
        var site = Vars.world.tile(50, 50);
        if (warp) {
            Building gate = put(Vars.content.block(mod + "warp-gate"), 20, 20, own);
            gate.configure(site.pos());
            gate.power.status = 1f;
            gate.items.set(Vars.content.item(mod + "entangle-operator"), 25);
            for (int i = 0; i < 120; i++) gate.update();
            ship.set(gate);
            ship.add();
            InputHandler.unitEnteredPayload(ship, gate);
            for (int i = 0; i < 180; i++) gate.update();
            check(ship.isAdded() && ship.within(site.worldx(), site.worldy(), 1f) && !ship.hasItem(), "failed arrival");
        } else {
            ship.set(site.worldx(), site.worldy());
            ship.add();
        }
        Vars.state.teams.updateTeamStats();
        Groups.unit.updatePhysics();
        float before = target.health;
        ship.destroy();
        for (int i = 0; i < 40; i++) Time.update();
        return before - target.health;
    }

    private static void tryShooting(Unit unit, boolean allowed) {
        unit.rotation = 0f;
        unit.aim(unit.x + 80f, unit.y);
        unit.controlWeapons(true, true);
        int before = Groups.bullet.size();
        for (var mount : unit.mounts) {
            mount.reload = 0f;
            mount.weapon.update(unit, mount);
        }
        check(unit.canShoot() == allowed && (Groups.bullet.size() > before) == allowed,
            "loaded weapon did not respect disarm or recovery");
        unit.controlWeapons(false, false);
    }

    private static void warpDamageLifetime(Unit unit) {
        var damage = Vars.content.statusEffect(mod + "warp-damage");
        var daze = Vars.content.statusEffect(mod + "daze");
        Vars.state.teams.updateTeamStats();
        tryShooting(unit, false);
        unit.mounts[0].reload = 8f;
        for (int tick = 1; tick <= 212; tick++) {
            float hp = unit.health;
            if (tick == 61) {
                float x = unit.x, y = unit.y;
                reload();
                Vars.state.teams.updateTeamStats();
                unit = Groups.unit.find(u -> u.type == UnitTypes.dagger && u.within(x, y, 1f));
                check(unit != null && unit.health == hp && !unit.hasItem()
                    && unit.getDuration(damage) == 152f && unit.getDuration(daze) == 30f,
                    "SaveIO lost items or status progress");
                unit.mounts[0].reload = 8f;
            }
            Time.time++;
            Vars.state.tick++;
            unit.update();
            boolean active = tick < 212;
            check(unit.health == hp && unit.healthMultiplier == (active ? 0.3f : 1f)
                && unit.reloadMultiplier == (active ? 0f : 1f) && unit.mounts[0].reload == (active ? 8f : 7f)
                && unit.disarmed == active && unit.getDuration(damage) == 212 - tick && unit.hasEffect(damage) == active
                && unit.getDuration(daze) == Math.max(90 - tick, 0) && unit.hasEffect(daze) == (tick < 90)
                && (tick < 90 || unit.speedMultiplier == 1f), "warp status or health mismatch at tick " + tick);
        }
        tryShooting(unit, true);
        System.out.println("[PASS] Warp vulnerability, loaded weapon lock, reload freeze, SaveIO, daze expiry and recovery");
    }

    private static void mobileWarp() throws Exception {
        reset();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "mobile-warp"));
        var gate = put(Vars.content.block(mod + "warp-gate"), 20, 20, own);
        var tile = Vars.world.tile(50, 40);
        gate.configure(tile.pos());
        gate.items.add(Vars.content.item(mod + "entangle-operator"), 25);
        gate.power.status = 1f;
        for (int tick = 0; tick < 120; tick++) gate.update();
        Unit only = vehicle("aleph", own, gate.x, gate.y);
        check(gate.acceptPayload(gate, new mindustry.world.blocks.payloads.UnitPayload(only)), "MCV refused");
        victoryTick(() -> InputHandler.unitEnteredPayload(only, gate));
        check(!Vars.state.gameOver && gate.getPayload() != null, "last mobile core lost in transit");
        for (int i = 0; i < 90; i++) victoryTick(gate::update);
        reload();
        var loaded = Vars.world.build(20, 20);
        loaded.power.status = 1f;
        for (int i = 0; i < 90; i++) victoryTick(loaded::update);
        check(!Vars.state.gameOver && loaded.getPayload() == null
            && Groups.unit.find(u -> u.type.name.equals(mod + "aleph") && u.within(400f, 320f, 1f)) != null,
            "last mobile core failed to resume after SaveIO");
        System.out.println("[PASS] Last MCV survives stored-payload windup and mid-jump SaveIO");
    }

    private static Unit crossGate(Building gate, Team team, Building target, float offset) throws Exception {
        Unit missile = Vars.content.unit(mod + "peregrine-missile-fractal").create(team);
        missile.set(gate.x - 6f, gate.y + offset);
        missile.add();
        missile.vel.set(3.6f, 0f);
        missile.flag = 73d;
        ((TimedKillc)missile).time(44f);
        if (target != null) {
            var ai = missile.controller();
            ai.getClass().getMethod("setLaunchTarget", float.class, float.class, Teamc.class)
                .invoke(ai, target.x, target.y, target);
        }
        Groups.unit.updatePhysics();
        missile.set(gate.x + 6f, gate.y + offset);
        gate.update();
        return missile;
    }

    private static void warpMissiles() throws Exception {
        reset();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "missile-transit"));
        core(10, own);
        Groups.unit.resize(0f, 0f, 640f, 640f);
        Block gate = Vars.content.block(mod + "warp-gate");
        Item op = Vars.content.item(mod + "entangle-operator");
        Building a = put(gate, 18, 25, own), b = put(gate, 40, 25, own);
        Building target = put(Blocks.duo, 64, 25, Team.crux);
        a.configure(b.pos());
        for (Building end : new Building[]{a, b}) {
            end.items.add(op, 25);
            end.power.status = 1f;
            for (int i = 0; i < 120; i++) end.update();
        }
        for (Unit miss : new Unit[]{
            crossGate(a, own, null, 0f), crossGate(a, own, target, 5f),
            crossGate(a, own, b, 0f), crossGate(a, Team.crux, b, 0f)
        }) {
            check(miss.within(a, 10f), "unlocked, off-center or foreign missile jumped");
            miss.remove();
        }
        b.power.status = 0f;
        Unit cold = crossGate(a, own, target, 0f);
        check(cold.within(a, 10f) && a.items.get(op) == 25, "blocked jump spent a charge");
        cold.remove();
        b.power.status = 1f;
        Unit missile = crossGate(a, own, target, 0f);
        check(missile.within(b, 0.1f) && ((TimedKillc)missile).time() == 44f && missile.flag == 73d
            && missile.controller().getClass().getField("guidedTarget").get(missile.controller()) == target
            && a.items.get(op) == 21 && energy(a) == 7560f, "crossing did not preserve projectile, target, lifetime and price");
        missile.set(b.x - 6f, b.y);
        Groups.unit.updatePhysics();
        missile.set(b.x + 6f, b.y);
        b.update();
        check(missile.within(b, 10f) && b.items.get(op) == 25, "missile reused a gate");
        reload();
        Unit saved = Groups.unit.find(u -> u.type.name.equals(mod + "peregrine-missile-fractal"));
        check(saved != null && saved.getDuration(Vars.content.statusEffect(mod + "warp-spent")) > 0f,
            "SaveIO lost one-jump marker");
        System.out.println("[PASS] Swept missile crossing, live enemy lock, preserved state, one jump even across SaveIO");
    }

    private static int destination(Building gate) throws Exception {
        return gate.getClass().getField("destination").getInt(gate);
    }

    private static float energy(Building gate) throws Exception {
        return gate.getClass().getField("energy").getFloat(gate);
    }

    private static void flyTo(Unit unit, Position point, float radius) {
        for (int i = 0; i < 300 && !unit.within(point, radius); i++) {
            Time.time++;
            Vars.state.tick++;
            Groups.unit.updatePhysics();
            Events.fire(EventType.Trigger.beforeGameUpdate);
            unit.update();
            Events.fire(EventType.Trigger.afterGameUpdate);
        }
        check(unit.isAdded() && unit.within(point, radius), "flight missed " + point + " at " + unit.x + ", " + unit.y);
    }

    private static Building[] navigationPair() throws Exception {
        reset();
        Groups.unit.resize(0f, 0f, 640f, 640f);
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "warp-navigation"));
        core(10, own);
        Block gate = Vars.content.block(mod + "warp-gate");
        Item op = Vars.content.item(mod + "entangle-operator");
        Building a = put(gate, 16, 40, own), b = put(gate, 64, 40, own);
        a.configure(b.pos());
        for (Building end : new Building[]{a, b}) {
            end.items.add(op, 25);
            end.power.status = 1f;
            for (int i = 0; i < 120; i++) end.update();
        }
        return new Building[]{a, b};
    }

    private static Building belt(int x, int y, int rotation, Team team) {
        Vars.world.tile(x, y).setBlock(Blocks.payloadConveyor, team, rotation);
        return Vars.world.build(x, y);
    }

    private static void conveyorTick(Building... buildings) {
        Time.time++;
        Vars.state.tick++;
        for (Building building : buildings) building.update();
    }

    private static void warpConveyor(boolean unit) throws Exception {
        Building[] gates = navigationPair();
        var a = (PayloadBlockBuild<?>)gates[0];
        Building b = gates[1];
        Item op = Vars.content.item(mod + "entangle-operator");
        // Both gates face east. The side belt is offset by one tile, still fully inside the port.
        Building input = unit ? belt(17, 36, 1, own) : belt(12, 40, 0, own);
        Building output = belt(68, 40, 0, own);
        Building front = belt(20, 40, 2, own), enemy = belt(16, 44, 3, Team.crux);
        Payload cargo = unit ? new UnitPayload(UnitTypes.dagger.create(own)) : new BuildPayload(Blocks.copperWallLarge, own);
        int side = Mathf.ceil(cargo.size() / Vars.tilesize), area = side * side;
        check(input.front() == a && b.front() == output && a.acceptPayload(input, cargo), "conveyor ports not aligned");
        check(!a.acceptPayload(front, cargo) && !a.acceptPayload(enemy, cargo)
            && !a.acceptPayload(input, new BuildPayload(Vars.content.block(mod + "heavy-warp-gate"), own)),
            "gate accepted front, enemy or oversized input");

        // Exercise the actual belt's step clock and next.updateTile() hand-off.
        int cycle = Mathf.ceil(((PayloadConveyor)input.block).moveTime);
        b.power.status = 0f;
        b.update();
        check(input.acceptPayload(input, cargo), "test cargo does not fit the conveyor");
        input.handlePayload(input, cargo);
        for (int i = 0; i <= cycle; i++) conveyorTick(b, a, input);
        check(input.getPayload() == cargo && a.getPayload() == null && a.items.get(op) == 25,
            "conveyor handed off to a closed link");
        b.power.status = 1f;
        for (int i = 0; i <= 60 + cycle && input.getPayload() != null; i++) conveyorTick(b, a, input);
        check(input.getPayload() == null && a.getPayload() == cargo && b.getPayload() == null,
            "conveyor did not feed the entrance or skipped intake");
        float edge = a.payVector.len();
        check(edge > 0f && (unit ? a.payVector.y < 0f : a.payVector.x < 0f), "payload appeared on the wrong edge");
        conveyorTick(b, a);
        check(a.getPayload() == cargo && a.payVector.len() < edge && a.payVector.len() > 0f
            && a.items.get(op) == 25 && energy(a) == 9000f, "cargo did not move inward before payment");

        if (!unit) {
            Vec2 offset = a.payVector.cpy();
            reload();
            a = (PayloadBlockBuild<?>)Vars.world.build(16, 40);
            b = Vars.world.build(64, 40);
            output = Vars.world.build(68, 40);
            a.power.status = b.power.status = 1f;
            check(cargo.contentEquals(a.getPayload()) && offset.equals(a.payVector), "SaveIO lost in-flight cargo or position");
            cargo = a.getPayload();
        }
        b.power.status = 0f;
        for (int i = 0; i < 30; i++) conveyorTick(b, a);
        check(a.getPayload() == cargo && b.getPayload() == null && a.items.get(op) == 25 && energy(a) == 9000f,
            "exit power loss dropped or billed incoming cargo");
        b.power.status = 1f;
        for (int i = 0; i < 120 && a.getPayload() != null; i++) conveyorTick(b, a);
        check(a.getPayload() == null && b.getPayload() == cargo && a.items.get(op) == 25 - area
            && energy(a) == 9000f - 360f * area, "wrong arrival or payment after power recovery");
        for (int i = 0; i < cycle * 2 && output.getPayload() == null; i++) conveyorTick(output, b);
        check(output.getPayload() == cargo && b.getPayload() == null && a.getPayload() == null
            && b.items.get(op) == 25 && energy(b) == 9000f && (!(cargo instanceof UnitPayload u) || !u.unit.isAdded()),
            "output cargo bounced, duplicated, unpacked or paid twice");
        System.out.println("[PASS] Native conveyor to paired gate and back to conveyor, " + (unit ? "unit" : "building")
            + " payload, directional intake, outage recovery and single payment");
    }

    private static void warpBackpressure() throws Exception {
        Building[] gates = navigationPair();
        var a = (PayloadBlockBuild<?>)gates[0];
        Building b = gates[1], unloader = put(Blocks.payloadUnloader, 12, 40, own);
        Building feeder = belt(16, 36, 1, own), output = belt(68, 40, 0, own);
        Item op = Vars.content.item(mod + "entangle-operator");
        var first = new BuildPayload(Blocks.container, own);
        var second = new BuildPayload(Blocks.copperWall, own);
        var blocker = new BuildPayload(Blocks.titaniumWall, own);
        output.handlePayload(output, blocker);
        unloader.power.status = 1f;
        first.build.items.add(Items.copper, 1);
        check(unloader.acceptPayload(unloader, first), "unloader refused container");
        unloader.handlePayload(unloader, first);
        for (int i = 0; i < 120 && a.getPayload() == null; i++) conveyorTick(a, unloader);
        check(a.getPayload() == first && first.build.items.empty() && unloader.getPayload() == null,
            "unloader failed to empty and pass its container to the gate");

        // Cross the conveyor step boundary with another blocked input. Its
        // next.updateTile() must not advance the gate's existing payload twice.
        int cycle = Mathf.ceil(((PayloadConveyor)feeder.block).moveTime);
        Time.time = (Mathf.floor(Time.time / cycle) + 2) * cycle - 1f;
        feeder.update();
        feeder.handlePayload(feeder, second);
        float before = a.payVector.len();
        conveyorTick(a, feeder);
        check(Mathf.equal(before - a.payVector.len(), ((PayloadBlock)a.block).payloadSpeed),
            "conveyor tick advanced the entrance more than once");
        for (int i = 0; i < cycle * 2; i++) conveyorTick(output, b, a, feeder);
        check(b.getPayload() == first && feeder.getPayload() == second && a.getPayload() == null
            && a.items.get(op) == 21 && output.takePayload() == blocker, "blocked outlet lost or double-billed cargo");
        for (int i = 0; i < cycle * 3 && b.getPayload() != second; i++) conveyorTick(output, b, a, feeder);
        check(output.takePayload() == first && b.getPayload() == second && feeder.getPayload() == null,
            "queued conveyor did not resume after unblocking the first cargo");
        for (int i = 0; i < cycle * 2 && output.getPayload() == null; i++) conveyorTick(output, b, a);
        check(output.getPayload() == second && b.getPayload() == null && a.getPayload() == null
            && a.items.get(op) == 20 && b.items.get(op) == 25, "payload order or final payment changed");
        System.out.println("[PASS] Native unloader and conveyor share one gate with blocked output and single-tick intake");
    }

    private static void warpNavigation() throws Exception {
        Building[] gates = navigationPair();
        Building a = gates[0], b = gates[1];
        Item op = Vars.content.item(mod + "entangle-operator");
        // The direct flight between these points misses both gates by 14 tiles.
        Vec2 left = new Vec2(a.x, a.y - 112f), right = new Vec2(b.x, b.y - 112f);
        Unit drone = UnitTypes.flare.create(own);
        drone.set(b);
        drone.add();
        Vars.state.teams.updateTeamStats();
        var ai = drone.command();
        ai.command(UnitCommand.moveCommand);
        ai.commandPosition(right);
        flyTo(drone, right, 8f);
        check(b.items.get(op) == 25, "short move from gate took a detour");

        ai.commandPosition(left);
        flyTo(drone, b, 56f);
        ai.commandPosition(right);
        flyTo(drone, right, 8f);
        check(b.items.get(op) == 25, "replacement move retained a stale jump");

        ai.commandPosition(left);
        flyTo(drone, b, 56f);
        a.power.status = 0f;
        a.update();
        flyTo(drone, left, 8f);
        check(b.items.get(op) == 25 && energy(b) == 9000f, "failed route charged the entrance");

        a.power.status = 1f;
        for (int i = 0; i < 60; i++) a.update();
        Vec2 next = new Vec2(right.x + 64f, right.y);
        ai.commandPosition(right);
        ai.commandQueue(next);
        flyTo(drone, b, 12f);
        ai = drone.command();
        check(ai.currentCommand() == UnitCommand.moveCommand && right.equals(ai.targetPos)
            && ai.commandQueue.size == 1 && next.equals(ai.commandQueue.first()), "jump replaced the move or its queue");
        flyTo(drone, right, 8f);
        flyTo(drone, next, 8f);
        int side = Mathf.ceil(drone.hitSize / Vars.tilesize);
        check(a.items.get(op) == 25 - side * side && energy(a) == 9000f - 360f * side * side
            && b.items.get(op) == 25 && energy(b) == 9000f, "automatic route billed the wrong gate or bounced");
        System.out.println("[PASS] Automatic gate routing, direct flight, changed orders, power loss and queued waypoints");

        ai.commandPosition(left);
        flyTo(drone, b, 56f);
        reload();
        Unit loaded = Groups.unit.find(u -> u.type == UnitTypes.flare);
        check(loaded != null && left.equals(loaded.command().targetPos), "saved the temporary entrance as destination");
        a = Vars.world.build(16, 40);
        b = Vars.world.build(64, 40);
        a.power.status = b.power.status = 1f;
        Vars.state.teams.updateTeamStats();
        flyTo(loaded, a, 12f);
        flyTo(loaded, left, 8f);
        check(b.items.get(op) == 25 - side * side, "reloaded reverse trip did not pay exactly once");
        System.out.println("[PASS] SaveIO mid-route retains the move and rebuilds reverse gate navigation");
    }

    private static void warpTerrain() throws Exception {
        Building[] gates = navigationPair();
        Building a = gates[0], b = gates[1];
        Item op = Vars.content.item(mod + "entangle-operator");
        Unit walker = UnitTypes.dagger.spawn(own, a.x, a.y);
        var ai = walker.command();
        ai.command(UnitCommand.moveCommand);
        // The exit is close to this destination but completely walled in.
        for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 3; dy++) {
            if (Math.max(Math.abs(dx), Math.abs(dy)) == 3)
                put(Blocks.copperWall, b.tileX() + dx, b.tileY() + dy, own);
        }
        ai.commandPosition(new Vec2(b.x - 64f, b.y));
        Events.fire(EventType.Trigger.beforeGameUpdate);
        Events.fire(EventType.Trigger.afterGameUpdate);
        check(walker.within(a, 1f) && a.items.get(op) == 25, "routed ground unit into a sealed exit");

        // From the entrance this move is 20 tiles on paper vs 28 via the gate.
        // A barrier across the direct route makes the gate faster.
        Vars.world.tile(b.tileX() - 3, b.tileY()).setAir();
        Vec2 goal = new Vec2(36 * Vars.tilesize, a.y);
        ai.commandPosition(goal);
        Events.fire(EventType.Trigger.beforeGameUpdate);
        Events.fire(EventType.Trigger.afterGameUpdate);
        check(walker.within(a, 1f) && a.items.get(op) == 25, "chose slower ground route");
        for (int y = 25; y <= 55; y++) put(Blocks.copperWall, 26, y, own);
        ai.commandPosition(goal);
        Events.fire(EventType.Trigger.beforeGameUpdate);
        Events.fire(EventType.Trigger.afterGameUpdate);
        check(walker.within(b, 1f) && goal.equals(ai.targetPos) && a.items.get(op) < 25,
            "failed to compare ground detour against the gate");
        System.out.println("[PASS] Ground routes account for obstacles and reject sealed gate exits");
    }

    private static void warpFormation() throws Exception {
        Building[] gates = navigationPair();
        Building a = gates[0], b = gates[1];
        Item op = Vars.content.item(mod + "entangle-operator");
        Vec2 goal = new Vec2(b.x + 64f, b.y);
        var group = new mindustry.ai.UnitGroup();
        group.positions = new float[]{0f, 32f, 0f, -32f};
        group.valid = true;
        for (int i = 0; i < 2; i++) {
            Unit drone = UnitTypes.flare.spawn(own, a.x - 64f, a.y);
            group.units.add(drone);
            drone.command().command(UnitCommand.moveCommand);
            drone.command().commandPosition(goal);
            drone.command().group = group;
            drone.command().groupIndex = i;
        }
        int side = Mathf.ceil(group.units.first().hitSize / Vars.tilesize);
        a.items.set(op, side * side);
        Events.fire(EventType.Trigger.beforeGameUpdate);
        for (Unit drone : group.units) drone.set(a);
        Events.fire(EventType.Trigger.afterGameUpdate);
        int crossed = 0;
        for (Unit drone : group.units) {
            if (drone.within(b, 1f)) crossed++;
            var ai = drone.command();
            check(ai.group == group && ai.commandQueue.isEmpty() && ai.targetPos.equals(goal),
                "arrival changed a formation order");
        }
        check(crossed == 1 && a.items.get(op) == 0 && energy(a) == 9000f - 360f * side * side,
            "two simultaneous arrivals used the same operators");
        System.out.println("[PASS] Formation and original order survive contention for one paid warp");
    }

    private static void warp() throws Exception {
        reset();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "warp"));
        core(10, own);
        var block = Vars.content.block(mod + "warp-gate");
        Item op = Vars.content.item(mod + "entangle-operator");
        Building a = put(block, 20, 20, own);
        Building b = put(block, 40, 20, own);
        Building c = put(block, 20, 40, own);
        Building d = put(block, 40, 40, own);
        Building enemy = put(block, 60, 40, Team.crux);
        Building heavy = put(Vars.content.block(mod + "heavy-warp-gate"), 60, 20, own);
        Player p = waitingPlayer(a.x, a.y);
        InputHandler.commandBuilding(p, new int[]{a.pos()}, new Vec2(b.x + 8, b.y));
        check(destination(a) == b.pos() && destination(b) == a.pos(), "RTS must pair both gates");
        a.configure(enemy.pos());
        a.configure(heavy.pos());
        check(destination(b) == a.pos() && destination(a) == b.pos()
            && destination(enemy) == -1 && destination(heavy) == -1, "invalid target replaced a pair");
        c.configure(d.pos());
        b.configure(c.pos());
        check(destination(a) == -1 && destination(b) == c.pos() && destination(c) == b.pos()
            && destination(d) == -1, "failed to detach previous pairs");
        c.configure(-1);
        check(destination(b) == -1 && destination(c) == -1, "reverse unpair failed");
        a.configure(c.pos());
        c.changeTeam(Team.crux);
        check(destination(a) == -1 && destination(c) == -1, "captured endpoint remained linked");
        a.configure(d.pos());
        d.tile.setAir();
        check(destination(a) == -1, "removed endpoint remained linked");
        b.configure(a.pos());
        check(!a.acceptItem(b, Items.copper) && a.acceptItem(b, op), "gate input filter");
        for (Building gate : new Building[]{a, b}) {
            gate.power.status = 1f;
            gate.update();
            check(energy(gate) == 76f, "standby power also credited to storage");
            for (int i = 0; i < 119; i++) gate.update();
            check(energy(gate) == 9000f, "gate charge=" + energy(gate));
            check(gate.block.consPower.requestedPower(gate) == 4f, "full buffer stopped preview maintenance");
        }
        var cargo = new BuildPayload(Blocks.copperWallLarge, own);
        check(!a.acceptPayload(a, cargo), "unpaid cargo accepted");
        a.items.add(op, 25);
        b.items.add(op, 25);
        check(!a.acceptPayload(a, new BuildPayload(heavy.block, own))
            && !a.acceptPayload(a, new BuildPayload(Blocks.copperWall, Team.crux)), "size/team checks");
        b.power.status = 0f;
        b.update();
        check(!a.acceptPayload(a, cargo) && energy(b) == 9000f, "unpowered exit accepted a jump on buffer alone");
        b.power.status = 0.5f;
        b.update();
        check(!(boolean)b.getClass().getMethod("previewActive").invoke(b), "underpowered preview");
        b.power.status = 1f;
        for (int i = 0; i < 59; i++) b.update();
        check(!a.acceptPayload(a, cargo), "jump during aperture opening");
        b.update();
        check(a.acceptPayload(a, cargo), "payload not accepted");
        System.out.println("[PASS] Preview upkeep drains grid once, requires 60 powered ticks at both ends");
        a.handlePayload(a, cargo);
        check(a.getPayload() == null && b.getPayload() == cargo && energy(a) == 7560f
            && a.items.get(op) == 21 && energy(b) == 9000f && b.items.get(op) == 25, "instant size-based billing");
        b.update();
        check(b.takePayload() == cargo && energy(b) == 9000f, "payload bounced back or duplicated");
        reload();
        a = Vars.world.build(20, 20);
        b = Vars.world.build(40, 20);
        check(destination(b) == a.pos() && destination(a) == b.pos() && energy(a) == 7560f
            && a.items.get(op) == 21 && b.items.get(op) == 25, "saved pair or balances lost");
        System.out.println("[PASS] Reciprocal RTS links, relinking, capture, removal, size, one-time billing and SaveIO");
        var damage = Vars.content.statusEffect(mod + "warp-damage");
        var daze = Vars.content.statusEffect(mod + "daze");
        Unit pilot = UnitTypes.alpha.create(own);
        pilot.set(a);
        pilot.add();
        pilot.addItem(Items.blastCompound, 6);
        Vars.player = p = waitingPlayer(a.x, a.y);
        p.unit(pilot);
        pilot.spawnedByCore = true;
        int side = Mathf.ceil(pilot.hitSize / Vars.tilesize);
        int area = side * side;
        a.power.status = b.power.status = 1f;
        check(a.canControlSelect(pilot), "player entry refused");
        InputHandler.unitBuildingControlSelect(pilot, a);
        check(p.unit() == pilot && pilot.isValid() && pilot.within(b, 0.1f)
            && pilot.getDuration(damage) == 0 && pilot.item() == Items.blastCompound && pilot.stack.amount == 6
            && a.items.get(op) == 21 - area, "player or carried items lost on instant jump");
        InputHandler.unitBuildingControlSelect(pilot, b);
        check(pilot.within(a, 0.1f) && b.items.get(op) == 25 - area, "reverse jump needs no configuration");
        Unit drone = UnitTypes.flare.create(own);
        drone.set(b);
        drone.add();
        check(b.acceptPayload(b, new mindustry.world.blocks.payloads.UnitPayload(drone)), "standard command entry unavailable");
        InputHandler.unitEnteredPayload(drone, b);
        check(drone.isAdded() && drone.within(a, 0.1f) && a.getPayload() == null, "unit payload did not exit instantly");
        drone.remove();
        System.out.println("[PASS] Player round-trip, original unit identity and standard Enter Payload");
        var site = Vars.world.tile(55, 54);
        InputHandler.commandBuilding(p, new int[]{a.pos()}, new Vec2(site.worldx(), site.worldy()));
        check(destination(a) == site.pos() && destination(b) == -1 && !a.acceptPayload(a, cargo), "unit-only open ground");
        check(!a.canControlSelect(pilot), "reused old aperture after retarget");
        for (int i = 0; i < 60; i++) a.update();
        check(a.canControlSelect(pilot), "ground did not open");
        int before = a.items.get(op);
        float power = energy(a);
        InputHandler.unitBuildingControlSelect(pilot, a);
        for (int i = 0; i < 45; i++) a.update();
        pilot.set(b);
        a.update();
        pilot.set(a);
        for (int i = 0; i < 185; i++) a.update();
        check(a.items.get(op) == before && energy(a) == power && pilot.within(a, 1f) && pilot.stack.amount == 6
            && pilot.getDuration(damage) == 0 && pilot.getDuration(daze) == 0, "walking away did not cancel");
        InputHandler.unitBuildingControlSelect(pilot, a);
        for (int i = 0; i < 179; i++) a.update();
        site.setBlock(Blocks.copperWall, own);
        a.update();
        check(a.items.get(op) == before && pilot.within(a, 1f) && pilot.stack.amount == 6 && pilot.getDuration(damage) == 0
            && pilot.getDuration(daze) == 0, "blocked landing charged or applied warp statuses");
        site.setAir();
        for (int i = 0; i < 59 + 179; i++) a.update();
        check(pilot.within(a, 1f) && a.items.get(op) == before, "windup skipped");
        a.update();
        check(pilot.within(site.worldx(), site.worldy(), 0.1f) && a.items.get(op) == before - area
            && energy(a) == power - 360f * area && !pilot.hasItem()
            && pilot.getDuration(damage) == 218f && pilot.getDuration(daze) == 90f,
            "open-ground jump did not apply both effects and exact bill");
        System.out.println("[PASS] Ground windup, interruption, blocked landing, damage and daze");
    }

    private static void saveLogistics() throws Exception {
        reset();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "logistics"));
        core(10, own);
        Building a = put(Vars.content.block(mod + "entangle-anchor"), 15, 15, own);
        Building b = put(Vars.content.block(mod + "entangle-vault"), 20, 25, own);
        Building c = put(b.block, 30, 35, own);
        a.configure(b.pos());
        c.configure(a.pos());
        b.configure(Items.copper);
        b.configure(Items.titanium);
        reload();
        Building loaded = Vars.world.build(20, 25);
        Building sender = Vars.world.build(15, 15);
        check("copper\ntitanium".equals(loaded.config())
            && (int)loaded.getClass().getMethod("connectionCount").invoke(loaded) == 1
            && (int)sender.getClass().getMethod("connectionCount").invoke(sender) == 2, "lost requests or reverse index");
        loaded.items.set(Vars.content.item(mod + "entangle-operator"), 2);
        sender.items.set(Items.copper, 1);
        sender.items.set(Items.titanium, 1);
        Vars.state.set(mindustry.core.GameState.State.playing);
        Events.fire(EventType.Trigger.update);
        check(loaded.items.get(Items.copper) == 1 && loaded.items.get(Items.titanium) == 1,
            "restored links failed " + sender.items + " -> " + loaded.items + " enabled=" + sender.enabled + "/" + loaded.enabled
            + " valid=" + sender.isValid() + "/" + loaded.isValid() + " playing=" + Vars.state.isPlaying() + "/" + Vars.state.isPaused()
            + " state=" + sender.getClass().getField("state").get(sender) + "/" + loaded.getClass().getField("state").get(loaded)
            + " teams=" + sender.team + "/" + loaded.team + " added=" + sender.isAdded() + "/" + loaded.isAdded());
        System.out.println("[PASS] Real SaveIO world restores multi-item requests, links, reverse index and immediate transfer");
    }

    private static void storage(int copper) throws Exception {
        reset();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "storage"));
        CoreBuild a = core(10, own), b = core(30, own);
        Building vault = put(Blocks.vault, 33, 10, own);
        check(vault.items == a.items && a.items == b.items && a.storageCapacity == 9000, "vault not linked");
        a.items.set(Items.copper, copper);
        a.items.set(Items.lead, 173);
        mcv.getMethod("packCore", CoreBuild.class, float.class).invoke(null, b, 90f);
        checkStock(4000, copper - 4000, 0);
        reload();
        checkStock(4000, copper - 4000, 0);
        Unit truck = Groups.unit.find(u -> u.type.name.equals(mod + "aleph"));
        mcv.getMethod("deployMcv", Unit.class, int.class, int.class).invoke(null, truck, 48, 10);
        int stored = Math.min(8000, copper);
        checkStock(stored, 0, copper - stored);
        reserve(Team.get(200)).put(Items.silicon, 57);
        reload();
        checkStock(stored, 0, copper - stored);
        check(reserve(Team.get(200)).get(Items.silicon, 0) == 57, "independent team reserve lost");
        own.core().items.remove(Items.copper, 1000);
        for (int i = 0; i < 2; i++) mcv.getMethod("refillTeamReserve", Team.class).invoke(null, own);
        checkStock(copper - 1000, 0, 0);
        Vars.logic.reset();
        check(reserve(Team.get(200)).isEmpty(), "reserve leaked into next world");
    }
}
