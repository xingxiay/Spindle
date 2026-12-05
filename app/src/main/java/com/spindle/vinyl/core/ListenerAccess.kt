package com.spindle.vinyl.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import com.spindle.vinyl.media.VinylListenerService

object ListenerAccess {
    fun component(context: Context) = ComponentName(context, VinylListenerService::class.java)

    /** Notification Access is switched on for this app */
    fun isGranted(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    /** Opens the most specific settings screen for granting access to this listener. */
    fun openSettings(context: Context) {
        val specific = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
        } else null
        val general = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        for (intent in listOfNotNull(specific, general)) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
    }

    /** App info page: on Android 13+ sideloaded apps must "Allow restricted settings" there first. */
    fun openAppInfo(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    /**
     *  The hard way back when [requestRebind] isn't heard (some ROMs, Huawei's among them, leave a
     *  listener unbound while still "granted"): disabling and re-enabling the service component
     *  makes the system drop and bind it again, as toggling access in Settings does.
     */
    fun forceRebind(context: Context) {
        if (!isGranted(context)) return
        val pm = context.packageManager
        val c = component(context)
        try {
            pm.setComponentEnabledSetting(c, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            pm.setComponentEnabledSetting(c, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        } catch (_: Exception) {
        }
        requestRebind(context)
    }

    /** Ask the system to (re)bind the listener, e.g. after it was killed. Safe to call any time. */
    fun requestRebind(context: Context) {
        if (!isGranted(context)) return
        try {
            NotificationListenerService.requestRebind(component(context))
        } catch (_: Exception) {
        }
    }
}
