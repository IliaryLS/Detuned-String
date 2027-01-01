package detunedstring;

import arc.math.Mathf;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import mindustry.Vars;
import mindustry.mod.Mods;
import mindustry.type.Planet;
import mindustry.type.Sector;

import java.io.File;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * Headless Mindustry v160.8 behavioral test suite for the Age of Tides binary star system,
 * three-tier shattered SkyRingMesh geometry, and ~88% ocean TideworldPlanetGenerator.
 */
public class TidalSystemBehaviorTest {
    private static Mods.LoadedMod loaded;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: TidalSystemBehaviorTest <path-to-DetunedString.jar>");
        }
        loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-tidal-system-test-data");

        test1PlanetsRegisteredAndSolarSystemRoot();
        test2OrbitalRatiosMatchAgeOfTidesBaseline();
        test3SkyRingGeometryValidWithFractureGaps();
        test4TideworldGeneratorOceanCoverage();
        test5TidalEphemerisEpochMath();
        test6InterplanetaryWarpCurves();
        test7RingShadows();
        test8ChordaRelief();

        System.out.println("ALL 8 TIDAL SYSTEM BEHAVIORAL TESTS PASSED!");
    }

    private static Planet findPlanet(String baseName) {
        Planet p = Vars.content.planet("detuned-string-" + baseName);
        if (p == null) {
            p = Vars.content.planet(baseName);
        }
        return p;
    }

    private static void test1PlanetsRegisteredAndSolarSystemRoot() {
        Planet bary = findPlanet("tidal-barycenter");
        Planet yaoyang = findPlanet("yaoyang");
        Planet chaoyang = findPlanet("chaoyang");
        Planet chorda = findPlanet("chorda");
        Planet tideMoon = findPlanet("tide-moon");
        Planet frostMoon = findPlanet("frost-moon");

        assertTrue(bary != null, "T1: tidal-barycenter missing");
        assertTrue(yaoyang != null, "T1: yaoyang missing");
        assertTrue(chaoyang != null, "T1: chaoyang missing");
        assertTrue(chorda != null, "T1: chorda missing");
        assertTrue(tideMoon != null, "T1: tide-moon missing");
        assertTrue(frostMoon != null, "T1: frost-moon missing");

        assertTrue(bary.visible, "T1: barycenter must be visible=true so PlanetRenderer traverses children");
        assertTrue(!bary.accessible, "T1: barycenter must not be accessible");
        assertTrue(!bary.drawOrbit, "T1: barycenter must not draw an orbit");

        assertTrue(yaoyang.solarSystem == bary, "T1: yaoyang solarSystem must be barycenter");
        assertTrue(chaoyang.solarSystem == bary, "T1: chaoyang solarSystem must be barycenter");
        assertTrue(chorda.solarSystem == bary, "T1: chorda solarSystem must be barycenter");
        assertTrue(tideMoon.parent == chorda, "T1: tide-moon parent must be chorda");
        assertTrue(frostMoon.parent == chorda, "T1: frost-moon parent must be chorda");
        assertTrue(chorda.clipRadius >= 2.0f, "T1: chorda clipRadius must fit broken ring (got " + chorda.clipRadius + ")");
        assertTrue(chorda.accessible, "T1: chorda must be accessible");

        System.out.println("[PASS] Test 1: All 6 celestial bodies registered with valid barycenter hierarchy");
    }

    private static void test2OrbitalRatiosMatchAgeOfTidesBaseline() {
        Planet yaoyang = findPlanet("yaoyang");
        Planet chaoyang = findPlanet("chaoyang");
        Planet chorda = findPlanet("chorda");
        Planet tideMoon = findPlanet("tide-moon");
        Planet frostMoon = findPlanet("frost-moon");

        assertNear(yaoyang.orbitTime, chaoyang.orbitTime, 0.01f, "T2: binary stars must share mutual orbit period");
        float offsetDiff = Math.abs(Mathf.mod(chaoyang.orbitOffset - yaoyang.orbitOffset, 360f));
        assertNear(offsetDiff, 180f, 0.1f, "T2: binary stars must be 180 degrees opposite");
        assertNear(yaoyang.orbitRadius / chaoyang.orbitRadius, 0.8f, 0.01f, "T2: star orbit radius ratio must match inverse mass ratio (4:5 = 0.8)");
        assertNear(chorda.orbitTime / yaoyang.orbitTime, 7.65f, 0.05f, "T2: chorda period / binary period must be ~7.65");
        assertNear(frostMoon.orbitRadius / tideMoon.orbitRadius, 1.83f, 0.02f, "T2: moon radius ratio must be ~1.83");
        assertNear(frostMoon.orbitTime / tideMoon.orbitTime, 2.49f, 0.02f, "T2: moon period ratio must be ~2.49");

        System.out.println("[PASS] Test 2: Binary star, P-type planet, and twin moon orbital ratios match baseline");
    }

    private static void test3SkyRingGeometryValidWithFractureGaps() throws Exception {
        Class<?> ringClass = loaded.loader.loadClass("detunedstring.graphics.g3d.SkyRingMesh");
        int floatsPerVertex = ringClass.getField("FLOATS_PER_VERTEX").getInt(null);
        int floatsPerTri = ringClass.getField("FLOATS_PER_TRIANGLE").getInt(null);
        Method build = ringClass.getMethod("buildGeometry", float.class);
        Method isGap = ringClass.getMethod("isGap", float.class, int.class);

        float[] verts = (float[]) build.invoke(null, 1.0f);
        assertTrue(verts != null && verts.length > 0, "T3: SkyRingMesh geometry must be non-empty");
        assertTrue(verts.length % floatsPerTri == 0, "T3: buffer length must be a multiple of triangle stride (" + floatsPerTri + ")");
        verifyFaces(verts, floatsPerVertex);
        Method debris = loaded.loader.loadClass("detunedstring.graphics.g3d.SkyRingGeometry")
            .getMethod("debris", float.class, int.class);
        int stride = floatsPerVertex + 3;
        for (int group = 0; group < 3; group++) {
            float[] shards = (float[])debris.invoke(null, 1f, group);
            verifyFaces(shards, stride);
            float span = 0f;
            for (int i = 0; i < shards.length; i += stride) {
                int p = i + floatsPerVertex;
                float pivot = Mathf.len(shards[p], shards[p + 2]);
                assertTrue(pivot > 1.25f && pivot < 1.65f, "T3: invalid independent debris pivot");
                int first = p - (i / stride % 3) * stride;
                for (int axis = 0; axis < 3; axis++) {
                    assertTrue(shards[p + axis] == shards[first + axis], "T3: tumbling would split a triangle");
                }
                float distance = Vec3.len(shards[i] - shards[p], shards[i + 1] - shards[p + 1], shards[i + 2] - shards[p + 2]);
                assertTrue(distance < .08f, "T3: debris rotating about a distant pivot");
                span = Math.max(span, distance);
            }
            assertTrue(span > .045f, "T3: missing large wreckage assembly");
        }

        float minR = Float.MAX_VALUE;
        float maxR = 0f;
        int masts = 0;
        int vertCount = verts.length / floatsPerVertex;
        for (int i = 0; i < vertCount; i++) {
            int base = i * floatsPerVertex;
            float x = verts[base];
            float y = verts[base + 1];
            float z = verts[base + 2];
            float nx = verts[base + 3];
            float ny = verts[base + 4];
            float nz = verts[base + 5];
            assertTrue(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z), "T3: non-finite vertex position");
            assertTrue(Float.isFinite(nx) && Float.isFinite(ny) && Float.isFinite(nz), "T3: non-finite vertex normal");
            float angle = (float)Math.toDegrees(Math.atan2(z, x));
            assertTrue(angle < 49f || angle > 68f, "T3: fixed structure bridges the main fracture");
            if (Math.abs(y) > .075f) {
                if (angle > 33f && angle < 38f) masts |= y > 0 ? 1 : 2;
                if (angle > 78f && angle < 83f) masts |= y > 0 ? 4 : 8;
            }
            float rad = Mathf.sqrt(x * x + z * z);
            if (rad < minR) minR = rad;
            if (rad > maxR) maxR = rad;
        }
        assertTrue(masts == 15, "T3: both terminals need masts above and below the deck");
        assertTrue(minR >= 1.25f && maxR <= 1.65f,
            "T3: ring radial bounds must stay inside [1.25, 1.65], got [" + minR + ", " + maxR + "]");

        // Verify staggered fracture gaps exist on all 3 tiers
        int gapCount = 0;
        for (int tier = 0; tier < 3; tier++) {
            for (int deg = 0; deg < 360; deg += 5) {
                if ((boolean) isGap.invoke(null, (float) deg, tier)) {
                    gapCount++;
                }
            }
        }
        assertTrue(gapCount > 20 && gapCount < 120,
            "T3: expected broken fracture gaps across 3 tiers (got " + gapCount + " / 216 samples)");

        System.out.printf("[PASS] Test 3: SkyRingMesh valid (%d verts, r=[%.3f, %.3f], gaps=%d/216)%n",
            vertCount, minR, maxR, gapCount);
    }

    private static void verifyFaces(float[] data, int stride) {
        assertTrue(data.length > 0 && data.length % (3 * stride) == 0, "T3: incomplete triangle");
        Vec3 u = new Vec3(), v = new Vec3(), n = new Vec3();
        for (int i = 0; i < data.length; i += 3 * stride) {
            int b = i + stride, c = b + stride;
            u.set(data[b] - data[i], data[b + 1] - data[i + 1], data[b + 2] - data[i + 2]);
            v.set(data[c] - data[i], data[c + 1] - data[i + 1], data[c + 2] - data[i + 2]);
            n.set(data[i + 3], data[i + 4], data[i + 5]);
            assertTrue(u.crs(v).nor().dot(n) > 0.999f, "T3: back-facing or degenerate triangle");
        }
    }

    private static void test4TideworldGeneratorOceanCoverage() throws Exception {
        Class<?> genClass = loaded.loader.loadClass("detunedstring.world.planet.TideworldPlanetGenerator");
        Object gen = genClass.getConstructor().newInstance();
        genClass.getField("seed").setInt(gen, 42);
        Method isLoaded = genClass.getMethod("isBakedGridLoaded");
        Method sampleElev = genClass.getMethod("sampleElevationMeters", Vec3.class);
        Method isOcean = genClass.getMethod("isOcean", Vec3.class);

        assertTrue((boolean) isLoaded.invoke(null), "T4: baked AOT geology_v14 grid failed to load");

        int samples = 4000;
        int ocean = 0;
        float minElev = Float.MAX_VALUE;
        float maxElev = -Float.MAX_VALUE;
        float goldenAngle = (float) (Math.PI * (3.0 - Math.sqrt(5.0)));
        Vec3 v = new Vec3();
        for (int i = 0; i < samples; i++) {
            float y = 1f - (i / (float) (samples - 1)) * 2f;
            float radius = Mathf.sqrt(Math.max(0f, 1f - y * y));
            float theta = goldenAngle * i;
            v.set(Mathf.cos(theta) * radius, y, Mathf.sin(theta) * radius);
            float e = (float) sampleElev.invoke(gen, v);
            if (e < minElev) minElev = e;
            if (e > maxElev) maxElev = e;
            if ((boolean) isOcean.invoke(gen, v)) {
                ocean++;
            }
        }
        float pct = (ocean * 100f) / samples;
        assertTrue(pct >= 84f && pct <= 92f,
            "T4: AOT Tideworld ocean coverage must match ~88%, got " + pct + "%");
        assertTrue(minElev < -5000f, "T4: expected deep oceanic trenches (< -5000m), got " + minElev + "m");
        assertTrue(maxElev > 1200f, "T4: expected continental highlands (> 1200m), got " + maxElev + "m");
        System.out.printf("[PASS] Test 4: AOT geology_v14 loaded (ocean=%.1f%%, elev=[%.0fm, %.0fm], n=%d)%n",
            pct, minElev, maxElev, samples);
    }

    private static void test5TidalEphemerisEpochMath() throws Exception {
        Class<?> eph = loaded.loader.loadClass("detunedstring.world.planet.TidalEphemeris");
        Method yaoyangDeg = eph.getMethod("yaoyangAngleDeg", double.class);
        Method chaoyangDeg = eph.getMethod("chaoyangAngleDeg", double.class);
        Method chordaDeg = eph.getMethod("chordaOrbitAngleDeg", double.class);
        Method ringDeg = eph.getMethod("skyRingAngleDeg", double.class);
        double chordaPeriod = eph.getField("CHORDA_ORBIT_PERIOD_DAYS").getDouble(null);
        double binaryPeriod = eph.getField("BINARY_PERIOD_DAYS").getDouble(null);

        double[] sampleDays = {0.0, 17.3, 123.456, 365.0, 1024.75};
        for (double d : sampleDays) {
            float ya = (float) yaoyangDeg.invoke(null, d);
            float ch = (float) chaoyangDeg.invoke(null, d);
            float diff = Math.abs(Mathf.mod(ch - ya, 360f));
            assertNear(diff, 180f, 0.01f, "T5: binary stars must stay 180 deg opposite at day " + d);
        }

        // Exact period wrap checks
        assertNear((float) yaoyangDeg.invoke(null, binaryPeriod), (float) yaoyangDeg.invoke(null, 0.0), 0.01f,
            "T5: Yaoyang must wrap 360 deg after one binary period");
        assertNear((float) chordaDeg.invoke(null, chordaPeriod * 0.25), 90f, 0.01f,
            "T5: Chorda must advance 90 deg after 1/4 orbital period");
        assertNear((float) chordaDeg.invoke(null, chordaPeriod), 0f, 0.01f,
            "T5: Chorda must wrap to 0 deg after one full orbital period");
        float r0 = (float) ringDeg.invoke(null, 0.0);
        float r1 = (float) ringDeg.invoke(null, 0.05);
        assertTrue(r0 != r1, "T5: Sky Ring epoch angle must advance smoothly");

        System.out.println("[PASS] Test 5: TidalEphemeris deterministic real-clock epoch math verified");
    }

    private static void test6InterplanetaryWarpCurves() throws Exception {
        Class<?> fx = loaded.loader.loadClass("detunedstring.graphics.InterplanetaryWarpFx");
        Method alpha = fx.getMethod("computeWarpAlpha", float.class);
        Method zoom = fx.getMethod("computeWarpZoom", float.class);

        float a0 = (float) alpha.invoke(null, 0f);
        float aPeak = (float) alpha.invoke(null, 0.16f);
        float aEnd = (float) alpha.invoke(null, 1f);
        assertTrue(a0 >= 0f, "T6: warp alpha at t=0 must be >= 0");
        assertTrue(aPeak > 0.5f, "T6: warp alpha peak at t=0.16 must exceed 0.5, got " + aPeak);
        assertNear(aEnd, 0f, 0.001f, "T6: warp alpha at t=1 must fade to 0");

        float z0 = (float) zoom.invoke(null, 0f);
        float zMid = (float) zoom.invoke(null, 0.35f);
        float zEnd = (float) zoom.invoke(null, 1f);
        assertTrue(z0 > 2.2f, "T6: warp zoom start must be > 2.2, got " + z0);
        assertTrue(z0 > zMid && zMid >= zEnd, "T6: warp zoom must ease monotonically inward");
        assertNear(zEnd, 1.15f, 0.01f, "T6: warp zoom end must settle near 1.15");

        System.out.println("[PASS] Test 6: InterplanetaryWarpFx alpha & zoom easing curves verified");
    }

    private static float rayThrough(Method sample, float angle, float radius) throws Exception {
        float x = Mathf.cosDeg(angle), z = Mathf.sinDeg(angle);
        Vec3 p = new Vec3(.8660254f * x, .5f, .8660254f * z);
        Vec3 ray = new Vec3(x * radius, 0f, z * radius).sub(p).nor();
        return (float)sample.invoke(null, p, ray);
    }

    private static void test7RingShadows() throws Exception {
        Class<?> layout = loaded.loader.loadClass("detunedstring.world.planet.SkyRingLayout");
        Method sample = layout.getMethod("transmission", Vec3.class, Vec3.class);
        for (float r : new float[]{1.35f, 1.435f, 1.52f}) {
            assertNear(rayThrough(sample, 59f, r), 1f, .001f, "T7: light must pass through the main break");
            assertTrue(rayThrough(sample, 130f, r) < .65f, "T7: intact tiers must shade the planet");
        }
        for (float a : new float[]{202f, 305f}) {
            float bridge = rayThrough(sample, a, 1.435f);
            assertTrue(bridge > .7f && bridge < .95f, "T7: trusses must only partially block sunlight");
        }
        assertNear(rayThrough(sample, 130f, 1.385f), 1f, .001f, "T7: clear channel between tiers");
        assertNear((float)sample.invoke(null, Vec3.Y, Vec3.X), 1f, .001f, "T7: grazing incidence");
        assertNear((float)sample.invoke(null, Vec3.Y, Vec3.Y), 1f, .001f, "T7: ring behind observer");

        Method orientation = layout.getMethod("orientation", double.class, Mat3D.class);
        Mat3D pose = (Mat3D)orientation.invoke(null, 0d, new Mat3D());
        Mat3D later = (Mat3D)orientation.invoke(null, 2.501 / 24d, new Mat3D());
        assertTrue(Mat3D.rot(Vec3.X.cpy(), pose).dst(Mat3D.rot(Vec3.X.cpy(), later)) < .001f,
            "T7: orbital rotation must not inherit the planet's daily spin");
        Method at = layout.getMethod("transmissionAt", Sector.class, double.class, Vec2.class);
        Vec2 lights = new Vec2();
        for (Sector sector : new Sector[]{null, mindustry.content.Planets.serpulo.sectors.first()}) {
            at.invoke(null, sector, 0d, lights.setZero());
            assertTrue(lights.x == 1f && lights.y == 1f, "T7: non-Chorda surface must remain unchanged");
        }
        System.out.println("[PASS] Test 7: shared ring gaps, trusses, orbital frame and non-Chorda fallback");
    }

    private static Vec3 at(double longitude, double latitude) {
        double lon = Math.toRadians(longitude), lat = Math.toRadians(latitude);
        return new Vec3((float)(Math.cos(lat) * Math.cos(lon)), (float)Math.sin(lat),
            (float)(Math.cos(lat) * Math.sin(lon)));
    }

    private static void test8ChordaRelief() throws Exception {
        Planet chorda = findPlanet("chorda");
        // Hash the uncompressed header and all original float32 samples, independent of gzip version.
        try (var raw = loaded.loader.getResourceAsStream("planets/tideworld-geo.bin.gz");
             var in = new GZIPInputStream(raw)) {
            byte[] data = in.readAllBytes();
            assertTrue(data.length == 8 + 1440 * 720 * Float.BYTES, "T8: incomplete geology_v14");
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
            assertTrue(sha.equals("426625a1bdbafa4663bb7a7bef6c3ac944deec47582e4590ff144148e564c499"),
                "T8: packaged elevations differ from AOT geology_v14");
        }
        var gen = chorda.generator;
        Method sample = gen.getClass().getMethod("sampleElevationMeters", Vec3.class);
        Vec3 summit = at(-103.125, 47.375), trench = at(-33.875, 1.375);
        assertNear((float)sample.invoke(gen, summit), 2358.2964f, .01f, "T8: highest cell centre");
        assertNear((float)sample.invoke(gen, trench), -9854.8584f, .01f, "T8: deepest cell centre");
        assertNear((float)sample.invoke(gen, new Vec3(3, 0, 0)), -3830.8706f, .01f, "T8: four-cell mean");
        for (float z : new float[]{0f, -0f}) {
            assertNear((float)sample.invoke(gen, new Vec3(-1f, 0f, z)), -4930.719f, .01f, "T8: longitude seam");
        }
        assertNear((float)sample.invoke(gen, Vec3.Y), -5062.897f, .01f, "T8: north edge");
        assertNear((float)sample.invoke(gen, new Vec3(0, -1, 0)), -5524.787f, .01f, "T8: south edge");
        assertTrue(gen.getHeight(trench) == 0f, "T8: bathymetry must not lower sea level");
        float peakRadius = 1f + .2f * gen.getHeight(summit);
        assertTrue(peakRadius > 1.10f && peakRadius < 1.12f, "T8: mountain relief or cloud clearance");
        Set<Integer> land = Set.of(6, 17, 35, 41, 42, 46, 47, 58, 59, 63, 64, 65);
        int surface = 0;
        for (Sector s : chorda.sectors) {
            if (s.tile.tiles.length == 0) continue;
            surface++;
            assertTrue((gen.getHeight(s.tile.v) > 0f) == land.contains(s.id), "T8: sea chart changed at " + s.id);
        }
        assertTrue(surface == 92, "T8: surface mesh must not change campaign divisions");
        System.out.printf("[PASS] Test 8: full AOT DEM, cell centres, seam, peak %.5f R, %d sea and %d land%n",
            peakRadius, surface - land.size(), land.size());
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertNear(float actual, float expected, float eps, String msg) {
        if (!Float.isFinite(actual) || Math.abs(actual - expected) > eps) {
            throw new AssertionError(msg + " (expected " + expected + ", got " + actual + ")");
        }
    }
}
