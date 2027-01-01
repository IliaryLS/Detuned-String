package detunedstring.world.campaign;

import arc.Events;
import arc.util.Log;
import detunedstring.world.campaign.FleetPlans.Fleet;
import detunedstring.world.campaign.FleetPlans.Ship;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.io.SaveVersion;
import mindustry.type.Sector;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static mindustry.Vars.*;

/** A single campaign world owns its departing orders and receipts for units that landed here. */
public final class FleetVoyages {
    static FleetVoyages local;
    public final FleetPlans plans;
    final Team team;
    final List<Voyage> orders = new ArrayList<>();
    final Set<UUID> receipts = new HashSet<>();
    final SeaEncounter encounter = new SeaEncounter();
    private final List<Voyage> incoming = new ArrayList<>();
    private final Set<Sector> unavailable = new HashSet<>();
    private boolean scanned;
    private int retry;

    FleetVoyages(Sector at, Team team) {
        this.team = team;
        plans = new FleetPlans(at, team);
    }

    public static void registerEvents() {
        SaveVersion.addCustomChunk(FleetSave.key, new FleetSave());
        Events.on(EventType.ResetEvent.class, e -> local = null);
        Events.on(EventType.WorldLoadEvent.class, e -> local = null);
        Events.on(EventType.SaveWriteEvent.class, e -> FleetSave.index());
        Events.run(EventType.Trigger.update, FleetSea::rules);
        Events.run(EventType.Trigger.afterGameUpdate, () -> {
            if (FleetPlans.currentBase() != null) current().update();
        });
    }

    public static FleetVoyages current() {
        Sector at = FleetPlans.currentBase();
        if (at == null) return null;
        if (local == null || local.plans.origin != at) local = new FleetVoyages(at, player.team());
        if (!local.scanned) local.scan();
        return local;
    }

    // Called once on entering the world, never per frame. Foreign files are read-only.
    private void scan() {
        scanned = true;
        for (Sector other : plans.origin.planet.sectors) {
            if (other == plans.origin || other.tile.tiles.length == 0) continue;
            try {
                boolean outbound = orders.stream().anyMatch(v -> v.stop() == other);
                var remote = FleetSave.readOther(other, outbound);
                if (remote == null || remote.team != team) continue;
                orders.removeIf(v -> {
                    if (v.stop() != other || !remote.receipts.contains(v.id)) return false;
                    release(v);
                    return true;
                });
                for (Voyage v : remote.orders) {
                    if (v.stop() == plans.origin && !v.assembling() && !v.returning && !receipts.contains(v.id)) incoming.add(v);
                }
            } catch (IOException | RuntimeException error) {
                // Without the remote receipt it is unsafe to release a second copy at home.
                unavailable.add(other);
                Log.err("[detuned-string] Cannot verify fleet ownership in sector " + other.id, error);
            }
        }
    }

    public List<Voyage> voyages() {
        var visible = new ArrayList<>(orders);
        visible.addAll(incoming);
        return visible;
    }

    public Voyage assigned(Unit unit) {
        for (Voyage v : orders) for (Ship ship : v.waiting) {
            if (ship.unit() == unit && ship.id() == unit.id) return v;
        }
        return null;
    }

    public Voyage dispatch(Fleet fleet) {
        if (fleet == null || !plans.active() || plans.fleets().stream().noneMatch(f -> f == fleet)
            || fleet.members().stream().anyMatch(s -> !plans.live(s))) return null;
        var chart = plans.chart();
        var path = chart.route(fleet.destination());
        if (path.size() < 2 || unavailable.contains(chart.firstStop(path))) return null;
        var exit = SeaExit.find(plans.origin, path.get(1));
        if (exit == null) return null;
        var order = new Voyage(UUID.randomUUID(), fleet.number(), fleet.destination(),
            path.subList(0, path.indexOf(chart.firstStop(path)) + 1), exit);
        plans.disband(fleet);
        plans.reserved.addAll(fleet.members());
        order.waiting.addAll(fleet.members());
        orders.add(order);
        for (Ship ship : order.waiting) exit.order(ship.unit());
        return order;
    }

    public boolean departEarly(Voyage v) {
        if (!plans.active() || !orders.contains(v) || !v.assembling() || v.crossed.isEmpty()) return false;
        release(v);
        v.sail(false);
        return true;
    }

    private void release(Voyage v) {
        for (Ship ship : v.waiting) {
            plans.reserved.remove(ship);
            if (plans.live(ship)) v.exit.release(ship.unit());
        }
        v.waiting.clear();
    }

    public boolean canRecall(Voyage v) {
        return orders.contains(v) && !v.returning && (v.assembling() || !unavailable.contains(v.stop()));
    }

    public void recall(Voyage v) {
        if (!plans.active() || !canRecall(v)) return;
        release(v);
        if (v.crossed.isEmpty()) orders.remove(v);
        else if (v.assembling()) {
            v.returning = true;
            v.due = Voyage.now();
        } else v.sail(true);
        retry = 0;
    }

    public boolean canEnter(Sector sector) {
        return !unavailable.contains(sector) && !sector.hasBase() && sector.preset == null
            && orders.stream().anyMatch(v -> v.stop() == sector && !v.assembling() && !v.returning && v.remaining() == 0);
    }

    void update() {
        if (!plans.active() || state.isPaused()) return;
        boolean checkLanding = retry-- <= 0;
        if (checkLanding) retry = 30;
        for (int i = orders.size() - 1; i >= 0; i--) {
            var v = orders.get(i);
            if (v.assembling()) {
                for (int j = v.waiting.size() - 1; j >= 0; j--) {
                    Ship ship = v.waiting.get(j);
                    Unit unit = ship.unit();
                    if (plans.live(ship)) {
                        if (!v.exit.reached(unit)) continue;
                        v.exit.release(unit);
                        v.crossed.add(Voyage.Hull.take(unit));
                        unit.remove();
                    }
                    // A lost ship never becomes cargo. A captured/controlled ship stays on its map.
                    plans.reserved.remove(ship);
                    v.waiting.remove(j);
                }
                if (!v.waiting.isEmpty()) continue;
                if (v.crossed.isEmpty()) orders.remove(i);
                else v.sail(false);
            } else if (v.returning && v.remaining() == 0 && checkLanding && land(v, v.path.get(1))) {
                orders.remove(i);
            }
        }
        if (checkLanding) receive();
        if (FleetSea.active()) encounter.update();
    }

    // Opening a sector can restore arrivals, but is not a tick of combat.
    void receive() {
        incoming.removeIf(v -> {
            if (receipts.contains(v.id)) return true;
            if (v.remaining() > 0 || !land(v, v.approach())) return false;
            receipts.add(v.id);
            return true;
        });
    }

    private boolean land(Voyage v, Sector via) {
        if (v.unreadable) return false;
        List<Ship> members;
        try {
            members = v.land(team, SeaExit.find(plans.origin, via));
        } catch (RuntimeException error) {
            // Keep the manifest intact if the installed unit codec or content changed.
            v.unreadable = true;
            Log.err("[detuned-string] Cannot restore voyage " + v.id, error);
            return false;
        }
        if (members.isEmpty()) return false;
        boolean taken = plans.fleets().stream().anyMatch(f -> f.number() == v.number)
            || orders.stream().anyMatch(o -> o != v && o.number == v.number);
        plans.restore(taken ? plans.nextNumber : v.number, members, null, via);
        if (FleetSea.active()) encounter.landed(members, SeaExit.side(plans.origin, via));
        return true;
    }
}
