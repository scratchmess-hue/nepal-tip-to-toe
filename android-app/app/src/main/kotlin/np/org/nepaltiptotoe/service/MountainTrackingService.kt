package np.org.nepaltiptotoe.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import np.org.nepaltiptotoe.NepalTipToToeApp
import np.org.nepaltiptotoe.data.model.TrackPointRecord
import np.org.nepaltiptotoe.geo.GeoCoordinate
import np.org.nepaltiptotoe.geo.GeodesicMath
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * Battery-Optimized Offline Mountain Track Recorder Foreground Service.
 *
 * - Runs as FOREGROUND_SERVICE_LOCATION with START_STICKY so recording survives screen-off and process death.
 * - Zero wake-lock leaks; persists every EGM96-corrected trackpoint atomically into SQLite WAL.
 */
class MountainTrackingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var collectorJob: Job? = null
    private var activeSessionId: Long = -1L
    private var lastSavedCoord: GeoCoordinate? = null
    private var lastSavedTsMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        if (action == ACTION_STOP) {
            stopRecordingAndShutdown()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("Recording offline GNSS track (EGM96 MSL)..."))

        val app = application as NepalTipToToeApp
        val store = app.container.fieldStore
        val gnss = app.container.gnssManager

        // Resume any open session after process death or start a fresh one
        val existing = store.getActiveSession()
        activeSessionId = existing?.id ?: store.startTrackSession(
            name = intent?.getStringExtra(EXTRA_TRACK_NAME) ?: "Nepal Track ${DateTimeFormatter.ISO_INSTANT.format(Instant.now()).substring(0, 16)}",
            startedUtc = DateTimeFormatter.ISO_INSTANT.format(Instant.now())
        )
        gnss.startListening()

        collectorJob?.cancel()
        collectorJob = scope.launch {
            gnss.state.collectLatest { st ->
                val lat = st.lat ?: return@collectLatest
                val lon = st.lon ?: return@collectLatest
                val now = System.currentTimeMillis()
                val cur = GeoCoordinate.ofOrNull(lat, lon, st.fusedAltM ?: st.mslOrthometricAltM) ?: return@collectLatest
                val prev = lastSavedCoord
                val distM = if (prev != null) GeodesicMath.haversineMeters(prev, cur) else 0.0
                // Adaptive deduplication: write only if moved >= 5m or >= 10s elapsed
                if (prev != null && distM < 5.0 && (now - lastSavedTsMs) < 10_000L) return@collectLatest

                val prevElev = prev?.elevationM
                val curElev = cur.elevationM
                val deltaE = if (prevElev != null && curElev != null) curElev - prevElev else 0.0
                val asc = if (deltaE > 1.5) deltaE else 0.0
                val desc = if (deltaE < -1.5) -deltaE else 0.0

                store.appendTrackPoint(
                    TrackPointRecord(
                        sessionId = activeSessionId,
                        timestampMs = now,
                        lat = lat,
                        lon = lon,
                        ellipsoidalAltM = st.ellipsoidalAltM,
                        geoidUndulationM = st.egm96UndulationM,
                        mslAltM = cur.elevationM,
                        baroPressureHpa = st.pressureHpa,
                        accuracyM = st.horizontalAccuracyM,
                        speedMps = st.speedMps,
                        satellitesUsed = st.constellations.totalUsed
                    ),
                    deltaDistM = distM,
                    deltaAscentM = asc,
                    deltaDescentM = desc
                )
                lastSavedCoord = cur
                lastSavedTsMs = now

                val elevText = cur.elevationM?.let { "${it.toInt()}m MSL" } ?: "UNKNOWN"
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, buildNotification("Recording • $elevText • ${st.constellations.totalUsed} sats"))
            }
        }
        return START_STICKY
    }

    private fun stopRecordingAndShutdown() {
        collectorJob?.cancel()
        val app = application as NepalTipToToeApp
        if (activeSessionId > 0) {
            app.container.fieldStore.finishTrackSession(
                activeSessionId,
                DateTimeFormatter.ISO_INSTANT.format(Instant.now())
            )
            activeSessionId = -1L
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Mountain GNSS Track Recorder",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Nepal Tip-to-Toe Offline Tracker")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        collectorJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "np.org.nepaltiptotoe.TRACK_START"
        const val ACTION_STOP = "np.org.nepaltiptotoe.TRACK_STOP"
        const val EXTRA_TRACK_NAME = "track_name"
        private const val CHANNEL_ID = "nepal_mountain_tracker"
        private const val NOTIF_ID = 4812
    }
}
