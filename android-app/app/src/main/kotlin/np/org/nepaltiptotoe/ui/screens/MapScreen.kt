package np.org.nepaltiptotoe.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import np.org.nepaltiptotoe.data.model.CartoMapStyle
import np.org.nepaltiptotoe.data.model.GisLayerDomain
import np.org.nepaltiptotoe.data.model.NepalFeature
import np.org.nepaltiptotoe.data.model.TemporalEpoch
import np.org.nepaltiptotoe.geo.GeoCoordinate
import np.org.nepaltiptotoe.ui.MainUiState
import np.org.nepaltiptotoe.ui.MainViewModel
import np.org.nepaltiptotoe.ui.theme.NepalColors
import np.org.nepaltiptotoe.ui.theme.parseHexColor
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

@Composable
fun MapScreen(
    ui: MainUiState,
    strictOffline: Boolean,
    blockedCount: Int,
    lifecycleOwner: LifecycleOwner,
    mapLibreReady: Boolean,
    mapLibreError: String?,
    viewModel: MainViewModel
) {
    val context = LocalContext.current

    var showLayerDrawer by remember { mutableStateOf(false) }
    var showStylePicker by remember { mutableStateOf(false) }
    var showTemporalDrawer by remember { mutableStateOf(false) }
    var mapInitFailure by remember { mutableStateOf(mapLibreError) }

    val mapView: MapView? = remember(mapLibreReady) {
        if (!mapLibreReady) null
        else runCatching {
            val opts = MapLibreMapOptions.createFromAttributes(context).textureMode(true)
            MapView(context, opts).apply { onCreate(null) }
        }.onFailure { err ->
            mapInitFailure = "${err.javaClass.simpleName}: ${err.message}"
        }.getOrNull()
    }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }

    DisposableEffect(lifecycleOwner, mapView) {
        if (mapView == null) {
            onDispose {}
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> runCatching { mapView.onStart() }
                    Lifecycle.Event.ON_RESUME -> runCatching { mapView.onResume() }
                    Lifecycle.Event.ON_PAUSE -> runCatching { mapView.onPause() }
                    Lifecycle.Event.ON_STOP -> runCatching { mapView.onStop() }
                    Lifecycle.Event.ON_DESTROY -> runCatching { mapView.onDestroy() }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            runCatching { mapView.onStart() }
            runCatching { mapView.onResume() }
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                runCatching { mapView.onPause() }
                runCatching { mapView.onStop() }
                runCatching { mapView.onDestroy() }
            }
        }
    }

    // Apply offline MapLibre Style JSON whenever layers, temporal epoch, or carto style changes
    LaunchedEffect(mapRef, ui.styleRevision) {
        val map = mapRef ?: return@LaunchedEffect
        if (ui.styleJson.isNotBlank()) {
            runCatching { map.setStyle(Style.Builder().fromJson(ui.styleJson)) }
        }
    }

    // Animate camera on fly-to / 3D pitch changes
    LaunchedEffect(mapRef, ui.cameraTarget.seq) {
        val map = mapRef ?: return@LaunchedEffect
        val pos = CameraPosition.Builder()
            .target(LatLng(ui.cameraTarget.lat, ui.cameraTarget.lon))
            .zoom(ui.cameraTarget.zoom)
            .tilt(ui.cameraTarget.tilt)
            .build()
        runCatching { map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 550) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Hardware-Accelerated 100% Offline MapLibre Native Surface (TextureView mode for Compose)
        if (mapView != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    mapView.getMapAsync { mlMap ->
                        mapRef = mlMap
                        mlMap.uiSettings.isAttributionEnabled = false
                        mlMap.uiSettings.isLogoEnabled = false
                        mlMap.uiSettings.isCompassEnabled = true
                        mlMap.uiSettings.isTiltGesturesEnabled = true

                        val initPos = CameraPosition.Builder()
                            .target(LatLng(ui.cameraTarget.lat, ui.cameraTarget.lon))
                            .zoom(ui.cameraTarget.zoom)
                            .tilt(ui.cameraTarget.tilt)
                            .build()
                        mlMap.cameraPosition = initPos
                        if (ui.styleJson.isNotBlank()) {
                            runCatching { mlMap.setStyle(Style.Builder().fromJson(ui.styleJson)) }
                        }

                        mlMap.addOnCameraIdleListener {
                            val t = mlMap.cameraPosition.target
                            if (t != null) viewModel.updateMapCenter(t.latitude, t.longitude)
                        }

                        mlMap.addOnMapClickListener { latLng ->
                            val pt = mlMap.projection.toScreenLocation(latLng)
                            val hit = mlMap.queryRenderedFeatures(pt, "nepal-feature-points", "nepal-corridor-lines")
                            val fid = hit.firstOrNull()?.getStringProperty("feature_id")
                            if (!fid.isNullOrBlank()) {
                                viewModel.inspectFeatureById(fid)
                                true
                            } else {
                                viewModel.inspectFeature(null)
                                false
                            }
                        }

                        mlMap.addOnMapLongClickListener { latLng ->
                            val c = GeoCoordinate.ofOrNull(latLng.latitude, latLng.longitude)
                            if (c != null) {
                                viewModel.computeOfflineRoute(
                                    originLabel = if (ui.telemetry.hasFix) "Current GNSS" else ui.routeOriginLabel,
                                    originCoord = ui.telemetry.toCoordinateOrNull() ?: ui.routeOriginCoord,
                                    destLabel = String.format("Tapped (%.4f°N, %.4f°E)", c.lat, c.lon),
                                    destCoord = c,
                                    switchToRouteTab = false
                                )
                                true
                            } else false
                        }
                    }
                    mapView
                }
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize().background(NepalColors.DeepSlate).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(color = NepalColors.CardSurface, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("MapLibre Render Surface Diagnostic", style = MaterialTheme.typography.titleMedium, color = NepalColors.PrayerGold)
                        Spacer(Modifier.height(6.dp))
                        Text(mapInitFailure ?: "MapLibre initializing...", style = MaterialTheme.typography.bodySmall, color = NepalColors.SnowText)
                    }
                }
            }
        }

        // 2. Top Offline Cartographic Telemetry Bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Surface(
                color = NepalColors.DeepSlate.copy(alpha = 0.90f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (strictOffline) NepalColors.AlpineEmerald else NepalColors.PrayerGold)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (strictOffline) "OFFLINE STRICT • $blockedCount BLK" else "PACK SYNC WINDOW",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (strictOffline) NepalColors.AlpineEmerald else NepalColors.PrayerGold
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "• ${ui.mapStyle.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = NepalColors.KhumbuCyan
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        val elevLabel = (ui.telemetry.fusedAltM ?: ui.telemetry.mslOrthometricAltM)?.let {
                            "MSL ${it.toInt()}m (EGM96)"
                        } ?: String.format("%.4f°N, %.4f°E", ui.mapCenterLat, ui.mapCenterLon)
                        Text(
                            text = "${ui.totalFeatureCount} verified features • ${ui.enabledLayers.size}/10 layers • $elevLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = NepalColors.MutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = NepalColors.ElevatedSurface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable { showTemporalDrawer = !showTemporalDrawer }
                    ) {
                        Text(
                            text = "4D: ${ui.primaryEpoch.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = NepalColors.PrayerGold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            if (ui.isOffRouteAlarm && ui.offRouteDeviationM != null) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = NepalColors.GlofCrimson.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "OFF-ROUTE ALERT: ${ui.offRouteDeviationM.toInt()}m from planned path — verify terrain!",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }

            // Compact 4D Temporal Switcher & Dual-Epoch Overlay Card
            if (showTemporalDrawer) {
                Spacer(Modifier.height(6.dp))
                Temporal4DCard(ui = ui, viewModel = viewModel, onClose = { showTemporalDrawer = false })
            }

            // Compact Style Picker Card
            if (showStylePicker) {
                Spacer(Modifier.height(6.dp))
                StylePickerCard(ui = ui, viewModel = viewModel, onClose = { showStylePicker = false })
            }
        }

        // 3. Right Floating Outdoor Control Rail
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End
        ) {
            MapRailButton(
                label = "L01-10",
                active = showLayerDrawer,
                onClick = {
                    showLayerDrawer = !showLayerDrawer
                    showStylePicker = false
                }
            )
            MapRailButton(
                label = "4D",
                active = showTemporalDrawer || ui.compareEpoch != null,
                onClick = {
                    showTemporalDrawer = !showTemporalDrawer
                    showStylePicker = false
                }
            )
            MapRailButton(
                label = "STYLE",
                active = showStylePicker,
                onClick = {
                    showStylePicker = !showStylePicker
                    showTemporalDrawer = false
                }
            )
            MapRailButton(
                label = if (ui.is3dPitch) "3D ON" else "2D/3D",
                active = ui.is3dPitch,
                onClick = { viewModel.toggle3dPitch() }
            )
            MapRailButton(
                label = "NEPAL",
                active = false,
                onClick = { viewModel.centerOnNepal() }
            )
            MapRailButton(
                label = "GPS",
                active = ui.telemetry.hasFix,
                onClick = { viewModel.centerOnGnssOrGandaki() }
            )
        }

        // 4. Bottom Legend Strip (when no sheet open)
        if (ui.selectedFeature == null && !showLayerDrawer) {
            Surface(
                color = NepalColors.DeepSlate.copy(alpha = 0.88f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 10.dp, vertical = 10.dp)
                    .border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(12.dp))
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDot("#10B981", "Trek/Helipad")
                    LegendDot("#D97706", "Heritage/Corridor")
                    LegendDot("#EF4444", "GLOF/Seismic")
                    LegendDot("#F97316", "Future Pride")
                    LegendDot("#A78BFA", "Passes")
                    LegendDot("#38BDF8", "Admin")
                    Text("Tap marker to inspect • Long-press to route", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                }
            }
        }

        // 5. 10-Layer Toggle Manager Drawer
        if (showLayerDrawer) {
            LayerDrawerOverlay(
                ui = ui,
                viewModel = viewModel,
                onDismiss = { showLayerDrawer = false }
            )
        }

        // 6. Structured Entity Inspector Sheet
        ui.selectedFeature?.let { feature ->
            EntityInspectorSheet(
                feature = feature,
                onDismiss = { viewModel.inspectFeature(null) },
                onRouteHere = { viewModel.routeToFeature(feature) },
                onLogAudit = {
                    viewModel.saveFieldAudit(
                        title = "Field Audit: ${feature.name}",
                        category = feature.category,
                        layerCode = feature.layerCode,
                        temporalEpoch = "WHAT_IS",
                        verificationStatus = "FIELD_VERIFIED",
                        notes = "Verified feature ${feature.featureId} on offline map.",
                        photoPath = null,
                        latOverride = feature.lat,
                        lonOverride = feature.lon
                    )
                    viewModel.inspectFeature(null)
                }
            )
        }
    }
}

@Composable
private fun MapRailButton(label: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) NepalColors.KhumbuCyan else NepalColors.DeepSlate.copy(alpha = 0.90f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .border(1.dp, if (active) NepalColors.KhumbuCyan else NepalColors.BorderSlate, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (active) Color(0xFF062033) else NepalColors.SnowText,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun LegendDot(hex: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(parseHexColor(hex)))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = NepalColors.SnowText)
    }
}

@Composable
private fun Temporal4DCard(ui: MainUiState, viewModel: MainViewModel, onClose: () -> Unit) {
    Surface(
        color = NepalColors.CardSurface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, NepalColors.PrayerGold.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("4D Temporal Engine (What Was / Is / To Be)", style = MaterialTheme.typography.titleSmall, color = NepalColors.PrayerGold)
                TextButton(onClick = onClose) { Text("Done") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TemporalEpoch.entries.forEach { ep ->
                    val sel = ui.primaryEpoch == ep
                    Surface(
                        color = if (sel) NepalColors.PrayerGold else NepalColors.ElevatedSurface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).clickable { viewModel.selectTemporalEpoch(ep) }
                    ) {
                        Text(
                            text = ep.label,
                            color = if (sel) Color(0xFF231400) else NepalColors.SnowText,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Dual-Epoch Comparison Overlay:", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val options: List<Pair<String, TemporalEpoch?>> = listOf(
                    "Off" to null,
                    "+What Was" to TemporalEpoch.WHAT_WAS,
                    "+What Is" to TemporalEpoch.WHAT_IS,
                    "+To Be" to TemporalEpoch.WHAT_IS_TO_BE
                )
                options.forEach { (lbl, ep) ->
                    val sel = ui.compareEpoch == ep
                    Surface(
                        color = if (sel) NepalColors.KhumbuCyan else NepalColors.ElevatedSurface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).clickable { viewModel.selectCompareEpoch(ep) }
                    ) {
                        Text(
                            text = lbl,
                            color = if (sel) Color(0xFF062033) else NepalColors.SnowText,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                            maxLines = 1
                        )
                    }
                }
            }
            if (ui.compareEpoch != null) {
                Spacer(Modifier.height(6.dp))
                Text("Overlay Opacity: ${(ui.compareOpacity * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = NepalColors.SnowText)
                Slider(
                    value = ui.compareOpacity,
                    onValueChange = { viewModel.updateCompareOpacity(it) },
                    valueRange = 0.15f..1.0f,
                    colors = SliderDefaults.colors(thumbColor = NepalColors.KhumbuCyan, activeTrackColor = NepalColors.KhumbuCyan)
                )
            }
        }
    }
}

@Composable
private fun StylePickerCard(ui: MainUiState, viewModel: MainViewModel, onClose: () -> Unit) {
    Surface(
        color = NepalColors.CardSurface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, NepalColors.KhumbuCyan.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Cartographic Styles & Terrain", style = MaterialTheme.typography.titleSmall, color = NepalColors.KhumbuCyan)
                TextButton(onClick = onClose) { Text("Close") }
            }
            CartoMapStyle.entries.forEach { st ->
                val sel = ui.mapStyle == st
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) NepalColors.ElevatedSurface else Color.Transparent)
                        .clickable { viewModel.selectMapStyle(st) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(if (sel) NepalColors.AlpineEmerald else NepalColors.BorderSlate))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(st.label, style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText)
                        Text(st.description, style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                    }
                }
            }
            HorizontalDivider(color = NepalColors.BorderSlate, modifier = Modifier.padding(vertical = 6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Contours (10m/20m/50m)", style = MaterialTheme.typography.bodySmall)
                Switch(checked = ui.showContours, onCheckedChange = { viewModel.toggleTerrainOption(contours = it) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("DEM Hillshade Relief", style = MaterialTheme.typography.bodySmall)
                Switch(checked = ui.showHillshade, onCheckedChange = { viewModel.toggleTerrainOption(hillshade = it) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Slope Hazard (>30° / >45°)", style = MaterialTheme.typography.bodySmall)
                Switch(checked = ui.showSlopeHazard, onCheckedChange = { viewModel.toggleTerrainOption(slopeHazard = it) })
            }
        }
    }
}

@Composable
private fun LayerDrawerOverlay(ui: MainUiState, viewModel: MainViewModel, onDismiss: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClick = onDismiss)
    ) {
        Surface(
            color = NepalColors.CardSurface,
            shape = RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(0.84f)
                .clickable(enabled = false) {}
        ) {
            Column(modifier = Modifier.padding(14.dp).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("10-Layer GIS Manager", style = MaterialTheme.typography.titleMedium, color = NepalColors.SnowText)
                        Text("Independent L01–L10 domain toggles", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { viewModel.setAllLayers(true) }, modifier = Modifier.weight(1f)) { Text("All On") }
                    OutlinedButton(onClick = { viewModel.setAllLayers(false) }, modifier = Modifier.weight(1f)) { Text("All Off") }
                }
                Spacer(Modifier.height(8.dp))
                GisLayerDomain.entries.forEach { domain ->
                    val checked = domain.code in ui.enabledLayers
                    val cnt = ui.layerCounts[domain.code] ?: 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { viewModel.toggleLayer(domain.code) }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { viewModel.toggleLayer(domain.code) },
                            colors = CheckboxDefaults.colors(checkedColor = parseHexColor(domain.colorHex))
                        )
                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(parseHexColor(domain.colorHex)))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${domain.code} • ${domain.title}", style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText)
                            Text(domain.titleNe, style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                        }
                        Surface(color = NepalColors.ElevatedSurface, shape = RoundedCornerShape(6.dp)) {
                            Text("$cnt", style = MaterialTheme.typography.labelSmall, color = NepalColors.KhumbuCyan, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntityInspectorSheet(
    feature: NepalFeature,
    onDismiss: () -> Unit,
    onRouteHere: () -> Unit,
    onLogAudit: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(onClick = onDismiss)
    ) {
        Surface(
            color = NepalColors.CardSurface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .clickable(enabled = false) {}
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(feature.name, style = MaterialTheme.typography.titleMedium, color = NepalColors.SnowText)
                        if (feature.nameNe != "UNKNOWN") {
                            Text(feature.nameNe, style = MaterialTheme.typography.bodySmall, color = NepalColors.KhumbuCyan)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BadgePill(feature.layerCode, parseHexColor(GisLayerDomain.fromCode(feature.layerCode).colorHex))
                            BadgePill(feature.verificationStatus.badgeLabel, parseHexColor(feature.verificationStatus.colorHex))
                            BadgePill("${(feature.confidenceScore * 100).toInt()}% conf", NepalColors.ElevatedSurface, NepalColors.SnowText)
                        }
                    }
                    TextButton(onClick = onDismiss) { Text("✕") }
                }

                Spacer(Modifier.height(10.dp))
                Surface(color = NepalColors.ElevatedSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("WGS84 COORDINATES", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                            Text(String.format("%.5f°N, %.5f°E", feature.lat, feature.lon), style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("MSL ELEVATION", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                            Text(feature.elevationM?.let { "${it.toInt()} m" } ?: "UNKNOWN", style = MaterialTheme.typography.labelMedium, color = NepalColors.PrayerGold)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                InspectorEpochRow("WHAT WAS", feature.whatWas, Color(0xFFD97706))
                InspectorEpochRow("WHAT IS", feature.whatIs, NepalColors.AlpineEmerald)
                InspectorEpochRow("WHAT IS TO BE", feature.whatIsToBe, NepalColors.FutureOrange)

                if (feature.infraGaps != "UNKNOWN") {
                    Spacer(Modifier.height(6.dp))
                    Surface(color = NepalColors.GlofCrimson.copy(alpha = 0.16f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp)) {
                            Text("LEGACY MAP ERRORS / INFRASTRUCTURE GAPS", style = MaterialTheme.typography.labelSmall, color = NepalColors.GlofCrimson)
                            Text(feature.infraGaps, style = MaterialTheme.typography.bodySmall, color = NepalColors.SnowText)
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text("Helipad / Telecom: ${feature.helipadTelecom}", style = MaterialTheme.typography.bodySmall, color = NepalColors.KhumbuCyan)
                Text("Zone: ${feature.physiographicZone} • Province: ${feature.province}", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                Text("Provenance: ${feature.source} • ID: ${feature.featureId} • Verified: ${feature.lastVerifiedUtc}", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)

                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onRouteHere,
                        colors = ButtonDefaults.buttonColors(containerColor = NepalColors.AlpineEmerald),
                        modifier = Modifier.weight(1f)
                    ) { Text("Route Offline", color = Color(0xFF04261B), fontWeight = FontWeight.Bold) }
                    OutlinedButton(onClick = onLogAudit, modifier = Modifier.weight(1f)) {
                        Text("Field Audit")
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgePill(text: String, bg: Color, fg: Color = Color(0xFF061523)) {
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(text = text, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun InspectorEpochRow(label: String, value: String, accent: Color) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.Bold)
        Text(value, style = MaterialTheme.typography.bodySmall, color = if (value == "UNKNOWN") NepalColors.MutedText else NepalColors.SnowText)
    }
}
