# Nepal Tip-to-Toe — 100% Offline 4D Android GIS & Cartography Engine

> **Vertical Axis:** Kechana (~58–70 m, Koshi Province) to Sagarmatha / Mount Everest (8,848.86 m) across all 5 physiographic zones (Terai, Siwalik, Mid-Hills, High Mountains, Trans-Himalaya).  
> **Horizontal Axis:** Mechi (East) to Dodhara Chandani / Mahakali (West).  
> **Administrative Axis:** All 7 Provinces, 77 Districts, and 753 Local Levels (Palikas).  
> **Temporal Axis (4D Map):** `WHAT_WAS` (historic salt trade trails, forts, ancient corridors) • `WHAT_IS` (validated trails, helipads, hazards, administrative units) • `WHAT_IS_TO_BE` (national pride projects, hydropower footprints, North-South trade corridors, GLOF monitoring).

---

## Real On-Device Android 15 Offline Screenshots (`v1.0.4`)

All screenshots below were captured directly on a physical Android 15 (`arm64-v8a`) device running the signed `NepalTipToToe-v1.0.4.apk` with **Zero Google Play Services** and **`OFFLINE_STRICT_MODE` active**. *(Exact live home GPS coordinates and relative trilateration distances are masked in Screenshot 7 for privacy.)*

| 1. Full Nepal Offline Map (MapLibre 13.8.1) | 2. 10-Layer GIS Drawer (EN + नेपाली) | 3. Offline FTS5 Search (`5 ms`) |
| :---: | :---: | :---: |
| ![Offline Map](docs/screenshots/01_map_nepal_offline.jpg) | ![10-Layer Drawer](docs/screenshots/02_layers_10_drawer.jpg) | ![FTS5 Search](docs/screenshots/03_search_fts5.jpg) |

| 4. 4D Entity Inspector (`WHAT_WAS / IS / TO_BE`) | 5. Offline Elevation-Aware Route (`257.9 km`) | 6. `OFFLINE_STRICT_MODE` Firewall Verified | 7. Mountain GNSS, EGM96 MSL & Rescue SOS |
| :---: | :---: | :---: | :---: |
| ![4D Entity Inspector](docs/screenshots/04_entity_inspector_4d.jpg) | ![Elevation Route](docs/screenshots/05_route_elevation_profile.jpg) | ![Offline Firewall & Packs](docs/screenshots/06_offline_firewall_packs.jpg) | ![GNSS EGM96 Survival](docs/screenshots/07_survival_gnss_sos.jpg) |

---

## Strict Ground-Truth & Zero-Hallucination Engineering

This system is engineered for **zero-signal high-altitude mountain environments** where fabricated coordinates or unverified alignments endanger lives:

1. **Zero Fabricated Geospatial Data:** Every bundled feature is ingested from verified primary/open sources with explicit provenance (`source`, `verification_status`, `last_verified_utc`, `confidence_score`), and missing attributes are explicitly marked `UNKNOWN` or `NULL`.
2. **Authoritative Datasets Compiled in Default Bundled Pack (`2,269` verified features):**
   - **Official NGA EGM96 15' Geoid Grid:** Extracted verbatim from `OSGeo/proj-datumgrid/egm96_15.gtx` into a SHA-256-verified binary asset (`egm96_nepal_15m.bin`, `4,836 B`) converting raw GNSS WGS84 ellipsoidal heights into true Mean Sea Level (MSL) orthometric elevations (`H_msl = h_wgs84 - N`).
   - **Survey Department of Nepal / Open Knowledge Nepal (2020):** All 7 official Provinces (`ADM1`) and 777 Local Units (`753 Palikas` + `24 Conservation/Park polygons`).
   - **OpenStreetMap Nepal (Overpass / Geofabrik):** `1,397` live verified features (`1,208` Himalayan passes, `147` helipads & STOL airports, `27` historic forts/Gadhis, `16` national parks) retaining verbatim OSM IDs and `name:ne` Devanagari tags.
   - **USGS FDSN Historical Seismic Catalog:** `70` M5.5+ Nepal earthquake epicenters (`L07` Hazards).
   - **Grounded Sprint 1 Master Pack (`Nepal_Tip_to_Toe_Sprint1.geojson` / `.kml`):** `18` verified Gandaki Trans-Himalayan Corridor anchors (`Bhairahawa 105 m → Korala 4,660 m`), GLOF risk glacial lakes (`Tsho Rolpa`, `Imja Tsho`, `Thulagi`, `Lower Barun`), and National Pride projects (`Kathmandu-Terai Fast Track`, `Budhi Gandaki`, `Upper Arun`, `Kimathanka`).
3. **Zero Google Play Services & `OFFLINE_STRICT_MODE` Firewall:**
   - Pure Android `LocationManager` + `GnssStatus.Callback` + `Sensor.TYPE_PRESSURE` barometer + MapLibre Native Android SDK `13.8.1` (`arm64-v8a` Vulkan/GL).
   - `StrictOfflineNetworkGuard` wires an OkHttp `Interceptor` into MapLibre via `HttpRequestUtil.setOkHttpClient(...)`, hard-blocking **100% of external network traffic** by default and permitting only the in-process `127.0.0.1` loopback tile server.

---

## Core Modules

### Part A — Reproducible Offline Geospatial Data Pipeline (`/data-pipeline`)
- `Dockerfile`: Pinned GDAL `3.10.2`, Felt Tippecanoe `2.71.0`, Planetiler `0.8.3`, `go-pmtiles` `1.24.0`, and GraphHopper `11.0`.
- `fetch_nepal_sources.sh`: Downloads authoritative NGA EGM96, OCHA COD-AB Nepal, Geofabrik `nepal-latest.osm.pbf` (+ MD5 check), Copernicus GLO-30 DEM 30m GeoTIFFs, and USGS seismic GeoJSON, emitting `inputs/sources_provenance.json`.
- `extract_egm96_nepal.py`: Parses NGA `egm96_15.gtx` and builds SHA-256-protected `egm96_nepal_15m.bin`.
- `build_tiles.sh`: Compiles OSM vector tiles (`.pmtiles`, `z0–z15`, English + Devanagari), `10m/20m/50m` contour vector tiles (`.pmtiles`), Terrarium RGB DEM raster tiles (`.mbtiles`), and `>30° / >45°` slope hazard tiles (`.mbtiles`).
- `build_nepal_layers.py`: Validates WGS84 CRS & Nepal bounding box (`26.347°N–30.447°N`, `80.058°E–88.201°E`), strips invalid geometries, and compiles `nepal_master.db` (SQLite 3 + **FTS5** + **R-Tree** + embedded elevation-aware routing graph).
- `build_routing_graph.sh` & `graphhopper_config.yml`: Compiles Contraction-Hierarchies GraphHopper routing pack with 3 elevation-aware profiles (`trek_foot`, `offroad_4x4`, `highway_vehicle`).
- `generate_manifest.py`: Splits offline packs by **7 Provinces** + **8 Major Corridors** (`Gandaki`, `Koshi`, `Karnali`, `Khumbu`, `Annapurna`, `Langtang`, `Dolpo`, `Far-West`) with SHA-256 checksums in `manifest.json` (`19` packs total).

### Part B — 100% Offline Android Application (`/android-app`)
- **`:core-geo` (Pure Kotlin, JUnit 5):** WGS-84 Vincenty inverse & Haversine geodesics, NGA EGM96 bilinear geoid interpolation, ISA barometer + storm pressure-drop detector, Terrarium DEM decoding & slope hazard classification, altitude-adjusted Tobler's hiking function, Naismith's rule, and off-route cross-track distance.
- **`:app` (Kotlin + Jetpack Compose Material 3 + MapLibre Native `13.8.1` + Room/SQLite FTS5 & R-Tree + Hilt DI):**
  - **Map Screen:** Hardware-accelerated MapLibre Native surface serving local `.pmtiles` v3 & `.mbtiles` over `127.0.0.1`, 4 outdoor cartographic styles (`Topo Day`, `Snow/Glare`, `Night Vision`, `Hazard Focus`), 2D/3D pitch, 10-Layer Toggle Drawer (`L01–L10`), 4D Temporal Engine with dual-epoch opacity slider, and Structured Entity Inspector Sheet.
  - **Offline FTS5 Search:** `<50ms` multilingual English + Devanagari + phonetic search with category filters and geodesic proximity ranking.
  - **Offline Elevation-Aware Router:** `Trek Foot`, `4x4 Jeep`, and `Highway` profiles, interactive elevation profile chart (distance vs MSL elevation), Tobler & Naismith duration estimates, turn-by-turn hazard notes, and off-route deviation haptic alert.
  - **Mountain GNSS & Rescue Toolkit:** Multi-constellation satellite dashboard (GPS, GLONASS, Galileo, BeiDou), EGM96 orthometric MSL altimeter, barometer weather-drop alert, Foreground Location Service GPX/GeoJSON track recorder surviving screen-off/process death, nearest verified Helipads/Hazards, and copyable/SMS-ready **Offline SOS Payload**.
  - **Field Ground-Truthing & Pack Manager:** Offline field audit logger with geotagged photo attachment, one-tap RFC-7946 GeoJSON / KML 2.2 / GPX 1.1 export, Android SAF `.pmtiles`/`.mbtiles`/`.db` importer with mandatory SHA-256 checksum verification before mounting, and live `OFFLINE_STRICT_MODE` firewall probe.

---

## Verified Test, Build & On-Device Status

| Check | Engine / Device | Observed Result |
|---|---|---|
| Data Pipeline Validation & SHA-256 Manifest (`tests/test_pipeline.py`) | `pytest 9.2.0` | **3/3 PASSED** (`0` failed) |
| Geodetic Math & Official NGA EGM96 Grid (`CoreGeoTest`) | JUnit 5 (`1.11.4`) | **5/5 PASSED** (`0` failed) |
| Offline Firewall, PMTiles v3 & Zero-Leak Styles (`OfflineComponentsTest`) | JUnit 5 (`1.11.4`) | **3/3 PASSED** (`0` failed) |
| Signed Android 15 ARM64 APK (`NepalTipToToe-v1.0.4.apk`, `22.5 MB`) | Kotlin `2.3.10` + MapLibre `13.8.1` + `aapt2` + `D8` + `apksig` | **EXIT 0 • `VERIFIED=true V2=true V3=true ERRORS=0`** |
| Live On-Device Verification (Android 15 `arm64-v8a`) | Physical device (`np.org.nepaltiptotoe v1.0.4`) | **ALL 5 SCREENS VERIFIED CRASH-FREE** (`5 ms` FTS5, EGM96 `-49.30 m` live fix, `OFFLINE_STRICT_MODE` verified blocking `example.com`) |
| Full-Country Docker Tile/DEM/GraphHopper Pipeline & `./gradlew assembleRelease` | Desktop Docker + GitHub Actions CI | **Not executed on mobile phone** — reproducible scripts & [`docs/ci-workflow-template.yml`](docs/ci-workflow-template.yml) included |

### Release Artifact Checksum (`v1.0.4`)
- **APK:** `NepalTipToToe-v1.0.4.apk` (`23,009,395` bytes — available in GitHub Releases)
- **SHA-256:** `6375dad1c6da68a803a3d88ffbc80ea4a660f15c3b2a181864c6df70ee631478`

See [docs/ARCHITECTURE_AND_SCHEMAS.md](docs/ARCHITECTURE_AND_SCHEMAS.md) for full architecture, schema definitions, Docker pipeline commands, Gradle commands, and ADB sideload instructions.
