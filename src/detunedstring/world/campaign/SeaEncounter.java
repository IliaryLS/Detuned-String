package detunedstring.world.campaign;

import arc.Core;
import arc.math.geom.Vec2;
import arc.util.Log;
import arc.util.Time;
import detunedstring.world.campaign.FleetPlans.Ship;
import mindustry.content.UnitTypes;
import mindustry.entities.units.AIController;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Sector;
import mindustry.type.UnitType;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static detunedstring.DetunedStringMod.name;
import static mindustry.Vars.*;

/** One encounter per fleet sea. The world owns all units, including the ambushers. */
final class SeaEncounter {
    enum Phase { waiting, fighting, lost, abandoned, passage }

    static final String tag = name("sea-encounter");
    static final int firstDelay = 6 * 60, interval = 18 * 60;
    private static final int[] flanks = {1, -1, 3};
    static final int waves = flanks.length;

    // Deliberately separate from editable plans. Disbanding or piloting a ship does not
    // erase its provenance. Neither core units nor a carrier's aircraft can join this list.
    private final Map<Ship, Sector> deployed = new LinkedHashMap<>();
    private final List<Ship> raiders = new ArrayList<>();
    Phase phase = Phase.waiting;
    int launched, approach;
    float remaining;
    private int shownSeconds = -1, shownEnemies = -1, shownWave = -1;

    private static boolean alive(Ship ship, Team team) {
        Unit u = ship.unit();
        return u.id == ship.id() && u.team == team && u.isValid() && u.health > 0 && Groups.unit.getByID(u.id) == u;
    }

    private static boolean participant(Ship ship) {
        return alive(ship, state.rules.defaultTeam) && !ship.unit().spawnedByCore && FleetPlans.oceanGoing(ship.unit().type);
    }

    private static boolean hostile(Team team) {
        return team != state.rules.defaultTeam && team != Team.derelict;
    }

    private static boolean hostile(Unit u) {
        return hostile(u.team) && u.isValid() && u.health > 0;
    }

    Sector via(Collection<Ship> members) {
        Sector common = null;
        for (Ship ship : members) {
            Sector from = deployed.get(ship);
            if (from == null || common != null && from != common) return null;
            common = from;
        }
        return common;
    }

    void enlist(List<Ship> members, Sector via) {
        for (Ship member : members) {
            if (participant(member)) deployed.putIfAbsent(member, via);
        }
    }

    boolean surviving() {
        deployed.keySet().removeIf(s -> !participant(s));
        return !deployed.isEmpty();
    }

    void landed(List<Ship> members, Sector via) {
        if (phase == Phase.passage) return;
        enlist(members, via);
        if (deployed.isEmpty() || phase == Phase.fighting) return;
        approach = SeaExit.side(state.getSector(), via);
        launched = 0;
        remaining = firstDelay;
        setPhase(Phase.fighting);
    }

    private void setPhase(Phase next) {
        phase = next;
        // This header belongs to the same .msav as the encounter and the units. Other
        // sectors only see a permanent passage once this save has committed.
        state.rules.tags.put(tag, next.name());
        shownWave = -1;
        hud();
    }

    void update() {
        if (phase != Phase.fighting) return;
        deployed.keySet().removeIf(s -> !participant(s));
        raiders.removeIf(s -> !alive(s, state.rules.waveTeam));
        // Toggling the native RTS rule resets every enemy controller. A coreless
        // ambush still needs the dispatched ships as its movement targets.
        for (Ship s : raiders) {
            if (!(s.unit().controller() instanceof AmbushAI)) s.unit().controller(new AmbushAI());
        }
        // Called after entity updates and actual exits. A simultaneous last kill is a loss.
        if (deployed.isEmpty()) {
            settle(Phase.lost);
            return;
        }
        if (launched < waves) {
            remaining -= Time.delta;
            if (remaining <= 0f) {
                launch(launched);
                launched++;
                remaining = launched == waves ? 0f : interval;
            }
        }
        if (launched == waves && !Groups.unit.contains(SeaEncounter::hostile)) {
            settle(Phase.passage);
        } else {
            hud();
        }
    }

    // No delayed spawn callbacks. One game-thread operation adds the entire group and
    // advances the wave cursor. A save cannot leave an unrecorded future spawn behind.
    private void launch(int index) {
        UnitType[] group = switch (index) {
            case 0 -> new UnitType[]{UnitTypes.risso};
            case 1 -> new UnitType[]{UnitTypes.risso, UnitTypes.risso};
            case 2 -> new UnitType[]{UnitTypes.minke, UnitTypes.risso};
            default -> throw new IllegalArgumentException("Unknown ambush wave " + index);
        };
        Sector here = state.getSector();
        int preferred = Math.floorMod(approach + flanks[index], 6);
        int side = -1, distance = 7;
        // A pentagon has one closed side. Use the nearest open edge.
        for (Sector near : here.near()) {
            int edge = SeaExit.side(here, near);
            int d = Math.abs(preferred - edge);
            d = Math.min(d, 6 - d);
            if (d < distance && edge != approach) {
                side = edge;
                distance = d;
            }
        }
        for (int i = 0; i < group.length; i++) {
            var pos = new Vec2().trns(side * 60f, FleetSea.apothem - 5f, (2 * i + 1 - group.length) * 3f);
            Unit u = group[i].create(state.rules.waveTeam);
            u.set((pos.x + (world.width() - 1) / 2f) * tilesize, (pos.y + (world.height() - 1) / 2f) * tilesize);
            u.rotation = (side * 60f + 180f) % 360f;
            u.controller(new AmbushAI());
            u.add();
            raiders.add(new Ship(u.id, u));
        }
    }

    /** No enemy core to pathfind towards. The water hex is convex, so approach the
     * closest dispatched ship directly and leave weapon targeting to native AI. */
    private final class AmbushAI extends AIController {
        @Override public void updateMovement() {
            Unit nearest = null;
            float best = Float.MAX_VALUE;
            for (Ship ship : deployed.keySet()) {
                if (!participant(ship)) continue;
                float d = unit.dst2(ship.unit());
                if (d < best) {
                    nearest = ship.unit();
                    best = d;
                }
            }
            if (nearest != null) moveTo(nearest, unit.range() * .7f, 36f);
            faceTarget();
        }
    }

    void abandon() {
        settle(Phase.abandoned);
    }

    private void settle(Phase result) {
        for (Ship raider : raiders) if (alive(raider, state.rules.waveTeam)) raider.unit().remove();
        raiders.clear();
        // The last salvo must not change the survivors after the result has been saved.
        // Suppress despawn explosions as well as direct hits.
        for (int i = Groups.bullet.size() - 1; i >= 0; i--) {
            var shot = Groups.bullet.index(i);
            if (!hostile(shot.team)) continue;
            shot.hit = true;
            shot.absorb();
        }
        deployed.clear();
        remaining = 0f;
        setPhase(result);
        if (headless) return;
        ui.hudfrag.showToast(Core.bundle.get("detuned-string.fleet." + switch (result) {
            case passage -> "victory";
            case abandoned -> "abandoned";
            default -> "defeat";
        }));
        // Do not call sectorCapture/gameOver: this is not a base. Persist the exact
        // survivors, passage and voyage receipts as one normal sector save.
        var slot = state.getSector().save;
        if (slot != null && slot == control.saves.getCurrent() && !control.saves.isSaving()) {
            try {
                slot.save();
            } catch (RuntimeException error) {
                Log.err(error);
                ui.showException(error);
            }
        }
    }

    private void hud() {
        if (headless || phase == Phase.waiting) return;
        int seconds = (int)Math.ceil(remaining / 60f);
        int enemies = Groups.unit.count(SeaEncounter::hostile);
        if (shownWave == launched && shownSeconds == seconds && shownEnemies == enemies) return;
        shownWave = launched;
        shownSeconds = seconds;
        shownEnemies = enemies;
        String key = "detuned-string.fleet.";
        state.rules.mission = switch (phase) {
            case passage -> SeaRaids.passageText();
            case lost -> Core.bundle.get(key + "defeat");
            case abandoned -> Core.bundle.get(key + "abandoned");
            default -> Core.bundle.format(key + (launched == waves ? "last" : "ambush"), launched, waves, enemies, seconds);
        };
    }

    void write(DataOutput out) throws IOException {
        out.writeByte(launched);
        out.writeByte(approach);
        out.writeFloat(remaining);
        writeRoster(out);
        writeRefs(out, raiders.stream().filter(s -> alive(s, state.rules.waveTeam)).toList(), false);
    }

    void writeRoster(DataOutput out) throws IOException {
        writeRefs(out, deployed.keySet().stream().filter(SeaEncounter::participant).toList(), true);
    }

    void readRoster(DataInput in, FleetVoyages data, int version) throws IOException {
        readRefs(in, data, version, true);
    }

    private void writeRefs(DataOutput out, List<Ship> ships, boolean friendly) throws IOException {
        out.writeInt(ships.size());
        for (Ship s : ships) {
            out.writeInt(s.id());
            out.writeUTF(s.unit().type.name);
            if (friendly) out.writeInt(deployed.get(s).id);
        }
    }

    void read(DataInput in, FleetVoyages data, int version) throws IOException {
        try {
            phase = Phase.valueOf(state.rules.tags.get(tag, Phase.waiting.name()));
        } catch (IllegalArgumentException bad) {
            throw new IOException("Invalid sea encounter state", bad);
        }
        launched = in.readUnsignedByte();
        approach = in.readUnsignedByte();
        remaining = in.readFloat();
        if (launched > waves || approach >= 6 || !Float.isFinite(remaining) || remaining < 0f) {
            throw new IOException("Invalid sea encounter cursor");
        }
        readRoster(in, data, version);
        readRefs(in, data, version, false);
        // SaveVersion restores all native entities before reading custom chunks.
        // Rebind AI only. Never recreate an enemy to replace a missing ID.
        for (Ship s : raiders) s.unit().controller(new AmbushAI());
        hud();
    }

    private void readRefs(DataInput in, FleetVoyages data, int version, boolean friendly) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > 65536) throw new IOException("Invalid encounter roster");
        for (int i = 0; i < n; i++) {
            int id = in.readInt();
            String type = in.readUTF();
            int from = friendly && version >= 3 ? in.readInt() : -1;
            Unit unit = Groups.unit.getByID(id);
            if (unit == null || !unit.type.name.equals(type)) continue;
            var ship = new Ship(id, unit);
            if (!friendly) {
                if (alive(ship, state.rules.waveTeam)) raiders.add(ship);
                continue;
            }
            if (!participant(ship)) continue;
            Sector here = data.plans.origin;
            Sector via = version == 2 ? oldApproach(data, ship) : here.near().find(s -> s.id == from);
            if (via == null) throw new IOException("Unknown fleet approach");
            deployed.put(ship, via);
        }
    }

    // v2 recorded a fleet's via, or its exit if already retreating. Disbanded hulls
    // without either record have only the encounter's original entry side.
    private Sector oldApproach(FleetVoyages data, Ship ship) {
        var fleet = data.plans.assigned(ship.unit());
        if (fleet != null && fleet.via() != null) return fleet.via();
        var order = data.assigned(ship.unit());
        if (order != null) return order.path.get(1);
        Sector here = data.plans.origin;
        return here.near().copy().find(s -> SeaExit.side(here, s) == approach);
    }

    // Stage two had no waves and no separate deployed roster. Its received fleets
    // carry their inbound neighbour, including ships that are now gathering to leave.
    void migrate(FleetVoyages data) {
        if (data.receipts.isEmpty()) return;
        for (var fleet : data.plans.fleets()) {
            if (fleet.via() != null) landed(fleet.members(), fleet.via());
        }
        for (var v : data.orders) if (v.assembling()) landed(v.waiting, v.path.get(1));
    }
}
