package detunedstring.world.campaign;

import arc.Core;
import arc.math.Rand;
import arc.struct.Seq;
import arc.struct.StringMap;
import detunedstring.world.mcv.McvAttack;
import mindustry.content.UnitTypes;
import mindustry.entities.Units;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.gen.Unit;
import mindustry.type.Sector;

import java.util.List;

import static detunedstring.DetunedStringMod.name;
import static mindustry.Vars.*;

/** Optional Chorda border raids. Neither the native invasion waves nor the passage record own these ships. */
public final class SeaRaids {
    private static final String option = name("chorda-sea-raids");
    private static final String lastTurn = option + "-turn";
    private static final String coast = option + "-coast";
    private static final String[] ships = {option + "-lead", option + "-escort"};
    private static final String bundle = "detuned-string.fleet.";

    private SeaRaids() {}

    public static boolean enabled() {
        return Core.settings.getBool(option, false);
    }

    public static void setEnabled(boolean value) {
        Core.settings.put(option, value);
        if (!value) {
            for (Sector s : content.planet(name("chorda")).sectors) Core.settings.remove(warning(s));
        }
    }

    private static String warning(Sector sector) {
        return option + "-warning-" + sector.id;
    }

    private static boolean pending(Sector s) {
        return s.save != null && s.save.meta != null && Core.settings.getLong(warning(s), -1L) == s.save.meta.timestamp;
    }

    private static boolean active(StringMap tags) {
        return tags.containsKey(ships[0]) || tags.containsKey(ships[1]);
    }

    static String passageText() {
        String clear = Core.bundle.format(bundle + "clear", state.getSector().id);
        return active(state.rules.tags) ? clear + "\n[scarlet]" + Core.bundle.get(bundle + "raids") + "[]" : clear;
    }

    public static boolean threatened(Sector s) {
        if (s.isBeingPlayed()) return active(state.rules.tags) || pending(s);
        return s.save != null && s.save.meta != null && (active(s.save.meta.rules.tags) || pending(s));
    }

    private static boolean occupied(Sector s) {
        if (s.tile.tiles.length == 0) return false;
        if (FleetSea.cleared(s)) return !s.isBeingPlayed() || Groups.unit.contains(SeaRaids::defender);
        return s.hasBase() && s.isCaptured();
    }

    private static boolean defender(Unit u) {
        return u.team == state.rules.defaultTeam && u.isValid() && u.health > 0f && !u.spawnedByCore
            && FleetPlans.oceanGoing(u.type);
    }

    // Cache the wet edges with the sector itself. Never open or modify another
    // world's map to roll an invasion. Recheck its actual rim on arrival.
    static void index() {
        Sector at = FleetPlans.currentBase();
        if (at == null) return;
        var edges = new StringBuilder("|");
        if (occupied(at)) {
            at.near(n -> {
                if (n.preset == null && SeaExit.find(at, n) != null) edges.append(n.id).append('|');
            });
        }
        state.rules.tags.put(coast, edges.toString());
    }

    static Seq<Sector> approaches(Sector at, SeaChart chart) {
        var result = new Seq<Sector>();
        if (!occupied(at)) return result;
        String edges = at.isBeingPlayed() || at.save == null || at.save.meta == null ? null : at.save.meta.rules.tags.get(coast);
        at.near(n -> {
            if (n.preset != null || chart.kind(n) != SeaChart.Kind.unknown || "fighting".equals(FleetSea.status(n))) return;
            if (at.isBeingPlayed() ? SeaExit.find(at, n) != null : edges == null || edges.contains("|" + n.id + "|")) {
                result.add(n);
            }
        });
        return result;
    }

    static void turn() {
        Sector here = FleetPlans.currentBase();
        if (!enabled() || here == null || state.isPaused()) return;
        int turn = universe.turn();
        if (Core.settings.getInt(lastTurn, -1) == turn) return;
        Core.settings.put(lastTurn, turn);
        var rand = new Rand(((long)here.planet.sectorSeed << 32) ^ turn);
        if (!rand.chance(.25)) return;
        var chart = FleetVoyages.current().plans.chart();
        var targets = here.planet.sectors.select(s -> !threatened(s) && approaches(s, chart).any()
            && (s == here || s.save != null && s.save.meta != null));
        if (targets.isEmpty()) return;
        Sector target = targets.random(rand);
        if (target == here) {
            attack(here, chart);
        } else {
            // Only the warning is global. Bind it to the exact save, so a new
            // settlement in the same sector never inherits an old attack.
            Core.settings.put(warning(target), target.save.meta.timestamp);
            notice("raidwarn", target.name());
        }
    }

    private static void attack(Sector at, SeaChart chart) {
        var team = state.rules.waveTeam;
        var group = List.of(UnitTypes.minke, UnitTypes.risso);
        if (team == state.rules.defaultTeam || active(state.rules.tags)
            || group.stream().anyMatch(type -> type.isBanned() || !Units.canCreate(team, type))) return;
        for (Sector source : approaches(at, chart).shuffle()) {
            SeaExit gate = SeaExit.find(at, source);
            var sites = gate.landingSites(group);
            if (sites.isEmpty()) continue;
            for (int i = 0; i < group.size(); i++) {
                Unit u = group.get(i).create(team);
                u.set(sites.get(i));
                u.rotation = (gate.side() * 60f + 180f) % 360f;
                u.controller(new RaidAI());
                u.add();
                state.rules.tags.put(ships[i], Integer.toString(u.id));
            }
            if (!headless) {
                if (FleetSea.active()) state.rules.mission = passageText();
                notice("raidstart", at.name(), Core.bundle.get(bundle + "dir" + gate.side()));
            }
            return;
        }
    }

    static void arrive(FleetPlans plans) {
        Sector here = plans.origin;
        if (enabled() && pending(here) && plans.active() && !state.isPaused()) {
            Core.settings.remove(warning(here));
            attack(here, plans.chart());
        }
    }

    static void update() {
        var tags = state.rules.tags;
        if (!active(tags)) return;
        boolean withdraw = FleetSea.active() && !Groups.unit.contains(SeaRaids::defender);
        // The .msav owns the actual units and their HP. Resolve only the original
        // IDs, including after a rule change resets AI. Never replace a casualty.
        for (int i = 0; i < ships.length; i++) {
            String key = ships[i];
            if (!tags.containsKey(key)) continue;
            Unit u = Groups.unit.getByID(tags.getInt(key, -1));
            if (u == null || !u.isValid() || u.health <= 0f || u.team != state.rules.waveTeam
                || u.type != (i == 0 ? UnitTypes.minke : UnitTypes.risso)) {
                tags.remove(key);
            } else if (withdraw) {
                u.remove();
                tags.remove(key);
            } else if (!(u.controller() instanceof RaidAI)) {
                u.controller(new RaidAI());
            }
        }
        if (!active(tags) && !headless) {
            if (FleetSea.active()) state.rules.mission = passageText();
            notice("raidend", state.getSector().name());
        }
    }

    private static void notice(String key, Object... args) {
        if (!headless) ui.hudfrag.showToast(key.equals("raidend") ? Icon.ok : Icon.warning, Core.bundle.format(bundle + key, args));
    }

    private static class RaidAI extends McvAttack.Ground {
        @Override public void updateMovement() {
            if (!FleetSea.active()) {
                // Use the native naval flow field on maps with islands and a core.
                super.updateMovement();
                return;
            }
            Unit target = Units.closestEnemy(unit.team, unit.x, unit.y, world.unitWidth() * 2f, SeaRaids::defender);
            if (target != null) moveTo(target, unit.range() * .7f, 36f);
            faceTarget();
        }
    }
}
