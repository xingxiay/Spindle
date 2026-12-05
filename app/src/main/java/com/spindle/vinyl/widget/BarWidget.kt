package com.spindle.vinyl.widget

import android.content.Context
import android.widget.RemoteViews
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.state.GlanceStateDefinition
import com.spindle.vinyl.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 *  A compact 4x1 strip (widget_bar.xml): a small spinning record, "title · artist" on one line,
 *  previous / play-pause / next, on the album-tinted card. One small bitmap (~0.1 MB).
 */
class BarWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single

    override val stateDefinition: GlanceStateDefinition<*> = WidgetModelState

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = withContext(Dispatchers.IO) { WidgetStore.get(context) }
        provideContent {
            val context = LocalContext.current
            val b = WidgetBinder(context, currentState())
            WidgetFrame(views(context, b, store), b.scheme.background)
        }
    }

    private fun views(context: Context, b: WidgetBinder, store: WidgetStore): RemoteViews {
        val s = b.s
        return RemoteViews(context.packageName, R.layout.widget_bar).apply {
            setOnClickPendingIntent(R.id.widget_root, b.openApp())
            val art = store.art(s)
            val size = b.px(DISC_DP, DISC_MAX_PX)
            setImageViewBitmap(R.id.widget_disc, WidgetBinder.withArtOrPlain(art) { VinylArt.disc(it, s.artKey, s.palette, b.m.look.discStyle, size, s.angle) })
            SpinLayer.apply(this, b.spinning, b.m.look.rpm)

            val t = b.text()
            b.setText(this, R.id.widget_title, t.title)
            b.setText(this, R.id.widget_subtitle, if (t.subtitle.isEmpty()) "" else "  ·  ${t.subtitle}")
            b.textColor(this, R.id.widget_title, b.scheme.content)
            b.textColor(this, R.id.widget_subtitle, b.scheme.contentVariant)
            b.bindPlay(this)
            b.bindSides(this)
        }
    }

    private companion object {
        const val DISC_DP = 48f
        const val DISC_MAX_PX = 168
    }
}
