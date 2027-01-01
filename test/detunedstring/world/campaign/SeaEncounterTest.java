package detunedstring.world.campaign;

import arc.files.Fi;
import arc.util.Time;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.type.Sector;

import java.util.List;

import static detunedstring.world.campaign.FleetVoyageTest.*;
import static detunedstring.world.campaign.SeaEncounter.Phase.*;
import static mindustry.Vars.*;

/** Actual sector files and live units. Only world ticks and combat casualties are scripted. */
final class SeaEncounterTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void ticks(FleetVoyages data, int count) {
        Time.delta = 1f;
        for (int i = 0; i < count; i++) data.update();
    }

    private static int enemies() {
        return Groups.unit.count(u -> u.team == Team.crux);
    }

    private static Unit foe() {
        return Groups.unit.find(u -> u.team == Team.crux);
    }

    private static void sinkEnemies() {
        while (foe() != null) foe().remove();
    }

    private static Unit wake() {
        return Groups.unit.find(u -> u.type == content.unit("detuned-string-wake") && u.team == Team.sharded);
    }

    private static Voyage dispatch(FleetVoyages homeData, Sector target, int number) {
        var group = new java.util.ArrayList<Unit>();
        for (int i = 0; i < number; i++) {
            group.add(content.unit("detuned-string-wake").spawn(Team.sharded, 432f + 20f * i, 408f));
        }
        var plan = homeData.plans.plan(null, homeData.plans.available(group), target);
        var voyage = homeData.dispatch(plan);
        check(voyage != null, "dispatch failed");
        for (Unit u : group) u.set(voyage.exit.wx(), voyage.exit.wy());
        homeData.update();
        check(!voyage.assembling(), "still assembling");
        save(home);
        universe.setSeconds(universe.secondsf() + voyage.remaining() + 1);
        return voyage;
    }

    private static FleetVoyages reinforce(int count) {
        save(sea);
        var atHome = reload(home);
        check(atHome.voyages().isEmpty(), "duplicate at home");
        dispatch(atHome, sea, count);
        var data = reload(sea);
        data.receive();
        return data;
    }

    static void run() {
        saveDirectory = saveDirectory.child("encounters");
        saveDirectory.mkdirs();
        home.save = sea.save = null;
        worldAtHome();
        dispatch(FleetVoyages.current(), sea, 2);
        logic.reset();
        player.team(Team.sharded);
        FleetSea.generate(sea);
        state.set(GameState.State.playing);
        var data = FleetVoyages.current();
        check(data.encounter.phase == waiting && enemies() == 0, "ambush before landing");
        data.receive();
        check(ships() == 2 && data.encounter.phase == fighting && !sea.hasBase() && !sea.isCaptured(), "no-core landing");
        ticks(data, SeaEncounter.firstDelay - 1);
        check(enemies() == 0 && data.encounter.remaining == 1 && !FleetSea.cleared(sea), "pre-wave timing");
        save(sea);
        universe.setSeconds(universe.secondsf() + 300);
        data = reload(sea);
        state.set(GameState.State.paused);
        ticks(data, 600);
        check(data.encounter.remaining == 1 && enemies() == 0, "paused or away time advanced countdown");
        state.set(GameState.State.playing);
        ticks(data, 1);
        check(enemies() == 1 && data.encounter.launched == 1, "first wave");
        int first = foe().id;
        var rules = sea.planet.campaignRules;
        rules.rtsAI = true;
        rules.apply(sea.planet, state.rules);
        ticks(data, 1);
        check(foe().id == first && foe().controller().getClass().getName().endsWith("$AmbushAI"),
            "RTS rule displaced the active ambush");
        rules.rtsAI = false;
        rules.apply(sea.planet, state.rules);
        ticks(data, 1);
        foe().health = 91.75f;
        float x = foe().x, y = foe().y;
        for (int i = 0; i < 3; i++) {
            save(sea);
            data = reload(sea);
            check(ships() == 2 && enemies() == 1 && foe().id == first && foe().health == 91.75f
                && foe().x == x && foe().y == y && foe().controller().getClass().getName().endsWith("$AmbushAI"),
                "recreated enemy, changed hull or lost AI at load " + i);
        }
        sinkEnemies();
        ticks(data, 31);
        check(!FleetSea.cleared(sea) && data.encounter.phase == fighting, "victory in wave gap");
        float remaining = data.encounter.remaining;
        data = reinforce(1);
        check(ships() == 3 && data.encounter.launched == 1 && data.encounter.remaining == remaining
            && data.receipts.size() == 2 && enemies() == 0, "reinforcement restarted battle");
        ticks(data, (int)remaining);
        check(enemies() == 2 && data.encounter.launched == 2, "second wave");
        foe().remove();
        int survivor = foe().id;
        save(sea);
        data = reload(sea);
        check(enemies() == 1 && foe().id == survivor && ships() == 3, "dead raider respawned");
        ticks(data, SeaEncounter.interval);
        check(enemies() == 3 && data.encounter.launched == 3, "last wave skipped a previous survivor");
        ticks(data, SeaEncounter.interval * 2);
        check(enemies() == 3 && !FleetSea.cleared(sea), "endless spawns or timed victory");
        System.out.println("[PASS] Save/load one tick before a wave, during combat, between waves and with reinforcements");

        // Losing every dispatched ship on the last tick cannot award passage. Even a
        // same-type hull without an arrival receipt must not count.
        while (wake() != null) wake().remove();
        sinkEnemies();
        content.unit("detuned-string-frontier-saiun").spawn(Team.sharded, 800f, 800f);
        UnitTypes.alpha.spawn(Team.sharded, 820f, 800f).spawnedByCore = true;
        content.unit("detuned-string-wake").spawn(Team.sharded, 860f, 800f);
        data.update();
        check(data.encounter.phase == lost && !FleetSea.cleared(sea), "last kill draw or support counted");
        save(sea);
        data = reload(sea);
        ticks(data, SeaEncounter.interval * 2);
        check(enemies() == 0 && data.encounter.phase == lost && !FleetSea.cleared(sea), "loss reset on load");
        while (!Groups.unit.isEmpty()) Groups.unit.index(0).remove();
        data = reinforce(1);
        check(ships() == 1 && data.encounter.launched == 0 && data.encounter.remaining == SeaEncounter.firstDelay,
            "new attempt requires a fresh, finite ambush");
        ticks(data, SeaEncounter.firstDelay);
        check(enemies() == 1, "retry doubled old wave");
        wake().remove();
        data.update();
        check(data.encounter.phase == lost && enemies() == 0, "surviving ambushers leaked to next attempt");
        System.out.println("[PASS] Same-tick draw, aircraft, core unit, non-dispatched hull, defeat and clean retry");

        data = reinforce(1);
        Unit last = wake();
        last.health = 127.25f;
        last.set(829f, 812f);
        int id = last.id;
        data.plans.disband(data.plans.fleets().get(0));
        check(data.plans.fleets().isEmpty(), "disband setup");
        ticks(data, SeaEncounter.firstDelay + 2 * SeaEncounter.interval);
        check(enemies() == 5, "wrong finite wave composition");
        sinkEnemies();
        var stray = UnitTypes.risso.spawn(Team.green, 950f, 930f);
        ticks(data, 5);
        check(!FleetSea.cleared(sea), "ignored hostile from a different team");
        stray.remove();
        // Serialize after the last casualty but before the encounter resolves.
        save(sea);
        data = reload(sea);
        check(data.encounter.phase == fighting && data.encounter.launched == 3 && enemies() == 0, "last-wave reload");
        // A final salvo can still be in flight when the last enemy is sunk.
        var gun = UnitTypes.minke.weapons.peek().bullet;
        var friendly = gun.create(wake(), Team.sharded, 400f, 400f, 0f);
        for (int i = 0; i < 3; i++) gun.create(null, Team.crux, wake().x, wake().y, 0f);
        data.update();
        check(FleetSea.cleared(sea) && !sea.hasBase() && !sea.isCaptured() && !state.gameOver, "failed to secure passage");
        check(!Groups.bullet.contains(b -> b.team == Team.crux) && friendly.isAdded() && wake().health == 127.25f,
            "last salvo outlived the encounter or damaged a stationed ship");
        friendly.absorb();
        var onward = home.planet.sectors.get(86);
        check(data.plans.chart().route(onward).size() == 2, "onward travel blocked after victory");
        for (int i = 0; i < 3; i++) {
            save(sea);
            data = reload(sea);
            ticks(data, 3 * SeaEncounter.interval);
            check(enemies() == 0 && ships() == 1 && wake().id == id && wake().health == 127.25f
                && wake().x == 829f && wake().y == 812f && FleetSea.cleared(sea), "stationed survivor lost or healed");
        }
        data = reinforce(1);
        ticks(data, 3 * SeaEncounter.interval);
        check(data.encounter.phase == passage && ships() == 2 && enemies() == 0, "second visit repeated ambush");
        save(sea);
        data = reload(home);
        var chart = data.plans.chart();
        check(chart.kind(sea) == SeaChart.Kind.passage && chart.firstStop(chart.route(onward)) == onward, "passage not shared");
        var through = dispatch(data, onward, 1);
        check(through.path.equals(List.of(home, sea, onward)) && through.approach() == sea, "did not sail through");
        System.out.println("[PASS] Permanent passage, independent roster, damage, position, repeat visit and 41 -> 40 -> 86");

        // A real stage-two desktop snapshot contains five ships and a receipt, but no wave cursor.
        saveDirectory = saveDirectory.child("migration");
        saveDirectory.mkdirs();
        home.save = sea.save = null;
        SaveIO.load(new Fi("test/fixtures/sea-before-19-stage3.msav"));
        player.team(Team.sharded);
        state.set(GameState.State.playing);
        FleetSea.rules();
        data = FleetVoyages.current();
        check(state.getSector() == sea && ships() == 5 && enemies() == 0 && data.encounter.phase == fighting,
            "stage-two fleet migration");
        ticks(data, SeaEncounter.firstDelay);
        save(sea);
        data = reload(sea);
        check(ships() == 5 && enemies() == 1 && data.encounter.launched == 1, "migration repeated");
        System.out.println("[PASS] Previous fleet-sea save migrated once with all five ships");
        partialRetreat();
    }

    private static void partialRetreat() {
        saveDirectory = saveDirectory.child("retreat");
        saveDirectory.mkdirs();
        home.save = sea.save = null;
        worldAtHome();
        dispatch(FleetVoyages.current(), sea, 5);
        logic.reset();
        player.team(Team.sharded);
        FleetSea.generate(sea);
        state.set(GameState.State.playing);
        var data = FleetVoyages.current();
        data.receive();
        ticks(data, SeaEncounter.firstDelay);
        int enemy = foe().id;
        var fleet = data.plans.fleets().get(0);
        var order = data.dispatch(data.plans.plan(fleet, fleet.members(), home));
        for (int i = 0; i < 4; i++) order.waiting.get(i).unit().set(order.exit.wx(), order.exit.wy());
        Unit last = order.waiting.get(4).unit();
        last.set(840f, 840f);
        last.health = 119.5f;
        int id = last.id;
        data.update();
        save(sea);
        data = reload(sea);
        order = data.orders.get(0);
        check(order.crossed.size() == 4 && order.waiting.size() == 1 && ships() == 1 && wake().id == id
            && data.encounter.phase == fighting && data.departEarly(order), "partial retreat after load");
        player.unit(wake());
        data.update();
        check(wake().isPlayer() && data.encounter.phase == fighting, "piloted ship did not count");
        save(sea);
        player.clearUnit();
        data = reload(sea);
        data.update();
        check(data.encounter.phase == fighting && ships() == 1 && wake().id == id && wake().health == 119.5f
            && enemies() == 1 && foe().id == enemy && data.orders.get(0).crossed.size() == 4, "piloted save lost units");
        wake().remove();
        data.update();
        check(data.encounter.phase == lost && !FleetSea.cleared(sea), "retreating ships counted as present");
        save(sea);
        universe.setSeconds(universe.secondsf() + Voyage.secondsPerLeg + 1);
        data = reload(home);
        data.receive();
        check(ships() == 4 && data.voyages().isEmpty(), "lost or cloned retreating ships");
        save(home);
        data = reload(sea);
        check(ships() == 0 && enemies() == 0 && data.voyages().isEmpty() && data.encounter.phase == lost,
            "defeated sea reclaimed the departed ships");
        System.out.println("[PASS] Mid-wave 4/5 retreat, piloted last ship, defeat and four ships home exactly once");
    }
}
