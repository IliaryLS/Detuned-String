package detunedstring.graphics;

import arc.graphics.Color;
import arc.graphics.g2d.Fill;
import arc.math.Mathf;
import mindustry.core.World;

import static mindustry.Vars.*;

/** Local damped wave. Cells are centred inside a tile, so a solid bank never
 * shares a sample with the water on its far side. No world-sized buffers. */
final class WaterRipple {
    static final int density = 4;
    private static final float spacing = (float)tilesize / density;
    private final int tx, ty, width, stride;
    private final float left, bottom, radius;
    private final WaterProjection surface;
    private float[] current, previous;
    private final Color light = new Color(), shade = new Color();

    WaterRipple(float x, float y, float size, WaterProjection surface) {
        this(x, y, size, hullRadius(size), surface);
    }

    static float hullRadius(float size) {
        return Mathf.clamp(5f + size * 0.15f, 6f, (float)tilesize);
    }

    WaterRipple(float x, float y, float size, float radius, WaterProjection surface) {
        this.surface = surface;
        int tiles = Mathf.clamp(Mathf.ceil(6f + size * 0.18f), 8, 14);
        tx = World.toTile(x) - tiles;
        ty = World.toTile(y) - tiles;
        left = (tx - 0.5f) * tilesize;
        bottom = (ty - 0.5f) * tilesize;
        width = tiles * 2 + 1;
        stride = width * density + 2;
        this.radius = radius;
        previous = new float[stride * stride];
        current = new float[previous.length];
    }

    private boolean wet(int x, int y) {
        return surface.liquid(tx + x, ty + y);
    }

    void disturb(float x, float y, float strength) {
        int cx = Mathf.floor((x - left) / spacing), cy = Mathf.floor((y - bottom) / spacing);
        if (cx < 0 || cy < 0 || cx >= stride - 2 || cy >= stride - 2 || !wet(cx / density, cy / density)) return;
        int range = Mathf.ceil(radius / spacing);
        for (int j = Math.max(0, cy - range); j <= Math.min(stride - 3, cy + range); j++) {
            for (int i = Math.max(0, cx - range); i <= Math.min(stride - 3, cx + range); i++) {
                // A one-tile source cannot reach through a wall or diagonally through a sealed corner.
                int a = i / density, b = j / density;
                if (!wet(a, b) || (a != cx / density && b != cy / density &&
                    !wet(cx / density, b) && !wet(a, cy / density))) continue;
                float dx = left + (i + 0.5f) * spacing - x, dy = bottom + (j + 0.5f) * spacing - y;
                float edge = 1f - (dx * dx + dy * dy) / (radius * radius);
                if (edge <= 0f) continue;
                int n = (j + 1) * stride + i + 1;
                current[n] += strength * edge * edge;
                previous[n] += strength * edge * edge;
            }
        }
    }

    float height(float x, float y) {
        int i = Mathf.floor((x - left) / spacing), j = Mathf.floor((y - bottom) / spacing);
        return i < 0 || i >= stride - 2 || j < 0 || j >= stride - 2 ? 0f : current[(j + 1) * stride + i + 1];
    }

    // Fixed one-tick steps. Courant number at most 0.645, below the 2D stability limit.
    // Only cardinal neighbours exchange displacement. Dry cells stay pinned.
    void step() {
        for (int y = 0; y < width; y++) for (int x = 0; x < width; x++) {
            boolean water = wet(x, y);
            float viscosity = water ? Mathf.clamp(world.tile(tx + x, ty + y).floor().liquidDrop.viscosity) : 0.5f;
            float speed = 0.645f - 0.09f * viscosity - 0.13f * Math.max(0f, viscosity - 0.5f);
            float retention = 0.988f - 0.10f * viscosity * viscosity;
            int row = (y * density + 1) * stride + x * density + 1;
            for (int j = 0; j < density; j++, row += stride) {
                for (int i = row; i < row + density; i++) {
                    float h = current[i];
                    float laplace = current[i - 1] + current[i + 1] + current[i - stride] + current[i + stride] - 4f * h;
                    previous[i] = water ? h + retention * (h - previous[i]) + speed * speed * laplace : 0f;
                }
            }
        }
        float[] swap = previous;
        previous = current;
        current = swap;
    }

    // The horizontal normal is -grad(h). Dot with the light coming from opposite the shadow.
    private float corner(int i) {
        float ne = current[i], nw = current[i - 1], se = current[i - stride], sw = current[i - stride - 1];
        return 0.5f * ((ne + se - nw - sw) * Sunlight.sx + (ne + nw - se - sw) * Sunlight.sy);
    }

    boolean covers(int x, int y) {
        return x >= tx && x < tx + width && y >= ty && y < ty + width;
    }

    // Sample the very same grid corners used by draw(). The shader interpolates
    // between them on the same triangles, including at shared tile boundaries.
    float slope(float x, float y) {
        int i = Math.round((x - left) / spacing), j = Math.round((y - bottom) / spacing);
        if (i < 0 || i > stride - 2 || j < 0 || j > stride - 2) return 0f;
        return corner((j + 1) * stride + i + 1);
    }

    private float tint(float slope, float strength) {
        return slope > 0 ? light.a(Mathf.clamp(slope * 10.5f) * strength).toFloatBits()
            : shade.a(Mathf.clamp(-slope * 5f) * strength).toFloatBits();
    }

    void draw(float strength) {
        for (int y = 0; y < width; y++) for (int x = 0; x < width; x++) {
            if (!surface.liquid(tx + x, ty + y)) continue;
            var color = WaterProjection.color(world.tile(tx + x, ty + y));
            light.set(color).lerp(Color.white, 0.57f);
            shade.set(color).mul(0.39f);
            for (int j = 0; j < density; j++) {
                int row = (y * density + j + 1) * stride + x * density + 1;
                float py = bottom + (y * density + j) * spacing;
                float sw = corner(row), nw = corner(row + stride);
                for (int i = 0; i < density; i++) {
                    float se = corner(row + i + 1), ne = corner(row + i + 1 + stride);
                    if (Math.abs(sw) + Math.abs(nw) + Math.abs(se) + Math.abs(ne) > 0.01f) {
                        float px = left + (x * density + i) * spacing;
                        Fill.quad(px, py, tint(sw, strength), px, py + spacing, tint(nw, strength),
                            px + spacing, py + spacing, tint(ne, strength), px + spacing, py, tint(se, strength));
                    }
                    sw = se;
                    nw = ne;
                }
            }
        }
    }
}
