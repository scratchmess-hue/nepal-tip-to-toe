package np.org.nepaltiptotoe

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import np.org.nepaltiptotoe.ui.AppTab
import np.org.nepaltiptotoe.ui.MainViewModel
import np.org.nepaltiptotoe.ui.screens.FieldAndPacksScreen
import np.org.nepaltiptotoe.ui.screens.MapScreen
import np.org.nepaltiptotoe.ui.screens.RouteScreen
import np.org.nepaltiptotoe.ui.screens.SearchScreen
import np.org.nepaltiptotoe.ui.screens.SurvivalScreen
import np.org.nepaltiptotoe.ui.theme.NepalColors
import np.org.nepaltiptotoe.ui.theme.NepalTipToToeTheme

class MainActivity : FragmentActivity() {

    private lateinit var viewModel: MainViewModel
    private val pendingPhotoPathState = mutableStateOf<String?>(null)
    private var permissionRequested = false

    private lateinit var permissionLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var packPickerLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var photoPickerLauncher: ActivityResultLauncher<Array<String>>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as NepalTipToToeApp
        viewModel = MainViewModel(app.container)

        permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { grants ->
            if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
                viewModel.startGnssSensors()
            }
        }

        packPickerLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) viewModel.importPackUri(uri)
        }

        photoPickerLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) pendingPhotoPathState.value = uri.toString()
        }

        setContent {
            NepalTipToToeTheme {
                val ui by viewModel.ui.collectAsState()
                val audits by viewModel.auditsFlow.collectAsState()
                val sessions by viewModel.sessionsFlow.collectAsState()
                val packs by viewModel.packsFlow.collectAsState()
                val strictOffline by viewModel.strictOfflineFlow.collectAsState()
                val blockedCount by viewModel.blockedNetCountFlow.collectAsState()
                val lastBlockedHost by viewModel.lastBlockedHostFlow.collectAsState()
                val pendingPhotoPath by pendingPhotoPathState

                Scaffold(
                    containerColor = NepalColors.DeepSlate,
                    modifier = Modifier.statusBarsPadding(),
                    bottomBar = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(NepalColors.CardSurface)
                                .navigationBarsPadding()
                        ) {
                            HorizontalDivider(color = NepalColors.BorderSlate)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                AppTab.entries.forEach { tab ->
                                    val selected = ui.activeTab == tab
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { viewModel.selectTab(tab) }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = when (tab) {
                                                AppTab.MAP -> "🗺"
                                                AppTab.SEARCH -> "🔎"
                                                AppTab.ROUTE -> "⛰"
                                                AppTab.SURVIVAL -> "🛰"
                                                AppTab.FIELD_PACKS -> "📦"
                                            },
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) NepalColors.KhumbuCyan else NepalColors.MutedText,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (ui.activeTab) {
                            AppTab.MAP -> MapScreen(
                                ui = ui,
                                strictOffline = strictOffline,
                                blockedCount = blockedCount,
                                lifecycleOwner = this@MainActivity,
                                mapLibreReady = app.mapLibreReady,
                                mapLibreError = app.mapLibreError,
                                viewModel = viewModel
                            )
                            AppTab.SEARCH -> SearchScreen(ui = ui, viewModel = viewModel)
                            AppTab.ROUTE -> RouteScreen(ui = ui, viewModel = viewModel)
                            AppTab.SURVIVAL -> SurvivalScreen(
                                ui = ui,
                                sessions = sessions,
                                viewModel = viewModel,
                                onCopySos = { payload ->
                                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Nepal Offline SOS", payload))
                                    Toast.makeText(this@MainActivity, "Offline SOS copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                onSendSosSms = { payload ->
                                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                                        putExtra("sms_body", payload)
                                    }
                                    runCatching { startActivity(intent) }.onFailure {
                                        Toast.makeText(this@MainActivity, "No SMS app available — use Copy SOS", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                            AppTab.FIELD_PACKS -> FieldAndPacksScreen(
                                ui = ui,
                                audits = audits,
                                packs = packs,
                                strictOffline = strictOffline,
                                blockedCount = blockedCount,
                                lastBlockedHost = lastBlockedHost,
                                pendingPhotoPath = pendingPhotoPath,
                                viewModel = viewModel,
                                onPickPackFile = { packPickerLauncher.launch(arrayOf("*/*")) },
                                onPickAuditPhoto = { photoPickerLauncher.launch(arrayOf("image/*")) },
                                onClearPendingPhoto = { pendingPhotoPathState.value = null }
                            )
                        }

                        ui.statusBanner?.let { msg ->
                            Surface(
                                color = NepalColors.ElevatedSurface.copy(alpha = 0.96f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(12.dp)
                                    .fillMaxWidth()
                                    .clickable { viewModel.clearBanner() }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(msg, style = MaterialTheme.typography.labelMedium, color = NepalColors.SnowText, modifier = Modifier.weight(1f))
                                    Text("OK", style = MaterialTheme.typography.labelMedium, color = NepalColors.KhumbuCyan)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!permissionRequested) {
            permissionRequested = true
            val missing = buildList {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (missing.isEmpty()) {
                viewModel.startGnssSensors()
            } else {
                runCatching { permissionLauncher.launch(missing.toTypedArray()) }
            }
        }
    }
}
