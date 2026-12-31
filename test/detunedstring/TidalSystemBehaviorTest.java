package detunedstring;

import arc.math.Mathf;
import arc.math.geom.Vec3;
import mindustry.Vars;
import mindustry.mod.Mods;
import mindustry.type.Planet;

import java.io.File;
import java.lang.reflect.Method;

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

        System.out.println("ALL 6 TIDAL SYSTEM BEHAVIORAL TESTS PASSED!");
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

        float minR = Float.MAX_VALUE;
        float maxR = 0f;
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
            float rad = Mathf.sqrt(x * x + z * z);
            if (rad < minR) minR = rad;
            if (rad > maxR) maxR = rad;
        }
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

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertNear(float actual, float expected, float eps, String msg) {
        if (Math.abs(actual - expected) > eps) {
            throw new AssertionError(msg + " (expected " + expected + ", got " + actual + ")");
        }
    }
}
