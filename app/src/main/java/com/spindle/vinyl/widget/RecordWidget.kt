package com.spindle.vinyl.widget

import android.content.Context
import android.view.View
import android.widget.RemoteViews
import androidx.glance.GlanceId
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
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
 *  Just the record (widget_record.xml): the disc with its art label, transparent around it, spinning
 *  while it plays. The whole widget is the play/pause button; a small glyph on the label says what a
 *  tap will do while it isn't visibly spinning. Without notification access a tap opens the app.
 *  Two layouts (1x1 with a smaller hint, 2x2 and up) sharing one bitmap of about 0.75 MB at the cap.
 */
class RecordWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(TINY, NORMAL))

    override val stateDefinition: GlanceStateDefinition<*> = WidgetModelState

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = withContext(Dispatchers.IO) { WidgetStore.get(context) }
        provideContent {
            val context = LocalContext.current
            val layout = if (LocalSize.current.width < NORMAL.width) R.layout.widget_record_tiny else R.layout.widget_record
            WidgetFrame(views(context, WidgetBinder(context, currentState()), layout, store), background = null)
        }
    }

    private fun views(context: Context, b: WidgetBinder, layout: Int, store: WidgetStore): RemoteViews {
        val s = b.s
        return RemoteViews(context.packageName, layout).apply {
            val art = store.art(s)
            val size = b.px(DISC_DP, DISC_MAX_PX)
            setImageViewBitmap(R.id.widget_disc, WidgetBinder.withArtOrPlain(art) { VinylArt.disc(it, s.artKey, s.palette, b.m.look.discStyle, size, s.angle) })
            SpinLayer.apply(this, b.spinning, b.m.look.rpm)

            val action = b.playAction()
            if (action == null) {
                //The play branch may have disabled the root on an earlier update: opening the app must work
                setBoolean(R.id.widget_root, "setEnabled", true)
                setOnClickPendingIntent(R.id.widget_root, b.openApp())
                setContentDescription(R.id.widget_root, context.getString(R.string.widget_access_title))
            } else {
                b.playClick(this, R.id.widget_root, action.first, action.second)
            }
            // The hint: "play" while stopped; "pause" only if playing without the spin to show it
            val hint = !b.playing || !b.spinning
            setViewVisibility(R.id.widget_badge, if (hint) View.VISIBLE else View.GONE)
            setImageViewResource(R.id.widget_badge_icon, if (b.playing) R.drawable.widget_ic_pause else R.drawable.widget_ic_play)
        }
    }

    private companion object {
        val TINY = DpSize(40.dp, 40.dp)
        val NORMAL = DpSize(100.dp, 100.dp)

        /** One size for both layouts, so they share the bitmap. */
        const val DISC_DP = 170f
        const val DISC_MAX_PX = 440
    }
}
