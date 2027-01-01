package detunedstring.content;

import mindustry.Vars;
import mindustry.content.StatusEffects;

import static detunedstring.DetunedStringMod.name;

/** Install after JSON opposites have registered both directions of each pair. */
public final class Embrittlement {
    private Embrittlement() {}

    public static void install() {
        var annealed = Vars.content.statusEffect(name("annealed"));
        var brittle = Vars.content.statusEffect(name("embrittled"));
        var freezing = StatusEffects.freezing;
        // Only a new freeze on hot armor quenches it. Keep the reverse transition.
        annealed.trans(freezing, (unit, entry, duration) -> {
            if (duration <= 0f) return;
            if (entry.time <= 0f || unit.isImmune(brittle)) {
                // Fall back to v160.8's ordinary half-duration opposite reaction.
                entry.time -= duration * 0.5f;
                if (entry.time <= 0f) entry.set(freezing, duration);
                return;
            }
            // Replace the active entry in place so no intermediate freeze can
            // react with another status. Keep same-tick sensors in sync as well.
            entry.set(brittle, duration);
            unit.statusBits().clear(annealed.id);
            unit.statusBits().clear(freezing.id);
            unit.statusBits().set(brittle.id);
            brittle.applied(unit, duration, false);
        });
    }
}
