package detunedstring.content;

import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Log;
import detunedstring.DetunedStringMod;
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
import mindustry.world.blocks.campaign.Accelerator;

/**
 * Grafts all researchable Detuned String items, liquids, buildable blocks, units, and the 4 Chorda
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

        // === Thermal, Heat, Liquid & Power (16) ===
        TechTree.TechNode boiler = attach(index, Blocks.steamGenerator, block("combustion-boiler"));
        TechTree.TechNode hx = attach(index, boiler, block("heat-exchanger"));
        TechTree.TechNode stirling = attach(index, hx, block("stirling-generator"));
        attach(index, stirling, block("emagnetic-concentrator"));

        attach(index, hx, block("infinite-heat-exchanger"));
        attach(index, hx, block("infinite-heat-releaser"));

        TechTree.TechNode pw = attach(index, hx, block("phonon-waveguide"));
        attach(index, pw, block("phonon-router"));
        attach(index, pw, block("phonon-transmitter"));

        attach(index, Blocks.thermalGenerator, block("thermal-steamgenerator"));
        attach(index, Blocks.thermalGenerator, block("solar-collector"));
        attach(index, Blocks.combustionGenerator, block("current-generator"));
        attach(index, Blocks.thoriumReactor, block("spc-thorium-reactor"));
        attach(index, Blocks.impactReactor, block("paradox-reactor"));
        attach(index, Blocks.liquidTank, block("highpress-tank"));
        attach(index, Blocks.liquidTank, block("copper-junction"));
        attach(index, Blocks.liquidTank, block("steam-router"));

        // === Crafting, Metallurgy & Drilling (6) ===
        attachChain(index, Blocks.phaseWeaver,
            block("atomic-transmutator"),
            block("resonance-transmutation-chamber"),
            block("doralian-melter"));
        attach(index, Blocks.surgeSmelter, block("phase-quench-smelter"));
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

        attachChain(index, Blocks.massDriver,
            block("warp-gate"),
            block("heavy-warp-gate"));

        // === Defense, Effect & Turrets (16) ===
        attach(index, Blocks.copperWall, block("lead-wall"));
        attachChain(index, Blocks.plastaniumWallLarge,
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
        attachChain(index, Blocks.spectre,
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

        attach(index, Blocks.coreShard, unit("aleph"));
        attach(index, Blocks.coreFoundation, unit("bet"));
        attach(index, Blocks.coreNucleus, unit("gimel"));

        attach(index, UnitTypes.risso, unit("cyanonorm"));
        TechTree.TechNode wake = attach(index, UnitTypes.risso, unit("wake"));
        TechTree.TechNode flux = attach(index, wake, unit("flux"));
        TechTree.TechNode momentum = attach(index, flux, unit("momentum"));
        attach(index, momentum, unit("apex"));
        attach(index, momentum, unit("frontier"));

        TechTree.TechNode glint = attach(index, UnitTypes.flare, unit("glint"));
        attach(index, glint, unit("skim"));
        attach(index, glint, unit("equinox"));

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

        // === Chorda Campaign Sectors (4) ===
        // Players must reach Broken Moon Islands via Serpulo's Interplanetary Accelerator
        Planet chorda = DetunedPlanets.chorda;
        if (chorda != null) {
            if (!Planets.serpulo.launchCandidates.contains(chorda)) {
                Planets.serpulo.launchCandidates.add(chorda);
            }
            if (Blocks.interplanetaryAccelerator instanceof Accelerator acc
                && acc.launchCandidates != null
                && !acc.launchCandidates.contains(chorda)) {
                acc.launchCandidates.add(chorda);
            }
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
            attachRaw(index, n3, s4, ItemStack.empty,
                Seq.with(new Objectives.SectorComplete(s3)), false);
        }

        // Share full vanilla Serpulo + Detuned String tech tree onto Chorda
        if (chorda != null) {
            chorda.techTree = root;
            root.addPlanet(chorda);
        }

        Log.info("[@] Attached @ mod nodes to Serpulo tech tree and shared onto Chorda.",
            DetunedStringMod.MOD_NAME, attachedModNodes);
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
        ItemStack[] reqs = child.researchRequirements();
        if (reqs == null) reqs = ItemStack.empty;

        // Every first Mod node attached directly under a vanilla node requires landing on Broken Moon Islands.
        Seq<Objectives.Objective> objectives = null;
        boolean parentIsVanilla = parent.content != null && parent.content.name != null
            && !parent.content.name.startsWith(DetunedStringMod.MOD_NAME + "-");
        if (parentIsVanilla && !(child instanceof SectorPreset) && DetunedSectors.brokenMoonIslands != null) {
            objectives = Seq.with(new Objectives.OnSector(DetunedSectors.brokenMoonIslands));
        }

        return attachRaw(index, parent, child, reqs, objectives, false);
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

    private static UnlockableContent block(String name) {
        return Vars.content.block(DetunedStringMod.name(name));
    }

    private static UnlockableContent unit(String name) {
        return Vars.content.unit(DetunedStringMod.name(name));
    }
}
