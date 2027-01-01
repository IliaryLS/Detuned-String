package detunedstring.world.campaign;

import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Sector;
import mindustry.type.UnitType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static detunedstring.DetunedStringMod.name;
import static mindustry.Vars.*;

/** Local, world-scoped orders. The world remains the sole owner of every ship. */
public final class FleetPlans {
    // The Wake line, including both branches after Momentum. Carrier craft are separate types.
    private static final Set<String> oceanHulls = Set.of(
        name("wake"), name("flux"), name("momentum"), name("apex"), name("frontier")
    );

    /** Capture both values. An ID alone may be reused, and pooled entities can receive a new ID. */
    public record Ship(int id, Unit unit) {}
    public record Fleet(int number, List<Ship> members, Sector destination) {}

    public final Sector origin;
    private final Team team;
    private final List<Fleet> fleets = new ArrayList<>();
    private int nextNumber = 1;

    public FleetPlans(Sector origin, Team team) {
        this.origin = origin;
        this.team = team;
    }

    public static Sector currentBase() {
        Sector here = state.getSector();
        if (here == null || here.planet != content.planet(name("chorda")) || here.tile.tiles.length == 0
            || !state.isGame() || state.gameOver || state.isEditor() || net.active()
            || player == null || player.team() != state.rules.defaultTeam || player.team().core() == null) return null;
        return here;
    }

    public boolean active() {
        return currentBase() == origin && player.team() == team;
    }

    public static boolean oceanGoing(UnitType type) {
        return oceanHulls.contains(type.name);
    }

    public static boolean eligible(Unit unit, Team team) {
        return unit != null && unit.team == team && unit.isValid() && unit.health > 0f && !unit.spawnedByCore
            && unit.isCommandable() && oceanGoing(unit.type) && Groups.unit.getByID(unit.id) == unit;
    }

    public SeaChart chart() {
        // No passage is earned until an encounter can actually be won.
        return new SeaChart(origin, Set.of());
    }

    public List<Fleet> fleets() {
        return List.copyOf(fleets);
    }

    public Fleet assigned(Unit unit) {
        for (Fleet fleet : fleets) {
            for (Ship ship : fleet.members) if (ship.unit == unit && ship.id == unit.id) return fleet;
        }
        return null;
    }

    public List<Ship> available(Iterable<Unit> selection) {
        List<Ship> ships = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Unit unit : selection) {
            if (eligible(unit, team) && seen.add(unit.id) && assigned(unit) == null) ships.add(new Ship(unit.id, unit));
        }
        return ships;
    }

    private boolean live(Ship ship) {
        return ship.unit.id == ship.id && eligible(ship.unit, team);
    }

    /** Refresh on opening the paused map, without scanning the world each tick. */
    public void refresh() {
        if (!active()) {
            fleets.clear();
            return;
        }
        for (int i = fleets.size() - 1; i >= 0; i--) {
            Fleet fleet = fleets.get(i);
            var survivors = new ArrayList<>(fleet.members);
            if (!survivors.removeIf(ship -> !live(ship))) continue;
            if (survivors.isEmpty()) fleets.remove(i);
            else fleets.set(i, new Fleet(fleet.number, List.copyOf(survivors), fleet.destination));
        }
    }

    /** A proper subset splits off atomically. The rest keep their old number and orders. */
    public Fleet plan(Fleet source, List<Ship> selected, Sector destination) {
        if (!active() || selected.isEmpty() || chart().route(destination).isEmpty()) return null;
        int index = fleets.indexOf(source);
        if (source != null && (index < 0 || fleets.get(index) != source)) return null;
        Set<Integer> seen = new HashSet<>();
        for (Ship ship : selected) {
            if (!live(ship) || !seen.add(ship.id) || assigned(ship.unit) != source) return null;
        }
        if (source != null) {
            var remaining = new ArrayList<>(source.members);
            remaining.removeIf(ship -> seen.contains(ship.id));
            if (remaining.isEmpty()) {
                var updated = new Fleet(source.number, source.members, destination);
                fleets.set(index, updated);
                return updated;
            }
            fleets.set(index, new Fleet(source.number, List.copyOf(remaining), source.destination));
        }
        var created = new Fleet(nextNumber++, List.copyOf(selected), destination);
        fleets.add(created);
        return created;
    }

    public void disband(Fleet fleet) {
        if (active()) fleets.removeIf(current -> current == fleet);
    }
}
