package detunedstring.world.campaign;

import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.type.Sector;

import java.util.ArrayList;
import java.util.List;

import static detunedstring.world.campaign.FleetVoyageTest.*;
import static detunedstring.world.campaign.SeaEncounter.Phase.*;
import static mindustry.Vars.*;

/** Three independent sector files, two real approaches and two sources using fleet number one. */
final class FleetRetreatTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static FleetVoyages water(Sector at) {
        logic.reset();
        player.team(Team.sharded);
        FleetSea.generate(at);
        state.set(GameState.State.playing);
        return FleetVoyages.current();
    }

    private static Voyage send(FleetVoyages data, int first, int count) {
        var units = new ArrayList<Unit>();
        for (int i = 0; i < count; i++) {
            Unit unit = content.unit("detuned-string-wake").spawn(Team.sharded, 480f + i * 30f, 432f);
            unit.health = first + i;
            unit.addItem(Items.copper, i + 1);
            units.add(unit);
        }
        var order = data.dispatch(data.plans.plan(null, data.plans.available(units), sea));
        check(order != null && order.path.size() == 2, "missing reinforcement path");
        for (Unit unit : units) unit.set(order.exit.wx(), order.exit.wy());
        data.update();
        check(!order.assembling() && order.crossed.size() == count, "failed to sail");
        save(data.plans.origin);
        return order;
    }

    private static void advance() {
        universe.setSeconds(universe.secondsf() + Voyage.secondsPerLeg + 1);
    }

    private static FleetPlans.Fleet from(FleetVoyages data, Sector at) {
        return data.plans.fleets().stream().filter(f -> f.via() == at).findFirst().orElseThrow();
    }

    private static void verifyArrival(Sector at, List<Integer> hp) {
        for (int i = 0; i < 3; i++) {
            var data = reload(at);
            data.update();
            List<Integer> actual = new ArrayList<>();
            for (var unit : Groups.unit) if (FleetPlans.oceanGoing(unit.type)) {
                actual.add((int)unit.health);
                check(unit.stack.item == Items.copper && unit.stack.amount == (int)unit.health % 100, "wrong cargo");
            }
            actual.sort(null);
            check(actual.equals(hp) && data.voyages().isEmpty() && from(data, sea).members().size() == hp.size(),
                "wrong return manifest at " + at.id + " " + actual);
            save(at);
        }
    }

    static void run() {
        Time.delta = 1;
        saveDirectory = saveDirectory.child("two-approaches");
        saveDirectory.mkdirs();
        Sector other = home.planet.sectors.get(86);
        home.save = sea.save = other.save = null;
        worldAtHome();
        var departure = send(FleetVoyages.current(), 101, 3);
        advance();
        var data = water(sea);
        data.receive();
        for (int i = 0; i < SeaEncounter.firstDelay + 5; i++) data.update();
        int raider = Groups.unit.find(u -> u.team == Team.crux).id;
        float delay = data.encounter.remaining;
        save(sea);

        // Reinforce from a previously cleared sea. Its #1 must not merge into the first fleet.
        var water = water(other);
        water.encounter.phase = passage;
        state.rules.tags.put(SeaEncounter.tag, passage.name());
        var reinforcement = send(water, 201, 2);
        advance();
        data = reload(sea);
        data.receive();
        var a = from(data, home);
        var b = from(data, other);
        var west = SeaExit.find(sea, home);
        var east = SeaExit.find(sea, other);
        check(departure.number == reinforcement.number && a.number() != b.number() && west.side() != east.side(),
            "fleet number collision or identical exits");
        check(data.encounter.launched == 1 && data.encounter.remaining == delay && data.receipts.size() == 2
            && Groups.unit.getByID(raider) != null, "arrival restarted ambush");
        for (var ship : a.members()) check(ship.unit().within(west.wx(), west.wy(), 80f), "first approach");
        for (var ship : b.members()) check(ship.unit().within(east.wx(), east.wy(), 80f), "second approach");
        check(data.plans.plan(a, a.members(), other) == null && data.plans.plan(b, b.members(), home) == null,
            "crossed retreat routes");
        check(data.retreatVia(List.of(a.members().get(0), b.members().get(0))) == null, "merged incompatible approaches");
        var canceled = data.retreat(a, a.members());
        data.recall(canceled);
        check(data.orders.isEmpty() && from(data, home).number() == a.number()
            && from(data, home).members().size() == 3, "cancel lost the original formation");
        data.plans.disband(b);
        save(sea);
        data = reload(sea);
        var free = data.plans.available(Groups.unit);
        check(free.size() == 2 && data.retreatVia(free) == other, "disband lost second approach");
        a = from(data, home);
        var first = data.retreat(a, a.members());
        var second = data.retreat(null, free);
        check(first != null && second != null && first.exit.equals(west) && second.exit.equals(east), "wrong retreat");
        for (var ship : first.waiting) ship.unit().set(east.wx(), east.wy());
        for (var ship : second.waiting) ship.unit().set(west.wx(), west.wy());
        data.update();
        check(ships() == 5 && first.crossed.isEmpty() && second.crossed.isEmpty(), "wrong side credited");
        for (var ship : first.waiting) {
            if (ship.unit().health == 103f) ship.unit().set(850f, 850f);
            else ship.unit().set(west.wx(), west.wy());
        }
        for (var ship : second.waiting) ship.unit().set(east.wx(), east.wy());
        data.update();
        check(first.assembling() && !second.assembling() && data.evacuated() == 4 && data.inBattle() == 1,
            "two exits did not account for five ships");
        check(!data.canRecall(first) && !data.canRecall(second), "retreat could be reversed after crossing");
        for (int i = 0; i < 3; i++) {
            save(sea);
            data = reload(sea);
            data.update();
            check(data.fighting() && data.evacuated() == 4 && data.inBattle() == 1 && data.orders.size() == 2
                && data.orders.get(0).id.equals(first.id) && data.orders.get(1).id.equals(second.id)
                && data.retreatVia(data.orders.get(0).waiting()) == home && Groups.unit.getByID(raider) != null,
                "partial retreat changed on reload " + i);
        }
        System.out.println("[PASS] Two directions, same fleet number, disband, wrong exit and repeated 4/5 retreat loads");

        // A third reinforcement is on its way when the sector is abandoned.
        save(sea);
        var pending = send(reload(home), 301, 1);
        data = reload(sea);
        check(data.voyages().size() == 3 && !data.declined.contains(pending.id), "incoming fleet not pending");
        long due = data.orders.get(1).due;
        player.unit(data.orders.get(0).waiting.get(0).unit());
        UnitTypes.alpha.spawn(Team.sharded, 720f, 760f).spawnedByCore = true;
        state.set(GameState.State.paused);
        check(data.abandon() && !data.abandon(), "abandonment was not one-shot");
        check(data.encounter.phase == abandoned && !FleetSea.cleared(sea) && Groups.unit.isEmpty()
            && data.evacuated() == 4 && data.orders.get(1).due == due && data.declined.contains(pending.id)
            && data.orders.stream().noneMatch(Voyage::assembling), "wrong abandonment settlement");
        save(sea);
        advance();
        data = reload(sea);
        data.update();
        check(data.encounter.phase == abandoned && data.receipts.size() == 2 && Groups.unit.isEmpty()
            && data.evacuated() == 4 && !data.abandon(), "old reinforcement restarted abandoned encounter");

        // Receive one side first. Reload the other side repeatedly, including before committing the receipt.
        verifyArrival(other, List.of(201, 202));
        data = reload(sea);
        check(data.orders.size() == 1 && data.evacuated() == 2, "wrong receipt retired");
        save(sea);
        for (int i = 0; i < 2; i++) {
            data = reload(home);
            data.update();
            check(ships() == 2 && data.orders.size() == 1 && data.orders.get(0).returning()
                && data.orders.get(0).id.equals(pending.id), "pending reinforcement duplicated or consumed");
        }
        save(home);
        advance();
        data = reload(home);
        data.update();
        check(ships() == 3 && data.orders.isEmpty() && Groups.unit.contains(u -> u.health == 301f)
            && Groups.unit.contains(u -> u.health == 101f) && Groups.unit.contains(u -> u.health == 102f),
            "withdrawal or unlanded reinforcement lost");
        save(home);
        data = reload(sea);
        data.update();
        check(data.voyages().isEmpty() && Groups.unit.isEmpty() && !FleetSea.cleared(sea), "duplicate after receipts");
        save(sea);
        data = reload(home);
        check(ships() == 3 && !data.abandon(), "abandon leaked to base");
        send(data, 121, 1);
        advance();
        data = reload(sea);
        data.receive();
        check(data.fighting() && data.encounter.launched == 0 && ships() == 1 && data.receipts.size() == 3,
            "fresh challenge failed");
        System.out.println("[PASS] Abandon preserves four evacuees, turns back a pending fleet and allows a fresh attempt");

        // Let a separate squad finish its return before the final ship is abandoned.
        save(sea);
        send(reload(home), 151, 4);
        advance();
        data = reload(sea);
        data.receive();
        var squad = data.plans.fleets().stream().filter(f -> f.members().size() == 4).findFirst().orElseThrow();
        var returning = data.retreat(squad, squad.members());
        for (var member : returning.waiting()) member.unit().set(west.wx(), west.wy());
        data.update();
        check(data.inBattle() == 1 && data.evacuated() == 4, "withdrawn squad count");
        save(sea);
        advance();
        data = reload(home);
        data.update();
        check(ships() == 7 && data.receipts.contains(returning.id), "squad never reached home");
        save(home);
        data = reload(sea);
        check(data.orders.isEmpty() && data.abandon(), "abandon after delivery");
        save(sea);
        data = reload(home);
        data.update();
        check(ships() == 7 && data.voyages().isEmpty() && !Groups.unit.contains(u -> u.health == 121f),
            "abandon changed ships already home");
        System.out.println("[PASS] Four ships already received at base survive a later abandonment");

        home.save = sea.save = other.save = null;
        SaveIO.load(new Fi("test/fixtures/sea-before-19-stage4.msav"));
        player.team(Team.sharded);
        state.set(GameState.State.playing);
        FleetSea.rules();
        data = FleetVoyages.current();
        var last = Groups.unit.find(u -> u.team == Team.sharded && FleetPlans.oceanGoing(u.type));
        check(data.fighting() && data.evacuated() == 4 && data.inBattle() == 1 && last != null
            && data.retreatVia(List.of(new FleetPlans.Ship(last.id, last))) == home, "v2 approach migration");
        save(sea);
        data = reload(sea);
        check(data.abandon() && data.evacuated() == 4 && ships() == 0, "v2 retreat after migration");
        System.out.println("[PASS] Stage-three partial retreat migrated with four detached ships and the pilot");
    }
}
