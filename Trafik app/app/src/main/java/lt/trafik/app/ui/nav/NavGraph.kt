package lt.trafik.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import lt.trafik.app.activityViewModel
import lt.trafik.app.ui.home.HomeScreen
import lt.trafik.app.ui.journeys.JourneyDetailsScreen
import lt.trafik.app.ui.journeys.JourneyOptionsScreen
import lt.trafik.app.ui.lines.LineScreen
import lt.trafik.app.ui.ride.ReplanScreen
import lt.trafik.app.ui.ride.SelectVehicleScreen
import lt.trafik.app.ui.ride.TrackingScreen
import lt.trafik.app.ui.search.Field
import lt.trafik.app.ui.search.PinPickerScreen
import lt.trafik.app.ui.search.PlannerViewModel
import lt.trafik.app.ui.search.SearchScreen
import lt.trafik.app.ui.settings.SettingsScreen
import lt.trafik.app.ui.stops.StopDeparturesScreen

object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val PIN = "pin/{field}"
    const val OPTIONS = "options"
    const val DETAILS = "details"
    const val SELECT = "select?withJourney={withJourney}&preselect={preselect}"
    const val TRACKING = "tracking"
    const val REPLAN = "replan"
    const val STOP = "stop/{stopId}"
    const val LINE = "line/{lineId}"
    const val SETTINGS = "settings"

    fun pin(f: Field) = "pin/${f.name}"
    fun select(withJourney: Boolean, preselect: Boolean = false) = "select?withJourney=$withJourney&preselect=$preselect"
    fun stop(id: String) = "stop/$id"
    fun line(id: String) = "line/$id"
}

/** Whole app navigation in one place. Flow: Home -> Search -> Options -> Details -> Select vehicle -> Tracking. */
@Composable
fun TrafikNavHost() {
    val nav = rememberNavController()
    val planner: PlannerViewModel = activityViewModel()

    fun toTracking(n: NavHostController) = n.navigate(Routes.TRACKING) {
        popUpTo(Routes.HOME) { inclusive = false }
        launchSingleTop = true
    }

    NavHost(nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                onSearch = { planner.startNewSearch(); nav.navigate(Routes.SEARCH) },
                onTravelling = { planner.clearJourney(); nav.navigate(Routes.select(withJourney = false)) },
                onOpenStop = { nav.navigate(Routes.stop(it)) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
                onReturnToRide = { nav.navigate(Routes.TRACKING) },
                onDetected = { planner.setPendingVehicle(it); nav.navigate(Routes.select(withJourney = false, preselect = true)) },
            )
        }
        composable(Routes.SEARCH) {
            SearchScreen(
                onBack = { nav.popBackStack() },
                onOpenOptions = { nav.navigate(Routes.OPTIONS) },
                onOpenLine = { nav.navigate(Routes.line(it)) },
                onOpenStop = { nav.navigate(Routes.stop(it)) },
                onPickOnMap = { nav.navigate(Routes.pin(it)) },
            )
        }
        composable(Routes.PIN, arguments = listOf(navArgument("field") { type = NavType.StringType })) { e ->
            PinPickerScreen(Field.valueOf(e.arguments?.getString("field") ?: Field.TO.name), onClose = { nav.popBackStack() })
        }
        composable(Routes.OPTIONS) {
            JourneyOptionsScreen(onBack = { nav.popBackStack() }, onOpenDetails = { nav.navigate(Routes.DETAILS) })
        }
        composable(Routes.DETAILS) {
            JourneyDetailsScreen(
                onBack = { nav.popBackStack() },
                onSelectVehicle = { nav.navigate(Routes.select(withJourney = true)) },
                onRideStarted = { toTracking(nav) },
                onJourneyReplaced = { nav.popBackStack(Routes.TRACKING, inclusive = false) },
            )
        }
        composable(
            Routes.SELECT,
            arguments = listOf(
                navArgument("withJourney") { type = NavType.BoolType; defaultValue = false },
                navArgument("preselect") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { e ->
            SelectVehicleScreen(
                withJourney = e.arguments?.getBoolean("withJourney") == true,
                preselect = e.arguments?.getBoolean("preselect") == true,
                onClose = { nav.popBackStack() },
                onRideStarted = { toTracking(nav) },
                onPlanFromVehicle = { nav.navigate(Routes.SEARCH) },
            )
        }
        composable(Routes.TRACKING) {
            TrackingScreen(
                onEnded = { nav.popBackStack(Routes.HOME, inclusive = false) },
                onOpenReplan = { nav.navigate(Routes.REPLAN) },
                onPlanFromVehicle = { nav.navigate(Routes.SEARCH) },
            )
        }
        composable(Routes.REPLAN) {
            ReplanScreen(onClose = { if (nav.currentDestination?.route == Routes.REPLAN) nav.popBackStack() })
        }
        composable(Routes.STOP, arguments = listOf(navArgument("stopId") { type = NavType.StringType })) { e ->
            StopDeparturesScreen(e.arguments?.getString("stopId").orEmpty(), onBack = { nav.popBackStack() }, onOpenLine = { nav.navigate(Routes.line(it)) })
        }
        composable(Routes.LINE, arguments = listOf(navArgument("lineId") { type = NavType.StringType })) { e ->
            LineScreen(e.arguments?.getString("lineId").orEmpty(), onBack = { nav.popBackStack() }, onOpenStop = { nav.navigate(Routes.stop(it)) })
        }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
    }
}
