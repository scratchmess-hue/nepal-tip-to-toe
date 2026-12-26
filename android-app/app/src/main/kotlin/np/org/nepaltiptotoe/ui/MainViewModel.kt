package np.org.nepaltiptotoe.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import np.org.nepaltiptotoe.data.gnss.MountainTelemetryState
import np.org.nepaltiptotoe.data.model.CartoMapStyle
import np.org.nepaltiptotoe.data.model.FieldAuditRecord
import np.org.nepaltiptotoe.data.model.GisLayerDomain
import np.org.nepaltiptotoe.data.model.NepalFeature
import np.org.nepaltiptotoe.data.model.TemporalEpoch
import np.org.nepaltiptotoe.data.offline.MapLibreStyleBuilder
import np.org.nepaltiptotoe.data.packs.ManifestPackSummary
import np.org.nepaltiptotoe.data.packs.PackImportResult
import np.org.nepaltiptotoe.data.routing.OfflineRouteResult
import np.org.nepaltiptotoe.di.AppContainer
import np.org.nepaltiptotoe.geo.GeoCoordinate
import np.org.nepaltiptotoe.geo.GeodesicMath
import np.org.nepaltiptotoe.geo.RoutingProfile
import np.org.nepaltiptotoe.service.MountainTrackingService
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.UUID

enum class AppTab(val label: String) {
    MAP("Map"),
    SEARCH("Search"),
    ROUTE("Route"),
    SURVIVAL("Survival"),
    FIELD_PACKS("Field & Packs")
}

data class CameraTarget(
    val lat: Double,
    val lon: Double,
    val zoom: Double,
    val tilt: Double = 0.0,
    val seq: Long = System.nanoTime()
)

data class MainUiState(
    val activeTab: AppTab = AppTab.MAP,
    val mapStyle: CartoMapStyle = CartoMapStyle.TOPO_DAY,
    val enabledLayers: Set<String> = GisLayerDomain.entries.map { it.code }.toSet(),
    val layerCounts: Map<String, Int> = emptyMap(),
    val primaryEpoch: TemporalEpoch = TemporalEpoch.ALL,
    val compareEpoch: TemporalEpoch? = null,
    val compareOpacity: Float = 0.6f,
    val is3dPitch: Boolean = false,
    val showContours: Boolean = true,
    val showHillshade: Boolean = true,
    val showSlopeHazard: Boolean = true,
    val styleRevision: Int = 1,
    val styleJson: String = "",
    val selectedFeature: NepalFeature? = null,
    val cameraTarget: CameraTarget = CameraTarget(28.3500, 84.1240, 5.4, 0.0),
    val mapCenterLat: Double = 28.3500,
    val mapCenterLon: Double = 84.1240,
    // Search
    val searchQuery: String = "",
    val searchCategory: String = "ALL",
    val searchLayer: String = "ALL",
    val searchResults: List<NepalFeature> = emptyList(),
    val searchLatencyMs: Long = 0L,
    // Routing
    val routeProfile: RoutingProfile = RoutingProfile.TREK_FOOT,
    val routeOriginLabel: String = "Pokhara Hub",
    val routeOriginCoord: GeoCoordinate = GeoCoordinate(28.2096, 83.9856, 822.0),
    val routeDestLabel: String = "Lo Manthang (Walled City)",
    val routeDestCoord: GeoCoordinate = GeoCoordinate(29.1833, 83.9583, 3840.0),
    val activeRoute: OfflineRouteResult? = null,
    val offRouteAlertEnabled: Boolean = false,
    val offRouteDeviationM: Double? = null,
    val isOffRouteAlarm: Boolean = false,
    // Survival & Rescue
    val telemetry: MountainTelemetryState = MountainTelemetryState(),
    val nearestHelipads: List<NepalFeature> = emptyList(),
    val nearestHazards: List<NepalFeature> = emptyList(),
    val nearestPasses: List<NepalFeature> = emptyList(),
    // Field & Packs
    val manifestCatalog: List<ManifestPackSummary> = emptyList(),
    val statusBanner: String? = null,
    val totalFeatureCount: Int = 0,
    val buildUtc: String = "UNKNOWN"
)

class MainViewModel(val container: AppContainer) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _ui = MutableStateFlow(MainUiState())
    val ui: StateFlow<MainUiState> = _ui.asStateFlow()

    val auditsFlow = container.fieldStore.audits
    val sessionsFlow = container.fieldStore.sessions
    val packsFlow = container.fieldStore.packs
    val strictOfflineFlow = container.strictOfflineGuard.strictModeEnabled
    val blockedNetCountFlow = container.strictOfflineGuard.blockedRequestCount
    val lastBlockedHostFlow = container.strictOfflineGuard.lastBlockedHost

    private var lastOffRouteVibrateMs = 0L

    init {
        scope.launch {
            val meta = withContext(Dispatchers.IO) { container.masterDb.getMetadata() }
            val counts = withContext(Dispatchers.IO) { container.masterDb.getLayerCounts() }
            val catalog = withContext(Dispatchers.IO) { container.packManager.loadBundledManifest() }
            val initialSearch = withContext(Dispatchers.IO) { container.masterDb.searchOffline("", limit = 50) }
            val defaultRoute = withContext(Dispatchers.IO) {
                container.routingEngine.computeRoute(
                    listOf(
                        "Pokhara Hub" to GeoCoordinate(28.2096, 83.9856, 822.0),
                        "Lo Manthang (Walled City)" to GeoCoordinate(29.1833, 83.9583, 3840.0)
                    ),
                    RoutingProfile.TREK_FOOT
                )
            }
            container.tileServer.setRouteGeoJson(defaultRoute.geoJson)
            val styleJson = rebuildStyleJson(_ui.value)
            _ui.value = _ui.value.copy(
                layerCounts = counts,
                totalFeatureCount = meta["feature_count"]?.toIntOrNull() ?: counts.values.sum(),
                buildUtc = meta["build_utc"] ?: "UNKNOWN",
                manifestCatalog = catalog,
                searchResults = initialSearch,
                activeRoute = defaultRoute,
                styleJson = styleJson,
                styleRevision = _ui.value.styleRevision + 1
            )
            refreshRescueProximity(GeoCoordinate(28.2096, 83.9856, 822.0))
        }

        // Observe live GNSS & Barometer telemetry + compute real-time off-route deviation alerts
        scope.launch {
            container.gnssManager.state.collectLatest { tel ->
                val curCoord = tel.toCoordinateOrNull()
                val route = _ui.value.activeRoute
                var devM: Double? = null
                var alarm = false
                if (curCoord != null && route != null && _ui.value.offRouteAlertEnabled) {
                    devM = GeodesicMath.distanceToPolylineMeters(curCoord, route.polyline)
                    alarm = devM > 120.0
                    if (alarm && System.currentTimeMillis() - lastOffRouteVibrateMs > 15_000L) {
                        lastOffRouteVibrateMs = System.currentTimeMillis()
                        triggerOffRouteVibration()
                    }
                }
                _ui.value = _ui.value.copy(
                    telemetry = tel,
                    offRouteDeviationM = devM,
                    isOffRouteAlarm = alarm
                )
                if (curCoord != null) {
                    refreshRescueProximity(curCoord)
                }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _ui.value = _ui.value.copy(activeTab = tab)
    }

    fun clearBanner() {
        _ui.value = _ui.value.copy(statusBanner = null)
    }

    fun updateMapCenter(lat: Double, lon: Double) {
        if (lat.isFinite() && lon.isFinite()) {
            _ui.value = _ui.value.copy(mapCenterLat = lat, mapCenterLon = lon)
        }
    }

    fun selectMapStyle(style: CartoMapStyle) {
        val next = _ui.value.copy(mapStyle = style)
        _ui.value = next.copy(styleJson = rebuildStyleJson(next), styleRevision = next.styleRevision + 1)
    }

    fun toggle3dPitch() {
        val nextPitch = !_ui.value.is3dPitch
        val cur = _ui.value
        _ui.value = cur.copy(
            is3dPitch = nextPitch,
            cameraTarget = CameraTarget(
                lat = cur.mapCenterLat,
                lon = cur.mapCenterLon,
                zoom = if (nextPitch) 8.5 else 6.8,
                tilt = if (nextPitch) 52.0 else 0.0
            )
        )
    }

    fun toggleLayer(layerCode: String) {
        val cur = _ui.value.enabledLayers.toMutableSet()
        if (layerCode in cur) cur.remove(layerCode) else cur.add(layerCode)
        applyLayerAndEpochFilter(cur, _ui.value.primaryEpoch, _ui.value.compareEpoch, _ui.value.compareOpacity)
    }

    fun setAllLayers(enabled: Boolean) {
        val next = if (enabled) GisLayerDomain.entries.map { it.code }.toSet() else emptySet()
        applyLayerAndEpochFilter(next, _ui.value.primaryEpoch, _ui.value.compareEpoch, _ui.value.compareOpacity)
    }

    fun selectTemporalEpoch(epoch: TemporalEpoch) {
        applyLayerAndEpochFilter(_ui.value.enabledLayers, epoch, _ui.value.compareEpoch, _ui.value.compareOpacity)
    }

    fun selectCompareEpoch(epoch: TemporalEpoch?) {
        applyLayerAndEpochFilter(_ui.value.enabledLayers, _ui.value.primaryEpoch, epoch, _ui.value.compareOpacity)
    }

    fun updateCompareOpacity(opacity: Float) {
        val next = _ui.value.copy(compareOpacity = opacity.coerceIn(0.15f, 1.0f))
        _ui.value = next.copy(styleJson = rebuildStyleJson(next), styleRevision = next.styleRevision + 1)
    }

    fun toggleTerrainOption(contours: Boolean? = null, hillshade: Boolean? = null, slopeHazard: Boolean? = null) {
        val next = _ui.value.copy(
            showContours = contours ?: _ui.value.showContours,
            showHillshade = hillshade ?: _ui.value.showHillshade,
            showSlopeHazard = slopeHazard ?: _ui.value.showSlopeHazard
        )
        _ui.value = next.copy(styleJson = rebuildStyleJson(next), styleRevision = next.styleRevision + 1)
    }

    private fun applyLayerAndEpochFilter(
        layers: Set<String>,
        primary: TemporalEpoch,
        compare: TemporalEpoch?,
        opacity: Float
    ) {
        scope.launch {
            val geoJson = withContext(Dispatchers.IO) {
                container.masterDb.buildFilteredMapGeoJson(layers, primary, compare)
            }
            container.tileServer.setFeaturesGeoJson(geoJson)
            val next = _ui.value.copy(
                enabledLayers = layers,
                primaryEpoch = primary,
                compareEpoch = compare,
                compareOpacity = opacity
            )
            _ui.value = next.copy(styleJson = rebuildStyleJson(next), styleRevision = next.styleRevision + 1)
        }
    }

    fun inspectFeatureById(featureId: String) {
        scope.launch {
            val feat = withContext(Dispatchers.IO) { container.masterDb.getFeatureById(featureId) }
            if (feat != null) {
                _ui.value = _ui.value.copy(selectedFeature = feat)
            }
        }
    }

    fun inspectFeature(feature: NepalFeature?) {
        _ui.value = _ui.value.copy(selectedFeature = feature)
    }

    fun flyToFeature(feature: NepalFeature) {
        _ui.value = _ui.value.copy(
            activeTab = AppTab.MAP,
            selectedFeature = feature,
            cameraTarget = CameraTarget(feature.lat, feature.lon, zoom = 10.2, tilt = if (_ui.value.is3dPitch) 48.0 else 0.0)
        )
    }

    fun centerOnNepal() {
        _ui.value = _ui.value.copy(
            cameraTarget = CameraTarget(28.3500, 84.1240, zoom = 5.4, tilt = 0.0),
            is3dPitch = false
        )
    }

    fun centerOnGnssOrGandaki() {
        val tel = _ui.value.telemetry
        val target = if (tel.lat != null && tel.lon != null) {
            CameraTarget(tel.lat, tel.lon, zoom = 12.0, tilt = if (_ui.value.is3dPitch) 45.0 else 0.0)
        } else {
            CameraTarget(28.7807, 83.7230, zoom = 8.4, tilt = if (_ui.value.is3dPitch) 45.0 else 0.0)
        }
        _ui.value = _ui.value.copy(cameraTarget = target)
    }

    fun runSearch(query: String = _ui.value.searchQuery, category: String = _ui.value.searchCategory, layer: String = _ui.value.searchLayer) {
        _ui.value = _ui.value.copy(searchQuery = query, searchCategory = category, searchLayer = layer)
        scope.launch {
            val t0 = System.nanoTime()
            val userLoc = _ui.value.telemetry.toCoordinateOrNull()
            val res = withContext(Dispatchers.IO) {
                container.masterDb.searchOffline(
                    query = query,
                    categoryFilter = category,
                    layerFilter = layer,
                    userLocation = userLoc,
                    limit = 80
                )
            }
            val ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
            _ui.value = _ui.value.copy(searchResults = res, searchLatencyMs = ms)
        }
    }

    fun routeToFeature(feature: NepalFeature) {
        val originCoord = _ui.value.telemetry.toCoordinateOrNull() ?: _ui.value.routeOriginCoord
        val originLabel = if (_ui.value.telemetry.hasFix) "Current GNSS Fix" else _ui.value.routeOriginLabel
        computeOfflineRoute(
            originLabel = originLabel,
            originCoord = originCoord,
            destLabel = feature.name,
            destCoord = feature.toCoordinate(),
            profile = _ui.value.routeProfile,
            switchToRouteTab = true
        )
    }

    fun setRoutingProfile(profile: RoutingProfile) {
        computeOfflineRoute(
            originLabel = _ui.value.routeOriginLabel,
            originCoord = _ui.value.routeOriginCoord,
            destLabel = _ui.value.routeDestLabel,
            destCoord = _ui.value.routeDestCoord,
            profile = profile,
            switchToRouteTab = false
        )
    }

    fun toggleOffRouteAlert(enabled: Boolean) {
        _ui.value = _ui.value.copy(offRouteAlertEnabled = enabled, isOffRouteAlarm = if (!enabled) false else _ui.value.isOffRouteAlarm)
    }

    fun computeOfflineRoute(
        originLabel: String,
        originCoord: GeoCoordinate,
        destLabel: String,
        destCoord: GeoCoordinate,
        profile: RoutingProfile = _ui.value.routeProfile,
        switchToRouteTab: Boolean = false
    ) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                container.routingEngine.computeRoute(
                    listOf(originLabel to originCoord, destLabel to destCoord),
                    profile
                )
            }
            container.tileServer.setRouteGeoJson(result.geoJson)
            val next = _ui.value.copy(
                activeTab = if (switchToRouteTab) AppTab.ROUTE else _ui.value.activeTab,
                routeProfile = profile,
                routeOriginLabel = originLabel,
                routeOriginCoord = originCoord,
                routeDestLabel = destLabel,
                routeDestCoord = destCoord,
                activeRoute = result,
                selectedFeature = null,
                statusBanner = "Offline route ready: ${String.format("%.1f km", result.summary.totalDistanceM / 1000.0)} • +${result.summary.totalAscentM.toInt()}m"
            )
            _ui.value = next.copy(styleJson = rebuildStyleJson(next), styleRevision = next.styleRevision + 1)
        }
    }

    fun showActiveRouteOnMap() {
        val r = _ui.value.activeRoute ?: return
        val mid = r.polyline[r.polyline.size / 2]
        _ui.value = _ui.value.copy(
            activeTab = AppTab.MAP,
            cameraTarget = CameraTarget(mid.lat, mid.lon, zoom = 8.4, tilt = if (_ui.value.is3dPitch) 45.0 else 0.0)
        )
    }

    private fun refreshRescueProximity(origin: GeoCoordinate) {
        scope.launch {
            val helis = withContext(Dispatchers.IO) {
                container.masterDb.findNearestByCategories(origin, listOf("HELIPAD", "AIRPORT"), 6)
            }
            val hazards = withContext(Dispatchers.IO) {
                container.masterDb.findNearestByCategories(origin, listOf("GLOF_LAKE", "SEISMIC_HAZARD"), 5)
            }
            val passes = withContext(Dispatchers.IO) {
                container.masterDb.findNearestByCategories(origin, listOf("PASS", "CORRIDOR_NODE"), 5)
            }
            _ui.value = _ui.value.copy(nearestHelipads = helis, nearestHazards = hazards, nearestPasses = passes)
        }
    }

    fun startGnssSensors() {
        container.gnssManager.startListening()
    }

    fun startTrackRecording(context: Context, trackName: String) {
        val intent = Intent(context, MountainTrackingService::class.java).apply {
            action = MountainTrackingService.ACTION_START
            putExtra(MountainTrackingService.EXTRA_TRACK_NAME, trackName)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        _ui.value = _ui.value.copy(statusBanner = "Foreground GNSS track recorder started (EGM96 MSL).")
    }

    fun stopTrackRecording(context: Context) {
        val intent = Intent(context, MountainTrackingService::class.java).apply {
            action = MountainTrackingService.ACTION_STOP
        }
        context.startService(intent)
        _ui.value = _ui.value.copy(statusBanner = "Track session saved to offline SQLite database.")
    }

    fun saveFieldAudit(
        title: String,
        category: String,
        layerCode: String,
        temporalEpoch: String,
        verificationStatus: String,
        notes: String,
        photoPath: String?,
        latOverride: Double? = null,
        lonOverride: Double? = null
    ) {
        val tel = _ui.value.telemetry
        val lat = latOverride ?: tel.lat ?: _ui.value.mapCenterLat
        val lon = lonOverride ?: tel.lon ?: _ui.value.mapCenterLon
        val msl = tel.fusedAltM ?: tel.mslOrthometricAltM
        val rec = FieldAuditRecord(
            auditUuid = UUID.randomUUID().toString(),
            title = title.trim().ifEmpty { "Field Observation" },
            category = category,
            layerCode = layerCode,
            temporalEpoch = temporalEpoch,
            verificationStatus = verificationStatus,
            lat = lat,
            lon = lon,
            elevationMslM = msl,
            horizontalAccuracyM = tel.horizontalAccuracyM,
            notes = notes.trim().ifEmpty { "Field verification logged offline." },
            photoPath = photoPath,
            createdUtc = DateTimeFormatter.ISO_INSTANT.format(Instant.now())
        )
        scope.launch {
            withContext(Dispatchers.IO) { container.fieldStore.insertAudit(rec) }
            _ui.value = _ui.value.copy(statusBanner = "Saved field audit '${rec.title}' at ${String.format("%.4f°N, %.4f°E", lat, lon)}")
        }
    }

    fun exportFieldAudits(format: String) {
        scope.launch {
            val audits = auditsFlow.value
            if (audits.isEmpty()) {
                _ui.value = _ui.value.copy(statusBanner = "No field audits to export yet — log an observation first.")
                return@launch
            }
            val outFile = withContext(Dispatchers.IO) {
                val f = if (format == "KML") container.exporter.exportAuditsKml(audits) else container.exporter.exportAuditsGeoJson(audits)
                container.fieldStore.markAllAuditsExported()
                f
            }
            _ui.value = _ui.value.copy(statusBanner = "Exported ${audits.size} audit(s) to ${outFile.name}")
        }
    }

    fun exportTrackSession(sessionId: Long, format: String) {
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                val session = container.fieldStore.listSessions().firstOrNull { it.id == sessionId }
                    ?: return@withContext "Track session not found."
                val pts = container.fieldStore.listTrackPoints(sessionId)
                val out = if (format == "GPX") container.exporter.exportTrackGpx(session, pts) else container.exporter.exportTrackGeoJson(session, pts)
                // Also render track on MapLibre live track layer
                if (pts.size >= 2) {
                    val coords = JSONArray()
                    pts.forEach { p -> coords.put(JSONArray().put(p.lon).put(p.lat)) }
                    val fc = JSONObject().put("type", "FeatureCollection").put(
                        "features",
                        JSONArray().put(
                            JSONObject().put("type", "Feature")
                                .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coords))
                                .put("properties", JSONObject().put("session_id", session.id))
                        )
                    )
                    container.tileServer.setTrackGeoJson(fc.toString())
                }
                "Exported ${pts.size} trackpoints to ${out.name}"
            }
            _ui.value = _ui.value.copy(statusBanner = msg)
        }
    }

    fun importPackUri(uri: Uri) {
        scope.launch {
            _ui.value = _ui.value.copy(statusBanner = "Verifying SHA-256 & archive header...")
            val res: PackImportResult = withContext(Dispatchers.IO) { container.packManager.importFromSafUri(uri) }
            val next = _ui.value.copy(statusBanner = res.message)
            _ui.value = if (res.success) {
                next.copy(styleJson = rebuildStyleJson(next), styleRevision = next.styleRevision + 1)
            } else next
        }
    }

    fun setStrictOfflineMode(enabled: Boolean) {
        container.strictOfflineGuard.setStrictMode(enabled)
        _ui.value = _ui.value.copy(
            statusBanner = if (enabled) "OFFLINE_STRICT_MODE enabled — all external network calls blocked."
            else "Pack Sync window opened — external HTTPS allowed only for explicit downloads."
        )
    }

    fun testStrictOfflineGuard() {
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                val client = container.strictOfflineGuard.buildGuardedOkHttpClient()
                val req = okhttp3.Request.Builder().url("https://example.com/telemetry-probe").build()
                try {
                    client.newCall(req).execute().close()
                    "WARNING: External request succeeded (strict mode is OFF)."
                } catch (e: Exception) {
                    "VERIFIED BLOCKED: ${e.message}"
                }
            }
            _ui.value = _ui.value.copy(statusBanner = msg)
        }
    }

    private fun triggerOffRouteVibration() {
        runCatching {
            @Suppress("DEPRECATION")
            val vib = container.appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib?.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib?.vibrate(300)
            }
        }
    }

    private fun rebuildStyleJson(state: MainUiState): String = MapLibreStyleBuilder.buildStyleJson(
        baseUrl = container.tileServer.baseUrl,
        style = state.mapStyle,
        showAdminLayer = "L01" in state.enabledLayers,
        showContours = state.showContours,
        showHillshade = state.showHillshade,
        showSlopeHazard = state.showSlopeHazard,
        hasBaseVectorPack = container.tileServer.hasBaseVectorPack(),
        hasContourPack = container.tileServer.hasContourPack(),
        hasDemPack = container.tileServer.hasDemPack(),
        hasSlopePack = container.tileServer.hasSlopePack(),
        compareEpochOpacity = state.compareOpacity
    )
}
