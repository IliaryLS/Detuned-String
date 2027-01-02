package detunedstring.graphics;

import arc.graphics.Gl;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.Texture.TextureWrap;
import arc.graphics.gl.Shader;
import arc.util.Log;
import mindustry.game.Team;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/**
 * Exact 2D Euclidean distance field for static natural terrain walls (StaticWall / cliffs),
 * synchronized with vanilla Mindustry's terrain-wall shadow lifecycle (WorldLoadEvent and
 * TileChangeEvent / recacheWall) so frequent building edits never rebuild it.
 */
final class WaterTerrainSdf {
    private static final int inf = 1_000_000_000;
    private Texture texture;
    private int x0, y0, width, height;
    private boolean dirty = true, built, hasTerrain, fogged, failed;
    private Team fogTeam;
    private int[] dist2 = new int[0];
    private int[] rowBuf = new int[0];
    private int[] colF = new int[0];
    private int[] hullV = new int[0];
    private float[] hullZ = new float[0];
    private byte[] heights = new byte[0];
    int rebuilds;

    static boolean isTerrainWall(Tile t) {
        if (t == null || t.build != null) return false;
        var b = t.block();
        return b.solid && b.obstructsLight && !b.privileged;
    }

    /** Folded into vanilla BlockRenderer.reload() -> WorldLoadEvent. */
    void onWorldLoad() {
        dirty = true;
    }

    /** Folded into vanilla Tile.setBlock() -> recacheWall() pre/post hooks. */
    void onTilePreChange(Tile t) {
        if (isTerrainWall(t)) dirty = true;
    }

    void onTileChange(Tile t) {
        if (isTerrainWall(t)) dirty = true;
    }

    /** Only fog transitions on actual natural terrain tiles invalidate the terrain SDF. */
    void onFogTile(Tile t) {
        if (isTerrainWall(t)) dirty = true;
    }

    boolean hasTerrain() {
        return !failed && hasTerrain && texture != null;
    }

    boolean ensure(Team viewer, WaterRayFog fog, int viewX0, int viewY0, int viewX1, int viewY1) {
        if (failed) return false;
        int worldW = world.width(), worldH = world.height();
        if (worldW <= 0 || worldH <= 0) {
            hasTerrain = false;
            return false;
        }
        boolean useFog = state.rules.fog;
        boolean fullWorld = !useFog && worldW <= maxTextureSize && worldH <= maxTextureSize;
        int targetX0 = fullWorld ? 0 : viewX0;
        int targetY0 = fullWorld ? 0 : viewY0;
        int targetW = fullWorld ? worldW : Math.max(0, viewX1 - viewX0);
        int targetH = fullWorld ? worldH : Math.max(0, viewY1 - viewY0);
        if (targetW <= 0 || targetH <= 0 || targetW > maxTextureSize || targetH > maxTextureSize) {
            hasTerrain = false;
            return false;
        }
        if (!dirty && built && x0 == targetX0 && y0 == targetY0 && width == targetW && height == targetH
            && fogged == useFog && (!useFog || fogTeam == viewer)) {
            return false;
        }
        x0 = targetX0;
        y0 = targetY0;
        width = targetW;
        height = targetH;
        fogged = useFog;
        fogTeam = viewer;
        dirty = false;
        built = true;
        return rebuild(viewer, fog);
    }

    private boolean rebuild(Team viewer, WaterRayFog fog) {
        boolean prevTerrain = hasTerrain;
        int size = width * height;
        if (dist2.length < size) dist2 = new int[size];
        if (heights.length < size) heights = new byte[size];
        if (rowBuf.length < width) rowBuf = new int[width];
        if (colF.length < height) colF = new int[height];
        if (hullV.length < height) hullV = new int[height];
        if (hullZ.length < height + 1) hullZ = new float[height + 1];

        boolean any = false;
        // Pass 1: exact 1D squared X-distance per row + natural terrain height capture.
        for (int j = 0; j < height; j++) {
            int rowOff = j * width;
            int wy = y0 + j;
            int d = inf;
            for (int i = 0; i < width; i++) {
                Tile t = world.tile(x0 + i, wy);
                boolean solid = isTerrainWall(t) && (!fogged || fog.visible(viewer, t.x, t.y));
                if (solid) {
                    int h = Math.max(80, Sunlight.heightVisible(t));
                    heights[rowOff + i] = (byte)h;
                    d = 0;
                    any = true;
                } else {
                    heights[rowOff + i] = 0;
                    if (d < inf) d++;
                }
                rowBuf[i] = d;
            }
            d = inf;
            for (int i = width - 1; i >= 0; i--) {
                if (heights[rowOff + i] != 0) {
                    d = 0;
                } else if (d < inf) {
                    d++;
                }
                int m = Math.min(rowBuf[i], d);
                dist2[rowOff + i] = m >= 30000 ? inf : m * m;
            }
        }

        hasTerrain = any;
        rebuilds++;
        if (!any) {
            if (texture != null) {
                texture.dispose();
                texture = null;
            }
            return prevTerrain;
        }

        // Pass 2: exact Felzenszwalb-Huttenlocher 1D squared-distance envelope per column.
        for (int i = 0; i < width; i++) {
            for (int j = 0; j < height; j++) {
                colF[j] = dist2[j * width + i];
            }
            int k = 0;
            hullV[0] = 0;
            hullZ[0] = Float.NEGATIVE_INFINITY;
            hullZ[1] = Float.POSITIVE_INFINITY;
            for (int q = 1; q < height; q++) {
                int fq = colF[q];
                if (fq >= inf) continue;
                if (colF[hullV[0]] >= inf) {
                    hullV[0] = q;
                    hullZ[0] = Float.NEGATIVE_INFINITY;
                    hullZ[1] = Float.POSITIVE_INFINITY;
                    k = 0;
                    continue;
                }
                float s;
                while (true) {
                    int vk = hullV[k];
                    s = (float)(((long)fq + (long)q * q) - ((long)colF[vk] + (long)vk * vk)) / (2f * (q - vk));
                    if (s <= hullZ[k]) {
                        k--;
                    } else {
                        break;
                    }
                }
                k++;
                hullV[k] = q;
                hullZ[k] = s;
                hullZ[k + 1] = Float.POSITIVE_INFINITY;
            }
            if (colF[hullV[0]] >= inf) {
                for (int j = 0; j < height; j++) dist2[j * width + i] = inf;
            } else {
                k = 0;
                for (int j = 0; j < height; j++) {
                    while (hullZ[k + 1] < j) k++;
                    int vk = hullV[k];
                    int dy = j - vk;
                    dist2[j * width + i] = dy * dy + colF[vk];
                }
            }
        }

        // Pack into nearest-filtered RGBA8:
        // R = strict lower-bound safe sphere-trace step (quarter-tile units, 0..63.75 tiles)
        // A = natural terrain roof height byte (0 = open/fogged, 80..200 = height * 100)
        Pixmap pm = null;
        try {
            pm = new Pixmap(width, height);
            for (int j = 0; j < height; j++) {
                int rowOff = j * width;
                for (int i = 0; i < width; i++) {
                    int hByte = heights[rowOff + i] & 255;
                    int stepByte;
                    if (hByte > 0) {
                        stepByte = 0;
                    } else {
                        int d2 = dist2[rowOff + i];
                        if (d2 >= inf) {
                            stepByte = 255;
                        } else {
                            // Any point inside cell (i,j) and any point inside nearest wall cell
                            // are separated by at least sqrt(d2) - sqrt(2). Floor strictly below.
                            double safe = Math.sqrt(d2) - 1.42;
                            stepByte = safe <= 0.0 ? 0 : Math.min(255, (int)Math.floor(safe * 4.0));
                        }
                    }
                    pm.set(i, j, (stepByte << 24) | hByte);
                }
            }
            if (texture != null && texture.width == width && texture.height == height) {
                texture.draw(pm, 0, 0);
            } else {
                if (texture != null) texture.dispose();
                texture = new Texture(pm);
                texture.setFilter(TextureFilter.nearest, TextureFilter.nearest);
                texture.setWrap(TextureWrap.clampToEdge, TextureWrap.clampToEdge);
            }
        } catch (RuntimeException ex) {
            failed = true;
            dispose();
            Log.warn("[detuned-string] Natural terrain SDF unavailable: @", ex.getMessage());
        } finally {
            if (pm != null) pm.dispose();
        }
        return true;
    }

    void uniforms(Shader shader, int unit, int maskX0, int maskY0, boolean hasBuildings) {
        boolean active = hasTerrain();
        shader.setUniformf("u_rayFlags", active ? 1f : 0f, hasBuildings ? 1f : 0f);
        if (active) {
            texture.bind(unit);
            Gl.activeTexture(Gl.texture0);
            shader.setUniformi("u_terrain", unit);
            shader.setUniformf("u_terrainGrid", maskX0 - x0, maskY0 - y0, 1f / width, 1f / height);
        } else {
            shader.setUniformf("u_terrainGrid", 0f, 0f, 0f, 0f);
        }
    }

    void clear() {
        dirty = true;
        built = false;
        hasTerrain = false;
        fogTeam = null;
        if (texture != null) {
            texture.dispose();
            texture = null;
        }
    }

    void dispose() {
        clear();
        dist2 = rowBuf = colF = hullV = new int[0];
        hullZ = new float[0];
        heights = new byte[0];
    }
}
