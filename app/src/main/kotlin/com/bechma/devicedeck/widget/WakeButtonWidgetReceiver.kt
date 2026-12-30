package com.bechma.devicedeck.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.bechma.devicedeck.appContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WakeButtonWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WakeButtonWidget()
}

class WidgetPinnedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        val deviceId = intent.getStringExtra(EXTRA_DEVICE_ID)
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || deviceId.isNullOrBlank()) {
            return
        }

        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val device = context.appContainer.deviceRepository.findDeviceById(deviceId)
                val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId)
                updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                    prefs.toMutablePreferences().apply {
                        this[WakeWidgetStateKeys.DEVICE_ID] = deviceId
                        if (!requestId.isNullOrBlank()) {
                            this[WakeWidgetStateKeys.REQUEST_ID] = requestId
                        } else {
                            remove(WakeWidgetStateKeys.REQUEST_ID)
                        }
                        this[WakeWidgetStateKeys.DEVICE_NAME] = device?.name ?: "Wake"
                        remove(WakeWidgetStateKeys.STATUS_TEXT)
                        remove(WakeWidgetStateKeys.STATUS_IS_ERROR)
                    }
                }
                WakeButtonWidget().update(context, glanceId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_DEVICE_ID = "com.bechma.devicedeck.extra.DEVICE_ID"
        const val EXTRA_REQUEST_ID = "com.bechma.devicedeck.extra.REQUEST_ID"
    }
}
