package detunedstring.graphics;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.Mat;
import arc.math.geom.Point2;
import arc.struct.IntMap;
import arc.struct.IntSeq;
import arc.util.Log;
import mindustry.core.World;
import mindustry.gen.Building;

import static mindustry.Vars.*;

/** World-space occlusion for lights at fixed building centres. The native
 * light still supplies its radius, colour, power and draw order every frame. */
final class WaterLampCache {
    private static final int capacity = 64, budget = 2;
    private static final class Slot {
        Building source;
        int index, seen, pos;
        float radius;
        boolean ready;
    }

    private final Slot[] slots = new Slot[capacity];
    private final IntMap<Slot> byTile = new IntMap<>();
    private final Mat saved = new Mat();
    private final WaterLightRays rays;
    private FrameBuffer atlas;
    private Shader bake;
    private int frame, columns, width, scale, revision, idleFrames;
    private boolean failed;
    int hits, builds, fast;

    WaterLampCache(WaterLightRays rays) {
        this.rays = rays;
        for (int i = 0; i < capacity; i++) {
            slots[i] = new Slot();
            slots[i].index = i;
        }
    }

    // Called by the native disc loop. No replay of Building.drawLight() and
    // no dependence on private circle queue fields. An uncached disc traces live.
    float tag(float left, float bottom, float diameter, float original, boolean cruising) {
        if (failed) return original;
        float radius = diameter * .5f;
        int x = World.toTile(left + radius), y = World.toTile(bottom + radius);
        if (!rays.visibleLamp(x, y)) return original;
        Building b = world.build(x, y);
        if (b == null || !b.block.emitLight || b.x - radius != left || b.y - radius != bottom) return original;
        int pos = Point2.pack(x, y);
        Slot slot = byTile.get(pos);
        if (slot == null) {
            // Prefer a wide illuminator over a tiny material glow. A displaced
            // disc queued earlier this frame still owns its texels until prepare().
            for (Slot s : slots) {
                if (s.source == null) {
                    slot = s;
                    break;
                }
                if (slot == null || s.radius < slot.radius) slot = s;
            }
            if (slot.source != null) {
                if (radius <= slot.radius * 1.25f) return original;
                byTile.remove(slot.pos);
            }
            byTile.put(pos, slot);
        }
        if (slot.source != b) {
            slot.source = b;
            slot.pos = pos;
            slot.ready = false;
        }
        slot.radius = radius;
        slot.seen = frame;
        if (!slot.ready) return original;
        hits++;
        boolean complete = cruising && radius * scale <= (width * .5f - 1f) * tilesize;
        if (complete) fast++;
        return Color.toFloatBits(slot.index % columns, slot.index / columns, complete ? 64 : 128, 0);
    }

    // A local edit can affect only lamps whose cached square reaches it.
    // Include one cell for the obstacle texture's bilinear footprint.
    private boolean intersects(Building b, IntSeq dirty) {
        float extent = width * .5f / scale + 1f;
        for (int i = 0; i < dirty.size; i++) {
            int p = dirty.get(i);
            if (Math.abs(b.x / tilesize - Point2.x(p)) <= extent &&
                Math.abs(b.y / tilesize - Point2.y(p)) <= extent) return true;
        }
        return false;
    }

    void prepare(TextureRegion disc, int geometry, IntSeq dirty) {
        if (failed) return;
        frame++;
        hits = builds = fast = 0;
        if (byTile.isEmpty()) {
            if (atlas != null && ++idleFrames == 120) dispose();
            return;
        }
        idleFrames = 0;
        int needed = 0;
        for (Slot s : slots) {
            Building b = s.source;
            if (b == null) continue;
            int x = World.toTile(b.x), y = World.toTile(b.y);
            if (s.seen != frame - 1 || s.pos != Point2.pack(x, y) || !rays.visibleLamp(x, y) || world.build(x, y) != b) {
                byTile.remove(s.pos);
                s.source = null;
                s.ready = false;
                continue;
            }
            if (s.ready && geometry != revision && (dirty.isEmpty() || intersects(b, dirty))) s.ready = false;
            needed = s.index + 1;
        }
        revision = geometry;
        if (needed == 0) return;
        // At 1080p and 2x zoom, four texels per tile cover an entire unboosted
        // illuminator. At closer zoom or higher boost trace the outer ring live.
        int density = Math.max(4, Math.min(12, 2 * (int)Math.ceil(Core.graphics.getWidth() * tilesize / (8f * Core.camera.width))));
        try {
            if (bake == null) bake = rays.shader(true);
            if (needed > columns * columns || density != scale) {
                while (columns * columns < needed) columns = Math.max(1, columns * 2);
                width = Math.min(Core.app.isMobile() ? 192 : 352, maxTextureSize / 8);
                scale = density;
                for (Slot slot : slots) slot.ready = false;
                int size = width * columns;
                if (atlas == null) atlas = new FrameBuffer(size, size);
                else atlas.resize(size, size);
                atlas.getTexture().setFilter(TextureFilter.linear);
            }
            for (Slot s : slots) {
                if (s.source != null && !s.ready) {
                    fill(disc);
                    break;
                }
            }
        } catch (RuntimeException ex) {
            failed = true;
            dispose();
            Log.warn("[detuned-string] Tracing building lights without a cache: @", ex.getMessage());
        }
    }

    private void fill(TextureRegion disc) {
        Draw.flush();
        saved.set(Draw.proj());
        Blending previous = Draw.getBlend();
        atlas.begin();
        try {
            Draw.proj(0, 0, columns, columns);
            Draw.blend(Blending.disabled);
            Draw.shader(bake);
            Draw.mixcol();
            float size = (float)width / scale * tilesize;
            for (Slot s : slots) {
                if (s.source == null || s.ready) continue;
                Draw.color(Color.toFloatBits(s.index % columns, s.index / columns, 0, 254));
                Draw.rect(disc, s.source.x, s.source.y, size, size);
                s.ready = true;
                if (++builds == budget) break;
            }
            Draw.flush();
        } finally {
            Draw.shader();
            Draw.reset();
            Draw.blend(previous);
            previous.apply();
            Draw.proj(saved);
            atlas.end();
        }
    }

    void uniforms(Shader shader) {
        if (shader == bake) {
            shader.setUniformf("u_cache", 0f, 0f, (float)width / scale);
        } else if (atlas != null) {
            atlas.getTexture().bind(3);
            Gl.activeTexture(Gl.texture0);
            shader.setUniformi("u_atlas", 3);
            shader.setUniformf("u_cache", 1f / columns, (float)scale / atlas.getWidth(), (width * .5f - 1f) / scale);
        } else {
            shader.setUniformf("u_cache", 0f, 0f, 0f);
        }
    }

    void dispose() {
        for (Slot s : slots) {
            s.ready = false;
            s.source = null;
        }
        byTile.clear();
        if (bake != null) bake.dispose();
        if (atlas != null) atlas.dispose();
        bake = null;
        atlas = null;
        columns = scale = idleFrames = 0;
    }
}
