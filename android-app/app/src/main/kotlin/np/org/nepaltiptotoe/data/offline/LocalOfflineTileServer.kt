package np.org.nepaltiptotoe.data.offline

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import np.org.nepaltiptotoe.data.model.CartoMapStyle
import np.org.nepaltiptotoe.geo.TileCoord
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Single-Process 127.0.0.1 Loopback Offline Tile & GeoJSON Server for MapLibre Native.
 *
 * Zero external network calls. Binds exclusively to IPv4 loopback (127.0.0.1) on an ephemeral port.
 * Serves:
 *   - /tiles/base/{z}/{x}/{y}.pbf      : Sideloaded nepal_base.pmtiles (OpenMapTiles OSM vectors)
 *   - /tiles/contours/{z}/{x}/{y}.pbf  : Sideloaded nepal_contours.pmtiles (10m/20m/50m contours)
 *   - /tiles/dem/{z}/{x}/{y}.png       : Sideloaded nepal_dem_terrarium.mbtiles (RGB Terrarium DEM)
 *   - /tiles/slope/{z}/{x}/{y}.png     : Sideloaded nepal_slope_hazard.mbtiles (>30° / >45° slopes)
 *   - /tiles/graticule/{style}/{z}/{x}/{y}.png : Crisp offline WGS84 graticule & elevation-band backdrop
 *   - /geo/admin.geojson               : Official 2020 Survey Dept Nepal + 7 Provinces boundaries
 *   - /geo/features.geojson            : Live filtered 10-layer 4D Nepal features GeoJSON
 *   - /geo/route.geojson               : Active offline route polyline GeoJSON
 *   - /geo/track.geojson               : Active live GPS recorded track GeoJSON
 */
class LocalOfflineTileServer : Closeable {

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val pool: ExecutorService = Executors.newFixedThreadPool(4)

    private val basePmTiles = AtomicReference<PmTilesV3Reader?>(null)
    private val contourPmTiles = AtomicReference<PmTilesV3Reader?>(null)
    private val demMbTiles = AtomicReference<MbTilesReader?>(null)
    private val slopeMbTiles = AtomicReference<MbTilesReader?>(null)

    private val adminGeoJson = AtomicReference("""{"type":"FeatureCollection","features":[]}""")
    private val featuresGeoJson = AtomicReference("""{"type":"FeatureCollection","features":[]}""")
    private val routeGeoJson = AtomicReference("""{"type":"FeatureCollection","features":[]}""")
    private val trackGeoJson = AtomicReference("""{"type":"FeatureCollection","features":[]}""")

    @Volatile
    var port: Int = 0
        private set

    val baseUrl: String get() = "http://127.0.0.1:$port"

    fun hasBaseVectorPack(): Boolean = basePmTiles.get() != null
    fun hasContourPack(): Boolean = contourPmTiles.get() != null
    fun hasDemPack(): Boolean = demMbTiles.get() != null
    fun hasSlopePack(): Boolean = slopeMbTiles.get() != null
    fun getDemReader(): MbTilesReader? = demMbTiles.get()

    fun setAdminGeoJson(json: String) { adminGeoJson.set(json) }
    fun setFeaturesGeoJson(json: String) { featuresGeoJson.set(json) }
    fun setRouteGeoJson(json: String) { routeGeoJson.set(json) }
    fun setTrackGeoJson(json: String) { trackGeoJson.set(json) }

    fun mountBasePmTiles(file: File) {
        val prev = basePmTiles.getAndSet(PmTilesV3Reader(file))
        prev?.close()
    }

    fun mountContourPmTiles(file: File) {
        val prev = contourPmTiles.getAndSet(PmTilesV3Reader(file))
        prev?.close()
    }

    fun mountDemMbTiles(file: File) {
        val prev = demMbTiles.getAndSet(MbTilesReader(file))
        prev?.close()
    }

    fun mountSlopeMbTiles(file: File) {
        val prev = slopeMbTiles.getAndSet(MbTilesReader(file))
        prev?.close()
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val ss = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        port = ss.localPort
        Thread({
            while (running.get()) {
                try {
                    val client = ss.accept()
                    pool.execute { runCatching { handleClient(client) } }
                } catch (_: Exception) {
                    if (!running.get()) break
                }
            }
        }, "NepalOfflineTileServer").apply { isDaemon = true }.start()
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 4000
            val inp = BufferedInputStream(s.getInputStream())
            val reqLine = readLine(inp) ?: return
            val parts = reqLine.split(" ")
            if (parts.size < 2) return
            val rawPath = parts[1].substringBefore("?")
            // Drain remaining headers
            while (true) {
                val h = readLine(inp) ?: break
                if (h.isEmpty()) break
            }

            val out = s.getOutputStream()
            when {
                rawPath == "/health" -> send(out, 200, "application/json", """{"ok":true,"offline":true}""".toByteArray())
                rawPath == "/geo/admin.geojson" -> send(out, 200, "application/geo+json", adminGeoJson.get().toByteArray())
                rawPath == "/geo/features.geojson" -> send(out, 200, "application/geo+json", featuresGeoJson.get().toByteArray())
                rawPath == "/geo/route.geojson" -> send(out, 200, "application/geo+json", routeGeoJson.get().toByteArray())
                rawPath == "/geo/track.geojson" -> send(out, 200, "application/geo+json", trackGeoJson.get().toByteArray())
                rawPath.startsWith("/tiles/base/") -> servePmTile(out, basePmTiles.get(), rawPath.removePrefix("/tiles/base/"))
                rawPath.startsWith("/tiles/contours/") -> servePmTile(out, contourPmTiles.get(), rawPath.removePrefix("/tiles/contours/"))
                rawPath.startsWith("/tiles/dem/") -> serveMbTile(out, demMbTiles.get(), rawPath.removePrefix("/tiles/dem/"))
                rawPath.startsWith("/tiles/slope/") -> serveMbTile(out, slopeMbTiles.get(), rawPath.removePrefix("/tiles/slope/"))
                rawPath.startsWith("/tiles/graticule/") -> serveGraticuleTile(out, rawPath.removePrefix("/tiles/graticule/"))
                else -> send(out, 404, "text/plain", ByteArray(0))
            }
        }
    }

    private fun parseZxy(tail: String): Triple<Int, Int, Int>? {
        val clean = tail.substringBefore(".")
        val segs = clean.split("/")
        if (segs.size != 3) return null
        val z = segs[0].toIntOrNull() ?: return null
        val x = segs[1].toIntOrNull() ?: return null
        val y = segs[2].toIntOrNull() ?: return null
        return Triple(z, x, y)
    }

    private fun servePmTile(out: java.io.OutputStream, reader: PmTilesV3Reader?, tail: String) {
        val zxy = parseZxy(tail)
        if (reader == null || zxy == null) {
            send(out, 204, "application/octet-stream", ByteArray(0))
            return
        }
        val res = runCatching { reader.getTile(zxy.first, zxy.second, zxy.third) }.getOrNull()
        if (res == null) {
            send(out, 204, "application/octet-stream", ByteArray(0))
        } else {
            val gzip = reader.isTileGzipped() && res.second == "application/x-protobuf"
            send(out, 200, res.second, res.first, gzip)
        }
    }

    private fun serveMbTile(out: java.io.OutputStream, reader: MbTilesReader?, tail: String) {
        val zxy = parseZxy(tail)
        if (reader == null || zxy == null) {
            send(out, 204, "image/png", ByteArray(0))
            return
        }
        val bytes = reader.getTileBytes(zxy.first, zxy.second, zxy.third)
        if (bytes == null) {
            send(out, 204, "image/png", ByteArray(0))
        } else {
            val mime = if (reader.format == "pbf") "application/x-protobuf" else "image/${reader.format}"
            val gzip = reader.format == "pbf" && bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()
            send(out, 200, mime, bytes, gzip)
        }
    }

    /** Render deterministic WGS84 topographic graticule tile so offline MapLibre always has crisp scale & grid lines. */
    private fun serveGraticuleTile(out: java.io.OutputStream, tail: String) {
        val segs = tail.substringBefore(".").split("/")
        if (segs.size != 4) {
            send(out, 204, "image/png", ByteArray(0))
            return
        }
        val styleId = segs[0]
        val z = segs[1].toIntOrNull() ?: return send(out, 204, "image/png", ByteArray(0))
        val x = segs[2].toIntOrNull() ?: return send(out, 204, "image/png", ByteArray(0))
        val y = segs[3].toIntOrNull() ?: return send(out, 204, "image/png", ByteArray(0))

        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val (bgColor, gridColor, textColor) = when (styleId) {
            CartoMapStyle.SNOW_GLARE.id -> Triple(0xFFF8FAFC.toInt(), 0x331E293B, 0x990F172A.toInt())
            CartoMapStyle.NIGHT_LOW_LIGHT.id -> Triple(0xFF0A0F1A.toInt(), 0x26991B1B, 0x88F87171.toInt())
            CartoMapStyle.HAZARD_FOCUS.id -> Triple(0xFF141820.toInt(), 0x28475569, 0x8894A3B8.toInt())
            else -> Triple(0xFF0F1A24.toInt(), 0x2638BDF8, 0x887DD3FC.toInt())
        }
        canvas.drawColor(bgColor)

        val gridPaint = Paint().apply {
            color = gridColor
            strokeWidth = 1f
            isAntiAlias = false
        }
        canvas.drawLine(0f, 0f, 256f, 0f, gridPaint)
        canvas.drawLine(0f, 0f, 0f, 256f, gridPaint)
        // Subtle 128px mid-tile ticks
        gridPaint.alpha = (Color.alpha(gridColor) / 2).coerceAtLeast(12)
        canvas.drawLine(128f, 0f, 128f, 256f, gridPaint)
        canvas.drawLine(0f, 128f, 256f, 128f, gridPaint)

        val nw = TileCoord(z, x, y).toNorthWestCoordinate()
        val labelPaint = Paint().apply {
            color = textColor
            textSize = 11f
            isAntiAlias = true
        }
        if (z >= 6) {
            canvas.drawText(String.format("%.2f°N %.2f°E", nw.lat, nw.lon), 6f, 14f, labelPaint)
        }

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
        bmp.recycle()
        send(out, 200, "image/png", baos.toByteArray())
    }

    private fun send(
        out: java.io.OutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        gzipEncoded: Boolean = false
    ) {
        val statusText = when (status) {
            200 -> "OK"
            204 -> "No Content"
            else -> "Not Found"
        }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(status).append(' ').append(statusText).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        if (gzipEncoded) sb.append("Content-Encoding: gzip\r\n")
        sb.append("Cache-Control: no-cache\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }

    private fun readLine(inp: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        while (true) {
            val b = inp.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("US-ASCII")
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("US-ASCII")
    }

    override fun close() {
        running.set(false)
        runCatching { serverSocket?.close() }
        basePmTiles.getAndSet(null)?.close()
        contourPmTiles.getAndSet(null)?.close()
        demMbTiles.getAndSet(null)?.close()
        slopeMbTiles.getAndSet(null)?.close()
        pool.shutdownNow()
    }
}
