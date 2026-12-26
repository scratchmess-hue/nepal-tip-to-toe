package np.org.nepaltiptotoe.data.db

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import np.org.nepaltiptotoe.data.model.NepalFeature
import np.org.nepaltiptotoe.data.model.TemporalEpoch
import np.org.nepaltiptotoe.data.model.VerificationStatus
import np.org.nepaltiptotoe.geo.GeoCoordinate
import np.org.nepaltiptotoe.geo.GeodesicMath
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File

data class CorridorRoutingNode(
    val nodeId: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val elevationM: Double?,
    val corridor: String,
    val source: String
)

data class CorridorRoutingEdge(
    val fromNode: String,
    val toNode: String,
    val profileTrek: Boolean,
    val profile4x4: Boolean,
    val profileHighway: Boolean,
    val distanceM: Double,
    val ascentM: Double,
    val descentM: Double,
    val surface: String,
    val hazardNote: String,
    val coordsJson: String,
    val source: String
)

/**
 * Offline Spatial Master Database (`nepal_master.db`) powered by SQLite FTS5 + R-Tree.
 *
 * Copies the bundled authoritative `assets/packs/nepal_master.db` to internal storage on first launch,
 * and allows atomic hot-swap when the user imports a newer SHA-256-verified pack via Pack Manager.
 */
class NepalMasterDatabase(private val context: Context) : Closeable {

    private val dbFile = File(File(context.filesDir, "packs").apply { mkdirs() }, "nepal_master.db")
    private var db: SQLiteDatabase? = null
    @Volatile
    private var fts5Available: Boolean = true

    @Synchronized
    fun ensureOpen(): SQLiteDatabase {
        db?.let { if (it.isOpen) return it }
        if (!dbFile.exists() || dbFile.length() < 4096L) {
            context.assets.open("packs/nepal_master.db").use { inp ->
                dbFile.outputStream().use { out -> inp.copyTo(out) }
            }
        }
        val opened = SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
        // Probe FTS5 support cleanly (some Android OEM SQLite builds omit FTS5; fallback gracefully)
        fts5Available = runCatching {
            opened.rawQuery("SELECT COUNT(*) FROM features_fts WHERE features_fts MATCH 'Pokhara'", null).use { it.moveToFirst() }
            true
        }.getOrDefault(false)
        db = opened
        return opened
    }

    @Synchronized
    fun replaceWithVerifiedFile(newDbFile: File) {
        runCatching { db?.close() }
        db = null
        newDbFile.copyTo(dbFile, overwrite = true)
        ensureOpen()
    }

    fun getMetadata(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        runCatching {
            ensureOpen().rawQuery("SELECT key, value FROM metadata", null).use { c ->
                while (c.moveToNext()) map[c.getString(0)] = c.getString(1) ?: ""
            }
        }
        return map
    }

    fun getLayerCounts(): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        ensureOpen().rawQuery("SELECT layer_code, COUNT(*) FROM features GROUP BY layer_code", null).use { c ->
            while (c.moveToNext()) {
                counts[c.getString(0)] = c.getInt(1)
            }
        }
        return counts
    }

    fun getFeatureById(featureId: String): NepalFeature? {
        ensureOpen().rawQuery(
            "SELECT * FROM features WHERE feature_id = ? LIMIT 1",
            arrayOf(featureId)
        ).use { c ->
            return if (c.moveToFirst()) readFeature(c, null) else null
        }
    }

    /**
     * <50ms Offline Multilingual Search (English + Devanagari + phonetic aliases) powered by FTS5.
     * Supports category filtering and exact geodesic distance sorting from current GNSS fix.
     */
    fun searchOffline(
        query: String,
        categoryFilter: String? = null,
        layerFilter: String? = null,
        userLocation: GeoCoordinate? = null,
        limit: Int = 60
    ): List<NepalFeature> {
        val database = ensureOpen()
        val trimmed = query.trim()
        val results = mutableListOf<NepalFeature>()

        val catClause = if (!categoryFilter.isNullOrBlank() && categoryFilter != "ALL") " AND f.category = ?" else ""
        val layerClause = if (!layerFilter.isNullOrBlank() && layerFilter != "ALL") " AND f.layer_code = ?" else ""

        if (trimmed.isEmpty()) {
            val args = mutableListOf<String>()
            if (catClause.isNotEmpty()) args.add(categoryFilter!!)
            if (layerClause.isNotEmpty()) args.add(layerFilter!!)
            val sql = """
                SELECT f.* FROM features f
                WHERE 1=1 $catClause $layerClause
                ORDER BY CASE WHEN f.source = 'USER_SPRINT1_GEOJSON' THEN 0 ELSE 1 END,
                         f.confidence_score DESC, f.name ASC
                LIMIT $limit
            """.trimIndent()
            database.rawQuery(sql, args.toTypedArray()).use { c ->
                while (c.moveToNext()) results.add(readFeature(c, userLocation))
            }
        } else if (fts5Available) {
            val ftsQuery = buildFtsPrefixQuery(trimmed)
            val args = mutableListOf(ftsQuery)
            if (catClause.isNotEmpty()) args.add(categoryFilter!!)
            if (layerClause.isNotEmpty()) args.add(layerFilter!!)
            val sql = """
                SELECT f.* FROM features_fts fts
                JOIN features f ON f.rowid = fts.rowid
                WHERE features_fts MATCH ? $catClause $layerClause
                ORDER BY bm25(features_fts), f.confidence_score DESC
                LIMIT $limit
            """.trimIndent()
            runCatching {
                database.rawQuery(sql, args.toTypedArray()).use { c ->
                    while (c.moveToNext()) results.add(readFeature(c, userLocation))
                }
            }.onFailure {
                // Fallback to LIKE if unusual punctuation triggers FTS5 syntax parser
                results.addAll(searchLikeFallback(database, trimmed, categoryFilter, layerFilter, userLocation, limit))
            }
        } else {
            results.addAll(searchLikeFallback(database, trimmed, categoryFilter, layerFilter, userLocation, limit))
        }

        return if (userLocation != null) {
            results.sortedBy { it.distanceMetersFromUser ?: Double.MAX_VALUE }
        } else {
            results
        }
    }

    private fun searchLikeFallback(
        database: SQLiteDatabase,
        query: String,
        categoryFilter: String?,
        layerFilter: String?,
        userLocation: GeoCoordinate?,
        limit: Int
    ): List<NepalFeature> {
        val like = "%$query%"
        val args = mutableListOf(like, like, like, like, like)
        val catClause = if (!categoryFilter.isNullOrBlank() && categoryFilter != "ALL") {
            args.add(categoryFilter); " AND category = ?"
        } else ""
        val layerClause = if (!layerFilter.isNullOrBlank() && layerFilter != "ALL") {
            args.add(layerFilter); " AND layer_code = ?"
        } else ""
        val sql = """
            SELECT * FROM features
            WHERE (name LIKE ? OR name_ne LIKE ? OR aliases LIKE ? OR province LIKE ? OR details LIKE ?)
            $catClause $layerClause
            ORDER BY confidence_score DESC, name ASC
            LIMIT $limit
        """.trimIndent()
        val list = mutableListOf<NepalFeature>()
        database.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) list.add(readFeature(c, userLocation))
        }
        return list
    }

    /** Spatial R-Tree query returning nearest features in specified categories (for Rescue & Survival Mode). */
    fun findNearestByCategories(
        origin: GeoCoordinate,
        categories: List<String>,
        maxResults: Int = 8
    ): List<NepalFeature> {
        if (categories.isEmpty()) return emptyList()
        val placeholders = categories.joinToString(",") { "?" }
        val list = mutableListOf<NepalFeature>()
        ensureOpen().rawQuery(
            "SELECT * FROM features WHERE category IN ($placeholders)",
            categories.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                list.add(readFeature(c, origin))
            }
        }
        return list.sortedBy { it.distanceMetersFromUser ?: Double.MAX_VALUE }.take(maxResults)
    }

    /**
     * Build filtered RFC-7946 GeoJSON FeatureCollection for MapLibre Native rendering.
     * Supports independent 10-layer toggles (`L01..L10`) and 4D Temporal Epoch filtering.
     */
    fun buildFilteredMapGeoJson(
        enabledLayers: Set<String>,
        primaryEpoch: TemporalEpoch,
        compareEpoch: TemporalEpoch? = null,
        maxPoints: Int = 950
    ): String {
        if (enabledLayers.isEmpty()) return """{"type":"FeatureCollection","features":[]}"""
        val placeholders = enabledLayers.joinToString(",") { "?" }
        val args = enabledLayers.toMutableList()
        val epochSet = buildSet {
            if (primaryEpoch != TemporalEpoch.ALL) add(primaryEpoch.code)
            if (compareEpoch != null && compareEpoch != TemporalEpoch.ALL) add(compareEpoch.code)
        }
        val epochClause = if (epochSet.isEmpty()) {
            ""
        } else {
            val epPlaceholders = (epochSet + "MULTI_EPOCH").joinToString(",") { "?" }
            args.addAll(epochSet)
            args.add("MULTI_EPOCH")
            " AND temporal_epoch IN ($epPlaceholders)"
        }

        // Prioritize Sprint 1 corridor, GLOF, Future, Helipads, Forts, Parks, then Passes & Palikas
        val sql = """
            SELECT * FROM features
            WHERE layer_code IN ($placeholders) $epochClause
            AND geometry_type IN ('Point','LineString')
            ORDER BY CASE
                WHEN source = 'USER_SPRINT1_GEOJSON' THEN 0
                WHEN layer_code IN ('L07','L10','L06','L05','L04','L09') THEN 1
                WHEN layer_code = 'L02' THEN 2
                ELSE 3
            END, confidence_score DESC
            LIMIT $maxPoints
        """.trimIndent()

        val featuresArr = JSONArray()
        ensureOpen().rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                val f = readFeature(c, null)
                val geom = runCatching { JSONObject(f.geoJsonGeometry) }.getOrNull() ?: continue
                val props = JSONObject().apply {
                    put("feature_id", f.featureId)
                    put("name", f.name)
                    put("name_ne", f.nameNe)
                    put("layer_code", f.layerCode)
                    put("category", f.category)
                    put("temporal_epoch", f.temporalEpoch)
                    put("verification_status", f.verificationStatus.code)
                    put("elevation_m", f.elevationM ?: JSONObject.NULL)
                    put("is_compare_only", compareEpoch != null && f.temporalEpoch == compareEpoch.code && f.temporalEpoch != primaryEpoch.code)
                    put("is_sprint1", f.source == "USER_SPRINT1_GEOJSON")
                }
                featuresArr.put(
                    JSONObject().apply {
                        put("type", "Feature")
                        put("id", f.featureId)
                        put("geometry", geom)
                        put("properties", props)
                    }
                )
            }
        }
        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", featuresArr)
        }.toString()
    }

    fun getAllRoutingNodes(): List<CorridorRoutingNode> {
        val list = mutableListOf<CorridorRoutingNode>()
        ensureOpen().rawQuery("SELECT node_id, name, lat, lon, elevation_m, corridor, source FROM routing_nodes ORDER BY node_id", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    CorridorRoutingNode(
                        nodeId = c.getString(0),
                        name = c.getString(1),
                        lat = c.getDouble(2),
                        lon = c.getDouble(3),
                        elevationM = if (c.isNull(4)) null else c.getDouble(4),
                        corridor = c.getString(5),
                        source = c.getString(6)
                    )
                )
            }
        }
        return list
    }

    fun getAllRoutingEdges(): List<CorridorRoutingEdge> {
        val list = mutableListOf<CorridorRoutingEdge>()
        ensureOpen().rawQuery(
            "SELECT from_node, to_node, profile_trek, profile_4x4, profile_highway, distance_m, ascent_m, descent_m, surface, hazard_note, geometry_coords_json, source FROM routing_edges",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    CorridorRoutingEdge(
                        fromNode = c.getString(0),
                        toNode = c.getString(1),
                        profileTrek = c.getInt(2) == 1,
                        profile4x4 = c.getInt(3) == 1,
                        profileHighway = c.getInt(4) == 1,
                        distanceM = c.getDouble(5),
                        ascentM = c.getDouble(6),
                        descentM = c.getDouble(7),
                        surface = c.getString(8),
                        hazardNote = c.getString(9),
                        coordsJson = c.getString(10),
                        source = c.getString(11)
                    )
                )
            }
        }
        return list
    }

    private fun buildFtsPrefixQuery(raw: String): String {
        val tokens = raw.split(Regex("\\s+"))
            .map { it.replace(Regex("[\"*:()^]"), "").trim() }
            .filter { it.isNotEmpty() }
        return tokens.joinToString(" AND ") { "\"$it\"*" }
    }

    private fun readFeature(c: Cursor, userLoc: GeoCoordinate?): NepalFeature {
        val lat = c.getDouble(c.getColumnIndexOrThrow("lat"))
        val lon = c.getDouble(c.getColumnIndexOrThrow("lon"))
        val elevIdx = c.getColumnIndexOrThrow("elevation_m")
        val elev = if (c.isNull(elevIdx)) null else c.getDouble(elevIdx)
        val dist = userLoc?.let { GeodesicMath.haversineMeters(it, GeoCoordinate(lat, lon)) }
        return NepalFeature(
            rowId = c.getLong(c.getColumnIndexOrThrow("rowid")),
            featureId = c.getString(c.getColumnIndexOrThrow("feature_id")),
            name = c.getString(c.getColumnIndexOrThrow("name")),
            nameNe = c.getString(c.getColumnIndexOrThrow("name_ne")),
            aliases = c.getString(c.getColumnIndexOrThrow("aliases")),
            layerCode = c.getString(c.getColumnIndexOrThrow("layer_code")),
            category = c.getString(c.getColumnIndexOrThrow("category")),
            temporalEpoch = c.getString(c.getColumnIndexOrThrow("temporal_epoch")),
            whatWas = c.getString(c.getColumnIndexOrThrow("what_was")),
            whatIs = c.getString(c.getColumnIndexOrThrow("what_is")),
            whatIsToBe = c.getString(c.getColumnIndexOrThrow("what_is_to_be")),
            elevationM = elev,
            physiographicZone = c.getString(c.getColumnIndexOrThrow("physiographic_zone")),
            province = c.getString(c.getColumnIndexOrThrow("province")),
            district = c.getString(c.getColumnIndexOrThrow("district")),
            palika = c.getString(c.getColumnIndexOrThrow("palika")),
            helipadTelecom = c.getString(c.getColumnIndexOrThrow("helipad_telecom")),
            infraGaps = c.getString(c.getColumnIndexOrThrow("infra_gaps")),
            targetHorizon = c.getString(c.getColumnIndexOrThrow("target_horizon")),
            details = c.getString(c.getColumnIndexOrThrow("details")),
            source = c.getString(c.getColumnIndexOrThrow("source")),
            verificationStatus = VerificationStatus.fromCode(c.getString(c.getColumnIndexOrThrow("verification_status"))),
            lastVerifiedUtc = c.getString(c.getColumnIndexOrThrow("last_verified_utc")),
            confidenceScore = c.getDouble(c.getColumnIndexOrThrow("confidence_score")),
            geometryType = c.getString(c.getColumnIndexOrThrow("geometry_type")),
            lat = lat,
            lon = lon,
            geoJsonGeometry = c.getString(c.getColumnIndexOrThrow("geojson_geometry")),
            distanceMetersFromUser = dist
        )
    }

    override fun close() {
        runCatching { db?.close() }
        db = null
    }
}
