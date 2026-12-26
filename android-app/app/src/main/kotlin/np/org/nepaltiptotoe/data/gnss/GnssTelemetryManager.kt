package np.org.nepaltiptotoe.data.gnss

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import np.org.nepaltiptotoe.geo.BarometricAltimeter
import np.org.nepaltiptotoe.geo.BarometricWeatherTrend
import np.org.nepaltiptotoe.geo.Egm96GeoidGrid
import np.org.nepaltiptotoe.geo.GeoCoordinate
import np.org.nepaltiptotoe.geo.PressureSample
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

data class ConstellationCounts(
    val gpsVisible: Int = 0,
    val gpsUsed: Int = 0,
    val glonassVisible: Int = 0,
    val glonassUsed: Int = 0,
    val galileoVisible: Int = 0,
    val galileoUsed: Int = 0,
    val beidouVisible: Int = 0,
    val beidouUsed: Int = 0,
    val totalVisible: Int = 0,
    val totalUsed: Int = 0,
    val meanCn0DbHz: Double = 0.0
)

data class MountainTelemetryState(
    val hasFix: Boolean = false,
    val lat: Double? = null,
    val lon: Double? = null,
    val ellipsoidalAltM: Double? = null,
    val egm96UndulationM: Double? = null,
    val mslOrthometricAltM: Double? = null,
    val fusedAltM: Double? = null,
    val horizontalAccuracyM: Double? = null,
    val verticalAccuracyM: Double? = null,
    val speedMps: Double = 0.0,
    val bearingDeg: Double? = null,
    val estimatedHdop: Double? = null,
    val pressureHpa: Double? = null,
    val baroAltM: Double? = null,
    val qnhRefHpa: Double = BarometricAltimeter.STANDARD_SEA_LEVEL_HPA,
    val pressureRatePer3Hr: Double = 0.0,
    val weatherTrend: BarometricWeatherTrend = BarometricWeatherTrend.STABLE,
    val hasBarometer: Boolean = false,
    val constellations: ConstellationCounts = ConstellationCounts(),
    val pollingMode: String = "STANDBY",
    val batteryPercent: Int = 100,
    val lastFixUtc: String = "UNKNOWN"
) {
    fun toCoordinateOrNull(): GeoCoordinate? =
        if (lat != null && lon != null) GeoCoordinate.ofOrNull(lat, lon, fusedAltM ?: mslOrthometricAltM) else null

    /** Copyable / SMS-ready Offline SOS Payload per Nepal mountain rescue protocol. */
    fun formatOfflineSosPayload(): String {
        val coordStr = if (lat != null && lon != null) {
            String.format("%.6f°N, %.6f°E", lat, lon)
        } else {
            "NO_GNSS_FIX (UNKNOWN)"
        }
        val elevStr = (fusedAltM ?: mslOrthometricAltM)?.let { "${it.toInt()}m MSL (EGM96)" } ?: "UNKNOWN"
        val accStr = horizontalAccuracyM?.let { "±${it.toInt()}m" } ?: "UNKNOWN"
        val ts = if (lastFixUtc != "UNKNOWN") lastFixUtc else DateTimeFormatter.ISO_INSTANT.format(Instant.now())
        return "NEPAL-SOS | POS: $coordStr | ELEV: $elevStr | ACC: $accStr | SATS: ${constellations.totalUsed}/${constellations.totalVisible} | BATT: $batteryPercent% | UTC: $ts"
    }
}

/**
 * Zero-Google-Play-Services Multi-Constellation GNSS + EGM96 Geoid + Barometer Engine.
 * Uses adaptive polling (high-rate while moving, low-power when stationary) to preserve mountain battery life.
 */
class GnssTelemetryManager(
    private val context: Context,
    private val geoidGrid: Egm96GeoidGrid
) : LocationListener, SensorEventListener {

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val pressureSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(
        MountainTelemetryState(
            hasBarometer = pressureSensor != null,
            batteryPercent = readBatteryPercent()
        )
    )
    val state: StateFlow<MountainTelemetryState> = _state.asStateFlow()

    private val pressureHistory = CopyOnWriteArrayList<PressureSample>()
    private var calibratedQnh = BarometricAltimeter.STANDARD_SEA_LEVEL_HPA
    private var isActive = false
    private var highPowerMode = true
    private var stationarySinceMs = 0L

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var gpsV = 0; var gpsU = 0
            var gloV = 0; var gloU = 0
            var galV = 0; var galU = 0
            var bdsV = 0; var bdsU = 0
            var totalU = 0
            var cn0Sum = 0.0
            var cn0Count = 0
            for (i in 0 until status.satelliteCount) {
                val used = status.usedInFix(i)
                if (used) totalU++
                val cn0 = status.getCn0DbHz(i)
                if (cn0 > 0f) { cn0Sum += cn0; cn0Count++ }
                when (status.getConstellationType(i)) {
                    GnssStatus.CONSTELLATION_GPS -> { gpsV++; if (used) gpsU++ }
                    GnssStatus.CONSTELLATION_GLONASS -> { gloV++; if (used) gloU++ }
                    GnssStatus.CONSTELLATION_GALILEO -> { galV++; if (used) galU++ }
                    GnssStatus.CONSTELLATION_BEIDOU -> { bdsV++; if (used) bdsU++ }
                }
            }
            val counts = ConstellationCounts(
                gpsVisible = gpsV, gpsUsed = gpsU,
                glonassVisible = gloV, glonassUsed = gloU,
                galileoVisible = galV, galileoUsed = galU,
                beidouVisible = bdsV, beidouUsed = bdsU,
                totalVisible = status.satelliteCount,
                totalUsed = totalU,
                meanCn0DbHz = if (cn0Count > 0) cn0Sum / cn0Count else 0.0
            )
            _state.value = _state.value.copy(
                constellations = counts,
                batteryPercent = readBatteryPercent()
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun startListening() {
        if (isActive) return
        isActive = true
        pressureSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                locationManager.registerGnssStatusCallback(context.mainExecutor, gnssCallback)
            } else {
                @Suppress("DEPRECATION")
                locationManager.registerGnssStatusCallback(gnssCallback, mainHandler)
            }
        }
        applyAdaptivePolling(moving = true)
        // Seed from last known GPS fix immediately if available (never blocks)
        runCatching {
            locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { onLocationChanged(it) }
        }
    }

    fun stopListening() {
        if (!isActive) return
        isActive = false
        runCatching { locationManager.removeUpdates(this) }
        runCatching { locationManager.unregisterGnssStatusCallback(gnssCallback) }
        runCatching { sensorManager.unregisterListener(this) }
        _state.value = _state.value.copy(pollingMode = "STANDBY")
    }

    @SuppressLint("MissingPermission")
    private fun applyAdaptivePolling(moving: Boolean) {
        highPowerMode = moving
        val minTimeMs = if (moving) 2_000L else 15_000L
        val minDistM = if (moving) 3f else 15f
        runCatching {
            locationManager.removeUpdates(this)
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    minTimeMs,
                    minDistM,
                    this,
                    Looper.getMainLooper()
                )
            }
            _state.value = _state.value.copy(
                pollingMode = if (moving) "ACTIVE_MOVING (2s/3m)" else "LOW_POWER_STATIONARY (15s/15m)"
            )
        }
    }

    override fun onLocationChanged(location: Location) {
        val lat = location.latitude
        val lon = location.longitude
        if (!lat.isFinite() || !lon.isFinite()) return

        val ellipAlt = if (location.hasAltitude() && location.altitude.isFinite()) location.altitude else null
        val undulation = geoidGrid.undulationMetersOrNull(lat, lon)
        val mslAlt = if (ellipAlt != null && undulation != null) ellipAlt - undulation else ellipAlt
        val hAcc = if (location.hasAccuracy()) location.accuracy.toDouble() else null
        val vAcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasVerticalAccuracy()) {
            location.verticalAccuracyMeters.toDouble()
        } else null
        val speed = if (location.hasSpeed()) location.speed.toDouble() else 0.0
        val bearing = if (location.hasBearing()) location.bearing.toDouble() else null

        // Auto-calibrate barometer QNH whenever GNSS vertical fix is strong (< 15m vertical accuracy)
        val curPressure = _state.value.pressureHpa
        if (curPressure != null && mslAlt != null && (vAcc == null || vAcc < 15.0)) {
            runCatching {
                calibratedQnh = BarometricAltimeter.calibrateSeaLevelPressureHpa(curPressure, mslAlt)
            }
        }
        val baroAlt = curPressure?.let {
            runCatching { BarometricAltimeter.pressureToAltitudeMeters(it, calibratedQnh) }.getOrNull()
        }
        val fused = when {
            mslAlt != null && baroAlt != null -> BarometricAltimeter.fuseGnssAndBaroMsl(mslAlt, baroAlt, vAcc ?: 18.0)
            mslAlt != null -> mslAlt
            else -> baroAlt
        }

        // Battery-disciplined adaptive polling switch
        val now = System.currentTimeMillis()
        if (speed < 0.6) {
            if (stationarySinceMs == 0L) stationarySinceMs = now
            if (highPowerMode && now - stationarySinceMs > 45_000L) {
                applyAdaptivePolling(moving = false)
            }
        } else {
            stationarySinceMs = 0L
            if (!highPowerMode) applyAdaptivePolling(moving = true)
        }

        val estHdop = hAcc?.let { (it / 5.0).coerceIn(0.6, 20.0) }
        _state.value = _state.value.copy(
            hasFix = true,
            lat = lat,
            lon = lon,
            ellipsoidalAltM = ellipAlt,
            egm96UndulationM = undulation,
            mslOrthometricAltM = mslAlt,
            fusedAltM = fused,
            horizontalAccuracyM = hAcc,
            verticalAccuracyM = vAcc,
            speedMps = speed,
            bearingDeg = bearing,
            estimatedHdop = estHdop,
            baroAltM = baroAlt,
            qnhRefHpa = calibratedQnh,
            batteryPercent = readBatteryPercent(),
            lastFixUtc = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(location.time.takeIf { it > 0 } ?: now))
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_PRESSURE) return
        val hpa = event.values.firstOrNull()?.toDouble() ?: return
        if (!hpa.isFinite() || hpa < 250.0 || hpa > 1100.0) return
        val now = System.currentTimeMillis()
        // Record 1 sample per 60 seconds (up to 6 hours) for weather drop analysis
        val last = pressureHistory.lastOrNull()
        if (last == null || now - last.timestampMs >= 60_000L) {
            pressureHistory.add(PressureSample(now, hpa))
            while (pressureHistory.size > 360) pressureHistory.removeAt(0)
        }
        val (rate3h, trend) = BarometricAltimeter.analyzeWeatherTrend(pressureHistory)
        val baroAlt = runCatching { BarometricAltimeter.pressureToAltitudeMeters(hpa, calibratedQnh) }.getOrNull()
        val msl = _state.value.mslOrthometricAltM
        val fused = if (msl != null && baroAlt != null) {
            BarometricAltimeter.fuseGnssAndBaroMsl(msl, baroAlt, _state.value.verticalAccuracyM ?: 18.0)
        } else msl ?: baroAlt

        _state.value = _state.value.copy(
            pressureHpa = hpa,
            baroAltM = baroAlt,
            fusedAltM = fused,
            pressureRatePer3Hr = rate3h,
            weatherTrend = trend,
            hasBarometer = true
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    @Deprecated("Deprecated in Android API 29")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    private fun readBatteryPercent(): Int = runCatching {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 100
    }.getOrDefault(100)
}
