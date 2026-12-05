package com.spindle.vinyl.widget

import androidx.glance.appwidget.GlanceAppWidget

/** Hosts [TurntableWidget]; declared in the manifest with @xml/widget_turntable_info. */
class TurntableWidgetReceiver : SpindleWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TurntableWidget()
}
