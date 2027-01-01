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

/** Local orders reference live entities only. Detached ships belong to a voyage. */
public final class FleetPlans {
    // The Wake line, including both branches after Momentum. Carrier craft are separate types.
    private static final Set<String> oceanHulls = Set.of(
        name("wake"), name("flux"), name("momentum"), name("apex"), name("frontier"), name("marine-mcv")
    );

    /** Capture both values. An ID alone may be reused, and pooled entities can receive a new ID. */
    public record Ship(int id, Unit unit) {}
    public record Fleet(int number, List<Ship> members, Sector destination, Sector via) {}

    public final Sector origin;
    final SeaEncounter encounter = new SeaEncounter();
    private final Team team;
    private final List<Fleet> fleets = new ArrayList<>();
    final Set<Ship> reserved = new HashSet<>();
    int nextNumber = 1;

    public FleetPlans(Sector origin, Team team) {
        this.origin = origin;
        this.team = team;
    }

    public static Sector currentBase() {
        Sector here = state.getSector();
        if (here == null || here.planet != content.planet(name("chorda")) || here.tile.tiles.length == 0
            || !state.isGame() || state.gameOver || state.isEditor() || net.active()
            || player == null || player.team() != state.rules.defaultTeam
            || player.team().core() == null && !FleetSea.active() && !StoryLanding.active()) return null;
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
        Set<Sector> passages = new HashSet<>();
        for (Sector sector : origin.planet.sectors) if (FleetSea.cleared(sector)) passages.add(sector);
        return new SeaChart(origin, passages);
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
            if (eligible(unit, team) && seen.add(unit.id) && assigned(unit) == null) {
                var ship = new Ship(unit.id, unit);
                if (!reserved.contains(ship)) ships.add(ship);
            }
        }
        return ships;
    }

    boolean live(Ship ship) {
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
            else fleets.set(i, new Fleet(fleet.number, List.copyOf(survivors), fleet.destination, fleet.via));
        }
    }

    /** A proper subset splits off atomically. The rest keep their old number and orders. */
    public Fleet plan(Fleet source, List<Ship> selected, Sector destination) {
        if (!active() || selected.isEmpty() || chart().route(destination).isEmpty()) return null;
        boolean retreat = encounter.phase == SeaEncounter.Phase.fighting;
        if (retreat && destination != encounter.via(selected)) return null;
        int index = fleets.indexOf(source);
        if (source != null && (index < 0 || fleets.get(index) != source)) return null;
        Set<Integer> seen = new HashSet<>();
        for (Ship ship : selected) {
            if (!live(ship) || reserved.contains(ship) || !seen.add(ship.id) || assigned(ship.unit) != source) return null;
        }
        if (source != null) {
            var remaining = new ArrayList<>(source.members);
            remaining.removeIf(ship -> seen.contains(ship.id));
            if (remaining.isEmpty()) {
                var updated = new Fleet(source.number, source.members, destination, source.via);
                fleets.set(index, updated);
                return updated;
            }
            fleets.set(index, new Fleet(source.number, List.copyOf(remaining), source.destination, source.via));
        }
        Sector via = retreat ? destination : source == null ? null : source.via;
        return restore(nextNumber++, selected, destination, via);
    }

    Fleet restore(int number, List<Ship> members, Sector destination, Sector via) {
        var created = new Fleet(number, List.copyOf(members), destination, via);
        fleets.add(created);
        nextNumber = Math.max(nextNumber, number + 1);
        return created;
    }

    public void disband(Fleet fleet) {
        if (active()) fleets.removeIf(current -> current == fleet);
    }
}
