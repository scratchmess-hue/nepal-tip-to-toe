#!/usr/bin/env bash
# =============================================================================
# Nepal Tip-to-Toe: Offline Elevation-Aware Routing Graph Builder (GraphHopper)
# =============================================================================
# Compiles Geofabrik nepal-latest.osm.pbf + elevation data into a compact,
# Contraction-Hierarchies (CH) GraphHopper routing pack (`nepal-gh.tar.gz`)
# supporting `trek_foot`, `offroad_4x4`, and `highway_vehicle`.
# =============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INPUT_PBF="${SCRIPT_DIR}/inputs/osm/nepal-latest.osm.pbf"
GH_CONFIG="${SCRIPT_DIR}/graphhopper_config.yml"
GH_JAR="${GRAPHHOPPER_JAR:-/opt/graphhopper/graphhopper-web.jar}"
OUT_DIR="${SCRIPT_DIR}/output/routing"
GRAPH_DIR="${OUT_DIR}/nepal-gh"

mkdir -p "${OUT_DIR}"

if [[ ! -s "${INPUT_PBF}" ]]; then
  echo "ERROR: Missing ${INPUT_PBF}. Run ./fetch_nepal_sources.sh --full first." >&2
  exit 1
fi

if [[ ! -s "${GH_JAR}" ]]; then
  echo "ERROR: Missing GraphHopper JAR at ${GH_JAR}. Run inside the Docker pipeline container or set GRAPHHOPPER_JAR." >&2
  exit 1
fi

rm -rf "${GRAPH_DIR}"
echo "[GraphHopper] Importing ${INPUT_PBF} with elevation-aware profiles (trek_foot, offroad_4x4, highway_vehicle)..."
java -Xmx6g -Xms2g \
  -Ddw.graphhopper.datareader.file="${INPUT_PBF}" \
  -Ddw.graphhopper.graph.location="${GRAPH_DIR}" \
  -jar "${GH_JAR}" import "${GH_CONFIG}"

echo "[GraphHopper] Archiving mobile-ready routing pack..."
tar -czf "${OUT_DIR}/nepal_routing_graphhopper.tar.gz" -C "${OUT_DIR}" nepal-gh
sha256sum "${OUT_DIR}/nepal_routing_graphhopper.tar.gz" > "${OUT_DIR}/nepal_routing_graphhopper.tar.gz.sha256"
echo "[GraphHopper] Done: ${OUT_DIR}/nepal_routing_graphhopper.tar.gz ($(du -h "${OUT_DIR}/nepal_routing_graphhopper.tar.gz" | cut -f1))"
