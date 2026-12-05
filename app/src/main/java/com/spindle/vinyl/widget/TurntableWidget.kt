package com.spindle.vinyl.widget

import android.content.Context
import android.view.View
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
import com.spindle.vinyl.core.Rpm
import com.spindle.vinyl.core.Skin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 *  A record player seen from above (widget_turntable.xml): a wood / metal / ivory plinth (after the
 *  app's skin), the platter with the record - its art label spinning while it plays - the tonearm
 *  parked on its rest or lowered onto the record, and a control strip along the front: start/stop key
 *  with an LED, the speed selector showing the setting, the track, previous / next.
 *  Idle the platter is bare (no record) with the arm parked.
 *
 *  Everything but the record is packaged (vectors, a texture), so the only bitmap is the record layer,
 *  shared by all sizes: about 1 MB at the cap.
 */
class TurntableWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(COMPACT, MEDIUM, FULL))

    override val stateDefinition: GlanceStateDefinition<*> = WidgetModelState

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = withContext(Dispatchers.IO) { WidgetStore.get(context) }
        provideContent {
            val m = currentState<WidgetModel>()
            val size = LocalSize.current
            val variant = when {
                size.width >= FULL.width && size.height >= FULL.height -> Variant.Full
                size.width >= MEDIUM.width && size.height >= MEDIUM.height -> Variant.Medium
                else -> Variant.Compact
            }
            val context = LocalContext.current
            WidgetFrame(views(context, WidgetBinder(context, m), variant, store), background = null)
        }
    }

    private enum class Variant { Compact, Medium, Full }

    /** The plinth's material, its control strip and the ink printed on it. */
    private data class Plinth(val texture: Int, val panel: Int, val title: Int, val subtitle: Int)

    private fun plinth(skin: Skin) = when (skin) {
        Skin.Ivory -> Plinth(R.drawable.widget_plinth_ivory, R.drawable.widget_tt_panel_light, 0xFF2B241D.toInt(), 0xC22B241D.toInt())
        Skin.Noir, Skin.Aurora, Skin.Neon ->
            Plinth(R.drawable.widget_plinth_graphite, R.drawable.widget_tt_panel, 0xFFF2F2F5.toInt(), 0xB8E6E6EA.toInt())
        Skin.Album, Skin.Walnut -> Plinth(R.drawable.widget_plinth_walnut, R.drawable.widget_tt_panel, 0xFFF7ECDC.toInt(), 0xC7F2E2CB.toInt())
    }

    private fun views(context: Context, b: WidgetBinder, variant: Variant, store: WidgetStore): RemoteViews {
        val s = b.s
        val look = b.m.look
        val plinth = plinth(look.skin)
        return RemoteViews(context.packageName, R.layout.widget_turntable).apply {
            setOnClickPendingIntent(R.id.widget_root, b.openApp())
            setImageViewResource(R.id.widget_tt_plinth, plinth.texture)
            setInt(R.id.widget_tt_panel, "setBackgroundResource", plinth.panel)

            // Deck: no record on the platter until there is a track
            if (s.hasTrack) {
                val art = store.art(s)
                val height = b.px(RECORD_DP, RECORD_MAX_PX)
                val record = WidgetBinder.withArtOrPlain(art) { VinylArt.turntableRecord(it, s.artKey, s.palette, look.discStyle, height, s.angle) }
                setImageViewBitmap(R.id.widget_record, record)
                setViewVisibility(R.id.widget_record, View.VISIBLE)
            } else {
                setViewVisibility(R.id.widget_record, View.GONE)
            }
            SpinLayer.apply(this, b.spinning, look.rpm)
            setImageViewResource(R.id.widget_tt_arm, if (b.playing) R.drawable.widget_tt_arm_play else R.drawable.widget_tt_arm_rest)

            // Start / stop key with its LED
            val action = b.playAction()
            if (action == null) {
                setViewVisibility(R.id.widget_play, View.GONE)
            } else {
                setViewVisibility(R.id.widget_play, View.VISIBLE)
                setImageViewResource(R.id.widget_play_icon, if (b.playing) R.drawable.widget_ic_pause else R.drawable.widget_ic_play)
                setImageViewResource(R.id.widget_tt_led, if (b.playing) R.drawable.widget_tt_led_on else R.drawable.widget_tt_led_off)
                setInt(R.id.widget_play_icon, "setImageAlpha", if (action.second) 255 else WidgetBinder.DISABLED_ALPHA)
                b.playClick(this, R.id.widget_play, action.first, action.second)
            }
            b.bindSides(this, tinted = false)

            // Speed selector: the platter speed from the settings, lit
            setViewVisibility(R.id.widget_tt_rpm, if (variant == Variant.Full && s.mode != SurfaceState.Mode.NoAccess) View.VISIBLE else View.GONE)
            for ((rpm, id) in listOf(Rpm.R33 to R.id.widget_rpm_33, Rpm.R45 to R.id.widget_rpm_45, Rpm.R78 to R.id.widget_rpm_78)) {
                setTextColor(id, if (rpm == look.rpm) RPM_LIT else RPM_DIM)
            }

            // The track, printed on the strip; compact sizes only have room for it without a track
            val showText = variant != Variant.Compact || !s.hasTrack
            setViewVisibility(R.id.widget_text, if (showText) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.widget_tt_gap, if (showText) View.GONE else View.VISIBLE)
            val t = b.text()
            b.setText(this, R.id.widget_title, t.title)
            b.setText(this, R.id.widget_subtitle, t.subtitle)
            setTextColor(R.id.widget_title, plinth.title)
            setTextColor(R.id.widget_subtitle, plinth.subtitle)
            // Compact and idle there is little room: one line of title
            setInt(R.id.widget_subtitle, "setMaxLines", if (variant == Variant.Compact) 2 else 1)
        }
    }

    internal companion object {
        val COMPACT = DpSize(120.dp, 120.dp)
        val MEDIUM = DpSize(230.dp, 200.dp)
        val FULL = DpSize(320.dp, 200.dp)

        /** Rendered height of the record layer (1.18 : 1 composition). */
        const val RECORD_DP = 260f
        const val RECORD_MAX_PX = 460

        const val RPM_LIT = 0xFFFFB45C.toInt()
        const val RPM_DIM = 0x66FFFFFF
    }
}
