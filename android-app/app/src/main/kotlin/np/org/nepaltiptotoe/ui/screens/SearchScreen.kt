package np.org.nepaltiptotoe.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import np.org.nepaltiptotoe.data.model.GisLayerDomain
import np.org.nepaltiptotoe.ui.MainUiState
import np.org.nepaltiptotoe.ui.MainViewModel
import np.org.nepaltiptotoe.ui.theme.NepalColors
import np.org.nepaltiptotoe.ui.theme.parseHexColor

@Composable
fun SearchScreen(ui: MainUiState, viewModel: MainViewModel) {
    val categories = listOf(
        "ALL" to "All",
        "CORRIDOR_NODE" to "Gandaki",
        "PASS" to "Passes",
        "HELIPAD" to "Helipads",
        "GLOF_LAKE" to "GLOF Lakes",
        "SEISMIC_HAZARD" to "Seismic",
        "HERITAGE_FORT" to "Forts",
        "PALIKA_HQ" to "753 Palikas",
        "NATIONAL_PARK" to "Parks",
        "FUTURE_TRANSPORT" to "Future"
    )
    val quickChips = listOf("Lo Manthang", "Kagbeni", "Tsho Rolpa", "Korala", "Thorong", "कोशी", "गण्डकी", "Helipad")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NepalColors.DeepSlate)
            .padding(12.dp)
    ) {
        Text("Offline FTS5 Multilingual Geocoder", style = MaterialTheme.typography.titleMedium, color = NepalColors.SnowText)
        Text(
            "English, Devanagari (नेपाली) & phonetic search • ${ui.searchResults.size} matches in ${ui.searchLatencyMs} ms (100% offline)",
            style = MaterialTheme.typography.labelSmall,
            color = NepalColors.AlpineEmerald
        )
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = ui.searchQuery,
            onValueChange = { viewModel.runSearch(query = it) },
            placeholder = { Text("Search Sagarmatha, Lo Manthang, Kagbeni, सगरमाथा, Palika...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            quickChips.forEach { q ->
                Surface(
                    color = NepalColors.ElevatedSurface,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.clickable { viewModel.runSearch(query = q) }
                ) {
                    Text(q, style = MaterialTheme.typography.labelSmall, color = NepalColors.KhumbuCyan, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            categories.forEach { (code, label) ->
                val sel = ui.searchCategory == code
                Surface(
                    color = if (sel) NepalColors.KhumbuCyan else NepalColors.CardSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .border(1.dp, if (sel) NepalColors.KhumbuCyan else NepalColors.BorderSlate, RoundedCornerShape(10.dp))
                        .clickable { viewModel.runSearch(category = code) }
                ) {
                    Text(
                        text = label,
                        color = if (sel) Color(0xFF062033) else NepalColors.SnowText,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ui.searchResults, key = { it.featureId }) { feat ->
                val domain = GisLayerDomain.fromCode(feat.layerCode)
                Surface(
                    color = NepalColors.CardSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, NepalColors.BorderSlate, RoundedCornerShape(12.dp))
                        .clickable { viewModel.flyToFeature(feat) }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(feat.name, style = MaterialTheme.typography.titleSmall, color = NepalColors.SnowText)
                                if (feat.nameNe != "UNKNOWN") {
                                    Text(feat.nameNe, style = MaterialTheme.typography.labelSmall, color = NepalColors.KhumbuCyan)
                                }
                            }
                            Surface(color = parseHexColor(domain.colorHex), shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    "${feat.layerCode} • ${feat.category}",
                                    color = Color(0xFF061523),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        val distStr = feat.distanceMetersFromUser?.let { String.format(" • %.1f km away", it / 1000.0) } ?: ""
                        val elevStr = feat.elevationM?.let { "${it.toInt()}m MSL" } ?: "Elev: UNKNOWN"
                        Text(
                            text = "${String.format("%.4f°N, %.4f°E", feat.lat, feat.lon)} • $elevStr$distStr",
                            style = MaterialTheme.typography.labelSmall,
                            color = NepalColors.PrayerGold
                        )
                        Text(
                            text = "${feat.verificationStatus.badgeLabel} (${feat.source})",
                            style = MaterialTheme.typography.labelSmall,
                            color = NepalColors.MutedText
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { viewModel.flyToFeature(feat) }) { Text("View on Map") }
                            Spacer(Modifier.width(4.dp))
                            OutlinedButton(onClick = { viewModel.routeToFeature(feat) }) { Text("Route Offline") }
                        }
                    }
                }
            }
        }
    }
}
