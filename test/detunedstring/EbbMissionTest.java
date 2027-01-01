package detunedstring;

import arc.Events;
import arc.files.Fi;
import arc.util.Time;
import detunedstring.world.campaign.EbbMap;
import detunedstring.world.campaign.EbbMission;
import detunedstring.world.mcv.McvSystem;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.EventType.*;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.io.SaveIO;
import mindustry.logic.LVar;
import mindustry.maps.generators.FileMapGenerator;
import mindustry.net.Net;
import mindustry.type.SectorPreset;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.regex.Pattern;
import java.util.ArrayList;

import static detunedstring.world.campaign.EbbExperiment.*;
import static mindustry.Vars.*;

final class EbbMissionTest {
    private static final Pattern retired = Pattern.compile("(?:item|liquid|power|payload)-(?:source|void)|power-node|物品源|液体源|载荷源|setrule mapArea|setprop @thorium");
    private static SectorPreset ebb, shoal;
    private static int captures;

    static void run() {
        ebb = content.sector("detuned-string-after-the-ebb");
        shoal = content.sector("detuned-string-eclipse-shoal");
        var exchanger = content.block("detuned-string-heat-exchanger");
        var vehicle = content.unit("detuned-string-aleph");
        exchanger.clearUnlock();
        vehicle.clearUnlock();
        shoal.clearUnlock();
        Events.on(SectorCaptureEvent.class, e -> { if (e.sector == ebb.sector) captures++; });
        logic.reset();
        HeadlessTestEnv.resetWorld(16, 16);
        ebb.generator = new FileMapGenerator(ebb.name, ebb);
        ebb.sector.clearInfo();
        world.loadSector(ebb.sector);
        logic.play();
        inspect();
        check(!ebb.sector.isCaptured() && !shoal.unlocked() && !EbbMission.open(), "landing captured F1");
        check(state.rules.limitMapArea && state.rules.limitX == 208 && state.rules.limitY == 52
            && state.rules.limitWidth == 240 && state.rules.limitHeight == 66, "coastal corridor");
        check(!exchanger.unlockedHost() && !vehicle.unlockedHost(), "practice granted on landing");
        var pilot = pilot(238,94);
        Call.tileConfig(pilot,world.build(378,115),true);
        check(!assimilation.enabled() && !world.build(378,115).enabled, "remote switch");
        pilot.unit().set(378*tilesize,114*tilesize);
        var original = net;
        try {
            net = new Net(null) { @Override public boolean client() { return true; } };
            Events.fire(new ConfigEvent(world.build(378,115),pilot,true));
            check(!assimilation.enabled(), "client initiated host sample");
        } finally {
            net = original;
        }
        Call.tileConfig(pilot,world.build(378,115),true);
        check(assimilation.running(), "nearby switch");
        advance(155);
        check(plot(true).crystal() && plot(true).ore() == Blocks.oreCopper, "contact");
        Call.tileConfig(pilot,world.build(378,115),false);
        check(!assimilation.enabled() && !EbbMission.open(), "cancel");
        Call.tileConfig(pilot,world.build(378,115),true);
        pilot.unit().set(414*tilesize,114*tilesize);
        Call.tileConfig(pilot,world.build(414,115),true);
        advance(60);
        check(seedHealth(true) < seedHealth(false) && wither.running(), "F2 first-second reading");
        advance(205);
        check(plot(true).ore() != Blocks.oreCopper && plot(true).owner() == Team.sharded, "ore before wall");
        reload();
        check(assimilation.elapsed() == 265 && !EbbMission.open() && !ebb.sector.isCaptured(), "mid-sample reload " + assimilation.elapsed());
        advance(214);
        check(plot(true).owner() == Team.green && plot(false).owner() == Team.sharded && captures == 0, "wall contrast");
        advance(1);
        check(EbbMission.open() && ebb.sector.isCaptured() && captures == 1 && shoal.unlocked(), "capture on sample");
        check(assimilation.retained() && !state.rules.limitMapArea && !state.rules.disableWorldProcessors, "capture damaged lessons");
        checkBanks();
        check(exchanger.unlockedNowHost() && !vehicle.unlockedHost(), "local building access");
        check(!McvSystem.canPackCore((CoreBuild)world.build(238,94)) && McvSystem.canPackCore((CoreBuild)world.build(248,92)), "MCV access");
        advance(120);
        check(!wither.enabled() && assimilation.retained(), "independent F2 reset");
        for (int x : new int[]{373,383,409,419}) {
            for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) {
                var t = world.tile(x+dx,108+dy);
                check(!t.overlay().name.contains("doralia") && t.team() != Team.green, "sample leaked " + t);
            }
        }
        check(!Groups.unit.contains(u -> u.type == content.unit("detuned-string-doralia-seed")), "leaked seed");
        reload();
        check(EbbMission.open() && assimilation.retained() && !state.rules.limitMapArea, "post-capture reload");
        pilot = pilot(378,115);
        Call.tileConfig(pilot,world.build(378,115),false);
        check(!assimilation.enabled() && EbbMission.open(), "reset revoked route");
        Call.tileConfig(pilot,world.build(378,115),true);
        advance(480);
        check(captures == 1, "repeat capture");
        world.tile(248,92).remove();
        for (int i=0; i<361; i++) advance(1);
        check(world.tile(248,92).block() == Blocks.coreShard && Team.sharded.cores().size == 2, "vehicle recovery");
        practice();
        logic.reset();
        check(!exchanger.unlocked() && !vehicle.unlocked(), "practice leaked into research");
        shoal.clearUnlock();
        HeadlessTestEnv.resetWorld(16,16);
        SaveIO.load(new Fi("test/fixtures/after-the-ebb-before-15.msav"));
        state.rules.sector = ebb.sector;
        state.rules.planet = ebb.planet;
        ebb.sector.clearInfo();
        world.tile(275,160).setBlock(Blocks.copperWall,Team.sharded);
        reload();
        check(EbbMission.open() && !assimilation.enabled() && ebb.sector.isCaptured() && shoal.unlocked()
            && !state.rules.limitMapArea && world.tile(275,160).block() == Blocks.copperWall && captures == 1, "grandfather legacy landing");
        inspect();
        System.out.println("[PASS] Ebb F1 and F2, shared switches, save and resume, capture, local permissions, old landing and finite stores");
    }

    private static void practice() {
        var mcv = McvSystem.packCore((CoreBuild)world.build(248,92),90);
        check(mcv != null, "could not pack");
        mcv.set(248 * tilesize,162 * tilesize);
        check(McvSystem.deployMcv(mcv,248,162) != null, "could not dock");
        for (var point : new Object[][]{{245,173,content.block("detuned-string-heat-exchanger")},
            {195,201,Blocks.surgeWall}, {190,241,Blocks.pulseConduit},
            {248,176,content.block("detuned-string-phonon-transmitter")}}) {
            int x = (int)point[0], y = (int)point[1];
            var block = (mindustry.world.Block)point[2];
            check(block.unlockedNowHost() && mindustry.world.Build.validPlace(block,Team.sharded,x,y,1), "placement " + block);
            world.tile(x,y).setBlock(block,Team.sharded,1);
        }
        var fuel = world.build(245,168);
        fuel.items.remove(Items.thorium,24);
        world.build(248,174).items.add(Items.thorium,24);
        var spares = world.build(257,238);
        spares.items.remove(Items.surgeAlloy,24);
        world.build(240,244).items.add(Items.surgeAlloy,24);
        var pilot = pilot(128,120);
        pilot.add();
        advance(1);
        check(state.rules.objectiveFlags.contains("detuned-string-ebb-hangar"), "no training payloads");
        var machines = new ArrayList<Building>();
        for (Tile t : world.tiles) if (t.isCenter() && t.build != null && t.team() == Team.sharded && t.block().update
            && !(t.build instanceof LogicBuild)) machines.add(t.build);
        var ore = content.item("detuned-string-doralia");
        var metal = content.item("detuned-string-einsteinium");
        boolean loaded = false;
        for (int i = 0; i < 4550; i++) {
            state.updateId++;
            Time.time++;
            Time.globalTime++;
            advance(1);
            for (var b : machines) {
                if (!b.isValid()) continue;
                if (b.power != null) b.power.graph.update();
                b.update();
            }
            var west = world.build(191,204).items;
            var east = world.build(306,204).items;
            if (!loaded && west.get(ore) >= 3 && east.get(metal) >= 1) {
                west.remove(ore,3);
                east.remove(metal,1);
                world.build(250,173).items.add(ore,3);
                world.build(250,173).items.add(metal,1);
                loaded = true;
            }
        }
        check(fuel.items.get(Items.thorium) < 216 && Team.sharded.core().items.get(Items.metaglass) >= 50,
            "finite unloaders " + fuel.items + " " + Team.sharded.core().items);
        check(world.build(243,177).liquids.currentAmount() > 0 && world.build(251,177).liquids.currentAmount() > 0, "steam lines");
        check(loaded && world.build(254,173).liquids.get(content.liquid("detuned-string-liquid-doralian")) > 0,
            "lab yields or melter " + world.build(191,204).items + " " + world.build(306,204).items);
        check(world.build(202,244).liquids.currentAmount() > 0 && world.build(240,244).items.get(Items.surgeAlloy) < 24, "shaft and quench");
        check(world.build(298,131).items.get(Items.copper) > 0 && world.build(298,131).items.get(Items.lead) > 0, "logistics inputs");
        check(world.build(112,135).items.get(Items.titanium) == 0, "hangar did not process payload");
        pilot.remove();
        int remaining = fuel.items.get(Items.thorium);
        var memory = (MemoryBuild)world.build(255,178);
        var station = (LogicBuild)world.build(257,178);
        var request = new LVar("request");
        request.setnum(read(memory,0)+1);
        var slot = new LVar("slot");
        slot.setnum(0);
        memory.write(slot,request);
        for (int i = 0; i < 480 && read(memory,7) != request.num(); i++) {
            state.tick++;
            Time.time++;
            Time.globalTime++;
            logicVars.update();
            station.update();
        }
        check(read(memory,7) == request.num() && read(memory,1) == 2, "heat station reset " + read(memory,1));
        check(fuel.items.get(Items.thorium) == remaining && world.tile(250,171).block() == Blocks.air
            && world.tile(245,173).block() == Blocks.air && world.tile(248,176).block() == Blocks.air, "reset refilled or retained fixtures");
    }

    private static double read(MemoryBuild memory, int index) {
        var slot = new LVar("slot");
        var result = new LVar("result");
        slot.setnum(index);
        memory.read(slot,result);
        return result.num();
    }

    private static void inspect() {
        check(EbbMission.active() && !state.rules.attackMode && !state.rules.waves && !state.rules.waveTimer
            && !state.rules.infiniteResources && !state.rules.teams.get(Team.sharded).cheat
            && state.rules.deconstructRefundMultiplier == 0 && state.rules.worldProcessorPlayerLink,
            "peaceful rules, links=" + state.rules.worldProcessorPlayerLink + " refund=" + state.rules.deconstructRefundMultiplier
                + " waves=" + state.rules.waves + " timer=" + state.rules.waveTimer);
        check(!retired.matcher(state.rules.tags.get("asProtected","")).find(), "protection list");
        int stations = 0;
        for (Tile t : world.tiles) {
            if (!t.isCenter()) continue;
            check(!retired.matcher(t.block().name).find(), "sandbox block " + t);
            if (t.block() == Blocks.message) check(!retired.matcher("" + t.build.config()).find(), "stale message " + t);
            if (t.build instanceof LogicBuild l && l.block == Blocks.worldProcessor) {
                check(!retired.matcher(l.code).find() && l.executor.instructions.length > 1, "retired WP or parse error " + t);
                if (l.code.contains("set expected @")) stations++;
                if (t.x == 379 && t.y == 98) check(!l.code.contains("set expected @liquid-tank"), "legacy sample tank recipe");
            }
        }
        check(stations == 12 && ((LogicBuild)world.build(262,89)).code.contains("礁石"), "stations or adjutant " + stations);
        check(world.build(373,108) == null && world.build(383,108) == null && world.build(261,89) == null, "obsolete samples or refills");
        check(world.build(245,168).items.get(Items.thorium)>0 && world.build(243,162).items.get(Items.metaglass)>=50
            && world.build(296,122).items.get(Items.copper)>0 && world.build(299,122).items.get(Items.lead)>0, "missing materials");
        if (EbbMission.open()) checkBanks();
        check(world.build(245,170).liquids.currentAmount()>0, "centrifuge water");
    }

    private static void checkBanks() {
        for (int[] xy : new int[][]{{248,174},{294,201},{190,244},{240,244},{350,276}})
            check(world.build(xy[0],xy[1]).power.graph.getBatteryStored()>0, "empty power bank " + xy[0]);
    }

    private static Player pilot(int x, int y) {
        var pilot = Player.create();
        pilot.team(Team.sharded);
        pilot.unit(UnitTypes.alpha.spawn(Team.sharded,x*tilesize,y*tilesize));
        return pilot;
    }

    private static void advance(int ticks) {
        Time.delta = 1;
        state.teams.updateTeamStats();
        state.tick += ticks;
        Events.fire(Trigger.beforeGameUpdate);
    }

    private static void reload() {
        var file = saveDirectory.child("ebb-test.msav");
        ebb.sector.info.prepare(ebb.sector);
        ebb.sector.saveInfo();
        SaveIO.write(file);
        logic.reset();
        ebb.sector.loadInfo();
        SaveIO.load(file);
        state.set(GameState.State.playing);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
