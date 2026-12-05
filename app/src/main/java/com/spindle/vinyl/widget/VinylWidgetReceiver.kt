package com.spindle.vinyl.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget

/**
 *  Hosts [VinylWidget], the "Sleeve" widget; declared in the manifest with @xml/vinyl_widget_info.
 *  See [SpindleWidgetReceiver] for what every Spindle widget receiver shares.
 */
class VinylWidgetReceiver : SpindleWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = VinylWidget()
}
