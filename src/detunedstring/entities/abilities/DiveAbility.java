package detunedstring.entities.abilities;

import arc.Core;
import arc.scene.ui.layout.Table;
import arc.util.Strings;
import detunedstring.type.SubmarineUnitType;
import detunedstring.world.water.WaterSurface;
import mindustry.Vars;
import mindustry.ai.types.CommandAI;
import mindustry.entities.abilities.Ability;
import mindustry.entities.abilities.MoveEffectAbility;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.type.StatusEffect;
import mindustry.type.UnitType;

import static detunedstring.DetunedStringMod.name;
import static detunedstring.type.SubmarineUnitType.dive;

/** The native ability data slot is saved and synchronized. 0 is surfaced (including
 * the old MoveEffectAbility saves), team ID + 1 is a confirmed dive for that team. */
public class DiveAbility extends MoveEffectAbility {
    private transient StatusEffect diving, echoing;

    public DiveAbility() {
        display = true;
    }

    @Override public String getBundle() { return "ability.detuned-string-dive"; }

    @Override public void addStats(Table table) {
        super.addStats(table);
        table.add(Core.bundle.format(getBundle() + ".speed", Strings.autoFixed(diving.speedMultiplier * 100f, 1)));
        table.row();
        table.add(Core.bundle.format(getBundle() + ".damage", Strings.autoFixed(100f / diving.healthMultiplier, 1)));
    }

    @Override
    public void init(UnitType type) {
        diving = Vars.content.statusEffect(name("diving"));
        echoing = Vars.content.statusEffect(name("echoing"));
        // Echoing is reactive. Only an active dive can receive a sonar contact.
        diving.trans(echoing, (unit, entry, duration) -> {
            if (!Vars.net.client() && submerged(unit)) entry.set(echoing, duration);
        });
    }

    private static DiveAbility state(Unit unit) {
        if (unit.type instanceof SubmarineUnitType) {
            for (Ability a : unit.abilities) if (a instanceof DiveAbility d) return d;
        }
        return null;
    }

    public static boolean submerged(Unit unit) {
        DiveAbility a = state(unit);
        return a != null && a.data == unit.team.id + 1;
    }

    public static boolean detected(Unit unit) {
        DiveAbility a = state(unit);
        return a != null && unit.getDuration(a.echoing) > 0f;
    }

    public static boolean hidden(Unit unit, Team viewer) {
        return unit.team != viewer && submerged(unit) && !detected(unit);
    }

    @Override
    public void update(Unit unit) {
        CommandAI ai = unit.controller() instanceof CommandAI c ? c : null;
        if (!Vars.net.client()) {
            boolean enabled = ai != null && ai.hasStance(dive) && unit.isValid()
                && (data == 0 || data == unit.team.id + 1) && WaterSurface.deep(unit.tileOn());
            data = enabled ? unit.team.id + 1 : 0;
            if (enabled) {
                if (!detected(unit)) unit.apply(diving, 80f);
            } else {
                if (ai != null && ai.hasStance(dive)) ai.disableStance(dive);
                if (unit.getDuration(diving) > 0f) unit.unapply(diving);
            }
        } else if (ai != null && ai.hasStance(dive) != submerged(unit)) {
            // v160.8 readController only sets incoming stance bits. Reconcile the
            // local button after the server clears a dive on shoals or takeover.
            ai.setStance(dive, submerged(unit));
        }
        // Replace the large, centered surface splash with the submerged wake.
        if (submerged(unit)) unit.splashTimer = 0f;
        else super.update(unit);
    }
}
