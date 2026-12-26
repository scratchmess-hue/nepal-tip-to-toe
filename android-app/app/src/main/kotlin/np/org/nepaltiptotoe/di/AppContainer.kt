package np.org.nepaltiptotoe.di

import android.content.Context
import np.org.nepaltiptotoe.data.db.FieldUserStore
import np.org.nepaltiptotoe.data.db.NepalMasterDatabase
import np.org.nepaltiptotoe.data.export.FieldExporter
import np.org.nepaltiptotoe.data.gnss.GnssTelemetryManager
import np.org.nepaltiptotoe.data.model.GisLayerDomain
import np.org.nepaltiptotoe.data.model.TemporalEpoch
import np.org.nepaltiptotoe.data.offline.LocalOfflineTileServer
import np.org.nepaltiptotoe.data.offline.StrictOfflineNetworkGuard
import np.org.nepaltiptotoe.data.packs.PackManager
import np.org.nepaltiptotoe.data.routing.OfflineRoutingEngine
import np.org.nepaltiptotoe.geo.Egm96GeoidGrid

/**
 * Deterministic Single-Process Dependency Graph for Nepal Tip-to-Toe.
 * Backed by HiltAppModule for Gradle KSP builds and directly usable in zero-KSP ARM64 builds.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val strictOfflineGuard: StrictOfflineNetworkGuard = StrictOfflineNetworkGuard()

    val geoidGrid: Egm96GeoidGrid = appContext.assets.open("geoid/egm96_nepal_15m.bin").use {
        Egm96GeoidGrid.fromStream(it)
    }

    val masterDb: NepalMasterDatabase = NepalMasterDatabase(appContext)
    val fieldStore: FieldUserStore = FieldUserStore(appContext)
    val tileServer: LocalOfflineTileServer = LocalOfflineTileServer()

    val packManager: PackManager = PackManager(
        context = appContext,
        fieldStore = fieldStore,
        masterDb = masterDb,
        tileServer = tileServer
    )

    val routingEngine: OfflineRoutingEngine = OfflineRoutingEngine(
        masterDb = masterDb,
        demProvider = { tileServer.getDemReader() },
        graphHopperDirProvider = { packManager.routingDir }
    )

    val gnssManager: GnssTelemetryManager = GnssTelemetryManager(appContext, geoidGrid)
    val exporter: FieldExporter = FieldExporter(appContext)

    fun bootstrapOfflineEngine() {
        tileServer.start()
        // Load bundled official Nepal + 7 Provinces polygon overlay
        runCatching {
            val adminJson = appContext.assets.open("packs/nepal_admin_overlay.geojson").bufferedReader().use { it.readText() }
            tileServer.setAdminGeoJson(adminJson)
        }
        packManager.initializeAndMountInstalledPacks()
        // Populate initial 10-layer GeoJSON into local loopback server
        val allLayers = GisLayerDomain.entries.map { it.code }.toSet()
        tileServer.setFeaturesGeoJson(masterDb.buildFilteredMapGeoJson(allLayers, TemporalEpoch.ALL))
    }
}
