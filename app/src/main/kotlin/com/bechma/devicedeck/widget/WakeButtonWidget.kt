package com.bechma.devicedeck.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.bechma.devicedeck.R
import com.bechma.devicedeck.appContainer
import com.bechma.devicedeck.domain.RequestExecutionResult
import kotlinx.coroutines.delay

object WakeWidgetStateKeys {
    val DEVICE_ID = stringPreferencesKey("device_id")
    val REQUEST_ID = stringPreferencesKey("request_id")
    val DEVICE_NAME = stringPreferencesKey("device_name")
    val STATUS_TEXT = stringPreferencesKey("status_text")
    val STATUS_IS_ERROR = booleanPreferencesKey("status_is_error")
}

private val PARAM_DEVICE_ID = ActionParameters.Key<String>("device_id")
private val PARAM_REQUEST_ID = ActionParameters.Key<String>("request_id")

class WakeButtonWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)

        provideContent {
            val prefs = currentState<Preferences>()
            val deviceId = prefs[WakeWidgetStateKeys.DEVICE_ID]
            val requestId = prefs[WakeWidgetStateKeys.REQUEST_ID]
            val deviceName = prefs[WakeWidgetStateKeys.DEVICE_NAME]
            val statusText = prefs[WakeWidgetStateKeys.STATUS_TEXT]
            val statusIsError = prefs[WakeWidgetStateKeys.STATUS_IS_ERROR] ?: false

            GlanceTheme {
                WakeButtonContent(
                    context = context,
                    appWidgetId = appWidgetId,
                    deviceId = deviceId,
                    requestId = requestId,
                    deviceName = deviceName,
                    statusText = statusText,
                    statusIsError = statusIsError,
                )
            }
        }
    }
}

@Composable
private fun WakeButtonContent(
    context: Context,
    appWidgetId: Int,
    deviceId: String?,
    requestId: String?,
    deviceName: String?,
    statusText: String?,
    statusIsError: Boolean,
) {
    val isConfigured = !deviceId.isNullOrBlank()
    val containerColor = when {
        statusText != null && statusIsError -> GlanceTheme.colors.errorContainer
        statusText != null -> GlanceTheme.colors.tertiaryContainer
        isConfigured -> GlanceTheme.colors.primaryContainer
        else -> GlanceTheme.colors.secondaryContainer
    }
    val contentColor = when {
        statusText != null && statusIsError -> GlanceTheme.colors.onErrorContainer
        statusText != null -> GlanceTheme.colors.onTertiaryContainer
        isConfigured -> GlanceTheme.colors.onPrimaryContainer
        else -> GlanceTheme.colors.onSecondaryContainer
    }

    val clickAction = if (isConfigured) {
        val wakeIntent = WakeWidgetService.createWakeIntent(
            context = context,
            appWidgetId = appWidgetId,
            deviceId = deviceId,
            requestId = requestId,
        )
        actionStartService(
            intent = wakeIntent,
            isForegroundService = true,
        )
    } else {
        val configIntent = Intent(context, WidgetConfigActivity::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_CONFIGURE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        actionStartActivity(configIntent)
    }

    val label = when {
        statusText != null -> statusText
        !deviceName.isNullOrBlank() -> deviceName
        else -> "Setup"
    }

    val widgetSize = LocalSize.current
    val diameter = if (widgetSize.width > 0.dp && widgetSize.height > 0.dp) {
        minOf(widgetSize.width, widgetSize.height).coerceAtLeast(48.dp)
    } else {
        64.dp
    }

    Box(
        modifier = GlanceModifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = GlanceModifier
                .size(diameter)
                .cornerRadius(diameter / 2)
                .background(containerColor)
                .clickable(clickAction)
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_power),
                    contentDescription = if (isConfigured) "Wake $label" else "Configure Wake button",
                    colorFilter = ColorFilter.tint(contentColor),
                    modifier = GlanceModifier.size(24.dp),
                )
                Spacer(GlanceModifier.height(1.dp))
                Text(
                    text = label,
                    maxLines = 1,
                    style = TextStyle(
                        color = contentColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    ),
                )
            }
        }
    }
}

class SendWakeOnLanAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val deviceId = parameters[PARAM_DEVICE_ID] ?: return
        val requestId = parameters[PARAM_REQUEST_ID]
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)

        val startedForegroundService = runCatching {
            val wakeIntent = WakeWidgetService.createWakeIntent(
                context = context,
                appWidgetId = appWidgetId,
                deviceId = deviceId,
                requestId = requestId,
            )
            ContextCompat.startForegroundService(context, wakeIntent)
        }.onFailure { error ->
            Log.w("DeviceDeckWoL", "Fallback FGS start from legacy widget action failed", error)
        }.isSuccess

        if (startedForegroundService) {
            WakeButtonWidget().update(context, glanceId)
            return
        }

        val repository = context.appContainer.deviceRepository
        val device = repository.findDeviceById(deviceId)
        val result = repository.sendRequest(deviceId = deviceId, requestId = requestId)

        val (status, isError) = when (result) {
            is RequestExecutionResult.Success -> "Sent!" to false
            is RequestExecutionResult.Failure -> {
                Log.w("DeviceDeckWoL", "Legacy widget wake failed: ${result.message}", result.cause)
                "Failed" to true
            }
        }

        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                if (device != null) {
                    this[WakeWidgetStateKeys.DEVICE_NAME] = device.name
                }
                this[WakeWidgetStateKeys.STATUS_TEXT] = status
                this[WakeWidgetStateKeys.STATUS_IS_ERROR] = isError
            }
        }
        WakeButtonWidget().update(context, glanceId)

        delay(2_200L)

        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                remove(WakeWidgetStateKeys.STATUS_TEXT)
                remove(WakeWidgetStateKeys.STATUS_IS_ERROR)
            }
        }
        WakeButtonWidget().update(context, glanceId)
    }
}
