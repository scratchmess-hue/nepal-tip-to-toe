package np.org.nepaltiptotoe.data.offline

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

/**
 * Pure-Kotlin PMTiles v3 Specification Reader (Zero Network, RandomAccessFile byte-range I/O).
 *
 * Implements the official Protomaps PMTiles v3 binary spec:
 *   - 127-byte little-endian header (Magic "PMTiles", version 3)
 *   - Hilbert curve ZXY -> TileID mapping
 *   - Varint + run-length encoded root/leaf directory lookup
 *   - GZIP decompression for internal directories and tiles
 *   - Defensive bounds & file-length checks against truncated or corrupt archives
 */
class PmTilesV3Reader(val file: File) : Closeable {

    data class Header(
        val specVersion: Int,
        val rootDirOffset: Long,
        val rootDirLength: Long,
        val jsonMetadataOffset: Long,
        val jsonMetadataLength: Long,
        val leafDirsOffset: Long,
        val leafDirsLength: Long,
        val tileDataOffset: Long,
        val tileDataLength: Long,
        val internalCompression: Int,
        val tileCompression: Int,
        val tileType: Int,
        val minZoom: Int,
        val maxZoom: Int
    )

    private data class DirEntry(
        val tileId: Long,
        val offset: Long,
        val length: Int,
        val runLength: Int
    )

    private val raf = RandomAccessFile(file, "r")
    private val fileLength = file.length()
    val header: Header
    private val rootEntries: List<DirEntry>

    init {
        require(fileLength >= 127L) { "PMTiles file truncated: $fileLength bytes" }
        val hdr = ByteArray(127)
        raf.seek(0)
        raf.readFully(hdr)
        val magic = String(hdr, 0, 7, Charsets.US_ASCII)
        require(magic == "PMTiles") { "Invalid PMTiles magic: $magic" }
        val ver = hdr[7].toInt() and 0xFF
        require(ver == 3) { "Unsupported PMTiles version: $ver (expected v3)" }

        val bb = ByteBuffer.wrap(hdr, 8, 119).order(ByteOrder.LITTLE_ENDIAN)
        header = Header(
            specVersion = ver,
            rootDirOffset = bb.long,
            rootDirLength = bb.long,
            jsonMetadataOffset = bb.long,
            jsonMetadataLength = bb.long,
            leafDirsOffset = bb.long,
            leafDirsLength = bb.long,
            tileDataOffset = bb.long,
            tileDataLength = bb.long,
            internalCompression = hdr[97].toInt() and 0xFF,
            tileCompression = hdr[98].toInt() and 0xFF,
            tileType = hdr[99].toInt() and 0xFF,
            minZoom = hdr[100].toInt() and 0xFF,
            maxZoom = hdr[101].toInt() and 0xFF
        )
        rootEntries = readDirectory(header.rootDirOffset, header.rootDirLength)
    }

    fun readMetadataJson(): String {
        if (header.jsonMetadataLength <= 0L || header.jsonMetadataLength > 4_194_304L) return "{}"
        val raw = readRange(header.jsonMetadataOffset, header.jsonMetadataLength.toInt())
        val decoded = decompressIfNeeded(raw, header.internalCompression)
        return String(decoded, Charsets.UTF_8)
    }

    @Synchronized
    fun getTile(z: Int, x: Int, y: Int): Pair<ByteArray, String>? {
        if (z < header.minZoom || z > header.maxZoom) return null
        val maxCoord = (1L shl z) - 1L
        if (x < 0 || y < 0 || x > maxCoord || y > maxCoord) return null

        val tileId = zxyToTileId(z, x.toLong(), y.toLong())
        var entries = rootEntries
        var depth = 0
        while (depth < 4) {
            val found = findEntry(entries, tileId) ?: return null
            if (found.runLength == 0) {
                // Leaf directory pointer
                entries = readDirectory(header.leafDirsOffset + found.offset, found.length.toLong())
                depth++
            } else {
                val raw = readRange(header.tileDataOffset + found.offset, found.length)
                val mime = when (header.tileType) {
                    1 -> "application/x-protobuf"
                    2 -> "image/png"
                    3 -> "image/jpeg"
                    4 -> "image/webp"
                    else -> "application/octet-stream"
                }
                val bytes = if (header.tileType == 1) {
                    // Return gzipped or raw MVT depending on header; caller sets Content-Encoding if gzip
                    raw
                } else {
                    decompressIfNeeded(raw, header.tileCompression)
                }
                return bytes to mime
            }
        }
        return null
    }

    fun isTileGzipped(): Boolean = header.tileCompression == COMPRESSION_GZIP

    @Synchronized
    private fun readRange(offset: Long, length: Int): ByteArray {
        require(offset >= 0 && length >= 0 && offset + length <= fileLength) {
            "PMTiles out-of-bounds read: off=$offset len=$length size=$fileLength"
        }
        val buf = ByteArray(length)
        raf.seek(offset)
        raf.readFully(buf)
        return buf
    }

    private fun readDirectory(offset: Long, length: Long): List<DirEntry> {
        if (length <= 0L || length > 16_777_216L) return emptyList()
        val raw = readRange(offset, length.toInt())
        val data = decompressIfNeeded(raw, header.internalCompression)
        val pos = IntArray(1)
        val numEntries = readVarint(data, pos).toInt()
        if (numEntries <= 0 || numEntries > 1_000_000) return emptyList()

        val tileIds = LongArray(numEntries)
        var lastId = 0L
        for (i in 0 until numEntries) {
            lastId += readVarint(data, pos)
            tileIds[i] = lastId
        }
        val runLengths = IntArray(numEntries) { readVarint(data, pos).toInt() }
        val lengths = IntArray(numEntries) { readVarint(data, pos).toInt() }
        val offsets = LongArray(numEntries)
        for (i in 0 until numEntries) {
            val tmp = readVarint(data, pos)
            offsets[i] = if (i > 0 && tmp == 0L) offsets[i - 1] + lengths[i - 1] else tmp - 1L
        }
        return List(numEntries) { i -> DirEntry(tileIds[i], offsets[i], lengths[i], runLengths[i]) }
    }

    private fun findEntry(entries: List<DirEntry>, tileId: Long): DirEntry? {
        var lo = 0
        var hi = entries.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = tileId.compareTo(entries[mid].tileId)
            when {
                cmp > 0 -> lo = mid + 1
                cmp < 0 -> hi = mid - 1
                else -> return entries[mid]
            }
        }
        if (hi >= 0) {
            val e = entries[hi]
            if (e.runLength == 0 || tileId - e.tileId < e.runLength) return e
        }
        return null
    }

    private fun decompressIfNeeded(raw: ByteArray, compression: Int): ByteArray = when (compression) {
        COMPRESSION_NONE, COMPRESSION_UNKNOWN -> raw
        COMPRESSION_GZIP -> GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
        else -> raw
    }

    private fun readVarint(buf: ByteArray, pos: IntArray): Long {
        var result = 0L
        var shift = 0
        while (pos[0] < buf.size) {
            val b = buf[pos[0]++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
            if (shift > 63) break
        }
        return result
    }

    override fun close() {
        runCatching { raf.close() }
    }

    companion object {
        const val COMPRESSION_UNKNOWN = 0
        const val COMPRESSION_NONE = 1
        const val COMPRESSION_GZIP = 2

        /** Official PMTiles v3 ZXY to Hilbert TileID mapping. */
        fun zxyToTileId(z: Int, x: Long, y: Long): Long {
            if (z == 0) return 0L
            var acc = 0L
            for (i in 0 until z) {
                acc += (1L shl (2 * i))
            }
            val n = 1L shl z
            var rx: Long
            var ry: Long
            var d = 0L
            var tx = x
            var ty = y
            var s = n / 2L
            while (s > 0L) {
                rx = if ((tx and s) > 0L) 1L else 0L
                ry = if ((ty and s) > 0L) 1L else 0L
                d += s * s * ((3L * rx) xor ry)
                if (ry == 0L) {
                    if (rx == 1L) {
                        tx = (s - 1L) - tx
                        ty = (s - 1L) - ty
                    }
                    val tmp = tx
                    tx = ty
                    ty = tmp
                }
                s /= 2L
            }
            return acc + d
        }
    }
}
