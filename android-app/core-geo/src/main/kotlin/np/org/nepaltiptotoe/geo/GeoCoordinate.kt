package np.org.nepaltiptotoe.geo

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Authoritative WGS 84 (EPSG:4326) coordinate with optional MSL orthometric elevation.
 * All fields are IEEE-754 64-bit doubles and strictly guarded against NaN / Infinity.
 */
data class GeoCoordinate(
    val lat: Double,
    val lon: Double,
    val elevationM: Double? = null
) {
    init {
        require(lat.isFinite() && lat in -90.0..90.0) { "Invalid WGS84 latitude: $lat" }
        require(lon.isFinite() && lon in -180.0..180.0) { "Invalid WGS84 longitude: $lon" }
        if (elevationM != null) {
            require(elevationM.isFinite()) { "Invalid elevationM: $elevationM" }
        }
    }

    fun isInsideNepalBounds(): Boolean =
        lat in NEPAL_MIN_LAT..NEPAL_MAX_LAT && lon in NEPAL_MIN_LON..NEPAL_MAX_LON

    fun toWebMercatorTile(zoom: Int): TileCoord {
        require(zoom in 0..22) { "Zoom out of range: $zoom" }
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val n = (1 shl zoom).toDouble()
        val x = floor((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, (1 shl zoom) - 1)
        val latRad = Math.toRadians(clampedLat)
        val y = floor((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n)
            .toInt()
            .coerceIn(0, (1 shl zoom) - 1)
        return TileCoord(zoom, x, y)
    }

    companion object {
        const val NEPAL_MIN_LAT = 26.347
        const val NEPAL_MAX_LAT = 30.447
        const val NEPAL_MIN_LON = 80.058
        const val NEPAL_MAX_LON = 88.201

        fun ofOrNull(lat: Double, lon: Double, elevationM: Double? = null): GeoCoordinate? {
            if (!lat.isFinite() || !lon.isFinite()) return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            if (elevationM != null && !elevationM.isFinite()) return null
            return GeoCoordinate(lat, lon, elevationM)
        }
    }
}

data class TileCoord(val z: Int, val x: Int, val y: Int) {
    /** Convert XYZ y-coordinate to TMS y-coordinate used inside MBTiles SQLite archives. */
    fun tmsY(): Int = ((1 shl z) - 1) - y

    fun toNorthWestCoordinate(): GeoCoordinate {
        val n = (1 shl z).toDouble()
        val lonDeg = x / n * 360.0 - 180.0
        val latRad = atan(sinh(PI * (1.0 - 2.0 * y / n)))
        return GeoCoordinate(Math.toDegrees(latRad), lonDeg)
    }
}

enum class SlopeRiskClass {
    LOW,          // < 30 deg
    HIGH_RISK,    // 30..45 deg (avalanche / rockfall / landslide zone)
    EXTREME_CLIFF // > 45 deg
}

/**
 * Terrarium RGB DEM decoder & local terrain slope analyzer.
 * Formula (Mapzen / MapLibre Terrarium): elevation_m = (R * 256 + G + B / 256) - 32768
 */
object DemTerrainMath {
    fun decodeTerrariumRgb(r: Int, g: Int, b: Int): Double {
        require(r in 0..255 && g in 0..255 && b in 0..255) { "RGB out of 0..255 range" }
        return (r * 256.0 + g.toDouble() + b / 256.0) - 32768.0
    }

    fun encodeTerrariumRgb(elevationM: Double): Triple<Int, Int, Int> {
        require(elevationM.isFinite()) { "Non-finite elevation: $elevationM" }
        val v = (elevationM + 32768.0).coerceIn(0.0, 65535.996)
        val r = floor(v / 256.0).toInt().coerceIn(0, 255)
        val g = floor(v).toInt().mod(256)
        val b = floor((v - floor(v)) * 256.0).toInt().coerceIn(0, 255)
        return Triple(r, g, b)
    }

    /** Compute terrain slope angle in degrees from finite difference gradients dz/dx and dz/dy. */
    fun slopeDegrees(dzDx: Double, dzDy: Double): Double {
        if (!dzDx.isFinite() || !dzDy.isFinite()) return 0.0
        return Math.toDegrees(atan(hypot(dzDx, dzDy)))
    }

    fun classifySlopeHazard(slopeDeg: Double): SlopeRiskClass = when {
        !slopeDeg.isFinite() || slopeDeg < 30.0 -> SlopeRiskClass.LOW
        slopeDeg < 45.0 -> SlopeRiskClass.HIGH_RISK
        else -> SlopeRiskClass.EXTREME_CLIFF
    }
}
