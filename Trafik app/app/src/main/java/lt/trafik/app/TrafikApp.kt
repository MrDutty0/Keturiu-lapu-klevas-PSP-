package lt.trafik.app

import android.app.Application
import android.util.Log
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.datetime.Clock
import lt.trafik.app.data.*
import lt.trafik.app.device.*
import lt.trafik.app.ride.*
import lt.trafik.app.ride.android.AndroidPositionSource
import lt.trafik.app.ride.android.AndroidRideNotifier
import lt.trafik.app.ride.engine.*
import lt.trafik.app.ui.tier3.NoopVehicleDetector
import lt.trafik.app.ui.tier3.VehicleDetector
import kotlin.time.Duration.Companion.seconds

object FeatureFlags {
    val tier2: Boolean = BuildConfig.TIER2   // S-1..S-5, S-10..S-13
    val tier3: Boolean = BuildConfig.TIER3   // S-6..S-9
}

/**
 * The only place that decides fake vs real. Everything else asks the container.
 * Composition Root: the ONLY place that knows concrete classes (DIP).
 * Backend / engine owners: change the flags in app/build.gradle.kts, not this file.
 */
class AppContainer(app: Application) {
    val api: ServerApi = if (BuildConfig.USE_FAKE_API) FakeServerApi() else HttpServerApi(BuildConfig.API_BASE_URL)
    val store: LocalStore = PrefsLocalStore(app)
    val location: LocationRepository = if (BuildConfig.USE_FAKE_LOCATION) FakeLocationRepository() else AndroidLocationRepository(app)
    val connectivity: ConnectivityMonitor = AndroidConnectivityMonitor(app)

    /** Lives as long as the app; a ride must not die with a screen or a ViewModel. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Demo replay runs 3x faster than real time, so the engine's timers are shortened the same way (steps 3 and 5). */
    private val rideConfig =
        if (BuildConfig.USE_FAKE_LOCATION) RideConfig(
            transferCheckInterval = 5.seconds, vehiclePollInterval = 3.seconds, replaySpeedUp = 8.0,
            // Simulated GPS reaches the transfer stop long before real buses do, so with the real backend
            // propose the next bus of the line while it is still on its way (1.5 km), not only at the stop (150 m).
            proposeVehicleWithinM = 1_500.0,
        )
        else RideConfig()

    /**
     * Demo: the recorded trace (5G, then 16 or 35) when the route matches it, otherwise GPS simulated
     * along the route's stops (e.g. Katedra -> Antakalnis). Real: phone GPS.
     */
    private val positions: PositionSource =
        if (BuildConfig.USE_FAKE_LOCATION) DemoRidePositionSource(
            ReplayPositionSource.parseLegs(app.assets.open("traces/demo_transfer.csv").bufferedReader().readText()),
            speedUp = rideConfig.replaySpeedUp,
            log = { Log.d("TrafikReplay", it) },
        )
        else AndroidPositionSource(app)

    val ride: RideController = if (BuildConfig.USE_FAKE_RIDE) FakeRideController() else EngineRideController(
        sessions = InRideSessionFactory(
            api = api,
            routes = ServerRouteLoader(api),
            positions = positions,
            clock = Clock.System,
            config = rideConfig,
            fasterAlternativesEnabled = FeatureFlags.tier2,
        ),
        mapper = RideUiStateMapper(Clock.System, rideConfig),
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
