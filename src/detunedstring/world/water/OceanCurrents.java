package detunedstring.world.water;

import arc.Events;
import arc.math.Mathf;
import arc.math.geom.Geometry;
import arc.math.geom.Vec2;
import arc.struct.IntSeq;
import detunedstring.world.blocks.power.CurrentGenerator;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.type.Sector;
import mindustry.world.Tile;
import mindustry.world.Tiles;

import java.util.Arrays;

import static mindustry.Vars.*;

/** World-space tidal stream. The simulation and the local overlay sample the same field. */
public final class OceanCurrents {
    private OceanCurrents() {}

    private static final int fetch = 12, basinLimit = 1024;
    public static final int wakeRange = 5;
    private static final IntSeq flood = new IntSeq();
    private static final Vec2 tide = new Vec2();
    private static double lastDays = Double.NaN;
    private static Sector lastSector;
    private static Tiles map;
    private static byte[] basin;
    private static int[] profile;
    private static boolean dirty;

    public static void registerEvents() {
        Events.on(EventType.ResetEvent.class, e -> clear());
        Events.on(EventType.WorldLoadEvent.class, e -> clear());
        // A whole coastline may change in a single tick. Invalidate once for the batch.
        Events.on(EventType.TileFloorChangeEvent.class, e -> {
            if (e.previous.isLiquid || e.floor.isLiquid) dirty = true;
        });
    }

    private static void clear() {
        map = null;
        basin = null;
        profile = null;
        lastDays = Double.NaN;
        lastSector = null;
    }

    private static void prepare() {
        if (map != world.tiles) {
            map = world.tiles;
            profile = new int[map.width * map.height];
            basin = new byte[profile.length];
        } else if (dirty) {
            Arrays.fill(profile, 0);
            Arrays.fill(basin, (byte)0);
        }
        dirty = false;
        // Match the campaign clock and the 60x custom-game clock used by marine cores.
        double days = state.isCampaign() || TidalEphemeris.astronomical()
            ? TidalEphemeris.currentEpochDays() : state.tick / 86400d;
        Sector sector = state.getSector();
        if (days != lastDays || sector != lastSector) {
            TidalEphemeris.currents(sector, days, tide);
            lastSector = sector;
            lastDays = days;
        }
    }

    // A map edge is open sea. Large inland seas also have room to circulate.
    // Only walk a given small basin once, even on an all-water map.
    private static boolean open(int start) {
        if (basin[start] != 0) return basin[start] == 1;
        flood.clear();
        flood.add(start);
        basin[start] = -1;
        byte result = 2;
        search:
        for (int i = 0; i < flood.size; i++) {
            int cell = flood.get(i), x = cell % map.width, y = cell / map.width;
            if (flood.size >= basinLimit || x == 0 || y == 0 || x == map.width - 1 || y == map.height - 1) {
                result = 1;
                break;
            }
            for (var d : Geometry.d4) {
                int next = cell + d.x + d.y * map.width;
                if (basin[next] == 1) {
                    result = 1;
                    break search;
                }
                if (basin[next] == 0 && WaterSurface.water(map.getn(x + d.x, y + d.y))) {
                    basin[next] = -1;
                    flood.add(next);
                }
            }
        }
        for (int i = 0; i < flood.size; i++) basin[flood.get(i)] = result;
        return result == 1;
    }

    private static int reach(Tile tile, int dx, int dy) {
        for (int i = 1; i <= fetch; i++) {
            Tile next = world.tile(tile.x + dx * i, tile.y + dy * i);
            if (next == null) break;
            if (!WaterSurface.water(next)) return i - 1;
        }
        return fetch;
    }

    // Store bearing and strength together. Neither depends on buildings or the camera.
    private static int terrain(Tile t) {
        int index = t.x + t.y * map.width;
        if (profile[index] != 0) return profile[index];
        int east = reach(t, 1, 0), west = reach(t, -1, 0);
        int north = reach(t, 0, 1), south = reach(t, 0, -1);
        int ne = reach(t, 1, 1), sw = reach(t, -1, -1);
        int se = reach(t, 1, -1), nw = reach(t, -1, 1);
        float h = Mathf.sqrt(east * west) / fetch, v = Mathf.sqrt(north * south) / fetch;
        float rising = Mathf.sqrt(ne * sw) / fetch, falling = Mathf.sqrt(se * nw) / fetch;
        float longest = Math.max(Math.max(h, v), Math.max(rising, falling));
        float channel = Math.max(Math.abs(h - v), Math.abs(rising - falling));
        // A single straight beach steers the stream but cannot constrict it.
        float banks = Math.max(
            Math.max(h * (fetch - Math.max(north, south)), v * (fetch - Math.max(east, west))),
            Math.max(rising * (fetch - Math.max(se, nw)), falling * (fetch - Math.max(ne, sw)))) / fetch;
        // A broad eastward stream bends towards the longest water corridor.
        float angle = 12f * Mathf.sin(t.x * .041f + t.y * .027f);
        float contrast = h - v, diagonal = rising - falling;
        if (channel > .001f) {
            float bearing = .5f * (float)Math.toDegrees(Math.atan2(diagonal, contrast));
            angle = Mathf.lerp(angle, bearing, Mathf.clamp(channel * 1.4f));
        }
        float strength = t.floor().isDeep() ? 1f : t.floor().shallow ? .48f : .68f;
        strength *= open(index) ? .56f + longest * .44f + .45f * banks : .25f;
        return profile[index] = (Math.round(strength * 1000f) << 16) | Math.round((angle + 180f) * 100f);
    }

    public static final class Flow {
        /** Unit direction, undisturbed generation factor and fraction retained after wake losses. */
        public float x, y, strength, retained;
        public float efficiency() { return strength * retained; }
    }

    /** No frame-dependent state or recursive calls to neighbouring power graphs. */
    public static void sample(Tile tile, Team team, Flow out) {
        out.retained = 1f;
        if (!WaterSurface.water(tile)) {
            out.x = out.y = out.strength = 0f;
            return;
        }
        prepare();
        int data = terrain(tile);
        float angle = (data & 65535) * .01f - 180f;
        float sign = tide.y < 0f ? -1f : 1f;
        out.x = Mathf.cosDeg(angle) * sign;
        out.y = Mathf.sinDeg(angle) * sign;
        // A residual current supplies one third of the rated power at mean tide.
        out.strength = (data >>> 16) * .001f * (1f + 2f * tide.x) / 3f;
        if (team != null) out.retained = wake(tile, team, out.x, out.y);
    }

    // Trace the upstream centreline, interpolating the two closest cells per row.
    // Only friendly turbines share a wake, so the overlay cannot locate enemy generators.
    private static float wake(Tile tile, Team team, float dx, float dy) {
        boolean horizontal = Math.abs(dx) >= Math.abs(dy);
        float major = horizontal ? dx : dy, slope = -(horizontal ? dy : dx) / Math.abs(major);
        float retained = 1f;
        for (int i = 1; i <= wakeRange; i++) {
            int along = major > 0 ? -i : i;
            float across = i * slope;
            int side = Mathf.floor(across);
            float f = across - side;
            int x = tile.x + (horizontal ? along : side), y = tile.y + (horizontal ? side : along);
            Tile a = world.tile(x, y);
            Tile b = world.tile(x + (horizontal ? 0 : 1), y + (horizontal ? 1 : 0));
            if (!WaterSurface.water(f < .5f ? a : b)) break;
            float overlap = (running(a, team) ? 1f - f : 0f) + (running(b, team) ? f : 0f);
            retained *= 1f - .25f * overlap * (wakeRange + 1 - i) / wakeRange;
        }
        return Math.max(.35f, retained);
    }

    private static boolean running(Tile t, Team team) {
        return WaterSurface.water(t) && t.block() instanceof CurrentGenerator && t.build != null
            && t.build.team == team && t.build.enabled;
    }

    /** The core's larger intake buffers local variations and never creates a turbine wake. */
    public static float coreOutput(Tile anchor, int size) {
        if (anchor == null) return 0f;
        int start = -(size - 1) / 2;
        float sum = 0f;
        for (int i = 0; i < size; i++) for (int j = 0; j < size; j++) {
            Tile t = world.tile(anchor.x + start + i, anchor.y + start + j);
            if (!WaterSurface.water(t)) return 0f;
            if (i == 0 && j == 0) prepare();
            sum += (terrain(t) >>> 16) * .001f;
        }
        return Mathf.clamp(tide.x * (.8f + .2f * sum / (size * size)), .5f, 1.5f);
    }
}
