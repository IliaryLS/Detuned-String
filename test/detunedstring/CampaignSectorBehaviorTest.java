package detunedstring;

import arc.Events;
import arc.files.Fi;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.TechTree;
import mindustry.content.UnitTypes;
import mindustry.entities.units.BuildPlan;
import mindustry.io.SaveIO;
import mindustry.game.Team;
import mindustry.game.EventType;
import mindustry.game.Objectives;
import mindustry.io.JsonIO;
import mindustry.maps.generators.FileMapGenerator;
import mindustry.type.Planet;
import mindustry.type.SectorPreset;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.WorldParams;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.logic.LogicBlock;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Headless Mindustry v160.8 behavioral test suite for the Chorda campaign SectorPresets,
 * TechTree progression chain, and clean patch-free migrated .msav map assets.
 */
public class CampaignSectorBehaviorTest {
    private static final Pattern DP_PREFIX = Pattern.compile("(?<![A-Za-z0-9_])dp-(?=[A-Za-z0-9])");

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: CampaignSectorBehaviorTest <path-to-DetunedString.jar>");
        }
        HeadlessTestEnv.bootstrap(new File(args[0]), "headless-campaign-sector-test-data");
        HeadlessTestEnv.initSaveServices();

        test1SectorPresetsAndGeography();
        test2TechTreeUnlockChain();
        test3MigratedMapsLoadCleanlyWithoutPatchesOrDpRefs();
        test4SectorEntryAndSave();

        Map<Block, Block> seawater = Map.of(
            Blocks.deepwater, Vars.content.block("detuned-string-deep-seawater"),
            Blocks.water, Vars.content.block("detuned-string-seawater"),
            Blocks.sandWater, Vars.content.block("detuned-string-sand-seawater"),
            Blocks.darksandWater, Vars.content.block("detuned-string-darksand-seawater")
        );
        test5MigratedMapsAndSectorEntry(seawater);
        test6SeawaterBehaviorAndScope(seawater);

        test7OrbitalReconstruction();
        BrokenMoonTest.run();
        EbbMissionTest.run();
        System.out.println("ALL 9 CAMPAIGN SECTOR BEHAVIORAL TESTS PASSED!");
    }

    private static void test1SectorPresetsAndGeography() {
        Planet chorda = Vars.content.planet("detuned-string-chorda");
        assertTrue(chorda != null, "T1: Chorda planet missing");
        assertTrue(chorda.startSector == 41, "T1: Chorda startSector must be 41 (Broken Moon Islands), got " + chorda.startSector);

        String[] names = {
            "detuned-string-broken-moon-islands",
            "detuned-string-after-the-ebb",
            "detuned-string-eclipse-shoal",
            "detuned-string-everlasting-city"
        };
        int[] expectedIds = {41, 15, 2, 63};

        for (int i = 0; i < names.length; i++) {
            SectorPreset sp = Vars.content.sector(names[i]);
            assertTrue(sp != null, "T1: SectorPreset missing: " + names[i]);
            assertTrue(sp.planet == chorda, "T1: " + names[i] + " must belong to Chorda");
            assertTrue(sp.sector != null && sp.sector.id == expectedIds[i],
                "T1: " + names[i] + " sector id mismatch (expected " + expectedIds[i] + ")");
        }
        SectorPreset first = Vars.content.sector(names[0]);
        SectorPreset s2 = Vars.content.sector(names[1]);
        SectorPreset s3 = Vars.content.sector(names[2]);
        SectorPreset s4 = Vars.content.sector(names[3]);
        assertTrue(!chorda.alwaysUnlocked, "T1: Chorda must require Interplanetary Accelerator (alwaysUnlocked=false)");
        assertTrue(!first.alwaysUnlocked, "T1: broken-moon-islands must require Interplanetary Accelerator (alwaysUnlocked=false)");
        assertTrue(!first.addStartingItems && s2.addStartingItems && s3.addStartingItems && s4.addStartingItems,
            "T1: only the accelerator landing must retain its launch cargo");
        assertTrue(mindustry.content.Planets.serpulo.launchCandidates.contains(chorda),
            "T1: Serpulo launchCandidates must include Chorda");
        assertTrue(chorda.generator.allowAcceleratorLanding(first.sector),
            "T1: Accelerator landing must be allowed on broken-moon-islands");
        assertTrue(!chorda.generator.allowAcceleratorLanding(s2.sector),
            "T1: Accelerator landing must be blocked on after-the-ebb");
        assertTrue(!chorda.generator.allowAcceleratorLanding(s3.sector),
            "T1: Accelerator landing must be blocked on eclipse-shoal");
        assertTrue(!chorda.generator.allowAcceleratorLanding(s4.sector),
            "T1: Accelerator landing must be blocked on everlasting-city");
        System.out.println("[PASS] Test 1: All 4 SectorPresets registered on Chorda (41, 15, 2, 63) & accelerator-gated to #41");
    }

    private static void test2TechTreeUnlockChain() {
        Planet chorda = Vars.content.planet("detuned-string-chorda");
        Planet serpulo = mindustry.content.Planets.serpulo;
        TechTree.TechNode root = chorda.techTree;
        assertTrue(root != null, "T2: Chorda techTree root missing");
        assertTrue(root == serpulo.techTree, "T2: Chorda must share full vanilla Serpulo techTree");

        // Verify representative vanilla nodes are preserved and visible on Chorda
        arc.struct.ObjectSet<mindustry.ctype.UnlockableContent> seen = new arc.struct.ObjectSet<>();
        int[] modNodeCount = {0};
        root.each(n -> {
            if (n.content != null) {
                seen.add(n.content);
                if (n.content.name != null && n.content.name.startsWith("detuned-string-")) {
                    modNodeCount[0]++;
                }
            }
        });
        assertTrue(seen.contains(mindustry.content.Blocks.duo), "T2: vanilla Blocks.duo missing from Chorda techTree");
        assertTrue(seen.contains(mindustry.content.Blocks.conveyor), "T2: vanilla Blocks.conveyor missing from Chorda techTree");
        assertTrue(seen.contains(mindustry.content.Blocks.steamGenerator), "T2: vanilla Blocks.steamGenerator missing from Chorda techTree");
        var turbine = Vars.content.block("detuned-string-steam-turbine-generator");
        assertTrue(turbine != null && seen.contains(turbine) && !turbine.alwaysUnlocked && turbine.techNode != null
            && turbine.techNode.parent.content == Vars.content.block("detuned-string-heat-exchanger")
            && turbine.shownPlanets.contains(chorda), "T2: steam turbine generator must be a separate research node after the exchanger");
        var unloader = Vars.content.block("detuned-string-liquid-unloader");
        assertTrue(unloader != null && seen.contains(unloader) && !unloader.alwaysUnlocked && unloader.techNode != null
            && unloader.techNode.parent.content == Vars.content.block("detuned-string-highpress-tank")
            && unloader.shownPlanets.contains(chorda), "T2: liquid unloader must follow the high-pressure tank");
        assertTrue(mindustry.content.Blocks.duo.shownPlanets.contains(chorda), "T2: vanilla Blocks.duo must show Chorda planet");

        // Verify representative mod branches attached into the shared tree
        String[] sampleModNames = {
            "detuned-string-crystal-thorium",
            "detuned-string-doralia",
            "detuned-string-entangle-anchor",
            "detuned-string-peregrine",
            "detuned-string-meridian",
            "detuned-string-canticle",
            "detuned-string-resonance",
            "detuned-string-combustion-boiler",
            "detuned-string-wake",
            "detuned-string-lilium",
            "detuned-string-aleph"
        };
        for (String name : sampleModNames) {
            boolean found = false;
            for (mindustry.ctype.UnlockableContent uc : seen) {
                if (name.equals(uc.name)) {
                    found = true;
                    break;
                }
            }
            assertTrue(found, "T2: mod content missing from techTree: " + name);
        }
        assertTrue(modNodeCount[0] >= 70, "T2: expected >= 70 mod TechNodes attached, got " + modNodeCount[0]);

        SectorPreset s1 = Vars.content.sector("detuned-string-broken-moon-islands");
        SectorPreset s2 = Vars.content.sector("detuned-string-after-the-ebb");
        SectorPreset s3 = Vars.content.sector("detuned-string-eclipse-shoal");
        SectorPreset s4 = Vars.content.sector("detuned-string-everlasting-city");

        TechTree.TechNode n1 = findChild(root, s1);
        assertTrue(n1 != null, "T2: broken-moon-islands missing under root");
        boolean hasAccelReq = false;
        for (mindustry.game.Objectives.Objective obj : n1.objectives) {
            if (obj instanceof mindustry.game.Objectives.Research r
                && r.content == mindustry.content.Blocks.interplanetaryAccelerator) {
                hasAccelReq = true;
                break;
            }
        }
        assertTrue(hasAccelReq, "T2: broken-moon-islands must require Objectives.Research(interplanetaryAccelerator)");

        var aleph = Vars.content.unit("detuned-string-aleph");
        var bet = Vars.content.unit("detuned-string-bet");
        var gimel = Vars.content.unit("detuned-string-gimel");
        var marine = Vars.content.block("detuned-string-core-marine");
        var breeze = Vars.content.unit("detuned-string-breeze");
        for (var entry : new mindustry.ctype.UnlockableContent[]{aleph, bet, gimel, marine, breeze}) {
            var node = entry.techNode;
            assertTrue(seen.contains(entry) && !entry.alwaysUnlocked && entry.shownPlanets.contains(chorda)
                && node.requirements.length > 0 && node.objectives.contains(o ->
                o instanceof Objectives.SectorComplete goal && goal.preset == s1), "missing MCV gate " + entry);
        }
        assertTrue(aleph.techNode.parent.content == Blocks.coreShard && bet.techNode.parent.content == aleph
            && gimel.techNode.parent.content == bet && marine.techNode.parent.content == Blocks.coreShard
            && breeze.techNode.parent.content == marine, "MCV branches");
        assertTrue(bet.techNode.objectives.contains(o -> o instanceof Objectives.Research r && r.content == Blocks.coreFoundation)
            && gimel.techNode.objectives.contains(o -> o instanceof Objectives.Research r && r.content == Blocks.coreNucleus),
            "MCV tier must require the matching core");

        int[] gatedEntries = {0};
        root.each(parentNode -> {
            if (parentNode.content == null || parentNode.content.name == null) return;
            if (parentNode.content.name.startsWith("detuned-string-")) return;
            for (TechTree.TechNode childNode : parentNode.children) {
                if (childNode.content == null || childNode.content.name == null) continue;
                if (!childNode.content.name.startsWith("detuned-string-")) continue;
                if (!(childNode.content instanceof Block) || childNode.content == marine
                    || childNode.content.name.equals("detuned-string-current-generator")) continue;
                assertTrue(childNode.objectives.contains(o -> o.getClass().getName().equals("detunedstring.world.campaign.MoonTarget")),
                    "T2: Missing core condition for " + childNode.content.name);
                gatedEntries[0]++;
            }
        });
        assertTrue(gatedEntries[0] == 15, "T2: expected 15 island building rewards, got " + gatedEntries[0]);

        TechTree.TechNode n2 = findChild(n1, s2);
        assertTrue(n2 != null, "T2: after-the-ebb must follow broken-moon-islands");
        TechTree.TechNode n3 = findChild(n2, s3);
        assertTrue(n3 != null, "T2: eclipse-shoal must follow after-the-ebb");
        TechTree.TechNode n4 = findChild(n3, s4);
        assertTrue(n4 != null, "T2: everlasting-city must follow eclipse-shoal");

        System.out.printf("[PASS] Test 2: Shared Serpulo+Chorda TechTree verified (%d mod nodes, %d entry nodes gated on Broken Moon Islands)%n",
            modNodeCount[0], gatedEntries[0]);
    }

    private static TechTree.TechNode findChild(TechTree.TechNode parent, SectorPreset target) {
        for (TechTree.TechNode c : parent.children) {
            if (c.content == target) return c;
        }
        return null;
    }

    private static final String[] sectorNames = {
        "broken-moon-islands", "after-the-ebb", "eclipse-shoal", "everlasting-city"
    };
    private static final int[] expectedProcessors = {38, 34, 47, 10};
    private static final Pattern MOD_SYMBOL = Pattern.compile("@detuned-string-[A-Za-z0-9_-]+");

    private static void assertNative(String name, int items) {
        var data = Vars.state.data;
        assertTrue(data.getAllAssets().isEmpty() && data.getContent().isEmpty()
            && data.getPatches().isEmpty() && data.getAllExternalAssets().isEmpty()
            && data.getMissingAssets().isEmpty(), name + " still loads DP assets");
        assertTrue(Vars.content.items().size == items, name + " resized the item registry");
        assertTrue(!DP_PREFIX.matcher(JsonIO.write(Vars.state.rules)).find(), name + " stale rules or objectives");
    }

    private static void test3MigratedMapsLoadCleanlyWithoutPatchesOrDpRefs() {
        int items = Vars.content.items().size;
        for (int i = 0; i < sectorNames.length; i++) {
            String name = sectorNames[i];
            Vars.logic.reset();
            HeadlessTestEnv.resetWorld(16, 16);
            SaveIO.load(new Fi("assets/maps/" + name + ".msav"));
            assertNative(name, items);
            var rules = Vars.state.rules;
            assertTrue(rules.tags.getInt("detuned-string-doralia-team") == Team.green.id, name + " ecology team");
            if (name.equals("broken-moon-islands")) {
                assertTrue(rules.attackMode && rules.winWave == 0 && rules.spawns.contains(g -> g.type == UnitTypes.omura && g.begin == 79)
                    && !rules.spawns.contains(g -> g.type == Vars.content.unit("detuned-string-frontier") || g.end > 79),
                    name + " expected finite pressure, no wave carrier or automatic capture");
                assertTrue(rules.weather.contains(entry -> entry.weather == Vars.content.weather("detuned-string-nuclear-winter")),
                    name + " weather lost");
                assertTrue(!rules.bannedBlocks.contains(Vars.content.block("detuned-string-copper-junction"))
                    && !rules.objectives.iterator().hasNext(), name + " stale bans or nuclear strike");
            } else if (name.equals("after-the-ebb")) {
                assertTrue(Vars.world.tile(253, 95).block() == Vars.content.block("detuned-string-campaign-emblem"),
                    name + " missing bridge emblem");
                assertTrue(rules.tags.get("asProtected", "").contains("253,95,detuned-string-campaign-emblem"),
                    name + " bridge restoration references lost");
            } else if (name.equals("eclipse-shoal")) {
                for (String material : new String[]{"crystal-thorium", "doralia", "einsteinium"}) {
                    var item = Vars.content.item("detuned-string-" + material);
                    int expected = material.equals("einsteinium") ? 100 : 300;
                    assertTrue(rules.loadout.contains(stack -> stack.item == item && stack.amount == expected),
                        name + " lost initial " + material);
                }
            }
            int processors = 0;
            for (Tile t : Vars.world.tiles) {
                assertTrue(!t.block().name.startsWith("dp-") && !t.overlay().name.startsWith("dp-")
                    && !t.floor().name.startsWith("dp-"), name + " leftover DP tile");
                if (!t.isCenter() || !(t.build instanceof LogicBlock.LogicBuild lb)) continue;
                processors++;
                String code = lb.code == null ? "" : lb.code;
                assertTrue(!DP_PREFIX.matcher(code).find(), name + " DP reference in processor " + t.pos());
                var symbols = MOD_SYMBOL.matcher(code);
                while (symbols.find()) {
                    assertTrue(Vars.logicVars.get(symbols.group()) != null, name + " unbound " + symbols.group());
                }
            }
            assertTrue(processors == expectedProcessors[i], name + " unexpected processor count " + processors);
        }
        System.out.println("[PASS] Test 3: Native maps, rules, loadouts, story references and 129 processors");
    }

    private static void test4SectorEntryAndSave() {
        int items = Vars.content.items().size;
        for (String name : sectorNames) {
            Vars.logic.reset();
            HeadlessTestEnv.resetWorld(16, 16);
            var preset = Vars.content.sector("detuned-string-" + name);
            // The test environment starts the maps service after loading mod content.
            preset.generator = new FileMapGenerator(preset.name, preset);
            var sector = preset.sector;
            sector.loadInfo();
            sector.saveInfo();
            Vars.world.loadSector(sector);
            assertNative(name, items);
            assertTrue(Vars.state.rules.sector == sector && Team.sharded.core() != null, name + " missing landing core");
            sector.saveInfo();
            Fi file = Vars.saveDirectory.child("sector-test-" + name + ".msav");
            SaveIO.write(file);
            Vars.logic.reset();
            SaveIO.load(file);
            assertNative(name, items);
            assertTrue(Vars.state.rules.sector == sector && Team.sharded.core() != null, name + " broken after reload");
            sector.saveInfo();
            System.out.println("  [OK] " + name + " entered, saved and reloaded");
        }
        System.out.println("[PASS] Test 4: World.loadSector, Sector.saveInfo and save/load across all four maps");
    }

    private static void test5MigratedMapsAndSectorEntry(Map<Block, Block> seawater) {
        String[] mapFiles = {
            "assets/maps/broken-moon-islands.msav",
            "assets/maps/after-the-ebb.msav",
            "assets/maps/eclipse-shoal.msav",
            "assets/maps/everlasting-city.msav"
        };
        Pattern floorRef = Pattern.compile("(?m)^((?:jump|set) +.*? )@(deep-water|shallow-water|sand-water|darksand-water)\\b");
        int tideScripts = 0, floorRefs = 0;
        for (String rel : mapFiles) {
            File f = new File(rel);
            assertTrue(f.isFile(), "T5: migrated map missing: " + f.getAbsolutePath());
            HeadlessTestEnv.resetWorld(16, 16);
            Vars.state.rules = new mindustry.game.Rules();
            SaveIO.load(new Fi(f));

            int patches = Vars.state.data != null ? Vars.state.data.getPatches().size : 0;
            assertTrue(patches == 0, "T5: " + rel + " must contain 0 embedded DP patches, got " + patches);

            int wpCount = 0;
            int dpRefs = 0;
            Block[] expected = new Block[Vars.world.width() * Vars.world.height()];
            Map<Integer, String> scripts = new HashMap<>();
            int water = 0;
            for (Tile t : Vars.world.tiles) {
                if (seawater.containsValue(t.floor())) throw new AssertionError("T5: Raw map already converted: " + rel);
                expected[t.array()] = seawater.getOrDefault(t.floor(), t.floor());
                if (expected[t.array()] != t.floor()) water++;
                if (t.build instanceof LogicBlock.LogicBuild lb && t.isCenter()) {
                    wpCount++;
                    String code = lb.code == null ? "" : lb.code;
                    if (DP_PREFIX.matcher(code).find()) {
                        dpRefs++;
                    }
                    var refs = floorRef.matcher(code);
                    int count = (int) refs.results().count();
                    if (count > 0) tideScripts++;
                    floorRefs += count;
                    scripts.put(t.pos(), refs.replaceAll(ref -> "$1@" + seawater.get(Vars.content.block(ref.group(2))).name));
                }
            }
            assertTrue(dpRefs == 0, "T5: " + rel + " still has " + dpRefs + " WP(s) referencing dp-*");
            assertTrue(water > 0, "T5: No vanilla water on " + rel);

            HeadlessTestEnv.resetWorld(16, 16);
            Vars.state.rules = new mindustry.game.Rules();
            SectorPreset preset = Vars.content.sector("detuned-string-" + new Fi(f).nameWithoutExtension());
            // Exercise the two landing steps without generating a launch loadout or campaign save.
            Vars.state.rules.sector = preset.sector;
            boolean loadout = preset.planet.allowLaunchLoadout;
            try {
                preset.planet.allowLaunchLoadout = false;
                new FileMapGenerator(preset.name, preset).generate(Vars.world.tiles, new WorldParams());
                preset.rules.get(Vars.state.rules);
            } finally {
                preset.planet.allowLaunchLoadout = loadout;
                Vars.world.setGenerating(false);
            }
            assertTrue(Vars.world.width() * Vars.world.height() == expected.length, "T5: Size changed on " + rel);
            for (Tile t : Vars.world.tiles) {
                if (t.floor() != expected[t.array()]) {
                    throw new AssertionError("T5: " + rel + " at " + t.x + "," + t.y
                        + " expected " + expected[t.array()] + ", got " + t.floor());
                }
            }
            scripts.forEach((pos, script) -> assertTrue(Vars.world.build(pos) instanceof LogicBlock.LogicBuild lb
                && script.equals(lb.code), "T5: Unexpected processor code at " + pos + " on " + rel));
            System.out.printf("  [OK] %s (patches=0, WPs=%d, dpRefs=0, seawater=%d)%n", f.getName(), wpCount, water);
        }
        // Broken Moon's former submarine script supplied the seventh reference.
        assertTrue(tideScripts == 3 && floorRefs == 6, "T5: Found " + floorRefs + " floor references in " + tideScripts + " scripts");
        System.out.println("[PASS] Test 5: All 4 maps load cleanly and convert water and 6 floor operands in 3 scripts");
    }

    private static void test6SeawaterBehaviorAndScope(Map<Block, Block> seawater) {
        HeadlessTestEnv.resetWorld(16, 16);
        Vars.state.rules = new mindustry.game.Rules();
        SectorPreset preset = Vars.content.sector("detuned-string-broken-moon-islands");
        Tile tile = Vars.world.tile(8, 8);
        Tile processor = Vars.world.tile(3, 3);
        processor.setBlock(Blocks.worldProcessor, mindustry.game.Team.derelict);
        var logic = (LogicBlock.LogicBuild) processor.build;
        String unchanged = "set liquid @water\nprint \"@deep-water\"\n";
        for (var entry : seawater.entrySet()) {
            Floor from = entry.getKey().asFloor(), to = entry.getValue().asFloor();
            assertTrue(to.liquidDrop == from.liquidDrop && to.liquidMultiplier == from.liquidMultiplier
                && to.isLiquid == from.isLiquid && to.shallow == from.shallow && to.drownTime == from.drownTime
                && to.speedMultiplier == from.speedMultiplier && to.dragMultiplier == from.dragMultiplier
                && to.status == from.status && to.statusDuration == from.statusDuration,
                "T6: Water mechanics changed for " + to.name);
            tile.setFloor(from);
            tile.setOverlay(Blocks.spawn);
            String source = unchanged + "set terrain @" + from.name;
            logic.updateCode(source);
            Vars.state.rules.sector = preset.sector;
            preset.rules.get(Vars.state.rules);
            assertTrue(tile.floor() == from && source.equals(logic.code), "T6: Converted water outside generation");
            Vars.world.setGenerating(true);
            try {
                Vars.state.rules.sector = mindustry.content.Planets.serpulo.sectors.first();
                preset.rules.get(Vars.state.rules);
                assertTrue(tile.floor() == from && source.equals(logic.code), "T6: Converted water on Serpulo");
                Vars.state.rules.sector = preset.sector;
                preset.rules.get(Vars.state.rules);
                assertTrue(tile.floor() == to && tile.overlay() == Blocks.spawn, "T6: Lost floor or spawn on " + to.name);
                assertTrue((unchanged + "set terrain @" + to.name).equals(logic.code), "T6: Incorrect logic on " + to.name);
            } finally {
                Vars.world.setGenerating(false);
            }
        }
        System.out.println("[PASS] Test 6: Seawater mechanics, spawn overlays and campaign generation boundary");
    }

    private static void test7OrbitalReconstruction() {
        Vars.logic.reset();
        SectorPreset preset = Vars.content.sector("detuned-string-sky-ring-hub");
        SectorPreset city = Vars.content.sector("detuned-string-everlasting-city");
        var s = preset.sector;
        assertTrue(s.planet == city.planet && s.id == 92 && s.tile.corners.length == 0 && s.near().isEmpty(),
            "T7: the orbital sector must not replace a surface hex");
        assertTrue(findChild(city.techNode, preset) != null && preset.techNode.objectives.contains(o ->
            o instanceof mindustry.game.Objectives.SectorComplete complete && complete.preset == city),
            "T7: restoration must follow Everlasting City");
        assertTrue(!s.planet.generator.allowAcceleratorLanding(s) && preset.addStartingItems, "T7: accelerator bypass");
        s.clearInfo();
        Vars.world.loadSector(s);
        Vars.logic.play();
        assertTrue(Vars.state.rules.sector == s && Vars.world.width() == 144 && Team.sharded.core() != null,
            "T7: orbital landing failed");
        assertTrue(!s.isCaptured() && !s.isAttacked() && !s.hasEnemyBase() && !Vars.state.rules.waves,
            "T7: peaceful landing must not grant instant capture");
        int[] captures = {0};
        Events.on(EventType.SectorCaptureEvent.class, e -> {
            if (e.sector == s) captures[0]++;
        });
        Fi file = Vars.saveDirectory.child("sector-test-sky-ring-hub.msav");
        SaveIO.write(file);
        Vars.logic.reset();
        SaveIO.load(file);
        Vars.state.set(mindustry.core.GameState.State.playing);
        assertTrue(Vars.state.rules.sector == s && !s.isCaptured(), "T7: lost orbital sector on reload");
        var projector = Vars.world.build(84, 72);
        assertTrue(projector != null && projector.block == Blocks.forceProjector, "T7: missing repair target");
        var builder = UnitTypes.poly.create(Team.sharded);
        builder.set(projector);
        builder.add();
        builder.plans.add(new BuildPlan(85, 73)); // corner of the projector
        builder.plans.add(new BuildPlan(63, 69));
        builder.plans.add(new BuildPlan(76, 72));
        builder.plans.add(new BuildPlan(82, 71)); // decorative lamp
        Events.fire(EventType.Trigger.beforeGameUpdate);
        assertTrue(builder.plans.size == 1 && builder.plans.first().x == 82, "T7: protection must be local to repair equipment");
        Time.delta = 1f;
        // Drive the recovery timer directly. The desktop test supplies power through real nodes.
        projector.power.status = projector.efficiency = 1f;
        for (int i = 0; i < 240; i++) Events.fire(EventType.Trigger.update);
        projector.power.status = 0f;
        Events.fire(EventType.Trigger.update);
        projector.power.status = 1f;
        for (int i = 0; i < 299; i++) Events.fire(EventType.Trigger.update);
        assertTrue(!s.isCaptured() && captures[0] == 0, "T7: intermittent power counted as stable supply");
        for (int i = 0; i < 60; i++) Events.fire(EventType.Trigger.update);
        assertTrue(s.isCaptured() && captures[0] == 1, "T7: repair did not complete exactly once");
        builder.plans.add(new BuildPlan(84, 72));
        Events.fire(EventType.Trigger.beforeGameUpdate);
        assertTrue(builder.plans.size == 2, "T7: equipment still protected after repair");
        builder.remove();
        SaveIO.write(file);
        Vars.logic.reset();
        s.loadInfo();
        SaveIO.load(file);
        Vars.state.set(mindustry.core.GameState.State.playing);
        assertTrue(Vars.state.rules.sector == s && s.isCaptured() && captures[0] == 1, "T7: repair lost on reload");
        System.out.println("[PASS] Orbital landing, interrupted repair, single capture and save round-trip");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
