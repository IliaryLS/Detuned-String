package detunedstring.entities.abilities;

import arc.Core;
import arc.scene.ui.layout.Table;
import arc.util.Strings;
import arc.util.Tmp;
import detunedstring.type.SubmarineUnitType;
import detunedstring.world.water.WaterSurface;
import mindustry.Vars;
import mindustry.ai.types.CommandAI;
import mindustry.entities.abilities.Ability;
import mindustry.entities.abilities.MoveEffectAbility;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.StatusEffect;
import mindustry.type.UnitType;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import static detunedstring.DetunedStringMod.name;
import static detunedstring.type.SubmarineUnitType.dive;

/** The native ability slot is saved and synchronized. Zero is surfaced, including
 * old MoveEffectAbility saves. Combat dives use team ID + 1. Launches use a
 * positive tile index or negative vehicle ID, both offset by one to reserve zero. */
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
        if (type instanceof SubmarineUnitType sub && sub.diveOnLaunch) return;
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
        return a != null && (launchOnly(unit) ? unit.spawnedByCore && a.data != 0 : a.data == unit.team.id + 1);
    }

    private static boolean launchOnly(Unit unit) {
        return unit.type instanceof SubmarineUnitType type && type.diveOnLaunch;
    }

    public static void launch(Unit unit) {
        if (!launchOnly(unit) || !unit.spawnedByCore || Vars.net.client()) return;
        Tile tile = unit.tileOn();
        DiveAbility a = state(unit);
        if (a != null && WaterSurface.water(tile) && tile.build instanceof CoreBuild home
            && home.team == unit.team && ((CoreBlock)home.block).unitType == unit.type) {
            a.data = tile.array() + 1;
        }
    }

    public static void launchFromMcv(Unit unit, Unit mcv) {
        if (!launchOnly(unit)) return;
        DiveAbility a = state(unit);
        if (a != null) a.data = -(mcv.id + 1);
    }

    private boolean leaving(Unit unit) {
        if (data > 0) return launchCore(unit) != null;
        Unit ship = Groups.unit.getByID(-(int)data - 1);
        return ship != null && ship.isValid() && ship.team == unit.team
            && unit.within(ship, (unit.hitSize + ship.hitSize) / 2f);
    }

    public static CoreBuild launchCore(Unit unit) {
        if (!unit.spawnedByCore || !launchOnly(unit)) return null;
        DiveAbility a = state(unit);
        if (a == null || a.data <= 0) return null;
        int index = (int)a.data - 1;
        if (index < 0 || index >= Vars.world.width() * Vars.world.height()) return null;
        Tile tile = Vars.world.tiles.geti(index);
        if (!(tile.build instanceof CoreBuild home) || home.team != unit.team
            || ((CoreBlock)home.block).unitType != unit.type) return null;
        // Keep the exit open until the trailing edge clears all four foundation tiles.
        unit.hitboxTile(Tmp.r1);
        home.hitbox(Tmp.r2);
        return Tmp.r1.overlaps(Tmp.r2) ? home : null;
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
        if (launchOnly(unit)) {
            // No manual stance or combat multipliers for the support submarine.
            if (!Vars.net.client() && data != 0 && (!unit.spawnedByCore || !leaving(unit))) data = 0;
            if (submerged(unit)) unit.splashTimer = 0f;
            else super.update(unit);
            return;
        }
        CommandAI ai = unit.controller() instanceof CommandAI c ? c : null;
        if (!Vars.net.client()) {
            // A pilot holds the trigger across torpedo reloads. Never turn this
            // temporary input into a persistent stance when control returns to RTS.
            boolean requested = ai != null ? ai.hasStance(dive) : unit.isPlayer() && unit.isShooting();
            boolean enabled = requested && unit.isValid()
                && (data == 0 || data == unit.team.id + 1) && WaterSurface.deep(unit.tileOn());
            data = enabled ? unit.team.id + 1 : 0;
            if (enabled) {
                if (!detected(unit)) unit.apply(diving, 80f);
            } else {
                if (ai != null && requested) ai.disableStance(dive);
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
