package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.graphics.Gl;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import mindustry.core.World;
import mindustry.game.EventType;
import mindustry.world.Tile;

import java.util.function.ToIntFunction;

import static mindustry.Vars.*;

/** World-aligned access to open sea. One texel per tile, with a halo wider than the shore fade. */
final class WaterExposure {
    private static final int unit = 7, margin = 24;
    private Texture texture;
    private Pixmap pixels;
    private byte[] depth;
    private float[] distance;
    private int left, bottom, width, height;
    private boolean dirty, fog;
    ToIntFunction<Tile> current;
    private float nextSample;

    WaterExposure() {
        Events.on(EventType.TileChangeEvent.class, e -> invalidate(e.tile));
        Events.on(EventType.TileFloorChangeEvent.class, e -> invalidate(e.tile));
    }

    private void invalidate(Tile tile) {
        if (texture != null && tile.x >= left && tile.x < left + width && tile.y >= bottom && tile.y < bottom + height) {
            dirty = true;
        }
    }

    void update(WaterProjection surface, float time) {
        int w = Mathf.ceil(Core.camera.width / tilesize) + 2 * margin;
        int h = Mathf.ceil(Core.camera.height / tilesize) + 2 * margin;
        if (w > 1024 || h > 1024) {
            clear();
            return;
        }
        if (w > width || h > height) {
            clear();
            width = (w + 31) & ~31;
            height = (h + 31) & ~31;
            pixels = new Pixmap(width, height);
            depth = new byte[width * height];
            distance = new float[width * height];
        }
        int x0 = World.toTile(Core.camera.position.x) - width / 2;
        int y0 = World.toTile(Core.camera.position.y) - height / 2;
        boolean move = texture == null || Math.abs(x0 - left) >= 8 || Math.abs(y0 - bottom) >= 8;
        if (move) {
            left = x0;
            bottom = y0;
        }
        // Fog can retract on any frame. Never use hidden terrain to shape the visible waves.
        boolean refresh = current != null && (move || dirty || time >= nextSample);
        if (!move && !fog && !state.rules.fog && !dirty && !refresh) return;
        fog = state.rules.fog;
        dirty = false;
        boolean changed = move;
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1, i = y * width + 1; x < width - 1; x++, i++) {
                int tx = left + x, ty = bottom + y;
                int value = !surface.water(tx, ty) ? 0 : world.tile(tx, ty).floor().isDeep() ? 12 : 7;
                changed |= depth[i] != value;
                depth[i] = (byte)value;
            }
        }
        if (!changed && !refresh) return;
        nextSample = time + 20f;
        // Two chamfer sweeps. Shallows limit the fetch and ease the transition to deep water.
        if (changed) for (int y = 1; y < height - 1; y++) {
            for (int x = 1, i = y * width + 1; x < width - 1; x++, i++) {
                distance[i] = Math.min(depth[i], nearest(i, -1));
            }
        }
        boolean upload = changed;
        for (int y = height - 2; y > 0; y--) {
            for (int x = width - 2, i = y * width + x; x > 0; x--, i--) {
                if (changed) distance[i] = Math.min(distance[i], nearest(i, 1));
                float t = Math.max(0f, (distance[i] - 4f) / 8f);
                // RGBA stores open-sea exposure, signed XY velocity and coverage.
                int velocity = depth[i] == 0 || current == null ? 0x8080 : current.applyAsInt(world.tile(left + x, bottom + y));
                int rgba = (Math.round(255f * t * t * (3f - 2f * t)) << 24) | (velocity << 8) | 255;
                if (pixels.get(x, y) != rgba) {
                    pixels.set(x, y, rgba);
                    upload = true;
                }
            }
        }
        if (!upload) return;
        Gl.activeTexture(Gl.texture0 + unit);
        try {
            if (texture == null) {
                texture = new Texture(pixels);
                texture.setFilter(Texture.TextureFilter.linear);
            } else {
                texture.draw(pixels);
            }
        } finally {
            Gl.activeTexture(Gl.texture0);
        }
    }

    private float nearest(int i, int direction) {
        int row = i + direction * width;
        return Math.min(1f + Math.min(distance[i + direction], distance[row]),
            1.4142f + Math.min(distance[row - 1], distance[row + 1]));
    }

    void uniforms(Shader shader) {
        if (texture == null) {
            shader.setUniformf("u_seaArea", 0f, 0f, 0f, 0f);
            return;
        }
        texture.bind(unit);
        Gl.activeTexture(Gl.texture0);
        shader.setUniformi("u_exposure", unit);
        shader.setUniformf("u_seaArea", (left - 0.5f) * tilesize, (bottom - 0.5f) * tilesize,
            1f / (width * tilesize), 1f / (height * tilesize));
    }

    void clear() {
        if (texture != null) texture.dispose();
        if (pixels != null) pixels.dispose();
        texture = null;
        pixels = null;
        depth = null;
        distance = null;
        width = height = 0;
    }
}
