package detunedstring.world.water;

import arc.Events;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.entities.abilities.DiveAbility;
import detunedstring.type.StealthAircraftType;
import detunedstring.type.StealthAircraftType.Airframe;
import detunedstring.type.SubmarineUnitType;
import detunedstring.type.SubmarineUnitType.Submarine;
import mindustry.ai.types.CommandAI;
import detunedstring.graphics.SurfaceEffects;
import mindustry.game.EventType;
import mindustry.gen.Groups;
import mindustry.gen.Payloadc;
import mindustry.gen.Unit;
import mindustry.gen.UnitEntity;
import mindustry.gen.UnitWaterMove;
import mindustry.world.Tile;
import mindustry.world.blocks.payloads.Payload;
import mindustry.world.blocks.payloads.UnitPayload;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.Set;

import static detunedstring.DetunedStringMod.name;

public final class WaterSurface {
    private static final Set<String> retired = Set.of(name("wake-sinking"), name("flux-sinking"),
        name("momentum-sinking"), name("apex-sinking"), name("skim-echo"));

    private WaterSurface() {}

    public static boolean water(Tile tile) {
        return SurfaceEffects.water(tile);
    }

    public static boolean deep(Tile tile) {
        return water(tile) && tile.floor().isDeep() && !tile.solid();
    }

    // Destruction, not the initial lethal hit, supplies the landing tile of a falling aircraft.
    public static boolean impact(Unit unit) {
        return SurfaceEffects.impact(unit);
    }

    public static void registerEvents() {
        // WorldLoadEvent is emitted after the map, before SaveIO reads the entity section.
        Events.on(EventType.SaveLoadEvent.class, e -> {
            // Preserve content IDs for old maps. Drop only the retired visual proxies, never
            // the carrier's explosive wreck. Removing them silently bypasses death abilities.
            boolean changed = false;
            for (int i = Groups.unit.size() - 1; i >= 0; i--) {
                Unit u = Groups.unit.index(i);
                if (retired.contains(u.type.name)) u.remove();
                else if (legacy(u)) {
                    Unit next = migrate(u);
                    u.remove();
                    next.add();
                    next.afterReadAll();
                    changed = true;
                } else if (u instanceof Payloadc carrier) {
                    carrier.payloads().each(WaterSurface::migratePayload);
                }
            }
            Groups.build.each(b -> migratePayload(b.getPayload()));
            // SaveVersion has already resolved queued references to the old Java objects.
            if (changed) Groups.unit.each(WaterSurface::rebind);
        });
    }

    private static boolean legacy(Unit unit) {
        return (unit.getClass() == UnitWaterMove.class && unit.type instanceof SubmarineUnitType)
            || (unit.getClass() == UnitEntity.class && unit.type instanceof StealthAircraftType);
    }

    // Upgrade before dump() sends the original class ID to peers.
    private static void migratePayload(Payload payload) {
        if (payload instanceof UnitPayload p && legacy(p.unit)) p.unit = migrate(p.unit);
    }

    // Old saves create vanilla entities before the type name is read. Reuse their native
    // codecs and preserve IDs. Legacy airframes have no per-observer contact section.
    private static Unit migrate(Unit old) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        old.write(new Writes(new DataOutputStream(bytes)));
        Unit next = old.type instanceof SubmarineUnitType ? new Submarine() : new Airframe();
        next.id = old.id;
        Reads in = new Reads(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        if (next instanceof Airframe air) air.readLegacy(in);
        else {
            next.read(in);
            // Old player submarines could be saved inside a non-solid marine core.
            DiveAbility.launch(next);
        }
        return next;
    }

    private static void rebind(Unit unit) {
        if (!(unit.controller() instanceof CommandAI ai)) return;
        if (ai.attackTarget instanceof Unit old && legacy(old)) ai.attackTarget = Groups.unit.getByID(old.id);
        for (int i = 0; i < ai.commandQueue.size; i++) {
            if (ai.commandQueue.get(i) instanceof Unit old && legacy(old)) {
                Unit current = Groups.unit.getByID(old.id);
                if (current != null) ai.commandQueue.set(i, current);
            }
        }
    }
}
