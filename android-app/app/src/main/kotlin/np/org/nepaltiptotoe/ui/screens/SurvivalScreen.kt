package np.org.nepaltiptotoe.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import np.org.nepaltiptotoe.data.model.TrackSessionRecord
import np.org.nepaltiptotoe.geo.BarometricWeatherTrend
import np.org.nepaltiptotoe.ui.MainUiState
import np.org.nepaltiptotoe.ui.MainViewModel
import np.org.nepaltiptotoe.ui.theme.NepalColors

@Composable
fun SurvivalScreen(
    ui: MainUiState,
    sessions: List<TrackSessionRecord>,
    viewModel: MainViewModel,
    onCopySos: (String) -> Unit,
    onSendSosSms: (String) -> Unit
) {
    val context = LocalContext.current
    val tel = ui.telemetry
    val activeSession = sessions.firstOrNull { it.active }

    LaunchedEffect(Unit) {
        viewModel.startGnssSensors()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NepalColors.DeepSlate)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Mountain GNSS, EGM96 Altimeter & Rescue", style = MaterialTheme.typography.titleMedium, color = NepalColors.SnowText)
        Text("Zero Google Play Services • Native multi-constellation GNSS + NGA EGM96 geoid correction", style = MaterialTheme.typography.labelSmall, color = NepalColors.AlpineEmerald)

        // 1. Geoid-Corrected MSL Altimeter & Barometer Card
        Surface(
            color = NepalColors.CardSurface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(14.dp))
        ) {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("ORTHOMETRIC MSL ALTIMETER", style = MaterialTheme.typography.labelMedium, color = NepalColors.PrayerGold)
                    Text(tel.pollingMode, style = MaterialTheme.typography.labelSmall, color = NepalColors.KhumbuCyan)
                }
                Spacer(Modifier.height(6.dp))
                val mslDisplay = (tel.fusedAltM ?: tel.mslOrthometricAltM)?.let { String.format("%.1f m MSL", it) } ?: "Awaiting GNSS Fix"
                Text(mslDisplay, style = MaterialTheme.typography.titleLarge, color = NepalColors.SnowText)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TelemetryMini("WGS84 ELLIPSOIDAL", tel.ellipsoidalAltM?.let { String.format("%.1f m", it) } ?: "UNKNOWN")
                    TelemetryMini("EGM96 GEOID N", tel.egm96UndulationM?.let { String.format("%+.2f m", it) } ?: "UNKNOWN")
                    TelemetryMini("H-ACC / HDOP", tel.horizontalAccuracyM?.let { "±${it.toInt()}m" } ?: "UNKNOWN")
                }
                Spacer(Modifier.height(6.dp))
                val posLine = if (tel.lat != null && tel.lon != null) {
                    String.format("WGS84: %.6f°N, %.6f°E • Speed: %.1f m/s • Batt: %d%%", tel.lat, tel.lon, tel.speedMps, tel.batteryPercent)
                } else {
                    "WGS84: Waiting for open-sky satellite lock • Batt: ${tel.batteryPercent}%"
                }
                Text(posLine, style = MaterialTheme.typography.bodySmall, color = NepalColors.MutedText)

                Spacer(Modifier.height(8.dp))
                val stormColor = when (tel.weatherTrend) {
                    BarometricWeatherTrend.RAPID_DROP_STORM_RISK -> NepalColors.GlofCrimson
                    BarometricWeatherTrend.FALLING_CAUTION -> NepalColors.PrayerGold
                    BarometricWeatherTrend.RISING_CLEARING -> NepalColors.AlpineEmerald
                    BarometricWeatherTrend.STABLE -> NepalColors.KhumbuCyan
                }
                Surface(color = stormColor.copy(alpha = 0.16f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(9.dp)) {
                        Text(
                            text = if (tel.hasBarometer) {
                                "Barometer: ${tel.pressureHpa?.let { String.format("%.1f hPa", it) } ?: "Reading..."} • Trend: ${tel.weatherTrend.name.replace('_', ' ')} (${String.format("%+.1f hPa/3h", tel.pressureRatePer3Hr)})"
                            } else {
                                "Barometer sensor not present on device — using pure EGM96-corrected GNSS MSL"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = stormColor
                        )
                    }
                }
            }
        }

        // 2. Multi-Constellation GNSS Satellite Dashboard
        Surface(
            color = NepalColors.CardSurface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(14.dp))
        ) {
            Column(Modifier.padding(12.dp)) {
                val c = tel.constellations
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("MULTI-CONSTELLATION GNSS", style = MaterialTheme.typography.labelMedium, color = NepalColors.KhumbuCyan)
                    Text("${c.totalUsed} used / ${c.totalVisible} in view", style = MaterialTheme.typography.labelSmall, color = NepalColors.AlpineEmerald)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TelemetryMini("GPS (US)", "${c.gpsUsed}/${c.gpsVisible}")
                    TelemetryMini("GLONASS", "${c.glonassUsed}/${c.glonassVisible}")
                    TelemetryMini("GALILEO", "${c.galileoUsed}/${c.galileoVisible}")
                    TelemetryMini("BEIDOU", "${c.beidouUsed}/${c.beidouVisible}")
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    String.format("Mean C/N0 Signal: %.1f dB-Hz • Last Fix UTC: %s", c.meanCn0DbHz, tel.lastFixUtc),
                    style = MaterialTheme.typography.labelSmall,
                    color = NepalColors.MutedText
                )
            }
        }

        // 3. Foreground Live GPX / GeoJSON Track Recorder
        Surface(
            color = NepalColors.CardSurface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(14.dp))
        ) {
            Column(Modifier.padding(12.dp)) {
                Text("LIVE OFFLINE TRACK RECORDER (FOREGROUND SERVICE)", style = MaterialTheme.typography.labelMedium, color = NepalColors.AlpineEmerald)
                Text("Survives screen-off & Android process death • Atomic SQLite WAL logging", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                Spacer(Modifier.height(8.dp))
                if (activeSession != null) {
                    Text(
                        "ACTIVE: ${activeSession.name} • ${activeSession.pointCount} pts • ${String.format("%.2f km", activeSession.distanceMeters / 1000.0)} • +${activeSession.ascentMeters.toInt()}m",
                        style = MaterialTheme.typography.bodySmall,
                        color = NepalColors.PrayerGold
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = { viewModel.stopTrackRecording(context) },
                        colors = ButtonDefaults.buttonColors(containerColor = NepalColors.GlofCrimson),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Stop & Save Track Session", color = Color.White, fontWeight = FontWeight.Bold) }
                } else {
                    Button(
                        onClick = { viewModel.startTrackRecording(context, "Nepal Expedition Track") },
                        colors = ButtonDefaults.buttonColors(containerColor = NepalColors.AlpineEmerald),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Start Offline GPX Track Recording", color = Color(0xFF04261B), fontWeight = FontWeight.Bold) }
                }

                if (sessions.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    sessions.take(3).forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText)
                                Text("${s.pointCount} pts • ${String.format("%.2f km", s.distanceMeters / 1000.0)} • +${s.ascentMeters.toInt()}m", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(onClick = { viewModel.exportTrackSession(s.id, "GPX") }) { Text("GPX") }
                                OutlinedButton(onClick = { viewModel.exportTrackSession(s.id, "GEOJSON") }) { Text("JSON") }
                            }
                        }
                    }
                }
            }
        }

        // 4. Emergency & Mountain Rescue Mode + Offline SOS Payload
        Surface(
            color = NepalColors.GlofCrimson.copy(alpha = 0.14f),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, NepalColors.GlofCrimson.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
        ) {
            Column(Modifier.padding(12.dp)) {
                Text("EMERGENCY & MOUNTAIN RESCUE SOS", style = MaterialTheme.typography.titleSmall, color = NepalColors.GlofCrimson)
                Spacer(Modifier.height(4.dp))
                val sos = tel.formatOfflineSosPayload()
                Surface(color = NepalColors.DeepSlate, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(sos, style = MaterialTheme.typography.bodySmall, color = NepalColors.SnowText, modifier = Modifier.padding(10.dp))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onCopySos(sos) },
                        colors = ButtonDefaults.buttonColors(containerColor = NepalColors.GlofCrimson),
                        modifier = Modifier.weight(1f)
                    ) { Text("Copy SOS Payload", color = Color.White, fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = { onSendSosSms(sos) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Open SMS Draft") }
                }

                Spacer(Modifier.height(10.dp))
                Text("Nearest Verified Helipads & STOL Airports (R-Tree Offline Lookup):", style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText)
                ui.nearestHelipads.take(4).forEach { h ->
                    val km = h.distanceMetersFromUser?.let { String.format("%.1f km", it / 1000.0) } ?: "—"
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.flyToFeature(h) }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(h.name, style = MaterialTheme.typography.bodySmall, color = NepalColors.SnowText)
                            Text("${String.format("%.4f°N, %.4f°E", h.lat, h.lon)} • ${h.elevationM?.let { "${it.toInt()}m" } ?: "Elev UNKNOWN"}", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                        }
                        Text(km, style = MaterialTheme.typography.labelMedium, color = NepalColors.AlpineEmerald)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text("Nearest Active GLOF / Seismic Hazards:", style = MaterialTheme.typography.labelMedium, color = NepalColors.PrayerGold)
                ui.nearestHazards.take(3).forEach { hz ->
                    val km = hz.distanceMetersFromUser?.let { String.format("%.1f km", it / 1000.0) } ?: "—"
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.flyToFeature(hz) }
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(hz.name, style = MaterialTheme.typography.labelSmall, color = NepalColors.SnowText, modifier = Modifier.weight(1f))
                        Text(km, style = MaterialTheme.typography.labelSmall, color = NepalColors.GlofCrimson)
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryMini(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
        Text(value, style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText, fontWeight = FontWeight.Bold)
    }
}
