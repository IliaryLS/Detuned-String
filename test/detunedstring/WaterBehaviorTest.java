package detunedstring;

import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.mock.MockGraphics;
import arc.struct.StringMap;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.graphics.WaterRippleTest;
import mindustry.Vars;
import mindustry.ai.UnitStance;
import mindustry.ai.types.LogicAI;
import mindustry.async.PhysicsProcess;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.entities.Units;
import mindustry.entities.abilities.SpawnDeathAbility;
import mindustry.entities.part.RegionPart;
import mindustry.game.EventType;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.net.Net;
import mindustry.type.UnitType;
import mindustry.type.weapons.RepairBeamWeapon;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.defense.Radar.RadarBuild;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;

import java.io.*;

import static mindustry.Vars.*;

/** Exercise the packaged mod through actual v160.8 command, weapon, save and snapshot entry points. */
public final class WaterBehaviorTest {
    private static final Team own = Team.sharded, enemy = Team.crux;
    private static final String prefix = "detuned-string-";
    private static UnitStance dive;
    private static int destroyed, splashes;

    public static void main(String[] args) throws Exception {
        var loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-water");
        HeadlessTestEnv.initSaveServices();
        Time.setDeltaProvider(() -> 1f);
        if (args.length == 3 && args[1].equals("legacy")) {
            legacy(new Fi(args[2]));
            return;
        }
        var impact = loaded.loader.loadClass("detunedstring.world.water.WaterSurface").getMethod("impact", Unit.class);
        Events.on(EventType.UnitDestroyEvent.class, e -> {
            destroyed++;
            try {
                if ((boolean)impact.invoke(null, e.unit)) splashes++;
            } catch (ReflectiveOperationException exception) {
                throw new AssertionError(exception);
            }
        });
        if (Boolean.getBoolean("detuned.wrecksOnly")) {
            deaths();
            return;
        }
        dive = content.unitStances().find(s -> s.name.equals(prefix + "dive"));
        check(dive != null && type("cyanonorm").stances.contains(dive), "dive stance registration");
        if (args.length > 1) oldSave(new Fi(args[1]));
        deaths();
        surfacedWeapons();
        pilotAttackDive();
        coreLaunch(false);
        coreLaunch(true);
        coreLaunchSave();
        submarinePhysics();
        submarine();
        flight();
        radar();
        reset();
        WaterRippleTest.run(loaded.loader);
        System.out.println("[PASS] Water interaction regression suite");
    }

    private static UnitType type(String id) {
        return content.unit(prefix + id);
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }

    private static void reset() {
        state.rules = new Rules();
        state.rules.canGameOver = false;
        state.map = new mindustry.maps.Map(StringMap.of("name", "Water"));
        HeadlessTestEnv.resetWorld(80, 64);
        world.tile(10, 10).setBlock(Blocks.coreShard, own);
        world.tile(68, 10).setBlock(Blocks.coreShard, enemy);
        for (int x = 8; x < 70; x++) for (int y = 20; y < 48; y++) {
            world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        }
        Groups.unit.resize(0, 0, 640, 512);
        Time.delta = 1f;
        destroyed = splashes = 0;
    }

    private static Player player(Team team) {
        Player p = Player.create();
        p.name = "Skipper";
        p.team(team);
        return p;
    }

    private static void legacy(Fi file) {
        reset();
        for (String id : new String[]{"wake-sinking", "flux-sinking", "momentum-sinking", "apex-sinking", "skim-echo"}) {
            type(id).spawn(own, 330, 260);
        }
        Unit old = type("cyanonorm").spawn(own, 160, 256);
        old.health = 143;
        old.flag = 271;
        old.command().commandPosition(new arc.math.geom.Vec2(300, 232));
        Unit scout = type("skim").spawn(enemy, 80, 192);
        scout.command().attackTarget = old;
        world.tile(16, 12).setBlock(content.block(prefix + "spcific-reconstructor"), own);
        ReconstructorBuild factory = (ReconstructorBuild)world.build(16, 12);
        factory.payload = new UnitPayload(type("cyanonorm").create(own));
        SaveIO.write(file);
        System.out.println("[PASS] Legacy fixture created with " + Groups.unit.size() + " units");
    }

    private static void oldSave(Fi file) {
        logic.reset();
        SaveIO.load(file);
        state.set(GameState.State.playing);
        check(Groups.unit.size() == 2 && destroyed == 0, "old proxies not silently removed " + Groups.unit.copy());
        Unit boat = Groups.unit.find(u -> u.type == type("cyanonorm"));
        check(boat != null && boat.targetable(enemy) && own.data().countType(boat.type) == 1, "legacy sub count");
        check(boat.getClass() != UnitWaterMove.class && Groups.unit.getByID(boat.id) == boat, "legacy entity class or ID");
        Unit skim = Groups.unit.find(u -> u.type == type("skim"));
        check(skim != null && skim.getClass() != UnitEntity.class && skim.mounts.length == 1 && !skim.targetable(own), "legacy aircraft");
        if (world.build(16, 12) instanceof ReconstructorBuild factory) {
            check(boat.health == 143 && boat.flag == 271 && boat.command().targetPos.x == 300, "legacy fields");
            check(skim.command().attackTarget == boat, "legacy target");
            check(factory.payload.unit.getClass() == boat.getClass() && !factory.payload.unit.isAdded(), "legacy payload");
        }
        Call.setUnitStance(player(own), new int[]{boat.id}, dive, true);
        boat.update();
        check(!boat.targetable(enemy) && boat.inFogTo(enemy), "legacy dive or minimap leak");
        System.out.println("[PASS] Real legacy save, 5 retired proxies cleared, both vehicles operational");
    }

    private static void deaths() {
        reset();
        for (String id : new String[]{"wake", "flux", "momentum", "apex"}) {
            check(!type(id).abilities.contains(a -> a instanceof SpawnDeathAbility), "legacy spawn " + id);
            for (Block floor : new Block[]{Blocks.deepwater, Blocks.water, Blocks.sandWater, Blocks.deepTaintedWater,
                Blocks.stone, Blocks.tar, Blocks.cryofluid}) {
                world.tile(25, 32).setFloor(floor.asFloor());
                int before = destroyed, water = splashes;
                Unit u = type(id).spawn(own, 200, 256);
                u.kill();
                u.kill();
                boolean wet = floor != Blocks.stone && floor != Blocks.tar && floor != Blocks.cryofluid;
                check(destroyed == before + 1 && splashes == water + (wet ? 1 : 0), "impact " + id + "/" + floor);
                check(Groups.unit.isEmpty() && own.data().countType(u.type) == 0, "residual wreck");
            }
        }
        check(type("frontier").abilities.contains(a -> a instanceof SpawnDeathAbility s &&
            s.unit == type("frontier-wreck")), "lost carrier explosion");
        for (Block end : new Block[]{Blocks.deepwater, Blocks.water, Blocks.darksandWater, Blocks.stone}) {
            int before = destroyed, water = splashes;
            world.tile(26, 32).setFloor(end.asFloor());
            Unit plane = UnitTypes.flare.spawn(own, 200, end == Blocks.stone ? 256 : 80);
            plane.kill();
            check(plane.isAdded() && destroyed == before, "lethal hit triggered an early crash");
            plane.set(208, 256);
            plane.elevation = 0.0001f;
            plane.update();
            check(!plane.isAdded() && destroyed == before + 1 && splashes == water + (end == Blocks.stone ? 0 : 1),
                "wrong aircraft landing tile " + end);
        }
        // Kill via native damage so UnitDestroyEvent observes the real negative
        // health. Equality is the first hit which destroys the wreck.
        for (UnitType type : new UnitType[]{UnitTypes.zenith, UnitTypes.risso, type("wake")}) {
            for (int extra : new int[]{-1, 0, 1}) {
                int before = destroyed, water = splashes;
                Unit u = type.spawn(own, 256, 256);
                u.rawDamage(u.health + u.maxHealth * type.wreckHealthMultiplier + extra);
                if (u.isAdded()) {
                    check(type.flying && u.dead, "unexpected survivors " + type);
                    // Also exercise overkill on the tick a falling wreck touches down.
                    if (extra <= 0) u.elevation = 0.0001f;
                    u.update();
                }
                check(!u.isAdded() && destroyed == before + 1 && splashes == water + (extra < 0 ? 1 : 0),
                    "wreck damage boundary " + type + "/" + extra);
            }
            boolean original = type.createWreck;
            try {
                type.createWreck = false;
                int water = splashes;
                Unit u = type.spawn(own, 256, 256);
                u.kill();
                check(!u.isAdded() && splashes == water, "disabled wreck " + type);
            } finally {
                type.createWreck = original;
            }
        }
        int water = splashes;
        Unit airburst = UnitTypes.zenith.spawn(own, 256, 256);
        airburst.kill();
        check(airburst.isAdded() && airburst.isFlying(), "missing falling aircraft");
        airburst.destroy();
        check(!airburst.isAdded() && splashes == water, "midair destruction triggered a splash");
        System.out.println("[PASS] 28 hull deaths, four landing tiles, airburst, wreck thresholds and disabled wrecks");
    }

    private static Unit construct() {
        world.tile(16, 12).setBlock(content.block(prefix + "spcific-reconstructor"), own);
        ReconstructorBuild b = (ReconstructorBuild)world.build(16, 12);
        b.payload = new UnitPayload(UnitTypes.retusa.create(own));
        check(b.hasUpgrade(UnitTypes.retusa), "missing upgrade");
        b.progress = ((mindustry.world.blocks.units.Reconstructor)b.block).constructTime;
        b.efficiency = 1f;
        b.items.add(mindustry.content.Items.titanium, 15);
        b.liquids.add(content.liquid(prefix + "steam-water"), 5);
        b.updateTile();
        Unit sub = b.payload.unit;
        check(sub.type == type("cyanonorm") && sub.isCommandable(), "reconstructor production");
        b.payload = null;
        sub.set(160, 256);
        sub.add();
        return sub;
    }

    private static void sync(Unit source, Unit mirror) {
        var bytes = new ByteArrayOutputStream();
        source.writeSync(Writes.get(new DataOutputStream(bytes)));
        mirror.readSync(Reads.get(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
    }

    private static void coreLaunch(boolean deep) {
        reset();
        var core = (CoreBlock)content.block(prefix + "core-marine");
        for (int x = 18; x < 31; x++) for (int y = 26; y < 38; y++) {
            world.tile(x, y).setFloor((deep ? Blocks.deepwater : Blocks.water).asFloor());
        }
        var tile = world.tile(22, 30);
        tile.setBlock(core, own);
        world.tile(25, 30).setBlock(core, own);
        world.tile(20, 30).setBlock(Blocks.copperWall, own);
        world.tile(21, 32).setFloor(Blocks.stone.asFloor());
        check(core.solid && !UnitTypes.risso.create(own).canPass(22, 30)
            && !type("cyanonorm").create(own).canPass(23, 31)
            && !type("cyano").create(own).canPass(22, 31), "ordinary vessels crossed the foundation");
        Player p = player(own);
        p.add();
        // Drive a local pilot. A remote player interpolates back to their last input snapshot.
        var previous = Vars.player;
        Vars.player = p;
        try {
            launchChecks(p, tile, deep);
        } finally {
            Vars.player = previous;
        }
    }

    private static void launchChecks(Player p, Tile tile, boolean deep) {
        CoreBlock.playerSpawn(tile, p);
        Unit boat = p.unit();
        check(boat.type == type("cyano") && boat.spawnedByCore && boat.canPassOn()
            && boat.collisionLayer() == PhysicsProcess.layerUnderwater, "Cyano did not launch submerged");
        check(!boat.canPass(25, 30) && !boat.canPass(20, 30) && !boat.canPass(21, 32), "launch bypassed obstacles");
        // Read the launch packet after driving. In one JVM readController otherwise
        // transfers the same player to the mirror and orphaned core units despawn.
        var launch = new ByteArrayOutputStream();
        boat.writeSync(Writes.get(new DataOutputStream(launch)));
        boat.vel.setZero();
        boat.update();
        check(boat.isValid() && boat.collisionLayer() == PhysicsProcess.layerUnderwater
            && boat.getDuration(content.statusEffect(prefix + "diving")) == 0f, "launch killed or buffed Cyano");
        boat.move(0f, 9f);
        boat.update();
        check(boat.isValid() && boat.collisionLayer() == PhysicsProcess.layerUnderwater,
            "surfaced while the stern was still in the core");
        boat.move(0f, 6f);
        boat.update();
        check(boat.isValid() && boat.collisionLayer() != PhysicsProcess.layerUnderwater
            && !boat.canPass(22, 31), "exit stayed open after surfacing");
        boat.controlWeapons(true, true);
        ticks(boat, 1);
        check(boat.collisionLayer() != PhysicsProcess.layerUnderwater, "Cyano re-entered launch mode on attack");
        boat.controlWeapons(false, false);
        for (int i = 0; i < 12; i++) boat.move(0f, -2f);
        check(boat.y >= tile.build.y + tilesize && boat.canPassOn(), "surfaced boat entered core");
        Unit mirror = (Unit)EntityMapping.map(boat.classId()).get();
        mirror.readSync(Reads.get(new DataInputStream(new ByteArrayInputStream(launch.toByteArray()))));
        mirror.snapSync();
        check(mirror.collisionLayer() == PhysicsProcess.layerUnderwater && mirror.canPass(22, 30)
            && !mirror.canPass(25, 30), "launch snapshot lost its origin");
        sync(boat, mirror);
        check(mirror.collisionLayer() != PhysicsProcess.layerUnderwater && !mirror.canPass(22, 31),
            "launch permission persisted on mirror");
        System.out.println("[PASS] Submerged Cyano launch, exit, collision and sync on " + (deep ? "deep" : "shallow") + " water");
    }

    private static void coreLaunchSave() {
        reset();
        var tile = world.tile(22, 30);
        tile.setBlock(content.block(prefix + "core-marine"), own);
        UnitType cyano = type("cyano");
        // Simulate the previous one-slot UnitWaterMove layout at the core and in open water.
        for (int i = 0; i < 3; i++) {
            Unit boat = i == 0 ? cyano.create(own) : UnitWaterMove.create();
            boat.team(own);
            boat.setType(cyano);
            boat.resetController();
            boat.set(tile.build.x + (i == 2 ? 36f : 0f), tile.build.y);
            boat.spawnedByCore(true);
            boat.flag = 100 + i;
            boat.add();
        }
        var file = saveDirectory.child("marine-launch.msav");
        SaveIO.write(file);
        logic.reset();
        SaveIO.load(file);
        state.set(GameState.State.playing);
        for (int i = 0; i < 3; i++) {
            int flag = 100 + i;
            Unit boat = Groups.unit.find(u -> u.type == cyano && u.flag == flag);
            check(boat != null && boat.getClass() != UnitWaterMove.class && boat.canPassOn(),
                "save lost or trapped Cyano " + i);
            check((boat.collisionLayer() == PhysicsProcess.layerUnderwater) == (i != 2),
                "save restored incorrect launch state " + i);
        }
        System.out.println("[PASS] Cyano launch SaveIO and migration from the previous naval entity");
    }

    private static void surfacedWeapons() {
        reset();
        var diving = content.statusEffect(prefix + "diving");
        var support = type("cyano");
        check(!support.stances.contains(dive) && support.weapons.contains(w ->
            w instanceof RepairBeamWeapon beam && beam.targetBuildings && beam.repairSpeed > 0f), "support boat changed");
        for (UnitType hull : new UnitType[]{support, type("cyanonorm")}) {
            // The old whole-hull tint followed weapon warmup even without a dive order.
            check(!hull.parts.contains(p -> p instanceof RegionPart part && (hull.name + "-region").equals(part.name)
                && part.colorTo != null), "legacy firing tint on " + hull.name);
            check(!hull.weapons.contains(w -> w.shootStatus == diving), "weapon applies diving on " + hull.name);
        }

        Unit boat = type("cyanonorm").spawn(own, 160, 256);
        boat.rotation = 0f;
        boat.aim(224f, 256f);
        boat.controlWeapons(true, true);
        for (int i = 0; i < 60; i++) {
            ticks(boat, 1);
            for (var m : boat.mounts) m.weapon.update(boat, m);
            check(boat.getDuration(diving) == 0f && !boat.command().hasStance(dive) && boat.targetable(enemy),
                "surface launch triggered a dive at tick " + i);
        }
        check(Groups.bullet.contains(b -> b.owner == boat && b.type.underwater), "surface torpedo missing");
        System.out.println("[PASS] Surface torpedoes preserve visibility, no firing tint on either hull, repair beam retained");
    }

    private static void pilotAttackDive() {
        reset();
        var pilot = player(own);
        var previous = Vars.player;
        Vars.player = pilot;
        pilot.add();
        try {
            Unit boat = type("cyanonorm").spawn(own, 160, 256);
            pilot.unit(boat);
            boat.rotation = 0f;
            boat.aim(224f, 256f);
            boat.controlWeapons(true, false);
            boat.update();
            check(boat.targetable(enemy), "aiming without firing triggered a dive");

            boat.controlWeapons(true, true);
            for (int i = 0; i < 65; i++) {
                boat.update();
                check(!boat.targetable(enemy) && boat.collisionLayer() == PhysicsProcess.layerUnderwater,
                    "pilot surfaced while firing or reloading at tick " + i);
            }
            check(Groups.bullet.contains(b -> b.owner == boat && b.type.underwater)
                && boat.healthMultiplier == 5f && boat.speedMultiplier == .5f, "pilot dive or torpedo suppressed");
            var echo = content.statusEffect(prefix + "echoing");
            boat.apply(echo, 120f);
            boat.update();
            check(boat.targetable(enemy) && boat.collisionLayer() == PhysicsProcess.layerUnderwater
                && boat.healthMultiplier == 1f, "pilot attack bypassed sonar");
            boat.unapply(echo);
            boat.controlWeapons(true, false);
            boat.update();
            check(boat.collisionLayer() == PhysicsProcess.layerGround && boat.getDuration(content.statusEffect(prefix + "diving")) == 0f,
                "pilot stayed submerged after releasing fire");

            boat.controlWeapons(true, true);
            boat.tileOn().setFloor(Blocks.water.asFloor());
            boat.update();
            check(boat.targetable(enemy), "pilot dived in shallow water");
            boat.tileOn().setFloor(Blocks.deepwater.asFloor());
            boat.update();
            check(!boat.targetable(enemy), "pilot did not resume diving over deep water");
            pilot.clearUnit();
            ticks(boat, 1);
            check(boat.targetable(enemy) && !boat.command().hasStance(dive), "pilot's dive leaked into RTS control");
            System.out.println("[PASS] Pilot attack dive through reload, sonar, release, shallows and RTS handoff");
        } finally {
            pilot.remove();
            Vars.player = previous;
        }
    }

    // v160.8 applies the previous asynchronous step at the next begin().
    private static void physicsStep() {
        unitPhysics.begin();
        unitPhysics.begin();
    }

    private static void submarinePhysics() {
        reset();
        var previous = unitPhysics;
        var graphics = Core.graphics;
        Core.graphics = new MockGraphics(); // PerfCounter reads the current frame number.
        unitPhysics = new PhysicsProcess();
        try {
            var p = player(own);
            Unit boat = type("cyanonorm").spawn(own, 160, 256);
            Unit ship = UnitTypes.risso.spawn(enemy, 162, 256);
            check(boat.collisionLayer() == ship.collisionLayer(), "surfaced submarine layer");
            Call.setUnitStance(p, new int[]{boat.id}, dive, true);
            boat.update();
            check(boat.collisionLayer() == PhysicsProcess.layerUnderwater, "confirmed dive layer");
            for (int dx = -12; dx <= 12; dx++) {
                boat.set(162 + dx, 256);
                physicsStep();
                check(boat.within(162 + dx, 256, 0.01f) && ship.within(162, 256, 0.01f), "surface ship pushed at " + dx);
            }
            boat.set(160, 256);
            boat.apply(content.statusEffect(prefix + "echoing"), 120f);
            physicsStep();
            check(boat.targetable(enemy) && boat.dst(ship) == 2f, "sonar forced surface collision");
            Unit second = type("cyanonorm").spawn(own, 158, 256);
            Call.setUnitStance(p, new int[]{second.id}, dive, true);
            second.update();
            physicsStep();
            check(boat.dst(second) > 4f && ship.within(162, 256, 0.01f), "underwater hull separation");
            second.remove();
            physicsStep();
            Call.setUnitStance(p, new int[]{boat.id}, dive, false);
            boat.update();
            boat.set(160, 256);
            physicsStep();
            check(boat.dst(ship) > 4f, "surfacing must restore ship collisions");
            System.out.println("[PASS] Crossed under a ship, stayed submerged on sonar, separated on same layer and surfacing");
        } finally {
            unitPhysics = previous;
            Core.graphics = graphics;
        }
    }

    private static void submarine() {
        reset();
        Unit boat = construct();
        Unit escort = UnitTypes.risso.spawn(own, 190, 220);
        var p = player(own);
        Call.setUnitStance(player(enemy), new int[]{boat.id}, dive, true);
        check(!boat.command().hasStance(dive), "enemy order accepted");
        world.tile(20, 32).setFloor(Blocks.water.asFloor());
        Call.setUnitStance(p, new int[]{boat.id}, dive, true);
        check(!boat.command().hasStance(dive), "dive in shallows");
        world.tile(20, 32).setFloor(Blocks.deepwater.asFloor());
        boat.command().commandPosition(new arc.math.geom.Vec2(320, 256));
        for (int i = 0; i < 2; i++) Call.setUnitStance(p, new int[]{boat.id, escort.id}, dive, true);
        check(boat.command().targetPos != null && !escort.command().hasStance(dive), "mixed order or waypoint");
        boat.command().clearCommands();
        boat.vel.set(0.6f, 0);
        boat.update();
        boat.update();
        check(boat.x > 160 && !boat.targetable(enemy) && boat.hittable() && boat.inFogTo(enemy)
            && !boat.inFogTo(own) && !boat.isSyncHidden(enemy), "stealth and submerged movement");
        check(boat.speedMultiplier == 0.5f && boat.healthMultiplier == 5, "dive multipliers");
        Unit mirror = (Unit)EntityMapping.map(boat.classId()).get();
        sync(boat, mirror);
        check(!mirror.targetable(enemy) && mirror.command().hasStance(dive)
            && mirror.collisionLayer() == PhysicsProcess.layerUnderwater, "dive snapshot");
        var file = saveDirectory.child("diving.msav");
        SaveIO.write(file);
        logic.reset();
        SaveIO.load(file);
        state.set(GameState.State.playing);
        boat = Groups.unit.find(u -> u.type == type("cyanonorm"));
        check(boat != null && !boat.targetable(enemy) && boat.command().hasStance(dive)
            && boat.collisionLayer() == PhysicsProcess.layerUnderwater, "dive save");
        Unit target = type("wake").spawn(enemy, boat.x + 64f, boat.y);
        Groups.unit.updatePhysics();
        state.teams.updateTeamStats();
        check(Units.closestEnemy(enemy, boat.x, boat.y, 15f, u -> true) == null, "auto lock while submerged");
        boat.rotation = 0f;
        boat.aim(target);
        boat.controlWeapons(true, true);
        for (int i = 0; i < 60; i++) for (var m : boat.mounts) m.weapon.update(boat, m);
        Bullet shot = Groups.bullet.find(b -> b.type.underwater);
        check(shot != null && !boat.targetable(enemy), "underwater torpedo missing or broke stealth");
        float hp = target.health;
        shot.type.hitEntity(shot, target, hp);
        check(target.health < hp && shot.type.damage == 100f && !shot.type.collidesAir, "torpedo damage");
        for (var m : target.mounts) if (m.weapon.bullet.status == content.statusEffect(prefix + "echoing")) {
            m.weapon.update(target, m);
        }
        Bullet ping = Groups.bullet.find(b -> b.type.status == content.statusEffect(prefix + "echoing"));
        check(ping != null, "no automatic sonar with submerged target");
        ping.update();
        check(!ping.isAdded(), "sonar did not expire");
        check(boat.targetable(enemy) && !boat.inFogTo(enemy), "sonar did not expose");
        boat.update();
        check(boat.healthMultiplier == 1 && boat.speedMultiplier == 0.5f, "sonar damage and speed");
        sync(boat, mirror);
        check(mirror.targetable(enemy) && mirror.collisionLayer() == PhysicsProcess.layerUnderwater, "sonar not synchronized");
        boat.unapply(content.statusEffect(prefix + "echoing"));
        boat.update();
        check(!boat.targetable(enemy), "stealth did not recover");
        boat.set(192, 256);
        world.tile(24, 32).setFloor(Blocks.sandWater.asFloor());
        boat.update();
        check(boat.targetable(enemy) && !boat.command().hasStance(dive), "automatic surface");
        sync(boat, mirror);
        check(boat.collisionLayer() == PhysicsProcess.layerGround && mirror.collisionLayer() == boat.collisionLayer(),
            "shallow water must restore the surface layer on both peers");
        Net previous = net;
        try {
            net = new Net(null) { @Override public boolean client() { return true; } };
            mirror.command().setStance(dive);
            for (var ability : mirror.abilities) ability.update(mirror);
            check(!mirror.command().hasStance(dive) && mirror.targetable(enemy), "client changed authoritative state");
        } finally {
            net = previous;
        }
        boat.set(208, 256);
        Call.setUnitStance(p, new int[]{boat.id}, dive, true);
        boat.update();
        Call.setUnitStance(p, new int[]{boat.id}, dive, false);
        boat.update();
        check(boat.targetable(enemy), "manual surface");
        Call.setUnitStance(p, new int[]{boat.id}, dive, true);
        boat.update();
        boat.controller(new LogicAI());
        for (var ability : boat.abilities) ability.update(boat);
        check(boat.targetable(enemy), "logic takeover");
        System.out.println("[PASS] Retusa upgrade, authority, movement, torpedo, sonar, return, SaveIO and snapshots");
    }

    private static void flight() {
        reset();
        Unit plane = type("skim").spawn(own, 160, 256);
        check(plane.type.fogRadius == 0 && !plane.targetable(enemy) && plane.hittable() && plane.mounts.length == 1,
            "cruise, vision, physical collision or proxy");
        UnitTypes.dagger.spawn(enemy, 165, 264);
        UnitTypes.flare.spawn(own, 175, 264);
        Unit patrol = UnitTypes.flare.spawn(enemy, 320, 256);
        Groups.unit.updatePhysics();
        ticks(plane, 24);
        check(!plane.targetable(enemy), "false radar contact");
        patrol.set(240, 256);
        Groups.unit.updatePhysics();
        ticks(plane, 12);
        check(plane.targetable(enemy) && !plane.targetable(Team.green), "lost or leaked radar contact");
        Unit mirror = plane.type.create(own);
        sync(plane, mirror);
        check(mirror.targetable(enemy) && !mirror.targetable(Team.green), "aircraft exposure not synchronized");
        patrol.remove();
        Groups.unit.updatePhysics();
        ticks(plane, 31);
        check(!plane.targetable(enemy), "failed to recloak");
        var m = plane.mounts[0];
        plane.rotation = 0f;
        plane.vel.set(2f, 0f);
        plane.lastX = plane.x - 2f;
        plane.lastY = plane.y;
        plane.updateLastPosition();
        plane.aim(350, 256);
        plane.controlWeapons(true, true);
        m.weapon.update(plane, m);
        ticks(plane, 1);
        check(m.charging && plane.targetable(enemy) && plane.targetable(Team.green), "bomb approach not visible");
        for (int i = 0; i < 91; i++) {
            Time.update();
            ticks(plane, 1);
        }
        check(!m.charging && Groups.bullet.count(b -> b.type == m.weapon.bullet) == 1, "bomb release");
        check(plane.targetable(enemy) && !Groups.unit.contains(u -> u.type == type("skim-echo")), "proxy or early recloak");
        ticks(plane, 46);
        check(!plane.targetable(enemy), "post-bomb recovery");
        System.out.println("[PASS] No sight or proxy, patrol contacts, real bomb charge/release and recloak");
    }

    private static void radar() throws Exception {
        reset();
        Unit target = type("skim").spawn(own, 160, 256);
        UnitType[] types = {UnitTypes.flare, type("glint"), UnitTypes.zenith, UnitTypes.horizon};
        float[] powers = {2f, 1.5f, 1f, 0.5f};
        for (int i = 0; i < types.length; i++) {
            float range = 104f * (float)Math.sqrt(powers[i]);
            Unit detector = types[i].spawn(enemy, 160 + range + 0.5f, 256);
            Groups.unit.updatePhysics();
            ticks(target, 12);
            check(!target.targetable(enemy), "outside radar " + types[i]);
            detector.set(160 + range - 0.5f, 256);
            Groups.unit.updatePhysics();
            ticks(target, 12);
            check(target.targetable(enemy) && !target.targetable(Team.green), "inside radar " + types[i]);
            detector.remove();
            Groups.unit.updatePhysics();
            ticks(target, 31);
            check(!target.targetable(enemy), "contact expiry " + types[i]);
        }
        var stealth = target.type.getClass().getField("stealthStrength");
        stealth.setFloat(target.type, 2f);
        Unit standard = UnitTypes.zenith.spawn(enemy, 240, 256);
        Groups.unit.updatePhysics();
        ticks(target, 12);
        check(!target.targetable(enemy), "stronger cloak should beat standard radar at 10 tiles");
        stealth.setFloat(target.type, 1f);
        Unit scout = UnitTypes.flare.spawn(Team.get(239), 287, 256);
        Groups.unit.updatePhysics();
        ticks(target, 12);
        check(target.targetable(enemy) && target.targetable(scout.team), "two simultaneous observers");
        Unit mirror = target.type.create(own);
        sync(target, mirror);
        check(mirror.targetable(enemy) && mirror.targetable(scout.team) && !mirror.targetable(Team.green),
            "observer snapshot (unsigned high team ID)");
        standard.remove();
        scout.remove();
        var file = saveDirectory.child("radar.msav");
        SaveIO.write(file);
        logic.reset();
        SaveIO.load(file);
        state.set(GameState.State.playing);
        target = Groups.unit.find(u -> u.type == type("skim"));
        check(target.targetable(enemy) && target.targetable(Team.get(239)) && !target.targetable(Team.green),
            "radar contacts save");
        ticks(target, 32);
        check(!target.targetable(enemy) && !target.targetable(Team.get(239)), "stale contacts after load");
        sync(target, mirror);
        check(!mirror.targetable(enemy) && !mirror.targetable(Team.get(239)), "stale contacts on client");
        for (var block : new Block[]{Blocks.radar, content.block(prefix + "station-radar")}) {
            world.tile(50, 32).setBlock(block, enemy);
            var radar = (RadarBuild)world.build(50, 32);
            radar.efficiency = radar.smoothEfficiency = 1f;
            radar.progress = 0.1f;
            state.teams.updateTeamStats();
            ticks(target, 12);
            check(!target.targetable(enemy), "early radar " + block);
            radar.progress = 1f;
            ticks(target, 12);
            check(target.targetable(enemy) && !target.targetable(Team.green), "ground radar " + block);
            radar.efficiency = 0f;
            ticks(target, 31);
            check(!target.targetable(enemy), "radar without supplies");
            radar.efficiency = 1f;
            radar.enabled = false;
            ticks(target, 12);
            check(!target.targetable(enemy), "disabled radar");
            radar.enabled = true;
            radar.changeTeam(Team.green);
            state.teams.updateTeamStats();
            ticks(target, 12);
            check(!target.targetable(enemy) && target.targetable(Team.green), "captured radar");
            radar.tile.setAir();
            ticks(target, 31);
            check(!target.targetable(Team.green), "removed radar");
        }
        System.out.println("[PASS] 4 radar tiers, cloak strength, multiple observers, sync, save, both ground radars and capture");
    }

    private static void ticks(Unit unit, int n) {
        for (int i = 0; i < n; i++) for (var a : unit.abilities) a.update(unit);
    }
}
