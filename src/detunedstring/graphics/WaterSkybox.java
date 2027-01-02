package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Cubemap;
import arc.graphics.Gl;
import arc.graphics.Pixmap;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.Texture.TextureWrap;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.g3d.Camera3D;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.Mat;
import arc.math.Mathf;
import arc.math.geom.Geometry;
import arc.math.geom.Mat3D;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import arc.util.Log;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.core.World;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.graphics.CubemapMesh;
import mindustry.graphics.Layer;
import mindustry.graphics.Shaders;
import mindustry.graphics.g3d.GenericMesh;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/**
 * Captures the live 3D celestial dome from the active sector zenith, synthesizes Rayleigh/Mie
 * atmosphere and star glares into a reusable sky dome, reflects it on water and ice surfaces,
 * and keeps orbital space-map backdrops alive with throttled rotation and camera parallax.
 */
final class WaterSkybox {
    static final String setting = "detuned-string-sky-reflection";
    static final String strengthSetting = "detuned-string-sky-strength";
    static final String backdropSetting = "detuned-string-space-backdrop";

    private static final int domeSize = 512;
    private static final int starfieldSize = 256;
    private static final float domeSpan = 0.78f;
    private static final float driftThreshold2 = 0.0045f * 0.0045f;

    final SurfaceEffects.SkyState skyState = new SurfaceEffects.SkyState();

    private Shader synthShader, surfaceShader;
    private FrameBuffer cosmicDome, skyDome, starfieldDome;
    private CubemapMesh customSkyboxMesh;
    private TextureRegion stencil;
    private boolean listenersRegistered, failed, backdropFailed;
    private boolean cosmicReady, starfieldReady, skyReady;
    private boolean capturingDome, updatingSpaceBackdrop;
    private boolean domeCamSaved, backdropCamSaved;

    // Last sampled planet/sector/provider for deferred sky dome rendering at Layer.floor - 0.12f.
    private Planet pendingPlanet;
    private Sector pendingSector;
    private SurfaceEffects.SkyProvider pendingProvider;
    private boolean skyRenderQueued;

    // Cosmic capture caching state so paused frames never re-capture spuriously.
    private Planet lastCosmicPlanet;
    private Sector lastCosmicSector;
    private int lastSkyRevision = Integer.MIN_VALUE;
    private String lastCubemap;
    private boolean lastHideSelf;
    private final Vec3 lastNormal = new Vec3(), lastNorth = new Vec3();
    private final Vec3[] lastStarDirs = new Vec3[SurfaceEffects.SkyState.maxStars];
    private final Vec3[] lastMoonDirs = new Vec3[SurfaceEffects.SkyState.maxMoons];
    private int lastStarCount = -1, lastMoonCount = -1;
    private int lastSkyHash = 0;

    // Active 3D capture context.
    private final PlanetParams domeParams = new PlanetParams();
    private Planet capturePlanet;
    private Sector captureSector;
    private SurfaceEffects.SkyProvider captureProvider;
    private GenericMesh captureOrigMesh;
    private final GenericMesh domeMeshProxy = new GenericMesh() {
        @Override public void render(PlanetParams params, Mat3D projection, Mat3D transform) {
            if (captureProvider != null && captureProvider.renderSkyDome(capturePlanet, captureSector, renderer.planets.cam, params)) {
                return;
            }
            if (!skyState.hideSelfSurface && captureOrigMesh != null) {
                captureOrigMesh.render(params, projection, transform);
            }
        }

        @Override public void dispose() {
            // Owned by the planet; never dispose here.
        }
    };

    // Active space backdrop refresh context and throttling state.
    private Planet backdropPlanet, lastBackdropPlanet;
    private Sector lastBackdropSector;
    private PlanetParams backdropParams;
    private SurfaceEffects.SkyProvider backdropProvider;
    private boolean backdropCameraHandled;
    private int lastBackdropRevision = Integer.MIN_VALUE;
    private float lastBackdropTime = Float.NEGATIVE_INFINITY;
    private float lastBackdropCamX = Float.NaN, lastBackdropCamY = Float.NaN, lastBackdropCamW = Float.NaN;
    private boolean backdropQueued;
    private final Vec3 savedBgCamPos = new Vec3(), savedBgCamUp = new Vec3(), savedBgCamDir = new Vec3();
    private final Vec2 backdropParallax = new Vec2();

    // Saved 3D camera state across PlanetRenderer.render() and universeDrawBegin/End.
    private final Vec3 savedCamPos = new Vec3(), savedCamDir = new Vec3(), savedCamUp = new Vec3();
    private float savedNear, savedFar, savedFov;
    private final Camera3D starfieldCam = new Camera3D();

    // Active surface pass bindings.
    private WaterIce activeIce;
    private WaterLight activeLight;
    private boolean activeIceRefract;
    private final Rect surfaceView = new Rect();
    private final Mat savedProj = new Mat();
    private final float[] quad = new float[24];
    private final Vec2 tmpSpan = new Vec2();
    private final Vec3 tmpNormal = new Vec3(), tmpNorth = new Vec3();
    private final Vec3 tmpVec1 = new Vec3(), tmpVec2 = new Vec3(), tmpVec3 = new Vec3();

    WaterSkybox() {
        for (int i = 0; i < lastStarDirs.length; i++) lastStarDirs[i] = new Vec3();
        for (int i = 0; i < lastMoonDirs.length; i++) lastMoonDirs[i] = new Vec3();
    }

    void load() {
        if (!listenersRegistered) {
            listenersRegistered = true;
            Events.run(EventType.Trigger.universeDrawBegin, this::onUniverseDrawBegin);
            Events.run(EventType.Trigger.universeDrawEnd, this::onUniverseDrawEnd);
        }
        failed = false;
        backdropFailed = false;
        stencil = Core.atlas != null ? Core.atlas.find("edge-stencil", "stone-edge") : null;
        try {
            synthShader = new Shader(
                tree.get("shaders/detuned-string-sky.vert"),
                tree.get("shaders/detuned-string-sky.frag")
            ) {
                @Override public void apply() {
                    applySynthUniforms(this);
                }
            };
            surfaceShader = new Shader(
                tree.get("shaders/detuned-string-sky-surface.vert"),
                tree.get("shaders/detuned-string-sky-surface.frag")
            ) {
                @Override public void apply() {
                    applySurfaceUniforms(this);
                }
            };
            Log.info("[detuned-string] Sky reflection shaders ready.");
        } catch (RuntimeException ex) {
            failed = true;
            disposeShaders();
            Log.warn("[detuned-string] Sky reflections unavailable: @", ex.getMessage());
        }
    }

    void clear() {
        cosmicReady = false;
        starfieldReady = false;
        skyReady = false;
        skyRenderQueued = false;
        backdropQueued = false;
        pendingPlanet = null;
        pendingSector = null;
        pendingProvider = null;
        lastCosmicPlanet = null;
        lastCosmicSector = null;
        lastSkyRevision = Integer.MIN_VALUE;
        lastCubemap = null;
        lastStarCount = -1;
        lastMoonCount = -1;
        lastSkyHash = 0;
        lastBackdropPlanet = null;
        lastBackdropSector = null;
        lastBackdropRevision = Integer.MIN_VALUE;
        lastBackdropTime = Float.NEGATIVE_INFINITY;
        lastBackdropCamX = lastBackdropCamY = lastBackdropCamW = Float.NaN;
        WaterSkyConfig.clearCache();
    }

    void dispose() {
        clear();
        disposeBuffers();
        disposeShaders();
        WaterSkyConfig.disposeCubemaps();
    }

    private void disposeBuffers() {
        if (cosmicDome != null) {
            cosmicDome.dispose();
            cosmicDome = null;
        }
        if (skyDome != null) {
            skyDome.dispose();
            skyDome = null;
        }
        if (starfieldDome != null) {
            starfieldDome.dispose();
            starfieldDome = null;
        }
        if (customSkyboxMesh != null) {
            customSkyboxMesh.dispose();
            customSkyboxMesh = null;
        }
    }

    private void disposeShaders() {
        if (synthShader != null) {
            synthShader.dispose();
            synthShader = null;
        }
        if (surfaceShader != null) {
            surfaceShader.dispose();
            surfaceShader = null;
        }
    }

    boolean enabled() {
        return Core.settings.getBool(setting, true) && synthShader != null && !failed;
    }

    float strength() {
        return Mathf.clamp(Core.settings.getInt(strengthSetting, 100), 25, 150) / 100f;
    }

    boolean backdropEnabled() {
        return Core.settings.getBool(backdropSetting, true) && !backdropFailed;
    }

    void update(Sunlight sun, boolean needSky) {
        if (state == null || state.rules == null) return;
        Sector sector = state.rules.sector;
        Planet planet = sector != null ? sector.planet : state.rules.planet;
        boolean binarySim = sun != null && sun.lightingPack && Core.settings.getBool(Sunlight.binarySetting, false);
        WaterSkyConfig.sampleDefault(planet, sector, binarySim, skyState);
        SurfaceEffects.SkyProvider provider = SurfaceEffects.skyProvider(planet);
        if (provider != null) {
            provider.sampleSky(planet, sector, skyState);
        }

        pendingPlanet = planet;
        pendingSector = sector;
        pendingProvider = provider;

        if (!needSky || !enabled()) return;
        if (!skyRenderQueued) {
            skyRenderQueued = true;
            float z = Draw.z();
            Draw.draw(Layer.floor - 0.12f, this::renderSkyIfNeeded);
            Draw.z(z);
        }
    }

    private void renderSkyIfNeeded() {
        skyRenderQueued = false;
        if (!enabled()) return;
        boolean cosmicUpdated = captureCosmicIfNeeded(pendingPlanet, pendingSector, pendingProvider);
        int hash = hashSkyState();
        if (cosmicUpdated || !skyReady || hash != lastSkyHash) {
            synthesizeSky(hash);
        }
    }

    private boolean captureCosmicIfNeeded(Planet planet, Sector sector, SurfaceEffects.SkyProvider provider) {
        if (planet == null || planet.solarSystem == null || renderer == null || renderer.planets == null) {
            boolean changed = cosmicReady || starfieldReady;
            cosmicReady = false;
            starfieldReady = false;
            lastCosmicPlanet = planet;
            lastCosmicSector = sector;
            return changed;
        }

        int rev = SurfaceEffects.skyRevision();
        boolean dirty = !cosmicReady
            || planet != lastCosmicPlanet
            || sector != lastCosmicSector
            || rev != lastSkyRevision
            || !sameString(skyState.skyboxCubemap, lastCubemap)
            || skyState.hideSelfSurface != lastHideSelf
            || lastNormal.dst2(skyState.surfaceNormal) > driftThreshold2
            || lastNorth.dst2(skyState.surfaceNorth) > driftThreshold2
            || skyState.starCount != lastStarCount
            || skyState.moonCount != lastMoonCount;

        if (!dirty) {
            int sCount = Math.min(skyState.starCount, SurfaceEffects.SkyState.maxStars);
            for (int i = 0; i < sCount; i++) {
                SurfaceEffects.CelestialLight s = skyState.stars[i];
                if (s != null && s.active && lastStarDirs[i].dst2(s.dir) > driftThreshold2) {
                    dirty = true;
                    break;
                }
            }
        }
        if (!dirty) {
            int mCount = Math.min(skyState.moonCount, SurfaceEffects.SkyState.maxMoons);
            for (int i = 0; i < mCount; i++) {
                SurfaceEffects.CelestialLight m = skyState.moons[i];
                if (m != null && m.active && lastMoonDirs[i].dst2(m.dir) > driftThreshold2) {
                    dirty = true;
                    break;
                }
            }
        }
        if (!dirty) return false;

        if (cosmicDome == null) {
            try {
                cosmicDome = new FrameBuffer(Pixmap.Format.rgba8888, domeSize, domeSize, true);
                cosmicDome.getTexture().setFilter(TextureFilter.linear, TextureFilter.linear);
                cosmicDome.getTexture().setWrap(TextureWrap.clampToEdge, TextureWrap.clampToEdge);
            } catch (RuntimeException ex) {
                failed = true;
                Log.warn("[detuned-string] Sky cosmic buffer unavailable: @", ex.getMessage());
                return false;
            }
        }

        if (universe != null) {
            universe.updateGlobal();
        }

        GenericMesh origMesh = planet.mesh;
        GenericMesh origCloud = planet.cloudMesh;
        boolean origAtmo = planet.hasAtmosphere;

        domeParams.planet = planet;
        domeParams.viewW = domeSize;
        domeParams.viewH = domeSize;
        domeParams.drawUi = false;
        domeParams.drawSkybox = false;
        domeParams.alwaysDrawAtmosphere = false;
        domeParams.renderer = null;
        domeParams.otherCamPos = null;
        domeParams.zoom = 1f;
        resolveZenithFrame(tmpNormal, tmpNorth);
        domeParams.camPos.set(tmpNormal);

        Draw.flush();
        savedProj.set(Draw.proj());
        Blending savedBlend = Draw.getBlend();
        saveCamera(renderer.planets.cam);
        capturePlanet = planet;
        captureSector = sector;
        captureProvider = provider;
        captureOrigMesh = origMesh;
        planet.mesh = domeMeshProxy;
        planet.hasAtmosphere = false;
        planet.cloudMesh = null;
        capturingDome = true;
        try {
            cosmicDome.begin(Color.clear);
            try {
                renderer.planets.render(domeParams);
            } finally {
                cosmicDome.end();
            }
            cosmicReady = true;
            captureCustomStarfieldIfNeeded(tmpNormal, tmpNorth);
        } catch (RuntimeException ex) {
            cosmicReady = false;
            starfieldReady = false;
            Log.warn("[detuned-string] Sky cosmic dome capture skipped: @", ex.getMessage());
        } finally {
            capturingDome = false;
            domeCamSaved = false;
            restoreCamera(renderer.planets.cam);
            planet.mesh = origMesh;
            planet.hasAtmosphere = origAtmo;
            planet.cloudMesh = origCloud;
            capturePlanet = null;
            captureSector = null;
            captureProvider = null;
            captureOrigMesh = null;
            Gl.disable(Gl.depthTest);
            Gl.disable(Gl.cullFace);
            Gl.depthMask(true);
            Draw.reset();
            Draw.proj(savedProj);
            Draw.blend(savedBlend);
            savedBlend.apply();
        }

        lastCosmicPlanet = planet;
        lastCosmicSector = sector;
        lastSkyRevision = rev;
        lastCubemap = skyState.skyboxCubemap;
        lastHideSelf = skyState.hideSelfSurface;
        lastNormal.set(skyState.surfaceNormal);
        lastNorth.set(skyState.surfaceNorth);
        lastStarCount = Math.min(skyState.starCount, SurfaceEffects.SkyState.maxStars);
        for (int i = 0; i < lastStarCount; i++) {
            SurfaceEffects.CelestialLight s = skyState.stars[i];
            if (s != null) lastStarDirs[i].set(s.dir);
        }
        lastMoonCount = Math.min(skyState.moonCount, SurfaceEffects.SkyState.maxMoons);
        for (int i = 0; i < lastMoonCount; i++) {
            SurfaceEffects.CelestialLight m = skyState.moons[i];
            if (m != null) lastMoonDirs[i].set(m.dir);
        }
        return true;
    }

    private void captureCustomStarfieldIfNeeded(Vec3 normal, Vec3 north) {
        starfieldReady = false;
        if (skyState.skyboxCubemap == null || skyState.skyboxCubemap.isEmpty()) return;
        Cubemap customMap = WaterSkyConfig.resolveCubemap(skyState.skyboxCubemap);
        if (customMap == null) return;
        try {
            if (starfieldDome == null) {
                starfieldDome = new FrameBuffer(Pixmap.Format.rgba8888, starfieldSize, starfieldSize, false);
                starfieldDome.getTexture().setFilter(TextureFilter.linear, TextureFilter.linear);
                starfieldDome.getTexture().setWrap(TextureWrap.clampToEdge, TextureWrap.clampToEdge);
            }
            if (customSkyboxMesh == null) {
                customSkyboxMesh = new CubemapMesh(customMap);
            } else {
                customSkyboxMesh.setCubemap(customMap);
            }
            starfieldCam.resize(starfieldSize, starfieldSize);
            starfieldCam.position.setZero();
            starfieldCam.direction.set(normal).nor();
            starfieldCam.up.set(north);
            starfieldCam.normalizeUp();
            starfieldCam.near = 0.01f;
            starfieldCam.far = 300f;
            starfieldCam.fov = 112f;
            starfieldCam.update();

            starfieldDome.begin(Color.clear);
            try {
                Gl.disable(Gl.depthTest);
                Gl.depthMask(false);
                Gl.enable(Gl.cullFace);
                Gl.cullFace(Gl.back);
                Gl.disable(Gl.blend);
                Gl.activeTexture(Gl.texture0);
                customSkyboxMesh.render(starfieldCam.combined);
            } finally {
                Gl.depthMask(true);
                Gl.disable(Gl.cullFace);
                starfieldDome.end();
            }
            starfieldReady = true;
        } catch (RuntimeException ex) {
            starfieldReady = false;
            Log.warn("[detuned-string] Custom sky cubemap capture skipped: @", ex.getMessage());
        }
    }

    private void synthesizeSky(int stateHash) {
        if (synthShader == null) return;
        if (skyDome == null) {
            try {
                skyDome = new FrameBuffer(Pixmap.Format.rgba8888, domeSize, domeSize, false);
                skyDome.getTexture().setFilter(TextureFilter.linear, TextureFilter.linear);
                skyDome.getTexture().setWrap(TextureWrap.clampToEdge, TextureWrap.clampToEdge);
            } catch (RuntimeException ex) {
                failed = true;
                Log.warn("[detuned-string] Sky synthesis buffer unavailable: @", ex.getMessage());
                return;
            }
        }
        Draw.flush();
        savedProj.set(Draw.proj());
        Blending savedBlend = Draw.getBlend();
        skyDome.begin(Color.clear);
        try {
            Draw.proj(0f, 0f, 1f, 1f);
            Draw.blend(Blending.disabled);
            Draw.shader(synthShader);
            for (int k = 0; k < 4; k++) {
                float u = k < 2 ? 0f : 1f;
                float v = k == 1 || k == 2 ? 1f : 0f;
                int q = k * 6;
                quad[q] = u;
                quad[q + 1] = v;
                quad[q + 2] = Color.whiteFloatBits;
                quad[q + 3] = u;
                quad[q + 4] = v;
                quad[q + 5] = Color.whiteFloatBits;
            }
            Draw.vert(cosmicReady && cosmicDome != null ? cosmicDome.getTexture() : Core.atlas.white().texture,
                quad, 0, quad.length);
            Draw.flush();
            skyReady = true;
            lastSkyHash = stateHash;
        } finally {
            Draw.shader();
            Draw.reset();
            Draw.proj(savedProj);
            Draw.blend(savedBlend);
            savedBlend.apply();
            skyDome.end();
        }
    }

    private void applySynthUniforms(Shader shader) {
        if (cosmicReady && cosmicDome != null) {
            cosmicDome.getTexture().bind(0);
        }
        shader.setUniformi("u_cosmic", 0);
        if (starfieldReady && starfieldDome != null) {
            starfieldDome.getTexture().bind(1);
            Gl.activeTexture(Gl.texture0);
            shader.setUniformi("u_starfield", 1);
            shader.setUniformf("u_hasStarfield", 1f);
        } else {
            shader.setUniformi("u_starfield", 0);
            shader.setUniformf("u_hasStarfield", 0f);
        }

        Color zenith = skyState.atmosphereZenith != null ? skyState.atmosphereZenith : Color.black;
        Color horizon = skyState.atmosphereHorizon != null ? skyState.atmosphereHorizon : Color.black;
        Color twilight = skyState.twilightColor != null ? skyState.twilightColor : Color.black;
        shader.setUniformf("u_zenith", zenith.r, zenith.g, zenith.b);
        shader.setUniformf("u_horizon", horizon.r, horizon.g, horizon.b);
        shader.setUniformf("u_twilight", twilight.r, twilight.g, twilight.b);
        shader.setUniformf("u_atmo",
            skyState.atmosphereDensity,
            skyState.starGlareScale,
            skyState.starVisibility,
            cosmicReady ? 1f : 0f);
        shader.setUniformf("u_daylight",
            skyState.daylight,
            skyState.eclipseLoss,
            skyState.nightFactor,
            skyState.orbitalMode ? 1f : 0f);

        int sCount = Mathf.clamp(skyState.starCount, 0, SurfaceEffects.SkyState.maxStars);
        shader.setUniformi("u_starCount", sCount);
        setStarUniform(shader, 0, sCount > 0 ? skyState.stars[0] : null);
        setStarUniform(shader, 1, sCount > 1 ? skyState.stars[1] : null);
        setStarUniform(shader, 2, sCount > 2 ? skyState.stars[2] : null);
        setStarUniform(shader, 3, sCount > 3 ? skyState.stars[3] : null);

        int mCount = Mathf.clamp(skyState.moonCount, 0, SurfaceEffects.SkyState.maxMoons);
        shader.setUniformi("u_moonCount", mCount);
        setMoonUniform(shader, 0, mCount > 0 ? skyState.moons[0] : null);
        setMoonUniform(shader, 1, mCount > 1 ? skyState.moons[1] : null);
    }

    private static void setStarUniform(Shader shader, int idx, SurfaceEffects.CelestialLight star) {
        String d = idx == 0 ? "u_starDir0" : idx == 1 ? "u_starDir1" : idx == 2 ? "u_starDir2" : "u_starDir3";
        String c = idx == 0 ? "u_starCol0" : idx == 1 ? "u_starCol1" : idx == 2 ? "u_starCol2" : "u_starCol3";
        String m = idx == 0 ? "u_starMeta0" : idx == 1 ? "u_starMeta1" : idx == 2 ? "u_starMeta2" : "u_starMeta3";
        if (star == null || !star.active) {
            shader.setUniformf(d, 0f, 0f, 1f, 0f);
            shader.setUniformf(c, 0f, 0f, 0f, 0f);
            shader.setUniformf(m, 0.03f, 0f, -1f, 0f);
            return;
        }
        Color col = star.color != null ? star.color : Color.white;
        shader.setUniformf(d, star.dir.x, star.dir.y, star.dir.z, star.luminosity);
        shader.setUniformf(c, col.r, col.g, col.b, star.transmission);
        shader.setUniformf(m, star.discRadius, star.glareScale, star.elevation, 1f);
    }

    private static void setMoonUniform(Shader shader, int idx, SurfaceEffects.CelestialLight moon) {
        String d = idx == 0 ? "u_moonDir0" : "u_moonDir1";
        String c = idx == 0 ? "u_moonCol0" : "u_moonCol1";
        if (moon == null || !moon.active) {
            shader.setUniformf(d, 0f, 0f, 1f, 0f);
            shader.setUniformf(c, 0f, 0f, 0f, 0f);
            return;
        }
        Color col = moon.color != null ? moon.color : Color.white;
        shader.setUniformf(d, moon.dir.x, moon.dir.y, moon.dir.z, moon.phase);
        shader.setUniformf(c, col.r, col.g, col.b, 1f);
    }

    void bindWaterUniforms(Shader shader, int unit, boolean reflectWater) {
        float s = (reflectWater && enabled() && skyReady && skyDome != null)
            ? strength() * skyState.reflectionStrength : 0f;
        computeSkySpan(tmpSpan);
        shader.setUniformf("u_skyStrength", s);
        shader.setUniformf("u_skySpan", tmpSpan.x, tmpSpan.y);
        shader.setUniformf("u_skyDaylight", skyState.daylight);
        if (s > 0f) {
            skyDome.getTexture().bind(unit);
            Gl.activeTexture(Gl.texture0);
            shader.setUniformi("u_sky", unit);
        } else {
            shader.setUniformi("u_sky", 0);
        }
    }

    void scheduleSurface(Team viewer, WaterProjection surface, boolean waterFallback, boolean ice,
                         WaterIce iceSurface, WaterLight light) {
        if (!enabled() || surfaceShader == null || (!waterFallback && !ice)) return;
        float z = Draw.z();
        Draw.draw(Layer.debris - 0.75f, () -> drawSurface(viewer, waterFallback, ice, iceSurface, light));
        Draw.z(z);
    }

    private void drawSurface(Team viewer, boolean waterFallback, boolean ice, WaterIce iceSurface, WaterLight light) {
        if (!enabled() || !skyReady || skyDome == null || surfaceShader == null) return;
        boolean drawIce = ice && skyState.iceReflectionStrength > 0.001f;
        boolean drawWater = waterFallback && skyState.reflectionStrength > 0.001f;
        if (!drawIce && !drawWater) return;
        if (drawIce && iceSurface != null) iceSurface.begin();

        Core.camera.bounds(surfaceView);
        int left = Math.max(0, World.toTile(surfaceView.x));
        int bottom = Math.max(0, World.toTile(surfaceView.y));
        int right = Math.min(world.width() - 1, World.toTile(surfaceView.x + surfaceView.width) + 1);
        int top = Math.min(world.height() - 1, World.toTile(surfaceView.y + surfaceView.height) + 1);
        if (left > right || bottom > top) return;

        activeIce = drawIce ? iceSurface : null;
        activeLight = light;
        activeIceRefract = drawIce && Core.settings.getBool(WaterSettings.iceRefraction, false);

        Blending original = Draw.getBlend();
        boolean hasStencil = stencil != null && stencil.found();
        int iceGainByte = Math.round(Mathf.clamp(skyState.iceReflectionStrength * 0.5f) * 255f);
        int waterGainByte = Math.round(Mathf.clamp(skyState.reflectionStrength * 0.5f) * 255f);

        Draw.shader(surfaceShader);
        Draw.blend(Blending.normal);
        try {
            for (int y = bottom; y <= top; y++) {
                for (int x = left; x <= right; x++) {
                    Tile tile = world.tile(x, y);
                    if (tile == null) continue;
                    if (state.rules.fog && !fogControl.isVisibleTile(viewer, x, y)) continue;
                    if (tile.block() != Blocks.air && tile.build == null && tile.solid()) continue;

                    boolean isIce = drawIce && SurfaceEffects.ice(tile);
                    boolean isWater = !isIce && drawWater && SurfaceEffects.water(tile);
                    if (!isIce && !isWater) continue;

                    int shoreMask = hasStencil ? shore(x, y, isIce) : 0;
                    int iceSlot = 0;
                    float gloss = 1f;
                    if (isIce) {
                        SurfaceEffects.IceSurface spec = SurfaceEffects.iceSurface(tile);
                        gloss = spec != null ? spec.gloss : SurfaceEffects.defaultIceGloss;
                        iceSlot = iceSurface != null ? Mathf.clamp(iceSurface.slot(tile), 0, 255) : 0;
                    }

                    float x0 = (x - 0.5f) * tilesize, x1 = (x + 0.5f) * tilesize;
                    float y0 = (y - 0.5f) * tilesize, y1 = (y + 0.5f) * tilesize;
                    float colorBits = Color.toFloatBits(
                        iceSlot,
                        Math.round(Mathf.clamp(gloss) * 255f),
                        isIce ? 0 : 255,
                        254
                    );
                    float mixBits = Color.toFloatBits(
                        shoreMask,
                        isIce ? iceGainByte : waterGainByte,
                        0,
                        254
                    );
                    for (int k = 0; k < 4; k++) {
                        int q = k * 6;
                        quad[q] = k < 2 ? x0 : x1;
                        quad[q + 1] = k == 1 || k == 2 ? y1 : y0;
                        quad[q + 2] = colorBits;
                        quad[q + 3] = k < 2 ? 0f : 1f;
                        quad[q + 4] = k == 1 || k == 2 ? 1f : 0f;
                        quad[q + 5] = mixBits;
                    }
                    Draw.vert(skyDome.getTexture(), quad, 0, quad.length);
                }
            }
            Draw.flush();
        } finally {
            activeIce = null;
            activeLight = null;
            Draw.shader();
            Draw.blend(original);
            original.apply();
            Draw.reset();
        }
    }

    private void applySurfaceUniforms(Shader shader) {
        if (stencil != null && stencil.found()) {
            stencil.texture.bind(1);
            Gl.activeTexture(Gl.texture0);
            shader.setUniformi("u_stencil", 1);
            shader.setUniformf("u_edge", stencil.u, stencil.v,
                (stencil.u2 - stencil.u) / 3f, (stencil.v2 - stencil.v) / 3f);
        } else {
            shader.setUniformi("u_stencil", 0);
            shader.setUniformf("u_edge", 0f, 0f, 0f, 0f);
        }

        shader.setUniformi("u_ice", 0);
        shader.setUniformf("u_iceGrid", 0f, 0f, 0f);
        if (activeIce != null) {
            activeIce.uniforms(shader, 2);
        }
        shader.setUniformf("u_iceRefract", activeIceRefract ? 1f : 0f);
        shader.setUniformf("u_skyStrength", strength());

        computeSkySpan(tmpSpan);
        float invW = Core.graphics.getWidth() > 0 ? 1f / Core.graphics.getWidth() : 0f;
        float invH = Core.graphics.getHeight() > 0 ? 1f / Core.graphics.getHeight() : 0f;
        shader.setUniformf("u_skySpan", tmpSpan.x, tmpSpan.y, invW, invH);
        shader.setUniformf("u_camPos",
            surfaceView.x,
            surfaceView.y,
            1f / Math.max(1f, surfaceView.width),
            1f / Math.max(1f, surfaceView.height));

        shader.setUniformi("u_lights", 0);
        shader.setUniformf("u_lightArea", 0f, 0f, 0f, 0f);
        if (activeLight != null) {
            activeLight.uniforms(shader);
        } else {
            shader.setUniformf("u_darkness", 0f);
        }
    }

    /**
     * Refreshes Mindustry's space-map planetBackground FBO with live orbital rotation and
     * camera-relative parallax right before Renderer.drawBackground() runs at Layer.background (-10f).
     */
    void updateSpaceBackdrop() {
        if (!backdropEnabled() || state == null || !state.isGame() || state.rules == null) return;
        PlanetParams bg = state.rules.planetBackground;
        if (bg == null || bg.planet == null || bg.planet.solarSystem == null) return;
        if (renderer == null || renderer.planets == null) return;
        if (state.rules.customBackgroundCallback != null) return;
        if (state.rules.backgroundTexture != null && !bg.drawSkybox) return;

        int size = Math.max(Core.graphics.getWidth(), Core.graphics.getHeight());
        if (size <= 0) return;

        float nowSec = Time.globalTime / 60f;
        float interval = Math.max(0.05f, skyState.orbitalRefreshSeconds > 0f ? skyState.orbitalRefreshSeconds : 0.25f);
        int rev = SurfaceEffects.skyRevision();

        float pxPerWorld = Core.camera.width > 0f ? Core.graphics.getWidth() / Core.camera.width : 1f;
        boolean camMoved = skyState.orbitalParallax > 0f && !Float.isNaN(lastBackdropCamX) && (
            Mathf.dst(Core.camera.position.x, Core.camera.position.y, lastBackdropCamX, lastBackdropCamY) * pxPerWorld > 2f
            || Math.abs(Core.camera.width - lastBackdropCamW) * pxPerWorld > 2f
        );

        boolean needRefresh = renderer.backgroundBuffer == null
            || renderer.backgroundBuffer.getWidth() != size
            || renderer.backgroundBuffer.getHeight() != size
            || bg.planet != lastBackdropPlanet
            || state.rules.sector != lastBackdropSector
            || rev != lastBackdropRevision
            || camMoved
            || (!state.isPaused() && (nowSec - lastBackdropTime) >= interval);

        if (!needRefresh || backdropQueued) return;
        backdropQueued = true;
        float z = Draw.z();
        Draw.draw(Layer.background - 0.5f, this::renderSpaceBackdrop);
        Draw.z(z);
    }

    private void renderSpaceBackdrop() {
        backdropQueued = false;
        if (!backdropEnabled() || state == null || !state.isGame() || state.rules == null) return;
        PlanetParams bg = state.rules.planetBackground;
        if (bg == null || bg.planet == null || bg.planet.solarSystem == null) return;
        if (renderer == null || renderer.planets == null) return;
        if (state.rules.customBackgroundCallback != null) return;
        if (state.rules.backgroundTexture != null && !bg.drawSkybox) return;

        int size = Math.max(Core.graphics.getWidth(), Core.graphics.getHeight());
        if (size <= 0) return;

        try {
            if (renderer.backgroundBuffer == null) {
                renderer.backgroundBuffer = new FrameBuffer(size, size);
            } else {
                renderer.backgroundBuffer.resizeCheck(size, size);
            }
        } catch (RuntimeException ex) {
            backdropFailed = true;
            Log.warn("[detuned-string] Live space backdrop unavailable: @", ex.getMessage());
            return;
        }

        if (universe != null) {
            universe.updateGlobal();
        }

        savedBgCamPos.set(bg.camPos);
        savedBgCamUp.set(bg.camUp);
        savedBgCamDir.set(bg.camDir);
        int origViewW = bg.viewW, origViewH = bg.viewH;
        boolean origDrawUi = bg.drawUi, origAlwaysAtmo = bg.alwaysDrawAtmosphere;

        Draw.flush();
        savedProj.set(Draw.proj());
        Blending savedBlend = Draw.getBlend();
        saveCamera(renderer.planets.cam);
        backdropPlanet = bg.planet;
        backdropParams = bg;
        backdropProvider = SurfaceEffects.skyProvider(bg.planet);
        backdropCameraHandled = false;
        updatingSpaceBackdrop = true;
        try {
            bg.viewW = size;
            bg.viewH = size;
            bg.alwaysDrawAtmosphere = true;
            bg.drawUi = false;
            renderer.backgroundBuffer.begin(Color.clear);
            try {
                renderer.planets.render(bg);
            } finally {
                renderer.backgroundBuffer.end();
            }
            lastBackdropTime = Time.globalTime / 60f;
            lastBackdropCamX = Core.camera.position.x;
            lastBackdropCamY = Core.camera.position.y;
            lastBackdropCamW = Core.camera.width;
            lastBackdropPlanet = bg.planet;
            lastBackdropSector = state.rules.sector;
            lastBackdropRevision = SurfaceEffects.skyRevision();
        } catch (RuntimeException ex) {
            backdropFailed = true;
            Log.warn("[detuned-string] Space backdrop refresh skipped: @", ex.getMessage());
        } finally {
            updatingSpaceBackdrop = false;
            backdropCamSaved = false;
            restoreCamera(renderer.planets.cam);
            backdropPlanet = null;
            backdropParams = null;
            backdropProvider = null;
            if (!backdropCameraHandled) {
                bg.camPos.set(savedBgCamPos);
                bg.camUp.set(savedBgCamUp);
                bg.camDir.set(savedBgCamDir);
            }
            backdropCameraHandled = false;
            bg.viewW = origViewW;
            bg.viewH = origViewH;
            bg.drawUi = origDrawUi;
            bg.alwaysDrawAtmosphere = origAlwaysAtmo;
            Gl.disable(Gl.depthTest);
            Gl.disable(Gl.cullFace);
            Gl.depthMask(true);
            Draw.reset();
            Draw.proj(savedProj);
            Draw.blend(savedBlend);
            savedBlend.apply();
        }
    }

    private void onUniverseDrawBegin() {
        if (renderer == null || renderer.planets == null) return;
        Camera3D cam = renderer.planets.cam;
        if (capturingDome && capturePlanet != null) {
            domeCamSaved = true;
            resolveZenithFrame(tmpNormal, tmpNorth);
            cam.position.set(tmpNormal).scl(capturePlanet.radius * 1.015f).add(capturePlanet.position);
            cam.direction.set(tmpNormal);
            cam.up.set(tmpNorth);
            cam.normalizeUp();
            cam.near = 0.01f;
            cam.far = 300f;
            cam.fov = 112f;
            cam.update();
            renderer.planets.projector.proj(cam.combined);
            renderer.planets.batch.proj(cam.combined);
        } else if (updatingSpaceBackdrop && backdropPlanet != null && backdropParams != null) {
            backdropCamSaved = true;
            float worldW = Math.max(1f, world.width() * tilesize);
            float worldH = Math.max(1f, world.height() * tilesize);
            float cx = (world.width() - 1) * tilesize * 0.5f;
            float cy = (world.height() - 1) * tilesize * 0.5f;
            backdropParallax.set(
                Mathf.clamp((Core.camera.position.x - cx) / worldW, -1f, 1f),
                Mathf.clamp((Core.camera.position.y - cy) / worldH, -1f, 1f)
            ).scl(skyState.orbitalParallax);

            boolean handled = backdropProvider != null && backdropProvider.configureSpaceBackdrop(
                backdropPlanet, state.rules.sector, cam, backdropParams, backdropParallax
            );
            backdropCameraHandled = handled;
            if (!handled && skyState.orbitalParallax > 0f && !backdropParallax.isZero(1e-8f)) {
                tmpVec1.set(cam.direction).crs(cam.up);
                if (!tmpVec1.isZero(1e-5f)) {
                    tmpVec1.nor();
                    tmpVec2.set(backdropPlanet.position).sub(cam.position);
                    float dist = tmpVec2.len();
                    // Lateral translation keeps the infinite starfield steady while shifting
                    // nearby planets/moons with genuine 3D perspective parallax.
                    float shift = Math.max(backdropPlanet.radius * 3.5f, dist * 1.4f);
                    cam.position.add(tmpVec1, backdropParallax.x * shift)
                        .add(cam.up, backdropParallax.y * shift);
                    cam.normalizeUp();
                    cam.update();
                }
            }
            renderer.planets.projector.proj(cam.combined);
            renderer.planets.batch.proj(cam.combined);
        }
    }

    private void onUniverseDrawEnd() {
        if (!domeCamSaved && !backdropCamSaved) return;
        domeCamSaved = false;
        backdropCamSaved = false;
        if (renderer == null || renderer.planets == null) return;
        restoreCamera(renderer.planets.cam);
    }

    private void saveCamera(Camera3D cam) {
        savedCamPos.set(cam.position);
        savedCamDir.set(cam.direction);
        savedCamUp.set(cam.up);
        savedNear = cam.near;
        savedFar = cam.far;
        savedFov = cam.fov;
    }

    private void restoreCamera(Camera3D cam) {
        cam.position.set(savedCamPos);
        cam.direction.set(savedCamDir);
        cam.up.set(savedCamUp);
        cam.near = savedNear;
        cam.far = savedFar;
        cam.fov = savedFov;
        cam.update();
    }

    private void resolveZenithFrame(Vec3 outNormal, Vec3 outNorth) {
        if (skyState.surfaceNormal == null || skyState.surfaceNormal.isZero(1e-4f)) {
            outNormal.set(0f, 1f, 0f);
        } else {
            outNormal.set(skyState.surfaceNormal).nor();
        }
        if (skyState.surfaceNorth == null || skyState.surfaceNorth.isZero(1e-4f)) {
            outNorth.set(0f, 1f, 0f);
        } else {
            outNorth.set(skyState.surfaceNorth).nor();
        }
        if (Math.abs(outNormal.dot(outNorth)) > 0.995f) {
            outNorth.set(Math.abs(outNormal.y) < 0.9f ? Vec3.Y : Vec3.Z);
        }
    }

    private static void computeSkySpan(Vec2 out) {
        float w = Math.max(1f, Core.graphics.getWidth());
        float h = Math.max(1f, Core.graphics.getHeight());
        float aspect = w / h;
        if (aspect >= 1f) {
            out.set(domeSpan, domeSpan / aspect);
        } else {
            out.set(domeSpan * aspect, domeSpan);
        }
    }

    private static int shore(int x, int y, boolean frozen) {
        int mask = 0;
        for (int i = 0; i < Geometry.d8.length; i++) {
            var offset = Geometry.d8[i];
            Tile t = world.tile(x + offset.x, y + offset.y);
            if (t == null) continue;
            if (!(frozen ? SurfaceEffects.ice(t) : SurfaceEffects.water(t))) mask |= 1 << i;
        }
        return mask;
    }

    private int hashSkyState() {
        int h = cosmicReady ? 17 : 31;
        h = 31 * h + (starfieldReady ? 1 : 0);
        h = 31 * h + (skyState.orbitalMode ? 1 : 0);
        h = 31 * h + colorHash(skyState.atmosphereZenith);
        h = 31 * h + colorHash(skyState.atmosphereHorizon);
        h = 31 * h + colorHash(skyState.twilightColor);
        h = 31 * h + q(skyState.atmosphereDensity);
        h = 31 * h + q(skyState.starGlareScale);
        h = 31 * h + q(skyState.starVisibility);
        h = 31 * h + q(skyState.daylight);
        h = 31 * h + q(skyState.eclipseLoss);
        h = 31 * h + q(skyState.nightFactor);
        int sCount = Mathf.clamp(skyState.starCount, 0, SurfaceEffects.SkyState.maxStars);
        h = 31 * h + sCount;
        for (int i = 0; i < sCount; i++) {
            SurfaceEffects.CelestialLight s = skyState.stars[i];
            if (s == null || !s.active) {
                h = 31 * h;
            } else {
                h = 31 * h + q(s.dir.x);
                h = 31 * h + q(s.dir.y);
                h = 31 * h + q(s.dir.z);
                h = 31 * h + colorHash(s.color);
                h = 31 * h + q(s.luminosity);
                h = 31 * h + q(s.transmission);
                h = 31 * h + q(s.discRadius);
                h = 31 * h + q(s.glareScale);
                h = 31 * h + q(s.elevation);
            }
        }
        int mCount = Mathf.clamp(skyState.moonCount, 0, SurfaceEffects.SkyState.maxMoons);
        h = 31 * h + mCount;
        for (int i = 0; i < mCount; i++) {
            SurfaceEffects.CelestialLight m = skyState.moons[i];
            if (m == null || !m.active) {
                h = 31 * h;
            } else {
                h = 31 * h + q(m.dir.x);
                h = 31 * h + q(m.dir.y);
                h = 31 * h + q(m.dir.z);
                h = 31 * h + colorHash(m.color);
                h = 31 * h + q(m.phase);
            }
        }
        return h;
    }

    private static int q(float v) {
        return Math.round(v * 1000f);
    }

    private static int colorHash(Color c) {
        return c == null ? 0 : c.rgba();
    }

    private static boolean sameString(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
