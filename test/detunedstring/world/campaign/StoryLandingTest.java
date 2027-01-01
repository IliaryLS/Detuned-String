package detunedstring.world.campaign;

import arc.struct.ObjectIntMap;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.Time;
import detunedstring.HeadlessTestEnv;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.game.Schematic;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.ItemSeq;
import mindustry.type.Sector;

import java.util.List;

import static detunedstring.world.campaign.FleetVoyageTest.*;
import static mindustry.Vars.*;

final class StoryLandingTest {
    private static final Team own = Team.sharded;
    private static Sector ebb, shoal, city;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void run() throws Exception {
        saveDirectory = saveDirectory.child("story");
        saveDirectory.mkdirs();
        SeaRaids.setEnabled(false);
        for (Sector s : home.planet.sectors) {
            s.save = null;
            s.info.wasCaptured = false;
        }
        ebb = home.planet.sectors.get(15);
        shoal = home.planet.sectors.get(2);
        city = home.planet.sectors.get(63);
        shoal.preset.clearUnlock();
        city.preset.clearUnlock();
        worldAtHome();
        home.preset.unlock();
        ebb.preset.unlock();
        home.info.hasCore = true;
        state.rules.waves = false;
        state.rules.attackMode = true;
        save(home);
        check(!StoryLanding.canLead(ebb) && !StoryLanding.canLead(home), "early expedition skipped accelerator");
        state.rules.attackMode = false;
        home.info.wasCaptured = true;
        save(home);
        var wake = content.unit("detuned-string-wake").spawn(own, 400, 400);
        wake.health = 175.5f;
        var second = content.unit("detuned-string-flux").spawn(own, 445, 420);
        dispatch(home, ebb, List.of(wake, second));
        check(reload(home).canEnter(ebb) && ships() == 0, "departure not durable");
        var data = first(ebb);
        check(data.receipts.size() == 1 && ships() == 2 && own.cores().isEmpty() && data.encounter.surviving(),
            "missing fleet or starter core");
        Unit lead = hull("wake");
        int id = lead.id;
        float x = lead.x, y = lead.y;
        check(x > world.unitWidth() * .8f && lead.health == 175.5f && !ebb.isCaptured(), "east landing");
        data.update();
        StoryMission.update();
        check(!state.rules.tags.containsKey(StoryMission.cleared) && !StoryLanding.prerequisite(shoal), "no experiment");
        save(ebb);
        check(reload(home).orders.isEmpty() && ships() == 0, "claimed ships also at source");
        save(home);
        data = reload(ebb);
        data.receive();
        check(ships() == 2 && data.encounter.surviving() && data.receipts.size() == 1, "landing roster not bound");
        check(!state.rules.canGameOver && !ebb.hasBase() && !ebb.isCaptured(), "fake base");
        check(state.rules.unitCap == 1, "unexpected free capacity " + state.rules.unitCap);
        pay();
        save(ebb);
        data = reload(ebb);
        check(!ebb.isCaptured() && !StoryLanding.prerequisite(shoal) && ships() == 2
            && !StoryLanding.canLaunch(), "early launch skipped experiment");
        own.core().tile.remove();
        save(ebb); // No intervening game tick after the last core is removed.
        data = reload(ebb);
        data.update();
        check(ships() == 2 && data.encounter.surviving() && !state.gameOver
            && mindustry.entities.Units.getCap(own) >= 1, "capacity lost between landing and core destruction");
        compare();
        check(state.rules.tags.containsKey(StoryMission.cleared) && !ebb.info.wasCaptured
            && !StoryLanding.prerequisite(shoal) && !state.gameOver, "no-core completion granted occupation");
        save(ebb);
        for (int i = 0; i < 2; i++) {
            data = reload(ebb);
            data.update();
            StoryMission.update();
            check(ships() == 2 && hull("wake").id == id && hull("wake").health == 175.5f
                && hull("wake").x == x && hull("wake").y == y && StoryLanding.canLaunch()
                && state.rules.tags.containsKey(StoryMission.cleared) && !ebb.isCaptured(), "waiting state reset");
            save(ebb);
        }
        System.out.println("[PASS] Two-ship story landing, controlled experiment, repeated no-core waiting saves");
        pay();
        save(ebb);
        data = reload(ebb);
        data.update();
        check(ships() == 2 && hull("wake").id == id && hull("wake").x == x && hull("wake").y == y
            && hull("wake").health == 175.5f && own.cores().size == 1 && ebb.isCaptured()
            && own.core().items.get(Items.lead) == 25, "launch reset battlefield");
        own.core().tile.remove();
        data.update();
        check(!state.gameOver && StoryLanding.canLaunch(), "last core killed the fleet");
        save(ebb);
        data = reload(ebb);
        check(data.encounter.surviving() && ships() == 2 && StoryLanding.canLaunch(), "survivors after last core");
        pay();
        check(StoryLanding.prerequisite(shoal) && shoal.preset.unlocked(), "shoal not released");
        save(ebb);
        check(reload(home).orders.isEmpty() && ships() == 0, "resurrected dispatch");
        System.out.println("[PASS] Paid launch, reload, last core lost, paid re-launch and one copy per ship");
        dualGoal();
        cityMission();
    }

    private static void dispatch(Sector source, Sector target, List<Unit> units) {
        var data = FleetVoyages.current();
        var queue = data.plans.available(units);
        check(queue.size() == units.size(), "ocean hulls unavailable " + units);
        var plan = data.plans.plan(null, queue, target);
        check(plan != null, "no landing plan from " + source + " to " + target);
        var v = data.dispatch(plan);
        check(v != null && v.stop() == target, "story route");
        for (var unit : units) unit.set(v.exit.wx(), v.exit.wy());
        data.update();
        check(v.crossed.size() == units.size() && !v.assembling(), "did not leave world");
        save(source);
        universe.setSeconds(universe.secondsf() + 31);
    }

    private static FleetVoyages first(Sector target) {
        logic.reset();
        player.team(own);
        StoryLanding.generate(target);
        logic.play();
        var data = FleetVoyages.current();
        data.receive();
        return data;
    }

    private static Unit hull(String type) {
        return Groups.unit.find(u -> u.type == content.unit("detuned-string-" + type) && u.team == own);
    }

    private static void tickProcessor(int x, int y) {
        state.tick++;
        var local = player;
        player = null; // headless GlobalVars has no client music service
        try {
            logicVars.update();
        } finally {
            player = local;
        }
        world.build(x, y).update();
    }

    private static void compare() {
        Time.delta = 1f;
        check(EbbMission.active() && !state.rules.limitMapArea, "laboratory closed the landing edge");
        var lab = EbbExperiment.assimilation;
        var pilot = mindustry.gen.Player.create();
        pilot.team(own);
        check(pilot.dead() && !EbbExperiment.wither.canOperate(pilot), "remote practice permission");
        // The headless fixture binds the fleet roster to this classloader. Dispatch
        // here too. The desktop test exercises the switch through the native UI.
        check(lab.canOperate(pilot), "no RTS permission for the surviving fleet");
        lab.configure(new mindustry.game.EventType.ConfigEvent(world.build(lab.x, EbbExperiment.y), pilot, true));
        check(lab.running(), "fleet could not start F1");
        state.tick += lab.duration - 1;
        lab.tick();
        check(!state.rules.tags.containsKey(StoryMission.cleared), "premature F1");
        state.tick++;
        lab.tick();
        check(lab.retained() && !EbbMission.open() && !shoal.preset.unlocked(), "no-core fleet bypassed occupation");
    }

    private static void pay() {
        var drop = new Schematic(Seq.with(new Schematic.Stile(Blocks.coreShard, 1, 1, null, (byte)0)), new StringMap(), 3, 3);
        var cargo = new ItemSeq();
        cargo.add(Items.lead, 25);
        home.info.bestCoreType = Blocks.coreShard;
        home.info.storageCapacity = 4000;
        home.info.items.clear();
        check(!StoryLanding.launch(home, drop, cargo), "free launch");
        home.info.items.add(drop.requirements());
        home.info.items.add(cargo);
        world.tile(247, 91).setBlock(Blocks.copperWall, own);
        check(!StoryLanding.launch(home, drop, cargo) && home.info.items.get(Items.lead) >= 25, "blocked launch paid");
        world.tile(247, 91).remove();
        check(StoryLanding.launch(home, drop, cargo), "launch failed");
        check(!StoryLanding.launch(home, drop, cargo) && home.info.items.total == 0
            && own.cores().size == 1 && own.core().tileX() == 248 && own.core().tileY() == 92, "duplicate or free core");
    }

    private static void dualGoal() {
        logic.reset();
        HeadlessTestEnv.resetWorld(16, 16);
        world.loadSector(shoal);
        player.team(own);
        logic.play();
        check(!StoryLanding.coastal(shoal) && !StoryLanding.canLead(shoal) && Team.crux.cores().size == 17,
            "changed inland sector");
        for (var adjacent : shoal.near()) check(SeaExit.find(shoal, adjacent) == null, "dug a new sea route");
        StoryLanding.guard();
        StoryMission.update();
        check(!shoal.isCaptured() && !StoryLanding.prerequisite(city), "enemy cores ignored");
        var tile = world.tile(230, 230);
        tile.setOverlay(content.block("detuned-string-ore-doralia"));
        tile.setBlock(content.block("detuned-string-activated-doralia"), Team.green);
        save(shoal);
        reload(shoal);
        check(!state.rules.attackMode && state.rules.winWave == 0, "native mission was reset on reload");
        for (var core : Team.crux.cores().copy()) core.tile.remove();
        StoryMission.update();
        check(!shoal.info.wasCaptured && StoryMission.activeSources() && !StoryLanding.prerequisite(city),
            "enemy cores alone unlocked city");
        world.tile(230, 230).remove();
        StoryMission.update();
        check(shoal.isCaptured() && StoryLanding.prerequisite(city) && city.preset.unlocked(), "ordinary ore blocked city");
        save(shoal);
        System.out.println("[PASS] Inland Shoal, 17 enemy cores plus active assimilation sources and inert ore");
    }

    @SuppressWarnings("unchecked")
    private static ObjectIntMap<Item> cargo(Unit unit) throws Exception {
        return (ObjectIntMap<Item>)unit.getClass().getField("carriedItems").get(unit);
    }

    private static void cityMission() throws Exception {
        reload(ebb);
        var marine = content.unit("detuned-string-breeze").spawn(own, 480f, 480f);
        cargo(marine).put(Items.lead, 631);
        dispatch(ebb, city, List.of(marine));
        var data = first(city);
        check(ships() == 1 && cargo(hull("breeze")).get(Items.lead, 0) == 631, "marine cargo");
        for (int i = 0; i < 150; i++) {
            tickProcessor(9, 5);
        }
        check(own.cores().isEmpty() && state.rules.waves && !state.rules.limitMapArea, "city prologue regenerated core");
        state.wave = 90;
        StoryMission.update();
        check(!city.info.wasCaptured, "wave 90 not sent yet");
        UnitTypes.dagger.spawn(Team.crux, 100f, 100f);
        state.wave++;
        StoryMission.update();
        check(!city.info.wasCaptured, "last wave alive");
        save(city);
        data = reload(city);
        check(data.encounter.surviving() && ships() == 1 && cargo(hull("breeze")).get(Items.lead, 0) == 631,
            "marine lost during reload");
        for (var unit : Groups.unit.copy()) if (unit.team == Team.crux) unit.remove();
        data.update();
        StoryMission.update();
        check(city.isCaptured() && own.cores().isEmpty() && !state.rules.disableWorldProcessors
            && state.rules.objectiveFlags.contains("ec_win"), "marine occupation");
        save(city);
        data = reload(city);
        check(city.isCaptured() && !city.hasBase() && !state.rules.waves && !state.rules.disableWorldProcessors,
            "occupation lost on reload");
        hull("breeze").remove();
        UnitTypes.flare.spawn(own, 88f, 88f);
        data.update();
        check(state.gameOver, "temporary aircraft prevented defeat");
        save(city);
        System.out.println("[PASS] City final wave, marine MCV cargo and occupation, post-war relics and last hull defeat");
        // The original sender still has its unacknowledged MCV offer. Reinforce from a
        // different sea, replacing the lost map before that sender ever sees a receipt.
        var west = city.planet.sectors.get(36);
        logic.reset();
        player.team(own);
        FleetSea.generate(west);
        logic.play();
        var westData = FleetVoyages.current();
        westData.encounter.phase = SeaEncounter.Phase.passage;
        state.rules.tags.put(SeaEncounter.tag, "passage");
        var fresh = content.unit("detuned-string-wake").spawn(own, 800f, 800f);
        dispatch(west, city, List.of(fresh));
        check(reload(west).canEnter(city), "lost city unavailable");
        var retry = first(city);
        check(ships() == 1 && hull("breeze") == null && retry.receipts.size() == 2
            && !state.rules.tags.containsKey(StoryMission.cleared), "resurrected MCV after defeat");
        save(city);
        check(reload(ebb).orders.isEmpty() && hull("breeze") == null, "stale offer after new landing");
        save(ebb);
        var replacement = content.unit("detuned-string-breeze").spawn(own, 400f, 550f);
        dispatch(ebb, city, List.of(replacement));
        var held = reload(city);
        state.wave = 91;
        StoryMission.update();
        check(state.rules.tags.containsKey(StoryMission.cleared) && !city.isCaptured()
            && !state.rules.tags.containsKey(StoryMission.occupied)
            && !state.rules.waves, "city did not wait for reinforcements");
        save(city);
        held = reload(city);
        held.receive();
        held.update();
        StoryMission.update();
        check(ships() == 2 && hull("breeze") != null && held.receipts.size() == 3
            && city.isCaptured() && state.rules.tags.containsKey(StoryMission.occupied), "late MCV did not occupy");
        save(city);
        reload(city).update();
        check(ships() == 2 && hull("wake") != null && hull("breeze") != null,
            "reinforcement save has " + ships() + " ships, cap " + state.rules.unitCap);
        check(reload(west).orders.isEmpty(), "sea arrival still in transit");
        check(reload(ebb).orders.isEmpty(), "MCV still in transit");
        System.out.println("[PASS] Retry from sea before original sender reload, late MCV after wave 90 and three receipts");
    }
}
