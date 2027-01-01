package detunedstring.graphics.g3d;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.graphics.gl.Shader;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec3;
import arc.util.Log;
import detunedstring.world.planet.SkyRingLayout;
import detunedstring.world.planet.TidalEphemeris;
import detunedstring.world.planet.TideworldPlanetGenerator;
import mindustry.Vars;
import mindustry.graphics.g3d.HexMesh;
import mindustry.graphics.g3d.HexSkyMesh;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;

/** Local to Chorda. Cloud rotation changes its texture but never the position of the ring. */
public final class RingShadowShader extends Shader {
    public static boolean enabled = true;
    private final Texture bands, terrain;
    private final Planet body;
    private final SkyRingLayout.Frame frame = new SkyRingLayout.Frame();
    private final Mat3D inverse = new Mat3D();
    private final Vec3 eye = new Vec3();
    private final boolean cloud;
    private float alpha = 1f;
    private boolean atmosphere;

    private RingShadowShader(Planet body, boolean cloud) {
        super(Vars.tree.get("shaders/detuned-string-chorda.vert"), Vars.tree.get("shaders/detuned-string-chorda.frag"));
        this.body = body;
        this.cloud = cloud;
        Pixmap strip = new Pixmap(SkyRingLayout.SEGMENTS, 1);
        try {
            for (int i = 0; i < strip.width; i++) {
                strip.set(i, 0, Color.rgba8888(SkyRingLayout.opacity(i, 0), SkyRingLayout.opacity(i, 1),
                    SkyRingLayout.opacity(i, 2), 1f));
            }
            bands = linearTexture(strip);
        } finally {
            strip.dispose();
        }
        if (cloud) {
            terrain = null;
        } else {
            Pixmap map = TideworldPlanetGenerator.surfaceMap();
            try {
                terrain = linearTexture(map);
            } finally {
                map.dispose();
            }
        }
    }

    private static Texture linearTexture(Pixmap pixels) {
        Texture texture = new Texture(pixels);
        texture.setFilter(Texture.TextureFilter.linear);
        return texture;
    }

    @Override public void apply() {
        frame.set(TidalEphemeris.currentEpochDays());
        setUniformMatrix4("u_inverseRing", inverse.set(frame.ring).tra().val);
        Mat3D.rot(eye.set(Vars.renderer.planets.cam.position).sub(body.position), inverse);
        setUniformf("u_eye", eye);
        setUniformf("u_hub", SkyRingBackdrop.rendering() ? 1f : 0f);
        setUniformf("u_haze", atmosphere ? 1f : 0f);
        setUniformf("u_primary", frame.primary);
        setUniformf("u_secondary", frame.secondary);
        setUniformf("u_companion", frame.companion);
        setUniformf("u_cloud", cloud ? 1f : 0f);
        setUniformf("u_alpha", alpha);
        setUniformf("u_inner", SkyRingLayout.inner(0), SkyRingLayout.inner(1), SkyRingLayout.inner(2));
        setUniformf("u_outer", SkyRingLayout.outer(0), SkyRingLayout.outer(1), SkyRingLayout.outer(2));
        setUniformf("u_edge", SkyRingLayout.EDGE);
        setUniformf("u_strength", enabled ? 1f : 0f);
        if (terrain != null) terrain.bind(1);
        setUniformi("u_terrain", terrain == null ? 0 : 1);
        setUniformf("u_longitudeScale", terrain == null ? 1f : (terrain.width - 2f) / terrain.width);
        bands.bind(0);
        setUniformi("u_bands", 0);
    }

    @Override public void dispose() {
        if (terrain != null) terrain.dispose();
        bands.dispose();
        super.dispose();
    }

    private static Shader create(Planet body, boolean cloud, Shader fallback) {
        if (!cloud && !TideworldPlanetGenerator.isBakedGridLoaded()) return fallback;
        try {
            return new RingShadowShader(body, cloud);
        } catch (RuntimeException failure) {
            Log.warn("[detuned-string] Using vanilla planetary lighting: @", failure.getMessage());
            return fallback;
        }
    }

    public static HexMesh surface(Planet body) {
        return new HexMesh(body, 7) {
            // Planet.load may first construct meshes on a loader thread without a GL context.
            private boolean initialized;

            @Override public void preRender(PlanetParams params) {
                if (!initialized) {
                    shader = create(body, false, shader);
                    initialized = true;
                }
                if (shader instanceof RingShadowShader shade) {
                    shade.atmosphere = body.hasAtmosphere && (params.alwaysDrawAtmosphere || Core.settings.getBool("atmosphere"));
                } else {
                    super.preRender(params);
                }
            }

            @Override public void dispose() {
                super.dispose();
                if (shader instanceof RingShadowShader) shader.dispose();
            }
        };
    }

    public static HexSkyMesh cloud(Planet body, int seed, float speed, float height, Color tint,
                                   float persistence, float scale, float threshold) {
        return new HexSkyMesh(body, seed, speed, height, 5, tint, 2, persistence, scale, threshold) {
            private boolean initialized;

            @Override public void preRender(PlanetParams params) {
                if (!initialized) {
                    shader = create(body, true, shader);
                    initialized = true;
                }
                if (shader instanceof RingShadowShader shade) {
                    shade.alpha = params.planet == body ? 1f - params.uiAlpha : 1f;
                } else {
                    super.preRender(params);
                }
            }

            @Override public void dispose() {
                super.dispose();
                if (shader instanceof RingShadowShader) shader.dispose();
            }
        };
    }
}
