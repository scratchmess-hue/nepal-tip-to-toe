package np.org.nepaltiptotoe.data.model

import np.org.nepaltiptotoe.geo.GeoCoordinate

/** All 10 Authoritative GIS Domains for Nepal Tip-to-Toe. */
enum class GisLayerDomain(
    val code: String,
    val title: String,
    val titleNe: String,
    val colorHex: String,
    val defaultVisible: Boolean = true
) {
    L01_ADMIN("L01", "Admin Boundaries", "प्रशासनिक सीमा", "#38BDF8", true),
    L02_ELEVATION_CRYO("L02", "Elevation & Cryosphere", "उचाइ र हिमनदी", "#A78BFA", true),
    L03_HYDROLOGY("L03", "Hydrology & Water", "जलस्रोत र नदी", "#0EA5E9", true),
    L04_TRANSPORT("L04", "Transport & Corridors", "यातायात र मार्ग", "#F59E0B", true),
    L05_TREKKING_RESCUE("L05", "Trekking & Rescue", "पदयात्रा र उद्धार", "#10B981", true),
    L06_FORGOTTEN_HERITAGE("L06", "Forgotten & Heritage", "ऐतिहासिक र सम्पदा", "#D97706", true),
    L07_HAZARDS_GLOF("L07", "Hazards & GLOF", "विपद् र हिमताल जोखिम", "#EF4444", true),
    L08_UTILITIES_TELECOM("L08", "Utilities & Telecom", "सञ्चार र ऊर्जा", "#06B6D4", true),
    L09_ECOLOGY_PARKS("L09", "Ecology & Parks", "निकुञ्ज र संरक्षण", "#22C55E", true),
    L10_FUTURE_DEV("L10", "Future Development", "भावी विकास आयोजना", "#F97316", true);

    companion object {
        fun fromCode(code: String): GisLayerDomain =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: L05_TREKKING_RESCUE
    }
}

/** 4D Temporal Axis Epochs. */
enum class TemporalEpoch(val code: String, val label: String, val labelNe: String) {
    WHAT_WAS("WHAT_WAS", "What Was", "विगत"),
    WHAT_IS("WHAT_IS", "What Is", "वर्तमान"),
    WHAT_IS_TO_BE("WHAT_IS_TO_BE", "What Is To Be", "भविष्य"),
    ALL("ALL", "All Epochs", "सबै काल")
}

/** Strict Provenance & Ground-Truth Verification Status. */
enum class VerificationStatus(val code: String, val badgeLabel: String, val colorHex: String) {
    FIELD_VERIFIED("FIELD_VERIFIED", "Field Verified", "#10B981"),
    OFFICIAL_SURVEY("OFFICIAL_SURVEY", "Official Survey", "#38BDF8"),
    OSM_COMMUNITY("OSM_COMMUNITY", "OSM Community", "#818CF8"),
    PROJECTED_FUTURE("PROJECTED_FUTURE", "Projected Future", "#F97316"),
    UNVERIFIED_ORAL_HISTORY("UNVERIFIED_ORAL_HISTORY", "Unverified Oral History", "#FACC15");

    companion object {
        fun fromCode(code: String): VerificationStatus =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: OSM_COMMUNITY
    }
}

/** 4 High-Contrast Outdoor Cartographic Map Styles (100% Offline). */
enum class CartoMapStyle(val id: String, val label: String, val description: String) {
    TOPO_DAY("topo-day", "Topo Day", "Outdoor topographic parchment & forest contrast"),
    SNOW_GLARE("snow-glare", "Snow / Glare", "High-altitude whiteout ink-on-snow high contrast"),
    NIGHT_LOW_LIGHT("night-ops", "Night Vision", "Low-light OLED red-amber night preservation"),
    HAZARD_FOCUS("hazard-focus", "Hazard Focus", "Muted terrain highlighting GLOF, seismic & >30° slopes")
}

data class NepalFeature(
    val rowId: Long,
    val featureId: String,
    val name: String,
    val nameNe: String,
    val aliases: String,
    val layerCode: String,
    val category: String,
    val temporalEpoch: String,
    val whatWas: String,
    val whatIs: String,
    val whatIsToBe: String,
    val elevationM: Double?,
    val physiographicZone: String,
    val province: String,
    val district: String,
    val palika: String,
    val helipadTelecom: String,
    val infraGaps: String,
    val targetHorizon: String,
    val details: String,
    val source: String,
    val verificationStatus: VerificationStatus,
    val lastVerifiedUtc: String,
    val confidenceScore: Double,
    val geometryType: String,
    val lat: Double,
    val lon: Double,
    val geoJsonGeometry: String,
    val distanceMetersFromUser: Double? = null
) {
    fun toCoordinate(): GeoCoordinate = GeoCoordinate(lat, lon, elevationM)
}

data class FieldAuditRecord(
    val id: Long = 0,
    val auditUuid: String,
    val title: String,
    val category: String,
    val layerCode: String,
    val temporalEpoch: String,
    val verificationStatus: String,
    val lat: Double,
    val lon: Double,
    val elevationMslM: Double?,
    val horizontalAccuracyM: Double?,
    val notes: String,
    val photoPath: String?,
    val createdUtc: String,
    val exported: Boolean = false
)

data class TrackSessionRecord(
    val id: Long = 0,
    val name: String,
    val startedUtc: String,
    val endedUtc: String?,
    val pointCount: Int,
    val distanceMeters: Double,
    val ascentMeters: Double,
    val descentMeters: Double,
    val active: Boolean
)

data class TrackPointRecord(
    val id: Long = 0,
    val sessionId: Long,
    val timestampMs: Long,
    val lat: Double,
    val lon: Double,
    val ellipsoidalAltM: Double?,
    val geoidUndulationM: Double?,
    val mslAltM: Double?,
    val baroPressureHpa: Double?,
    val accuracyM: Double?,
    val speedMps: Double?,
    val satellitesUsed: Int
)

data class OfflinePackRecord(
    val packId: String,
    val title: String,
    val kind: String,
    val filePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val verified: Boolean,
    val installedUtc: String,
    val active: Boolean
)
