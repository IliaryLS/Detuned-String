package detunedstring.graphics;

import arc.Core;
import arc.func.Boolf;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.gl.Shader;
import arc.math.Mat;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.util.Log;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Shaders;
import mindustry.type.UnitType;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.environment.StaticWall;

import static mindustry.Vars.*;

/** Client-only, world-space directional light. No changes to content or the world's shadow map. */
final class Sunlight {
    static final String setting = "detuned-string-side-shadows";
    private static final float length = Mathf.len(UnitType.shadowTX, UnitType.shadowTY);
    static final float sx = UnitType.shadowTX / length, sy = UnitType.shadowTY / length;
    private static final float stockLayer = Layer.block - 1f;
    private final Boolf<Tile> reflective;
    private final Rect bounds = new Rect();
    private final float[] quad = new float[24];
    private int[] heights = new int[0];
    private Shader shader;
    private ShadowPass replacement;
    private boolean enabled, reflections;
    private Team viewer;

    Sunlight(Boolf<Tile> reflective) {
        this.reflective = reflective;
    }

    void load() {
        try {
            shader = new Shader(tree.get("shaders/detuned-string-sun.vert"), tree.get("shaders/detuned-string-sun.frag")) {
                @Override public void apply() {
                    setUniformf("u_slope", sx / sy);
                    setUniformf("u_phase", Time.time * 0.047f);
                    setUniformf("u_cast", enabled ? 1f : 0f);
                }
            };
            replacement = new ShadowPass();
            Log.info("[detuned-string] Directional shadow shader ready.");
        } catch (RuntimeException ex) {
            dispose();
            Log.warn("[detuned-string] Using stock shadows: @", ex.getMessage());
        }
    }

    void clear() {
        if (replacement != null) replacement.restore();
        heights = new int[0];
        viewer = null;
    }

    void dispose() {
        clear();
        if (replacement != null) replacement.dispose();
        if (shader != null) shader.dispose();
        replacement = null;
        shader = null;
    }

    void schedule(Team team, boolean reflect) {
        viewer = team;
        reflections = reflect;
        // Leave another renderer's custom darkness shader in control.
        enabled = shader != null && Core.settings.getBool(setting, true)
            && Shaders.darkness != null && Shaders.darkness.getClass() == Shaders.DarknessShader.class;
        float z = Draw.z();
        if (enabled) {
            // SpriteBatch adds 16 before sorting. A single float step at z=29 rounds away.
            Draw.drawRange(stockLayer, 0.0001f, replacement::begin, replacement::restore);
        }
        if (shader != null && (enabled || reflections)) Draw.draw(stockLayer + 0.05f, this::draw);
        Draw.z(z);
    }

    // Called only for visible, surfaced units. Native aircraft and elevated legs already project.
    void unit(Unit unit) {
        var type = unit.type;
        if (!enabled || type.flying || unit.isFlying() || type.shadowRegion == null || !type.shadowRegion.found()) return;
        float reach = Mathf.clamp(0.13f + unit.hitSize * (type.naval ? 0.009f : 0.014f), 0.18f, 0.70f)
            * (1f - unit.drownTime);
        if (reach <= type.shadowElevation * type.shadowElevationScl + 0.04f) return;
        float x = unit.x + UnitType.shadowTX * reach, y = unit.y + UnitType.shadowTY * reach;
        if (!world.floorWorld(x, y).canShadow || (state.rules.fog && !fogControl.isVisible(viewer, x, y))) return;
        Draw.color(0f, 0f, 0f, (type.shadowElevation > 0f ? 0.17f : 0.28f) * (1f - unit.drownTime));
        Draw.rect(type.shadowRegion, x, y, unit.rotation - 90f);
        Draw.color();
    }

    // A height byte is the vertical reach in 1/125 tiles. Use even bytes for Arc's packed alpha.
    private int height(Tile t) {
        if (t == null || (state.rules.fog && !fogControl.isVisibleTile(viewer, t.x, t.y))) return 0;
        var b = t.block();
        if (b == Blocks.air || b.privileged || b.customShadow || !b.displayShadow(t)) return 0;
        if (b instanceof StaticWall) return 124;
        if (t.build == null) return b.solid ? 76 : 24;
        if (state.rules.fog && (t.build.inFogTo(viewer) || !fogControl.isVisible(viewer, t.build.x, t.build.y))) return 0;
        if (b instanceof Wall) return 84;
        if (!b.solid) return 22;
        // Include the longest distorted reflection within the two-tile sample margin.
        return Math.min(200, 48 + b.size * 32);
    }

    private void draw() {
        Core.camera.bounds(bounds);
        int x0 = Math.max(0, World.toTile(bounds.x)), y0 = Math.max(0, World.toTile(bounds.y));
        int x1 = Math.min(world.width(), World.toTile(bounds.x + bounds.width) + 1);
        int y1 = Math.min(world.height(), World.toTile(bounds.y + bounds.height) + 1);
        if (x0 >= x1 || y0 >= y1) return;
        int stride = x1 - x0 + 2, size = stride * (y1 - y0 + 2);
        if (heights.length < size) heights = new int[size];
        int i = 0;
        for (int y = y0; y < y1 + 2; y++) for (int x = x0; x < x1 + 2; x++) {
            heights[i++] = height(world.tile(x, y));
        }

        Draw.shader(shader);
        try {
            for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                // Pack the eight potential casters to the north and east into two vertex colors.
                int p = (y - y0) * stride + x - x0, n = p + stride, nn = n + stride;
                if (heights[p] > 0 || (heights[p + 1] | heights[p + 2] | heights[n] | heights[n + 1] |
                    heights[n + 2] | heights[nn] | heights[nn + 1] | heights[nn + 2]) == 0) continue;
                Tile t = world.tile(x, y);
                if (!t.floor().canShadow || (state.rules.fog && !fogControl.isVisibleTile(viewer, x, y))) continue;
                boolean wet = reflections && t.block() == Blocks.air && reflective.get(t);
                if (!enabled && !wet) continue;
                float near = Color.toFloatBits(heights[p + 1], heights[n], heights[n + 1], heights[p + 2]);
                float far = Color.toFloatBits(heights[n + 2], heights[nn], heights[nn + 1], heights[nn + 2]);
                for (int k = 0; k < 4; k++) {
                    int a = k < 2 ? 0 : 1, b = k == 1 || k == 2 ? 1 : 0;
                    int j = k * 6;
                    quad[j] = (x + a - 0.5f) * tilesize;
                    quad[j + 1] = (y + b - 0.5f) * tilesize;
                    quad[j + 2] = near;
                    quad[j + 3] = a + (wet ? 2f : 0f);
                    quad[j + 4] = b;
                    quad[j + 5] = far;
                }
                Draw.vert(Core.atlas.white().texture, quad, 0, quad.length);
            }
        } finally {
            Draw.shader();
        }
    }

    /**
     * v160.8 uses the same shader for the stock black fringe at z=29 and map darkness at z=80.
     * Collapse only the fringe quad. The native buffer continues to process tile changes.
     * Restore on first use, with a guard if the pass was skipped.
     */
    private static final class ShadowPass extends Shaders.DarknessShader {
        private final Mat noArea = new Mat().setToScaling(0f, 0f);
        private Shaders.DarknessShader previous;

        void begin() {
            if (Shaders.darkness == this) return;
            previous = Shaders.darkness;
            Shaders.darkness = this;
        }

        void restore() {
            if (Shaders.darkness == this) Shaders.darkness = previous;
            previous = null;
        }

        @Override public void apply() {
            restore();
            setUniformMatrix4("u_projTrans", noArea);
        }
    }
}
