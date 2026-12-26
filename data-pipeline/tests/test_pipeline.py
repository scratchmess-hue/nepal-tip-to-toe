"""Automated verification tests for Nepal Tip-to-Toe offline GIS data pipeline."""

from __future__ import annotations

import hashlib
import json
import sqlite3
import sys
from pathlib import Path

PIPELINE_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(PIPELINE_DIR))

import build_nepal_layers as bnl
import generate_manifest as gm


def test_nepal_bbox_rejects_outside_and_nan():
    ok_in, _, _ = bnl.validate_geometry({"type": "Point", "coordinates": [83.9856, 28.2096]})
    assert ok_in

    ok_out, reason_out, _ = bnl.validate_geometry({"type": "Point", "coordinates": [75.0, 28.2]})
    assert not ok_out and reason_out == "outside_nepal_bbox"

    ok_nan, reason_nan, _ = bnl.validate_geometry({"type": "Point", "coordinates": [float("nan"), 28.2]})
    assert not ok_nan and reason_nan == "non_finite_coordinate"


def test_master_db_fts5_rtree_and_provenance(tmp_path: Path):
    inputs_dir = PIPELINE_DIR / "inputs"
    out_dir = tmp_path / "output"
    report = bnl.build_master_database(inputs_dir, out_dir)

    assert report["total_valid_features"] >= 18
    db_path = out_dir / "nepal_master.db"
    assert db_path.exists()

    conn = sqlite3.connect(str(db_path))
    # Verify every feature obeys strict provenance & Nepal bbox
    bad_prov = conn.execute(
        "SELECT COUNT(*) FROM features WHERE source = '' OR verification_status = '' OR lat < 26.347 OR lat > 30.447 OR lon < 80.058 OR lon > 88.201"
    ).fetchone()[0]
    assert bad_prov == 0

    # Verify FTS5 offline search finds Lo Manthang and Tsho Rolpa
    lo = conn.execute(
        "SELECT f.feature_id, f.elevation_m FROM features_fts fts JOIN features f ON f.rowid = fts.rowid WHERE features_fts MATCH 'Manthang'"
    ).fetchall()
    assert any(r[0] == "GND-08" and r[1] == 3840.0 for r in lo)

    glof = conn.execute(
        "SELECT f.feature_id FROM features_fts fts JOIN features f ON f.rowid = fts.rowid WHERE features_fts MATCH 'Rolpa'"
    ).fetchall()
    assert any(r[0] == "GLOF-01" for r in glof)

    # Verify R-Tree spatial bounding-box query around Upper Mustang
    mustang = conn.execute(
        "SELECT f.feature_id FROM features_rtree r JOIN features f ON f.rowid = r.id WHERE r.min_lon >= 83.7 AND r.max_lon <= 84.1 AND r.min_lat >= 28.7 AND r.max_lat <= 29.4"
    ).fetchall()
    found_ids = {r[0] for r in mustang}
    assert {"GND-05", "GND-06", "GND-07", "GND-08", "GND-09"}.issubset(found_ids)

    # Verify embedded routing graph has all 9 Gandaki nodes & 16 directional edges
    n_nodes = conn.execute("SELECT COUNT(*) FROM routing_nodes").fetchone()[0]
    n_edges = conn.execute("SELECT COUNT(*) FROM routing_edges").fetchone()[0]
    assert n_nodes == 9
    assert n_edges == 16
    conn.close()


def test_regional_pack_manifest_sha256_integrity(tmp_path: Path):
    inputs_dir = PIPELINE_DIR / "inputs"
    out_dir = tmp_path / "output"
    bnl.build_master_database(inputs_dir, out_dir)
    manifest = gm.build_regional_packs(out_dir)

    assert manifest["hash_algorithm"] == "SHA-256"
    pack_ids = {p["pack_id"] for p in manifest["packs"]}
    # All 7 provinces + 8 corridors must exist
    for expected in (
        "prov_koshi", "prov_madhesh", "prov_bagmati", "prov_gandaki",
        "prov_lumbini", "prov_karnali", "prov_sudurpashchim",
        "corr_gandaki", "corr_koshi", "corr_karnali", "corr_khumbu",
        "corr_annapurna", "corr_langtang", "corr_dolpo", "corr_farwest",
    ):
        assert expected in pack_ids

    # Cryptographically verify every file hash in manifest.json
    for p in manifest["packs"]:
        fp = out_dir / p["file"]
        assert fp.exists()
        actual = hashlib.sha256(fp.read_bytes()).hexdigest()
        assert actual == p["sha256"]
