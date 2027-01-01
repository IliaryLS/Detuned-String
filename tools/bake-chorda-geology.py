"""Pack Age of Tides geology_v14 for Chorda. Requires Python 3 and NumPy.

    python tools/bake-chorda-geology.py path/to/geology.npz [--check]

The big-endian header is height (u16), width (u16), modern sea level (f32).
The remaining float32 samples retain the original elevation datum. Rows go
south to north, with longitude increasing west to east within each row.
"""

import argparse
import gzip
import hashlib
import io
import struct
from pathlib import Path

import numpy as np


DEFAULT_OUTPUT = Path(__file__).resolve().parents[1] / "assets/planets/tideworld-geo.bin.gz"
HEIGHT, WIDTH = 720, 1440
SEA_LEVEL = 600.0


def read_grid(source: Path) -> bytes:
    with np.load(source, allow_pickle=False) as data:
        for key, count, start in (("latitude", HEIGHT, -90), ("longitude", WIDTH, -180)):
            centers = start + (np.arange(count) + 0.5) * 0.25
            if not np.array_equal(data[key], centers):
                raise ValueError(f"{key} must contain {count} increasing 0.25° cell centers")
        level = data["sea_level_modern_m"]
        if level.shape != () or level.item() != SEA_LEVEL:
            raise ValueError("expected modern sea level of +600 m")
        elevation = data["elevation_m"]
        if elevation.shape != (HEIGHT, WIDTH) or elevation.dtype.str[1:] != "f4":
            raise ValueError("expected elevation_m as a 720 × 1440 float32 array")
        if not np.isfinite(elevation).all():
            raise ValueError("elevation_m contains a non-finite value")
        header = struct.pack(">HHf", HEIGHT, WIDTH, level.item())
        return header + elevation.astype(">f4", copy=False).tobytes(order="C")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("source", type=Path, help="geology_v14/geology.npz")
    parser.add_argument("-o", "--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--check", action="store_true", help="compare every uncompressed byte without writing")
    args = parser.parse_args()
    if args.output.resolve() == args.source.resolve():
        parser.error("output must differ from input")
    raw = read_grid(args.source)
    if not args.check:
        buf = io.BytesIO()
        # Exclude the local filename and timestamp from the gzip header.
        with gzip.GzipFile(filename="", mode="wb", fileobj=buf, compresslevel=9, mtime=0) as stream:
            stream.write(raw)
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_bytes(buf.getvalue())
    packed = args.output.read_bytes()
    if gzip.decompress(packed) != raw:
        parser.error("decompressed header or elevation samples do not match the source grid")
    print(f"{HEIGHT} × {WIDTH} samples, modern sea level +{SEA_LEVEL:g} m")
    for label, payload in (("raw", raw), ("gzip", packed)):
        print(f"{label} {len(payload)} bytes SHA-256 {hashlib.sha256(payload).hexdigest()}")


if __name__ == "__main__":
    main()
