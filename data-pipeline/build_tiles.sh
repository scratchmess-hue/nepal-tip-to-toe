#!/usr/bin/env bash
# =============================================================================
# Nepal Tip-to-Toe: Vector Base Tiles, Contours & Terrarium DEM Tile Builder
# =============================================================================
# Produces:
#   1. output/nepal_base.pmtiles        (Planetiler z0-z15 OSM vector tiles w/ name:ne & name:en)
#   2. output/nepal_contours.pmtiles    (10m / 20m / 50m GDAL contours -> Tippecanoe)
#   3. output/nepal_dem_terrarium.mbtiles (RGB Terrarium DEM raster tiles for on-device elevation & slope)
#   4. output/nepal_layers_overlay.pmtiles (10-Layer 4D Nepal Master Overlay from build_nepal_layers.py)
# =============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INPUT_DIR="${SCRIPT_DIR}/inputs"
WORK_DIR="${SCRIPT_DIR}/work"
OUT_DIR="${SCRIPT_DIR}/output"
mkdir -p "${WORK_DIR}" "${OUT_DIR}"

NEPAL_BBOX_WEST="80.058"
NEPAL_BBOX_SOUTH="26.347"
NEPAL_BBOX_EAST="88.201"
NEPAL_BBOX_NORTH="30.447"

PLANETILER_JAR="${PLANETILER_JAR:-/opt/planetiler/planetiler.jar}"

log() { echo "[$(date -u +"%Y-%m-%dT%H:%M:%SZ")] $*"; }

# -----------------------------------------------------------------------------
# STEP 1: OSM Vector Base Tiles (.pmtiles) via Planetiler (z0-z15)
# -----------------------------------------------------------------------------
OSM_PBF="${INPUT_DIR}/osm/nepal-latest.osm.pbf"
if [[ -s "${OSM_PBF}" && -s "${PLANETILER_JAR}" ]]; then
  log "[1/4] Building OpenMapTiles-compatible Nepal vector tiles (z0-z15) with Planetiler..."
  java -Xmx4g -jar "${PLANETILER_JAR}" \
    --osm-path="${OSM_PBF}" \
    --bounds="${NEPAL_BBOX_WEST},${NEPAL_BBOX_SOUTH},${NEPAL_BBOX_EAST},${NEPAL_BBOX_NORTH}" \
    --maxzoom=15 \
    --minzoom=0 \
    --languages=en,ne \
    --transportation_name_size_for_shield=true \
    --output="${OUT_DIR}/nepal_base.pmtiles" \
    --force
  log "Generated ${OUT_DIR}/nepal_base.pmtiles ($(du -h "${OUT_DIR}/nepal_base.pmtiles" | cut -f1))"
else
  log "[1/4] SKIPPED Planetiler base tiles: requires ${OSM_PBF} and ${PLANETILER_JAR} (run fetch_nepal_sources.sh --full inside Docker)."
fi

# -----------------------------------------------------------------------------
# STEP 2: DEM Mosaic, 10m/20m/50m Contours (.pmtiles) & Terrarium RGB DEM (.mbtiles)
# -----------------------------------------------------------------------------
shopt -s nullglob
DEM_TIFS=("${INPUT_DIR}/dem/"*.tif)
shopt -u nullglob

if [[ ${#DEM_TIFS[@]} -gt 0 ]] && command -v gdalwarp >/dev/null 2>&1; then
  log "[2/4] Mosaicking ${#DEM_TIFS[@]} Copernicus GLO-30 DEM tiles clipped to Nepal WGS84 bbox..."
  gdalbuildvrt "${WORK_DIR}/nepal_dem_raw.vrt" "${DEM_TIFS[@]}"
  gdalwarp -overwrite -r bilinear \
    -t_srs EPSG:4326 \
    -te "${NEPAL_BBOX_WEST}" "${NEPAL_BBOX_SOUTH}" "${NEPAL_BBOX_EAST}" "${NEPAL_BBOX_NORTH}" \
    -co COMPRESS=DEFLATE -co TILED=YES \
    "${WORK_DIR}/nepal_dem_raw.vrt" "${WORK_DIR}/nepal_dem_wgs84.tif"

  # Project to Web Mercator (EPSG:3857) for Terrarium RGB encoding & slope analysis
  gdalwarp -overwrite -r bilinear \
    -t_srs EPSG:3857 \
    -co COMPRESS=DEFLATE -co TILED=YES \
    "${WORK_DIR}/nepal_dem_wgs84.tif" "${WORK_DIR}/nepal_dem_3857.tif"

  # Generate 10m, 20m, and 50m topographic contour GeoJSONSeq streams for zoom-tiered Tippecanoe packaging
  log "Generating 10m / 20m / 50m contours with gdal_contour..."
  for interval in 50 20 10; do
    gdal_contour -a elev_m -i "${interval}" -f GeoJSONSeq \
      "${WORK_DIR}/nepal_dem_wgs84.tif" \
      "${WORK_DIR}/contours_${interval}m.geojsonl"
  done

  if command -v tippecanoe >/dev/null 2>&1; then
    log "Compiling multi-zoom contour vector tiles into ${OUT_DIR}/nepal_contours.pmtiles..."
    tippecanoe --force \
      -o "${OUT_DIR}/nepal_contours.pmtiles" \
      --read-parallel \
      --simplification=4 \
      --detect-shared-borders \
      --coalesce-densest-as-needed \
      -L '{"file":"'"${WORK_DIR}/contours_50m.geojsonl"'","layer":"contours_50m","minzoom":9,"maxzoom":11}' \
      -L '{"file":"'"${WORK_DIR}/contours_20m.geojsonl"'","layer":"contours_20m","minzoom":12,"maxzoom":13}' \
      -L '{"file":"'"${WORK_DIR}/contours_10m.geojsonl"'","layer":"contours_10m","minzoom":14,"maxzoom":15}'
    log "Generated ${OUT_DIR}/nepal_contours.pmtiles"
  else
    log "WARNING: tippecanoe not installed; contour GeoJSONSeq written to ${WORK_DIR}/contours_*m.geojsonl"
  fi

  # Encode Terrarium RGB DEM: elevation_m = (R * 256 + G + B / 256) - 32768
  # Inverse: V = elev + 32768; R = floor(V / 256); G = floor(V) % 256; B = floor((V - floor(V)) * 256)
  log "Encoding Terrarium RGB GeoTIFF and MBTiles (z5-z12)..."
  gdal_calc.py --overwrite -A "${WORK_DIR}/nepal_dem_3857.tif" --outfile="${WORK_DIR}/terr_r.tif" --type=Byte --NoDataValue=0 \
    --calc="numpy.clip(numpy.floor((A + 32768.0) / 256.0), 0, 255)"
  gdal_calc.py --overwrite -A "${WORK_DIR}/nepal_dem_3857.tif" --outfile="${WORK_DIR}/terr_g.tif" --type=Byte --NoDataValue=0 \
    --calc="numpy.clip(numpy.floor(A + 32768.0) % 256.0, 0, 255)"
  gdal_calc.py --overwrite -A "${WORK_DIR}/nepal_dem_3857.tif" --outfile="${WORK_DIR}/terr_b.tif" --type=Byte --NoDataValue=0 \
    --calc="numpy.clip(numpy.floor(((A + 32768.0) - numpy.floor(A + 32768.0)) * 256.0), 0, 255)"

  gdalbuildvrt -separate "${WORK_DIR}/nepal_terrarium_rgb.vrt" \
    "${WORK_DIR}/terr_r.tif" "${WORK_DIR}/terr_g.tif" "${WORK_DIR}/terr_b.tif"

  gdal_translate -of MBTILES -co TILE_FORMAT=PNG -co ZOOM_LEVEL_STRATEGY=LOWER \
    "${WORK_DIR}/nepal_terrarium_rgb.vrt" "${OUT_DIR}/nepal_dem_terrarium.mbtiles"
  gdaladdo -r bilinear "${OUT_DIR}/nepal_dem_terrarium.mbtiles" 2 4 8 16 32
  log "Generated ${OUT_DIR}/nepal_dem_terrarium.mbtiles"

  # Slope raster (>30 deg and >45 deg avalanche/landslide risk hillshade overlay)
  gdaldem slope -compute_edges "${WORK_DIR}/nepal_dem_3857.tif" "${WORK_DIR}/nepal_slope_deg.tif"
  cat > "${WORK_DIR}/slope_color_ramp.txt" <<'EOF'
0   0 0 0 0
29  0 0 0 0
30  255 193 7 110
35  255 152 0 140
40  244 67 54 165
45  183 28 28 195
60  136 14 79 215
90  136 14 79 220
EOF
  gdaldem color-relief -alpha "${WORK_DIR}/nepal_slope_deg.tif" "${WORK_DIR}/slope_color_ramp.txt" "${WORK_DIR}/nepal_slope_rgba.tif"
  gdal_translate -of MBTILES -co TILE_FORMAT=PNG "${WORK_DIR}/nepal_slope_rgba.tif" "${OUT_DIR}/nepal_slope_hazard.mbtiles"
  gdaladdo -r nearest "${OUT_DIR}/nepal_slope_hazard.mbtiles" 2 4 8 16
  log "Generated ${OUT_DIR}/nepal_slope_hazard.mbtiles"
else
  log "[2/4] SKIPPED GDAL DEM/Contours/Slope: requires Copernicus GLO-30 TIFs in ${INPUT_DIR}/dem/ and GDAL CLI."
fi

# -----------------------------------------------------------------------------
# STEP 3: Build 10-Layer Master Spatial DB & Normalized GeoJSON
# -----------------------------------------------------------------------------
log "[3/4] Running 10-Layer GIS validator & SQLite FTS5/R-Tree packager..."
python3 "${SCRIPT_DIR}/build_nepal_layers.py" \
  --inputs "${INPUT_DIR}" \
  --output "${OUT_DIR}"

# -----------------------------------------------------------------------------
# STEP 4: Compile 10-Layer GeoJSON Overlay into Vector Tiles (.pmtiles) if tippecanoe present
# -----------------------------------------------------------------------------
if [[ -s "${OUT_DIR}/nepal_master_layers.geojson" ]] && command -v tippecanoe >/dev/null 2>&1; then
  log "[4/4] Packaging 10-layer 4D GeoJSON into ${OUT_DIR}/nepal_layers_overlay.pmtiles..."
  tippecanoe --force \
    -o "${OUT_DIR}/nepal_layers_overlay.pmtiles" \
    -l nepal_master_layers \
    --minimum-zoom=5 \
    --maximum-zoom=14 \
    --drop-densest-as-needed \
    --extend-zooms-if-still-dropping \
    "${OUT_DIR}/nepal_master_layers.geojson"
  log "Generated ${OUT_DIR}/nepal_layers_overlay.pmtiles"
else
  log "[4/4] Skipping tippecanoe PMTiles overlay (tippecanoe not present locally; native GeoJSON + nepal_master.db are ready)."
fi

log "Tile & Layer pipeline completed."
