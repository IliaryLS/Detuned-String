package detunedstring.graphics;

import arc.graphics.Pixmap;
import arc.graphics.g2d.PixmapRegion;

import java.util.Arrays;

/**
 * Automatically generates a flat, four-tone underside Pixmap directly from a unit's
 * atlas sprite, following the same runtime Pixmap-generation pattern as vanilla outlines.
 */
final class WaterUndersideGenerator {
    // Restrained four-tone underside palettes (RGBA8888): outline, recessed belly, flat skin, outer bevel.
    private static final int[] serpulo = {
        rgba(86, 86, 102),
        rgba(110, 112, 128),
        rgba(134, 136, 148),
        rgba(152, 154, 164)
    };
    private static final int[] erekir = {
        rgba(45, 47, 57),
        rgba(74, 75, 83),
        rgba(92, 94, 106),
        rgba(110, 112, 128)
    };

    private WaterUndersideGenerator() {}

    private static int rgba(int r, int g, int b) {
        return (r << 24) | (g << 16) | (b << 8) | 0xff;
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / Math.max(1e-5f, e1 - e0)));
        return t * t * (3f - 2f * t);
    }

    /** Generates a flat underside Pixmap of identical dimensions to {@code src}. Caller owns disposal. */
    static Pixmap generate(PixmapRegion src) {
        int w = src.width, h = src.height;
        int n = w * h;
        int[] raw = new int[n];
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) raw[row + x] = src.getRaw(x, y);
        }

        // Preserve asymmetric sprites as-is; enforce clean bilateral symmetry when already nearly symmetric.
        int inter = 0, union = 0;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                boolean a = (raw[row + x] & 0xff) >= 128;
                boolean b = (raw[row + (w - 1 - x)] & 0xff) >= 128;
                if (a && b) inter++;
                if (a || b) union++;
            }
        }
        boolean mirror = union > 0 && (float)inter / union >= 0.85f;
        if (mirror) {
            int half = w / 2;
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < half; x++) {
                    raw[row + (w - 1 - x)] = raw[row + x];
                }
            }
        }

        boolean[] alpha = new boolean[n];
        float[] lum = new float[n];
        float[] chroma = new float[n];
        int[] green = new int[n];
        int[] lumHist = new int[256];
        int opaqueCount = 0;

        for (int i = 0; i < n; i++) {
            int c = raw[i];
            if ((c & 0xff) < 128) continue;
            alpha[i] = true;
            int r = (c >>> 24) & 0xff;
            int g = (c >>> 16) & 0xff;
            int b = (c >>> 8) & 0xff;
            green[i] = g;
            int mx = Math.max(r, Math.max(g, b));
            int mn = Math.min(r, Math.min(g, b));
            chroma[i] = (mx - mn) / 255f;
            float l = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
            lum[i] = l;
            lumHist[Math.min(255, Math.max(0, Math.round(l * 255f)))]++;
            opaqueCount++;
        }

        if (opaqueCount == 0) return new Pixmap(w, h);

        // Auto-detect Erekir dark alloy vs Serpulo steel from 18th-percentile luminance.
        int target = Math.max(1, Math.round(opaqueCount * 0.18f));
        int acc = 0, p18 = 128;
        for (int v = 0; v < 256; v++) {
            acc += lumHist[v];
            if (acc >= target) {
                p18 = v;
                break;
            }
        }
        boolean isErekir = (p18 / 255f) < 0.26f;
        int[] pal = isErekir ? erekir : serpulo;

        float[] dist = edtInside(alpha, w, h);
        float outlineG = isErekir ? 62f : 95f;
        float outlineMax = Math.max(3.2f, Math.min(w, h) * 0.045f);
        boolean[] outline = new boolean[n];
        boolean[] interior = new boolean[n];
        boolean[] paint = new boolean[n];

        for (int i = 0; i < n; i++) {
            if (!alpha[i]) continue;
            boolean highChroma = chroma[i] > 0.11f;
            if (dist[i] <= 2.2f || (dist[i] <= outlineMax && !highChroma && green[i] < outlineG)) {
                outline[i] = true;
            } else {
                interior[i] = true;
                paint[i] = highChroma;
            }
        }

        // Flatten dorsal paint and deep dorsal crevices into calm underside luminance.
        float neutralTarget = isErekir ? 0.36f : 0.50f;
        float creviceCut = isErekir ? 0.28f : 0.41f;
        float[] baseLum = new float[n];
        for (int i = 0; i < n; i++) {
            if (!interior[i]) continue;
            float l = paint[i] ? neutralTarget : lum[i];
            if (dist[i] > outlineMax + 2f && l < creviceCut) l = neutralTarget;
            baseLum[i] = l;
        }

        int dim = Math.min(w, h);
        int flatR = dim <= 60 ? 1 : dim <= 105 ? 2 : dim <= 155 ? 3 : dim <= 230 ? 5 : 7;
        float[] smoothLum = boxMean(baseLum, interior, w, h, flatR);

        float tDark = isErekir ? 0.345f : 0.505f;
        float tMid = isErekir ? 0.485f : 0.635f;
        byte[] lvl = new byte[n];
        float blendSpan = outlineMax + Math.max(4f, flatR * 1.8f);
        for (int i = 0; i < n; i++) {
            if (!interior[i]) continue;
            float blend = smoothstep(outlineMax, blendSpan, dist[i]);
            if (dim >= 160) blend = Math.min(1f, blend * 1.15f + 0.25f);
            float fl = baseLum[i] * (1f - blend) + smoothLum[i] * blend;
            lvl[i] = fl < tDark ? (byte)0 : (fl >= tMid ? (byte)2 : (byte)1);
        }

        // On compact units with a central canopy, unify the closed center into a calm 2-tone belly plate.
        if (dim <= 120) {
            float cx = (w - 1) * 0.5f;
            float centerBand = Math.max(3f, w * 0.14f);
            int yMin = h, yMax = -1;
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    if (paint[row + x] && Math.abs(x - cx) <= centerBand) {
                        if (y < yMin) yMin = y;
                        if (y > yMax) yMax = y;
                    }
                }
            }
            if (yMax >= yMin) {
                float yMid = 0.5f * (yMin + yMax);
                float keelW = Math.max(1.5f, Math.min(3f, w * 0.04f));
                float keelHalfY = Math.max(3f, (yMax - yMin) * 0.40f);
                for (int y = 0; y < h; y++) {
                    int row = y * w;
                    float dy = Math.abs(y - yMid);
                    for (int x = 0; x < w; x++) {
                        int idx = row + x;
                        if (!paint[idx]) continue;
                        lvl[idx] = (Math.abs(x - cx) <= keelW && dy <= keelHalfY) ? (byte)1 : (byte)0;
                    }
                }
            }
        }

        // Majority cleanup of tiny 1-2px islands so armor plates remain broad and flat.
        int passes = dim >= 160 ? 2 : 1;
        float[] c0 = new float[n], c1 = new float[n], c2 = new float[n];
        for (int p = 0; p < passes; p++) {
            for (int i = 0; i < n; i++) {
                c0[i] = interior[i] && lvl[i] == 0 ? 1f : 0f;
                c1[i] = interior[i] && lvl[i] == 1 ? 1f : 0f;
                c2[i] = interior[i] && lvl[i] == 2 ? 1f : 0f;
            }
            float[] m0 = boxMean(c0, interior, w, h, 1);
            float[] m1 = boxMean(c1, interior, w, h, 1);
            float[] m2 = boxMean(c2, interior, w, h, 1);
            for (int i = 0; i < n; i++) {
                if (!interior[i]) continue;
                float a0 = m0[i], a1 = m1[i], a2 = m2[i];
                byte best = 0;
                float maxV = a0;
                if (a1 > maxV) { maxV = a1; best = 1; }
                if (a2 > maxV) { maxV = a2; best = 2; }
                if (maxV >= 0.56f) lvl[i] = best;
            }
        }

        if (mirror) {
            int half = w / 2;
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < half; x++) {
                    lvl[row + (w - 1 - x)] = lvl[row + x];
                    outline[row + (w - 1 - x)] = outline[row + x];
                }
            }
        }

        Pixmap out = new Pixmap(w, h);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int i = row + x;
                if (!alpha[i]) continue;
                int color = outline[i] ? pal[0] : pal[1 + lvl[i]];
                out.setRaw(x, y, color);
            }
        }
        return out;
    }

    /** Exact 2D Euclidean distance to the nearest false pixel via Felzenszwalb-Huttenlocher 1D parabolic envelopes. */
    private static float[] edtInside(boolean[] mask, int w, int h) {
        int n = w * h;
        float inf = (float)(w * w + h * h + 1);
        float[] d1 = new float[n];
        int maxDim = Math.max(w, h);
        float[] line = new float[maxDim];
        float[] outLine = new float[maxDim];
        int[] v = new int[maxDim];
        float[] z = new float[maxDim + 1];

        // Columns
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) line[y] = mask[y * w + x] ? inf : 0f;
            edt1d(line, outLine, h, v, z);
            for (int y = 0; y < h; y++) d1[y * w + x] = outLine[y];
        }
        // Rows
        float[] d2 = new float[n];
        for (int y = 0; y < h; y++) {
            int row = y * w;
            System.arraycopy(d1, row, line, 0, w);
            edt1d(line, outLine, w, v, z);
            for (int x = 0; x < w; x++) d2[row + x] = (float)Math.sqrt(outLine[x]);
        }
        return d2;
    }

    private static void edt1d(float[] f, float[] out, int len, int[] v, float[] z) {
        int k = 0;
        v[0] = 0;
        z[0] = -1e20f;
        z[1] = 1e20f;
        for (int q = 1; q < len; q++) {
            float fq = f[q] + (float)q * q;
            while (true) {
                int r = v[k];
                float s = (fq - (f[r] + (float)r * r)) / (2f * (q - r));
                if (s <= z[k]) {
                    k--;
                } else {
                    k++;
                    v[k] = q;
                    z[k] = s;
                    z[k + 1] = 1e20f;
                    break;
                }
            }
        }
        k = 0;
        for (int q = 0; q < len; q++) {
            while (z[k + 1] < q) k++;
            int r = v[k];
            float d = q - r;
            out[q] = d * d + f[r];
        }
    }

    /** O(1)-per-pixel masked 2D box average via summed-area tables. */
    private static float[] boxMean(float[] field, boolean[] mask, int w, int h, int r) {
        int n = w * h;
        if (r <= 0) return Arrays.copyOf(field, n);
        int sw = w + 1;
        double[] sumF = new double[sw * (h + 1)];
        int[] sumM = new int[sw * (h + 1)];
        for (int y = 0; y < h; y++) {
            double rf = 0.0;
            int rm = 0;
            int row = y * w;
            int cur = (y + 1) * sw;
            int prev = y * sw;
            for (int x = 0; x < w; x++) {
                if (mask[row + x]) {
                    rf += field[row + x];
                    rm++;
                }
                sumF[cur + x + 1] = sumF[prev + x + 1] + rf;
                sumM[cur + x + 1] = sumM[prev + x + 1] + rm;
            }
        }
        float[] out = new float[n];
        for (int y = 0; y < h; y++) {
            int y0 = Math.max(0, y - r);
            int y1 = Math.min(h, y + r + 1);
            int r0 = y0 * sw, r1 = y1 * sw;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int x0 = Math.max(0, x - r);
                int x1 = Math.min(w, x + r + 1);
                int cnt = sumM[r1 + x1] - sumM[r0 + x1] - sumM[r1 + x0] + sumM[r0 + x0];
                if (cnt > 0) {
                    double sf = sumF[r1 + x1] - sumF[r0 + x1] - sumF[r1 + x0] + sumF[r0 + x0];
                    out[row + x] = (float)(sf / cnt);
                } else {
                    out[row + x] = field[row + x];
                }
            }
        }
        return out;
    }
}
