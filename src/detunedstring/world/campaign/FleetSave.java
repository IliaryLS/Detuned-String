package detunedstring.world.campaign;

import detunedstring.world.campaign.FleetPlans.Ship;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.io.SaveFileReader;
import mindustry.io.SaveIO;
import mindustry.type.Sector;

import java.io.ByteArrayInputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static detunedstring.DetunedStringMod.name;
import static detunedstring.world.campaign.FleetVoyages.local;
import static mindustry.Vars.*;

/** Commit each side with its own entities. The rules tag is an index, never a second inventory. */
final class FleetSave implements SaveFileReader.CustomChunk {
    static final String key = name("fleet-v1");

    private static boolean present() {
        return local != null && state.getSector() == local.plans.origin &&
            (FleetSea.active() || StoryLanding.active() || !local.orders.isEmpty() || !local.receipts.isEmpty() || !local.plans.fleets().isEmpty());
    }

    static void index() {
        if (!present()) {
            state.rules.tags.remove(key);
            return;
        }
        if (StoryLanding.active()) StoryLanding.capacity(0);
        // Saves already caches these headers. Only decompress sectors that can have
        // an offer for us or a receipt we need, regardless of the number of visited seas.
        var targets = new StringBuilder("|");
        local.orders.stream().filter(v -> !v.assembling() && !v.returning).map(v -> v.stop().id)
            .distinct().forEach(id -> targets.append(id).append('|'));
        state.rules.tags.put(key, targets.toString());
    }

    @Override public boolean writeNet() { return false; }
    @Override public boolean shouldWrite() { return present(); }

    @Override public void write(DataOutput out) throws IOException {
        boolean sea = FleetSea.active();
        boolean landing = StoryLanding.active();
        out.writeByte(landing ? 4 : sea ? 3 : 1);
        out.writeInt(local.plans.origin.id);
        out.writeInt(local.team.id);
        out.writeInt(local.plans.nextNumber);
        out.writeInt(local.receipts.size());
        for (var id : local.receipts) writeId(out, id);
        if (sea || landing) {
            out.writeInt(local.declined.size());
            for (var id : local.declined) writeId(out, id);
        }
        out.writeInt(local.orders.size());
        for (var v : local.orders) {
            writeId(out, v.id);
            out.writeInt(v.number);
            out.writeInt(v.destination.id);
            out.writeInt(v.path.size());
            for (Sector step : v.path) out.writeInt(step.id);
            out.writeInt(v.exit.side());
            out.writeInt(v.exit.x());
            out.writeInt(v.exit.y());
            out.writeLong(v.due);
            out.writeLong(Voyage.now());
            out.writeBoolean(v.returning);
            out.writeInt(v.crossed.size());
            for (var hull : v.crossed) {
                out.writeInt(hull.id());
                out.writeUTF(hull.name());
                out.writeFloat(hull.hp());
                out.writeInt(hull.bytes().length);
                out.write(hull.bytes());
            }
            writeShips(out, v.waiting);
        }
        var fleets = local.plans.fleets();
        out.writeInt(fleets.size());
        for (var fleet : fleets) {
            out.writeInt(fleet.number());
            out.writeInt(fleet.destination() == null ? -1 : fleet.destination().id);
            out.writeInt(fleet.via() == null ? -1 : fleet.via().id);
            writeShips(out, fleet.members());
        }
        if (sea) local.encounter.write(out);
        if (landing) local.encounter.writeRoster(out);
    }

    private static void writeId(DataOutput out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID readId(DataInput in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static void writeShips(DataOutput out, List<Ship> ships) throws IOException {
        // Entity IDs belong to this save only. Never encode a second copy of an on-map unit.
        out.writeInt((int)ships.stream().filter(local.plans::live).count());
        for (var ship : ships) {
            if (!local.plans.live(ship)) continue;
            out.writeInt(ship.id());
            out.writeUTF(ship.unit().type.name);
        }
    }

    private static List<Ship> readShips(DataInput in, FleetVoyages data, boolean bind) throws IOException {
        var members = new ArrayList<Ship>();
        for (int n = count(in, 65536); n > 0; n--) {
            int id = in.readInt();
            String name = in.readUTF();
            if (!bind) continue;
            var unit = Groups.unit.getByID(id);
            if (FleetPlans.eligible(unit, data.team) && name.equals(unit.type.name)
                && data.plans.assigned(unit) == null && !data.plans.reserved.contains(new Ship(id, unit))) {
                members.add(new Ship(id, unit));
            }
        }
        return members;
    }

    private static int count(DataInput in, int max) throws IOException {
        int value = in.readInt();
        if (value < 0 || value > max) throw new IOException("Invalid fleet record length " + value);
        return value;
    }

    @Override public void read(DataInput in) throws IOException {
        if (state.getSector() != null && state.getSector().planet == content.planet(name("chorda"))) {
            local = decode(in, state.getSector(), true);
        }
    }

    private static FleetVoyages decode(DataInput in, Sector at, boolean bind) throws IOException {
        int version = in.readUnsignedByte();
        if (version < 1 || version > 4 || in.readInt() != at.id) throw new IOException("Wrong fleet version or sector");
        var data = new FleetVoyages(at, Team.get(in.readInt()));
        var sectors = at.planet.sectors;
        data.plans.nextNumber = in.readInt();
        for (int n = count(in, 1000000); n > 0; n--) data.receipts.add(readId(in));
        if (version >= 3) {
            for (int n = count(in, 1000000); n > 0; n--) data.declined.add(readId(in));
        }
        for (int n = count(in, 65536); n > 0; n--) {
            UUID id = readId(in);
            int number = in.readInt();
            Sector target = sectors.get(in.readInt());
            List<Sector> path = new ArrayList<>();
            for (int i = count(in, sectors.size); i > 0; i--) path.add(sectors.get(in.readInt()));
            if (path.size() < 2 || path.get(0) != at) throw new IOException("Invalid fleet route");
            var exit = new SeaExit(in.readInt(), in.readInt(), in.readInt());
            var v = new Voyage(id, number, target, path, exit);
            v.due = in.readLong();
            long savedAt = in.readLong();
            // The vanilla universe clock is flushed less often than the world.
            if (!v.assembling()) v.due = Math.max(0L, v.due - Math.max(0L, savedAt - Voyage.now()));
            v.returning = in.readBoolean();
            for (int i = count(in, 65536); i > 0; i--) {
                int unitId = in.readInt();
                String type = in.readUTF();
                float hp = in.readFloat();
                byte[] bytes = new byte[count(in, 1024 * 1024)];
                in.readFully(bytes);
                v.crossed.add(new Voyage.Hull(unitId, type, hp, bytes));
            }
            v.waiting.addAll(readShips(in, data, bind));
            data.plans.reserved.addAll(v.waiting);
            data.orders.add(v);
        }
        for (int n = count(in, 65536); n > 0; n--) {
            int number = in.readInt(), target = in.readInt(), via = in.readInt();
            var members = readShips(in, data, bind);
            if (!members.isEmpty()) data.plans.restore(number, members, target < 0 ? null : sectors.get(target),
                via < 0 ? null : sectors.get(via));
        }
        // Foreign reads are bounded to this one chunk and only inspect orders and receipts.
        // Never bind a different sector's combat IDs to entities in the current world.
        if (bind) {
            if (version == 4) {
                if (!StoryLanding.active()) throw new IOException("Unexpected landing roster");
                data.encounter.readRoster(in, data, version);
            } else if (version >= 2) {
                if (!FleetSea.active()) throw new IOException("Unexpected sea encounter");
                data.encounter.read(in, data, version);
            } else if (FleetSea.active()) data.encounter.migrate(data);
        }
        return data;
    }

    /** SaveIO has no post-commit callback. Read only our chunk from the canonical sector file,
     * never from a backup, exported save or mutable global settings. Do not load another world. */
    static FleetVoyages readOther(Sector sector, boolean needReceipt) throws IOException {
        if (sector.save == null) {
            if (needReceipt && control != null) {
                var file = control.saves.getSectorFile(sector);
                if (file.exists() || SaveIO.backupFileFor(file).exists()) throw new IOException("Unindexed sector save");
            }
            return null;
        }
        var file = sector.save.file;
        if (sector.save.meta == null) {
            if (file.exists()) throw new IOException("Unverified sector save");
            return null;
        }
        var index = sector.save.meta.rules.tags.get(key);
        if (index == null || !needReceipt && !index.contains("|" + local.plans.origin.id + "|")) return null;
        try (var in = SaveIO.getStream(file)) {
            SaveIO.readHeader(in);
            if (in.readInt() != SaveIO.getSaveWriter().version) throw new IOException("Unknown sector save format");
            // v160.8 SaveVersion.write: meta, patches, content, map, entities, markers, custom.
            for (int i = 0; i < 6; i++) in.skipNBytes(count(in, Integer.MAX_VALUE));
            int length = count(in, Integer.MAX_VALUE);
            FleetVoyages data = null;
            for (int i = count(in, 65536); i > 0; i--) {
                String chunk = in.readUTF();
                int bytes = count(in, length);
                if (key.equals(chunk)) {
                    if (bytes > 64 * 1024 * 1024) throw new IOException("Oversized fleet chunk");
                    var payload = new byte[bytes];
                    in.readFully(payload);
                    data = decode(new DataInputStream(new ByteArrayInputStream(payload)), sector, false);
                } else in.skipNBytes(bytes);
            }
            // Force the inflater through the checksum before trusting ownership.
            if (in.read() != -1 || data == null) throw new IOException("Incomplete fleet save");
            return data;
        }
    }
}
