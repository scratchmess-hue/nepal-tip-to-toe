#!/usr/bin/env python3
"""Extract Nepal regional EGM96 15-arcminute geoid undulation grid from official NGA/OSGeo egm96_15.gtx.

GTX Binary Specification (NOAA VDatum / PROJ):
  - Header (40 bytes, big-endian):
      float64 lower_lat_deg   (-90.0)
      float64 lower_lon_deg   (-180.0 or 0.0)
      float64 delta_lat_deg   (0.25)
      float64 delta_lon_deg   (0.25)
      int32   n_rows          (721)
      int32   n_cols          (1441)
  - Payload: n_rows * n_cols big-endian float32 geoid heights N in meters (south-to-north, west-to-east).
  - Orthometric MSL elevation: H_msl = h_ellipsoidal_wgs84 - N(lat, lon).

Output format (egm96_nepal_15m.bin, big-endian):
  - Magic: b"EGM96NP1" (8 bytes)
  - Header (40 bytes): float64 lat_min, float64 lon_min, float64 d_lat, float64 d_lon, int32 n_rows, int32 n_cols
  - Payload: n_rows * n_cols big-endian float32 geoid heights N (meters)
  - Trailing SHA-256 digest of header+payload (32 bytes)
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import struct
from pathlib import Path

MAGIC = b"EGM96NP1"

# Nepal + generous buffer for bilinear interpolation near borders (25.0..32.0 N, 79.0..89.0 E)
SUBSET_LAT_MIN = 25.0
SUBSET_LAT_MAX = 32.0
SUBSET_LON_MIN = 79.0
SUBSET_LON_MAX = 89.0


def load_gtx(gtx_path: Path) -> tuple[float, float, float, float, int, int, list[float]]:
    raw = gtx_path.read_bytes()
    if len(raw) < 40:
        raise ValueError(f"GTX file too small: {gtx_path}")
    lat0, lon0, dlat, dlon, nrows, ncols = struct.unpack(">ddddii", raw[:40])
    expected_bytes = 40 + nrows * ncols * 4
    if len(raw) != expected_bytes:
        raise ValueError(
            f"GTX size mismatch: got {len(raw)} bytes, expected {expected_bytes} "
            f"(nrows={nrows}, ncols={ncols})"
        )
    vals = list(struct.unpack(f">{nrows * ncols}f", raw[40:]))
    return lat0, lon0, dlat, dlon, nrows, ncols, vals


def _sample_grid(
    lat0: float,
    lon0: float,
    dlat: float,
    dlon: float,
    nrows: int,
    ncols: int,
    vals: list[float],
    lat: float,
    lon: float,
) -> float:
    # Wrap longitude into grid domain
    q_lon = lon
    if q_lon < lon0:
        q_lon += 360.0
    elif q_lon > lon0 + (ncols - 1) * dlon:
        q_lon -= 360.0

    r_f = (lat - lat0) / dlat
    c_f = (q_lon - lon0) / dlon
    r0 = max(0, min(nrows - 2, int(math.floor(r_f))))
    c0 = max(0, min(ncols - 2, int(math.floor(c_f))))
    dr = r_f - r0
    dc = c_f - c0

    v00 = vals[r0 * ncols + c0]
    v01 = vals[r0 * ncols + (c0 + 1)]
    v10 = vals[(r0 + 1) * ncols + c0]
    v11 = vals[(r0 + 1) * ncols + (c0 + 1)]

    return (
        v00 * (1.0 - dr) * (1.0 - dc)
        + v01 * (1.0 - dr) * dc
        + v10 * dr * (1.0 - dc)
        + v11 * dr * dc
    )


def extract_nepal_subset(gtx_path: Path, out_paths: list[Path], report_path: Path | None = None) -> dict:
    lat0, lon0, dlat, dlon, nrows, ncols, vals = load_gtx(gtx_path)
    sub_rows = int(round((SUBSET_LAT_MAX - SUBSET_LAT_MIN) / dlat)) + 1
    sub_cols = int(round((SUBSET_LON_MAX - SUBSET_LON_MIN) / dlon)) + 1

    sub_vals: list[float] = []
    for r in range(sub_rows):
        lat = SUBSET_LAT_MIN + r * dlat
        for c in range(sub_cols):
            lon = SUBSET_LON_MIN + c * dlon
            n_val = _sample_grid(lat0, lon0, dlat, dlon, nrows, ncols, vals, lat, lon)
            if not math.isfinite(n_val) or n_val < -120.0 or n_val > 100.0:
                raise ValueError(f"Invalid EGM96 undulation {n_val} at ({lat}, {lon})")
            sub_vals.append(n_val)

    header = struct.pack(">ddddii", SUBSET_LAT_MIN, SUBSET_LON_MIN, dlat, dlon, sub_rows, sub_cols)
    payload = struct.pack(f">{len(sub_vals)}f", *sub_vals)
    digest = hashlib.sha256(header + payload).digest()
    blob = MAGIC + header + payload + digest

    for out_p in out_paths:
        out_p.parent.mkdir(parents=True, exist_ok=True)
        out_p.write_bytes(blob)

    # Compute exact reference undulations at verified Nepal locations (from user Sprint 1 & Survey benchmarks)
    benchmarks = {
        "Bhairahawa_Sunauli_GND01": (27.5065, 83.4500),
        "Pokhara_Hub_GND02": (28.2096, 83.9856),
        "Jomsom_Mustang_GND05": (28.7807, 83.7230),
        "Lo_Manthang_GND08": (29.1833, 83.9583),
        "Korala_Pass_GND09": (29.3275, 83.9917),
        "Imja_Tsho_GLOF02": (27.8994, 86.9250),
        "Sagarmatha_Everest_Summit": (27.9881, 86.9250),
        "Kechana_Lowland_Koshi": (26.4017, 87.9775),
    }
    bench_out = {}
    for name, (blat, blon) in benchmarks.items():
        n_full = _sample_grid(lat0, lon0, dlat, dlon, nrows, ncols, vals, blat, blon)
        n_sub = _sample_grid(
            SUBSET_LAT_MIN, SUBSET_LON_MIN, dlat, dlon, sub_rows, sub_cols, sub_vals, blat, blon
        )
        assert abs(n_full - n_sub) < 1e-5, f"Subset mismatch at {name}: {n_full} vs {n_sub}"
        bench_out[name] = {
            "lat": blat,
            "lon": blon,
            "egm96_undulation_m": round(n_sub, 4),
        }

    summary = {
        "source_file": str(gtx_path),
        "source_sha256": hashlib.sha256(gtx_path.read_bytes()).hexdigest(),
        "subset_bounds": {
            "lat_min": SUBSET_LAT_MIN,
            "lat_max": SUBSET_LAT_MAX,
            "lon_min": SUBSET_LON_MIN,
            "lon_max": SUBSET_LON_MAX,
            "delta_deg": dlat,
            "rows": sub_rows,
            "cols": sub_cols,
        },
        "output_bytes": len(blob),
        "payload_sha256": digest.hex(),
        "benchmarks": bench_out,
    }
    if report_path:
        report_path.parent.mkdir(parents=True, exist_ok=True)
        report_path.write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


def main() -> None:
    parser = argparse.ArgumentParser(description="Extract Nepal EGM96 15' geoid grid from official GTX.")
    parser.add_argument("--gtx", type=Path, required=True)
    parser.add_argument("--out", type=Path, nargs="+", required=True)
    parser.add_argument("--report", type=Path, default=None)
    args = parser.parse_args()
    summary = extract_nepal_subset(args.gtx, args.out, args.report)
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
