package lt.trafik.app.device

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import lt.trafik.app.model.LatLon

sealed interface LocationState {
    /** Permission not granted yet: UI explains why and asks (spec 4.4.2). */
    data object PermissionNeeded : LocationState
    /** Permission granted but no fix / location switched off: UI asks for a manual start (M-9). */
    data object Unavailable : LocationState
    data class Available(val point: LatLon) : LocationState
}

/** The screens' view of the phone's location (Home map, "My location", nearby stops). Not the 1 Hz ride tracking. */
interface LocationRepository {
    val state: StateFlow<LocationState>
    fun start()   // called from Activity.onStart (and after the permission dialog)
    fun stop()    // Activity.onStop
}

/** Always "at Vilnius cathedral". Default so the UI can be demoed anywhere. */
class FakeLocationRepository : LocationRepository {
    private val _state = MutableStateFlow<LocationState>(LocationState.Available(LatLon(54.6857, 25.2876)))
    override val state: StateFlow<LocationState> = _state.asStateFlow()
    override fun start() {}
    override fun stop() {}
}

class AndroidLocationRepository(private val app: Application) : LocationRepository {
    private val lm = app.getSystemService(LocationManager::class.java)
    private val _state = MutableStateFlow<LocationState>(initial())
    override val state: StateFlow<LocationState> = _state.asStateFlow()
    private var listening = false

    private fun granted() =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun initial(): LocationState = if (granted()) LocationState.Unavailable else LocationState.PermissionNeeded

    // Must implement every method: the default methods only exist from API 30 and minSdk is 29.
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = publish(location)
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    private fun publish(l: Location) { _state.value = LocationState.Available(LatLon(l.latitude, l.longitude)) }

    @SuppressLint("MissingPermission")
    override fun start() {
        if (!granted()) { _state.value = LocationState.PermissionNeeded; return }
        if (listening) return
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { lm.isProviderEnabled(it) }
        if (providers.isEmpty()) { _state.value = LocationState.Unavailable; return }
        listening = true
        providers.forEach { p ->
            lm.getLastKnownLocation(p)?.let(::publish)
            lm.requestLocationUpdates(p, 3_000L, 5f, listener, Looper.getMainLooper())
        }
        if (_state.value is LocationState.PermissionNeeded) _state.value = LocationState.Unavailable
    }

    override fun stop() {
        if (!listening) return
        lm.removeUpdates(listener)
        listening = false
    }
}
