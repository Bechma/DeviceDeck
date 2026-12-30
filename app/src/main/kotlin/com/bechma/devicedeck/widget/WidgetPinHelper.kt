package com.bechma.devicedeck.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

object WidgetPinHelper {
    fun requestPinWakeWidget(
        context: Context,
        deviceId: String,
        requestId: String,
    ): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        if (!manager.isRequestPinAppWidgetSupported) return false

        val provider = ComponentName(context, WakeButtonWidgetReceiver::class.java)
        val callbackIntent = Intent(context, WidgetPinnedReceiver::class.java).apply {
            putExtra(WidgetPinnedReceiver.EXTRA_DEVICE_ID, deviceId)
            putExtra(WidgetPinnedReceiver.EXTRA_REQUEST_ID, requestId)
        }
        val successCallback = PendingIntent.getBroadcast(
            context,
            "$deviceId:$requestId".hashCode(),
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        return manager.requestPinAppWidget(provider, null, successCallback)
    }
}
