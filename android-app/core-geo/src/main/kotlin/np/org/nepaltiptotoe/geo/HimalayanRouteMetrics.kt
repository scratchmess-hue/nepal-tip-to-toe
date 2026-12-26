package np.org.nepaltiptotoe.geo

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

enum class RoutingProfile(val label: String) {
    TREK_FOOT("Trek / Foot (Himalayan)"),
    OFFROAD_4X4("Off-Road 4x4 / Jeep"),
    HIGHWAY_VEHICLE("Highway Vehicle")
}

data class ElevationProfileSample(
    val cumulativeDistanceM: Double,
    val elevationM: Double,
    val slopePercent: Double,
    val coordinate: GeoCoordinate
)

data class RouteElevationSummary(
    val totalDistanceM: Double,
    val totalAscentM: Double,
    val totalDescentM: Double,
    val minElevationM: Double?,
    val maxElevationM: Double?,
    val maxSlopePercent: Double,
    val estimatedDurationMinutes: Double,
    val naismithDurationMinutes: Double,
    val samples: List<ElevationProfileSample>
)

/**
 * Elevation-Aware Himalayan Trekking & Corridor Travel-Time Engine.
 *
 * Implements:
 *   1. Tobler's Hiking Function (1993): W(s) = 6 * exp(-3.5 * |s + 0.05|) km/h
 *      with high-altitude hypoxia acclimatization slowdown above 3,000 m MSL.
 *   2. Naismith's Rule (1892) with Langmuir descent adjustment:
 *      5.0 km/h horizontal + 1 hr per 600 m ascent + 10 min per 300 m steep descent (>12 deg).
 *   3. Off-road 4x4 & Highway mountain speed models for Nepal road profiles.
 */
object HimalayanRouteMetrics {

    /**
     * Tobler's hiking speed in m/s for slope gradient [slopeRatio] = dh / dx.
     * Above 3,000 m MSL, applies an empirical Himalayan altitude factor (~7% reduction per 1,000 m above 3,000 m, floor 0.55).
     */
    fun toblerSpeedMetersPerSecond(slopeRatio: Double, meanAltitudeM: Double? = null): Double {
        val clampedSlope = slopeRatio.coerceIn(-1.2, 1.2)
        val baseKmH = 6.0 * exp(-3.5 * abs(clampedSlope + 0.05))
        val altFactor = if (meanAltitudeM != null && meanAltitudeM > 3000.0) {
            (1.0 - 0.07 * ((meanAltitudeM - 3000.0) / 1000.0)).coerceIn(0.55, 1.0)
        } else {
            1.0
        }
        return ((baseKmH * altFactor) / 3.6).coerceAtLeast(0.15)
    }

    /** Naismith + Langmuir trek duration in minutes. */
    fun naismithMinutes(distanceMeters: Double, ascentMeters: Double, steepDescentMeters: Double = 0.0): Double {
        if (distanceMeters <= 0.0) return 0.0
        val horizHours = (distanceMeters / 1000.0) / 5.0
        val climbHours = max(0.0, ascentMeters) / 600.0
        val steepDownHours = (max(0.0, steepDescentMeters) / 300.0) * (10.0 / 60.0)
        return (horizHours + climbHours + steepDownHours) * 60.0
    }

    /** Compute full route elevation profile & realistic duration for any 3D polyline. */
    fun computeElevationProfile(
        waypoints: List<GeoCoordinate>,
        profile: RoutingProfile
    ): RouteElevationSummary {
        if (waypoints.isEmpty()) {
            return RouteElevationSummary(0.0, 0.0, 0.0, null, null, 0.0, 0.0, 0.0, emptyList())
        }

        val samples = mutableListOf<ElevationProfileSample>()
        var cumDist = 0.0
        var totalAscent = 0.0
        var totalDescent = 0.0
        var steepDescent = 0.0
        var maxSlopePct = 0.0
        var totalSeconds = 0.0

        var minElev: Double? = waypoints.first().elevationM
        var maxElev: Double? = waypoints.first().elevationM

        samples.add(
            ElevationProfileSample(
                cumulativeDistanceM = 0.0,
                elevationM = waypoints.first().elevationM ?: 0.0,
                slopePercent = 0.0,
                coordinate = waypoints.first()
            )
        )

        for (i in 0 until waypoints.size - 1) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            val segDist = GeodesicMath.vincentyInverse(a, b).distanceMeters
            cumDist += segDist

            val eA = a.elevationM
            val eB = b.elevationM
            val deltaE = if (eA != null && eB != null) eB - eA else 0.0
            if (eB != null) {
                minElev = if (minElev == null) eB else min(minElev, eB)
                maxElev = if (maxElev == null) eB else max(maxElev, eB)
            }

            if (deltaE > 0.0) totalAscent += deltaE
            else if (deltaE < 0.0) totalDescent += -deltaE

            val slopeRatio = if (segDist > 1.0) deltaE / segDist else 0.0
            val slopePct = abs(slopeRatio) * 100.0
            if (slopePct > maxSlopePct) maxSlopePct = slopePct
            if (deltaE < 0.0 && slopeRatio < -0.2125) { // steeper than ~12 degrees downhill
                steepDescent += -deltaE
            }

            val meanAlt = if (eA != null && eB != null) (eA + eB) / 2.0 else eA ?: eB
            val speedMps = when (profile) {
                RoutingProfile.TREK_FOOT -> toblerSpeedMetersPerSecond(slopeRatio, meanAlt)
                RoutingProfile.OFFROAD_4X4 -> {
                    // Mountain jeep average: 28 km/h base, slows on steep passes
                    val base = 28.0 / 3.6
                    val slopePenalty = (1.0 / (1.0 + abs(slopeRatio) * 4.5)).coerceIn(0.35, 1.0)
                    base * slopePenalty
                }
                RoutingProfile.HIGHWAY_VEHICLE -> {
                    // Nepal Strategic Road Network average: 50 km/h base, mountain curves/grades
                    val base = 50.0 / 3.6
                    val slopePenalty = (1.0 / (1.0 + abs(slopeRatio) * 3.0)).coerceIn(0.45, 1.0)
                    base * slopePenalty
                }
            }
            totalSeconds += if (segDist > 0.0) segDist / speedMps else 0.0

            samples.add(
                ElevationProfileSample(
                    cumulativeDistanceM = cumDist,
                    elevationM = eB ?: (eA ?: 0.0),
                    slopePercent = slopeRatio * 100.0,
                    coordinate = b
                )
            )
        }

        val naismithMin = naismithMinutes(cumDist, totalAscent, steepDescent)
        return RouteElevationSummary(
            totalDistanceM = cumDist,
            totalAscentM = totalAscent,
            totalDescentM = totalDescent,
            minElevationM = minElev,
            maxElevationM = maxElev,
            maxSlopePercent = maxSlopePct,
            estimatedDurationMinutes = totalSeconds / 60.0,
            naismithDurationMinutes = naismithMin,
            samples = samples
        )
    }
}
