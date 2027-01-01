package detunedstring.world.planet;

import arc.math.Mathf;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import detunedstring.content.DetunedPlanets;
import detunedstring.content.DetunedSectors;
import mindustry.type.Sector;

/** Shared by the mesh, the planet shaders and the local daylight at a sector's centre. */
public final class SkyRingLayout {
    public static final int SEGMENTS = 96;
    public static final float STEP = 360f / SEGMENTS;
    public static final float EDGE = 0.007f;
    public static final int HUB = 8;
    private static final Mat3D hubOrbit = new Mat3D();
    private static final float[] inner = {1.33f, 1.40f, 1.50f};
    private static final float[] outer = {1.37f, 1.47f, 1.54f};
    private static final float[] opacity = {0.42f, 0.74f, 0.92f};

    private SkyRingLayout() {}

    public static float inner(int tier) { return inner[tier]; }
    public static float outer(int tier) { return outer[tier]; }

    private static Vec3 localHub(Vec3 out) {
        double angle = Math.toRadians((HUB + .5f) * STEP);
        float r = (inner(1) + outer(1)) * .5f * (float)Math.cos(Math.toRadians(.5f * STEP));
        return out.set((float)Math.cos(angle) * r, 0, (float)Math.sin(angle) * r);
    }

    /** Centre of the repairable interchange, relative to Chorda in planetary radii. */
    public static Vec3 hubPosition(double days, Vec3 out) {
        return Mat3D.rot(localHub(out), orientation(days, hubOrbit));
    }

    /** Leave the independent beacon at the fracture lit even before the line is restored. */
    public static boolean onHubCircuit(int bay) {
        return bay > 0 && bay <= HUB;
    }

    // Damage is authored in whole bays. A plate and its shadow end on the same edge.
    private static float centre(float degrees) {
        return ((int)(Mathf.mod(degrees, 360f) / STEP) + 0.5f) * STEP;
    }

    public static boolean gap(float degrees, int tier) {
        float a = centre(degrees);
        return switch (tier) {
            case 0 -> (a > 44f && a < 74f) || (a > 196f && a < 207f);
            case 1 -> a > 39f && a < 80f;
            case 2 -> (a > 34f && a < 83f) || (a > 186f && a < 217f) || (a > 301f && a < 311f);
            default -> throw new IllegalArgumentException("Invalid tier " + tier);
        };
    }

    public static boolean truss(float degrees) {
        float a = centre(degrees);
        return (a > 182f && a < 221f) || (a > 295f && a < 315f);
    }

    public static boolean damaged(float degrees) {
        float a = centre(degrees);
        return (a > 31f && a < 86f) || truss(a);
    }

    /** One RGB texel per bay, from the inner conduit to the shade panels. */
    public static float opacity(int bay, int tier) {
        float degrees = bay * STEP;
        if (gap(degrees, tier)) return 0f;
        if (tier == 1 && truss(degrees)) return 0.18f;
        return opacity[tier];
    }

    /** Inertial frame. The planet's daily rotation only moves the observer, never the ring. */
    public static Mat3D orientation(double days, Mat3D out) {
        return out.setToRotation(Vec3.X, 21f).rotate(Vec3.Z, 8f)
            .rotate(Vec3.Y, TidalEphemeris.skyRingAngleDeg(days));
    }

    /** No GL context or mutable universe positions needed while a sector is open. */
    public static final class Frame {
        public final Mat3D ring = new Mat3D();
        public final Vec3 primary = new Vec3(), secondary = new Vec3();
        public float companion;
        private final Vec3 observer = new Vec3();
        private final Vec3 east = new Vec3(), moon = new Vec3();
        private final Mat3D spin = new Mat3D();

        public void set(double days) {
            orientation(days, ring);
            float orbit = TidalEphemeris.chordaOrbitAngleDeg(days);
            float x = DetunedPlanets.chorda.orbitRadius * Mathf.cosDeg(orbit);
            float z = DetunedPlanets.chorda.orbitRadius * Mathf.sinDeg(orbit);
            float a = star(primary, x, z, TidalEphemeris.yaoyangAngleDeg(days), DetunedPlanets.yaoyang.orbitRadius, 1.70f);
            float b = star(secondary, x, z, TidalEphemeris.chaoyangAngleDeg(days), DetunedPlanets.chaoyang.orbitRadius, 0.75f);
            companion = b / (a + b);
        }

        private float star(Vec3 dir, float x, float z, float angle, float radius, float luminosity) {
            dir.set(radius * Mathf.cosDeg(angle) - x, 0f, radius * Mathf.sinDeg(angle) - z);
            float power = luminosity / dir.len2();
            Mat3D.unrotate(dir.nor(), ring);
            return power;
        }

        private void sample(Sector sector, double days, Vec2 out, Vec2 elevation) {
            set(days);
            if (DetunedSectors.skyRingHub != null && sector == DetunedSectors.skyRingHub.sector) {
                // No ground horizon in orbit. Only Chorda itself can eclipse the two suns.
                localHub(observer);
                out.set(orbitalLight(primary), orbitalLight(secondary));
                if (elevation != null) elevation.set(1f, 1f);
                return;
            }
            spin.setToRotation(Vec3.Y, TidalEphemeris.chordaRotationDeg(days));
            Mat3D.rot(observer.set(sector.tile.v).nor(), spin);
            Mat3D.unrotate(observer, ring);
            out.set(transmission(observer, primary), transmission(observer, secondary));
            if (elevation != null) elevation.set(observer.dot(primary), observer.dot(secondary));
        }

        // Local east component, sine of altitude and reflected fraction of both suns.
        private void moon(Vec3 out, float angle) {
            moon.set(Mathf.cosDeg(angle), 0f, Mathf.sinDeg(angle));
            Mat3D.unrotate(moon, ring);
            float altitude = observer.dot(moon);
            float phase = .5f - .5f * Mathf.lerp(moon.dot(primary), moon.dot(secondary), companion);
            out.set(east.dot(moon), altitude, smooth(altitude / .28f) * Mathf.clamp(phase));
        }

        private float orbitalLight(Vec3 ray) {
            float near = Math.min(0f, observer.dot(ray));
            return smooth((observer.len2() - near * near - .94f) / .11f);
        }
    }

    // Match the linear interpolation of the 96 x 1 map and the soft radial edges in the shader.
    public static float transmission(Vec3 p, Vec3 ray) {
        float sunlight = p.dot(ray);
        if (sunlight <= 0f || Math.abs(ray.y) < 0.0001f) return 1f;
        float t = -p.y / ray.y;
        if (t <= 0f) return 1f;
        float x = p.x + ray.x * t, z = p.z + ray.z * t;
        float r = Mathf.len(x, z);
        for (int tier = 0; tier < 3; tier++) {
            float d = Math.min(r - inner[tier], outer[tier] - r);
            if (d <= -EDGE) continue;
            float u = Mathf.mod((float)Math.toDegrees(Math.atan2(z, x)), 360f) / STEP - 0.5f;
            int i = Mathf.floor(u);
            float block = Mathf.lerp(opacity(i, tier), opacity(i + 1, tier), u - i);
            return 1f - block * smooth((d + EDGE) / (2f * EDGE)) * smooth(sunlight / 0.08f);
        }
        return 1f;
    }

    private static float smooth(float t) {
        t = Mathf.clamp(t);
        return t * t * (3f - 2f * t);
    }

    private static final Frame surface = new Frame();

    /** Sample both stellar elevations (sine of altitude) and both transmission factors together. */
    public static void daylight(Sector sector, Vec2 out, Vec2 elevation) {
        sampleAt(sector, TidalEphemeris.currentEpochDays(), out, elevation);
    }

    /** Reuse the surface frame for lunar phase and position at the same clock instant. */
    public static void lighting(Sector sector, Vec2 out, Vec2 elevation, Vec3 tide, Vec3 frost) {
        double days = TidalEphemeris.currentEpochDays();
        sampleAt(sector, days, out, elevation);
        tide.setZero();
        frost.setZero();
        // The orbital hub and maps without a surface sky report both elevations as one.
        if (Math.max(elevation.x, elevation.y) >= -.04f) return;
        Mat3D.rot(surface.east.set(sector.tile.v).crs(Vec3.Y).nor(), surface.spin);
        Mat3D.unrotate(surface.east, surface.ring);
        surface.moon(tide, TidalEphemeris.tideMoonAngleDeg(days));
        surface.moon(frost, TidalEphemeris.frostMoonAngleDeg(days));
    }

    public static void transmissionAt(Sector sector, double days, Vec2 out) {
        sampleAt(sector, days, out, null);
    }

    private static void sampleAt(Sector sector, double days, Vec2 out, Vec2 elevation) {
        if (sector == null || sector.planet != DetunedPlanets.chorda) {
            out.set(1f, 1f);
            if (elevation != null) elevation.set(1f, 1f);
            return;
        }
        surface.sample(sector, days, out, elevation);
    }
}
