package detunedstring.content;

import arc.struct.ObjectMap;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Log;
import detunedstring.DetunedStringMod;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.world.Block;

/**
 * Interleaves Detuned String buildable blocks directly after matching vanilla anchor blocks
 * in Vars.content.blocks() (which PlacementFragment.getByCategory() preserves).
 *
 * Runs inside ContentInitEvent — after ContentLoader.loadColors() has already populated
 * vanilla mapColors — and re-syncs Block.id deterministically for every slot while keeping
 * Blocks.air at index 0. Saves/maps remap blocks by name, not numeric ID.
 */
public final class DetunedBlockOrder {
    private static final class AnchorGroup {
        final String anchorName;
        final String[] modShortNames;

        AnchorGroup(String anchorName, String... modShortNames) {
            this.anchorName = anchorName;
            this.modShortNames = modShortNames;
        }
    }

    private static final AnchorGroup[] ANCHORS = {
        // turret
        new AnchorGroup("tsunami", "cutstream"),
        new AnchorGroup("ripple", "wasteland"),
        new AnchorGroup("meltdown", "annealing"),
        new AnchorGroup("foreshadow", "sundial", "starweave", "canticle", "peregrine", "meridian"),

        // production
        new AnchorGroup("oil-extractor", "solar-collector", "thermal-steamgenerator"),
        new AnchorGroup("blast-drill", "mantle-drill"),

        // distribution
        new AnchorGroup("plastanium-conveyor", "entangle-conveyor"),
        new AnchorGroup("mass-driver", "entangle-anchor", "entangle-vault"),

        // liquid
        new AnchorGroup("liquid-junction", "copper-junction"),
        new AnchorGroup("liquid-router", "steam-router"),
        new AnchorGroup("liquid-tank", "highpress-tank"),

        // power
        new AnchorGroup("combustion-generator", "current-generator"),
        new AnchorGroup("differential-generator", "stirling-generator"),
        new AnchorGroup("thorium-reactor", "spc-thorium-reactor"),
        new AnchorGroup("impact-reactor", "paradox-reactor"),

        // defense
        new AnchorGroup("copper-wall-large", "lead-wall"),
        new AnchorGroup("plastanium-wall-large", "plastanium-wall-huge"),
        new AnchorGroup("thorium-wall-large", "crystal-thorium-wall", "neat-crystal-thorium-wall"),
        new AnchorGroup("surge-wall-large", "ESalloy-wall-Iliary"),

        // crafting
        new AnchorGroup("surge-smelter", "phase-quench-smelter"),
        new AnchorGroup("phase-weaver",
            "emagnetic-concentrator", "radioactive-bore", "doralian-melter",
            "atomic-transmutator", "resonance-transmutation-chamber"),
        new AnchorGroup("disassembler",
            "combustion-boiler", "heat-exchanger", "infinite-heat-exchanger", "infinite-heat-releaser",
            "phonon-transmitter", "phonon-router", "phonon-waveguide"),

        // units
        new AnchorGroup("payload-conveyor", "payload-forward-conveyor"),
        new AnchorGroup("payload-router", "payload-forward-router"),
        new AnchorGroup("payload-mass-driver", "warp-gate", "heavy-warp-gate"),
        new AnchorGroup("tetrative-reconstructor", "spcific-reconstructor", "unlimited-assembler"),

        // effect
        new AnchorGroup("mend-projector", "resonance"),
        new AnchorGroup("overdrive-dome", "overdrive-compacted"),
        new AnchorGroup("force-projector", "station-radar"),
        new AnchorGroup("core-nucleus", "core-detector", "core-marine"),

        // logic
        new AnchorGroup("hyper-processor", "quantum-processor", "entangle-controller", "operator-synthesizer")
    };

    private static boolean applied = false;

    private DetunedBlockOrder() {}

    public static void apply() {
        if (applied || Vars.content == null) return;
        Seq<Block> blocks = Vars.content.blocks();
        if (blocks == null || blocks.isEmpty()) return;
        applied = true;

        ObjectMap<String, Block> byShortName = new ObjectMap<>();
        ObjectSet<Block> toMove = new ObjectSet<>();
        for (AnchorGroup g : ANCHORS) {
            for (String shortName : g.modShortNames) {
                Block mb = Vars.content.block(DetunedStringMod.name(shortName));
                if (mb != null && toMove.add(mb)) {
                    byShortName.put(shortName, mb);
                }
            }
        }

        if (toMove.isEmpty()) return;

        blocks.removeAll(toMove::contains);

        int placed = 0;
        for (AnchorGroup g : ANCHORS) {
            int anchorIdx = blocks.indexOf(b -> b != null && g.anchorName.equals(b.name));
            if (anchorIdx < 0) {
                Log.warn("[@] Vanilla anchor block '@' not found; appending mod group to end.", DetunedStringMod.MOD_NAME, g.anchorName);
                for (String shortName : g.modShortNames) {
                    Block mb = byShortName.get(shortName);
                    if (mb != null) {
                        blocks.add(mb);
                        placed++;
                    }
                }
                continue;
            }
            int insertPos = anchorIdx + 1;
            for (String shortName : g.modShortNames) {
                Block mb = byShortName.get(shortName);
                if (mb != null) {
                    blocks.insert(insertPos++, mb);
                    placed++;
                }
            }
        }

        // Guarantee Blocks.air remains at index 0
        if (blocks.first() != Blocks.air) {
            blocks.remove(Blocks.air, true);
            blocks.insert(0, Blocks.air);
        }

        // Re-sync Block.id for every slot deterministically
        for (int i = 0; i < blocks.size; i++) {
            Block b = blocks.get(i);
            if (b != null) {
                b.id = (short) i;
            }
        }

        Log.info("[@] Interleaved @ mod blocks after vanilla anchors (total blocks=@).", DetunedStringMod.MOD_NAME, placed, blocks.size);
    }
}
