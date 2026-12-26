package np.org.nepaltiptotoe

import android.app.Application
import android.content.Intent
import android.util.Log
import np.org.nepaltiptotoe.di.AppContainer
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Application entry point for Nepal Tip-to-Toe 100% Offline GIS Engine.
 *
 * - Installs diagnostic crash handler so any fatal error logs full trace cleanly.
 * - Initializes MapLibre Native SDK (OpenGL ES 3.0) with ZERO remote tile server tokens.
 * - Wires StrictOfflineNetworkGuard into MapLibre's OkHttp stack BEFORE any map view opens.
 * - Starts local 127.0.0.1 loopback PMTiles/MBTiles/GeoJSON server and mounts verified offline packs.
 */
class NepalTipToToeApp : Application() {

    lateinit var container: AppContainer
        private set

    @Volatile
    var mapLibreReady: Boolean = false
        private set

    @Volatile
    var mapLibreError: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()

        container = AppContainer(this)
        try {
            MapLibre.getInstance(this)
            HttpRequestUtil.setOkHttpClient(container.strictOfflineGuard.buildGuardedOkHttpClient())
            HttpRequestUtil.setLogEnabled(false)
            mapLibreReady = true
        } catch (t: Throwable) {
            mapLibreReady = false
            mapLibreError = stackTraceToString(t)
            Log.e(TAG, "MapLibre init failed", t)
            writeCrashFile("MapLibre init error:\n${mapLibreError}")
        }

        try {
            container.bootstrapOfflineEngine()
        } catch (t: Throwable) {
            Log.e(TAG, "Offline engine bootstrap failed", t)
            writeCrashFile("Offline bootstrap error:\n${stackTraceToString(t)}")
        }
    }

    private fun installCrashRecorder() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val trace = "Thread: ${thread.name}\n\n${stackTraceToString(throwable)}"
            writeCrashFile(trace)
            runCatching {
                val i = Intent(this, CrashActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    putExtra(CrashActivity.EXTRA_TRACE, trace)
                }
                startActivity(i)
            }
            try { Thread.sleep(350) } catch (_: InterruptedException) {}
            prev?.uncaughtException(thread, throwable)
        }
    }

    private fun writeCrashFile(text: String) {
        runCatching {
            val f = File(getExternalFilesDir(null) ?: filesDir, "nepal_last_crash.txt")
            f.writeText(text)
        }
    }

    companion object {
        private const val TAG = "NepalTipToToeApp"

        fun stackTraceToString(t: Throwable): String {
            val sw = StringWriter()
            t.printStackTrace(PrintWriter(sw))
            return sw.toString()
        }
    }
}
