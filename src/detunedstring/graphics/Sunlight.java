package detunedstring.graphics;

import arc.Core;
import arc.func.Boolf;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.math.Mat;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Shaders;
import mindustry.type.UnitType;
import mindustry.world.Tile;
import mindustry.world.meta.Attribute;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.environment.StaticWall;

import static mindustry.Vars.*;

/** Client-only, world-space directional light. No changes to content or the world's shadow map. */
final class Sunlight {
    static final String setting = "detuned-string-side-shadows";
    static final String lengthSetting = "detuned-string-shadow-length";
    static final String solarSetting = "detuned-string-solar-shadows";
    private static final float length = Mathf.len(UnitType.shadowTX, UnitType.shadowTY);
    static final float sx = UnitType.shadowTX / length, sy = UnitType.shadowTY / length;
    private static final float stockLayer = Layer.block - 1f;
    private final Rect bounds = new Rect();
    private final float[] quad = new float[24];
    private int[] heights = new int[0];
    private Shader shader;
    private final Seq<Unit> units = new Seq<>();
    private TextureRegion sprite;
    private ShadowPass replacement;
    private boolean enabled;
    private float scale = 1f;
    private Team viewer;
    private Boolf<Tile> replaced;

    void load() {
        try {
            shader = new Shader(tree.get("shaders/detuned-string-sun.vert"), tree.get("shaders/detuned-string-sun.frag")) {
                @Override public void apply() {
                    setUniformf("u_slope", sx / sy);
                    setUniformf("u_length", scale);
                    setUniformi("u_unit", sprite == null ? 0 : 1);
                    if (sprite != null) {
                        setUniformf("u_region", sprite.u, sprite.v, sprite.u2 - sprite.u, sprite.v2 - sprite.v);
                        setUniformf("u_tile", tilesize / (sprite.width * sprite.scl()), tilesize / (sprite.height * sprite.scl()));
                    }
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
        units.clear();
        viewer = null;
    }

    void dispose() {
        clear();
        if (replacement != null) replacement.dispose();
        if (shader != null) shader.dispose();
        replacement = null;
        shader = null;
    }

    // SolarGeneratorBuild.updateTile for an enabled panel. Campaign daylight is
    // already in ambientLight, and the environmental attribute includes weather.
    private static float shadowScale() {
        float base = Mathf.clamp(Core.settings.getInt(lengthSetting, 100), 50, 150) / 100f;
        if (!Core.settings.getBool(solarSetting, false)) return base;
        var rules = state.rules;
        float daylight = rules.lighting ? 1f - rules.ambientLight.a : 1f;
        float solar = rules.solarMultiplier * Mathf.maxZero(Attribute.light.env() + daylight);
        return Mathf.clamp(base * (1.5f - 0.5f * Mathf.clamp(solar, 0f, 2f)), 0.5f, 1.5f);
    }

    void schedule(Team team, Boolf<Tile> replaced) {
        this.replaced = replaced;
        viewer = team;
        units.clear();
        // Leave another renderer's custom darkness shader in control.
        enabled = shader != null && Core.settings.getBool(setting, true)
            && Shaders.darkness != null && Shaders.darkness.getClass() == Shaders.DarknessShader.class;
        float z = Draw.z();
        if (enabled) {
            scale = shadowScale();
            // SpriteBatch adds 16 before sorting. A single float step at z=29 rounds away.
            Draw.draw(Layer.debris - 1.2f, this::drawUnits);
            Draw.drawRange(stockLayer, 0.0001f, replacement::begin, replacement::restore);
            Draw.draw(stockLayer + 0.05f, this::draw);
        }
        Draw.z(z);
    }

    // Material is read from the receiving tile. Never infer it from the caster's centre.
    // Each step adds 0.058 tiles to the maximum penumbra radius.
    private static int material(Floor floor) {
        if (floor == Blocks.grass || floor == Blocks.moss || floor == Blocks.sporeMoss ||
            floor == Blocks.snow || floor.name.equals("detuned-string-overgrown-plaza")) return 4;
        if (floor == Blocks.sand || floor == Blocks.darksand || floor.itemDrop == Items.sand) return 3;
        if (floor == Blocks.dirt || floor == Blocks.mud || floor == Blocks.iceSnow) return 2;
        if (floor.name.startsWith("metal-floor") || floor.name.startsWith("metal-tiles-") ||
            floor.name.startsWith("dark-panel-") || floor.name.equals("detuned-string-weathered-deck")) return 0;
        return 1;
    }

    private float reach(Unit unit) {
        return Mathf.clamp(0.13f + unit.hitSize * (unit.type.naval ? 0.009f : 0.014f), 0.18f, 0.70f)
            * scale * (1f - unit.drownTime);
    }

    // Called only for visible, surfaced units. Do not duplicate native aircraft shadows.
    void unit(Unit unit) {
        var type = unit.type;
        if (enabled && !type.flying && !unit.isFlying() && type.shadowRegion != null && type.shadowRegion.found()) {
            units.add(unit);
        }
    }

    private void drawUnits() {
        if (units.isEmpty()) return;
        Draw.shader(shader);
        try {
            for (Unit unit : units) {
                var type = unit.type;
                float reach = reach(unit);
                float stock = type.shadowElevation * type.shadowElevationScl * (1f - unit.drownTime);
                float opacity = type.shadowElevation > 0f ? 0.17f * Mathf.clamp((reach - stock) / 0.08f) : 0.28f;
                if (opacity <= 0f) continue;
                if (sprite != type.shadowRegion) {
                    Draw.flush();
                    sprite = type.shadowRegion;
                }
                silhouette(unit.x + UnitType.shadowTX * reach, unit.y + UnitType.shadowTY * reach,
                    unit.rotation - 90f, opacity * (1f - unit.drownTime));
            }
        } finally {
            Draw.shader();
            sprite = null;
            units.clear();
        }
    }

    // The same silhouette can span grass and metal. Clip its bounding box to the tile grid,
    // keeping continuous sprite coordinates across each change of filter width.
    private void silhouette(float x, float y, float angle, float alpha) {
        float w = sprite.width * sprite.scl(), h = sprite.height * sprite.scl();
        if (w <= 0f || h <= 0f) return;
        float c = Mathf.cosDeg(angle), s = Mathf.sinDeg(angle);
        float rx = (Math.abs(c) * w + Math.abs(s) * h) / 2f + 2f;
        float ry = (Math.abs(s) * w + Math.abs(c) * h) / 2f + 2f;
        int left = World.toTile(x - rx), right = World.toTile(x + rx);
        int bottom = World.toTile(y - ry), top = World.toTile(y + ry);
        for (int j = bottom; j <= top; j++) for (int i = left; i <= right; i++) {
            Tile t = world.tile(i, j);
            if (t == null || !t.floor().canShadow || (state.rules.fog && !fogControl.isVisibleTile(viewer, i, j))) continue;
            // Keep a lighter, directional contact shadow under the vertical reflection.
            float opacity = replaced != null && replaced.get(t) ? alpha * 0.54f : alpha;
            float color = Color.toFloatBits(material(t.floor()) * 0.25f, 0f, 0f, opacity);
            for (int k = 0; k < 4; k++) {
                float px = (i + (k < 2 ? -0.5f : 0.5f)) * tilesize;
                float py = (j + (k == 1 || k == 2 ? 0.5f : -0.5f)) * tilesize;
                int q = k * 6;
                quad[q] = px;
                quad[q + 1] = py;
                quad[q + 2] = color;
                quad[q + 3] = 0.5f + ((px - x) * c + (py - y) * s) / w;
                quad[q + 4] = 0.5f + ((px - x) * s - (py - y) * c) / h;
                quad[q + 5] = 0f;
            }
            Draw.vert(sprite.texture, quad, 0, quad.length);
        }
    }

    // A height byte is the vertical reach in 1/125 tiles. Use even bytes for Arc's packed alpha.
    static int height(Tile t, Team viewer) {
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
        // The longest caster spans 1.6 tiles before scaling. Include the soft
        // edge on grass and a third row only if the ray can reach it.
        boolean extended = 1.6f * scale + 0.25f > 2f;
        int margin = extended ? 3 : 2;
        int stride = x1 - x0 + margin, size = stride * (y1 - y0 + margin);
        if (heights.length < size) heights = new int[size];
        int i = 0;
        for (int y = y0; y < y1 + margin; y++) for (int x = x0; x < x1 + margin; x++) {
            heights[i++] = height(world.tile(x, y), viewer);
        }

        Draw.shader(shader);
        try {
            for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                // The two vertex colours hold the first eight casters.
                int p = (y - y0) * stride + x - x0, n = p + stride, nn = n + stride;
                if (heights[p] > 0) continue;
                // Only five more tiles can intersect the ray. Pack their even
                // heights in seven bits each above the material and corner bits.
                int east = 0, north = 0;
                if (extended) {
                    int row = nn + stride;
                    east = (heights[n + 3] >> 1) | (heights[nn + 3] << 6);
                    north = (heights[row + 1] >> 1) | (heights[row + 2] << 6) | (heights[row + 3] << 13);
                }
                if ((heights[p + 1] | heights[p + 2] | heights[n] | heights[n + 1] |
                    heights[n + 2] | heights[nn] | heights[nn + 1] | heights[nn + 2] | east | north) == 0) continue;
                Tile t = world.tile(x, y);
                if (!t.floor().canShadow || (state.rules.fog && !fogControl.isVisibleTile(viewer, x, y))) continue;
                float surface = 2f * material(t.floor());
                float near = Color.toFloatBits(heights[p + 1], heights[n], heights[n + 1], heights[p + 2]);
                float far = Color.toFloatBits(heights[n + 2], heights[nn], heights[nn + 1], heights[nn + 2]);
                for (int k = 0; k < 4; k++) {
                    int a = k < 2 ? 0 : 1, b = k == 1 || k == 2 ? 1 : 0;
                    int j = k * 6;
                    quad[j] = (x + a - 0.5f) * tilesize;
                    quad[j + 1] = (y + b - 0.5f) * tilesize;
                    quad[j + 2] = near;
                    quad[j + 3] = east * 16f + surface + a;
                    quad[j + 4] = north * 2f + b;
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
