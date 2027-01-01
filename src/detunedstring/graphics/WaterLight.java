package detunedstring.graphics;

import arc.Core;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.util.Log;
import detunedstring.world.water.WaterSurface;
import mindustry.core.World;
import mindustry.type.UnitType;

import static mindustry.Vars.*;

/** A single translucent pass on visible water, independent of the game's effect buffer. */
final class WaterLight {
    private final Rect view = new Rect();
    private final WaterProjection surface;
    private Shader shader;
    private byte[] levels = new byte[0];
    private int stride;
    private float time;

    WaterLight(WaterProjection surface) {
        this.surface = surface;
    }

    void load() {
        try {
            shader = new Shader(tree.get("shaders/detuned-string-water.vert"), tree.get("shaders/detuned-string-water.frag")) {
                @Override public void apply() {
                    float length = Mathf.dst(UnitType.shadowTX, UnitType.shadowTY);
                    setUniformf("u_light", -UnitType.shadowTX / length, -UnitType.shadowTY / length);
                    setUniformf("u_time", time);
                }
            };
            Log.info("[detuned-string] Water lighting shader ready.");
        } catch (RuntimeException ex) {
            Log.warn("[detuned-string] Water lighting unavailable, retaining clipped reflections. @", ex.getMessage());
        }
    }

    void dispose() {
        if (shader != null) shader.dispose();
        shader = null;
    }

    void draw(float z, float ticks) {
        Core.camera.bounds(view);
        if (shader == null || view.width > 160 * tilesize || view.height > 160 * tilesize) return;
        time = ticks / 60f;
        Draw.draw(z, this::render);
    }

    private void render() {
        int x0 = Math.max(0, World.toTile(view.x)), x1 = Math.min(world.width() - 1, World.toTile(view.x + view.width));
        int y0 = Math.max(0, World.toTile(view.y)), y1 = Math.min(world.height() - 1, World.toTile(view.y + view.height));
        if (x1 < x0 || y1 < y0) return;
        stride = x1 - x0 + 3;
        int count = stride * (y1 - y0 + 3);
        if (levels.length < count) levels = new byte[Mathf.nextPowerOfTwo(count)];
        int i = 0;
        for (int y = y0 - 1; y <= y1 + 1; y++) {
            for (int x = x0 - 1; x <= x1 + 1; x++) {
                var tile = world.tile(x, y);
                int level = 0;
                if (tile != null && surface.visible(tile.worldx(), tile.worldy())) {
                    if (!WaterSurface.water(tile)) level = 4;
                    else if (surface.water(x, y)) level = tile.floor().isDeep() ? 1 : tile.floor().shallow ? 3 : 2;
                }
                levels[i++] = (byte)level;
            }
        }
        Draw.shader(shader);
        try {
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    i = (y - y0 + 1) * stride + x - x0 + 1;
                    if (levels[i] == 0 || levels[i] == 4) continue;
                    float sw = corner(i), se = corner(i + 1), nw = corner(i + stride), ne = corner(i + stride + 1);
                    int start = x;
                    // Merge equal rows in open sea. All four shore samples travel with the geometry.
                    if (sw == se && nw == ne) {
                        while (x < x1 && levels[i + 1] == levels[i] && corner(i + 2) == se && corner(i + stride + 2) == ne) {
                            i++;
                            x++;
                        }
                    }
                    Draw.color(sw, se, ne, 0.5f + 0.5f * nw);
                    Fill.rect((start + x) * tilesize / 2f, y * tilesize, (x - start + 1) * tilesize, tilesize);
                }
            }
        } finally {
            Draw.reset();
            Draw.shader();
        }
    }

    private float corner(int index) {
        int level = Math.max(Math.max(levels[index], levels[index - 1]),
            Math.max(levels[index - stride], levels[index - stride - 1]));
        return switch (level) {
            case 4 -> 1f;
            case 3 -> 0.57f;
            case 2 -> 0.29f;
            default -> 0f;
        };
    }
}
