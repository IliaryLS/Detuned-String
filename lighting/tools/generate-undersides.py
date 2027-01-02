#!/usr/bin/env python3
"""
Generate Mindustry-style flat underside sprites (<unit>-underside.png) directly from unit sprites.

Usage:
  # Regenerate all 22 built-in vanilla aircraft undersides from a Mindustry v160.8 assets JAR:
  python lighting/tools/generate-undersides.py --vanilla-jar /path/to/mindustry-assets.jar

  # Generate a flat underside for any mod aircraft sprite (or directory of PNGs):
  python lighting/tools/generate-undersides.py --input path/to/my-plane.png --output path/to/my-plane-underside.png
  python lighting/tools/generate-undersides.py --input path/to/units_dir --output path/to/out_dir --palette auto
"""
import argparse
import io
import os
import zipfile
import numpy as np
from PIL import Image

# Restrained 4-tone flat underside palettes (outline + 3 flat belly steps)
SERP_PALETTE = (
    np.array([86, 86, 102], dtype=np.uint8),     # #565666 outline
    np.array([110, 112, 128], dtype=np.uint8),   # #6e7080 recessed belly plate
    np.array([134, 136, 148], dtype=np.uint8),   # #868894 calm flat belly skin
    np.array([152, 154, 164], dtype=np.uint8),   # #989aa4 outer bevel / structural plate
)

EREK_PALETTE = (
    np.array([45, 47, 57], dtype=np.uint8),      # #2d2f39 outline
    np.array([74, 75, 83], dtype=np.uint8),      # #4a4b53 recessed alloy plate
    np.array([92, 94, 106], dtype=np.uint8),     # #5c5e6a calm flat belly alloy
    np.array([110, 112, 128], dtype=np.uint8),   # #6e7080 outer bevel / structural plate
)

VANILLA_AIRCRAFT = [
    ("flare", "serp_atk"),
    ("horizon", "serp_atk"),
    ("zenith", "serp_zenith"),
    ("antumbra", "serp_atk"),
    ("eclipse", "serp_atk"),
    ("mono", "serp_sup"),
    ("poly", "serp_sup"),
    ("mega", "serp_sup"),
    ("quad", "serp_sup"),
    ("oct", "serp_sup"),
    ("alpha", "serp_core"),
    ("beta", "serp_core"),
    ("gamma", "serp_core"),
    ("avert", "erek_air"),
    ("obviate", "erek_obviate"),
    ("quell", "erek_air"),
    ("disrupt", "erek_air"),
    ("evoke", "erek_core"),
    ("incite", "erek_core"),
    ("emanate", "erek_core"),
    ("manifold", "erek_core"),
    ("assembly-drone", "erek_core"),
]


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / max(1e-6, (e1 - e0)), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def edt_inside(mask):
    """Exact 2D Euclidean distance transform to nearest False pixel in pure NumPy."""
    h, w = mask.shape
    inf = float(h * h + w * w + 1)
    f = np.where(mask, inf, 0.0).astype(np.float64)

    def edt_1d(arr):
        n = arr.shape[0]
        v = np.zeros(n, dtype=np.int32)
        z = np.zeros(n + 1, dtype=np.float64)
        k = 0
        v[0] = 0
        z[0] = -1e20
        z[1] = 1e20
        for q in range(1, n):
            while True:
                r = v[k]
                s = ((arr[q] + q * q) - (arr[r] + r * r)) / (2.0 * q - 2.0 * r)
                if s <= z[k]:
                    k -= 1
                else:
                    break
            k += 1
            v[k] = q
            z[k] = s
            z[k + 1] = 1e20
        out = np.empty(n, dtype=np.float64)
        k = 0
        for q in range(n):
            while z[k + 1] < q:
                k += 1
            r = v[k]
            out[q] = (q - r) * (q - r) + arr[r]
        return out

    d1 = np.empty_like(f)
    for x in range(w):
        d1[:, x] = edt_1d(f[:, x])
    d2 = np.empty_like(f)
    for y in range(h):
        d2[y, :] = edt_1d(d1[y, :])
    return np.sqrt(d2)


def box_mean(field, mask, radius):
    if radius <= 0:
        return field.copy()
    f_val = np.where(mask, field, 0.0).astype(np.float64)
    m_val = mask.astype(np.float64)

    def box_sum(a, r):
        pa = np.pad(a, ((r + 1, r), (r + 1, r)), mode="constant", constant_values=0.0)
        cs = pa.cumsum(axis=0).cumsum(axis=1)
        return (
            cs[2 * r + 1:, 2 * r + 1:]
            - cs[:-2 * r - 1, 2 * r + 1:]
            - cs[2 * r + 1:, :-2 * r - 1]
            + cs[:-2 * r - 1, :-2 * r - 1]
        )

    s_f = box_sum(f_val, radius)
    s_m = box_sum(m_val, radius)
    return np.where(s_m > 0.5, s_f / np.maximum(s_m, 1e-6), field).astype(np.float32)


def detect_palette(arr):
    alpha = arr[:, :, 3] >= 128
    if not np.any(alpha):
        return "serpulo"
    rgb = arr[alpha][:, :3].astype(np.float32) / 255.0
    lum = 0.299 * rgb[:, 0] + 0.587 * rgb[:, 1] + 0.114 * rgb[:, 2]
    # Erekir dark alloy sprites have significantly darker outline/median luminance than Serpulo steel.
    return "erekir" if float(np.percentile(lum, 18)) < 0.26 else "serpulo"


def build_flat_underside(src_im, kind="auto", mirror=True):
    """Generate a calm, flat 4-tone underside sprite from a top-down Mindustry aircraft PNG."""
    arr = np.array(src_im.convert("RGBA"), dtype=np.uint8)
    h, w, _ = arr.shape
    out = arr.copy()

    half = w // 2
    if mirror:
        if w % 2 == 0:
            out[:, half:] = out[:, half - 1::-1]
        else:
            out[:, half + 1:] = out[:, half - 1::-1]

    if kind == "auto":
        kind = "erek_auto" if detect_palette(out) == "erekir" else "serp_auto"
    elif kind == "serpulo":
        kind = "serp_auto"
    elif kind == "erekir":
        kind = "erek_auto"

    is_erekir = kind.startswith("erek")
    c_out, c_dark, c_flat, c_mid = EREK_PALETTE if is_erekir else SERP_PALETTE

    alpha = out[:, :, 3] >= 128
    rgb = out[:, :, :3].astype(np.float32)
    r, g, b = rgb[:, :, 0], rgb[:, :, 1], rgb[:, :, 2]
    mx = np.maximum(np.maximum(r, g), b)
    mn = np.minimum(np.minimum(r, g), b)
    chroma = (mx - mn) / 255.0
    lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0

    dist = edt_inside(alpha)
    outline_g_thresh = 62.0 if is_erekir else 95.0
    outline_max_dist = max(3.2, min(w, h) * 0.045)
    is_paint_rough = alpha & (chroma > 0.11)
    is_outline = alpha & (
        (dist <= 2.2)
        | ((dist <= outline_max_dist) & (~is_paint_rough) & (g < outline_g_thresh))
    )
    interior = alpha & (~is_outline)

    if kind in ("serp_atk", "serp_zenith", "serp_core"):
        is_paint = interior & (((r - b) > 16.0) | ((chroma > 0.11) & (r > b + 8.0)))
    elif kind == "serp_sup":
        is_paint = interior & (((g - np.maximum(r, b)) > 10.0) | ((g - r) > 14.0) | (chroma > 0.11))
    elif kind == "erek_obviate":
        is_paint = interior & (((r - b) > 16.0) | ((b - g) > 12.0) | (chroma > 0.11))
    elif kind == "erek_air":
        is_paint = interior & (((b - g) > 12.0) | ((r - b) > 16.0) | (chroma > 0.11))
    elif kind == "erek_core":
        is_paint = interior & (((r - b) > 14.0) | ((chroma > 0.11) & (r > b + 8.0)))
    else:
        is_paint = interior & (chroma > 0.11)

    neutral_target = 0.36 if is_erekir else 0.50
    base_lum = np.where(is_paint, neutral_target, lum)
    deep_crevice = interior & (dist > outline_max_dist + 2.0) & (base_lum < (0.28 if is_erekir else 0.41))
    base_lum = np.where(deep_crevice, neutral_target, base_lum)

    dim = min(w, h)
    if dim <= 60:
        flat_r = 1
    elif dim <= 105:
        flat_r = 2
    elif dim <= 155:
        flat_r = 3
    elif dim <= 230:
        flat_r = 5
    else:
        flat_r = 7

    smooth_lum = box_mean(base_lum, interior, flat_r)
    blend_flat = smoothstep(outline_max_dist, outline_max_dist + max(4.0, flat_r * 1.8), dist)
    if dim >= 160:
        blend_flat = np.clip(blend_flat * 1.15 + 0.25, 0.0, 1.0)
    flat_lum = base_lum * (1.0 - blend_flat) + smooth_lum * blend_flat

    t_dark, t_mid = (0.345, 0.485) if is_erekir else (0.505, 0.635)
    lvl = np.full((h, w), 1, dtype=np.int32)
    lvl = np.where(flat_lum < t_dark, 0, lvl)
    lvl = np.where(flat_lum >= t_mid, 2, lvl)

    yy, xx = np.mgrid[0:h, 0:w]
    adx = np.abs(xx - (w - 1) * 0.5)

    if kind == "serp_zenith":
        dy_w = np.abs(yy - 61)
        bay_hex = interior & (yy >= 48) & (yy <= 73) & (adx <= 14) & ((adx + dy_w) <= 20)
        bay_in = interior & (yy >= 52) & (yy <= 69) & (adx <= 9) & ((adx + dy_w) <= 13)
        spine = interior & (yy >= 44) & (yy <= 76) & (adx <= 2.5)
        lvl = np.where(bay_hex, 1, lvl)
        lvl = np.where(bay_in, 0, lvl)
        lvl = np.where(spine, 2, lvl)
    else:
        center_paint = is_paint & (adx <= max(3.0, w * 0.14))
        if np.any(center_paint) and dim <= 120:
            py_vals = yy[center_paint]
            y_min, y_max = int(py_vals.min()), int(py_vals.max())
            y_mid = 0.5 * (y_min + y_max)
            dy_c = np.abs(yy - y_mid)
            lvl = np.where(is_paint, 0, lvl)
            keel_w = max(1.5, min(3.0, w * 0.04))
            lvl = np.where(is_paint & (adx <= keel_w) & (dy_c <= max(3.0, (y_max - y_min) * 0.40)), 1, lvl)

    for _ in range(2 if dim >= 160 else 1):
        c0 = box_mean((lvl == 0).astype(np.float32), interior, 1)
        c1 = box_mean((lvl == 1).astype(np.float32), interior, 1)
        c2 = box_mean((lvl == 2).astype(np.float32), interior, 1)
        stacked = np.stack([c0, c1, c2], axis=0)
        maj = np.argmax(stacked, axis=0).astype(np.int32)
        lvl = np.where(interior & (np.max(stacked, axis=0) >= 0.56), maj, lvl)

    if mirror:
        if w % 2 == 0:
            lvl[:, half:] = lvl[:, half - 1::-1]
        else:
            lvl[:, half + 1:] = lvl[:, half - 1::-1]

    pal = np.stack([c_dark, c_flat, c_mid], axis=0)
    res = np.zeros((h, w, 4), dtype=np.uint8)
    res[:, :, :3] = pal[lvl]
    res[is_outline, :3] = c_out
    res[:, :, 3] = np.where(alpha, 255, 0).astype(np.uint8)
    if mirror:
        if w % 2 == 0:
            res[:, half:] = res[:, half - 1::-1]
        else:
            res[:, half + 1:] = res[:, half - 1::-1]
    res[~alpha] = 0
    return Image.fromarray(res, mode="RGBA")


def main():
    parser = argparse.ArgumentParser(description="Generate flat Mindustry aircraft underside sprites.")
    parser.add_argument("--vanilla-jar", help="Path to Mindustry v160.8 assets JAR for the 22 vanilla aircraft")
    parser.add_argument("--input", help="Input sprite PNG or directory of PNGs")
    parser.add_argument("--output", help="Output PNG path or output directory (defaults to lighting/assets/sprites for --vanilla-jar)")
    parser.add_argument("--palette", choices=["auto", "serpulo", "erekir"], default="auto")
    parser.add_argument("--no-mirror", action="store_true", help="Disable bilateral left-right symmetry")
    args = parser.parse_args()

    if args.vanilla_jar:
        out_dir = args.output or os.path.join(os.path.dirname(os.path.dirname(__file__)), "assets", "sprites")
        os.makedirs(out_dir, exist_ok=True)
        with zipfile.ZipFile(args.vanilla_jar) as zf:
            for name, kind in VANILLA_AIRCRAFT:
                src_entry = (
                    f"assets-raw/sprites/generated/unit-{name}-full.png"
                    if kind == "erek_obviate"
                    else f"assets-raw/sprites/generated/{name}.png"
                )
                im = Image.open(io.BytesIO(zf.read(src_entry)))
                out_im = build_flat_underside(im, kind=kind, mirror=not args.no_mirror)
                out_path = os.path.join(out_dir, f"{name}-underside.png")
                out_im.save(out_path, optimize=True)
                print(f"[OK] {out_path} ({out_im.width}x{out_im.height})")
        return

    if not args.input:
        parser.error("Provide either --vanilla-jar or --input")

    if os.path.isdir(args.input):
        out_dir = args.output or args.input
        os.makedirs(out_dir, exist_ok=True)
        for fn in sorted(os.listdir(args.input)):
            if not fn.endswith(".png") or fn.endswith("-underside.png") or fn.endswith("-underside-shadow.png"):
                continue
            src_path = os.path.join(args.input, fn)
            out_path = os.path.join(out_dir, fn[:-4] + "-underside.png")
            out_im = build_flat_underside(Image.open(src_path), kind=args.palette, mirror=not args.no_mirror)
            out_im.save(out_path, optimize=True)
            print(f"[OK] {out_path} ({out_im.width}x{out_im.height})")
    else:
        out_path = args.output or (os.path.splitext(args.input)[0] + "-underside.png")
        os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
        out_im = build_flat_underside(Image.open(args.input), kind=args.palette, mirror=not args.no_mirror)
        out_im.save(out_path, optimize=True)
        print(f"[OK] {out_path} ({out_im.width}x{out_im.height})")


if __name__ == "__main__":
    main()
