package detunedstring.world.campaign;

import arc.struct.StringMap;
import detunedstring.HeadlessTestEnv;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.GameState;
import mindustry.game.Saves;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.maps.generators.FileMapGenerator;
import mindustry.type.Sector;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static mindustry.Vars.*;

public final class FleetVoyageTest {
    static Sector home, sea;
    static Saves saves;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        var loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-voyages");
        HeadlessTestEnv.initSaveServices();
        saveDirectory = saveDirectory.child(java.util.UUID.randomUUID().toString());
        saveDirectory.mkdirs();
        arc.Core.assets = new arc.assets.AssetManager();
        saves = new Saves();
        player = Player.create();
        player.team(Team.sharded);
        home = content.sector("detuned-string-broken-moon-islands").sector;
        sea = home.planet.sectors.get(40);
        // HeadlessTestEnv loads the mod in a child-first classloader. Bind the test's
        // typed service to the same native event bus and SaveVersion registry.
        if (loaded.loader.loadClass(FleetVoyages.class.getName()) != FleetVoyages.class) {
            FleetVoyages.registerEvents();
            detunedstring.content.ChordaSea.deep = content.block("detuned-string-deep-seawater").asFloor();
            detunedstring.content.ChordaSea.water = content.block("detuned-string-seawater").asFloor();
        }
        edges();
        worldAtHome();
        early();
        arrival();
        returnTrip();
        cancel();
        System.out.println("[PASS] Actual .msav handoff and repeated sector loads");
        SeaEncounterTest.run();
        FleetRetreatTest.run();
        SeaRaidTest.run();
        StoryLandingTest.run();
    }

    private static void edges() {
        for (Sector s : home.planet.sectors) {
            var used = new HashSet<Integer>();
            s.near(n -> {
                int side = SeaExit.side(s, n);
                check(side >= 0 && side < 6 && used.add(side), "ambiguous exit " + s + " to " + n);
            });
            check(used.size() == s.tile.tiles.length, "missing neighbours");
        }
        for (var preset : content.sectors()) {
            if (preset.planet != home.planet || preset.sector.tile.tiles.length == 0) continue;
            logic.reset();
            HeadlessTestEnv.resetWorld(16, 16);
            preset.generator = new FileMapGenerator(preset.name, preset);
            world.loadSector(preset.sector);
            var route = new SeaChart(preset.sector, java.util.Set.of());
            preset.sector.near(to -> {
                if (route.route(to).size() == 2) {
                    var gate = SeaExit.find(preset.sector, to);
                    if (preset.sector == home) check(gate != null, "missing island exit");
                    if (preset.sector.id == 2) check(gate == null, "landlocked coast opened an exit");
                    if (gate != null) check(SeaExit.open(world.tile(gate.x(), gate.y())), "solid exit");
                }
            });
        }
        System.out.println("[PASS] distinct local exits for all 92 surface sectors");
    }

    static void worldAtHome() {
        logic.reset();
        HeadlessTestEnv.resetWorld(112, 112);
        for (var t : world.tiles) t.setFloor(Blocks.deepwater.asFloor());
        world.tile(10, 10).setBlock(Blocks.coreShard, Team.sharded);
        state.map = new mindustry.maps.Map(StringMap.of("name", "Fleet origin"));
        state.rules.planet = home.planet;
        state.rules.sector = home;
        player.team(Team.sharded);
    }

    static void save(Sector s) {
        check(state.getSector() == s, "saving the wrong sector");
        if (s.save == null) s.save = saves.new SaveSlot(saves.getSectorFile(s));
        SaveIO.save(s.save.file);
        s.save.meta = SaveIO.getMeta(s.save.file);
    }

    static FleetVoyages reload(Sector s) {
        SaveIO.load(s.save.file);
        player.team(Team.sharded);
        state.set(GameState.State.playing);
        FleetSea.rules();
        StoryLanding.guard();
        var data = FleetVoyages.current();
        check(data != null && data.plans.origin == s, "wrong local sector " + s);
        return data;
    }

    static int ships() {
        return Groups.unit.count(u -> u.team == Team.sharded && FleetPlans.oceanGoing(u.type));
    }

    static void early() throws Exception {
        var all = new ArrayList<Unit>();
        for (String type : List.of("wake", "flux", "momentum", "apex", "frontier", "wake")) {
            all.add(content.unit("detuned-string-" + type).spawn(Team.sharded, 432f, 408f));
        }
        all.get(0).health = 121.5f;
        all.get(0).addItem(Items.copper, 4);
        var data = FleetVoyages.current();
        var plan = data.plans.plan(null, data.plans.available(all), home.planet.sectors.get(86));
        check(plan != null, "no plan");
        save(home);
        data = reload(home);
        check(data.plans.fleets().size() == 1 && ships() == 6, "plan or live members after save");
        var v = data.dispatch(data.plans.fleets().get(0));
        check(v != null && v.stop() == sea && v.path.size() == 2, "first unknown");
        check(!data.departEarly(v) && data.plans.available(Groups.unit).isEmpty(), "empty departure or duplicate assignment");
        for (int i = 0; i < 5; i++) {
            var u = v.waiting.get(i).unit();
            check(u.command().targetPos.epsilonEquals(v.exit.wx(), v.exit.wy(), .01f), "no move order");
            u.set(v.exit.wx(), v.exit.wy());
        }
        data.update();
        check(v.assembling() && v.crossed.size() == 5 && ships() == 1, "5/6 threshold");
        save(home);
        data = reload(home);
        v = data.orders.get(0);
        check(v.assembling() && v.waiting.size() == 1 && v.crossed.size() == 5 && ships() == 1, "partial reload");
        var last = v.waiting.get(0).unit();
        check(last.command().targetPos != null, "lost command on reload");
        check(data.departEarly(v) && !data.departEarly(v) && !v.assembling() && v.remaining() == 30, "early start");
        check(last.command().targetPos == null && data.plans.available(List.of(last)).size() == 1, "straggler reserved");
        check(FleetSave.readOther(home, true).orders.get(0).assembling(), "uncommitted order visible to other saves");
        universe.setSeconds(11);
        save(home);
        universe.setSeconds(0);
        check(reload(home).orders.get(0).remaining() == 19, "stale campaign clock erased progress");
        universe.setSeconds(11);
        data = reload(home);
        check(data.orders.get(0).remaining() == 19 && ships() == 1, "in-flight reload");
        System.out.println("[PASS] planned, 5/6 crossing, early departure, straggler and remaining time");
    }

    static void arrival() {
        logic.reset();
        player.team(Team.sharded);
        FleetSea.generate(sea);
        state.set(GameState.State.playing);
        sea.near(n -> {
            var exit = SeaExit.find(sea, n);
            check(exit != null && SeaExit.open(world.tile(exit.x(), exit.y())), "missing hex edge");
            var outward = new arc.math.geom.Vec2().trns(exit.side() * 60f, 3);
            check(!SeaExit.open(world.tile(exit.x() + Math.round(outward.x), exit.y() + Math.round(outward.y))),
                "gate not on hex perimeter");
        });
        var data = FleetVoyages.current();
        data.update();
        check(!state.rules.canGameOver && !sea.isCaptured() && !sea.hasBase(), "fake win or loss");
        check(data.voyages().size() == 1 && ships() == 0, "missing or early handoff");
        save(sea);
        universe.setSeconds(31);
        data = reload(sea);
        state.rules.unitCap = 0;
        data.update();
        check(data.receipts.isEmpty() && ships() == 0 && data.voyages().size() == 1, "over-cap delivery consumed");
        data = reload(sea);
        data.update();
        check(ships() == 5 && data.receipts.size() == 1 && data.plans.fleets().size() == 1, "missing fleet");
        // Simulate interruption before the destination was saved. Its on-disk world still has no units.
        data = reload(sea);
        data.update();
        var gate = SeaExit.find(sea, home);
        check(ships() == 5 && data.plans.fleets().get(0).via() == home && gate != null, "lost approach");
        var wake = Groups.unit.find(u -> u.type == content.unit("detuned-string-wake"));
        check(wake.health == 121.5f && wake.stack.item == Items.copper && wake.stack.amount == 4, "changed hull or cargo");
        check(wake.within(gate.wx(), gate.wy(), 40f * tilesize), "wrong entry side");
        save(sea);
        // Discard both slot objects. Rebuild the campaign index from disk, as on startup.
        for (var sector : List.of(home, sea)) {
            sector.save = saves.new SaveSlot(saves.getSectorFile(sector));
            sector.save.meta = SaveIO.getMeta(sector.save.file);
        }
        for (int i = 0; i < 3; i++) {
            data = reload(sea);
            data.update();
            check(ships() == 5 && data.voyages().isEmpty() && data.receipts.size() == 1, "duplicate delivery");
            data = reload(home);
            check(ships() == 1 && data.voyages().isEmpty(), "source still owns fleet");
        }
        save(home);
        data = reload(sea);
        data.update();
        check(ships() == 5 && data.plans.fleets().size() == 1, "retired departure lost ships");
    }

    static void returnTrip() {
        var data = FleetVoyages.current();
        var fleet = data.plans.fleets().get(0);
        var v = data.dispatch(data.plans.plan(fleet, fleet.members(), home));
        check(v != null && v.stop() == home && v.approach() == sea, "origin counted as unknown stop");
        var wrong = new ArrayList<Sector>();
        sea.near(n -> { if (n != home) wrong.add(n); });
        var gate = SeaExit.find(sea, wrong.get(0));
        for (var s : v.waiting) s.unit().set(gate.wx(), gate.wy());
        data.update();
        check(v.assembling() && v.crossed.isEmpty() && ships() == 5, "wrong edge accepted");
        for (var s : v.waiting) s.unit().set(v.exit.wx(), v.exit.wy());
        state.set(GameState.State.paused);
        data.update();
        check(v.assembling() && ships() == 5, "advanced while paused");
        state.set(GameState.State.playing);
        data.update();
        check(!v.assembling() && ships() == 0 && v.remaining() == 30, "full departure");
        check(data.encounter.phase == SeaEncounter.Phase.lost && !FleetSea.cleared(sea), "retreat awarded passage");
        save(sea);
        universe.setSeconds(65);
        data = reload(home);
        // Block the approach. Missing water must leave the manifest retryable, including across a save.
        var at = SeaExit.find(home, sea);
        for (int y = 0; y < world.height(); y++) world.tile(at.x(), y).setFloor(Blocks.stone.asFloor());
        data.update();
        check(ships() == 1 && data.voyages().size() == 1, "invalid shore");
        save(home);
        data = reload(home);
        for (int y = 0; y < world.height(); y++) world.tile(at.x(), y).setFloor(Blocks.deepwater.asFloor());
        data.update();
        check(ships() == 6 && data.voyages().isEmpty(), "return not credited");
        save(home);
        data = reload(sea);
        check(ships() == 0 && data.voyages().isEmpty(), "return claimed twice");
        check(data.encounter.phase == SeaEncounter.Phase.lost && !FleetSea.cleared(sea), "retreat lost on reload");
        data = reload(home);
        check(ships() == 6 && data.plans.fleets().get(0).via() == sea, "wrong homecoming");
        System.out.println("[PASS] Wrong edge, pause, full departure, blocked entry, retry and physical return");
    }

    static void cancel() {
        var data = FleetVoyages.current();
        var fleet = data.plans.fleets().get(0);
        var v = data.dispatch(data.plans.plan(fleet, fleet.members(), sea));
        v.waiting.get(0).unit().set(v.exit.wx(), v.exit.wy());
        data.update();
        check(v.assembling() && ships() == 5, "partial cancellation setup");
        data.recall(v);
        save(home);
        data = reload(home);
        data.update();
        check(ships() == 6 && data.voyages().isEmpty(), "cancel lost ship");
        save(home);
        data = reload(sea);
        data.update();
        check(ships() == 0 && data.voyages().isEmpty(), "cancelled voyage imported");
        data = reload(home);
        check(ships() == 6 && data.plans.available(Groups.unit).size() == 5, "released ships reserved");
        System.out.println("[PASS] Partial cancellation and re-entry after save");
    }
}
