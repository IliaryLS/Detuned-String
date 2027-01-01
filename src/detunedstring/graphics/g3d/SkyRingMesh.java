package detunedstring.graphics.g3d;

import arc.Core;
import arc.graphics.GL20;
import arc.graphics.Mesh;
import arc.graphics.VertexAttribute;
import arc.graphics.gl.Shader;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec3;
import arc.util.Log;
import arc.util.Time;
import detunedstring.world.campaign.SkyRingMission;
import detunedstring.world.planet.SkyRingLayout;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.Vars;
import mindustry.graphics.Shaders;
import mindustry.graphics.g3d.PlanetMesh;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;

/** The three concentric tiers share an orbital frame, independent of Chorda's axial rotation. */
public final class SkyRingMesh extends PlanetMesh {
    public static final int FLOATS_PER_VERTEX = 8;
    public static final int FLOATS_PER_TRIANGLE = FLOATS_PER_VERTEX * 3;
    private static final VertexAttribute emission = new VertexAttribute(4, GL20.GL_UNSIGNED_BYTE, true, "a_emissive");
    private static final VertexAttribute pivot = new VertexAttribute(3, GL20.GL_FLOAT, false, "a_pivot");
    private static float callStart = Float.NEGATIVE_INFINITY;
    private final SkyRingLayout.Frame frame = new SkyRingLayout.Frame();
    private final Mat3D transform = new Mat3D();
    private final Vec3 eye = new Vec3();
    private final Mesh[] debris = new Mesh[3];
    private boolean initialized;

    public SkyRingMesh(Planet planet) {
        super(planet, upload(buildGeometry(planet.radius), false), Shaders.planet);
        for (int i = 0; i < debris.length; i++) {
            debris[i] = upload(SkyRingGeometry.debris(planet.radius, i), true);
        }
    }

    private static Mesh upload(float[] data, boolean loose) {
        Mesh result = loose
            ? new Mesh(true, data.length / (FLOATS_PER_VERTEX + 3), 0, VertexAttribute.position3,
                VertexAttribute.normal, VertexAttribute.color, emission, pivot)
            : new Mesh(true, data.length / FLOATS_PER_VERTEX, 0, VertexAttribute.position3,
                VertexAttribute.normal, VertexAttribute.color, emission);
        result.setVertices(data);
        return result;
    }

    public static float[] buildGeometry(float radius) {
        return SkyRingGeometry.build(radius);
    }

    public static boolean isGap(float degrees, int tier) {
        return SkyRingLayout.gap(degrees, tier);
    }

    /** A transient radio exchange. Keep it independent of the clock jump that triggered it. */
    public static void pulseCall() {
        callStart = Time.globalTime;
    }

    @Override public void render(PlanetParams params, Mat3D projection, Mat3D planetTransform) {
        if (mesh.isDisposed()) return;
        if (!initialized) {
            initialized = true;
            try {
                shader = new Shader(Vars.tree.get("shaders/detuned-string-ring.vert"), Vars.tree.get("shaders/detuned-string-ring.frag"));
            } catch (RuntimeException failure) {
                shader = Shaders.planet;
                Log.warn("[detuned-string] Using vanilla shader for Sky Ring: @", failure.getMessage());
            }
        }
        frame.set(TidalEphemeris.currentEpochDays());
        transform.set(frame.ring).setTranslation(planet.position);
        if (shader == Shaders.planet) {
            boolean previous = Shaders.planet.emissive;
            try {
                Shaders.planet.planet = planet;
                Shaders.planet.emissive = true;
                Shaders.planet.lightDir.set(frame.primary);
                Shaders.planet.ambientColor.set(planet.solarSystem.lightColor);
                super.render(params, projection, transform);
            } finally {
                Shaders.planet.emissive = previous;
            }
            return;
        }

        shader.bind();
        shader.setUniformMatrix4("u_proj", projection.val);
        shader.setUniformMatrix4("u_trans", transform.val);
        var cam = Vars.renderer.planets.cam;
        shader.setUniformf("u_eye", Mat3D.unrotate(eye.set(cam.position).sub(planet.position), frame.ring));
        shader.setUniformf("u_primary", frame.primary);
        shader.setUniformf("u_secondary", frame.secondary);
        shader.setUniformf("u_companion", frame.companion);
        shader.setUniformf("u_pixelScale", Core.graphics.getHeight() * .5f * cam.projection.val[Mat3D.M11] * planet.radius);
        // Do not freeze a transient bloom pulse into a cached campaign backdrop.
        boolean backdrop = SkyRingBackdrop.rendering();
        float age = (Time.globalTime - callStart) / 60f;
        shader.setUniformf("u_time", backdrop ? 0f : Time.globalTime / 60f);
        shader.setUniformf("u_call", !backdrop && age >= 0f && age < 6f ? age : -1f);
        shader.setUniformf("u_restored", SkyRingMission.repaired() ? 1f : 0f);
        shader.setUniformf("u_group", 0f);
        mesh.render(shader, GL20.GL_TRIANGLES);
        for (int i = 0; i < debris.length; i++) {
            shader.setUniformf("u_group", i + 1f);
            debris[i].render(shader, GL20.GL_TRIANGLES);
        }
    }

    @Override public void dispose() {
        super.dispose();
        for (Mesh pieces : debris) pieces.dispose();
        if (initialized && shader != Shaders.planet) shader.dispose();
    }
}
