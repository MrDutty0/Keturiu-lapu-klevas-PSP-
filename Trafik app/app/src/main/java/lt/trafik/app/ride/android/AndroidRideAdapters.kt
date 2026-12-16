package lt.trafik.app.ride.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.datetime.Instant
import lt.trafik.app.MainActivity
import lt.trafik.app.R
import lt.trafik.app.model.LatLon
import lt.trafik.app.ride.RideAlert
import lt.trafik.app.ride.RideUiState
import lt.trafik.app.ride.engine.GpsFix
import lt.trafik.app.ride.engine.PositionSource
import lt.trafik.app.ride.engine.RideNotifier

class AndroidPositionSource(private val context: Context) : PositionSource {
    @SuppressLint("MissingPermission")
    override fun fixes(): Flow<GpsFix> = callbackFlow {
        val lm = context.getSystemService(LocationManager::class.java)
        val listener = LocationListener { l ->
            trySend(GpsFix(LatLon(l.latitude, l.longitude), l.accuracy,
                if (l.hasSpeed()) l.speed else null, Instant.fromEpochMilliseconds(l.time)))
        }
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
        awaitClose { lm.removeUpdates(listener) }
    }
}

class AndroidRideNotifier(private val context: Context) : RideNotifier {
    private val nm = NotificationManagerCompat.from(context)
    private var lastOngoingKey: String? = null
    private var serviceStarted = false

    init {
        val sys = context.getSystemService(NotificationManager::class.java)
        sys.createNotificationChannel(NotificationChannel(CH_ALERTS, "Ride alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        sys.createNotificationChannel(NotificationChannel(CH_ONGOING, "Ride in progress", NotificationManager.IMPORTANCE_LOW))
    }

    override fun showOngoing(state: RideUiState) {
        val key = "${state.nextStopName}|${state.stopsLeft}|${state.phase::class.simpleName}"
        if (key == lastOngoingKey) return
        lastOngoingKey = key
        val n = ongoing(state)
        if (!serviceStarted) {
            RideService.start(context, n); serviceStarted = true
        } else if (canNotify()) {
            post(ID_ONGOING, n)
        }
    }

    override fun alert(alert: RideAlert) {
        if (!canNotify()) return
        val text = when (alert) {
            is RideAlert.GetOff -> "Get off at ${alert.stopName}"
            is RideAlert.TransferAtRisk -> "Transfer to ${alert.missLineNumber} at risk"
            is RideAlert.FasterAlternative -> "Faster route: ${alert.minutesSaved} min sooner"
            is RideAlert.StayedPastExit -> "You passed your stop"
            is RideAlert.EndedAutomatically -> "Ride assistance ended"
        }
        val n = NotificationCompat.Builder(context, CH_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        post(ID_ALERT, n)
    }

    @SuppressLint("MissingPermission")
    private fun post(id: Int, n: Notification) = nm.notify(id, n)

    override fun clear() {
        lastOngoingKey = null
        serviceStarted = false
        nm.cancel(ID_ALERT)
        RideService.stop(context)
    }

    private fun ongoing(state: RideUiState): Notification =
        NotificationCompat.Builder(context, CH_ONGOING)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("${state.vehicle?.lineNumber ?: ""} → ${state.vehicle?.headsign ?: ""}")
            .setContentText("Next: ${state.nextStopName ?: "–"}  ·  ${state.stopsLeft ?: "–"} stops left")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openApp())
            .build()

    private fun openApp(): PendingIntent = PendingIntent.getActivity(context, 0,
        Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun canNotify() = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val CH_ALERTS = "ride_alerts"
        const val CH_ONGOING = "ride_ongoing"
        const val ID_ALERT = 2
        const val ID_ONGOING = 1
    }
}

class RideService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = pending ?: return START_NOT_STICKY
        if (Build.VERSION.SDK_INT >= 29) startForeground(AndroidRideNotifier.ID_ONGOING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        else startForeground(AndroidRideNotifier.ID_ONGOING, n)
        return START_NOT_STICKY
    }

    companion object {
        @Volatile private var pending: Notification? = null

        fun start(context: Context, notification: Notification) {
            pending = notification
            ContextCompat.startForegroundService(context, Intent(context, RideService::class.java))
        }

        fun stop(context: Context) {
            pending = null
            context.stopService(Intent(context, RideService::class.java))
        }
    }
}