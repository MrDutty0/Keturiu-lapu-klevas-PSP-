package lt.trafik.app.ride.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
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
import lt.trafik.app.model.LineType
import lt.trafik.app.ride.RideAlert
import lt.trafik.app.ride.RidePhase
import lt.trafik.app.ride.RideUiState
import lt.trafik.app.ride.engine.GpsFix
import lt.trafik.app.ride.engine.PositionSource
import lt.trafik.app.ride.engine.RideNotifier
import lt.trafik.app.ui.format.Fmt

class AndroidPositionSource(private val context: Context) : PositionSource {
    @SuppressLint("MissingPermission")   // the UI asks for location before a ride can start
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

class AndroidRideNotifier(context: Context) : RideNotifier {
    private val context = context.applicationContext
    private val nm = NotificationManagerCompat.from(this.context)
    private var lastOngoingKey: String? = null
    private var serviceStarted = false

    init { createChannels() }

    override fun showOngoing(state: RideUiState) {
        val key = ongoingKey(state)
        if (key == lastOngoingKey) return
        lastOngoingKey = key
        val n = ongoing(state)
        if (!serviceStarted) {
            serviceStarted = RideService.start(context, n)
            if (!serviceStarted && canNotify()) post(ID_ONGOING, n)
        } else {
            RideService.update(n)
            if (canNotify()) post(ID_ONGOING, n)
        }
    }

    override fun alert(alert: RideAlert) {
        if (!canNotify()) return
        val (title, text) = texts(alert)
        val n = NotificationCompat.Builder(context, CH_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (alert is RideAlert.GetOff) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setVibrate(VIBRATION)
            .setDefaults(NotificationCompat.DEFAULT_SOUND)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        post(ID_ALERT, n)
    }

    override fun clear() {
        lastOngoingKey = null
        serviceStarted = false
        nm.cancel(ID_ALERT)
        nm.cancel(ID_ONGOING)
        RideService.stop(context)
    }

    private fun texts(alert: RideAlert): Pair<String, String> = when (alert) {
        is RideAlert.GetOff ->
            str(R.string.alert_get_off_title) to str(R.string.notif_get_off_text, alert.stopName)
        is RideAlert.TransferAtRisk ->
            str(R.string.notif_risk_title, alert.missLineNumber) to
                    str(R.string.alert_risk_text, alert.lateLineNumber, alert.delayMinutes, alert.missLineNumber,
                        Fmt.hhmm(alert.missDeparture), alert.atStopName)
        is RideAlert.FasterAlternative ->
            str(R.string.notif_faster_title) to str(R.string.alert_faster_text, alert.minutesSaved)
        is RideAlert.StayedPastExit ->
            str(R.string.alert_past_exit_title) to str(R.string.alert_past_exit_body)
        is RideAlert.EndedAutomatically ->
            str(R.string.notif_ended_title) to str(R.string.alert_ended_auto)
    }

    private fun ongoingKey(s: RideUiState): String = when (val p = s.phase) {
        is RidePhase.OnVehicle -> "v|${s.vehicle?.lineNumber}|${s.nextStopName}|${s.stopsLeft}|${s.exitStopName}|${s.etaAtExit?.let(Fmt::hhmm)}"
        is RidePhase.Transfer -> "t|${p.walkToStop}|${p.walkMinutes}|${p.nextLineNumber}"
        is RidePhase.FinalWalk -> "w|${p.destinationName}|${p.walkMinutes}"
    }

    private fun ongoing(s: RideUiState): Notification {
        val title: String
        val text: String
        var detail: String? = null
        when (val p = s.phase) {
            is RidePhase.OnVehicle -> {
                val v = s.vehicle
                title = if (v == null) str(R.string.app_name) else str(
                    if (v.lineType == LineType.BUS) R.string.vehicle_title_bus else R.string.vehicle_title_trolleybus,
                    v.lineNumber, v.headsign)
                val next = str(R.string.next_stop_colon, s.nextStopName ?: "–")
                text = s.stopsLeft?.let { "$next · ${context.resources.getQuantityString(R.plurals.notif_stops_left, it, it)}" } ?: next
                if (s.exitStopName != null && s.etaAtExit != null)
                    detail = str(R.string.details_get_off, s.exitStopName, Fmt.hhmm(s.etaAtExit))
            }
            is RidePhase.Transfer -> {
                title = str(R.string.notif_transfer_title)
                text = str(R.string.transfer_walk_text, p.walkMinutes, p.nextLineNumber, p.walkToStop)
            }
            is RidePhase.FinalWalk -> {
                title = str(R.string.notif_final_walk_title)
                text = str(R.string.notif_final_walk_text, p.walkMinutes, p.destinationName)
            }
        }
        return NotificationCompat.Builder(context, CH_ONGOING)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (detail != null) "$text\n$detail" else text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())
            .build()
    }

    private fun createChannels() {
        val sys = context.getSystemService(NotificationManager::class.java)
        sys.createNotificationChannel(NotificationChannel(CH_ALERTS, str(R.string.notif_channel_alerts), NotificationManager.IMPORTANCE_HIGH).apply {
            description = str(R.string.notif_channel_alerts_desc)
            enableVibration(true)
            vibrationPattern = VIBRATION
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        sys.createNotificationChannel(NotificationChannel(CH_ONGOING, str(R.string.notif_channel_ongoing), NotificationManager.IMPORTANCE_LOW).apply {
            description = str(R.string.notif_channel_ongoing_desc)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
    }

    @SuppressLint("MissingPermission")
    private fun post(id: Int, n: Notification) = nm.notify(id, n)

    private fun openApp(): PendingIntent = PendingIntent.getActivity(context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun canNotify() = nm.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun str(id: Int, vararg args: Any): String = context.getString(id, *args)

    companion object {
        const val CH_ALERTS = "ride_alerts"
        const val CH_ONGOING = "ride_ongoing"
        const val ID_ONGOING = 1
        const val ID_ALERT = 2
        private val VIBRATION = longArrayOf(0, 600, 250, 600, 250, 600)
    }
}

class RideService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = pending ?: run {
            NotificationCompat.Builder(this, AndroidRideNotifier.CH_ONGOING)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(getString(R.string.app_name))
                .setSilent(true)
                .build()
        }
        try {
            startForeground(AndroidRideNotifier.ID_ONGOING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)   // minSdk 29
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed, ride is not kept alive on a locked screen", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (pending == null) stopSelf()
        Log.i(TAG, "foreground service running")
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Log.i(TAG, "foreground service stopped")
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RideService"
        @Volatile private var pending: Notification? = null

        fun start(context: Context, notification: Notification): Boolean {
            if (Build.VERSION.SDK_INT >= 34 && !hasLocationPermission(context)) {
                Log.w(TAG, "no location permission: ride is not kept alive on a locked screen")
                return false
            }
            pending = notification
            return try {
                ContextCompat.startForegroundService(context, Intent(context, RideService::class.java))
                true
            } catch (e: Exception) {
                Log.w(TAG, "could not start foreground service", e)
                pending = null
                false
            }
        }

        fun update(notification: Notification) { if (pending != null) pending = notification }

        fun stop(context: Context) {
            pending = null
            context.stopService(Intent(context, RideService::class.java))
        }

        private fun hasLocationPermission(context: Context) =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}