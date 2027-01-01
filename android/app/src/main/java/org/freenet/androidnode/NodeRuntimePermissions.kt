package org.freenet.androidnode

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Only permissions required by the node and its Wi-Fi Direct radio. */
internal object NodeRuntimePermissions {
    fun missing(sdk: Int, granted: (String) -> Boolean): List<String> = buildList {
        if (sdk >= 33 && !granted(Manifest.permission.NEARBY_WIFI_DEVICES)) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            // Android 12+ requires requesting coarse and fine together.
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (sdk >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun missing(context: Context): List<String> = missing(Build.VERSION.SDK_INT) {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    const val REQUIRED_MESSAGE =
        "Allow Nearby Devices, precise foreground location, and notifications in Android app permissions to start Freenet. No GPS location is queried."
}
