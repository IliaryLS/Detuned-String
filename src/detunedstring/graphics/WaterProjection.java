package detunedstring.graphics;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.util.Time;
import detunedstring.world.water.WaterSurface;
import mindustry.content.Blocks;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.type.UnitType;

import static mindustry.Vars.*;

/** Clip a rotated sprite to contiguous spans of visible water. Texture coordinates
 * are interpolated at the coast, so no screen texture, stencil or shader is needed. */
final class WaterProjection {
    private static final Color shade = Color.valueOf("142344");
    private final float[] corners = new float[16], a = new float[32], b = new float[32], quad = new float[24];
    private Team viewer;

    void view(Team viewer) {
        this.viewer = viewer;
    }

    boolean visible(float x, float y) {
        return !state.rules.fog || fogControl.isVisible(viewer, x, y);
    }

    boolean water(int x, int y) {
        var tile = world.tile(x, y);
        return WaterSurface.water(tile) && tile.block() == Blocks.air &&
            (!state.rules.fog || fogControl.isVisibleTile(viewer, x, y));
    }

    boolean waterAt(float x, float y) {
        return water(World.toTile(x), World.toTile(y));
    }

    // Extrude the exposed bank, not the footprint. No roof, turret or item region is sampled.
    void facade(float x, float y, float width, float height, float elevation) {
        float dx = UnitType.shadowTX * elevation, dy = UnitType.shadowTY * elevation;
        TextureRegion white = Core.atlas.white();
        corner(0, x, y, white.u, white.v);
        corner(4, x + dx, y + dy, white.u, white.v2);
        corner(8, x + width + dx, y + height + dy, white.u2, white.v2);
        corner(12, x + width, y + height, white.u2, white.v);
        Draw.color(shade, width > 0 ? 0.56f : 0.68f);
        project(white, true, Math.max(-dx, -dy));
        Draw.reset();
    }

    void draw(TextureRegion image, float x, float y, float w, float h, float degrees, boolean reflected) {
        if (image == null || !image.found() || Math.abs(w) < 0.1f || h < 0.1f) return;
        float cos = Mathf.cosDeg(degrees), sin = Mathf.sinDeg(degrees);
        float dx = cos * w / 2f, dy = sin * w / 2f;
        float ux = -sin * h / 2f, uy = cos * h / 2f;
        corner(0, x - dx - ux, y - dy - uy, image.u, image.v2);
        corner(4, x - dx + ux, y - dy + uy, image.u, image.v);
        corner(8, x + dx + ux, y + dy + uy, image.u2, image.v);
        corner(12, x + dx - ux, y + dy - uy, image.u2, image.v2);

        project(image, reflected, 0f);
    }

    private void project(TextureRegion image, boolean mirror, float depth) {
        float minX = corners[0], maxX = minX, minY = corners[1], maxY = minY;
        for (int i = 4; i < 16; i += 4) {
            minX = Math.min(minX, corners[i]);
            minY = Math.min(minY, corners[i + 1]);
            maxX = Math.max(maxX, corners[i]);
            maxY = Math.max(maxY, corners[i + 1]);
        }
        float half = tilesize / 2f;
        int left = World.toTile(minX - 2f), right = World.toTile(maxX + 2f), top = World.toTile(maxY);
        float alpha = Draw.getColor().a, mix = Draw.getMixColorPacked();
        for (int ty = World.toTile(minY); ty <= top; ty++) {
            int start = left;
            for (int tx = left; tx <= right + 1; tx++) {
                if (tx <= right && water(tx, ty)) continue;
                if (tx > start) {
                    float x1 = start * tilesize - half, x2 = tx * tilesize - half;
                    int bands = mirror ? 5 : 1;
                    float band = (float)tilesize / bands;
                    for (int k = 0; k < bands; k++) {
                        float y1 = ty * tilesize - half + k * band;
                        float shift = 0f, opacity = 1f;
                        if (mirror) {
                            // World-space phase keeps neighboring walls continuous through camera motion.
                            float phase = (y1 + Time.time * 0.13f) * 0.78f;
                            float ripple = Mathf.sin(phase) + Mathf.sin(phase * 2.7f - Time.time * 0.14f) * 0.56f;
                            float distance = depth == 0 ? 0.6f : Mathf.clamp((maxY - y1) / depth);
                            shift = ripple * (0.32f + 0.92f * distance);
                            opacity = (1f - 0.49f * distance) * (0.88f + ripple * 0.17f);
                        }
                        float tint = Draw.getColor().a(alpha * opacity).toFloatBits();
                        int n = clip(corners, 4, a, 1, y1, true);
                        n = clip(a, n, b, 1, y1 + band, false);
                        n = clip(b, n, a, 0, x1 - shift, true);
                        n = clip(a, n, b, 0, x2 - shift, false);
                        for (int i = 1; i + 1 < n; i += 2) {
                            vertex(0, 0, shift, tint, mix);
                            vertex(6, i * 4, shift, tint, mix);
                            vertex(12, (i + 1) * 4, shift, tint, mix);
                            vertex(18, Math.min(i + 2, n - 1) * 4, shift, tint, mix);
                            Draw.vert(image.texture, quad, 0, quad.length);
                        }
                    }
                }
                start = tx + 1;
            }
        }
        Draw.alpha(alpha);
    }


    private void corner(int i, float x, float y, float u, float v) {
        corners[i] = x;
        corners[i + 1] = y;
        corners[i + 2] = u;
        corners[i + 3] = v;
    }

    private void vertex(int i, int j, float shift, float tint, float mix) {
        quad[i] = b[j] + shift;
        quad[i + 1] = b[j + 1];
        quad[i + 2] = tint;
        quad[i + 3] = b[j + 2];
        quad[i + 4] = b[j + 3];
        quad[i + 5] = mix;
    }

    // Sutherland-Hodgman half-plane clip of a convex polygon with x, y, u, v vertices.
    private static int clip(float[] in, int n, float[] out, int axis, float edge, boolean lower) {
        int next = 0;
        for (int i = 0, j = (n - 1) * 4; i < n * 4; j = i, i += 4) {
            float from = in[j + axis], to = in[i + axis];
            boolean inside = (to >= edge) == lower;
            if (inside != ((from >= edge) == lower)) {
                float t = (edge - from) / (to - from);
                for (int k = 0; k < 4; k++) out[next++] = Mathf.lerp(in[j + k], in[i + k], t);
            }
            if (inside) {
                System.arraycopy(in, i, out, next, 4);
                next += 4;
            }
        }
        return next / 4;
    }
}
