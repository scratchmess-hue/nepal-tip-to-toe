package np.org.nepaltiptotoe.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import np.org.nepaltiptotoe.data.model.FieldAuditRecord
import np.org.nepaltiptotoe.data.model.OfflinePackRecord
import np.org.nepaltiptotoe.data.model.TrackPointRecord
import np.org.nepaltiptotoe.data.model.TrackSessionRecord

// ============================================================================
// Room Schema Definitions (used by Gradle Room KSP compiler + schema inspection)
// ============================================================================

@Entity(tableName = "field_audits")
data class FieldAuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val auditUuid: String,
    val title: String,
    val category: String,
    val layerCode: String,
    val temporalEpoch: String,
    val verificationStatus: String,
    val lat: Double,
    val lon: Double,
    val elevationMslM: Double?,
    val horizontalAccuracyM: Double?,
    val notes: String,
    val photoPath: String?,
    val createdUtc: String,
    val exported: Int = 0
)

@Entity(tableName = "track_sessions")
data class TrackSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startedUtc: String,
    val endedUtc: String?,
    val pointCount: Int,
    val distanceMeters: Double,
    val ascentMeters: Double,
    val descentMeters: Double,
    val active: Int
)

@Entity(tableName = "track_points")
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val timestampMs: Long,
    val lat: Double,
    val lon: Double,
    val ellipsoidalAltM: Double?,
    val geoidUndulationM: Double?,
    val mslAltM: Double?,
    val baroPressureHpa: Double?,
    val accuracyM: Double?,
    val speedMps: Double?,
    val satellitesUsed: Int
)

@Entity(tableName = "offline_packs")
data class OfflinePackEntity(
    @PrimaryKey val packId: String,
    val title: String,
    val kind: String,
    val filePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val verified: Int,
    val installedUtc: String,
    val active: Int
)

@Dao
interface FieldUserDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAudit(entity: FieldAuditEntity): Long

    @Query("SELECT * FROM field_audits ORDER BY id DESC")
    suspend fun listAudits(): List<FieldAuditEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPack(entity: OfflinePackEntity)

    @Query("SELECT * FROM offline_packs ORDER BY kind ASC, title ASC")
    suspend fun listPacks(): List<OfflinePackEntity>
}

@Database(
    entities = [FieldAuditEntity::class, TrackSessionEntity::class, TrackPointEntity::class, OfflinePackEntity::class],
    version = 1,
    exportSchema = false
)
abstract class NepalFieldRoomDatabase : RoomDatabase() {
    abstract fun fieldUserDao(): FieldUserDao
}

// ============================================================================
// Crash-Resilient WAL SQLite Store (runs identically in Gradle & ARM64 builds)
// ============================================================================

class FieldUserStore(context: Context) : SQLiteOpenHelper(context, "nepal_user_field.db", null, 1) {

    private val _audits = MutableStateFlow<List<FieldAuditRecord>>(emptyList())
    val audits: StateFlow<List<FieldAuditRecord>> = _audits.asStateFlow()

    private val _sessions = MutableStateFlow<List<TrackSessionRecord>>(emptyList())
    val sessions: StateFlow<List<TrackSessionRecord>> = _sessions.asStateFlow()

    private val _packs = MutableStateFlow<List<OfflinePackRecord>>(emptyList())
    val packs: StateFlow<List<OfflinePackRecord>> = _packs.asStateFlow()

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS field_audits (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                auditUuid TEXT NOT NULL UNIQUE,
                title TEXT NOT NULL,
                category TEXT NOT NULL,
                layerCode TEXT NOT NULL,
                temporalEpoch TEXT NOT NULL,
                verificationStatus TEXT NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                elevationMslM REAL,
                horizontalAccuracyM REAL,
                notes TEXT NOT NULL,
                photoPath TEXT,
                createdUtc TEXT NOT NULL,
                exported INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS track_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                startedUtc TEXT NOT NULL,
                endedUtc TEXT,
                pointCount INTEGER NOT NULL DEFAULT 0,
                distanceMeters REAL NOT NULL DEFAULT 0.0,
                ascentMeters REAL NOT NULL DEFAULT 0.0,
                descentMeters REAL NOT NULL DEFAULT 0.0,
                active INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS track_points (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sessionId INTEGER NOT NULL,
                timestampMs INTEGER NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                ellipsoidalAltM REAL,
                geoidUndulationM REAL,
                mslAltM REAL,
                baroPressureHpa REAL,
                accuracyM REAL,
                speedMps REAL,
                satellitesUsed INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_track_points_session ON track_points(sessionId, timestampMs)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS offline_packs (
                packId TEXT PRIMARY KEY NOT NULL,
                title TEXT NOT NULL,
                kind TEXT NOT NULL,
                filePath TEXT NOT NULL,
                sizeBytes INTEGER NOT NULL,
                sha256 TEXT NOT NULL,
                verified INTEGER NOT NULL DEFAULT 1,
                installedUtc TEXT NOT NULL,
                active INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun refreshAll() {
        _audits.value = listAudits()
        _sessions.value = listSessions()
        _packs.value = listPacks()
    }

    fun insertAudit(record: FieldAuditRecord): Long {
        val cv = ContentValues().apply {
            put("auditUuid", record.auditUuid)
            put("title", record.title)
            put("category", record.category)
            put("layerCode", record.layerCode)
            put("temporalEpoch", record.temporalEpoch)
            put("verificationStatus", record.verificationStatus)
            put("lat", record.lat)
            put("lon", record.lon)
            if (record.elevationMslM != null) put("elevationMslM", record.elevationMslM) else putNull("elevationMslM")
            if (record.horizontalAccuracyM != null) put("horizontalAccuracyM", record.horizontalAccuracyM) else putNull("horizontalAccuracyM")
            put("notes", record.notes)
            if (record.photoPath != null) put("photoPath", record.photoPath) else putNull("photoPath")
            put("createdUtc", record.createdUtc)
            put("exported", if (record.exported) 1 else 0)
        }
        val id = writableDatabase.insertWithOnConflict("field_audits", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        _audits.value = listAudits()
        return id
    }

    fun deleteAudit(id: Long) {
        writableDatabase.delete("field_audits", "id=?", arrayOf(id.toString()))
        _audits.value = listAudits()
    }

    fun markAllAuditsExported() {
        val cv = ContentValues().apply { put("exported", 1) }
        writableDatabase.update("field_audits", cv, null, null)
        _audits.value = listAudits()
    }

    fun listAudits(): List<FieldAuditRecord> {
        val out = mutableListOf<FieldAuditRecord>()
        readableDatabase.rawQuery("SELECT * FROM field_audits ORDER BY id DESC", null).use { c ->
            while (c.moveToNext()) {
                out.add(
                    FieldAuditRecord(
                        id = c.getLong(0),
                        auditUuid = c.getString(1),
                        title = c.getString(2),
                        category = c.getString(3),
                        layerCode = c.getString(4),
                        temporalEpoch = c.getString(5),
                        verificationStatus = c.getString(6),
                        lat = c.getDouble(7),
                        lon = c.getDouble(8),
                        elevationMslM = if (c.isNull(9)) null else c.getDouble(9),
                        horizontalAccuracyM = if (c.isNull(10)) null else c.getDouble(10),
                        notes = c.getString(11),
                        photoPath = if (c.isNull(12)) null else c.getString(12),
                        createdUtc = c.getString(13),
                        exported = c.getInt(14) == 1
                    )
                )
            }
        }
        return out
    }

    fun startTrackSession(name: String, startedUtc: String): Long {
        val cv = ContentValues().apply {
            put("name", name)
            put("startedUtc", startedUtc)
            put("active", 1)
        }
        val id = writableDatabase.insert("track_sessions", null, cv)
        _sessions.value = listSessions()
        return id
    }

    fun appendTrackPoint(pt: TrackPointRecord, deltaDistM: Double, deltaAscentM: Double, deltaDescentM: Double) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("sessionId", pt.sessionId)
                put("timestampMs", pt.timestampMs)
                put("lat", pt.lat)
                put("lon", pt.lon)
                pt.ellipsoidalAltM?.let { put("ellipsoidalAltM", it) }
                pt.geoidUndulationM?.let { put("geoidUndulationM", it) }
                pt.mslAltM?.let { put("mslAltM", it) }
                pt.baroPressureHpa?.let { put("baroPressureHpa", it) }
                pt.accuracyM?.let { put("accuracyM", it) }
                pt.speedMps?.let { put("speedMps", it) }
                put("satellitesUsed", pt.satellitesUsed)
            }
            db.insert("track_points", null, cv)
            db.execSQL(
                "UPDATE track_sessions SET pointCount = pointCount + 1, distanceMeters = distanceMeters + ?, ascentMeters = ascentMeters + ?, descentMeters = descentMeters + ? WHERE id = ?",
                arrayOf<Any>(deltaDistM, deltaAscentM, deltaDescentM, pt.sessionId)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        _sessions.value = listSessions()
    }

    fun finishTrackSession(sessionId: Long, endedUtc: String) {
        val cv = ContentValues().apply {
            put("endedUtc", endedUtc)
            put("active", 0)
        }
        writableDatabase.update("track_sessions", cv, "id=?", arrayOf(sessionId.toString()))
        _sessions.value = listSessions()
    }

    fun getActiveSession(): TrackSessionRecord? = listSessions().firstOrNull { it.active }

    fun listSessions(): List<TrackSessionRecord> {
        val out = mutableListOf<TrackSessionRecord>()
        readableDatabase.rawQuery("SELECT * FROM track_sessions ORDER BY id DESC", null).use { c ->
            while (c.moveToNext()) {
                out.add(
                    TrackSessionRecord(
                        id = c.getLong(0),
                        name = c.getString(1),
                        startedUtc = c.getString(2),
                        endedUtc = if (c.isNull(3)) null else c.getString(3),
                        pointCount = c.getInt(4),
                        distanceMeters = c.getDouble(5),
                        ascentMeters = c.getDouble(6),
                        descentMeters = c.getDouble(7),
                        active = c.getInt(8) == 1
                    )
                )
            }
        }
        return out
    }

    fun listTrackPoints(sessionId: Long): List<TrackPointRecord> {
        val out = mutableListOf<TrackPointRecord>()
        readableDatabase.rawQuery(
            "SELECT * FROM track_points WHERE sessionId=? ORDER BY timestampMs ASC",
            arrayOf(sessionId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    TrackPointRecord(
                        id = c.getLong(0),
                        sessionId = c.getLong(1),
                        timestampMs = c.getLong(2),
                        lat = c.getDouble(3),
                        lon = c.getDouble(4),
                        ellipsoidalAltM = if (c.isNull(5)) null else c.getDouble(5),
                        geoidUndulationM = if (c.isNull(6)) null else c.getDouble(6),
                        mslAltM = if (c.isNull(7)) null else c.getDouble(7),
                        baroPressureHpa = if (c.isNull(8)) null else c.getDouble(8),
                        accuracyM = if (c.isNull(9)) null else c.getDouble(9),
                        speedMps = if (c.isNull(10)) null else c.getDouble(10),
                        satellitesUsed = c.getInt(11)
                    )
                )
            }
        }
        return out
    }

    fun upsertPack(pack: OfflinePackRecord) {
        val cv = ContentValues().apply {
            put("packId", pack.packId)
            put("title", pack.title)
            put("kind", pack.kind)
            put("filePath", pack.filePath)
            put("sizeBytes", pack.sizeBytes)
            put("sha256", pack.sha256)
            put("verified", if (pack.verified) 1 else 0)
            put("installedUtc", pack.installedUtc)
            put("active", if (pack.active) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("offline_packs", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        _packs.value = listPacks()
    }

    fun listPacks(): List<OfflinePackRecord> {
        val out = mutableListOf<OfflinePackRecord>()
        readableDatabase.rawQuery("SELECT * FROM offline_packs ORDER BY kind ASC, title ASC", null).use { c ->
            while (c.moveToNext()) {
                out.add(
                    OfflinePackRecord(
                        packId = c.getString(0),
                        title = c.getString(1),
                        kind = c.getString(2),
                        filePath = c.getString(3),
                        sizeBytes = c.getLong(4),
                        sha256 = c.getString(5),
                        verified = c.getInt(6) == 1,
                        installedUtc = c.getString(7),
                        active = c.getInt(8) == 1
                    )
                )
            }
        }
        return out
    }
}
