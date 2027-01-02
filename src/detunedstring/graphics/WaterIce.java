package detunedstring.graphics;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Gl;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.Texture.TextureWrap;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.Mat;
import arc.math.Mathf;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.ScreenUtils;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;

/**
 * Packs per-variant specular highlight bands and surface parameters (R=band, G=gloss, B=bandCut)
 * for all registered ice floors at runtime, aligning 1:1 with stock tiles, resource packs and
 * optional <floor>-ice-bands mask textures.
 */
final class WaterIce {
    private static final int tilePixels = 32;
    private static final int maxSlots = 127;
    private static final int maxCols = 16;

    private static final class Entry {
        final int baseSlot;
        final int variantCount;
        final boolean banded;

        Entry(int baseSlot, int variantCount, boolean banded) {
            this.baseSlot = baseSlot;
            this.variantCount = variantCount;
            this.banded = banded;
        }
    }

    private final ObjectMap<Floor, Entry> entries = new ObjectMap<>();
    private Texture bandMap;
    private int cols, rows, totalSlots;
    private int builtRevision = -1;

    void begin() {
        int rev = SurfaceEffects.iceRevision();
        if (builtRevision != rev) build(rev);
    }

    void dispose() {
        builtRevision = -1;
        entries.clear();
        cols = rows = totalSlots = 0;
        if (bandMap != null) {
            bandMap.dispose();
            bandMap = null;
        }
    }

    /** 1-based slot index in the packed ice material texture, or 0 when unavailable. */
    int slot(Tile tile) {
        if (tile == null || bandMap == null || totalSlots <= 0) return 0;
        Floor floor = tile.floor();
        Entry entry = entries.get(floor);
        if (entry == null) {
            // Floor may have lazily opted in via IceFloor; trigger rebuild on next frame.
            SurfaceEffects.iceSurface(floor);
            return 0;
        }
        if (!entry.banded || entry.variantCount <= 1) return entry.baseSlot;
        return entry.baseSlot + Mathf.clamp(floor.variant(tile.x, tile.y), 0, entry.variantCount - 1);
    }

    void uniforms(Shader shader, int unit) {
        if (bandMap != null && cols > 0 && rows > 0) {
            bandMap.bind(unit);
            Gl.activeTexture(Gl.texture0);
            shader.setUniformi("u_ice", unit);
            shader.setUniformf("u_iceGrid", (float)cols, 1f / cols, 1f / rows);
        } else {
            shader.setUniformf("u_iceGrid", 0f, 0f, 0f);
        }
    }

    private static TextureRegion[] variantRegions(Floor floor) {
        if (floor == null) return null;
        if (floor.variantRegions != null && floor.variantRegions.length > 0) return floor.variantRegions;
        if (floor.region != null && floor.region.found()) return new TextureRegion[]{floor.region};
        return null;
    }

    private static TextureRegion authoredBandMask(Floor floor, int variant) {
        if (Core.atlas == null) return null;
        TextureRegion specific = Core.atlas.find(floor.name + (variant + 1) + "-ice-bands");
        if (specific != null && specific.found()) return specific;
        TextureRegion shared = Core.atlas.find(floor.name + "-ice-bands");
        return shared != null && shared.found() ? shared : null;
    }

    private void build(int revision) {
        dispose();
        builtRevision = revision;
        Seq<Floor> floors = SurfaceEffects.iceFloors();
        if (floors.isEmpty()) return;

        // Assign contiguous 1-based slots: banded floors get 1 slot per variant, unbanded floors share 1 slot.
        int count = 0;
        for (int i = 0; i < floors.size && count < maxSlots; i++) {
            Floor floor = floors.get(i);
            SurfaceEffects.IceSurface spec = SurfaceEffects.iceSurface(floor);
            if (spec == null) continue;
            TextureRegion[] regions = spec.highlightBands ? variantRegions(floor) : null;
            int slotsNeeded = spec.highlightBands && regions != null ? Math.min(regions.length, maxSlots - count) : 1;
            if (slotsNeeded <= 0) continue;
            entries.put(floor, new Entry(count + 1, slotsNeeded, spec.highlightBands && regions != null));
            count += slotsNeeded;
        }
        if (count <= 0) return;

        int gridCols = Math.min(maxCols, count);
        int gridRows = (count + gridCols - 1) / gridCols;
        FrameBuffer fbo = null;
        Pixmap atlas = null;
        Mat savedProj = new Mat().set(Draw.proj());
        float savedZ = Draw.z(), xs = Draw.xscl, ys = Draw.yscl;
        Blending savedBlend = Draw.getBlend();
        Draw.flush();
        try {
            fbo = new FrameBuffer(tilePixels, tilePixels);
            atlas = new Pixmap(gridCols * tilePixels, gridRows * tilePixels);
            fbo.begin();
            try {
                Draw.proj(0f, 0f, tilePixels, tilePixels);
                for (int i = 0; i < floors.size; i++) {
                    Floor floor = floors.get(i);
                    Entry entry = entries.get(floor);
                    SurfaceEffects.IceSurface spec = SurfaceEffects.iceSurface(floor);
                    if (entry == null || spec == null) continue;
                    int glossByte = Math.round(spec.gloss * 255f);
                    int cutByte = Math.round(spec.bandCut * 255f);
                    if (!entry.banded) {
                        fillUniformSlot(entry.baseSlot - 1, gridCols, glossByte, cutByte, atlas);
                    } else {
                        TextureRegion[] regions = variantRegions(floor);
                        for (int v = 0; v < entry.variantCount; v++) {
                            TextureRegion authored = authoredBandMask(floor, v);
                            TextureRegion source = authored != null ? authored : regions[v];
                            bakeVariant(source, authored != null, entry.baseSlot - 1 + v, gridCols, glossByte, cutByte, atlas);
                        }
                    }
                }
            } finally {
                fbo.end();
            }
            bandMap = new Texture(atlas);
            bandMap.setFilter(TextureFilter.nearest, TextureFilter.nearest);
            bandMap.setWrap(TextureWrap.clampToEdge, TextureWrap.clampToEdge);
            cols = gridCols;
            rows = gridRows;
            totalSlots = count;
        } catch (Throwable ex) {
            Log.warn("[detuned-string] Ice highlight-band sampler skipped: @", ex.getMessage());
            dispose();
            builtRevision = revision;
        } finally {
            Draw.reset();
            Draw.scl(xs, ys);
            Draw.z(savedZ);
            Draw.blend(savedBlend);
            savedBlend.apply();
            Draw.proj(savedProj);
            if (fbo != null) fbo.dispose();
            if (atlas != null) atlas.dispose();
        }
    }

    private static void fillUniformSlot(int slotIndex, int gridCols, int glossByte, int cutByte, Pixmap out) {
        int ox = (slotIndex % gridCols) * tilePixels;
        int oy = (slotIndex / gridCols) * tilePixels;
        int rgba = (glossByte << 16) | (cutByte << 8) | 255;
        for (int y = 0; y < tilePixels; y++) {
            for (int x = 0; x < tilePixels; x++) {
                out.set(ox + x, oy + y, rgba);
            }
        }
    }

    private static void bakeVariant(TextureRegion region, boolean directMask, int slotIndex, int gridCols,
                                    int glossByte, int cutByte, Pixmap out) {
        if (region == null || !region.found()) {
            fillUniformSlot(slotIndex, gridCols, glossByte, cutByte, out);
            return;
        }
        Gl.clearColor(0f, 0f, 0f, 0f);
        Gl.clear(Gl.colorBufferBit);
        Draw.reset();
        Draw.blend(Blending.disabled);
        Draw.rect(region, tilePixels * 0.5f, tilePixels * 0.5f, tilePixels, tilePixels);
        Draw.flush();
        // flipY=false preserves bottom-to-top world Y so shader cell.y samples the exact drawn row.
        Pixmap captured = ScreenUtils.getFrameBufferPixmap(0, 0, tilePixels, tilePixels, false);
        try {
            int ox = (slotIndex % gridCols) * tilePixels;
            int oy = (slotIndex / gridCols) * tilePixels;
            if (directMask) {
                for (int y = 0; y < tilePixels; y++) {
                    for (int x = 0; x < tilePixels; x++) {
                        int rgba = captured.get(x, y);
                        float r = ((rgba >>> 24) & 255) / 255f;
                        float g = ((rgba >>> 16) & 255) / 255f;
                        float b = ((rgba >>> 8) & 255) / 255f;
                        float a = (rgba & 255) / 255f;
                        int bandByte = Math.round(Mathf.clamp((0.299f * r + 0.587f * g + 0.114f * b) * a) * 255f);
                        out.set(ox + x, oy + y, (bandByte << 24) | (glossByte << 16) | (cutByte << 8) | 255);
                    }
                }
                return;
            }
            float[] lum = new float[tilePixels * tilePixels];
            float minL = 1f, maxL = 0f;
            for (int y = 0; y < tilePixels; y++) {
                for (int x = 0; x < tilePixels; x++) {
                    int rgba = captured.get(x, y);
                    float r = ((rgba >>> 24) & 255) / 255f;
                    float g = ((rgba >>> 16) & 255) / 255f;
                    float b = ((rgba >>> 8) & 255) / 255f;
                    float l = 0.299f * r + 0.587f * g + 0.114f * b;
                    lum[y * tilePixels + x] = l;
                    if (l < minL) minL = l;
                    if (l > maxL) maxL = l;
                }
            }
            float span = maxL - minL;
            if (span < 0.04f) {
                fillUniformSlot(slotIndex, gridCols, glossByte, cutByte, out);
                return;
            }
            float mid = (minL + maxL) * 0.5f;
            float lo = mid - span * 0.15f;
            float hi = mid + span * 0.15f;
            for (int y = 0; y < tilePixels; y++) {
                for (int x = 0; x < tilePixels; x++) {
                    float t = Mathf.clamp((lum[y * tilePixels + x] - lo) / (hi - lo));
                    float band = t * t * (3f - 2f * t);
                    int bandByte = Math.round(band * 255f);
                    out.set(ox + x, oy + y, (bandByte << 24) | (glossByte << 16) | (cutByte << 8) | 255);
                }
            }
        } finally {
            captured.dispose();
        }
    }
}
