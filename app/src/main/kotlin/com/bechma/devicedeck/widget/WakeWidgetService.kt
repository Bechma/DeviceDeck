package com.bechma.devicedeck.widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.bechma.devicedeck.LocalNetworkPermission
import com.bechma.devicedeck.R
import com.bechma.devicedeck.appContainer
import com.bechma.devicedeck.domain.RequestExecutionResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Short-lived foreground service (`shortService`) launched directly from the 1×1 home screen
 * widget click.
 *
 * On Android 15–17, a widget `BroadcastReceiver` only elevates the app to `PROCESS_STATE_RECEIVER`,
 * which remains blocked by the system `BATTERY_SAVER` and `APP_BACKGROUND` BPF network firewall
 * chains (causing `DatagramSocket.send` to fail with `EPERM`). Starting a `shortService` from a
 * widget `PendingIntent` is an explicit platform exemption that elevates the process to
 * `PROCESS_STATE_FOREGROUND_SERVICE`, clearing those firewall blocks immediately while deferring
 * any notification display for short runs.
 */
class WakeWidgetService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val activeJobs = mutableMapOf<Int, Job>()
    private var latestStartId: Int = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        ensureNotificationChannel()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE,
        )

        val appWidgetId = intent?.getIntExtra(
            EXTRA_APP_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val deviceId = intent?.getStringExtra(EXTRA_DEVICE_ID)
        val requestId = intent?.getStringExtra(EXTRA_REQUEST_ID)

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || deviceId.isNullOrBlank()) {
            Log.w(TAG, "Ignoring invalid widget wake intent: appWidgetId=$appWidgetId deviceId=$deviceId")
            maybeStopService()
            return START_NOT_STICKY
        }

        activeJobs[appWidgetId]?.cancel()
        lateinit var job: Job
        job = serviceScope.launch {
            handleWidgetWake(
                appWidgetId = appWidgetId,
                deviceId = deviceId,
                requestId = requestId,
            )
        }
        activeJobs[appWidgetId] = job
        job.invokeOnCompletion {
            if (activeJobs[appWidgetId] === job) {
                activeJobs.remove(appWidgetId)
            }
            maybeStopService()
        }

        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "WakeWidgetService hit shortService timeout (startId=$startId)")
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun handleWidgetWake(
        appWidgetId: Int,
        deviceId: String,
        requestId: String?,
    ) {
        val repository = appContainer.deviceRepository
        val device = repository.findDeviceById(deviceId)

        val (status, isError) = if (!LocalNetworkPermission.isGranted(this)) {
            Log.w(TAG, LocalNetworkPermission.MISSING_MESSAGE)
            "No perm" to true
        } else {
            val result = sendWithFirewallPropagationRetry(
                send = { repository.sendRequest(deviceId = deviceId, requestId = requestId) },
            )
            when (result) {
                is RequestExecutionResult.Success -> {
                    Log.i(TAG, "Widget wake succeeded: ${result.message}")
                    "Sent!" to false
                }
                is RequestExecutionResult.Failure -> {
                    Log.w(TAG, "Widget wake failed: ${result.message}", result.cause)
                    "Failed" to true
                }
            }
        }

        val glanceId = runCatching {
            GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId)
        }.onFailure {
            Log.w(TAG, "Unable to resolve GlanceId for appWidgetId=$appWidgetId", it)
        }.getOrNull() ?: return

        val updatedPrefs = updateAppWidgetState(this, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                if (device != null) {
                    this[WakeWidgetStateKeys.DEVICE_NAME] = device.name
                }
                this[WakeWidgetStateKeys.STATUS_TEXT] = status
                this[WakeWidgetStateKeys.STATUS_IS_ERROR] = isError
            }
        }
        renderWidgetImmediately(
            appWidgetId = appWidgetId,
            glanceId = glanceId,
            prefs = updatedPrefs,
        )

        delay(STATUS_RESET_DELAY_MS)

        val clearedPrefs = updateAppWidgetState(this, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                remove(WakeWidgetStateKeys.STATUS_TEXT)
                remove(WakeWidgetStateKeys.STATUS_IS_ERROR)
            }
        }
        renderWidgetImmediately(
            appWidgetId = appWidgetId,
            glanceId = glanceId,
            prefs = clearedPrefs,
        )
    }

    @OptIn(ExperimentalGlanceApi::class)
    private suspend fun renderWidgetImmediately(
        appWidgetId: Int,
        glanceId: GlanceId,
        prefs: Preferences,
    ) {
        val rendered = runCatching {
            val manager = AppWidgetManager.getInstance(this)
            val options = manager.getAppWidgetOptions(appWidgetId)
            val remoteViews = WakeButtonWidget().compose(
                context = this,
                id = glanceId,
                options = options,
                state = prefs,
            )
            manager.updateAppWidget(appWidgetId, remoteViews)
        }.onFailure { error ->
            Log.w(TAG, "Direct Glance compose failed for appWidgetId=$appWidgetId; falling back to update()", error)
        }.isSuccess

        if (!rendered) {
            WakeButtonWidget().update(this, glanceId)
        }
    }

    private suspend fun sendWithFirewallPropagationRetry(
        send: suspend () -> RequestExecutionResult,
    ): RequestExecutionResult {
        var result = send()
        for (delayMs in EPERM_RETRY_DELAYS_MS) {
            if (result !is RequestExecutionResult.Failure || !isTransientEperm(result)) {
                return result
            }
            Log.i(TAG, "Transient EPERM after FGS promotion; retrying in ${delayMs}ms")
            delay(delayMs)
            result = send()
        }
        return result
    }

    private fun isTransientEperm(failure: RequestExecutionResult.Failure): Boolean {
        var current: Throwable? = failure.cause
        while (current != null) {
            if (current is ErrnoException && current.errno == OsConstants.EPERM) {
                return true
            }
            current = current.cause
        }
        return failure.message.contains("EPERM", ignoreCase = true)
    }

    private fun maybeStopService() {
        if (activeJobs.isEmpty() && latestStartId != -1) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(latestStartId)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Wake-on-LAN widget",
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = "Background status while sending Wake-on-LAN packets from a home screen widget"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_power)
            .setContentTitle("Sending Wake-on-LAN")
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .build()

    companion object {
        private const val TAG = "DeviceDeckWoL"
        private const val CHANNEL_ID = "wake_widget_status"
        private const val NOTIFICATION_ID = 1001
        private const val STATUS_RESET_DELAY_MS = 2_200L
        private val EPERM_RETRY_DELAYS_MS = longArrayOf(75L, 150L, 250L, 400L)

        const val ACTION_WIDGET_WAKE = "com.bechma.devicedeck.action.WIDGET_WAKE"
        const val EXTRA_APP_WIDGET_ID = "com.bechma.devicedeck.extra.APP_WIDGET_ID"
        const val EXTRA_DEVICE_ID = "com.bechma.devicedeck.extra.DEVICE_ID"
        const val EXTRA_REQUEST_ID = "com.bechma.devicedeck.extra.REQUEST_ID"

        fun createWakeIntent(
            context: Context,
            appWidgetId: Int,
            deviceId: String,
            requestId: String?,
        ): Intent = Intent(context, WakeWidgetService::class.java).apply {
            action = ACTION_WIDGET_WAKE
            data = Uri.parse("devicedeck://widget/$appWidgetId")
            putExtra(EXTRA_APP_WIDGET_ID, appWidgetId)
            putExtra(EXTRA_DEVICE_ID, deviceId)
            if (!requestId.isNullOrBlank()) {
                putExtra(EXTRA_REQUEST_ID, requestId)
            }
        }
    }
}
