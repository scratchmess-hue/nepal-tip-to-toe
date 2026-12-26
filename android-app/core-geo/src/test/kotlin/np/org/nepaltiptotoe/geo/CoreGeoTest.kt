package np.org.nepaltiptotoe.geo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Deterministic JUnit 5 Verification Suite for Nepal Tip-to-Toe `core-geo`.
 * Uses real Nepal benchmark coordinates from User Sprint 1 GeoJSON & official NGA EGM96 GTX grid.
 */
class CoreGeoTest {

    // Verified Nepal benchmarks (Sprint 1 GeoJSON + Kechana & Sagarmatha official survey points)
    private val kechana = GeoCoordinate(26.4017, 87.9775, 65.0)
    private val bhairahawa = GeoCoordinate(27.5065, 83.4500, 105.0)
    private val pokhara = GeoCoordinate(28.2096, 83.9856, 822.0)
    private val jomsom = GeoCoordinate(28.7807, 83.7230, 2743.0)
    private val kagbeni = GeoCoordinate(28.8364, 83.7836, 2804.0)
    private val loManthang = GeoCoordinate(29.1833, 83.9583, 3840.0)
    private val korala = GeoCoordinate(29.3275, 83.9917, 4660.0)
    private val sagarmatha = GeoCoordinate(27.9881, 86.9250, 8848.86)

    @Test
    fun `guards against NaN, Inf, and validates Nepal bounding box`() {
        assertTrue(kechana.isInsideNepalBounds())
        assertTrue(sagarmatha.isInsideNepalBounds())
        assertTrue(korala.isInsideNepalBounds())
        assertFalse(GeoCoordinate(25.0, 83.5).isInsideNepalBounds()) // South of Nepal
        assertFalse(GeoCoordinate(28.0, 79.0).isInsideNepalBounds()) // West of Nepal

        assertThrows(IllegalArgumentException::class.java) {
            GeoCoordinate(Double.NaN, 85.3)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GeoCoordinate(27.7, Double.POSITIVE_INFINITY)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GeoCoordinate(95.0, 85.3)
        }
    }

    @Test
    fun `vincenty and haversine agree within 0_5 percent across Nepal Tip-to-Toe`() {
        // Kechana (lowland) to Sagarmatha (Everest) ~204 km NW
        val vTipToToe = GeodesicMath.vincentyInverse(kechana, sagarmatha)
        val hTipToToe = GeodesicMath.haversineMeters(kechana, sagarmatha)
        assertTrue(vTipToToe.distanceMeters in 203_000.0..206_000.0, "Got ${vTipToToe.distanceMeters}")
        assertTrue(kotlin.math.abs(vTipToToe.distanceMeters - hTipToToe) / vTipToToe.distanceMeters < 0.005)
        // Bearing from Kechana (87.9775E, 26.4017N) to Everest (86.9250E, 27.9881N) is NW (~329 deg)
        assertTrue(vTipToToe.initialBearingDeg in 320.0..340.0, "Bearing=${vTipToToe.initialBearingDeg}")

        // Pokhara -> Jomsom ~68 km NNW
        val vPokJom = GeodesicMath.vincentyInverse(pokhara, jomsom)
        assertTrue(vPokJom.distanceMeters in 67_000.0..70_000.0, "Got ${vPokJom.distanceMeters}")

        // Zero-distance edge case
        assertEquals(0.0, GeodesicMath.vincentyInverse(pokhara, pokhara).distanceMeters, 1e-9)
    }

    @Test
    fun `official NGA EGM96 binary grid verifies exact Nepal geoid undulations and rejects tamper`() {
        val stream = javaClass.classLoader?.getResourceAsStream("egm96_nepal_15m.bin")
        assertNotNull(stream, "Bundled official NGA egm96_nepal_15m.bin resource missing")
        val raw = stream!!.readBytes()
        val grid = Egm96GeoidGrid.fromBytes(raw)

        // Exact NGA GTX bilinear reference benchmarks computed from official egm96_15.gtx
        assertEquals(-63.3265, grid.undulationMetersOrNull(bhairahawa.lat, bhairahawa.lon)!!, 0.002)
        assertEquals(-46.8333, grid.undulationMetersOrNull(pokhara.lat, pokhara.lon)!!, 0.002)
        assertEquals(-36.2913, grid.undulationMetersOrNull(jomsom.lat, jomsom.lon)!!, 0.002)
        assertEquals(-29.2157, grid.undulationMetersOrNull(loManthang.lat, loManthang.lon)!!, 0.002)
        assertEquals(-28.8664, grid.undulationMetersOrNull(sagarmatha.lat, sagarmatha.lon)!!, 0.002)
        assertEquals(-56.8347, grid.undulationMetersOrNull(kechana.lat, kechana.lon)!!, 0.002)

        // Orthometric MSL elevation check: H_msl = h_ellipsoidal - N
        // At Everest summit (H_msl = 8848.86m, N = -28.8664m), raw WGS84 ellipsoidal height is ~8819.9936m
        val computedMsl = grid.ellipsoidalToMslMeters(sagarmatha.lat, sagarmatha.lon, 8819.9936)!!
        assertEquals(8848.86, computedMsl, 0.01)

        // Cryptographic SHA-256 tamper rejection
        val tampered = raw.copyOf()
        tampered[60] = (tampered[60].toInt() xor 0xFF).toByte()
        assertThrows(IllegalArgumentException::class.java) {
            Egm96GeoidGrid.fromBytes(tampered)
        }
    }

    @Test
    fun `tobler, naismith, and gandaki corridor elevation profile compute realistic Himalayan metrics`() {
        // Tobler flat speed (slope = 0) at sea level: 6 * exp(-3.5 * 0.05) = 5.0367 km/h = 1.399 m/s
        val flatMps = HimalayanRouteMetrics.toblerSpeedMetersPerSecond(0.0, 1000.0)
        assertEquals(5.0367 / 3.6, flatMps, 0.01)

        // High altitude (5000m) must be slower than sea level at identical slope
        val highAltMps = HimalayanRouteMetrics.toblerSpeedMetersPerSecond(0.10, 5000.0)
        val lowAltMps = HimalayanRouteMetrics.toblerSpeedMetersPerSecond(0.10, 1000.0)
        assertTrue(highAltMps < lowAltMps)

        // Gandaki Corridor Jomsom (2743m) -> Kagbeni (2804m) -> Lo Manthang (3840m) -> Korala (4660m)
        val upperMustang = listOf(jomsom, kagbeni, loManthang, korala)
        val trek = HimalayanRouteMetrics.computeElevationProfile(upperMustang, RoutingProfile.TREK_FOOT)
        val jeep = HimalayanRouteMetrics.computeElevationProfile(upperMustang, RoutingProfile.OFFROAD_4X4)

        assertEquals(4660.0 - 2743.0, trek.totalAscentM, 0.1)
        assertEquals(0.0, trek.totalDescentM, 0.1)
        assertEquals(2743.0, trek.minElevationM!!, 0.1)
        assertEquals(4660.0, trek.maxElevationM!!, 0.1)
        assertTrue(trek.totalDistanceM in 60_000.0..68_000.0, "Dist=${trek.totalDistanceM}")
        assertTrue(trek.estimatedDurationMinutes > jeep.estimatedDurationMinutes)
        assertTrue(trek.naismithDurationMinutes > 900.0) // > 15 hours multi-day trek
    }

    @Test
    fun `terrarium DEM encoding, slope hazard classes, baro weather drop, and off-route deviation work accurately`() {
        // Round-trip Terrarium RGB for Everest 8848.86m
        val (r, g, b) = DemTerrainMath.encodeTerrariumRgb(8848.86)
        val decoded = DemTerrainMath.decodeTerrariumRgb(r, g, b)
        assertEquals(8848.86, decoded, 0.01)

        // Slope hazard classification (>30 deg High Risk, >45 deg Extreme Cliff)
        assertEquals(SlopeRiskClass.LOW, DemTerrainMath.classifySlopeHazard(18.0))
        assertEquals(SlopeRiskClass.HIGH_RISK, DemTerrainMath.classifySlopeHazard(34.5))
        assertEquals(SlopeRiskClass.EXTREME_CLIFF, DemTerrainMath.classifySlopeHazard(51.2))

        // Barometric weather storm drop (-4.2 hPa over 3 hours -> RAPID_DROP_STORM_RISK)
        val (rate, trend) = BarometricAltimeter.analyzeWeatherTrend(
            listOf(
                PressureSample(0L, 730.0),
                PressureSample(3 * 3_600_000L, 725.8)
            )
        )
        assertEquals(-4.2, rate, 0.01)
        assertEquals(BarometricWeatherTrend.RAPID_DROP_STORM_RISK, trend)

        // Off-route cross-track deviation check (~111m north of an E-W segment)
        val seg = listOf(GeoCoordinate(28.2096, 83.9800), GeoCoordinate(28.2096, 83.9900))
        val offPoint = GeoCoordinate(28.2106, 83.9850) // +0.001 deg lat ≈ 111.1 m
        val devM = GeodesicMath.distanceToPolylineMeters(offPoint, seg)
        assertEquals(111.1, devM, 2.0)
    }
}
