package np.org.nepaltiptotoe.data.export

import android.content.Context
import np.org.nepaltiptotoe.data.model.FieldAuditRecord
import np.org.nepaltiptotoe.data.model.TrackPointRecord
import np.org.nepaltiptotoe.data.model.TrackSessionRecord
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * Clean RFC-7946 GeoJSON, KML 2.2 (Google Earth / My Maps), and GPX 1.1 Exporter
 * for Field Ground-Truthing Audits and Offline Mountain GNSS Track Logs.
 */
class FieldExporter(private val context: Context) {

    private val exportDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "exports").apply { mkdirs() }

    fun exportAuditsGeoJson(audits: List<FieldAuditRecord>): File {
        val arr = JSONArray()
        for (a in audits) {
            val coords = JSONArray().put(a.lon).put(a.lat)
            a.elevationMslM?.let { coords.put(it) }
            val props = JSONObject().apply {
                put("feature_id", "FIELD-${a.auditUuid.take(8)}")
                put("name", a.title)
                put("layer_code", a.layerCode)
                put("category", a.category)
                put("temporal_epoch", a.temporalEpoch)
                put("verification_status", a.verificationStatus)
                put("elevation_m", a.elevationMslM ?: JSONObject.NULL)
                put("horizontal_accuracy_m", a.horizontalAccuracyM ?: JSONObject.NULL)
                put("notes", a.notes)
                put("photo_path", a.photoPath ?: "UNKNOWN")
                put("source", "FIELD_GROUND_TRUTH_APP")
                put("last_verified_utc", a.createdUtc)
                put("confidence_score", 0.95)
            }
            arr.put(
                JSONObject().apply {
                    put("type", "Feature")
                    put("geometry", JSONObject().apply {
                        put("type", "Point")
                        put("coordinates", coords)
                    })
                    put("properties", props)
                }
            )
        }
        val doc = JSONObject().apply {
            put("type", "FeatureCollection")
            put("name", "Nepal_Tip_to_Toe_Field_Audits")
            put("crs_note", "WGS84 EPSG:4326, EGM96 MSL elevation meters")
            put("features", arr)
        }
        val file = File(exportDir, "nepal_field_audits_${timestampTag()}.geojson")
        file.writeText(doc.toString(2), Charsets.UTF_8)
        return file
    }

    fun exportAuditsKml(audits: List<FieldAuditRecord>): File {
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<kml xmlns="http://www.opengis.net/kml/2.2">""")
        sb.appendLine("  <Document>")
        sb.appendLine("    <name>Nepal Tip-to-Toe Field Audits</name>")
        for (a in audits) {
            val z = a.elevationMslM ?: 0.0
            sb.appendLine("    <Placemark>")
            sb.appendLine("      <name>${xmlEsc(a.title)}</name>")
            sb.appendLine(
                "      <description>${xmlEsc("Layer: ${a.layerCode} | Epoch: ${a.temporalEpoch} | Status: ${a.verificationStatus} | MSL: ${a.elevationMslM?.toInt() ?: "UNKNOWN"}m | Notes: ${a.notes} | UTC: ${a.createdUtc}")}</description>"
            )
            sb.appendLine("      <Point><coordinates>${a.lon},${a.lat},$z</coordinates></Point>")
            sb.appendLine("    </Placemark>")
        }
        sb.appendLine("  </Document>")
        sb.appendLine("</kml>")
        val file = File(exportDir, "nepal_field_audits_${timestampTag()}.kml")
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    fun exportTrackGpx(session: TrackSessionRecord, points: List<TrackPointRecord>): File {
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<gpx version="1.1" creator="Nepal Tip-to-Toe Offline GIS" xmlns="http://www.topografix.com/GPX/1/1">""")
        sb.appendLine("  <metadata><name>${xmlEsc(session.name)}</name><time>${xmlEsc(session.startedUtc)}</time></metadata>")
        sb.appendLine("  <trk>")
        sb.appendLine("    <name>${xmlEsc(session.name)}</name>")
        sb.appendLine("    <trkseg>")
        for (pt in points) {
            sb.append("""      <trkpt lat="${pt.lat}" lon="${pt.lon}">""")
            pt.mslAltM?.let { sb.append("<ele>${String.format("%.2f", it)}</ele>") }
            sb.append("<time>${DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(pt.timestampMs))}</time>")
            sb.appendLine("</trkpt>")
        }
        sb.appendLine("    </trkseg>")
        sb.appendLine("  </trk>")
        sb.appendLine("</gpx>")
        val file = File(exportDir, "nepal_track_${session.id}_${timestampTag()}.gpx")
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    fun exportTrackGeoJson(session: TrackSessionRecord, points: List<TrackPointRecord>): File {
        val coords = JSONArray()
        for (pt in points) {
            val c = JSONArray().put(pt.lon).put(pt.lat)
            pt.mslAltM?.let { c.put(it) }
            coords.put(c)
        }
        val doc = JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", JSONArray().put(
                JSONObject().apply {
                    put("type", "Feature")
                    put("geometry", JSONObject().apply {
                        put("type", if (points.size >= 2) "LineString" else "Point")
                        put("coordinates", if (points.size >= 2) coords else (coords.opt(0) ?: JSONArray()))
                    })
                    put("properties", JSONObject().apply {
                        put("session_id", session.id)
                        put("name", session.name)
                        put("started_utc", session.startedUtc)
                        put("distance_m", session.distanceMeters)
                        put("ascent_m", session.ascentMeters)
                        put("descent_m", session.descentMeters)
                        put("source", "NEPAL_TIP_TO_TOE_GNSS_EGM96")
                    })
                }
            ))
        }
        val file = File(exportDir, "nepal_track_${session.id}_${timestampTag()}.geojson")
        file.writeText(doc.toString(2), Charsets.UTF_8)
        return file
    }

    private fun timestampTag(): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.now()).replace(":", "").replace("-", "").take(15)

    private fun xmlEsc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
