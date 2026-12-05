package com.spindle.vinyl.widget

import androidx.glance.appwidget.GlanceAppWidget

/** Hosts [BarWidget]; declared in the manifest with @xml/widget_bar_info. */
class BarWidgetReceiver : SpindleWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BarWidget()
}
