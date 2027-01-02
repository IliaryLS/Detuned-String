package detunedstring.content;

import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Log;
import detunedstring.DetunedStringMod;
import detunedstring.world.campaign.MoonTarget;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.Planets;
import mindustry.content.TechTree;
import mindustry.content.UnitTypes;
import mindustry.ctype.UnlockableContent;
import mindustry.game.Objectives;
import mindustry.type.ItemStack;
import mindustry.type.Planet;
import mindustry.type.SectorPreset;
import mindustry.type.UnitType;
import mindustry.world.Block;

/**
 * Grafts all researchable Detuned String items, liquids, buildable blocks, units, and the Chorda
 * campaign sectors into the vanilla Serpulo tech tree, and shares the complete tree with Chorda.
 */
public final class DetunedTechTree {
    private static boolean attached = false;
    private static int attachedModNodes = 0;

    private DetunedTechTree() {}

    public static int getAttachedModNodeCount() {
        return attachedModNodes;
    }

    public static void attach() {
        if (attached) return;
        TechTree.TechNode root = Planets.serpulo != null ? Planets.serpulo.techTree : null;
        if (root == null) {
            Log.warn("[@] Planets.serpulo.techTree is null during ContentInitEvent; skipping tech tree graft.",
                DetunedStringMod.MOD_NAME);
            return;
        }
        attached = true;
        attachedModNodes = 0;

        ObjectMap<UnlockableContent, TechTree.TechNode> index = new ObjectMap<>();
        root.each(n -> {
            if (n.content != null && !index.containsKey(n.content)) {
                index.put(n.content, n);
            }
        });

        // === Items & Liquids (7) ===
        attach(index, Liquids.water, liquid("steam-water"));
        attachChain(index, Items.thorium, item("crystal-thorium"), item("doralia"), liquid("liquid-doralian"));
        attach(index, Items.phaseFabric, item("entangle-operator"));
        attachChain(index, Items.surgeAlloy, item("einsteinium"), item("myriad-alloy"));

        // === Thermal, Heat, Liquid & Power (18) ===
        TechTree.TechNode boiler = attach(index, Blocks.steamGenerator, block("combustion-boiler"));
        TechTree.TechNode hx = attach(index, boiler, block("heat-exchanger"));
        attach(index, hx, block("steam-turbine-generator"));
        attach(index, hx, block("stirling-generator"));
        // Stirling engines already cost crystal thorium. Its first producer must stand alone.
        attachChain(index, Blocks.thoriumReactor, block("emagnetic-concentrator"),
            block("spc-thorium-reactor"), block("paradox-reactor"));

        attach(index, hx, block("infinite-heat-exchanger"));
        attach(index, hx, block("infinite-heat-releaser"));

        TechTree.TechNode pw = attach(index, hx, block("phonon-waveguide"));
        attach(index, pw, block("phonon-router"));
        attach(index, pw, block("phonon-transmitter"));

        attach(index, Blocks.thermalGenerator, block("thermal-steamgenerator"));
        TechTree.TechNode solar = attach(index, Blocks.thermalGenerator, block("solar-collector"));
        attach(index, Blocks.combustionGenerator, block("current-generator"));
        TechTree.TechNode tank = attach(index, solar, block("highpress-tank"));
        attach(index, tank, block("liquid-unloader"));
        attach(index, solar, block("copper-junction"));
        attach(index, solar, block("steam-router"));

        // === Crafting, Metallurgy & Drilling (6) ===
        attachChain(index, Blocks.phaseWeaver,
            block("atomic-transmutator"),
            block("doralian-melter"), block("phase-quench-smelter"));
        attach(index, block("atomic-transmutator"), block("resonance-transmutation-chamber"));
        attachChain(index, Blocks.laserDrill,
            block("radioactive-bore"),
            block("mantle-drill"));

        // === Entangle Logistics, Logic & Warp (8) ===
        TechTree.TechNode opSynth = attach(index, Blocks.microProcessor, block("operator-synthesizer"));
        TechTree.TechNode entCtrl = attach(index, opSynth, block("entangle-controller"));
        attach(index, entCtrl, block("quantum-processor"));

        attach(index, opSynth, block("entangle-conveyor"));
        TechTree.TechNode entVault = attach(index, opSynth, block("entangle-vault"));
        attach(index, entVault, block("entangle-anchor"));

        attachChain(index, block("operator-synthesizer"),
            block("warp-gate"),
            block("heavy-warp-gate"));

        // === Defense, Effect & Turrets (16) ===
        attachChain(index, Blocks.copperWall, block("lead-wall"),
            block("plastanium-wall-huge"),
            block("crystal-thorium-wall"),
            block("neat-crystal-thorium-wall"),
            block("ESalloy-wall-Iliary"));
        attach(index, Blocks.overdriveProjector, block("overdrive-compacted"));
        attachChain(index, Blocks.mendProjector,
            block("resonance"),
            block("station-radar"));
        attach(index, Blocks.wave, block("cutstream"));
        attach(index, Blocks.lancer, block("annealing"));
        attachChain(index, Blocks.ripple,
            block("peregrine"),
            block("meridian"));
        attachChain(index, block("annealing"),
            block("starweave"),
            block("sundial"),
            block("wasteland"),
            block("canticle"));

        // === Units & Unit Factories (24) ===
        attachChain(index, Blocks.payloadConveyor,
            block("payload-forward-conveyor"),
            block("payload-forward-router"));
        attachChain(index, Blocks.additiveReconstructor,
            block("spcific-reconstructor"),
            block("unlimited-assembler"));

        attachMobileCores(index);

        attach(index, UnitTypes.risso, unit("cyanonorm"));
        TechTree.TechNode wake = attach(index, UnitTypes.risso, unit("wake"));
        TechTree.TechNode flux = attach(index, wake, unit("flux"));
        TechTree.TechNode momentum = attach(index, flux, unit("momentum"));
        attach(index, momentum, unit("apex"));
        attach(index, momentum, unit("frontier"));

        TechTree.TechNode glint = attach(index, UnitTypes.flare, unit("glint"));
        TechTree.TechNode skim = attach(index, glint, unit("skim"));
        attach(index, skim, unit("equinox"));

        attach(index, UnitTypes.mega, unit("prelude"));
        attachChain(index, UnitTypes.mono,
            unit("plantago"),
            unit("centaurea"),
            unit("lilium"),
            unit("nelumbo"),
            unit("lycoris"));
        attachChain(index, UnitTypes.crawler,
            unit("mygalix"),
            unit("therap"));

        // === Chorda campaign and post-war reconstruction ===
        // Players must reach Broken Moon Islands via Serpulo's Interplanetary Accelerator
        Planet chorda = DetunedPlanets.chorda;
        // An explicit Accelerator.launchCandidates belongs to that block on *every* planet.
        if (chorda != null) {
            Planets.serpulo.launchCandidates.addUnique(chorda);
        }

        SectorPreset s1 = DetunedSectors.brokenMoonIslands;
        SectorPreset s2 = DetunedSectors.afterTheEbb;
        SectorPreset s3 = DetunedSectors.eclipseShoal;
        SectorPreset s4 = DetunedSectors.everlastingCity;
        if (s1 != null) {
            TechTree.TechNode n1 = attachRaw(index, root, s1, ItemStack.empty,
                Seq.with(new Objectives.Research(Blocks.interplanetaryAccelerator)), false);
            TechTree.TechNode n2 = attachRaw(index, n1, s2, ItemStack.empty,
                Seq.with(new Objectives.SectorComplete(s1)), false);
            TechTree.TechNode n3 = attachRaw(index, n2, s3, ItemStack.empty,
                Seq.with(new Objectives.SectorComplete(s2)), false);
            TechTree.TechNode city = attachRaw(index, n3, s4, ItemStack.empty,
                Seq.with(new Objectives.SectorComplete(s3)), false);
            attachRaw(index, city, DetunedSectors.skyRingHub, ItemStack.empty,
                Seq.with(new Objectives.SectorComplete(s4)), false);
        }

        // Share full vanilla Serpulo + Detuned String tech tree onto Chorda
        if (chorda != null) {
            chorda.techTree = root;
            root.addPlanet(chorda);
        }

        Log.info("[@] Attached @ mod nodes to Serpulo tech tree and shared onto Chorda.",
            DetunedStringMod.MOD_NAME, attachedModNodes);
    }

    private static void attachMobileCores(ObjectMap<UnlockableContent, TechTree.TechNode> index) {
        var shard = index.get(Blocks.coreShard);
        var aleph = mobileCore(index, shard, Blocks.coreShard, "aleph");
        var bet = mobileCore(index, aleph, Blocks.coreFoundation, "bet");
        mobileCore(index, bet, Blocks.coreNucleus, "gimel");

        Block marine = block("core-marine");
        var sea = attachRaw(index, shard, marine, marine.researchRequirements(),
            Seq.with(new Objectives.SectorComplete(DetunedSectors.brokenMoonIslands)), false);
        mobileCore(index, sea, marine, "breeze");
    }

    // Vehicles have no factory recipe. Research costs one set of parts for the paired core.
    private static TechTree.TechNode mobileCore(ObjectMap<UnlockableContent, TechTree.TechNode> index,
                                                TechTree.TechNode parent, Block core, String vehicle) {
        var node = attachRaw(index, parent, unit(vehicle), ItemStack.copy(core.requirements),
            Seq.with(new Objectives.SectorComplete(DetunedSectors.brokenMoonIslands)), false);
        if (core != parent.content) node.objectives.add(new Objectives.Research(core));
        return node;
    }

    private static void attachChain(ObjectMap<UnlockableContent, TechTree.TechNode> index,
                                    UnlockableContent anchor, UnlockableContent... chain) {
        TechTree.TechNode cur = index.get(anchor);
        for (UnlockableContent c : chain) {
            cur = attach(index, cur, c);
        }
    }

    private static TechTree.TechNode attach(ObjectMap<UnlockableContent, TechTree.TechNode> index,
                                            UnlockableContent anchor, UnlockableContent child) {
        return attach(index, anchor != null ? index.get(anchor) : null, child);
    }

    private static TechTree.TechNode attach(ObjectMap<UnlockableContent, TechTree.TechNode> index,
                                            TechTree.TechNode parent, UnlockableContent child) {
        if (child == null) return parent;
        if (index.containsKey(child)) return index.get(child);
        if (parent == null) return null;
        Objectives.Objective reward = child instanceof Block ? MoonTarget.forContent(child) : null;
        if (child == block("current-generator")) reward = new MoonTarget.EventReward(child, "land");
        if (child == unit("frontier")) reward = new MoonTarget.EventReward(child, "carrier");
        if (reward != null) {
            var node = attachRaw(index, parent, child, ItemStack.empty, null, false);
            // TechNode infers item dependencies from the recipe. These are free blueprints.
            node.objectives.clear();
            node.objectives.add(reward);
            return node;
        }

        var node = attachRaw(index, parent, child, child.researchRequirements(), null, false);
        if (child == block("unlimited-assembler")) {
            node.objectives.add(new Objectives.Research(unit("frontier")));
        } else if (!parent.content.name.startsWith(DetunedStringMod.MOD_NAME + "-")) {
            // Items stay available after the first landing. Ordinary units
            // require the captured factory, even when their parent is a vanilla unit.
            boolean factory = child instanceof UnitType && parent.content instanceof UnitType;
            Block entry = block(factory ? "spcific-reconstructor" : "current-generator");
            if (!node.objectives.contains(o -> o instanceof Objectives.Research r && r.content == entry)) {
                node.objectives.add(new Objectives.Research(entry));
            }
        }
        return node;
    }

    private static TechTree.TechNode attachRaw(ObjectMap<UnlockableContent, TechTree.TechNode> index,
                                               TechTree.TechNode parent, UnlockableContent child,
                                               ItemStack[] reqs,
                                               Seq<Objectives.Objective> objectives,
                                               boolean keepAlwaysUnlocked) {
        if (parent == null || child == null) return parent;
        if (index.containsKey(child)) return index.get(child);
        if (!keepAlwaysUnlocked) {
            child.alwaysUnlocked = false;
        }
        TechTree.TechNode node = new TechTree.TechNode(parent, child, reqs != null ? reqs : ItemStack.empty);
        if (objectives != null) {
            node.objectives.addAll(objectives);
        }
        index.put(child, node);
        attachedModNodes++;
        return node;
    }

    private static UnlockableContent item(String name) {
        return Vars.content.item(DetunedStringMod.name(name));
    }

    private static UnlockableContent liquid(String name) {
        return Vars.content.liquid(DetunedStringMod.name(name));
    }

    private static Block block(String name) {
        return Vars.content.block(DetunedStringMod.name(name));
    }

    private static UnlockableContent unit(String name) {
        return Vars.content.unit(DetunedStringMod.name(name));
    }
}
