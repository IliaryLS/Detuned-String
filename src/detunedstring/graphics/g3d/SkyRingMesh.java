package detunedstring.graphics.g3d;

import arc.graphics.Color;
import arc.graphics.GL20;
import arc.graphics.Mesh;
import arc.graphics.VertexAttribute;
import arc.math.Mathf;
import arc.math.Rand;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec3;
import arc.struct.FloatSeq;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.graphics.Shaders;
import mindustry.graphics.g3d.PlanetMesh;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;

/**
 * Procedural 3D mesh for the shattered three-tier Sky Ring ("天穹环") around the Age of Tides world.
 * Centered at ~1.431 * R (matching 3200 km altitude above a 7420 km planet radius):
 * - Inner ring (1.33 - 1.37 R): climate & tidal regulator conduits (cyan-teal glow).
 * - Main ring (1.40 - 1.47 R): titanium-slate modular megastructure with orbital hubs.
 * - Outer ring (1.50 - 1.54 R): dark armored solar-baffle arcs.
 * Includes radial struts, asymmetric fracture gaps ("断环之变"), and drifting 3D debris shards.
 *
 * Vertex layout (8 floats/vertex, compatible with Shaders.planet):
 *   x, y, z, nx, ny, nz, colorBits, emissiveBits
 */
public class SkyRingMesh extends PlanetMesh {
    public static final int FLOATS_PER_VERTEX = 8;
    public static final int FLOATS_PER_TRIANGLE = FLOATS_PER_VERTEX * 3;

    public static final float INNER_R0 = 1.33f;
    public static final float INNER_R1 = 1.37f;
    public static final float MAIN_R0 = 1.40f;
    public static final float MAIN_R1 = 1.47f;
    public static final float OUTER_R0 = 1.50f;
    public static final float OUTER_R1 = 1.54f;

    private static final float[] NO_EMISSIVE = {Color.clear.toFloatBits()};

    private final Planet primaryStar;
    private final Planet secondaryStar;
    private final Mat3D ringTransform = new Mat3D();
    private final Vec3 tmpLight = new Vec3();
    private final Vec3 tmpDir = new Vec3();
    private final Color tmpAmbient = new Color();

    public float tiltX = 21f;
    public float tiltZ = 8f;

    public SkyRingMesh(Planet planet, Planet primaryStar, Planet secondaryStar) {
        super(planet, buildMesh(planet.radius), Shaders.planet);
        this.primaryStar = primaryStar;
        this.secondaryStar = secondaryStar;
    }

    private static Mesh buildMesh(float planetRadius) {
        float[] verts = buildGeometry(planetRadius);
        int vertCount = verts.length / FLOATS_PER_VERTEX;
        Mesh mesh = new Mesh(
            true,
            vertCount,
            0,
            VertexAttribute.position3,
            VertexAttribute.normal,
            VertexAttribute.color,
            new VertexAttribute(4, GL20.GL_UNSIGNED_BYTE, true, "a_emissive")
        );
        mesh.setVertices(verts);
        return mesh;
    }

    /**
     * Pure-Java geometry generator (safe to call in headless tests without a GL context).
     * Returns triangle vertex data packed at {@link #FLOATS_PER_VERTEX} floats per vertex.
     */
    public static float[] buildGeometry(float planetRadius) {
        FloatSeq out = new FloatSeq(16384);
        Rand rand = new Rand(20261231L);

        int segments = 96;
        float r = planetRadius;

        Color innerBase = Color.valueOf("3f6e82");
        Color innerGlow = Color.valueOf("2b8ea8").a(0.65f);
        Color mainBase = Color.valueOf("5f6c78");
        Color mainEdge = Color.valueOf("7c8b99");
        Color hubGlow = Color.valueOf("ffd27a").a(0.85f);
        Color outerBase = Color.valueOf("2f3945");
        Color outerEdge = Color.valueOf("475566");
        Color shardGlow = Color.valueOf("72d2f0").a(0.55f);
        float clearBits = NO_EMISSIVE[0];

        float mainH = 0.022f * r;
        float innerH = 0.014f * r;
        float outerH = 0.016f * r;
        float strutH = 0.011f * r;

        for (int i = 0; i < segments; i++) {
            float a0 = (i / (float) segments) * Mathf.PI2;
            float a1 = ((i + 1) / (float) segments) * Mathf.PI2;
            float deg = (i + 0.5f) * (360f / segments);

            boolean innerOk = !isGap(deg, 0);
            boolean mainOk = !isGap(deg, 1);
            boolean outerOk = !isGap(deg, 2);

            // Inner tidal/climate regulator ring
            if (innerOk) {
                boolean node = (i % 6 == 0);
                float col = node ? Color.valueOf("61a4bd").toFloatBits() : innerBase.toFloatBits();
                float em = node ? innerGlow.toFloatBits() : clearBits;
                addArcBox(out, a0, a1, INNER_R0 * r, INNER_R1 * r, -innerH * 0.5f, innerH * 0.5f, col, em);
            }

            // Main energy/communication ring (centered near 1.435 R)
            if (mainOk) {
                boolean hub = (i % 8 == 0);
                float col = hub ? mainEdge.toFloatBits() : mainBase.toFloatBits();
                float em = hub ? hubGlow.toFloatBits() : clearBits;
                float hPad = hub ? mainH * 0.35f : 0f;
                float rPad = hub ? 0.008f * r : 0f;
                addArcBox(out, a0, a1, (MAIN_R0 * r) - rPad, (MAIN_R1 * r) + rPad,
                    -(mainH * 0.5f + hPad), (mainH * 0.5f + hPad), col, em);
            }

            // Outer solar-baffle/shield ring
            if (outerOk) {
                boolean baffle = (i % 4 == 0);
                float col = baffle ? outerEdge.toFloatBits() : outerBase.toFloatBits();
                addArcBox(out, a0, a1, OUTER_R0 * r, OUTER_R1 * r, -outerH * 0.5f, outerH * 0.5f, col, clearBits);
            }

            // Radial struts connecting intact tiers
            if (i % 4 == 0) {
                float midA = (a0 + a1) * 0.5f;
                float halfW = 0.008f;
                if (innerOk && mainOk) {
                    addArcBox(out, midA - halfW, midA + halfW, INNER_R1 * r, MAIN_R0 * r,
                        -strutH * 0.5f, strutH * 0.5f, mainEdge.toFloatBits(), clearBits);
                }
                if (mainOk && outerOk) {
                    addArcBox(out, midA - halfW, midA + halfW, MAIN_R1 * r, OUTER_R0 * r,
                        -strutH * 0.5f, strutH * 0.5f, outerEdge.toFloatBits(), clearBits);
                }
            }
        }

        // Drifting 3D debris shards concentrated around the three fracture zones
        float[][] gapCenters = {
            {58f, 38f, 34f},   // Primary shatter gap: center, half-span, shard count
            {202f, 22f, 18f},  // Secondary fracture
            {305f, 16f, 14f}   // Minor rift
        };
        for (float[] g : gapCenters) {
            float centerDeg = g[0];
            float halfSpan = g[1];
            int count = (int) g[2];
            for (int k = 0; k < count; k++) {
                float ang = (centerDeg + rand.range(halfSpan)) * Mathf.degreesToRadians;
                float rad = rand.random(1.31f, 1.58f) * r;
                float yOff = rand.range(0.065f * r);
                float sx = rand.random(0.010f, 0.032f) * r;
                float sy = rand.random(0.006f, 0.018f) * r;
                float sz = rand.random(0.012f, 0.038f) * r;
                float yaw = rand.random(Mathf.PI2);
                float pitch = rand.range(0.8f);
                boolean lit = rand.chance(0.18f);
                float col = lit ? mainEdge.toFloatBits() : (rand.chance(0.5f) ? mainBase.toFloatBits() : outerBase.toFloatBits());
                float em = lit ? shardGlow.toFloatBits() : clearBits;
                addBox(out,
                    Mathf.cos(ang) * rad, yOff, Mathf.sin(ang) * rad,
                    sx, sy, sz, yaw, pitch, col, em);
            }
        }

        return out.toArray();
    }

    /** Asymmetric staggered fracture zones per tier (0 = inner, 1 = main, 2 = outer). */
    public static boolean isGap(float deg, int tier) {
        if (tier == 0) {
            return (deg > 28f && deg < 88f) || (deg > 188f && deg < 216f) || (deg > 296f && deg < 312f);
        } else if (tier == 1) {
            return (deg > 20f && deg < 95f) || (deg > 184f && deg < 220f) || (deg > 298f && deg < 315f);
        } else {
            return (deg > 15f && deg < 102f) || (deg > 180f && deg < 224f) || (deg > 294f && deg < 318f);
        }
    }

    private static void addArcBox(FloatSeq out, float a0, float a1, float r0, float r1,
                                  float y0, float y1, float col, float em) {
        float c0 = Mathf.cos(a0), s0 = Mathf.sin(a0);
        float c1 = Mathf.cos(a1), s1 = Mathf.sin(a1);

        // Inner & outer corners at bottom (y0) and top (y1)
        float ix0 = c0 * r0, iz0 = s0 * r0;
        float ox0 = c0 * r1, oz0 = s0 * r1;
        float ix1 = c1 * r0, iz1 = s1 * r0;
        float ox1 = c1 * r1, oz1 = s1 * r1;

        float midC = Mathf.cos((a0 + a1) * 0.5f);
        float midS = Mathf.sin((a0 + a1) * 0.5f);

        // Top face (+Y)
        addQuad(out, ix0, y1, iz0, ox0, y1, oz0, ox1, y1, oz1, ix1, y1, iz1, 0f, 1f, 0f, col, em);
        // Bottom face (-Y)
        addQuad(out, ox0, y0, oz0, ix0, y0, iz0, ix1, y0, iz1, ox1, y0, oz1, 0f, -1f, 0f, col, em);
        // Outer wall (+radial)
        addQuad(out, ox0, y0, oz0, ox1, y0, oz1, ox1, y1, oz1, ox0, y1, oz0, midC, 0f, midS, col, em);
        // Inner wall (-radial)
        addQuad(out, ix1, y0, iz1, ix0, y0, iz0, ix0, y1, iz0, ix1, y1, iz1, -midC, 0f, -midS, col, em);
        // Start cap (-tangent)
        addQuad(out, ix0, y0, iz0, ox0, y0, oz0, ox0, y1, oz0, ix0, y1, iz0, s0, 0f, -c0, col, em);
        // End cap (+tangent)
        addQuad(out, ox1, y0, oz1, ix1, y0, iz1, ix1, y1, iz1, ox1, y1, oz1, -s1, 0f, c1, col, em);
    }

    private static void addBox(FloatSeq out, float cx, float cy, float cz,
                               float sx, float sy, float sz, float yaw, float pitch,
                               float col, float em) {
        float hx = sx * 0.5f, hy = sy * 0.5f, hz = sz * 0.5f;
        float cyaw = Mathf.cos(yaw), syaw = Mathf.sin(yaw);
        float cp = Mathf.cos(pitch), sp = Mathf.sin(pitch);

        float[][] local = {
            {-hx, -hy, -hz}, {hx, -hy, -hz}, {hx, hy, -hz}, {-hx, hy, -hz},
            {-hx, -hy, hz},  {hx, -hy, hz},  {hx, hy, hz},  {-hx, hy, hz}
        };
        float[][] world = new float[8][3];
        for (int i = 0; i < 8; i++) {
            float x = local[i][0];
            float y = local[i][1] * cp - local[i][2] * sp;
            float z = local[i][1] * sp + local[i][2] * cp;
            world[i][0] = cx + (x * cyaw + z * syaw);
            world[i][1] = cy + y;
            world[i][2] = cz + (-x * syaw + z * cyaw);
        }

        int[][] faces = {
            {0, 3, 2, 1}, // back
            {4, 5, 6, 7}, // front
            {3, 7, 6, 2}, // top
            {0, 1, 5, 4}, // bottom
            {1, 2, 6, 5}, // right
            {0, 4, 7, 3}  // left
        };
        for (int[] f : faces) {
            float[] a = world[f[0]], b = world[f[1]], c = world[f[2]], d = world[f[3]];
            float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
            float vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
            float nx = uy * vz - uz * vy;
            float ny = uz * vx - ux * vz;
            float nz = ux * vy - uy * vx;
            float len = Mathf.sqrt(nx * nx + ny * ny + nz * nz);
            if (len > 0.00001f) {
                nx /= len;
                ny /= len;
                nz /= len;
            }
            addQuad(out, a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2], d[0], d[1], d[2], nx, ny, nz, col, em);
        }
    }

    private static void addQuad(FloatSeq out,
                                float x0, float y0, float z0,
                                float x1, float y1, float z1,
                                float x2, float y2, float z2,
                                float x3, float y3, float z3,
                                float nx, float ny, float nz,
                                float col, float em) {
        addVert(out, x0, y0, z0, nx, ny, nz, col, em);
        addVert(out, x1, y1, z1, nx, ny, nz, col, em);
        addVert(out, x2, y2, z2, nx, ny, nz, col, em);

        addVert(out, x0, y0, z0, nx, ny, nz, col, em);
        addVert(out, x2, y2, z2, nx, ny, nz, col, em);
        addVert(out, x3, y3, z3, nx, ny, nz, col, em);
    }

    private static void addVert(FloatSeq out, float x, float y, float z,
                                float nx, float ny, float nz, float col, float em) {
        out.add(x, y, z);
        out.add(nx, ny, nz);
        out.add(col);
        out.add(em);
    }

    @Override
    public void preRender(PlanetParams params) {
        Shaders.planet.planet = planet;
        // Blend directional light weighted by Age of Tides luminosities (Yaoyang 1.70 L☉, Chaoyang 0.75 L☉)
        tmpLight.setZero();
        if (primaryStar != null) {
            tmpDir.set(primaryStar.position).sub(planet.position).nor().scl(1.70f);
            tmpLight.add(tmpDir);
        }
        if (secondaryStar != null) {
            tmpDir.set(secondaryStar.position).sub(planet.position).nor().scl(0.75f);
            tmpLight.add(tmpDir);
        }
        if (tmpLight.isZero(0.0001f)) {
            tmpLight.set(1f, 0.2f, 0.5f).nor();
        } else {
            tmpLight.nor();
        }
        // Account for ring tilt + epoch-synced orbital angle so PlanetShader shades faces accurately
        float spin = TidalEphemeris.skyRingAngleDeg();
        tmpLight.rotate(Vec3.Y, -planet.getRotation() - spin);
        tmpLight.rotate(Vec3.Z, -tiltZ);
        tmpLight.rotate(Vec3.X, -tiltX);
        Shaders.planet.lightDir.set(tmpLight);

        if (primaryStar != null && secondaryStar != null) {
            tmpAmbient.set(primaryStar.lightColor).lerp(secondaryStar.lightColor, 0.306f);
            Shaders.planet.ambientColor.set(tmpAmbient).mul(0.85f).a(1f);
        } else if (planet.solarSystem != null) {
            Shaders.planet.ambientColor.set(planet.solarSystem.lightColor);
        }
    }

    @Override
    public void render(PlanetParams params, Mat3D projection, Mat3D transform) {
        ringTransform.set(transform);
        ringTransform.rotate(Vec3.X, tiltX);
        ringTransform.rotate(Vec3.Z, tiltZ);
        ringTransform.rotate(Vec3.Y, TidalEphemeris.skyRingAngleDeg());
        super.render(params, projection, ringTransform);
    }
}
