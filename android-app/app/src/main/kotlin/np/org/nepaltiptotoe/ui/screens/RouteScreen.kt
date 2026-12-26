package np.org.nepaltiptotoe.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import np.org.nepaltiptotoe.geo.ElevationProfileSample
import np.org.nepaltiptotoe.geo.GeoCoordinate
import np.org.nepaltiptotoe.geo.RoutingProfile
import np.org.nepaltiptotoe.ui.MainUiState
import np.org.nepaltiptotoe.ui.MainViewModel
import np.org.nepaltiptotoe.ui.theme.NepalColors

private data class RoutePreset(
    val title: String,
    val fromLabel: String,
    val fromCoord: GeoCoordinate,
    val toLabel: String,
    val toCoord: GeoCoordinate
)

@Composable
fun RouteScreen(ui: MainUiState, viewModel: MainViewModel) {
    val presets = listOf(
        RoutePreset(
            "Gandaki Full (105m→4660m)",
            "Bhairahawa / Sunauli Gateway", GeoCoordinate(27.5065, 83.4500, 105.0),
            "Korala Border Pass", GeoCoordinate(29.3275, 83.9917, 4660.0)
        ),
        RoutePreset(
            "Pokhara → Lo Manthang",
            "Pokhara Hub", GeoCoordinate(28.2096, 83.9856, 822.0),
            "Lo Manthang (Walled City)", GeoCoordinate(29.1833, 83.9583, 3840.0)
        ),
        RoutePreset(
            "Jomsom → Korala Pass",
            "Jomsom (Mustang HQ)", GeoCoordinate(28.7807, 83.7230, 2743.0),
            "Korala Border Pass", GeoCoordinate(29.3275, 83.9917, 4660.0)
        ),
        RoutePreset(
            "Beni → Kagbeni Gorge",
            "Beni (Myagdi Confluence)", GeoCoordinate(28.3450, 83.5653, 830.0),
            "Kagbeni (Upper Mustang Gate)", GeoCoordinate(28.8364, 83.7836, 2804.0)
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NepalColors.DeepSlate)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
    ) {
        Text("Offline Elevation-Aware Router", style = MaterialTheme.typography.titleMedium, color = NepalColors.SnowText)
        Text(
            ui.activeRoute?.engineName ?: "Offline Corridor & Terrain Engine",
            style = MaterialTheme.typography.labelSmall,
            color = NepalColors.AlpineEmerald
        )
        Spacer(Modifier.height(8.dp))

        // 3 Elevation-Aware Profiles
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoutingProfile.entries.forEach { prof ->
                val sel = ui.routeProfile == prof
                Surface(
                    color = if (sel) NepalColors.AlpineEmerald else NepalColors.CardSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .border(1.dp, if (sel) NepalColors.AlpineEmerald else NepalColors.BorderSlate, RoundedCornerShape(10.dp))
                        .clickable { viewModel.setRoutingProfile(prof) }
                ) {
                    Text(
                        text = when (prof) {
                            RoutingProfile.TREK_FOOT -> "Trek Foot"
                            RoutingProfile.OFFROAD_4X4 -> "4x4 Jeep"
                            RoutingProfile.HIGHWAY_VEHICLE -> "Highway"
                        },
                        color = if (sel) Color(0xFF04261B) else NepalColors.SnowText,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 6.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Verified Corridor Presets (100% Offline):", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { p ->
                Surface(
                    color = NepalColors.ElevatedSurface,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.clickable {
                        viewModel.computeOfflineRoute(p.fromLabel, p.fromCoord, p.toLabel, p.toCoord, ui.routeProfile, false)
                    }
                ) {
                    Text(p.title, style = MaterialTheme.typography.labelSmall, color = NepalColors.KhumbuCyan, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                }
            }
        }

        ui.activeRoute?.let { route ->
            Spacer(Modifier.height(10.dp))
            Surface(
                color = NepalColors.CardSurface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(14.dp))
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("${route.originLabel} → ${route.destinationLabel}", style = MaterialTheme.typography.titleSmall, color = NepalColors.SnowText)
                    Spacer(Modifier.height(8.dp))

                    val sum = route.summary
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricBlock("DISTANCE", String.format("%.1f km", sum.totalDistanceM / 1000.0), NepalColors.KhumbuCyan)
                        MetricBlock("ASCENT", "+${sum.totalAscentM.toInt()} m", NepalColors.AlpineEmerald)
                        MetricBlock("DESCENT", "-${sum.totalDescentM.toInt()} m", NepalColors.FutureOrange)
                        MetricBlock("MAX ALT", sum.maxElevationM?.let { "${it.toInt()} m" } ?: "UNKNOWN", NepalColors.PrayerGold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val toblerH = sum.estimatedDurationMinutes / 60.0
                        val naismithH = sum.naismithDurationMinutes / 60.0
                        MetricBlock("EST. DURATION", formatHours(toblerH), NepalColors.SnowText)
                        MetricBlock("NAISMITH TREK", formatHours(naismithH), NepalColors.MutedText)
                        MetricBlock("MAX SLOPE", String.format("%.1f%%", sum.maxSlopePercent), NepalColors.GlofCrimson)
                    }

                    Spacer(Modifier.height(10.dp))
                    Text("Elevation Profile (Distance vs MSL Altitude)", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                    Spacer(Modifier.height(4.dp))
                    ElevationProfileChart(samples = sum.samples, modifier = Modifier.fillMaxWidth().height(155.dp))

                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Off-Route Deviation Alert (>120m)", style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText)
                            Text(
                                ui.offRouteDeviationM?.let { "Current deviation: ${it.toInt()}m" } ?: "Triggers haptic/visual alert when off planned path",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (ui.isOffRouteAlarm) NepalColors.GlofCrimson else NepalColors.MutedText
                            )
                        }
                        Switch(checked = ui.offRouteAlertEnabled, onCheckedChange = { viewModel.toggleOffRouteAlert(it) })
                    }

                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { viewModel.showActiveRouteOnMap() },
                        colors = ButtonDefaults.buttonColors(containerColor = NepalColors.KhumbuCyan),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Inspect Route on Offline Map", color = Color(0xFF062033), fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("Turn-by-Turn Off-Grid Corridor Instructions (${route.instructions.size} legs)", style = MaterialTheme.typography.titleSmall, color = NepalColors.SnowText)
            Spacer(Modifier.height(6.dp))
            route.instructions.forEach { step ->
                Surface(
                    color = NepalColors.CardSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(10.dp))
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${step.stepIndex}. ${step.title}", style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText, modifier = Modifier.weight(1f))
                            Text(String.format("%.1f km", step.distanceMeters / 1000.0), style = MaterialTheme.typography.labelMedium, color = NepalColors.KhumbuCyan)
                        }
                        Text(step.detail, style = MaterialTheme.typography.bodySmall, color = NepalColors.MutedText)
                        step.hazardWarning?.let { warn ->
                            Spacer(Modifier.height(4.dp))
                            Text("Hazard Note: $warn", style = MaterialTheme.typography.labelSmall, color = NepalColors.PrayerGold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricBlock(label: String, value: String, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
        Text(value, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ElevationProfileChart(samples: List<ElevationProfileSample>, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(NepalColors.ElevatedSurface, RoundedCornerShape(10.dp))
            .border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(10.dp))
            .padding(10.dp)
    ) {
        if (samples.size < 2) {
            Text("Insufficient elevation samples", style = MaterialTheme.typography.bodySmall, color = NepalColors.MutedText, modifier = Modifier.align(Alignment.Center))
            return
        }
        val minE = samples.minOf { it.elevationM }
        val maxE = samples.maxOf { it.elevationM }
        val spanE = (maxE - minE).coerceAtLeast(100.0)
        val totalD = samples.last().cumulativeDistanceM.coerceAtLeast(1.0)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Horizontal reference gridlines
            for (i in 0..3) {
                val y = h * (i / 3f)
                drawLine(Color(0xFF2B3E59), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }

            val linePath = Path()
            val fillPath = Path()
            samples.forEachIndexed { idx, s ->
                val x = ((s.cumulativeDistanceM / totalD) * w).toFloat()
                val y = (h - ((s.elevationM - minE) / spanE) * (h * 0.86f) - h * 0.06f).toFloat()
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                if (idx == samples.lastIndex) {
                    fillPath.lineTo(x, h)
                    fillPath.close()
                }
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(listOf(NepalColors.AlpineEmerald.copy(alpha = 0.45f), Color.Transparent))
            )
            drawPath(path = linePath, color = NepalColors.AlpineEmerald, style = Stroke(width = 3.5f))

            samples.forEach { s ->
                val x = ((s.cumulativeDistanceM / totalD) * w).toFloat()
                val y = (h - ((s.elevationM - minE) / spanE) * (h * 0.86f) - h * 0.06f).toFloat()
                drawCircle(NepalColors.PrayerGold, radius = 4.5f, center = Offset(x, y))
            }
        }
        Text("${maxE.toInt()}m", style = MaterialTheme.typography.labelSmall, color = NepalColors.PrayerGold, modifier = Modifier.align(Alignment.TopStart))
        Text("${minE.toInt()}m", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText, modifier = Modifier.align(Alignment.BottomStart))
        Text(String.format("%.1f km", totalD / 1000.0), style = MaterialTheme.typography.labelSmall, color = NepalColors.KhumbuCyan, modifier = Modifier.align(Alignment.BottomEnd))
    }
}

private fun formatHours(hours: Double): String {
    val totalMin = (hours * 60.0).toInt()
    val h = totalMin / 60
    val m = totalMin % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}
