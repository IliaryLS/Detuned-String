package detunedstring.content;

import arc.func.Boolf;
import arc.util.Reflect;
import arc.struct.Seq;
import arc.util.Log;
import detunedstring.DetunedStringMod;
import mindustry.Vars;
import mindustry.ui.fragments.PlacementFragment;
import mindustry.world.Block;

/** Applies the AtomicStates palette order to the placement menu and its hotkey list only. */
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
        new AnchorGroup("liquid-router", "steam-router", "liquid-unloader"),
        new AnchorGroup("liquid-tank", "highpress-tank"),

        // power
        new AnchorGroup("combustion-generator", "current-generator"),
        new AnchorGroup("steam-generator", "steam-turbine-generator"),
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

    private DetunedBlockOrder() {}

    public static void install(PlacementFragment menu) {
        // v160.8 builds both lists using Seq.selectFrom. Never reorder the content registry:
        // GlobalVars, save mappings and other mods all depend on its assigned IDs.
        if (menu == null) return;
        try {
            for (String field : new String[]{"returnArray", "returnArray2"}) {
                Seq<Block> list = Reflect.get(PlacementFragment.class, menu, field);
                // Leave custom lists from other mods intact.
                if (list.getClass() == Seq.class) {
                    Reflect.set(PlacementFragment.class, menu, field, new MenuBlocks());
                }
            }
        } catch (RuntimeException e) {
            Log.warn("[@] Placement menu ordering unavailable: @", DetunedStringMod.MOD_NAME, e);
        }
    }

    private static class MenuBlocks extends Seq<Block> {
        @Override
        public Seq<Block> selectFrom(Seq<Block> source, Boolf<Block> filter) {
            super.selectFrom(source, filter);
            if (source != Vars.content.blocks()) return this;
            for (AnchorGroup group : ANCHORS) {
                Block anchor = Vars.content.block(group.anchorName);
                int at = indexOf(anchor, true);
                if (at < 0) continue;
                for (String name : group.modShortNames) {
                    Block block = Vars.content.block(DetunedStringMod.name(name));
                    int pos = indexOf(block, true);
                    if (pos < 0) continue; // hidden, locked or in another category
                    remove(pos);
                    if (pos < at) at--;
                    insert(++at, block);
                }
            }
            return this;
        }
    }
}
