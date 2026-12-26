-- Nepal Tip-to-Toe Master Offline Spatial Database Schema (SQLite 3 + FTS5 + R-Tree)
-- CRS: WGS 84 (EPSG:4326), decimal degrees (IEEE-754 double), Elevation: MSL orthometric meters (EGM96/EGM2008)

PRAGMA journal_mode = DELETE;
PRAGMA synchronous = NORMAL;
PRAGMA encoding = 'UTF-8';

CREATE TABLE IF NOT EXISTS metadata (
    key TEXT PRIMARY KEY NOT NULL,
    value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS features (
    rowid INTEGER PRIMARY KEY AUTOINCREMENT,
    feature_id TEXT NOT NULL UNIQUE,
    name TEXT NOT NULL,
    name_ne TEXT NOT NULL DEFAULT 'UNKNOWN',
    aliases TEXT NOT NULL DEFAULT '',
    layer_code TEXT NOT NULL CHECK (layer_code IN ('L01','L02','L03','L04','L05','L06','L07','L08','L09','L10')),
    category TEXT NOT NULL,
    temporal_epoch TEXT NOT NULL CHECK (temporal_epoch IN ('WHAT_WAS','WHAT_IS','WHAT_IS_TO_BE','MULTI_EPOCH')),
    what_was TEXT NOT NULL DEFAULT 'UNKNOWN',
    what_is TEXT NOT NULL DEFAULT 'UNKNOWN',
    what_is_to_be TEXT NOT NULL DEFAULT 'UNKNOWN',
    elevation_m REAL,
    physiographic_zone TEXT NOT NULL DEFAULT 'UNKNOWN',
    province TEXT NOT NULL DEFAULT 'UNKNOWN',
    district TEXT NOT NULL DEFAULT 'UNKNOWN',
    palika TEXT NOT NULL DEFAULT 'UNKNOWN',
    helipad_telecom TEXT NOT NULL DEFAULT 'UNKNOWN',
    infra_gaps TEXT NOT NULL DEFAULT 'UNKNOWN',
    target_horizon TEXT NOT NULL DEFAULT 'UNKNOWN',
    details TEXT NOT NULL DEFAULT 'UNKNOWN',
    source TEXT NOT NULL,
    verification_status TEXT NOT NULL CHECK (
        verification_status IN (
            'FIELD_VERIFIED',
            'OFFICIAL_SURVEY',
            'OSM_COMMUNITY',
            'PROJECTED_FUTURE',
            'UNVERIFIED_ORAL_HISTORY'
        )
    ),
    last_verified_utc TEXT NOT NULL DEFAULT 'UNKNOWN',
    confidence_score REAL NOT NULL CHECK (confidence_score >= 0.0 AND confidence_score <= 1.0),
    geometry_type TEXT NOT NULL,
    lat REAL NOT NULL CHECK (lat >= 26.347 AND lat <= 30.447),
    lon REAL NOT NULL CHECK (lon >= 80.058 AND lon <= 88.201),
    min_lat REAL NOT NULL,
    max_lat REAL NOT NULL,
    min_lon REAL NOT NULL,
    max_lon REAL NOT NULL,
    geojson_geometry TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_features_layer ON features(layer_code);
CREATE INDEX IF NOT EXISTS idx_features_category ON features(category);
CREATE INDEX IF NOT EXISTS idx_features_epoch ON features(temporal_epoch);
CREATE INDEX IF NOT EXISTS idx_features_province ON features(province);
CREATE INDEX IF NOT EXISTS idx_features_lat_lon ON features(lat, lon);

-- Full-Text Search (FTS5) for <50ms multilingual offline geocoding (English + Devanagari + phonetic aliases)
CREATE VIRTUAL TABLE IF NOT EXISTS features_fts USING fts5(
    feature_id UNINDEXED,
    name,
    name_ne,
    aliases,
    category,
    province,
    district,
    palika,
    what_was,
    what_is,
    what_is_to_be,
    details,
    content='features',
    content_rowid='rowid',
    tokenize='unicode61 remove_diacritics 2'
);

-- Spatial R-Tree index for instant viewport bbox & proximity queries
CREATE VIRTUAL TABLE IF NOT EXISTS features_rtree USING rtree(
    id,
    min_lon, max_lon,
    min_lat, max_lat
);

-- Elevation-aware Corridor & Trail Routing Graph (Embedded fallback + companion to GraphHopper pack)
CREATE TABLE IF NOT EXISTS routing_nodes (
    node_id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL,
    lat REAL NOT NULL,
    lon REAL NOT NULL,
    elevation_m REAL,
    corridor TEXT NOT NULL,
    source TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS routing_edges (
    edge_id INTEGER PRIMARY KEY AUTOINCREMENT,
    from_node TEXT NOT NULL REFERENCES routing_nodes(node_id),
    to_node TEXT NOT NULL REFERENCES routing_nodes(node_id),
    profile_trek INTEGER NOT NULL DEFAULT 1,
    profile_4x4 INTEGER NOT NULL DEFAULT 0,
    profile_highway INTEGER NOT NULL DEFAULT 0,
    distance_m REAL NOT NULL,
    ascent_m REAL NOT NULL DEFAULT 0.0,
    descent_m REAL NOT NULL DEFAULT 0.0,
    surface TEXT NOT NULL DEFAULT 'UNKNOWN',
    hazard_note TEXT NOT NULL DEFAULT 'UNKNOWN',
    geometry_coords_json TEXT NOT NULL,
    source TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_routing_edges_from ON routing_edges(from_node);
CREATE INDEX IF NOT EXISTS idx_routing_edges_to ON routing_edges(to_node);
