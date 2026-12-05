package com.spindle.vinyl.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 *  Base of every Spindle widget receiver. Tells [WidgetSync] when a widget of this kind is placed
 *  first or removed last, as it only persists state while some Spindle widget is placed.
 *
 *  Debug builds only: `am broadcast -n <pkg>/<receiver> -a com.spindle.vinyl.widget.DEBUG_PIN`
 *  asks the launcher to pin one (the app must be in the foreground, e.g. MainActivity open).
 */
abstract class SpindleWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetSync.onPlacementChanged(true)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetSync.onPlacementChanged(false)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_DEBUG_PIN) {
            if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                try {
                    val ok = AppWidgetManager.getInstance(context)
                        .requestPinAppWidget(ComponentName(context, javaClass), null, null)
                    Log.i(TAG, "Pin ${javaClass.simpleName}: $ok")
                } catch (e: Exception) {
                    Log.w(TAG, "Pin ${javaClass.simpleName} failed", e)
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    private companion object {
        const val TAG = "SpindleWidget"
        const val ACTION_DEBUG_PIN = "com.spindle.vinyl.widget.DEBUG_PIN"
    }
}
