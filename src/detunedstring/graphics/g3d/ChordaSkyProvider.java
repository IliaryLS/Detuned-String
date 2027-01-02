package detunedstring.graphics.g3d;

import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.g3d.Camera3D;
import arc.math.Mathf;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import detunedstring.content.DetunedPlanets;
import detunedstring.content.DetunedSectors;
import detunedstring.graphics.SurfaceEffects;
import detunedstring.world.campaign.SkyRingMission;
import detunedstring.world.planet.SkyRingLayout;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.Vars;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;
import mindustry.type.Sector;

/** Tier-3 live sky, binary-star ephemeris and overhead Sky Ring dome provider for Chorda. */
public final class ChordaSkyProvider implements SurfaceEffects.SkyProvider {
    private static final Color yaoyangColor = Color.valueOf("fff3d6");
    private static final Color chaoyangColor = Color.valueOf("d6f4ff");
    private static final Color tideMoonColor = Color.valueOf("f5ead6");
    private static final Color frostMoonColor = Color.valueOf("b8e4ff");

    private final SkyRingLayout.Frame frame = new SkyRingLayout.Frame();
    private final Mat3D spin = new Mat3D(), tmpMat = new Mat3D(), savedProj = new Mat3D();
    private final Vec3 normal = new Vec3(), east = new Vec3(), north = new Vec3();
    private final Vec3 worldPrimary = new Vec3(), worldSecondary = new Vec3();
    private final Vec3 obsRing = new Vec3(), moonVec = new Vec3(), moonRing = new Vec3(), savedPos = new Vec3();

    public static void register() {
        if (DetunedPlanets.chorda == null) return;
        SurfaceEffects.registerSkyProvider(DetunedPlanets.chorda, new ChordaSkyProvider());
    }

    @Override
    public void sampleSky(Planet planet, Sector sector, SurfaceEffects.SkyState out) {
        if (out == null || DetunedPlanets.chorda == null
            || DetunedPlanets.yaoyang == null || DetunedPlanets.chaoyang == null) return;

        double days = TidalEphemeris.currentEpochDays();
        out.hideSelfSurface = true;
        out.orbitalMode = SkyRingMission.inHub()
            || (sector != null && DetunedSectors.skyRingHub != null && sector == DetunedSectors.skyRingHub.sector);

        if (sector != null && !out.orbitalMode && sector.tile != null) {
            spin.setToRotation(Vec3.Y, TidalEphemeris.chordaRotationDeg(days));
            Mat3D.rot(normal.set(sector.tile.v).nor(), spin);
            east.set(sector.tile.v).crs(Vec3.Y);
            if (east.isZero(0.001f)) {
                east.set(sector.tile.v).crs(Vec3.X);
            }
            east.nor();
            Mat3D.rot(east, spin);
            north.set(normal).crs(east).nor();
        } else if (out.orbitalMode) {
            normal.set(0f, 1f, 0f);
            east.set(1f, 0f, 0f);
            north.set(normal).crs(east).nor();
        } else {
            // Representative mid-latitude surface basis (~20.5 deg N) so custom Chorda maps
            // still receive the 26.7 h solar cycle and dramatic overhead Sky Ring arc.
            spin.setToRotation(Vec3.Y, TidalEphemeris.chordaRotationDeg(days));
            normal.set(0f, 0.35f, 0.936f).nor();
            east.set(normal).crs(Vec3.Y).nor();
            Mat3D.rot(normal, spin);
            Mat3D.rot(east, spin);
            north.set(normal).crs(east).nor();
        }
        out.setBasis(normal, east, north);

        frame.set(days);
        Mat3D.rot(worldPrimary.set(frame.primary), frame.ring).nor();
        Mat3D.rot(worldSecondary.set(frame.secondary), frame.ring).nor();

        Mat3D.unrotate(obsRing.set(normal), frame.ring).nor();
        float transA = out.orbitalMode ? 1f : SkyRingLayout.transmission(obsRing, frame.primary);
        float transB = out.orbitalMode ? 1f : SkyRingLayout.transmission(obsRing, frame.secondary);

        float elevA = worldPrimary.dot(normal);
        float elevB = worldSecondary.dot(normal);

        out.starCount = 0;
        out.moonCount = 0;

        SurfaceEffects.CelestialLight starA = out.addStar();
        if (starA != null) {
            starA.set(worldPrimary.dot(east), worldPrimary.dot(north), elevA,
                yaoyangColor, 1.70f, transA, 0.062f, 1.15f);
        }

        SurfaceEffects.CelestialLight starB = out.addStar();
        if (starB != null) {
            starB.set(worldSecondary.dot(east), worldSecondary.dot(north), elevB,
                chaoyangColor, 0.75f, transB, 0.048f, 1.05f);
        }

        addMoon(out, TidalEphemeris.tideMoonAngleDeg(days), tideMoonColor, 0.32f, 0.044f, 0.45f);
        addMoon(out, TidalEphemeris.frostMoonAngleDeg(days), frostMoonColor, 0.20f, 0.028f, 0.35f);

        float a = smooth((elevA + 0.24f) / 0.66f);
        float b = smooth((elevB + 0.24f) / 0.66f);
        float rawDay = Mathf.lerp(a, b, frame.companion);
        float litDay = Mathf.lerp(a * transA, b * transB, frame.companion);
        out.daylight = Mathf.clamp(litDay);
        out.eclipseLoss = Mathf.clamp(rawDay - litDay);
        out.nightFactor = Mathf.clamp(1f - rawDay);
    }

    private void addMoon(SurfaceEffects.SkyState out, float angleDeg, Color color,
                         float luminosity, float discRadius, float glareScale) {
        SurfaceEffects.CelestialLight moon = out.addMoon();
        if (moon == null) return;
        moonVec.set(Mathf.cosDeg(angleDeg), 0f, Mathf.sinDeg(angleDeg));
        float phase = Mathf.clamp(0.5f - 0.5f * Mathf.lerp(
            moonVec.dot(worldPrimary), moonVec.dot(worldSecondary), frame.companion));
        float trans = 1f;
        if (!out.orbitalMode) {
            Mat3D.unrotate(moonRing.set(moonVec), frame.ring).nor();
            trans = SkyRingLayout.transmission(obsRing, moonRing);
        }
        moon.set(moonVec.dot(east), moonVec.dot(north), moonVec.dot(normal),
            color, luminosity, trans, discRadius, glareScale);
        moon.phase = phase;
    }

    @Override
    public boolean renderSkyDome(Planet planet, Sector sector, Camera3D cam, PlanetParams params) {
        if (planet == null || cam == null
            || Vars.renderer == null || Vars.renderer.planets == null || Vars.renderer.planets.cam == null) {
            return false;
        }
        SkyRingMesh ring = DetunedPlanets.chordaSkyRing();
        if (ring == null) return false;

        // SkyRingGeometry constructs closed CCW solids whose inward-facing underside walls point
        // toward Chorda, so standard back-face culling renders the overhead underside cleanly.
        Camera3D planetsCam = Vars.renderer.planets.cam;
        boolean syncCam = planetsCam != cam;
        if (syncCam) {
            savedPos.set(planetsCam.position);
            savedProj.set(planetsCam.projection);
            planetsCam.position.set(cam.position);
            planetsCam.projection.set(cam.projection);
        }
        boolean prevBackdrop = SkyRingBackdrop.rendering();
        SkyRingBackdrop.setActive(false);
        Gl.cullFace(Gl.back);
        try {
            ring.render(params, cam.combined, planet.getTransform(tmpMat));
        } finally {
            SkyRingBackdrop.setActive(prevBackdrop);
            if (syncCam) {
                planetsCam.position.set(savedPos);
                planetsCam.projection.set(savedProj);
            }
        }
        return true;
    }

    @Override
    public boolean configureSpaceBackdrop(Planet planet, Sector sector, Camera3D cam, PlanetParams params, Vec2 parallax) {
        if (!SkyRingMission.inHub()) return false;
        boolean applied = SkyRingBackdrop.applyHubCamera(cam, params, parallax);
        if (applied) SkyRingBackdrop.setActive(true);
        return applied;
    }

    private static float smooth(float value) {
        float t = Mathf.clamp(value);
        return t * t * (3f - 2f * t);
    }
}
