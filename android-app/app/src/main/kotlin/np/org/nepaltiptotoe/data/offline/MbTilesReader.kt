package np.org.nepaltiptotoe.data.offline

import android.database.sqlite.SQLiteDatabase
import android.graphics.BitmapFactory
import np.org.nepaltiptotoe.geo.DemTerrainMath
import np.org.nepaltiptotoe.geo.GeoCoordinate
import java.io.Closeable
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Read-only Offline MBTiles (SQLite) Archive Reader for Raster/Terrarium DEM and Vector Tiles.
 * Handles exact XYZ -> TMS Y-flip and real-time on-device Terrarium RGB pixel elevation queries.
 */
class MbTilesReader(val file: File) : Closeable {
    private val db: SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)

    val metadata: Map<String, String> by lazy {
        val map = mutableMapOf<String, String>()
        runCatching {
            db.rawQuery("SELECT name, value FROM metadata", null).use { c ->
                while (c.moveToNext()) {
                    map[c.getString(0)] = c.getString(1) ?: ""
                }
            }
        }
        map
    }

    val format: String get() = metadata["format"]?.lowercase() ?: "png"
    val maxZoom: Int get() = metadata["maxzoom"]?.toIntOrNull() ?: 12

    fun getTileBytes(z: Int, x: Int, xyzY: Int): ByteArray? {
        val tmsY = ((1 shl z) - 1) - xyzY
        return runCatching {
            db.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=? LIMIT 1",
                arrayOf(z.toString(), x.toString(), tmsY.toString())
            ).use { c ->
                if (c.moveToFirst()) c.getBlob(0) else null
            }
        }.getOrNull()
    }

    /**
     * Real-time on-device DEM elevation lookup from local Terrarium RGB raster tile (meters MSL).
     * Returns null if tile is not present in this MBTiles pack.
     */
    fun sampleTerrariumElevationMeters(coord: GeoCoordinate, zoom: Int = maxZoom.coerceIn(5, 12)): Double? {
        val n = (1 shl zoom).toDouble()
        val xFloat = (coord.lon + 180.0) / 360.0 * n
        val latRad = Math.toRadians(coord.lat.coerceIn(-85.0511, 85.0511))
        val yFloat = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
        val tx = floor(xFloat).toInt().coerceIn(0, (1 shl zoom) - 1)
        val ty = floor(yFloat).toInt().coerceIn(0, (1 shl zoom) - 1)
        val bytes = getTileBytes(zoom, tx, ty) ?: return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return try {
            val px = ((xFloat - tx) * bmp.width).toInt().coerceIn(0, bmp.width - 1)
            val py = ((yFloat - ty) * bmp.height).toInt().coerceIn(0, bmp.height - 1)
            val pixel = bmp.getPixel(px, py)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            DemTerrainMath.decodeTerrariumRgb(r, g, b)
        } finally {
            bmp.recycle()
        }
    }

    override fun close() {
        runCatching { db.close() }
    }
}
