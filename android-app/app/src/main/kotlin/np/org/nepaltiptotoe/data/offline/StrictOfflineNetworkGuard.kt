package np.org.nepaltiptotoe.data.offline

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Enforces explicit OFFLINE_STRICT_MODE across MapLibre Native and all HTTP clients.
 *
 * When enabled (DEFAULT ON):
 *   - Permits ONLY 127.0.0.1 / localhost loopback requests (local PMTiles/MBTiles tile server).
 *   - Hard-blocks EVERY external network call (throws IOException immediately, zero packets leave device).
 *   - Tracks exact blocked count and last blocked host for live UI transparency.
 */
class StrictOfflineNetworkGuard {
    private val strictFlag = AtomicBoolean(true)
    private val blockedCounter = AtomicInteger(0)

    private val _strictModeEnabled = MutableStateFlow(true)
    val strictModeEnabled: StateFlow<Boolean> = _strictModeEnabled.asStateFlow()

    private val _blockedRequestCount = MutableStateFlow(0)
    val blockedRequestCount: StateFlow<Int> = _blockedRequestCount.asStateFlow()

    private val _lastBlockedHost = MutableStateFlow<String?>(null)
    val lastBlockedHost: StateFlow<String?> = _lastBlockedHost.asStateFlow()

    fun setStrictMode(enabled: Boolean) {
        strictFlag.set(enabled)
        _strictModeEnabled.value = enabled
    }

    fun isStrictModeEnabled(): Boolean = strictFlag.get()

    val interceptor: Interceptor = Interceptor { chain ->
        val req = chain.request()
        val host = req.url.host.lowercase()
        val isLocalLoopback = host == "127.0.0.1" || host == "localhost" || host == "::1"
        if (strictFlag.get() && !isLocalLoopback) {
            blockedCounter.incrementAndGet()
            _blockedRequestCount.value = blockedCounter.get()
            _lastBlockedHost.value = host
            throw IOException("BLOCKED_BY_OFFLINE_STRICT_MODE: external host '$host' denied in airplane/offline mode.")
        }
        chain.proceed(req)
    }

    fun buildGuardedOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

    /** Execute a user-explicit online sync/download while restoring strict mode atomically in finally. */
    suspend fun <T> withExplicitOnlineWindow(block: suspend () -> T): T {
        val prev = strictFlag.get()
        setStrictMode(false)
        return try {
            block()
        } finally {
            setStrictMode(prev)
        }
    }
}
