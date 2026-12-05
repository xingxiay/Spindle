package com.spindle.vinyl.widget

import androidx.glance.appwidget.GlanceAppWidget

/** Every kind of Spindle home screen widget; [WidgetSync] keeps all of them current. */
internal object SpindleWidgets {
    val all: List<GlanceAppWidget> get() = listOf(VinylWidget(), TurntableWidget(), RecordWidget(), BarWidget())
}
