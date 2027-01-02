package detunedstring.content;

import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.Mesh;
import arc.graphics.g3d.Camera3D;
import arc.graphics.g3d.PlaneBatch3D;
import arc.graphics.g3d.VertexBatch3D;
import arc.math.geom.Mat3D;
import arc.math.geom.Ray;
import arc.math.geom.Vec3;
import arc.util.Tmp;
import detunedstring.graphics.g3d.RingShadowShader;
import detunedstring.graphics.g3d.SkyRingMesh;
import detunedstring.graphics.g3d.SkyRingPicker;
import detunedstring.world.planet.TidalEphemeris;
import detunedstring.world.planet.TideworldPlanetGenerator;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.graphics.g3d.GenericMesh;
import mindustry.graphics.g3d.MeshBuilder;
import mindustry.graphics.g3d.MultiMesh;
import mindustry.graphics.g3d.NoiseMesh;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.graphics.g3d.SunMesh;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.ui.dialogs.PlanetDialog;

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
    private static SkyRingMesh chordaRing;

    private static final class ChordaMesh extends MultiMesh {
        final Mesh atmosphere;
        final SkyRingMesh skyRing;

        ChordaMesh(Planet planet) {
            this(planet, new SkyRingMesh(planet));
        }

        private ChordaMesh(Planet planet, SkyRingMesh skyRing) {
            super(RingShadowShader.surface(planet), skyRing);
            this.skyRing = skyRing;
            chordaRing = skyRing;
            // The stock 1.5 R shell lies in front of the near side of both inner rings.
            // Keep the proxy just outside the scattering volume, including its flat facets.
            atmosphere = MeshBuilder.buildHex(Color.white, 3, planet.radius + planet.atmosphereRadOut + .025f);
        }

        @Override public void dispose() {
            super.dispose();
            atmosphere.dispose();
        }
    }

    public static SkyRingMesh chordaSkyRing() {
        if (chorda == null) return null;
        if (chorda.mesh instanceof ChordaMesh body) return body.skyRing;
        return chordaRing;
    }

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
            private final SkyRingPicker ring = new SkyRingPicker(this);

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
                allowCampaignRules = true;
                allowSectorInvasion = true;
                showRtsAIRule = true;
                campaignRuleDefaults.clearSectorOnLose = true;
                defaultCore = Blocks.coreShard;
                startSector = 41;
                sectorSeed = 42;
                hasAtmosphere = true;
                atmosphereColor = Color.valueOf("163d5c");
                atmosphereRadIn = 0f;
                atmosphereRadOut = 0.16f;
                iconColor = Color.valueOf("4aa8d8");
                // Wide clip radius so the 1.54 R broken Sky Ring is never frustum-clipped
                clipRadius = 2.2f;
                meshLoader = () -> new ChordaMesh(this);
                cloudMeshLoader = () -> new MultiMesh(
                    RingShadowShader.cloud(this, 11, 0.25f, 0.12f, Color.valueOf("d8f0ff").a(0.62f), 0.45f, 0.9f, 0.38f),
                    RingShadowShader.cloud(this, 23, 0.42f, 0.15f, Color.white.cpy().a(0.45f), 0.50f, 1.1f, 0.42f)
                );
            }

            @Override
            public void drawAtmosphere(Mesh shell, Camera3D camera) {
                // The stock scattering integral assumes a sphere. Depth-test the far side
                // of the shell so the bright limb stays behind peaks and foreground metal.
                Gl.cullFace(Gl.front);
                try {
                    super.drawAtmosphere(mesh instanceof ChordaMesh body ? body.atmosphere : shell, camera);
                } finally {
                    Gl.cullFace(Gl.back);
                }
            }

            @Override
            public float getOrbitAngle() {
                return TidalEphemeris.chordaOrbitAngleDeg(TidalEphemeris.currentEpochDays());
            }

            @Override
            public float getRotation() {
                return TidalEphemeris.chordaRotationDeg(TidalEphemeris.currentEpochDays());
            }

            @Override
            public Sector getSector(Ray ray, float radius) {
                if (ring.hit(ray)) return ring.sector();
                Sector ground = super.getSector(ray, radius);
                return ground == ring.sector() ? null : ground;
            }

            @Override
            public Vec3 lookAt(Sector sector, Vec3 out) {
                return sector == ring.sector() ? ring.relative(out).nor() : super.lookAt(sector, out);
            }

            @Override
            public Vec3 project(Sector sector, Camera3D cam, Vec3 out) {
                return sector == ring.sector() ? cam.project(ring.relative(out).add(position)) : super.project(sector, cam, out);
            }

            @Override
            public void setPlane(Sector sector, PlaneBatch3D projector) {
                if (sector == ring.sector()) ring.plane(projector);
                else super.setPlane(sector, projector);
            }

            @Override
            public void renderSectors(VertexBatch3D batch, Camera3D camera, PlanetParams params) {
                super.renderSectors(batch, camera, params);
                ring.draw(batch, camera, params);
            }

            @Override
            public void drawArc(VertexBatch3D batch, Vec3 a, Vec3 b, Color from, Color to,
                                float length, float timeScale, int pointCount) {
                if (ring.route(batch, a, b, from, to, length, timeScale, pointCount, 0f)) return;
                if (!isCrossPlanetLaunch(this, a)) {
                    super.drawArc(batch, a, b, from, to, length, timeScale, pointCount);
                    return;
                }
                int segs = 24;
                Vec3 end = new Vec3(b).nor().scl(1.17f * radius);
                Vec3 dir = new Vec3(end).nor();
                Vec3 tangent = new Vec3(dir).crs(Vec3.Y);
                if (tangent.isZero(0.001f)) {
                    tangent.set(dir).crs(Vec3.X);
                }
                tangent.nor();
                Vec3 start = new Vec3(dir).scl(radius * 4.2f).add(tangent, radius * 0.85f);
                Vec3 mid = new Vec3(dir).scl(radius * 2.25f).add(tangent, radius * 0.32f);
                Color spaceCyan = Color.valueOf("7ad1f5").a(0f);
                Color landGold = Color.valueOf("ffda85").a(1f);

                Tmp.bz3.set(start, mid, end);
                Vec3 p = new Vec3();
                for (int i = 0; i <= segs; i++) {
                    float f = i / (float) segs;
                    Tmp.c1.set(spaceCyan).lerp(landGold, f);
                    batch.color(Tmp.c1);
                    batch.vertex(Tmp.bz3.valueAt(p, f));
                }
                batch.flush(Gl.lineStrip);
            }

            @Override
            public void drawArcLine(VertexBatch3D batch, Vec3 a, Vec3 b, Color from, Color to,
                                    float length, float timeScale, int pointCount, float width) {
                if (ring.route(batch, a, b, from, to, length, timeScale, pointCount, width)) return;
                if (!isCrossPlanetLaunch(this, a)) {
                    super.drawArcLine(batch, a, b, from, to, length, timeScale, pointCount, width);
                    return;
                }
                int segs = 24;
                Vec3 end = new Vec3(b).nor().scl(1.17f * radius);
                Vec3 dir = new Vec3(end).nor();
                Vec3 tangent = new Vec3(dir).crs(Vec3.Y);
                if (tangent.isZero(0.001f)) {
                    tangent.set(dir).crs(Vec3.X);
                }
                tangent.nor();
                Vec3 side = new Vec3(dir).crs(tangent).nor();
                Vec3 start = new Vec3(dir).scl(radius * 4.2f).add(tangent, radius * 0.85f);
                Vec3 mid = new Vec3(dir).scl(radius * 2.25f).add(tangent, radius * 0.32f);
                Color spaceCyan = Color.valueOf("7ad1f5").a(0f);
                Color landGold = Color.valueOf("ffda85").a(1f);

                Tmp.bz3.set(start, mid, end);
                Vec3 p = new Vec3();
                Vec3 pL = new Vec3();
                Vec3 pR = new Vec3();
                for (int i = 0; i <= segs; i++) {
                    float f = i / (float) segs;
                    float w = width * (0.4f + f * 1.0f);
                    Tmp.c1.set(spaceCyan).lerp(landGold, f);
                    Tmp.bz3.valueAt(p, f);
                    pL.set(p).add(side, w);
                    pR.set(p).add(side, -w);
                    batch.color(Tmp.c1);
                    batch.vertex(pL);
                    batch.color(Tmp.c1);
                    batch.vertex(pR);
                }
                Gl.disable(Gl.cullFace);
                batch.flush(Gl.triangleStrip);
                Gl.enable(Gl.cullFace);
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

    private static boolean isCrossPlanetLaunch(Planet target, Vec3 source) {
        PlanetDialog dialog = Vars.ui == null ? null : Vars.ui.planet;
        return dialog != null && dialog.mode == PlanetDialog.Mode.planetLaunch
            && dialog.launchSector != null && dialog.launchSector.planet != target
            && dialog.launchSector.tile.v == source;
    }
}
