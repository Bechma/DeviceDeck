package com.bechma.devicedeck

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

object LocalNetworkPermission {
    const val MISSING_MESSAGE: String =
        "DeviceDeck needs the Local Network permission on Android 17+ to send Wake-on-LAN packets. Open DeviceDeck and grant Local Network access."

    fun isRequired(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN

    fun isGranted(context: Context): Boolean {
        if (!isRequired()) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_LOCAL_NETWORK,
        ) == PackageManager.PERMISSION_GRANTED
    }
}
