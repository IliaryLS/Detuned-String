package detunedstring;

import arc.struct.StringMap;
import detunedstring.world.campaign.FleetPlans;
import detunedstring.world.campaign.SeaChart;
import mindustry.content.Blocks;
import mindustry.content.Planets;
import mindustry.content.UnitTypes;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.net.Net;
import mindustry.type.Sector;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static mindustry.Vars.*;

public final class FleetPlanTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        HeadlessTestEnv.bootstrap(new File(args[0]), "headless-fleets");
        HeadlessTestEnv.initSaveServices();
        HeadlessTestEnv.resetWorld(80, 80);
        player = Player.create();
        player.team(Team.sharded);
        state.map = new mindustry.maps.Map(StringMap.of("name", "Fleet plans"));
        world.tile(10, 10).setBlock(Blocks.coreShard, Team.sharded);
        var origin = content.sector("detuned-string-broken-moon-islands").sector;
        var hub = content.sector("detuned-string-sky-ring-hub").sector;
        check(FleetPlans.currentBase() == null, "custom map offered dispatch");
        state.rules.sector = hub;
        check(FleetPlans.currentBase() == null, "orbital departure");
        state.rules.sector = origin;
        state.rules.planet = origin.planet;
        check(FleetPlans.currentBase() == origin, "missing home base");
        var original = net;
        net = new Net(null) { @Override public boolean active() { return true; } };
        check(FleetPlans.currentBase() == null, "multiplayer enabled");
        net = original;
        List<Sector> route = routes(origin, hub);
        members(origin, route);
        System.out.println("[PASS] Fleet planning, live hulls, route gates and save isolation");
    }

    private static List<Sector> routes(Sector origin, Sector hub) {
        var story = content.sector("detuned-string-eclipse-shoal");
        story.clearUnlock();
        var chart = new SeaChart(origin, Set.of());
        check(chart.route(null).isEmpty() && chart.route(origin).isEmpty() && chart.route(hub).isEmpty()
            && chart.route(Planets.serpulo.getStartSector()).isEmpty(), "invalid destination accepted");
        check(chart.kind(story.sector) == SeaChart.Kind.locked && chart.route(story.sector).isEmpty(), "story bypass");
        int pentagons = 0, hexagons = 0, land = 0;
        List<Sector> sample = null;
        for (Sector sector : origin.planet.sectors) {
            if (sector.tile.tiles.length == 5) pentagons++;
            if (sector.tile.tiles.length == 6) hexagons++;
            List<Sector> path = chart.route(sector);
            if (chart.kind(sector) == SeaChart.Kind.land) {
                land++;
                check(path.isEmpty(), "inland target accepted");
            }
            if (path.isEmpty()) continue;
            check(path.get(0) == origin && path.get(path.size() - 1) == sector, "route endpoints");
            for (int i = 1; i < path.size(); i++) {
                check(path.get(i).isNear(path.get(i - 1)) && chart.kind(path.get(i)) == SeaChart.Kind.unknown,
                    "jumped a boundary or entered locked territory");
            }
            if (path.size() == 4 && sample == null) sample = path;
        }
        check(pentagons == 12 && hexagons == 80 && land > 0 && sample != null, "Chorda geography");
        check(chart.firstStop(sample) == sample.get(1), "skipped first unknown sector");
        var cleared = new SeaChart(origin, Set.of(sample.get(1)));
        check(cleared.firstStop(cleared.route(sample.get(3))) == sample.get(2), "did not traverse known water");
        check(!origin.planet.allowLaunchToNumbered && !sample.get(1).hasBase(), "modified core launch rules");
        story.unlock();
        var ebb = content.sector("detuned-string-after-the-ebb");
        check(new SeaChart(origin, Set.of()).kind(story.sector) == SeaChart.Kind.locked, "missing experiment bypass");
        ebb.sector.info.wasCaptured = true;
        var open = new SeaChart(origin, Set.of());
        check(open.kind(story.sector) == SeaChart.Kind.land && open.route(story.sector).isEmpty(), "inland landing");
        ebb.sector.info.wasCaptured = false;
        ebb.unlock();
        check(new SeaChart(origin, Set.of()).route(ebb.sector).isEmpty(), "skipped Broken Moon");
        origin.info.wasCaptured = true;
        check(!new SeaChart(origin, Set.of()).route(ebb.sector).isEmpty(), "unlocked landing not reachable");
        ebb.clearUnlock();
        story.clearUnlock();
        System.out.println("[PASS] 80 hexagons, 12 pentagons, no orbital edge. Route " + sample);
        return sample;
    }

    private static void members(Sector origin, List<Sector> route) {
        var own = Team.sharded;
        var plans = new FleetPlans(origin, own);
        check(content.units().count(FleetPlans::oceanGoing) == 6
            && FleetPlans.oceanGoing(content.unit("detuned-string-marine-mcv")), "five Wake hulls and marine MCV");
        var selection = new ArrayList<Unit>();
        for (String hull : List.of("wake", "flux", "momentum", "apex", "frontier")) {
            selection.add(content.unit("detuned-string-" + hull).spawn(own, 160f, 160f));
        }
        var wake = selection.get(0);
        wake.health = 121.5f;
        var controller = wake.controller();
        selection.add(wake);
        selection.add(content.unit("detuned-string-wake").spawn(Team.crux, 200f, 160f));
        for (String other : List.of("cyanonorm", "cyano", "aleph", "frontier-equinox", "frontier-saiun")) {
            selection.add(content.unit("detuned-string-" + other).spawn(own, 180f, 160f));
        }
        selection.add(UnitTypes.risso.spawn(own, 200f, 240f));
        selection.add(UnitTypes.omura.spawn(own, 200f, 280f));
        var available = plans.available(selection);
        check(available.size() == 5 && available.get(4).unit() == selection.get(4), "mixed selection " + available);
        var removed = content.unit("detuned-string-wake").spawn(own, 280f, 160f);
        var stale = plans.available(List.of(removed));
        removed.remove();
        check(plans.plan(null, stale, route.get(1)) == null, "accepted removed ship");
        wake.spawnedByCore = true;
        check(!FleetPlans.eligible(wake, own), "temporary core ship");
        wake.spawnedByCore = false;
        int count = Groups.unit.size();
        var target = route.get(3);
        check(plans.plan(null, List.of(available.get(0), available.get(0)), target) == null, "duplicate member");
        check(plans.plan(null, available, origin) == null && plans.fleets().isEmpty(), "invalid order mutated fleet");
        var fleet = plans.plan(null, available, target);
        check(fleet != null && plans.available(selection).isEmpty() && plans.plan(null, available, target) == null,
            "assigned twice");
        var split = plans.plan(fleet, available.subList(0, 2), route.get(1));
        var rest = plans.fleets().get(0);
        check(split != null && split.members().size() == 2 && rest.members().size() == 3
            && rest.number() == fleet.number() && rest.destination() == target, "split changed other orders");
        check(plans.plan(fleet, available, target) == null && plans.plan(split, available, target) == null,
            "stale or cross-fleet submission");
        var updated = plans.plan(split, split.members(), route.get(2));
        check(updated != null && updated.number() == split.number() && plans.fleets().size() == 2, "retarget");
        wake.health -= 10f;
        check(updated.members().get(0).unit().health == 111.5f && wake.controller() == controller && wake.x == 160f
            && Groups.unit.size() == count && target.save == null, "preview changed simulation or copied health");
        plans.disband(rest);
        check(plans.available(selection).size() == 3 && plans.fleets().size() == 1, "disband");
        selection.get(1).team(Team.crux);
        check(plans.plan(updated, updated.members(), target) == null, "accepted changed team");
        plans.refresh();
        check(plans.fleets().get(0).members().size() == 1, "wrong team not pruned");
        var file = saveDirectory.child("fleet.msav");
        SaveIO.write(file);
        logic.reset();
        SaveIO.load(file);
        plans.refresh();
        check(plans.fleets().isEmpty() && Groups.unit.count(u -> u.team == own && u.type == content.unit("detuned-string-wake")
            && u.health == 111.5f) == 1, "preview survived reload or ship was lost");
    }
}
