package lt.trafik.app

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import lt.trafik.app.ui.home.HomeViewModel
import lt.trafik.app.ui.lines.LineViewModel
import lt.trafik.app.ui.ride.SelectVehicleViewModel
import lt.trafik.app.ui.search.PlannerViewModel
import lt.trafik.app.ui.stops.StopViewModel

/** Tiny manual DI: every ViewModel takes the AppContainer. No Hilt needed. */
object AppViewModelFactory : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val c = (extras[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as TrafikApp).container
        return when (modelClass) {
            HomeViewModel::class.java -> HomeViewModel(c)
            PlannerViewModel::class.java -> PlannerViewModel(c)
            SelectVehicleViewModel::class.java -> SelectVehicleViewModel(c)
            StopViewModel::class.java -> StopViewModel(c)
            LineViewModel::class.java -> LineViewModel(c)
            else -> error("Unknown ViewModel: $modelClass")
        } as T
    }
}

tailrec fun Context.findActivity(): ComponentActivity = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("No activity")
}

/** ViewModel shared by Search -> Options -> Details -> Select vehicle (one planning session). */
@Composable
inline fun <reified VM : ViewModel> activityViewModel(): VM =
    viewModel(viewModelStoreOwner = LocalContext.current.findActivity(), factory = AppViewModelFactory)
