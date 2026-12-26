package np.org.nepaltiptotoe.geo

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class GeodesicResult(
    val distanceMeters: Double,
    val initialBearingDeg: Double,
    val finalBearingDeg: Double
)

/**
 * Exact WGS-84 Ellipsoidal Geodesic Math (Vincenty inverse + Haversine + Off-Route Cross-Track).
 */
object GeodesicMath {
    // Official WGS-84 ellipsoid constants
    private const val WGS84_A = 6_378_137.0
    private const val WGS84_F = 1.0 / 298.257223563
    private const val WGS84_B = WGS84_A * (1.0 - WGS84_F)
    private const val MEAN_EARTH_RADIUS_M = 6_371_008.8

    /** Fast spherical Haversine distance in meters (suitable for <50ms proximity sorting). */
    fun haversineMeters(a: GeoCoordinate, b: GeoCoordinate): Double {
        val phi1 = Math.toRadians(a.lat)
        val phi2 = Math.toRadians(b.lat)
        val dPhi = Math.toRadians(b.lat - a.lat)
        val dLam = Math.toRadians(b.lon - a.lon)
        val sinP = sin(dPhi / 2.0)
        val sinL = sin(dLam / 2.0)
        val h = sinP * sinP + cos(phi1) * cos(phi2) * sinL * sinL
        return 2.0 * MEAN_EARTH_RADIUS_M * asin(min(1.0, sqrt(h)))
    }

    /**
     * Vincenty inverse formula on WGS-84 ellipsoid (millimeter accuracy across Nepal).
     * Automatically falls back to spherical Haversine for near-antipodal non-convergence.
     */
    fun vincentyInverse(a: GeoCoordinate, b: GeoCoordinate): GeodesicResult {
        if (abs(a.lat - b.lat) < 1e-12 && abs(a.lon - b.lon) < 1e-12) {
            return GeodesicResult(0.0, 0.0, 0.0)
        }
        val phi1 = Math.toRadians(a.lat)
        val phi2 = Math.toRadians(b.lat)
        val u1 = kotlin.math.atan((1.0 - WGS84_F) * tan(phi1))
        val u2 = kotlin.math.atan((1.0 - WGS84_F) * tan(phi2))
        val l = Math.toRadians(b.lon - a.lon)

        val sinU1 = sin(u1)
        val cosU1 = cos(u1)
        val sinU2 = sin(u2)
        val cosU2 = cos(u2)

        var lambda = l
        var iterLimit = 200
        var sinSigma = 0.0
        var cosSigma = 0.0
        var sigma = 0.0
        var sinAlpha = 0.0
        var cosSqAlpha = 0.0
        var cos2SigmaM = 0.0

        while (iterLimit-- > 0) {
            val sinLambda = sin(lambda)
            val cosLambda = cos(lambda)
            val t1 = cosU2 * sinLambda
            val t2 = cosU1 * sinU2 - sinU1 * cosU2 * cosLambda
            sinSigma = hypot(t1, t2)
            if (sinSigma == 0.0) return GeodesicResult(0.0, 0.0, 0.0)
            cosSigma = sinU1 * sinU2 + cosU1 * cosU2 * cosLambda
            sigma = atan2(sinSigma, cosSigma)
            sinAlpha = cosU1 * cosU2 * sinLambda / sinSigma
            cosSqAlpha = 1.0 - sinAlpha * sinAlpha
            cos2SigmaM = if (cosSqAlpha != 0.0) {
                cosSigma - 2.0 * sinU1 * sinU2 / cosSqAlpha
            } else {
                0.0
            }
            val c = WGS84_F / 16.0 * cosSqAlpha * (4.0 + WGS84_F * (4.0 - 3.0 * cosSqAlpha))
            val prevLambda = lambda
            lambda = l + (1.0 - c) * WGS84_F * sinAlpha * (
                sigma + c * sinSigma * (
                    cos2SigmaM + c * cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM)
                )
            )
            if (abs(lambda - prevLambda) <= 1e-12) break
        }

        if (iterLimit <= 0) {
            val dist = haversineMeters(a, b)
            val brg = initialBearingDeg(a, b)
            return GeodesicResult(dist, brg, brg)
        }

        val uSq = cosSqAlpha * (WGS84_A * WGS84_A - WGS84_B * WGS84_B) / (WGS84_B * WGS84_B)
        val bigA = 1.0 + uSq / 16384.0 * (4096.0 + uSq * (-768.0 + uSq * (320.0 - 175.0 * uSq)))
        val bigB = uSq / 1024.0 * (256.0 + uSq * (-128.0 + uSq * (74.0 - 47.0 * uSq)))
        val deltaSigma = bigB * sinSigma * (
            cos2SigmaM + bigB / 4.0 * (
                cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM) -
                    bigB / 6.0 * cos2SigmaM * (-3.0 + 4.0 * sinSigma * sinSigma) *
                    (-3.0 + 4.0 * cos2SigmaM * cos2SigmaM)
            )
        )
        val distMeters = WGS84_B * bigA * (sigma - deltaSigma)
        val fwdAz = (Math.toDegrees(atan2(cosU2 * sin(lambda), cosU1 * sinU2 - sinU1 * cosU2 * cos(lambda))) + 360.0) % 360.0
        val revAz = (Math.toDegrees(atan2(cosU1 * sin(lambda), -sinU1 * cosU2 + cosU1 * sinU2 * cos(lambda))) + 360.0) % 360.0
        return GeodesicResult(distMeters, fwdAz, revAz)
    }

    fun initialBearingDeg(a: GeoCoordinate, b: GeoCoordinate): Double {
        val phi1 = Math.toRadians(a.lat)
        val phi2 = Math.toRadians(b.lat)
        val dLam = Math.toRadians(b.lon - a.lon)
        val y = sin(dLam) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLam)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /**
     * Shortest distance in meters from point [p] to polyline [route] (used for off-route deviation alert).
     * Uses local equirectangular tangent projection centered at [p] for high-precision segment projection.
     */
    fun distanceToPolylineMeters(p: GeoCoordinate, route: List<GeoCoordinate>): Double {
        if (route.isEmpty()) return Double.POSITIVE_INFINITY
        if (route.size == 1) return haversineMeters(p, route[0])
        val cosLat = cos(Math.toRadians(p.lat))
        val metersPerDegLat = 111_132.92
        val metersPerDegLon = 111_319.49 * cosLat

        var best = Double.POSITIVE_INFINITY
        for (i in 0 until route.size - 1) {
            val a = route[i]
            val b = route[i + 1]
            val ax = (a.lon - p.lon) * metersPerDegLon
            val ay = (a.lat - p.lat) * metersPerDegLat
            val bx = (b.lon - p.lon) * metersPerDegLon
            val by = (b.lat - p.lat) * metersPerDegLat
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val dist = if (lenSq <= 1e-9) {
                hypot(ax, ay)
            } else {
                val t = ((-ax * dx - ay * dy) / lenSq).coerceIn(0.0, 1.0)
                hypot(ax + t * dx, ay + t * dy)
            }
            if (dist < best) best = dist
        }
        return best
    }
}
