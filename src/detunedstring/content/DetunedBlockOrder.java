package detunedstring.content;

import arc.struct.IntSeq;
import arc.struct.ObjectIntMap;
import arc.struct.Seq;
import arc.util.Log;
import detunedstring.DetunedStringMod;
import mindustry.Vars;
import mindustry.world.Block;

/**
 * Applies curated in-category ordering for Detuned String blocks in Vars.content.blocks().
 * Because Mods$1LoadRun sorts JSON files by bare filename (ignoring subdirectories) and
 * PlacementFragment.getByCategory() preserves Vars.content.blocks() order, reordering
 * only our own mod's slots and re-syncing Block.id keeps vanilla/third-party IDs untouched
 * while presenting a clean, progression-grouped build menu.
 */
public final class DetunedBlockOrder {
    private static final String[] ORDERED_NAMES = {
        // turret
        "cutstream",
        "annealing",
        "sundial",
        "starweave",
        "wasteland",
        "canticle",
        "peregrine",
        "meridian",

        // production
        "solar-collector",
        "thermal-steamgenerator",
        "mantle-drill",

        // distribution
        "entangle-conveyor",
        "entangle-anchor",
        "entangle-vault",

        // liquid
        "copper-junction",
        "steam-router",
        "highpress-tank",

        // power
        "current-generator",
        "stirling-generator",
        "spc-thorium-reactor",
        "paradox-reactor",

        // defense
        "lead-wall",
        "plastanium-wall-huge",
        "crystal-thorium-wall",
        "neat-crystal-thorium-wall",
        "ESalloy-wall-Iliary",

        // crafting — heat & steam
        "combustion-boiler",
        "heat-exchanger",
        "infinite-heat-exchanger",
        "infinite-heat-releaser",
        // crafting — phonon transfer
        "phonon-transmitter",
        "phonon-router",
        "phonon-waveguide",
        // crafting — nuclear / metallurgy / doralia / transmutation
        "emagnetic-concentrator",
        "radioactive-bore",
        "doralian-melter",
        "phase-quench-smelter",
        "atomic-transmutator",
        "resonance-transmutation-chamber",

        // units
        "payload-forward-conveyor",
        "payload-forward-router",
        "warp-gate",
        "heavy-warp-gate",
        "spcific-reconstructor",
        "unlimited-assembler",

        // effect
        "station-radar",
        "overdrive-compacted",
        "resonance",
        "core-detector",
        "core-marine",

        // logic
        "quantum-processor",
        "entangle-controller",
        "operator-synthesizer"
    };

    private static final ObjectIntMap<String> rankMap = new ObjectIntMap<>();

    static {
        for (int i = 0; i < ORDERED_NAMES.length; i++) {
            rankMap.put(DetunedStringMod.name(ORDERED_NAMES[i]), i);
        }
    }

    private DetunedBlockOrder() {}

    public static void apply() {
        if (Vars.content == null) return;
        Seq<Block> blocks = Vars.content.blocks();
        if (blocks == null || blocks.isEmpty()) return;

        String prefix = DetunedStringMod.MOD_NAME + "-";
        IntSeq slots = new IntSeq();
        Seq<Block> modBlocks = new Seq<>();
        ObjectIntMap<Block> originalIndex = new ObjectIntMap<>();

        for (int i = 0; i < blocks.size; i++) {
            Block b = blocks.get(i);
            if (b != null && b.name != null && b.name.startsWith(prefix)) {
                slots.add(i);
                modBlocks.add(b);
                originalIndex.put(b, i);
            }
        }

        if (modBlocks.size <= 1) return;

        modBlocks.sort((a, b) -> {
            int ra = rankMap.get(a.name, Integer.MAX_VALUE);
            int rb = rankMap.get(b.name, Integer.MAX_VALUE);
            if (ra != rb) return Integer.compare(ra, rb);
            return Integer.compare(originalIndex.get(a, 0), originalIndex.get(b, 0));
        });

        for (int k = 0; k < slots.size; k++) {
            int slotIndex = slots.get(k);
            Block b = modBlocks.get(k);
            blocks.set(slotIndex, b);
            b.id = (short) slotIndex;
        }

        Log.info("[@] Applied curated build-menu ordering across @ mod blocks.", DetunedStringMod.MOD_NAME, modBlocks.size);
    }
}
