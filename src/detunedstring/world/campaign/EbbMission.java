package detunedstring.world.campaign;

import arc.Core;
import arc.Events;
import arc.struct.Seq;
import arc.util.Time;
import detunedstring.content.DetunedSectors;
import mindustry.content.Blocks;
import mindustry.core.GameState;
import mindustry.ctype.UnlockableContent;
import mindustry.game.EventType.*;
import mindustry.game.MapMarkers;
import mindustry.game.Team;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import static mindustry.Vars.*;

/** The field trip has one shared objective. All other stations survive capture. */
public final class EbbMission {
    private static final Seq<UnlockableContent> practice = new Seq<>();
    private static final EbbExperiment[] labs = EbbExperiment.values();
    private static MapMarkers fieldMarkers;
    private static float lostTicks;

    private EbbMission() {}

    public static void registerEvents() {
        Events.on(ResetEvent.class, e -> leave());
        Events.on(WorldLoadBeginEvent.class, e -> leave());
        // Logic revokes the map's link permission in WorldLoadEvent. Restore it after
        // all load listeners, on both a fresh landing and a saved sector.
        Events.on(SaveLoadEvent.class, e -> {
            if (active()) resumeField();
        });
        Events.on(PlayEvent.class, e -> {
            if (active()) resumeField();
        });
        Events.on(StateChangeEvent.class, e -> {
            if (e.to == GameState.State.menu) leave();
            else if (e.to == GameState.State.playing && active()) resumeField();
        });
        Events.on(WorldLoadEndEvent.class, e -> {
            if (!inSector() || net.client() || state.rules.tags.containsKey(EbbMap.layout)) return;
            // Preserve old peaceful landings, but never award an unfinished fleet assault.
            EbbMap.convert(state.rules);
            if (!StoryLanding.active() || state.rules.tags.containsKey(StoryMission.occupied)) {
                state.rules.objectiveFlags.add(EbbMap.open);
            }
        });
        Events.on(WorldLoadEvent.class, e -> {
            if (!active()) return;
            var rules = state.rules;
            rules.disableWorldProcessors = false;
            rules.worldProcessorPlayerLink = true;
            rules.mission = open() ? null : Core.bundle.get("detuned-string.ebb.place.F1");
            if (open()) allowPractice();
            if (net.client()) return;
            var info = state.getSector().info;
            info.attack = info.waves = rules.waves = rules.waveTimer = rules.attackMode = false;
            info.winWave = rules.winWave = 0;
            info.wasCaptured = open();
            if (open()) rules.tags.put(StoryMission.occupied, "1");
            // checkMapArea iterates teams.present, normally populated on the next tick.
            // Legacy sectors can expand before their first tick, including on a host.
            if (state.teams.present.isEmpty()) state.teams.updateTeamStats();
            if (open() || StoryLanding.active()) {
                if (open()) DetunedSectors.eclipseShoal.unlock();
                if (rules.limitMapArea) Call.setMapArea(0, 0, world.width(), world.height());
            } else {
                Call.setMapArea(EbbMap.west, EbbMap.south, EbbMap.width, EbbMap.height);
            }
        });
        Events.on(ConfigEvent.class, e -> {
            if (!active() || net.client() || !state.isGame() || state.gameOver) return;
            for (var lab : labs) lab.configure(e);
        });
        Events.on(SectorCaptureEvent.class, e -> {
            if (!active() || e.sector != state.getSector()) return;
            // Logic.sectorCapture clears objective markers after this event. The local
            // adjutant and field instruments keep their existing marker IDs.
            fieldMarkers = state.markers;
            state.markers = new MapMarkers();
            if (!net.client()) DetunedSectors.eclipseShoal.unlock();
        });
        Events.run(Trigger.beforeGameUpdate, EbbMission::update);
    }

    private static boolean inSector() {
        return state != null && state.rules != null && state.rules.sector != null
            && state.rules.sector.preset != null && state.rules.sector.preset.name.equals("detuned-string-after-the-ebb") && !state.isEditor()
            && world.width() == 512 && world.height() == 384;
    }

    public static boolean active() { return inSector() && state.rules.tags.containsKey(EbbMap.layout); }
    public static boolean open() { return active() && state.rules.objectiveFlags.contains(EbbMap.open); }
    public static boolean awaitingCore() {
        return StoryLanding.active() && !open() && state.rules.tags.containsKey(StoryMission.cleared);
    }

    private static void resumeField() {
        state.rules.disableWorldProcessors = false;
        state.rules.worldProcessorPlayerLink = true;
        if (fieldMarkers != null) {
            state.markers = fieldMarkers;
            fieldMarkers = null;
        }
    }

    static void complete() {
        if (StoryLanding.active()) {
            // Keep the sample across saves while the fleet waits for a core or marine MCV.
            state.rules.tags.put(StoryMission.cleared, "1");
            StoryMission.update();
        } else {
            capture();
        }
    }

    static void capture() {
        state.rules.tags.put(StoryMission.occupied, "1");
        Call.setFlag(EbbMap.open, true);
        state.rules.mission = null;
        if (state.teams.present.isEmpty()) state.teams.updateTeamStats();
        Call.setMapArea(0, 0, world.width(), world.height());
        Call.sectorCapture();
        resumeField();
        allowPractice();
        if (headless) state.getSector().saveInfo();
    }

    static void sync() {
        if (net.server()) Call.setRules(state.rules);
    }

    // PlacementFragment and BuilderComp both check unlockedNowHost. This in-memory
    // permission never calls unlock(), writes settings or fires a research event.
    private static void allowPractice() {
        if (!practice.isEmpty()) return;
        for (String name : new String[]{"detuned-string-heat-exchanger", "detuned-string-phonon-transmitter",
            "pulse-conduit", "surge-wall"}) permit(content.block(name));
        for (String name : new String[]{"mygalix", "glint", "cyanonorm", "wake", "plantago", "prelude", "skim", "equinox"})
            permit(content.unit("detuned-string-" + name));
    }

    private static void permit(UnlockableContent target) {
        if (target == null || target.alwaysUnlocked) return;
        target.alwaysUnlocked = true;
        practice.add(target);
    }

    private static void leave() {
        for (var entry : practice) entry.alwaysUnlocked = false;
        practice.clear();
        lostTicks = 0;
        fieldMarkers = null;
    }

    private static void update() {
        if (!active() || state.gameOver) return;
        resumeField();
        for (var lab : labs) lab.tick();
        protect();
        if (!open()) return;
        allowPractice();
        if (!net.client()) {
            recover();
            var gate = world.build(247, 168);
            var heater = world.build(248, 174);
            if (gate != null && gate.block == Blocks.unloader && gate.team == Team.sharded) {
                gate.enabled = gate.config() == mindustry.content.Items.thorium && heater != null
                    && heater.block == content.block("detuned-string-emagnetic-concentrator")
                    && heater.items.get(mindustry.content.Items.thorium) >= 24;
            }
            if (!state.rules.objectiveFlags.contains("detuned-string-ebb-hangar") && nearby(130,130,26))
                EbbSupplies.loadHangar();
        }
    }

    private static boolean nearby(int x, int y, int radius) {
        return Groups.player.contains(p -> !p.dead() && p.team() == Team.sharded
            && p.unit().within(x * tilesize, y * tilesize, radius * tilesize));
    }

    private static void protect() {
        for (var unit : Groups.unit) {
            if (unit.team != Team.sharded || unit.plans == null) continue;
            for (int i = unit.plans.size - 1; i >= 0; i--) {
                var plan = unit.plans.get(i);
                int size = plan.breaking ? 1 : plan.block.size;
                int minX = plan.x - (size - 1) / 2, minY = plan.y - (size - 1) / 2;
                int maxX = minX + size - 1, maxY = minY + size - 1;
                boolean fixed = minX <= 239 && maxX >= 237 && minY <= 95 && maxY >= 93;
                for (var lab : labs) {
                    if (minX <= lab.x && maxX >= lab.x && minY <= 115 && maxY >= 115) fixed = true;
                    for (int x = lab.x - 5; x <= lab.x + 5; x += 10) {
                        if (minX <= x + 2 && maxX >= x - 2 && minY <= 110 && maxY >= 106) fixed = true;
                    }
                }
                if (fixed) unit.plans.removeIndex(i);
            }
        }
    }

    public static boolean canMove(CoreBuild core) {
        return open() && core.team == Team.sharded && core.team.cores().size > 1
            && (core.tileX() != 238 || core.tileY() != 94);
    }

    private static void recover() {
        var home = world.build(238, 94);
        if (!(home instanceof CoreBuild) || home.team != Team.sharded || Team.sharded.cores().size != 1
            || Groups.unit.contains(u -> u.team == Team.sharded && u.type == content.unit("detuned-string-aleph"))) {
            lostTicks = 0;
            return;
        }
        if ((lostTicks += Time.delta) < 360f) return;
        for (int x = 247; x <= 249; x++) for (int y = 91; y <= 93; y++) {
            if (world.tile(x, y).block() != Blocks.air) return;
        }
        Call.setTile(world.tile(248, 92), Blocks.coreShard, Team.sharded, 0);
        lostTicks = 0;
    }
}
