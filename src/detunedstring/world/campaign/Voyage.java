package detunedstring.world.campaign;

import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.world.campaign.FleetPlans.Ship;
import mindustry.entities.Units;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.type.Sector;
import mindustry.type.UnitType;
import mindustry.world.Tile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static mindustry.Vars.*;

/** Every member is either an entity still on the departure map or a detached native unit image. */
public final class Voyage {
    static final int secondsPerLeg = 30;
    final UUID id;
    public final int number;
    public final Sector destination;
    public final List<Sector> path;
    public final SeaExit exit;
    final List<Ship> waiting = new ArrayList<>();
    final List<Hull> crossed = new ArrayList<>();
    long due = -1;
    boolean returning;
    boolean unreadable;

    Voyage(UUID id, int number, Sector destination, List<Sector> path, SeaExit exit) {
        this.id = id;
        this.number = number;
        this.destination = destination;
        this.path = List.copyOf(path);
        this.exit = exit;
    }

    public Sector origin() { return path.get(0); }
    public Sector stop() { return path.get(path.size() - 1); }
    public Sector approach() { return path.get(path.size() - 2); }
    public boolean assembling() { return due < 0; }
    public boolean returning() { return returning; }
    static long now() { return Math.round(universe.secondsf() * 60d); }
    public int remaining() { return (int)((Math.max(0L, due - now()) + 59L) / 60); }
    public List<Hull> crossed() { return List.copyOf(crossed); }
    public List<Ship> waiting() { return List.copyOf(waiting); }

    void sail(boolean back) {
        returning = back;
        due = now() + (path.size() - 1) * secondsPerLeg * 60L;
    }

    public record Hull(int id, String name, float hp, byte[] bytes) {
        public UnitType type() { return content.unit(name); }

        static Hull take(Unit u) {
            var buffer = new ByteArrayOutputStream();
            u.write(new Writes(new DataOutputStream(buffer)));
            return new Hull(u.id, u.type.name, u.health, buffer.toByteArray());
        }

        Unit restore(Team team, Tile at, SeaExit gate) {
            Unit u = type().create(team);
            u.read(new Reads(new DataInputStream(new ByteArrayInputStream(bytes))));
            if (u.type != type() || u.team != team || u.health != hp || u.dead) {
                throw new IllegalStateException("Mismatched fleet unit " + name);
            }
            u.resetController();
            u.vel.setZero();
            u.set(at);
            u.rotation = (gate.side() * 60f + 180f) % 360f;
            return u;
        }
    }

    /** Reserve capacity and water for the whole group before adding the first unit.
     * UnitComp.add() otherwise destroys excess units immediately. */
    List<Ship> land(Team team, SeaExit gate) {
        if (gate == null || crossed.isEmpty()) return List.of();
        var counts = new HashMap<UnitType, Integer>();
        boolean beachhead = StoryLanding.active() && team.core() == null;
        int needed = 0;
        for (Hull hull : crossed) {
            var type = hull.type();
            if (type == null || !FleetPlans.oceanGoing(type)) return List.of();
            if (type.useUnitCap) needed = Math.max(needed, team.data().countType(type) + counts.merge(type, 1, Integer::sum));
        }
        if (!beachhead && needed > Units.getCap(team)) return List.of();
        var positions = gate.landingSites(crossed.stream().map(Hull::type).toList());
        if (positions.isEmpty()) return List.of();
        var members = new ArrayList<Ship>();
        for (int i = 0; i < crossed.size(); i++) {
            Unit u = crossed.get(i).restore(team, positions.get(i), gate);
            members.add(new Ship(u.id, u));
        }
        try {
            if (beachhead) StoryLanding.capacity(needed);
            for (Ship ship : members) ship.unit().add();
            for (Ship ship : members) ship.unit().afterReadAll();
        } catch (RuntimeException error) {
            for (Ship ship : members) if (ship.unit().isAdded()) ship.unit().remove();
            if (beachhead) StoryLanding.capacity(0);
            throw error;
        }
        return members;
    }
}
