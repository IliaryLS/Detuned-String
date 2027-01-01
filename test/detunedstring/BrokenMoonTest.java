package detunedstring;

import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.mock.MockGraphics;
import arc.util.Time;
import detunedstring.world.campaign.BrokenMoonMap;
import detunedstring.world.campaign.BrokenMoonMission;
import detunedstring.world.campaign.MoonTarget;
import mindustry.content.Blocks;
import mindustry.content.Planets;
import mindustry.core.GameState;
import mindustry.game.EventType;
import mindustry.game.Objectives;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.io.SaveIO;
import mindustry.maps.generators.FileMapGenerator;
import mindustry.net.Net;
import mindustry.type.SectorPreset;
import mindustry.world.Tile;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

import static mindustry.Vars.*;

/** Exercises the shipped map, real core destruction, vanilla victory check and save codec. */
final class BrokenMoonTest {
    private static final String prefix = "detuned-string-";
    private static final Map<String, Integer> grants = new HashMap<>();
    private static int captures;
    private static SectorPreset preset;

    static void run() throws Exception {
        preset = content.sector(prefix + "broken-moon-islands");
        layout();
        resetResearch();
        Events.on(EventType.UnlockEvent.class, e -> grants.merge(e.content.name, 1, Integer::sum));
        Events.on(EventType.SectorCaptureEvent.class, e -> { if (e.sector == preset.sector) captures++; });
        land();
        check(Team.crux.cores().size == 15 && BrokenMoonMission.remaining() == 15, "initial cores");
        check(state.rules.attackMode && state.rules.winWave == 0 && state.rules.waves && state.wavetime == 18000f
            && state.rules.waveSpacing == 7200f, "attack timer " + state.wavetime);
        check(content.block(prefix + "current-generator").unlocked() && carrierLocked(), "landing rewards");
        var factory = content.block(prefix + "spcific-reconstructor");
        var assembler = content.block(prefix + "unlimited-assembler");
        var frontier = content.unit(prefix + "frontier");
        check(frontier.techNode.requirements.length == 0 && frontier.techNode.objectives.size == 1
            && !frontier.techNode.objectives.first().complete(), "carrier bypass");
        check(assembler.techNode.parent.content == factory && assembler.techNode.requirements.length > 0
            && assembler.techNode.objectives.contains(o -> o instanceof Objectives.Research r && r.content == frontier
                && !r.complete()), "assembler bypass");
        for (String name : new String[]{"wake", "glint", "cyanonorm"}) {
            var node = content.unit(prefix + name).techNode;
            check(node.objectives.contains(o -> o instanceof Objectives.Research r && r.content == factory && !r.complete()),
                "missing factory gate " + name);
        }
        for (MoonTarget target : MoonTarget.all) {
            var node = target.reward().techNode;
            check(!target.complete() && node.requirements.length == 0 && node.objectives.size == 1
                && !node.objectives.first().complete() && !target.reward().isBanned(), "gate " + target);
            var b = world.build(target.x(), target.y());
            check(b != null && b.team == Team.crux && b.block instanceof CoreBlock
                && b.tileX() == target.x() && b.tileY() == target.y(), "map coordinate " + target);
        }
        var netBefore = net;
        try {
            net = new Net(null) { @Override public boolean client() { return true; } };
            Events.fire(new EventType.BlockDestroyEvent(world.tile(426, 340)));
            check(!MoonTarget.all.get(13).complete() && BrokenMoonMission.remaining() == 15, "client award");
        } finally {
            net = netBefore;
        }
        // A first strike on a far core must work before the ore required to build it is known.
        strike(9);
        strike(14);
        strike(7);
        check(world.build(423, 343).enabled && world.build(363, 52).enabled && world.build(366, 52).enabled
            && Boolean.TRUE.equals(world.build(541, 254).config()), "garrison activation");
        Team.sharded.core().kill();
        victoryCheck();
        check(state.gameOver && captures == 0, "failed landing");
        logic.reset();
        state.rules.sector = Planets.serpulo.getStartSector();
        check(content.block(prefix + "emagnetic-concentrator").unlockedNowHost()
            && content.block(prefix + "radioactive-bore").unlockedNowHost()
            && content.block(prefix + "heat-exchanger").techNode.parent.content.unlockedHost(), "lost on Serpulo");
        check(content.block(prefix + "heat-exchanger").techNode.objectives.find(o -> o instanceof Objectives.OnSector) == null,
            "downstream research requires a base");
        land();
        check(BrokenMoonMission.remaining() == 15, "siege count leaked across defeat");
        strike(14);
        strike(8);
        strike(1);
        strike(3);
        strike(5);
        strike(6);
        strike(10);
        check(carrierLocked() && ships("frontier") == 0 && BrokenMoonMission.remaining() == 8, "premature sortie");
        reload("seven");
        check(BrokenMoonMission.remaining() == 8 && state.rules.winWave == 0, "seven lost on reload");
        blockSea(true);
        strike(4);
        check(carrierLocked() && ships("frontier") == 0 && MoonTarget.all.get(3).complete(), "failed launch paid");
        reload("blocked");
        blockSea(false);
        world.tile(505, 78).setBlock(Blocks.copperWall, Team.sharded);
        tickRetry();
        check(!carrierLocked() && ships("frontier") == 1, "no retry or alternate anchorage");
        check(frontier.techNode.objectives.first().complete() && !assembler.unlockedHost()
            && !content.unit(prefix + "equinox").unlockedHost() && !content.unit(prefix + "apex").unlockedHost(),
            "carrier reward includes supporting industry");
        reload("carrier");
        tickRetry();
        check(ships("frontier") == 1 && BrokenMoonMission.remaining() == 7, "duplicate/missing ship on load");
        for (int id : new int[]{2, 7, 9, 11, 12, 13, 15}) strike(id);
        victoryCheck();
        check(captures == 1 && preset.sector.isCaptured() && content.sector(prefix + "after-the-ebb").unlocked(),
            "last core must capture immediately");
        reload("peace");
        check(preset.sector.isCaptured() && !mission("canTrial") && !state.rules.waves, "peaceful return");
        for (MoonTarget t : MoonTarget.all) check(grants.getOrDefault(t.reward().name, 0) == 1, "repeat award " + t);
        check(grants.get(prefix + "frontier") == 1 && grants.get(prefix + "current-generator") == 1, "event paid twice");
        land();
        for (int id = 1; id <= 8; id++) strike(id);
        tickRetry();
        check(ships("frontier") == 0, "repeat encounter after research");
        for (int i = 5; i <= 80; i += 5) {
            state.wave = i + 1;
            Events.fire(new EventType.WaveEvent());
            check(ships("cyanonorm") == Math.min(i / 5, 3), "submarine cap at " + i);
            victoryCheck();
        }
        check(state.rules.attackMode && !state.rules.waves && captures == 1, "wave-only capture");
        reload("eighty");
        check(state.rules.attackMode && !state.rules.waves && captures == 1, "relief fleet restarted");
        System.out.println("[PASS] Landing, defeat, free research, repeated/new cores, blocked carrier, waves and early capture");

        resetResearch();
        land();
        for (int id = 1; id <= 15; id++) strike(id);
        check(ships("frontier") == 1 && !carrierLocked(), "same-tick crossings");
        victoryCheck();
        check(captures == 2 && preset.sector.isCaptured(), "same-tick victory");
        resetResearch();
        land();
        blockSea(true);
        for (int id = 1; id <= 15; id++) strike(id);
        victoryCheck();
        check(captures == 3 && mission("canTrial") && !mission("trial") && carrierLocked(), "trial failure");
        blockSea(false);
        check(mission("trial") && !mission("trial") && !carrierLocked()
            && ships("frontier") == 0 && captures == 3 && preset.sector.isCaptured(), "peaceful trial");
        legacy();
        System.out.println("[PASS] Same-tick capture, trial, earlier build migration and save round-trips");
        livePower();
    }

    /** The first ten consumers already lacked a producer in the legacy map. Nine more lost
     * their old neighbours during the conversion. Check live delivery as well as topology. */
    private static void livePower() {
        var endpoints = new int[][]{
            {278,99}, {282,137}, {282,139}, {282,142}, {151,146}, {359,189}, {533,229}, {143,256}, {553,265}, {336,360},
            {167,103}, {187,131}, {157,159}, {154,162}, {146,172}, {152,213}, {118,225}, {152,225}, {118,237}
        };
        land();
        check(!state.rules.teams.get(Team.crux).cheat, "cheating bypasses the grid");
        Core.graphics = new MockGraphics();
        Time.setDeltaProvider(() -> 1f);
        for (int tick = 1; tick <= 600; tick++) {
            Time.updateGlobal();
            logic.update();
            if (tick % 300 != 0) continue;
            for (int[] p : endpoints) {
                var b = world.build(p[0], p[1]);
                String where = p[0] + "," + p[1] + " on tick " + tick;
                check(b != null && b.team == Team.crux && b.power != null && b.power.status > 0f, "offline " + where);
                var graph = b.power.graph;
                float supply = graph.getLastPowerProduced(), demand = graph.getLastPowerNeeded();
                // PowerGraph reports an idle machine's estimate after charging batteries.
                // Check headroom before charging when idle, actual delivery when running.
                boolean powered = b.shouldConsumePower ? b.power.status > 0.99f :
                    supply >= demand + b.block.consPower.usage * b.delta();
                check(powered && supply > 0f, "power shortage at " + where + ", active=" + b.shouldConsumePower
                    + ", status=" + b.power.status + ", supply=" + supply + ", demand=" + demand);
            }
            for (Tile tile : world.tiles) {
                if (tile.isCenter() && tile.team() == Team.crux && tile.build != null && tile.build.power != null
                    && tile.block().consumesPower) check(tile.build.power.status > 0f, "offline " + tile);
            }
        }
        System.out.println("[PASS] Power at all 19 restored consumers and no offline Crux loads after 300 and 600 ticks");
    }

    private static void layout() throws Exception {
        logic.reset();
        SaveIO.load(new Fi("test/fixtures/broken-moon-before-15.msav"));
        var pairs = Pattern.compile("set blockty @([^\\s]+)\\s+set replacety @dp-([^\\s]+)")
            .matcher(new Fi("docs/legacy-wp-scripts/broken-moon-replace.mlog").readString());
        Map<String, String> replace = new HashMap<>();
        while (pairs.find()) replace.put(pairs.group(1), pairs.group(2).endsWith("copper-conduit") ? "copper-junction" : pairs.group(2));
        check(replace.size() == 28, "old processor mappings");
        replace.put("scathe", "peregrine");
        record Expected(int pos, String name, int rotation) {}
        var expected = new java.util.ArrayList<Expected>();
        short[] floors = new short[world.width() * world.height()];
        for (Tile t : world.tiles) {
            floors[t.array()] = t.floorID();
            if (!t.isCenter() || t.team() != Team.crux || t.x <= 17 && t.y <= 16) continue;
            String name = replace.get(t.block().name);
            if (name != null || t.block() == Blocks.beamNode) {
                int rot = (t.build.rotation + (t.block() == Blocks.underflowDuct ? 1 : 0)) % 4;
                expected.add(new Expected(t.pos(), name == null ? "power-node" : prefix + name, rot));
            }
        }
        check(expected.size() == 3902, "unexpected legacy baseline " + expected.size());
        logic.reset();
        SaveIO.load(new Fi("assets/maps/broken-moon-islands.msav"));
        for (var e : expected) {
            var b = world.build(e.pos);
            check(b != null && b.block.name.equals(e.name) && b.team == Team.crux && (!b.block.rotate || b.rotation == e.rotation),
                "placement " + e + " actual " + b);
        }
        for (Tile t : world.tiles) {
            check(floors[t.array()] == t.floorID(), "terrain changed at " + t);
            if (!t.isCenter() || t.build == null) continue;
            var b = t.build;
            check(t.block() != Blocks.beamNode && !replace.containsKey(t.block().name), "placeholder " + t);
            if (t.team() != Team.crux) continue;
            if (b.block instanceof PowerNode p) {
                check(b.power.links.size <= p.maxNodes, "overloaded node " + b);
                for (int i = 0; i < b.power.links.size; i++) {
                    var other = world.build(b.power.links.get(i));
                    check(p.linkValid(b, other) && other.power.links.contains(b.pos()), "broken wire " + b);
                }
            }
            check(!b.block.shownPlanets.contains(Planets.erekir) || b.block.shownPlanets.contains(Planets.serpulo),
                "Erekir-only building " + b);
            if (b.power != null && b.block.consumesPower) {
                check(b.power.graph.producers.any(), "no generation for " + b);
            }
        }
        check(world.build(11, 9) == null && world.build(414, 287) == null && !mission("active"), "raw map side effects");
        System.out.println("[PASS] Original terrain and 3902 converted buildings, routing and power after loading the map");
    }

    // The actual mod has a child-first loader and owns the live preset and UI actions.
    private static boolean mission(String method) throws Exception {
        return (boolean)mods.locateMod("detuned-string").loader.loadClass(BrokenMoonMission.class.getName())
            .getMethod(method).invoke(null);
    }

    private static void legacy() throws Exception {
        for (int removed : new int[]{8, 15}) {
            resetResearch();
            logic.reset();
            SaveIO.load(new Fi("test/fixtures/broken-moon-before-15.msav"));
            for (int i = 0; i < removed; i++) {
                var t = MoonTarget.all.get(i);
                world.tile(t.x(), t.y()).remove();
            }
            state.rules.sector = preset.sector;
            state.rules.planet = preset.planet;
            preset.sector.clearInfo();
            preset.sector.info.wasCaptured = removed == 15;
            reload("legacy-" + removed);
            check(state.rules.tags.containsKey(BrokenMoonMap.version) && BrokenMoonMission.remaining() == 15 - removed,
                "legacy progress");
            for (int i = 0; i < 15; i++) check(MoonTarget.all.get(i).complete() == (i < removed), "legacy award " + i);
            if (removed == 15) {
                check(mission("canTrial") && mission("trial") && !carrierLocked(), "legacy trial");
            } else {
                tickRetry();
                check(!carrierLocked() && ships("frontier") == 1 && state.rules.attackMode && state.rules.winWave == 0, "legacy launch");
            }
        }
    }

    private static void tickRetry() {
        Time.delta = 1f;
        for (int i = 0; i <= 60; i++) Events.fire(EventType.Trigger.update);
    }

    private static void resetResearch() {
        grants.clear();
        for (MoonTarget t : MoonTarget.all) t.reward().clearUnlock();
        content.block(prefix + "current-generator").clearUnlock();
        content.unit(prefix + "frontier").clearUnlock();
        content.sector(prefix + "after-the-ebb").clearUnlock();
    }

    private static void land() {
        logic.reset();
        HeadlessTestEnv.resetWorld(16, 16);
        preset.generator = new FileMapGenerator(preset.name, preset);
        preset.sector.clearInfo();
        world.loadSector(preset.sector);
        logic.play();
    }

    private static void reload(String name) {
        var f = saveDirectory.child("moon-" + name + ".msav");
        preset.sector.info.prepare(preset.sector);
        preset.sector.saveInfo();
        SaveIO.write(f);
        logic.reset();
        preset.sector.loadInfo();
        SaveIO.load(f);
        state.set(GameState.State.playing);
    }

    private static void strike(int id) {
        var target = MoonTarget.all.get(id - 1);
        world.build(target.x(), target.y()).kill();
        check(target.complete() && BrokenMoonMission.destroyed(target), "award " + id);
    }

    private static void blockSea(boolean blocked) {
        for (int[] p : new int[][]{{505, 78}, {553, 55}, {591, 104}}) {
            world.tile(p[0], p[1]).setBlock(blocked ? Blocks.copperWall : Blocks.air, Team.sharded);
        }
    }

    private static boolean carrierLocked() { return !content.unit(prefix + "frontier").unlocked(); }
    private static int ships(String name) { return Groups.unit.count(u -> u.team == Team.crux && u.type == content.unit(prefix + name)); }

    private static void victoryCheck() throws Exception {
        var check = mindustry.core.Logic.class.getDeclaredMethod("checkGameState");
        check.setAccessible(true);
        check.invoke(logic);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("Broken Moon: " + message);
    }
}
