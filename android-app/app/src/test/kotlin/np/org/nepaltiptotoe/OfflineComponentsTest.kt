package np.org.nepaltiptotoe

import np.org.nepaltiptotoe.data.model.CartoMapStyle
import np.org.nepaltiptotoe.data.offline.MapLibreStyleBuilder
import np.org.nepaltiptotoe.data.offline.PmTilesV3Reader
import np.org.nepaltiptotoe.data.offline.StrictOfflineNetworkGuard
import okhttp3.Request
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * JUnit 5 verification tests for Offline Strict Mode Firewall, PMTiles v3 Reader,
 * and 100% Offline MapLibre Style JSON generation (zero remote URL leakage).
 */
class OfflineComponentsTest {

    @Test
    fun `strict offline firewall blocks external hosts and increments counter`() {
        val guard = StrictOfflineNetworkGuard()
        assertTrue(guard.isStrictModeEnabled())
        val client = guard.buildGuardedOkHttpClient()

        val req = Request.Builder().url("https://maps.googleapis.com/maps/api/js").build()
        val ex = assertThrows(IOException::class.java) {
            client.newCall(req).execute()
        }
        assertTrue(ex.message!!.contains("BLOCKED_BY_OFFLINE_STRICT_MODE"))
        assertEquals(1, guard.blockedRequestCount.value)
        assertEquals("maps.googleapis.com", guard.lastBlockedHost.value)
    }

    @Test
    fun `maplibre style json contains zero external URLs across all 4 cartographic styles`() {
        val localBase = "http://127.0.0.1:45123"
        for (style in CartoMapStyle.entries) {
            val json = MapLibreStyleBuilder.buildStyleJson(
                baseUrl = localBase,
                style = style,
                showAdminLayer = true,
                showContours = true,
                showHillshade = true,
                showSlopeHazard = true,
                hasBaseVectorPack = true,
                hasContourPack = true,
                hasDemPack = true,
                hasSlopePack = true,
                compareEpochOpacity = 0.65f
            )
            assertTrue(json.contains(localBase))
            assertFalse(json.contains("https://"), "Style ${style.id} leaked an https URL!")
            assertFalse(json.contains("googleapis"), "Style ${style.id} leaked Google URL!")
            assertFalse(json.contains("mapbox.com"), "Style ${style.id} leaked Mapbox URL!")
        }
    }

    @Test
    fun `pmtiles v3 hilbert tileId mapping and binary byte-range read work accurately`() {
        // Official PMTiles v3 Hilbert curve test vectors
        assertEquals(0L, PmTilesV3Reader.zxyToTileId(0, 0, 0))
        assertEquals(1L, PmTilesV3Reader.zxyToTileId(1, 0, 0))
        assertEquals(2L, PmTilesV3Reader.zxyToTileId(1, 0, 1))
        assertEquals(3L, PmTilesV3Reader.zxyToTileId(1, 1, 1))
        assertEquals(4L, PmTilesV3Reader.zxyToTileId(1, 1, 0))

        // Construct a minimal spec-compliant uncompressed PMTiles v3 file with 1 tile at (z=0,x=0,y=0)
        val tilePayload = byteArrayOf(0x1A, 0x05, 0x4E, 0x45, 0x50, 0x41, 0x4C)
        val metaJson = """{"name":"nepal_test"}""".toByteArray(Charsets.UTF_8)
        // Root dir: numEntries=1, tileIdDelta=0, runLen=1, len=tilePayload.size, offset=1 (encoded as offset+1)
        val rootDir = byteArrayOf(1, 0, 1, tilePayload.size.toByte(), 1)

        val rootOff = 127L
        val metaOff = rootOff + rootDir.size
        val tileOff = metaOff + metaJson.size

        val hdr = ByteArray(127)
        "PMTiles".toByteArray(Charsets.US_ASCII).copyInto(hdr, 0)
        hdr[7] = 3
        val bb = ByteBuffer.wrap(hdr, 8, 119).order(ByteOrder.LITTLE_ENDIAN)
        bb.putLong(rootOff)
        bb.putLong(rootDir.size.toLong())
        bb.putLong(metaOff)
        bb.putLong(metaJson.size.toLong())
        bb.putLong(0L) // leafDirsOffset
        bb.putLong(0L) // leafDirsLength
        bb.putLong(tileOff)
        bb.putLong(tilePayload.size.toLong())
        hdr[97] = PmTilesV3Reader.COMPRESSION_NONE.toByte()
        hdr[98] = PmTilesV3Reader.COMPRESSION_NONE.toByte()
        hdr[99] = 1 // MVT protobuf
        hdr[100] = 0 // minZoom
        hdr[101] = 10 // maxZoom

        val baos = ByteArrayOutputStream()
        baos.write(hdr)
        baos.write(rootDir)
        baos.write(metaJson)
        baos.write(tilePayload)

        val tmp = File.createTempFile("nepal_test_", ".pmtiles")
        try {
            tmp.writeBytes(baos.toByteArray())
            PmTilesV3Reader(tmp).use { reader ->
                assertEquals(3, reader.header.specVersion)
                assertTrue(reader.readMetadataJson().contains("nepal_test"))
                val got = reader.getTile(0, 0, 0)
                assertTrue(got != null)
                assertArrayEquals(tilePayload, got!!.first)
                assertEquals("application/x-protobuf", got.second)
            }
        } finally {
            tmp.delete()
        }
    }
}
