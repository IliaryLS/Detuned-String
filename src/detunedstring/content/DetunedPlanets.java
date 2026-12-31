package detunedstring.content;

import arc.graphics.Color;
import arc.math.geom.Mat3D;
import detunedstring.graphics.g3d.SkyRingMesh;
import detunedstring.world.planet.TidalEphemeris;
import detunedstring.world.planet.TideworldPlanetGenerator;
import mindustry.content.Blocks;
import mindustry.graphics.g3d.GenericMesh;
import mindustry.graphics.g3d.HexMesh;
import mindustry.graphics.g3d.HexSkyMesh;
import mindustry.graphics.g3d.MultiMesh;
import mindustry.graphics.g3d.NoiseMesh;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.graphics.g3d.SunMesh;
import mindustry.type.Planet;

/**
 * Defines the Age of Tides ("潮汐时代") P-type binary star system:
 * - Invisible barycenter root (so PlanetRenderer traverses both mutually orbiting stars)
 * - Yaoyang ("曜阳", 1.15 M☉, 1.70 L☉, 6180 K, gold-white)
 * - Chaoyang ("潮阳", 0.92 M☉, 0.75 L☉, 5600 K, cyan-white)
 * - Chorda ("克罗多", ~88% ocean, 3-tier shattered Sky Ring at 1.431 Rp)
 * - Tide Moon ("潮月", inner high-tide moon) & Frost Moon ("霜月", outer icy moon)
 */
public class DetunedPlanets {
    public static Planet barycenter;
    public static Planet yaoyang;
    public static Planet chaoyang;
    public static Planet chorda;
    public static Planet tideMoon;
    public static Planet frostMoon;

    public static void load() {
        // Invisible gravitational barycenter root — must stay visible=true so PlanetRenderer traverses children.
        barycenter = new Planet("tidal-barycenter", null, 0.01f) {{
            visible = true;
            accessible = false;
            alwaysUnlocked = false;
            drawOrbit = false;
            hasAtmosphere = false;
            bloom = false;
            lightColor = Color.valueOf("eef6ff");
            meshLoader = () -> new GenericMesh() {
                @Override
                public void render(PlanetParams params, Mat3D projection, Mat3D transform) {}

                @Override
                public void dispose() {}
            };
        }};

        // Primary star: Yaoyang (曜阳) — 1.15 M☉ -> orbit radius 4/9 of binary separation
        yaoyang = new Planet("yaoyang", barycenter, 1.14f) {
            {
                orbitRadius = 2.4f;
                orbitOffset = 0f;
                orbitTime = 40f;
                bloom = true;
                accessible = false;
                drawOrbit = true;
                hasAtmosphere = false;
                lightColor = Color.valueOf("fff3d6");
                meshLoader = () -> new SunMesh(
                    this, 4, 5, 0.3, 1.7, 1.2, 1, 1.1f,
                    Color.valueOf("ffba52"),
                    Color.valueOf("ffda85"),
                    Color.valueOf("fff0c2"),
                    Color.valueOf("ffffff")
                );
            }

            @Override
            public float getOrbitAngle() {
                return TidalEphemeris.yaoyangAngleDeg(TidalEphemeris.currentEpochDays());
            }
        };

        // Secondary star: Chaoyang (潮阳) — 0.92 M☉ -> orbit radius 5/9 of binary separation, 180° opposite
        chaoyang = new Planet("chaoyang", barycenter, 0.92f) {
            {
                orbitRadius = 3.0f;
                orbitOffset = 180f;
                orbitTime = 40f;
                bloom = true;
                accessible = false;
                drawOrbit = true;
                hasAtmosphere = false;
                lightColor = Color.valueOf("d6f4ff");
                meshLoader = () -> new SunMesh(
                    this, 4, 5, 0.3, 1.7, 1.2, 1, 1.1f,
                    Color.valueOf("4fa8d6"),
                    Color.valueOf("8cd6f5"),
                    Color.valueOf("c9f0ff"),
                    Color.valueOf("f4fcff")
                );
            }

            @Override
            public float getOrbitAngle() {
                return TidalEphemeris.chaoyangAngleDeg(TidalEphemeris.currentEpochDays());
            }
        };

        // Mother planet: Chorda (克罗多) — P-type orbit, period = 7.65 × binary period
        chorda = new Planet("chorda", barycenter, 1.0f, 2) {
            {
                generator = new TideworldPlanetGenerator();
                orbitRadius = 15.0f;
                orbitTime = 306f;
                rotateTime = 32f;
                accessible = true;
                alwaysUnlocked = false;
                allowLaunchToNumbered = false;
                allowLaunchLoadout = true;
                allowLaunchSchematics = true;
                allowWaves = true;
                clearSectorOnLose = true;
                defaultCore = Blocks.coreShard;
                startSector = 41;
                sectorSeed = 42;
                hasAtmosphere = true;
                atmosphereColor = Color.valueOf("368ec4");
                atmosphereRadIn = 0.02f;
                atmosphereRadOut = 0.30f;
                iconColor = Color.valueOf("4aa8d8");
                // Wide clip radius so the 1.54 R broken Sky Ring is never frustum-clipped
                clipRadius = 2.2f;
                meshLoader = () -> new MultiMesh(
                    new HexMesh(this, 6),
                    new SkyRingMesh(this, yaoyang, chaoyang)
                );
                cloudMeshLoader = () -> new MultiMesh(
                    new HexSkyMesh(this, 11, 0.25f, 0.12f, 5, Color.valueOf("d8f0ff").a(0.62f), 2, 0.45f, 0.9f, 0.38f),
                    new HexSkyMesh(this, 23, 0.42f, 0.15f, 5, Color.valueOf("ffffff").a(0.45f), 2, 0.50f, 1.1f, 0.42f)
                );
            }

            @Override
            public float getOrbitAngle() {
                return TidalEphemeris.chordaOrbitAngleDeg(TidalEphemeris.currentEpochDays());
            }

            @Override
            public float getRotation() {
                return TidalEphemeris.chordaRotationDeg(TidalEphemeris.currentEpochDays());
            }
        };

        // Inner moon: Tide Moon (潮月) — 300,000 km, 0.8 M☽, 15.596 d period
        tideMoon = new Planet("tide-moon", chorda, 0.24f) {
            {
                orbitRadius = 2.55f;
                orbitTime = 15.6f;
                accessible = false;
                drawOrbit = true;
                hasAtmosphere = false;
                meshLoader = () -> new NoiseMesh(
                    this, 7, 4, Color.valueOf("7c8899"), 0.24f, 3, 0.65f, 1.1f, 0.22f
                );
            }

            @Override
            public float getOrbitAngle() {
                return TidalEphemeris.tideMoonAngleDeg(TidalEphemeris.currentEpochDays());
            }
        };

        // Outer moon: Frost Moon (霜月) — 550,000 km (1.83×), 0.15 M☽, 38.820 d (2.49×)
        frostMoon = new Planet("frost-moon", chorda, 0.14f) {
            {
                orbitRadius = 4.67f;
                orbitTime = 38.8f;
                accessible = false;
                drawOrbit = true;
                hasAtmosphere = false;
                meshLoader = () -> new NoiseMesh(
                    this, 19, 3, Color.valueOf("cfe8f7"), 0.14f, 3, 0.6f, 1.0f, 0.18f
                );
            }

            @Override
            public float getOrbitAngle() {
                return TidalEphemeris.frostMoonAngleDeg(TidalEphemeris.currentEpochDays());
            }
        };
    }
}
