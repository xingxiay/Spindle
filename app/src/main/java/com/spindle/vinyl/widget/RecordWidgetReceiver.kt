package com.spindle.vinyl.widget

import androidx.glance.appwidget.GlanceAppWidget

/** Hosts [RecordWidget]; declared in the manifest with @xml/widget_record_info. */
class RecordWidgetReceiver : SpindleWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RecordWidget()
}
