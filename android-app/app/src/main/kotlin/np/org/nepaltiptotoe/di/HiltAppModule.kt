package np.org.nepaltiptotoe.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import np.org.nepaltiptotoe.NepalTipToToeApp
import np.org.nepaltiptotoe.data.db.FieldUserStore
import np.org.nepaltiptotoe.data.db.NepalMasterDatabase
import np.org.nepaltiptotoe.data.export.FieldExporter
import np.org.nepaltiptotoe.data.gnss.GnssTelemetryManager
import np.org.nepaltiptotoe.data.offline.LocalOfflineTileServer
import np.org.nepaltiptotoe.data.offline.StrictOfflineNetworkGuard
import np.org.nepaltiptotoe.data.packs.PackManager
import np.org.nepaltiptotoe.data.routing.OfflineRoutingEngine
import np.org.nepaltiptotoe.geo.Egm96GeoidGrid
import javax.inject.Singleton

/** Standard Hilt DI Module exposing Nepal Tip-to-Toe singletons for Gradle/Android Studio builds. */
@Module
@InstallIn(SingletonComponent::class)
object HiltAppModule {

    @Provides
    @Singleton
    fun provideAppContainer(@ApplicationContext context: Context): AppContainer =
        (context.applicationContext as NepalTipToToeApp).container

    @Provides @Singleton fun provideOfflineGuard(c: AppContainer): StrictOfflineNetworkGuard = c.strictOfflineGuard
    @Provides @Singleton fun provideGeoidGrid(c: AppContainer): Egm96GeoidGrid = c.geoidGrid
    @Provides @Singleton fun provideMasterDb(c: AppContainer): NepalMasterDatabase = c.masterDb
    @Provides @Singleton fun provideFieldStore(c: AppContainer): FieldUserStore = c.fieldStore
    @Provides @Singleton fun provideTileServer(c: AppContainer): LocalOfflineTileServer = c.tileServer
    @Provides @Singleton fun providePackManager(c: AppContainer): PackManager = c.packManager
    @Provides @Singleton fun provideRoutingEngine(c: AppContainer): OfflineRoutingEngine = c.routingEngine
    @Provides @Singleton fun provideGnssManager(c: AppContainer): GnssTelemetryManager = c.gnssManager
    @Provides @Singleton fun provideExporter(c: AppContainer): FieldExporter = c.exporter
}
