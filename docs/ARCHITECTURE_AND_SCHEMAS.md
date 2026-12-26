# Nepal Tip-to-Toe — Architecture, Schemas & Verification Guide

## 1. Repository Structure
```text
nepal-tip-to-toe/
├── data-pipeline/
│   ├── Dockerfile                     # GDAL 3.10.2 + Tippecanoe 2.71.0 + Planetiler 0.8.3 + go-pmtiles 1.24.0 + GraphHopper 11.0
│   ├── requirements.txt               # Python geospatial dependencies + pure-Python fallback
│   ├── fetch_nepal_sources.sh         # Authoritative downloader (NGA EGM96, OCHA COD-AB, Geofabrik OSM, Copernicus GLO-30, USGS)
│   ├── extract_egm96_nepal.py         # Extracts official NGA egm96_15.gtx -> 4.8 KB SHA-256 verified binary Nepal grid
│   ├── build_tiles.sh                 # Planetiler vector PMTiles + GDAL contours/Terrarium DEM/slope MBTiles
│   ├── build_nepal_layers.py          # Strict WGS84/Nepal-BBox validator + SQLite FTS5/R-Tree master DB packager
│   ├── build_routing_graph.sh         # GraphHopper 11.x elevation-aware CH graph builder
│   ├── graphhopper_config.yml         # Custom Himalayan models: trek_foot, offroad_4x4, highway_vehicle
│   ├── generate_manifest.py           # 7 Provinces + 8 Corridors regional splitter + SHA-256 manifest.json
│   ├── schemas/
│   │   ├── nepal_feature.schema.json  # Strict RFC-7946 4D feature & provenance contract
│   │   └── nepal_master_db.sql        # SQLite 3 + FTS5 + R-Tree + Routing Graph DDL
│   ├── inputs/
│   │   ├── Nepal_Tip_to_Toe_Sprint1.geojson
│   │   └── Nepal_Tip_to_Toe_Sprint1.kml
│   └── tests/test_pipeline.py         # Pytest verification (bbox, FTS5, R-Tree, SHA-256 manifest)
├── android-app/
│   ├── settings.gradle.kts
│   ├── build.gradle.kts
│   ├── gradle/libs.versions.toml      # Live-verified Maven Central / Google Maven dependency catalog
│   ├── core-geo/                      # Pure Kotlin JVM-testable geodetic math engine (JUnit 5)
│   │   └── src/main/kotlin/np/org/nepaltiptotoe/geo/
│   │       ├── GeoCoordinate.kt       # WGS84 guards, Nepal bbox, Web Mercator XYZ/TMS, Terrarium DEM & slope hazard
│   │       ├── GeodesicMath.kt        # WGS-84 Vincenty inverse, Haversine, cross-track off-route distance
│   │       ├── Egm96GeoidGrid.kt      # Official NGA EGM96 bilinear interpolation + ISA barometer/storm-drop fusion
│   │       └── HimalayanRouteMetrics.kt # Tobler hiking function (altitude-adjusted) + Naismith + elevation profiles
│   ├── app/
│   │   └── src/main/
│   │       ├── AndroidManifest.xml    # Zero Google Play Services; Foreground Location Service; loopback-only NSC
│   │       ├── assets/geoid/egm96_nepal_15m.bin
│   │       ├── assets/packs/{nepal_master.db, nepal_admin_overlay.geojson, manifest.json}
│   │       └── kotlin/np/org/nepaltiptotoe/
│   │           ├── NepalTipToToeApp.kt
│   │           ├── MainActivity.kt
│   │           ├── di/{AppContainer.kt, HiltAppModule.kt}
│   │           ├── data/model/NepalModels.kt
│   │           ├── data/db/{NepalMasterDatabase.kt, FieldUserDatabase.kt}
│   │           ├── data/offline/{StrictOfflineNetworkGuard.kt, PmTilesV3Reader.kt, MbTilesReader.kt, LocalOfflineTileServer.kt, MapLibreStyleBuilder.kt}
│   │           ├── data/routing/OfflineRoutingEngine.kt
│   │           ├── data/gnss/GnssTelemetryManager.kt
│   │           ├── data/export/FieldExporter.kt
│   │           ├── data/packs/PackManager.kt
│   │           ├── service/MountainTrackingService.kt
│   │           └── ui/{MainViewModel.kt, theme/NepalTheme.kt, screens/{MapScreen,SearchScreen,RouteScreen,SurvivalScreen,FieldAndPacksScreen}.kt}
│   └── tools/build_nepal_apk.py       # Native ARM64 on-device JUnit 5 + Kotlin/Compose + MapLibre 13.8.1 + D8 + aapt2 + apksig builder
└── docs/screenshots/                  # Real on-device Android 15 offline verification screenshots
```

## 2. Coordinate, Geoid & Zero-Hallucination Guarantees
- **Storage CRS:** WGS 84 (`EPSG:4326`), IEEE-754 64-bit decimal degrees.
- **Tile Projection:** Web Mercator (`EPSG:3857`).
- **Nepal Bounding Box Gate:** Latitude `26.347°N–30.447°N`, Longitude `80.058°E–88.201°E`.
- **Official NGA EGM96 Geoid Undulation (`H_msl = h_wgs84 - N`):**
  Verified verbatim from `OSGeo/proj-datumgrid/egm96_15.gtx` (SHA-256 `c02a6eb70a7a78efebe5adf3ade626eb75390e170bb8b3f36136a2c28f5326a0`):
  | Benchmark Site | Lat (°N) | Lon (°E) | EGM96 `N` (m) |
  |---|---:|---:|---:|
  | Bhairahawa / Sunauli (GND-01) | 27.5065 | 83.4500 | `-63.3265` |
  | Kechana Lowland (Koshi) | 26.4017 | 87.9775 | `-56.8347` |
  | Pokhara Hub (GND-02) | 28.2096 | 83.9856 | `-46.8333` |
  | Jomsom Mustang HQ (GND-05) | 28.7807 | 83.7230 | `-36.2913` |
  | Imja Tsho GLOF (GLOF-02) | 27.8994 | 86.9250 | `-29.9647` |
  | Lo Manthang (GND-08) | 29.1833 | 83.9583 | `-29.2157` |
  | Sagarmatha / Everest Summit | 27.9881 | 86.9250 | `-28.8664` |
  | Korala Border Pass (GND-09) | 29.3275 | 83.9917 | `-28.2195` |

## 3. Exact Build, Test & Sideload Commands

### Run Full Docker Geospatial Pipeline (Desktop / Server)
```bash
cd data-pipeline
docker build -t nepal-gis-pipeline .
docker run --rm -v "$PWD:/pipeline" nepal-gis-pipeline -c "
  ./fetch_nepal_sources.sh --full &&
  python3 extract_egm96_nepal.py --gtx inputs/geoid/egm96_15.gtx --out output/egm96_nepal_15m.bin &&
  ./build_tiles.sh &&
  ./build_routing_graph.sh &&
  python3 generate_manifest.py --output output &&
  pytest -v tests/test_pipeline.py
"
```

### Build & Test Android App via Gradle (Desktop / CI)
```bash
cd android-app
./gradlew :core-geo:test :app:testDebugUnitTest
./gradlew :app:assembleDebug :app:assembleRelease
```

### Sideload Offline Packs via ADB & Verify Airplane Mode
```bash
adb install -r dist/NepalTipToToe-v1.0.0.apk
adb push data-pipeline/output/nepal_base.pmtiles /sdcard/Download/
adb push data-pipeline/output/nepal_contours.pmtiles /sdcard/Download/
adb push data-pipeline/output/nepal_dem_terrarium.mbtiles /sdcard/Download/
adb push data-pipeline/output/manifest.json /sdcard/Download/
# Then in-app: Field & Packs -> Offline Packs -> Import Pack (SAF) -> SHA-256 verified before mount!
```
