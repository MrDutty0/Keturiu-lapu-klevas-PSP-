package lt.trafik.app

import android.app.Application
import androidx.compose.runtime.staticCompositionLocalOf
import lt.trafik.app.data.*
import lt.trafik.app.device.*
import lt.trafik.app.ride.*
import lt.trafik.app.ui.tier3.NoopVehicleDetector
import lt.trafik.app.ui.tier3.VehicleDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.datetime.Clock
import lt.trafik.app.ride.engine.*
import lt.trafik.app.ride.android.*
import kotlin.time.Duration.Companion.seconds

object FeatureFlags {
    val tier2: Boolean = BuildConfig.TIER2   // S-1..S-5, S-10..S-13
    val tier3: Boolean = BuildConfig.TIER3   // S-6..S-9
}

/**
 * The only place that decides fake vs real. Everything else asks the container.
 * Backend / engine owners: change the flags in app/build.gradle.kts, not this file.
 */
class AppContainer(app: Application) {
    val api: ServerApi = if (BuildConfig.USE_FAKE_API) FakeServerApi()
    else TODO("Backend/network owner: return your ServerApi implementation here")
    val store: LocalStore = PrefsLocalStore(app)
    val location: LocationRepository = if (BuildConfig.USE_FAKE_LOCATION) FakeLocationRepository() else AndroidLocationRepository(app)
    val connectivity: ConnectivityMonitor = AndroidConnectivityMonitor(app)

    /** TODO(engine owner): return your RideController (wrapping InRideSession) when USE_FAKE_RIDE = false. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val positions: PositionSource =
        if (BuildConfig.USE_FAKE_LOCATION)
            ReplayPositionSource(
                ReplayPositionSource.parseCsv(app.assets.open("traces/demo_5G.csv").bufferedReader().readText()),
                speedUp = 3.0,
            )
        else AndroidPositionSource(app)

    private val rideConfig =
        if (BuildConfig.USE_FAKE_LOCATION) RideConfig(transferCheckInterval = 5.seconds, vehiclePollInterval = 3.seconds)
        else RideConfig()

    val ride: RideController = if (BuildConfig.USE_FAKE_RIDE) FakeRideController() else EngineRideController(
        sessions = InRideSessionFactory(
            api = api,
            routes = ServerRouteLoader(api),
            positions = positions,
            clock = Clock.System,
            config = RideConfig(),
            fasterAlternativesEnabled = FeatureFlags.tier2,
        ),
        mapper = RideUiStateMapper(Clock.System, RideConfig()),
        alerts = AlertDispatcher(AndroidRideNotifier(app), store.settings),
        scope = appScope,
    )


    /** Tier 3 (S-6/S-7). Replace NoopVehicleDetector with the real detector. */
    val detector: VehicleDetector = NoopVehicleDetector
}

class TrafikApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }
