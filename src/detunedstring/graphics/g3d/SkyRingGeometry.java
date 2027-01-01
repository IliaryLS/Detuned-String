package detunedstring.graphics.g3d;

import arc.graphics.Color;
import arc.math.Rand;
import arc.math.geom.Vec3;
import arc.struct.FloatSeq;

import static detunedstring.world.planet.SkyRingLayout.*;

/** Static metalwork and independently tumbling wreckage, in the orbital frame of SkyRingLayout. */
public final class SkyRingGeometry {
    // Model each bay in thousandths of a planetary radius. X runs along the arc, Y points
    // outwards from the main spine, Z is normal to the orbital plane. Sizes are half-extents.
    private static final float scale = 1000f;
    private static final float spine = orbit(1), tide = orbit(0) - spine, shade = orbit(2) - spine;
    private static final double halfStep = Math.toRadians(STEP * .5f);
    // Blue channel of non-emissive vertices, in steps of 64 (see detuned-string-ring.frag).
    private static final int plain = 0, hatch = 64, louvers = 128, window = 192;

    private static final class Finish {
        final float paint, light;

        Finish(String metal) {
            paint = Color.valueOf(metal).toFloatBits();
            light = 0f;
        }

        Finish(String metal, String lamp, float level) {
            paint = Color.valueOf(metal).toFloatBits();
            light = Color.valueOf(lamp).a(level).toFloatBits();
        }
    }

    private static final Finish recess = new Finish("202938"), rail = new Finish("414f65"),
        steel = new Finish("72839a"), hull = new Finish("a0afbd"), rim = new Finish("dce3e6"),
        panel = new Finish("4e6082"), vane = new Finish("667da0"), pipe = new Finish("347589"),
        bronze = new Finish("9d5733"), ochre = new Finish("dc9546"), scar = new Finish("625257"),
        coolant = new Finish("407e94", "46dcea", .64f), regulator = new Finish("98dbea", "84f8ff", .9f),
        bus = new Finish("c78744", "ffb14c", .70f), hub = new Finish("efb564", "ffd77a", .85f),
        beacon = new Finish("ffdc91", "ffe6ab", 1f), warning = new Finish("c35d39", "ff733c", .82f);

    private final float unit;
    private final FloatSeq vertices;
    private final Vec3 origin = new Vec3(), tangent = new Vec3(), radial = new Vec3();
    private final Vec3 normal = new Vec3(), edge = new Vec3();
    private final Vec3[] top = new Vec3[8], bottom = new Vec3[8];
    private final boolean loose;
    private boolean hubCircuit;

    private SkyRingGeometry(float radius, boolean loose) {
        this.loose = loose;
        unit = radius / scale;
        vertices = new FloatSeq(loose ? 20000 : SEGMENTS * 6144);
        for (int i = 0; i < top.length; i++) {
            top[i] = new Vec3();
            bottom[i] = new Vec3();
        }
    }

    private static float orbit(int tier) {
        return (inner(tier) + outer(tier)) * (.5f * scale);
    }

    public static float[] build(float radius) {
        SkyRingGeometry geom = new SkyRingGeometry(radius, false);
        for (int i = 0; i < SEGMENTS; i++) geom.sector(i);
        return geom.vertices.toArray();
    }

    private void orient(float degrees, float orbit, float height) {
        double angle = Math.toRadians(degrees);
        radial.set((float)Math.cos(angle), 0, (float)Math.sin(angle));
        tangent.set(-radial.z, 0, radial.x);
        origin.set(radial).scl(orbit).add(0, height, 0);
    }

    private void sector(int i) {
        float angle = (i + .5f) * STEP;
        orient(angle, spine * (float)Math.cos(halfStep), 0);
        boolean inside = !gap(angle, 0), middle = !gap(angle, 1), outside = !gap(angle, 2);
        boolean exposed = truss(angle);
        int end = gap(angle + STEP, 1) ? 1 : gap(angle - STEP, 1) ? -1 : 0;
        boolean station = middle && !exposed && (end != 0 || i % 8 == 0);
        if (inside) conduit(i, angle);
        hubCircuit = onHubCircuit(i);
        if (middle) {
            if (exposed) lattice(i);
            else if (station) interchange(i, end);
            else deck(i);
        }
        if (outside) shutters(i, angle);
        if (middle && (station || i % 4 == 0 || exposed && i % 2 == 0)) {
            if (inside) bridge(-1, station);
            if (outside) bridge(1, station);
        }
        hubCircuit = false;
    }

    // The pipe is visible through its cradle. Pressure collars stand proud of the inner rim.
    private void conduit(int i, float angle) {
        box(0, tide, 0, 44.3f, 19, 7, rail);
        boolean collar = i % 6 == 0;
        boolean live = !damaged(angle) || i % 3 != 0;
        cover(0, tide, 43, 14, 7, 12, 4, live ? coolant : pipe, pipe);
        if (collar) {
            octagon(0, tide, 23, 26, 16, 9, hull);
            octagon(0, tide, 17, 20, 18, 7, recess);
            box(0, tide, 0, 10, 16, 20, live ? regulator : steel);
            box(0, tide - 26, 0, 11, 5, 10, pipe);
            box(0, tide - 31, 0, 7, 2, 5, live ? coolant : rail);
        } else if (i % 2 == 0) {
            box(0, tide, 0, 5, 20, 13, steel);
        }
        for (int s = -1; s <= 1; s += 2) {
            if (!gap(angle + s * STEP, 0)) continue;
            box(s * 37, tide, 0, 6, 21, 14, scar);
            beam(s * 41, tide - 9, 0, s * 73, tide - 11, 6, 6, 6, pipe);
            beam(s * 41, tide + 9, 0, s * 64, tide + 13, -9, 5, 4, steel);
            beam(s * 70, tide - 11, 6, s * 83, tide - 18, 17, 4, 4, steel);
            box(s * 56, tide - 10, 3, 3, 8, 8, rail);
            beam(s * 60, tide + 13, -9, s * 75, tide + 10, -12, 2, 2, bronze);
            beam(s * 41, tide, 0, s * 70, tide + 1, -4, 2, 2, pipe);
        }
    }

    // Two raised shoulders leave the amber bus in a recessed central channel.
    private void deck(int i) {
        box(0, 0, 0, 47, 34, 10, rail);
        box(0, 0, 0, 47, 6, 13, bus);
        for (int s = -1; s <= 1; s += 2) {
            boolean longPlate = (i + (s > 0 ? 1 : 0)) % 4 != 0;
            cover(0, s * 21, longPlate ? 45 : 33, 14, 10, longPlate ? 17 : 22, 4,
                longPlate ? (s > 0 ? steel : hull) : rim, longPlate ? hull : steel);
            if (!longPlate) {
                box(0, s * 36, 0, 19, 5, 13, recess);
                box(0, s * 41, 0, 12, 2, 6, bus);
            }
        }
    }

    // Separate tilted shade panels with a lip at the hinge. Torn panels leave the spar exposed.
    private void shutters(int i, float angle) {
        box(0, shade - 14, 0, 49.6f, 6, 6, rail);
        boolean torn = damaged(angle);
        for (int s = -1; s <= 1; s += 2) {
            float x = s * 25;
            if (gap(angle + s * STEP, 2) || torn && s < 0 && i % 2 == 0) {
                beam(x, shade - 15, 0, x + s * 10, shade + 16, -13, 5, 3, steel);
                beam(x + 8, shade - 15, 0, x + 7, shade + 2, 9, 3, 2, scar);
                continue;
            }
            int h = torn ? s * 23 : i % 4 < 2 ? 9 : -9;
            beam(x, shade - 15, 0, x, shade + 19, h, 23, 5, i % 4 == 0 ? vane : panel);
            box(x, shade + 19, h, 22, 3, 6, i % 4 == 0 ? rim : steel);
        }
        if (i % 4 == 0 && !torn) box(0, shade - 10, 0, 8, 12, 11, hull);
    }

    private void bridge(int side, boolean station) {
        float y = side * 52;
        if (station) {
            for (int s = -1; s <= 1; s += 2) {
                beam(s * 32, side * 23, 0, s * 12, side * 73, 0, 7, 8, steel);
            }
            box(0, y, 0, 10, 24, 11, rail);
            box(0, y, 0, 4, 22, 13, side < 0 ? coolant : ochre);
            box(0, side * 69, 0, 18, 7, 15, hull);
        } else {
            box(0, y, 0, 7, 23, 6, steel);
            box(0, y, 0, 9, 6, 8, rail);
        }
    }

    // Triangulated open bays. Alternating peaks give the exposed structure depth edge-on.
    private void lattice(int i) {
        int s = i % 2 == 0 ? 1 : -1;
        box(0, -30, 0, 46, 5, 10, steel);
        // The outboard rail has lost its skin, exposing an open side truss.
        box(0, 30, -9, 48, 5, 3, rail);
        box(0, 30, 9, 48, 5, 3, steel);
        beam(-49, 30, -9, 0, 30, 9, 3, 2, steel);
        beam(0, 30, 9, 49, 30, -9, 3, 2, steel);
        beam(-46, -27, 0, 0, 28, 9 * s, 4, 5, hull);
        if (i % 5 != 0) {
            beam(0, 28, 9 * s, 46, -27, 0, 4, 5, steel);
        } else {
            beam(0, 28, 9 * s, 17, 7, 25 * s, 4, 4, scar);
            beam(31, -2, -16 * s, 46, -27, 0, 4, 4, hull);
        }
        box(0, 30, 0, 7, 8, 15, i % 3 == 0 ? ochre : rail);
        box(0, 30, 0, 4, 5, 17, steel);
        box(-41, -30, 0, 5, 7, 12, rail);
        if (i % 3 == 0) {
            beam(-40, -26, 7, -34, 12, 22 * s, 10, 3, rail);
            beam(-30, -26, 7, -27, 1, 19 * s, 3, 4, bronze);
        }
    }

    private void interchange(int i, int end) {
        boolean terminal = end != 0;
        box(0, 0, 0, 47, 32, 13, recess);
        box(0, 0, 0, 47, 7, 18, bus);
        octagon(0, 0, 43, 42, 20, 16, steel);
        octagon(0, 0, 38, 37, 25, 14, rim);
        octagon(0, 0, 30, 29, 28, 12, recess);
        for (int s = -1; s <= 1; s += 2) {
            box(0, s * 38, 0, 13, 7, 27, rail);
            box(0, s * 40, 0, 8, 3, 29, s < 0 ? coolant : hub);
            if (s != end) {
                box(s * 39, 0, 0, 6, 15, 24, bronze);
                box(s * 39, 0, 0, 4, 9, 26, hub);
            }
        }
        if (terminal) {
            lighthouse(end);
            rupture(end);
        } else {
            octagon(0, 0, 25, 24, 32, 10, ochre);
            octagon(0, 0, 19, 18, 35, 8, hub);
            octagon(0, 0, 12, 11, 38, 5, rail);
            if (i % 3 == 0) {
                box(0, 0, 0, 5, 5, 53, hull);
                box(0, 0, 0, 3, 3, 64, hub);
            }
        }
    }

    private void lighthouse(int end) {
        octagon(0, 0, 26, 26, 35, 11, bronze);
        octagon(0, 0, 23, 23, 40, 10, hub);
        octagon(0, 0, 18, 18, 47, 8, rail);
        octagon(0, 0, 13, 13, 54, 5, beacon);
        for (int s = -1; s <= 1; s += 2) {
            box(end * 25, s * 16, 0, 5, 7, 33, hull);
            box(end * 25, s * 16, 0, 3, 4, 36, steel);
            box(end * 9, s * 34, 0, 4, 4, 29, ochre);
            // A pair of stepped radio masts straddles the optic. One sheared off at its base.
            float x = -end * 14, y = s * 25;
            int height = end < 0 && s > 0 ? 43 : s > 0 ? 82 : 62;
            box(x, y, 0, 7, 5, 38, steel);
            box(x, y, 0, 4, 4, height, hull);
            if (height > 45) {
                box(x, y, 0, 2, 2, height + 20, ochre);
                for (int z = -1; z <= 1; z += 2) {
                    box(x, y, z * (height - 8), 5, 5, 6, rail);
                    box(x, y, z * (height + 21), 3, 3, 4, warning);
                }
            }
        }
    }

    // Rails, skins and cable ends fail at different distances from the last intact bulkhead.
    private void rupture(int s) {
        box(s * 44, 0, 0, 5, 33, 17, scar);
        box(s * 47, 0, 0, 3, 28, 14, recess);
        for (int j = -1; j <= 1; j += 2) {
            boolean longRail = s == j;
            int x = longRail ? 110 : 76, y = j * (longRail ? 39 : 25), h = longRail ? -12 : 8;
            beam(s * 44, j * 26, 0, s * x, y, h, 5, 7, steel);
            beam(s * 42, j * 23, 12, s * (x - 11), y - 6 * j, 16 + 12 * j, 6, 3, hull);
            beam(s * 44, j * 24, -13, s * 68, j * 21, -23, 8, 3, rail);
            if (longRail) {
                beam(s * 71, j * 31, -6, s * 103, -j * 4, -27, 3, 4, hull);
                beam(s * 95, y, h, s * 136, y + j * 14, h - 21, 3, 3, scar);
                beam(s * 82, j * 33, -6, s * 111, y - j * 19, 35, 6, 2, rail);
            }
            box(s * 50, j * 15, 0, 3, 5, 6, bronze);
            box(s * 54, j * 15, 0, 2, 3, 3, warning);
            box(s * 48, j * 24, 0, 4, 8, 19, rail);
            box(s * 48, j * 24, 0, 2, 6, 20, ochre);
        }
        beam(s * 45, 0, 0, s * 75, 0, 0, 7, 5, bronze);
        beam(s * 47, 0, 4, s * 69, 0, 4, 4, 3, bus);
        beam(s * 72, 3, 0, s * 91, 4, 13, 2, 2, ochre);
        beam(s * 73, -4, 0, s * 89, -10, -6, 2, 2, steel);
        beam(s * 88, -10, -6, s * 117, -13, -4, 2, 2, bronze);
    }

    /** Large recognisable assemblies and smaller fragments all turn about their own centres. */
    public static float[] debris(float radius, int group) {
        SkyRingGeometry geom = new SkyRingGeometry(radius, true);
        Rand rand = new Rand(20261231L + group);
        // Keep open space between the two ends. Only a stripped span crosses the middle.
        switch (group) {
            case 0 -> {
                geom.orient(46, 1497, -55);
                geom.derelict();
            }
            case 1 -> {
                geom.orient(68, 1382, 62);
                geom.wing();
            }
            case 2 -> {
                geom.orient(56, 1415, -43);
                geom.skeleton();
            }
        }
        for (int i = 0; i < 23; i++) {
            float angle = i < 8 ? 46 + rand.range(4f) : i < 15 ? 71 + rand.range(4f)
                : i < 18 ? 59 + rand.range(9f) : i < 21 ? 202 + rand.range(13f) : 305 + rand.range(8f);
            float orbit = rand.random(1308f, 1560f);
            float height = rand.random(32f, 103f) * (rand.chance(.5f) ? 1 : -1);
            geom.orient(angle, orbit, height);
            geom.fragment(rand, i);
        }
        return geom.vertices.toArray();
    }

    private void derelict() {
        beam(-46, -23, 0, 38, -23, 0, 5, 7, steel);
        beam(-29, 24, 0, 57, 24, 0, 5, 7, rail);
        beam(-4, -23, 0, 33, 24, 0, 4, 5, hull);
        beam(-37, 16, 0, -3, -23, 0, 3, 5, rail);
        box(-21, 0, 0, 12, 29, 11, scar);
        box(-26, 0, 0, 3, 27, 12, ochre);
        beam(-42, -12, 9, 10, -15, 17, 9, 3, hull);
        beam(-35, 0, 0, 15, -2, 3, 3, 4, bronze);
        beam(25, 24, 0, 43, 35, -17, 4, 2, steel);
    }

    private void wing() {
        box(0, -17, 0, 56, 5, 6, steel);
        beam(-18, -18, 0, -18, 21, 9, 21, 4, vane);
        box(-18, 21, 9, 21, 3, 5, rim);
        beam(23, -18, 0, 31, 13, -19, 13, 4, panel);
        box(5, -18, 0, 6, 9, 9, bronze);
    }

    private void skeleton() {
        beam(-56, 10, 0, 23, 9, 0, 4, 4, hull);
        beam(-42, 9, 0, -7, -18, 0, 3, 3, steel);
        beam(-7, -18, 0, 11, 7, 0, 3, 3, rail);
        beam(-12, -18, 0, 51, -22, -8, 4, 4, steel);
        box(-28, 10, 0, 5, 7, 7, bronze);
    }

    private void fragment(Rand rand, int i) {
        float length = rand.random(5f, 16f);
        float w = rand.random(2f, 7f);
        Finish color = rand.chance(.33f) ? hull : rand.chance(.6f) ? steel : scar;
        if (i % 7 == 0) {
            beam(-17, -3, 0, 19, 2, 2, 4, 4, color);
            box(-11, -2, 0, 5, 7, 6, i % 2 == 0 ? bronze : pipe);
            beam(-14, -3, 0, -22, 11, 3, 3, 2, steel);
        } else if (i % 3 == 0) {
            // A sheared corner of a plate, with one edge folded away.
            corner(0, -length, -w, 0, 2);
            corner(1, length, -w, 0, 2);
            corner(2, length * .3f, w, 0, 2);
            corner(3, -length * .8f, w, 0, 2);
            solid(4, color);
            beam(-length * .65f, w, 0, length * .2f, w + 3, 4, 2, 2, rail);
        } else {
            beam(-length, -w, 0, length, w, rand.range(7f), w, 2, color);
        }
    }

    private void point(Vec3 p, float x, float y, float z) {
        p.set(origin).mulAdd(tangent, x).mulAdd(radial, y).add(0, z, 0);
    }

    private void corner(int i, float x, float y, float z, float h) {
        point(top[i], x, y, z + h);
        point(bottom[i], x, y, z - h);
    }

    private void box(float x, float y, float z, float w, float d, float h, Finish finish) {
        corner(0, x - w, y - d, z, h);
        corner(1, x + w, y - d, z, h);
        corner(2, x + w, y + d, z, h);
        corner(3, x - w, y + d, z, h);
        solid(4, finish);
    }

    private void octagon(float x, float y, float w, float d, float h, float cut, Finish finish) {
        corner(0, x - w + cut, y - d, 0, h);
        corner(1, x + w - cut, y - d, 0, h);
        corner(2, x + w, y - d + cut, 0, h);
        corner(3, x + w, y + d - cut, 0, h);
        corner(4, x + w - cut, y + d, 0, h);
        corner(5, x - w + cut, y + d, 0, h);
        corner(6, x - w, y + d - cut, 0, h);
        corner(7, x - w, y - d + cut, 0, h);
        solid(8, finish);
    }

    /** Cladding on both faces of a solid deck, omitting the hidden bases. */
    private void cover(float x, float y, float w, float d, float base, float h, float bevel,
                       Finish paint, Finish trim) {
        for (int i = 0; i < 4; i++) {
            int dx = i == 0 || i == 3 ? -1 : 1, dy = i < 2 ? -1 : 1;
            corner(i, x + dx * (w - bevel), y + dy * (d - bevel), 0, h);
            corner(i + 4, x + dx * w, y + dy * d, 0, base);
        }
        int pattern = paint == hull || paint == steel || paint == rim ? hatch : plain;
        face(top[0], top[1], top[2], top[3], paint, pattern);
        face(bottom[3], bottom[2], bottom[1], bottom[0], paint, pattern);
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            face(top[i], top[i + 4], top[j + 4], top[j], trim);
            face(bottom[j], bottom[j + 4], bottom[i + 4], bottom[i], trim);
        }
    }

    /** Raked beams have vertical end cuts so plates can sit flush against their mounting rails. */
    private void beam(float x0, float y0, float z0, float x1, float y1, float z1, float w, float h, Finish finish) {
        float k = w / (float)Math.hypot(x1 - x0, y1 - y0);
        float dx = (y0 - y1) * k, dy = (x1 - x0) * k;
        corner(0, x0 - dx, y0 - dy, z0, h);
        corner(1, x1 - dx, y1 - dy, z1, h);
        corner(2, x1 + dx, y1 + dy, z1, h);
        corner(3, x0 + dx, y0 + dy, z0, h);
        solid(4, finish);
    }

    private void solid(int count, Finish finish) {
        int pattern = finish == vane || finish == panel ? louvers : plain;
        for (int i = 1; i + 2 < count; i += 2) {
            face(top[0], top[i], top[i + 1], top[i + 2], finish, pattern);
            face(bottom[i], bottom[0], bottom[i + 2], bottom[i + 1], finish, pattern);
        }
        for (int i = 0; i < count; i++) {
            int j = (i + 1) % count;
            int windows = count == 8 && finish == steel && i % 2 == 1 ? window : plain;
            face(top[i], bottom[i], bottom[j], top[j], finish, windows);
        }
    }

    private void face(Vec3 a, Vec3 b, Vec3 c, Vec3 d, Finish finish) {
        face(a, b, c, d, finish, plain);
    }

    private void face(Vec3 a, Vec3 b, Vec3 c, Vec3 d, Finish finish, int pattern) {
        normal.set(b).sub(a).crs(edge.set(c).sub(a)).nor();
        vertex(a, finish, pattern, 0, 0);
        vertex(b, finish, pattern, 255, 0);
        vertex(c, finish, pattern, 255, 255);
        vertex(a, finish, pattern, 0, 0);
        vertex(c, finish, pattern, 255, 255);
        vertex(d, finish, pattern, 0, 255);
    }

    private void vertex(Vec3 point, Finish finish, int pattern, int u, int v) {
        vertices.add(point.x * unit, point.y * unit, point.z * unit);
        vertices.add(normal.x, normal.y, normal.z);
        // Unlit faces have a spare RGB triplet. Keep alpha zero for the vanilla shader fallback.
        // Alpha is spare on opaque metal. Tag only this feeder's amber lamps and cabin windows.
        boolean switched = hubCircuit && (finish == bus || finish == hub || pattern == window);
        float paint = switched ? Float.intBitsToFloat(Float.floatToRawIntBits(finish.paint) & 0x7fffffff) : finish.paint;
        vertices.add(paint, pattern == plain ? finish.light : Color.toFloatBits(u, v, pattern, 0));
        if (loose) vertices.add(origin.x * unit, origin.y * unit, origin.z * unit);
    }
}
