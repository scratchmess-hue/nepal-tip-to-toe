#!/usr/bin/env bash
# =============================================================================
# Nepal Tip-to-Toe: Authoritative Primary Geospatial Source Fetcher
# =============================================================================
# Strict Ground-Truth Policy:
#   - Pulls ONLY from verified primary / official open repositories.
#   - Never generates fake coordinates or synthetic terrain.
#   - Verifies MD5 / SHA-256 checksums and records provenance in inputs/sources_provenance.json.
#
# Usage:
#   ./fetch_nepal_sources.sh [--minimal | --full]
#     --minimal : Fetch NGA EGM96 geoid grid + OCHA COD-AB Nepal Admin Boundaries (fast, ~15 MB)
#     --full    : Also fetch Geofabrik nepal-latest.osm.pbf (~415 MB) + Copernicus GLO-30 DEM tiles
# =============================================================================
set -euo pipefail

MODE="${1:---minimal}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INPUT_DIR="${SCRIPT_DIR}/inputs"
mkdir -p "${INPUT_DIR}/dem" "${INPUT_DIR}/osm" "${INPUT_DIR}/admin" "${INPUT_DIR}/geoid" "${INPUT_DIR}/hazards"

log() { echo "[$(date -u +"%Y-%m-%dT%H:%M:%SZ")] $*"; }

fetch_file() {
  local url="$1"
  local dest="$2"
  local label="$3"
  if [[ -s "${dest}" ]]; then
    log "CACHED: ${label} -> ${dest}"
  else
    log "DOWNLOADING: ${label} from ${url}"
    curl -fSL --retry 3 --retry-delay 3 -A "NepalTipToToe-Pipeline/1.0" "${url}" -o "${dest}.tmp"
    mv "${dest}.tmp" "${dest}"
    log "SAVED: ${dest} ($(du -h "${dest}" | cut -f1))"
  fi
}

# 1. Official NGA / OSGeo EGM96 15-arcminute Geoid Undulation Grid (WGS84 -> MSL Orthometric)
fetch_file \
  "https://raw.githubusercontent.com/OSGeo/proj-datumgrid/master/egm96_15.gtx" \
  "${INPUT_DIR}/geoid/egm96_15.gtx" \
  "NGA EGM96 15' Geoid Grid (OSGeo proj-datumgrid)"

# 2. Official OCHA COD-AB Nepal Administrative Boundaries (Survey Dept of Nepal / MoFAGA)
#    All 7 Provinces, 77 Districts, 753 Local Levels (Palikas)
CODAB_ZIP="${INPUT_DIR}/admin/npl_admin_boundaries.geojson.zip"
if [[ ! -s "${CODAB_ZIP}" ]]; then
  log "Querying HDX CKAN API for official OCHA COD-AB Nepal GeoJSON resource..."
  CODAB_URL="$(python3 - <<'PY'
import json, urllib.request
req = urllib.request.Request(
    "https://data.humdata.org/api/3/action/package_show?id=cod-ab-npl",
    headers={"User-Agent": "NepalTipToToe-Pipeline/1.0"}
)
pkg = json.loads(urllib.request.urlopen(req, timeout=20).read())
for r in pkg["result"]["resources"]:
    if "geojson" in (r.get("name") or "").lower():
        print(r["url"])
        break
PY
)"
  if [[ -z "${CODAB_URL}" ]]; then
    echo "ERROR: Could not resolve OCHA COD-AB Nepal GeoJSON URL from HDX API." >&2
    exit 1
  fi
  fetch_file "${CODAB_URL}" "${CODAB_ZIP}" "OCHA COD-AB Nepal Admin Boundaries (GeoJSON)"
fi

if [[ "${MODE}" == "--full" ]]; then
  # 3. Geofabrik OpenStreetMap Nepal PBF + MD5 verification
  fetch_file \
    "https://download.geofabrik.de/asia/nepal-latest.osm.pbf.md5" \
    "${INPUT_DIR}/osm/nepal-latest.osm.pbf.md5" \
    "Geofabrik Nepal OSM PBF MD5"
  fetch_file \
    "https://download.geofabrik.de/asia/nepal-latest.osm.pbf" \
    "${INPUT_DIR}/osm/nepal-latest.osm.pbf" \
    "Geofabrik Nepal OSM PBF"

  log "Verifying Geofabrik nepal-latest.osm.pbf MD5 checksum..."
  (cd "${INPUT_DIR}/osm" && md5sum -c nepal-latest.osm.pbf.md5)

  # 4. Copernicus GLO-30 DEM 1x1 deg GeoTIFF tiles covering Nepal (26°N-30°N, 80°E-88°E)
  #    Public AWS Open Data Registry bucket: copernicus-dem-30m (no credentials needed via HTTPS)
  log "Fetching Copernicus GLO-30 DEM 1x1 degree tiles covering Nepal (26N..30N, 80E..88E)..."
  for lat in 26 27 28 29 30; do
    for lon in 80 81 82 83 84 85 86 87 88; do
      tile="Copernicus_DSM_COG_10_N${lat}_00_E0${lon}_00_DEM"
      url="https://copernicus-dem-30m.s3.amazonaws.com/${tile}/${tile}.tif"
      dest="${INPUT_DIR}/dem/${tile}.tif"
      if [[ ! -s "${dest}" ]]; then
        if curl -fsIL --max-time 10 "${url}" >/dev/null 2>&1; then
          fetch_file "${url}" "${dest}" "Copernicus GLO-30 ${tile}"
        else
          log "SKIP (outside landmass/tile unavailable): ${tile}"
        fi
      fi
    done
  done

  # 5. USGS Earthquake Hazard Faults / Significant Events for Nepal bbox (public FDSN API, read-only)
  fetch_file \
    "https://earthquake.usgs.gov/fdsnws/event/1/query?format=geojson&starttime=1900-01-01&minmagnitude=5.5&minlatitude=26.347&maxlatitude=30.447&minlongitude=80.058&maxlongitude=88.201" \
    "${INPUT_DIR}/hazards/usgs_nepal_m55_earthquakes.geojson" \
    "USGS Historical M5.5+ Seismic Events (Nepal BBox)"
else
  log "Minimal mode complete. Re-run with --full to download Geofabrik OSM PBF (~415 MB), Copernicus GLO-30 DEM (~1.4 GB), and USGS seismic GeoJSON."
fi

# Record cryptographic provenance manifest of all downloaded inputs
python3 - "${INPUT_DIR}" <<'PY'
import hashlib, json, pathlib, sys
from datetime import datetime, timezone

inp = pathlib.Path(sys.argv[1])
records = []
for p in sorted(inp.rglob("*")):
    if p.is_file() and p.name != "sources_provenance.json":
        h = hashlib.sha256()
        with open(p, "rb") as f:
            for chunk in iter(lambda: f.read(1048576), b""):
                h.update(chunk)
        records.append({
            "relative_path": str(p.relative_to(inp)),
            "size_bytes": p.stat().st_size,
            "sha256": h.hexdigest(),
        })
out = {
    "generated_utc": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    "crs_contract": "EPSG:4326 (WGS84) / EPSG:3857 (Tiles)",
    "inputs": records,
}
(inp / "sources_provenance.json").write_text(json.dumps(out, indent=2), encoding="utf-8")
print(f"Wrote {inp / 'sources_provenance.json'} ({len(records)} input files recorded).")
PY
