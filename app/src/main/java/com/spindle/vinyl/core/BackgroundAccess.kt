package com.spindle.vinyl.core

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 *  Keeping Spindle alive in the background. The notification listener only reads what's playing
 *  while the process runs; many Android skins (EMUI, ColorOS, MIUI, OriginOS…) stop apps they
 *  think idle, and some won't start them again after a reboot without "auto-launch" allowed. Then
 *  the pinned card, the widgets and the floating lyrics stop following the music.
 *
 *  Two things help: leaving Spindle out of battery optimisation (standard Android, checkable), and
 *  the maker's own auto-launch / background switch (not readable by apps, so only opened here).
 */
object BackgroundAccess {
    /** Whose auto-launch settings the device has. */
    enum class Vendor { Huawei, Oppo, Xiaomi, Vivo, Samsung, Other }

    fun vendor(): Vendor {
        val names = setOf(Build.MANUFACTURER.lowercase(), Build.BRAND.lowercase())
        return when {
            names.any { it in setOf("huawei", "honor") } -> Vendor.Huawei
            names.any { it in setOf("oppo", "realme", "oneplus", "oplus") } -> Vendor.Oppo
            names.any { it in setOf("xiaomi", "redmi", "poco") } -> Vendor.Xiaomi
            names.any { it in setOf("vivo", "iqoo") } -> Vendor.Vivo
            names.any { it == "samsung" } -> Vendor.Samsung
            else -> Vendor.Other
        }
    }

    /** Battery optimisation leaves Spindle alone (Doze and app standby don't hold it back). */
    fun ignoringBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /**
     *  Asks to leave Spindle out of battery optimisation: the system's yes/no dialog where there is
     *  one, else the list of apps, else App info.
     */
    @SuppressLint("BatteryLife") // A media companion that must keep following the player is what this is for
    fun requestIgnoreBatteryOptimizations(context: Context) {
        open(
            context,
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            appInfo(context),
        )
    }

    /**
     *  The maker's auto-launch page, where there is a known one that other apps may open; App info
     *  otherwise. True when a maker's page opened (false: App info, or nothing).
     */
    fun openAutostart(context: Context): Boolean {
        val pages = when (vendor()) {
            Vendor.Huawei -> listOf(
                // Both answer this action (a chooser would come up): named outright
                component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity", "huawei.intent.action.HSM_STARTUPAPP_MANAGER"),
                component("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity", "huawei.intent.action.HSM_STARTUPAPP_MANAGER"),
                component("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
            )
            Vendor.Oppo -> listOf(
                component("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                component("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                component("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"),
                component("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            )
            Vendor.Xiaomi -> listOf(
                component("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            )
            Vendor.Vivo -> listOf(
                component("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                component("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
            )
            Vendor.Samsung -> listOf(
                component("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
                component("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
            )
            Vendor.Other -> emptyList()
        }
        for (intent in pages) if (start(context, intent)) return true
        start(context, appInfo(context))
        return false
    }

    fun openAppInfo(context: Context) {
        start(context, appInfo(context))
    }

    private fun appInfo(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    private fun component(pkg: String, cls: String, action: String? = null): Intent =
        (if (action != null) Intent(action) else Intent()).setComponent(ComponentName(pkg, cls))

    private fun open(context: Context, vararg intents: Intent) {
        for (intent in intents) if (start(context, intent)) return
    }

    /** Not exported, not there, or refused (SecurityException): false, and the next one is tried. */
    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        false
    }
}
