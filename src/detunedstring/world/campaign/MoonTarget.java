package detunedstring.world.campaign;

import arc.Core;
import detunedstring.DetunedStringMod;
import mindustry.Vars;
import mindustry.ctype.UnlockableContent;
import mindustry.game.Objectives;
import mindustry.world.Block;

import java.util.List;

/** Stable map coordinates, shared by the tech tree, the battle and the player's target list. */
public record MoonTarget(int x, int y, String block, String supply, String flag) implements Objectives.Objective {
    private MoonTarget(int x, int y, String block, String supply) {
        this(x, y, block, supply, "detuned-string-moon-" + x + "-" + y);
    }

    // In the order of the survey in #15. The order of attack is entirely up to the player.
    public static final List<MoonTarget> all = List.of(
        new MoonTarget(363,  48, "atomic-transmutator", "thorium"),
        new MoonTarget(195, 103, "annealing", "thorium"),
        new MoonTarget(275, 126, "overdrive-compacted", "thorium"),
        new MoonTarget(264, 168, "operator-synthesizer", "phase"),
        new MoonTarget(201, 172, "payload-forward-conveyor", "payload"),
        new MoonTarget(466, 181, "resonance", "steam"),
        new MoonTarget(378, 191, "combustion-boiler", "heat"),
        new MoonTarget(535, 217, "cutstream", "thorium"),
        new MoonTarget(135, 235, "radioactive-bore", "bore"),
        new MoonTarget(531, 261, "spcific-reconstructor", "steam"),
        new MoonTarget(222, 277, "thermal-steamgenerator", "geo"),
        new MoonTarget(249, 301, "lead-wall", "wall"),
        new MoonTarget(297, 320, "peregrine", "missiles"),
        new MoonTarget(426, 340, "emagnetic-concentrator", "concentrate"),
        new MoonTarget(372, 389, "solar-collector", "sun")
    );

    public static MoonTarget forContent(UnlockableContent content) {
        for (MoonTarget target : all) if (target.reward() == content) return target;
        return null;
    }

    public Block reward() {
        return Vars.content.block(DetunedStringMod.name(block));
    }

    // The host's vanilla research record survives loss of the sector, and is reset with research.
    @Override public boolean complete() {
        return reward().unlockedHost();
    }

    @Override public String display() {
        return Core.bundle.format("detuned-string.moon.require", x, y);
    }

    /** The landing and carrier events have no manual research path, even with a full core. */
    public record EventReward(UnlockableContent content, String key) implements Objectives.Objective {
        @Override public boolean complete() { return content.unlockedHost(); }
        @Override public String display() { return Core.bundle.get("detuned-string.moon." + key); }
    }
}
