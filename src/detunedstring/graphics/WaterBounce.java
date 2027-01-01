package detunedstring.graphics;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.util.Log;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.graphics.Layer;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** One short light path across an exposed edge. Never feeds the result back into the light map. */
final class WaterBounce {
    static final String setting = "detuned-string-light-bounce";
    private static final Blending screen = new Blending(Gl.oneMinusDstColor, Gl.one, Gl.zero, Gl.one);
    private final WaterWaves waves;
    private final Sunlight sun;
    private final WaterLight light;
    private final Rect view = new Rect();
    private final float[] quad = new float[24];
    private Shader shader, normal;
    private Team viewer;
    private boolean failed;

    WaterBounce(WaterWaves waves, Sunlight sun, WaterLight light) {
        this.waves = waves;
        this.sun = sun;
        this.light = light;
    }

    boolean schedule(Team team) {
        if (failed || !enableLight || !renderer.drawLight || !Core.settings.getBool(setting, false)) return false;
        if (shader == null) {
            try {
                shader = new Shader(tree.get("shaders/detuned-string-bounce.vert").readString(),
                    tree.get("shaders/detuned-string-bounce.frag").readString().replace("// WAVE_FIELD", WaterWaves.common())) {
                    @Override public void apply() {
                        waves.uniforms(this);
                        light.mapUniforms(this);
                        setUniformf("u_tile", tilesize);
                        setUniformf("u_darkness", sun.ambientDarkness());
                        setUniformf("u_time", Time.time);
                        setUniformf("u_motion", renderer.animateWater ? 1f : 0f);
                        setUniformf("u_detail", Mathf.clamp((Core.graphics.getWidth() * tilesize / Core.camera.width - 3f) / 9f));
                        float a = sun.shares.x, b = sun.shares.y, gain = sun.daylightGain();
                        setUniformf("u_sun", gain * (a * sun.primary.x + b * sun.secondary.x),
                            gain * (a * sun.primary.y + b * sun.secondary.y), gain * (a + b));
                    }
                };
            } catch (RuntimeException ex) {
                Log.warn("[detuned-string] Indirect lighting unavailable: @", ex.getMessage());
                failed = true;
                return false;
            }
        }
        viewer = team;
        normal = Draw.getShader();
        float z = Draw.z();
        // Catch the exposed walls and foundations, below turrets, units and UI.
        Draw.draw(Layer.blockProp + .1f, this::draw);
        Draw.z(z);
        return true;
    }

    private boolean open(Tile t) {
        return t != null && t.block() == Blocks.air && (!state.rules.fog || fogControl.isVisibleTile(viewer, t.x, t.y));
    }

    private boolean solid(Tile t) {
        return t != null && (t.block().solid || (t.build != null && t.build.checkSolid())) && Sunlight.height(t, viewer) > 0;
    }

    private void draw() {
        if (Draw.getShader() != normal) return;
        Core.camera.bounds(view);
        int x0 = Math.max(0, World.toTile(view.x) - 1), y0 = Math.max(0, World.toTile(view.y) - 1);
        int x1 = Math.min(world.width(), World.toTile(view.x + view.width) + 2);
        int y1 = Math.min(world.height(), World.toTile(view.y + view.height) + 2);
        Blending old = Draw.getBlend();
        Draw.shader(shader);
        try {
            Draw.blend(screen);
            for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                Tile t = world.tile(x, y);
                if (!solid(t)) continue;
                for (int side = 0; side < 4; side++) {
                    Tile next = t.nearby(side);
                    if (!open(next)) continue;
                    if (!next.floor().isLiquid) {
                        // The illuminated face returns a little of its colour to the ground.
                        // Feather the two exposed ends, never the seam between walls.
                        int edges = (solid(t.nearby((side + 1) & 3)) ? 0 : 1) | (solid(t.nearby((side + 3) & 3)) ? 0 : 2);
                        Draw.color(packed(t.block().mapColor, side ^ 2, 8 * edges));
                        Draw.rect(Core.atlas.white(), next.x, next.y, 1f, 1f);
                    }
                    int reach = 1;
                    if (!SurfaceEffects.water(next)) {
                        if (next.floor().isLiquid) continue;
                        next = next.nearby(side);
                        if (!open(next) || !SurfaceEffects.water(next)) continue;
                        reach = 2;
                    }
                    TextureRegion r = Sunlight.profile(t);
                    if (r == null) continue;
                    // A lamp grazing the bank can reach open water beyond the
                    // wall's shadow. Stop at the first dry, hidden or occupied tile.
                    int depth = 0;
                    Tile far = next.nearby(side);
                    while (depth < 2 && open(far) && SurfaceEffects.water(far)) {
                        depth++;
                        far = far.nearby(side);
                    }
                    float key = packed(WaterProjection.color(next), side, reach + 2 * depth);
                    if (t.build != null) {
                        Sunlight.drawProfile(t, r, key, quad);
                    } else {
                        Draw.color(key);
                        Draw.rect(r, x, y, 1f, 1f);
                    }
                }
            }
        } finally {
            Draw.shader();
            Draw.reset();
            Draw.blend(old);
            old.apply();
        }
    }

    // RGB is the reflecting material. The last byte gives the direction
    // from receiver to emitter, bank width, clear water span and cap flags.
    private static float packed(Color albedo, int side, int path) {
        return Color.toFloatBits(albedo.r, albedo.g, albedo.b, (side + 4 * path) * 2f / 255f);
    }

    void dispose() {
        if (shader != null) shader.dispose();
        shader = normal = null;
        viewer = null;
    }
}
