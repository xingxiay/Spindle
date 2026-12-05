package com.spindle.vinyl.widget

import android.content.Context
import android.widget.RemoteViews
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.state.GlanceStateDefinition
import com.spindle.vinyl.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 *  The "Sleeve" widget: the album sleeve with the record sliding half out of it, spinning while it
 *  plays. Three responsive layouts:
 *  - small (2x2): the sleeve over a title line and a play button
 *  - wide (4x2, the default): sleeve | app, title, artist, previous / play-pause / next
 *  - large (4x3+): a big sleeve, track info, elapsed / total time with a live clock, big controls
 *  All three share the same two bitmaps (record and sleeve layers), so the RemoteViews carry them once.
 *  It renders [WidgetModelState] - [WidgetStore], kept current by [WidgetSync] - so it is right after
 *  process death. Nothing in it moves with the playback position except the self-ticking Chronometer.
 */
class VinylWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE, LARGE))

    override val stateDefinition: GlanceStateDefinition<*> = WidgetModelState

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = withContext(Dispatchers.IO) { WidgetStore.get(context) }
        provideContent {
            val m = currentState<WidgetModel>()
            val b = WidgetBinder(LocalContext.current, m)
            val size = LocalSize.current
            val layout = when {
                size.width >= LARGE.width && size.height >= LARGE.height -> R.layout.widget_sleeve_large
                size.width >= WIDE.width -> R.layout.widget_sleeve_wide
                else -> R.layout.widget_sleeve_small
            }
            WidgetFrame(views(LocalContext.current, b, layout, store), b.scheme.background)
        }
    }

    private fun views(context: Context, b: WidgetBinder, layout: Int, store: WidgetStore): RemoteViews {
        val s = b.s
        val art = store.art(s)
        // One size for every layout, so the three responsive variants share the same bitmaps
        val height = b.px(SLEEVE_DP, SLEEVE_MAX_PX)
        return RemoteViews(context.packageName, layout).apply {
            setOnClickPendingIntent(R.id.widget_root, b.openApp())
            val record = WidgetBinder.withArtOrPlain(art) { VinylArt.sleeveRecord(it, s.artKey, s.palette, b.m.look.discStyle, height, s.angle) }
            val sleeve = WidgetBinder.withArtOrPlain(art) { VinylArt.sleeveCover(it, s.artKey, s.palette, height) }
            setImageViewBitmap(R.id.widget_record, record)
            setImageViewBitmap(R.id.widget_sleeve, sleeve)
            SpinLayer.apply(this, b.spinning, b.m.look.rpm)
            when (layout) {
                R.layout.widget_sleeve_small -> {
                    b.bindText(this, eyebrow = false)
                    b.bindPlay(this)
                }
                R.layout.widget_sleeve_wide -> {
                    b.bindText(this)
                    b.bindPlay(this)
                    b.bindSides(this)
                }
                else -> {
                    b.bindText(this)
                    b.bindTime(this)
                    b.bindPlay(this)
                    b.bindSides(this)
                }
            }
        }
    }

    internal companion object {
        val SMALL = DpSize(110.dp, 110.dp)
        val WIDE = DpSize(250.dp, 110.dp)
        val LARGE = DpSize(250.dp, 280.dp)

        /** Rendered height of the sleeve composition (1.4 : 1); two such layers = 1.6 MB at the cap. */
        const val SLEEVE_DP = 150f
        const val SLEEVE_MAX_PX = 380
    }
}
