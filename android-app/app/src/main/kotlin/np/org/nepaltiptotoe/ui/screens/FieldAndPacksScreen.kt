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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import np.org.nepaltiptotoe.data.model.FieldAuditRecord
import np.org.nepaltiptotoe.data.model.OfflinePackRecord
import np.org.nepaltiptotoe.ui.MainUiState
import np.org.nepaltiptotoe.ui.MainViewModel
import np.org.nepaltiptotoe.ui.theme.NepalColors

@Composable
fun FieldAndPacksScreen(
    ui: MainUiState,
    audits: List<FieldAuditRecord>,
    packs: List<OfflinePackRecord>,
    strictOffline: Boolean,
    blockedCount: Int,
    lastBlockedHost: String?,
    pendingPhotoPath: String?,
    viewModel: MainViewModel,
    onPickPackFile: () -> Unit,
    onPickAuditPhoto: () -> Unit,
    onClearPendingPhoto: () -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) } // 0 = Field Audit, 1 = Offline Packs

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NepalColors.DeepSlate)
            .padding(12.dp)
    ) {
        // Sub-tab switcher
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Field Ground-Truthing (${audits.size})", "Offline Packs & SHA-256 (${packs.size})").forEachIndexed { idx, lbl ->
                val sel = subTab == idx
                Surface(
                    color = if (sel) NepalColors.KhumbuCyan else NepalColors.CardSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .border(1.dp, if (sel) NepalColors.KhumbuCyan else NepalColors.BorderSlate, RoundedCornerShape(10.dp))
                        .clickable { subTab = idx }
                ) {
                    Text(
                        text = lbl,
                        color = if (sel) Color(0xFF062033) else NepalColors.SnowText,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        if (subTab == 0) {
            FieldAuditPane(
                ui = ui,
                audits = audits,
                pendingPhotoPath = pendingPhotoPath,
                viewModel = viewModel,
                onPickAuditPhoto = onPickAuditPhoto,
                onClearPendingPhoto = onClearPendingPhoto
            )
        } else {
            OfflinePacksPane(
                ui = ui,
                packs = packs,
                strictOffline = strictOffline,
                blockedCount = blockedCount,
                lastBlockedHost = lastBlockedHost,
                viewModel = viewModel,
                onPickPackFile = onPickPackFile
            )
        }
    }
}

@Composable
private fun FieldAuditPane(
    ui: MainUiState,
    audits: List<FieldAuditRecord>,
    pendingPhotoPath: String?,
    viewModel: MainViewModel,
    onPickAuditPhoto: () -> Unit,
    onClearPendingPhoto: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("WASHED_OUT_BRIDGE") }
    var selectedLayer by remember { mutableStateOf("L07") }
    var selectedEpoch by remember { mutableStateOf("WHAT_IS") }

    val cats = listOf(
        Triple("WASHED_OUT_BRIDGE", "Bridge / Landslide", "L07"),
        Triple("FORGOTTEN_TRAIL", "Forgotten Trail", "L06"),
        Triple("WATER_SOURCE", "Spring / Water", "L03"),
        Triple("HELIPAD_LZ", "Helipad / LZ", "L05"),
        Triple("TELECOM_DEADZONE", "Telecom Deadzone", "L08")
    )

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            color = NepalColors.CardSurface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(14.dp))
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Log Ground-Truthed Observation (Offline SQLite)", style = MaterialTheme.typography.titleSmall, color = NepalColors.SnowText)
                val lat = ui.telemetry.lat ?: ui.mapCenterLat
                val lon = ui.telemetry.lon ?: ui.mapCenterLon
                val msl = (ui.telemetry.fusedAltM ?: ui.telemetry.mslOrthometricAltM)?.let { "${it.toInt()}m MSL" } ?: "MSL UNKNOWN"
                Text(
                    "Anchor: ${String.format("%.5f°N, %.5f°E", lat, lon)} • $msl (${if (ui.telemetry.hasFix) "Live GNSS" else "Map Center"})",
                    style = MaterialTheme.typography.labelSmall,
                    color = NepalColors.PrayerGold
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Observation Title (e.g. Rupse Gorge Landslide)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Legacy map discrepancy / trail condition notes") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    cats.take(3).forEach { (code, lbl, lyr) ->
                        val sel = selectedCategory == code
                        Surface(
                            color = if (sel) NepalColors.PrayerGold else NepalColors.ElevatedSurface,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f).clickable { selectedCategory = code; selectedLayer = lyr }
                        ) {
                            Text(lbl, color = if (sel) Color(0xFF231400) else NepalColors.SnowText, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(7.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    cats.drop(3).forEach { (code, lbl, lyr) ->
                        val sel = selectedCategory == code
                        Surface(
                            color = if (sel) NepalColors.PrayerGold else NepalColors.ElevatedSurface,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f).clickable { selectedCategory = code; selectedLayer = lyr }
                        ) {
                            Text(lbl, color = if (sel) Color(0xFF231400) else NepalColors.SnowText, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(7.dp))
                        }
                    }
                    Surface(
                        color = NepalColors.ElevatedSurface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).clickable {
                            selectedEpoch = when (selectedEpoch) {
                                "WHAT_WAS" -> "WHAT_IS"
                                "WHAT_IS" -> "WHAT_IS_TO_BE"
                                else -> "WHAT_WAS"
                            }
                        }
                    ) {
                        Text("Epoch: $selectedEpoch", color = NepalColors.KhumbuCyan, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(7.dp))
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickAuditPhoto, modifier = Modifier.weight(1f)) {
                        Text(if (pendingPhotoPath != null) "Photo Attached ✓" else "Attach Geotagged Photo")
                    }
                    Button(
                        onClick = {
                            viewModel.saveFieldAudit(
                                title = title,
                                category = selectedCategory,
                                layerCode = selectedLayer,
                                temporalEpoch = selectedEpoch,
                                verificationStatus = "FIELD_VERIFIED",
                                notes = notes,
                                photoPath = pendingPhotoPath
                            )
                            title = ""
                            notes = ""
                            onClearPendingPhoto()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NepalColors.AlpineEmerald),
                        modifier = Modifier.weight(1f)
                    ) { Text("Save Field Audit", color = Color(0xFF04261B), fontWeight = FontWeight.Bold) }
                }
            }
        }

        // Export Bar
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.exportFieldAudits("GEOJSON") },
                colors = ButtonDefaults.buttonColors(containerColor = NepalColors.KhumbuCyan),
                modifier = Modifier.weight(1f)
            ) { Text("Export GeoJSON", color = Color(0xFF062033), fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = { viewModel.exportFieldAudits("KML") },
                modifier = Modifier.weight(1f)
            ) { Text("Export KML 2.2") }
        }

        Text("Saved Field Audits (${audits.size})", style = MaterialTheme.typography.titleSmall, color = NepalColors.SnowText)
        if (audits.isEmpty()) {
            Text("No local field audits logged yet. Tap 'Save Field Audit' above to record verified trail/hazard data.", style = MaterialTheme.typography.bodySmall, color = NepalColors.MutedText)
        } else {
            audits.forEach { a ->
                Surface(
                    color = NepalColors.CardSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(10.dp))
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(a.title, style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText)
                            Text("${a.layerCode} • ${a.temporalEpoch}", style = MaterialTheme.typography.labelSmall, color = NepalColors.PrayerGold)
                        }
                        Text(String.format("%.5f°N, %.5f°E • %s", a.lat, a.lon, a.elevationMslM?.let { "${it.toInt()}m MSL" } ?: "MSL UNKNOWN"), style = MaterialTheme.typography.labelSmall, color = NepalColors.KhumbuCyan)
                        Text(a.notes, style = MaterialTheme.typography.bodySmall, color = NepalColors.MutedText)
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflinePacksPane(
    ui: MainUiState,
    packs: List<OfflinePackRecord>,
    strictOffline: Boolean,
    blockedCount: Int,
    lastBlockedHost: String?,
    viewModel: MainViewModel,
    onPickPackFile: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Strict Offline Mode Security Card
        Surface(
            color = NepalColors.CardSurface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, if (strictOffline) NepalColors.AlpineEmerald else NepalColors.PrayerGold, RoundedCornerShape(14.dp))
        ) {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("OFFLINE_STRICT_MODE Interceptor", style = MaterialTheme.typography.titleSmall, color = if (strictOffline) NepalColors.AlpineEmerald else NepalColors.PrayerGold)
                        Text("Blocks 100% of external network traffic; permits only local 127.0.0.1 tile loopback.", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                    }
                    Switch(checked = strictOffline, onCheckedChange = { viewModel.setStrictOfflineMode(it) })
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Blocked external requests: $blockedCount${lastBlockedHost?.let { " (last: $it)" } ?: ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NepalColors.KhumbuCyan
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { viewModel.testStrictOfflineGuard() }, modifier = Modifier.weight(1f)) {
                        Text("Verify Firewall Probe")
                    }
                    Button(
                        onClick = onPickPackFile,
                        colors = ButtonDefaults.buttonColors(containerColor = NepalColors.AlpineEmerald),
                        modifier = Modifier.weight(1f)
                    ) { Text("Import Pack (SAF)", color = Color(0xFF04261B), fontWeight = FontWeight.Bold) }
                }
            }
        }

        // Installed & Cryptographically Verified Packs
        Text("Installed & SHA-256 Verified Packs (${packs.size})", style = MaterialTheme.typography.titleSmall, color = NepalColors.SnowText)
        packs.forEach { p ->
            Surface(
                color = NepalColors.CardSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(10.dp))
            ) {
                Column(Modifier.padding(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(p.title, style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText, modifier = Modifier.weight(1f))
                        Text(if (p.verified) "SHA-256 OK" else "UNVERIFIED", style = MaterialTheme.typography.labelSmall, color = if (p.verified) NepalColors.AlpineEmerald else NepalColors.GlofCrimson)
                    }
                    Text("${p.kind} • ${formatBytes(p.sizeBytes)}", style = MaterialTheme.typography.labelSmall, color = NepalColors.KhumbuCyan)
                    Text("SHA-256: ${p.sha256.take(28)}…", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                }
            }
        }

        // Bundled Regional Manifest (7 Provinces + 8 Corridors)
        Text("Regional Pack Manifest Catalog (${ui.manifestCatalog.size} packs)", style = MaterialTheme.typography.titleSmall, color = NepalColors.SnowText)
        Text("Sideload via USB / SD Card or `adb push` into app packs directory, then import with SAF above.", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
        ui.manifestCatalog.forEach { m ->
            Surface(
                color = NepalColors.ElevatedSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.title, style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText)
                        Text("${m.kind} • ${m.file}${m.featureCount?.let { " • $it features" } ?: ""}", style = MaterialTheme.typography.labelSmall, color = NepalColors.MutedText)
                    }
                    Text(formatBytes(m.sizeBytes), style = MaterialTheme.typography.labelSmall, color = NepalColors.PrayerGold)
                }
            }
        }
    }
}

private fun formatBytes(b: Long): String = when {
    b >= 1_048_576L -> String.format("%.2f MB", b / 1_048_576.0)
    b >= 1024L -> String.format("%.1f KB", b / 1024.0)
    else -> "$b B"
}
