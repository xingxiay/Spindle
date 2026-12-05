package com.spindle.vinyl.floating

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** "Display over other apps", which the floating lyrics need. */
object OverlayPermission {
    fun isGranted(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** The intent to this app's page of the permission's settings, for an activity or a PendingIntent. */
    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens [settingsIntent], or the list of all apps where a device has no per-app page. */
    fun openSettings(context: Context) {
        for (intent in listOf(settingsIntent(context), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            try {
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
    }
}
