package com.spindle.vinyl.ui.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class MusicApp(val packageName: String, val label: String)

/** App labels and icons, looked up off the main thread and cached. */
object Packages {
    private const val ICON_PX = 128
    private val icons = LruCache<String, ImageBitmap>(64)
    private val labels = LruCache<String, String>(128)
    private val actionIcons = LruCache<String, ImageBitmap>(48)

    fun cachedIcon(pkg: String): ImageBitmap? = icons.get(pkg)

    fun icon(context: Context, pkg: String): ImageBitmap? {
        icons.get(pkg)?.let { return it }
        return try {
            context.packageManager.getApplicationIcon(pkg).toBitmap(ICON_PX, ICON_PX).asImageBitmap()
                .also { icons.put(pkg, it) }
        } catch (_: Exception) {
            null
        }
    }

    fun label(context: Context, pkg: String): String {
        labels.get(pkg)?.let { return it }
        return try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().also { labels.put(pkg, it) }
        } catch (_: Exception) {
            pkg
        }
    }

    /** A player's custom action icon, loaded from that player's own resources. Null if it can't be. */
    fun actionIcon(context: Context, pkg: String, resId: Int): ImageBitmap? {
        if (resId == 0) return null
        val key = "$pkg/$resId"
        actionIcons.get(key)?.let { return it }
        return try {
            val res = context.packageManager.getResourcesForApplication(pkg)
            val d = ResourcesCompat.getDrawable(res, resId, null) ?: return null
            d.toBitmap(96, 96).asImageBitmap().also { actionIcons.put(key, it) }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** Music players the user can open: apps in the music category plus any media browser service. */
    fun musicApps(context: Context): List<MusicApp> {
        val pm = context.packageManager
        val pkgs = LinkedHashSet<String>()
        try {
            val music = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
            pm.queryIntentActivities(music, PackageManager.MATCH_ALL).forEach { pkgs += it.activityInfo.packageName }
            val music2 = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
            pm.queryIntentActivities(music2, PackageManager.MATCH_ALL).forEach { pkgs += it.activityInfo.packageName }
        } catch (_: Exception) {
        }
        try {
            pm.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0)
                .forEach { pkgs += it.serviceInfo.packageName }
        } catch (_: Exception) {
        }
        pkgs.remove(context.packageName)
        return pkgs
            .filter { pm.getLaunchIntentForPackage(it) != null }
            .map { MusicApp(it, label(context, it)) }
            .sortedBy { it.label.lowercase() }
    }

    fun launch(context: Context, pkg: String): Boolean = try {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        false
    }
}

@Composable
fun rememberAppIcon(pkg: String?): ImageBitmap? {
    val context = LocalContext.current
    val icon by produceState(pkg?.let { Packages.cachedIcon(it) }, pkg) {
        value = if (pkg == null) null else withContext(Dispatchers.IO) { Packages.icon(context, pkg) }
    }
    return icon
}

@Composable
fun rememberAppLabel(pkg: String, fallback: String? = null): String {
    val context = LocalContext.current
    val label by produceState(fallback ?: pkg, pkg) {
        value = withContext(Dispatchers.IO) { Packages.label(context, pkg) }
    }
    return label
}

@Composable
fun rememberActionIcon(pkg: String, resId: Int): ImageBitmap? {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, pkg, resId) {
        value = withContext(Dispatchers.IO) { Packages.actionIcon(context, pkg, resId) }
    }
    return icon
}
