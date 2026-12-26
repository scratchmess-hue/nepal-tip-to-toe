#!/usr/bin/env python3
"""Regional Pack Splitter & Cryptographic SHA-256 Manifest Generator for Nepal Tip-to-Toe.

Splits compiled master geospatial outputs into storage-friendly offline packs by:
  - 7 Official Provinces of Nepal (Koshi, Madhesh, Bagmati, Gandaki, Lumbini, Karnali, Sudurpashchim)
  - 8 Major Trekking & Strategic Corridors (Gandaki, Koshi, Karnali, Khumbu, Annapurna, Langtang, Dolpo, Far-West)

Every pack carries an exact SHA-256 checksum, byte size, WGS84 bounding box, feature count,
and provenance metadata so the Android Pack Manager verifies integrity before activation.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sqlite3
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

# Geographic bounding boxes [min_lon, min_lat, max_lon, max_lat] in WGS84 (EPSG:4326)
# Derived from Nepal's official administrative envelope & Himalayan valley basins (used strictly for spatial pack clipping)
PROVINCE_PACKS: dict[str, dict[str, Any]] = {
    "prov_koshi": {
        "title": "Koshi Province (Province 1)",
        "title_ne": "कोशी प्रदेश",
        "kind": "PROVINCE",
        "bbox": [86.10, 26.347, 88.201, 28.15],
        "province_match": "Koshi",
    },
    "prov_madhesh": {
        "title": "Madhesh Province",
        "title_ne": "मधेश प्रदेश",
        "kind": "PROVINCE",
        "bbox": [84.40, 26.40, 87.05, 27.35],
        "province_match": "Madhesh",
    },
    "prov_bagmati": {
        "title": "Bagmati Province",
        "title_ne": "बागमती प्रदेश",
        "kind": "PROVINCE",
        "bbox": [83.90, 26.90, 86.65, 28.45],
        "province_match": "Bagmati",
    },
    "prov_gandaki": {
        "title": "Gandaki Province",
        "title_ne": "गण्डकी प्रदेश",
        "kind": "PROVINCE",
        "bbox": [82.85, 27.42, 85.20, 29.36],
        "province_match": "Gandaki",
    },
    "prov_lumbini": {
        "title": "Lumbini Province",
        "title_ne": "लुम्बिनी प्रदेश",
        "kind": "PROVINCE",
        "bbox": [81.00, 27.30, 84.10, 28.90],
        "province_match": "Lumbini",
    },
    "prov_karnali": {
        "title": "Karnali Province",
        "title_ne": "कर्णाली प्रदेश",
        "kind": "PROVINCE",
        "bbox": [81.20, 28.10, 83.70, 30.447],
        "province_match": "Karnali",
    },
    "prov_sudurpashchim": {
        "title": "Sudurpashchim Province",
        "title_ne": "सुदूरपश्चिम प्रदेश",
        "kind": "PROVINCE",
        "bbox": [80.058, 28.35, 81.90, 30.30],
        "province_match": "Sudurpashchim",
    },
}

CORRIDOR_PACKS: dict[str, dict[str, Any]] = {
    "corr_gandaki": {
        "title": "Gandaki Trans-Himalayan Corridor (Bhairahawa - Pokhara - Mustang - Korala)",
        "kind": "CORRIDOR",
        "bbox": [83.30, 27.45, 84.30, 29.40],
    },
    "corr_koshi": {
        "title": "Koshi - Arun - Kimathanka North-South Corridor",
        "kind": "CORRIDOR",
        "bbox": [86.80, 26.35, 88.201, 28.05],
    },
    "corr_karnali": {
        "title": "Karnali - Humla - Hilsa Basin Corridor",
        "kind": "CORRIDOR",
        "bbox": [81.20, 28.30, 82.60, 30.447],
    },
    "corr_khumbu": {
        "title": "Khumbu / Sagarmatha / Rolwaling High Himalaya",
        "kind": "CORRIDOR",
        "bbox": [86.25, 27.55, 87.25, 28.12],
    },
    "corr_annapurna": {
        "title": "Annapurna - Manang - Marshyangdi Circuit",
        "kind": "CORRIDOR",
        "bbox": [83.55, 28.15, 84.70, 28.95],
    },
    "corr_langtang": {
        "title": "Langtang - Rasuwagadhi - Helambu Corridor",
        "kind": "CORRIDOR",
        "bbox": [85.05, 27.80, 85.95, 28.45],
    },
    "corr_dolpo": {
        "title": "Upper & Lower Dolpo Trans-Himalaya",
        "kind": "CORRIDOR",
        "bbox": [82.55, 28.65, 83.65, 29.65],
    },
    "corr_farwest": {
        "title": "Far-West / Api-Saipal / Dodhara Chandani Corridor",
        "kind": "CORRIDOR",
        "bbox": [80.058, 28.70, 81.50, 30.30],
    },
}


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1048576), b""):
            h.update(chunk)
    return h.hexdigest()


def _bbox_intersects(a: list[float], b: tuple[float, float, float, float]) -> bool:
    # a = [min_lon, min_lat, max_lon, max_lat], b = (min_lon, min_lat, max_lon, max_lat)
    return not (a[2] < b[0] or a[0] > b[2] or a[3] < b[1] or a[1] > b[3])


def build_regional_packs(output_dir: Path) -> dict[str, Any]:
    master_db = output_dir / "nepal_master.db"
    master_geojson = output_dir / "nepal_master_layers.geojson"
    packs_dir = output_dir / "packs"
    packs_dir.mkdir(parents=True, exist_ok=True)

    if not master_db.exists():
        raise FileNotFoundError(f"Master SQLite DB not found: {master_db}. Run build_nepal_layers.py first.")

    features: list[dict[str, Any]] = []
    if master_geojson.exists():
        features = json.loads(master_geojson.read_text(encoding="utf-8")).get("features", [])

    conn = sqlite3.connect(str(master_db))
    conn.row_factory = sqlite3.Row

    pack_entries: list[dict[str, Any]] = []

    # 1. National core artifacts (always listed in manifest)
    core_candidates = [
        ("core_master_db", "Nepal Master Spatial Database (FTS5 + R-Tree)", "CORE_DB", master_db),
        ("core_master_geojson", "Nepal 10-Layer Master GeoJSON", "CORE_GEOJSON", master_geojson),
        ("core_admin_boundaries", "Nepal Official Admin Boundaries (7 Provinces / 77 Districts)", "CORE_ADMIN", output_dir / "nepal_admin_overlay.geojson"),
        ("core_egm96_geoid", "Official NGA EGM96 15' Nepal Geoid Grid", "CORE_GEOID", output_dir / "egm96_nepal_15m.bin"),
        ("core_base_pmtiles", "Nepal OSM Base Vector Tiles (z0-z15)", "BASE_TILES", output_dir / "nepal_base.pmtiles"),
        ("core_contours_pmtiles", "Nepal Topographic Contours (10m/20m/50m)", "CONTOUR_TILES", output_dir / "nepal_contours.pmtiles"),
        ("core_dem_mbtiles", "Nepal Terrarium RGB DEM Tiles", "DEM_TILES", output_dir / "nepal_dem_terrarium.mbtiles"),
        ("core_slope_mbtiles", "Nepal Slope Hazard (>30° / >45°) Overlay", "SLOPE_TILES", output_dir / "nepal_slope_hazard.mbtiles"),
        ("core_routing_gh", "Nepal GraphHopper Offline Routing Graph", "ROUTING_GRAPH", output_dir / "routing/nepal_routing_graphhopper.tar.gz"),
    ]
    for pid, title, kind, path in core_candidates:
        if path.exists() and path.stat().st_size > 0:
            pack_entries.append({
                "pack_id": pid,
                "title": title,
                "kind": kind,
                "file": str(path.relative_to(output_dir)),
                "size_bytes": path.stat().st_size,
                "sha256": sha256_file(path),
                "bbox": [80.058, 26.347, 88.201, 30.447],
                "status": "AVAILABLE",
            })

    # 2. Split regional GeoJSON packs (7 Provinces + 8 Corridors)
    all_regions = {**PROVINCE_PACKS, **CORRIDOR_PACKS}
    for pack_id, cfg in all_regions.items():
        bbox = cfg["bbox"]
        prov_match = cfg.get("province_match")
        matched_ids: set[str] = set()
        rows = conn.execute(
            """
            SELECT f.feature_id, f.province, f.min_lon, f.min_lat, f.max_lon, f.max_lat
            FROM features f
            JOIN features_rtree r ON r.id = f.rowid
            WHERE r.max_lon >= ? AND r.min_lon <= ? AND r.max_lat >= ? AND r.min_lat <= ?
            """,
            (bbox[0], bbox[2], bbox[1], bbox[3]),
        ).fetchall()
        for r in rows:
            if prov_match and r["province"] != "UNKNOWN":
                if prov_match.lower() in r["province"].lower():
                    matched_ids.add(r["feature_id"])
            else:
                matched_ids.add(r["feature_id"])

        region_feats = [f for f in features if f.get("properties", {}).get("feature_id") in matched_ids]
        pack_file = packs_dir / f"{pack_id}.geojson"
        pack_doc = {
            "type": "FeatureCollection",
            "name": pack_id,
            "metadata": {
                "pack_id": pack_id,
                "title": cfg["title"],
                "kind": cfg["kind"],
                "bbox_wgs84": bbox,
                "feature_count": len(region_feats),
            },
            "features": region_feats,
        }
        pack_file.write_text(json.dumps(pack_doc, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
        pack_entries.append({
            "pack_id": pack_id,
            "title": cfg["title"],
            "title_ne": cfg.get("title_ne", "UNKNOWN"),
            "kind": cfg["kind"],
            "file": str(pack_file.relative_to(output_dir)),
            "size_bytes": pack_file.stat().st_size,
            "sha256": sha256_file(pack_file),
            "bbox": bbox,
            "feature_count": len(region_feats),
            "status": "AVAILABLE",
        })

    conn.close()

    manifest = {
        "schema_version": "1.0.0",
        "project": "Nepal Tip-to-Toe Offline GIS Pack Manifest",
        "generated_utc": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "crs": "EPSG:4326",
        "tile_projection": "EPSG:3857",
        "nepal_bbox_wgs84": [80.058, 26.347, 88.201, 30.447],
        "hash_algorithm": "SHA-256",
        "pack_count": len(pack_entries),
        "packs": pack_entries,
    }
    manifest_path = output_dir / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    return manifest


def main() -> None:
    parser = argparse.ArgumentParser(description="Split Nepal offline packs and emit SHA-256 manifest.json")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    manifest = build_regional_packs(args.output)
    print(f"Manifest generated: {args.output / 'manifest.json'} ({manifest['pack_count']} packs)")


if __name__ == "__main__":
    main()
