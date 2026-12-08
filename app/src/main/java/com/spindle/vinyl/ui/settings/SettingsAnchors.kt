package com.spindle.vinyl.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.ui.theme.LocalAmbient
import kotlinx.coroutines.delay

/**
 *  Where one settings page's rows are, so a search result can scroll to its row and light it up.
 *  Rows register through [settingAnchor]; [content] is the page's scrolled column.
 */
@Stable
internal class SettingsFocus {
    /** The row being lit up, and how brightly (0..1); read in the draw phase only */
    var target: SettingItem? by mutableStateOf(null)
    val glow = Animatable(0f)
    var content: LayoutCoordinates? = null
    val rows = HashMap<SettingItem, LayoutCoordinates>()

    /** [item]'s top within the page's content, if it is on the page now */
    fun topOf(item: SettingItem): Float? {
        val root = content ?: return null
        val row = rows[item] ?: return null
        if (!root.isAttached || !row.isAttached) return null
        return root.localPositionOf(row, Offset.Zero).y
    }
}

internal val LocalSettingsFocus = compositionLocalOf<SettingsFocus?> { null }

/** Marks the row for [item]: search can scroll here, and it glows while it is the result picked */
@Composable
internal fun Modifier.settingAnchor(item: SettingItem): Modifier {
    val focus = LocalSettingsFocus.current ?: return this
    val accent = LocalAmbient.current.accent
    val outset = with(LocalDensity.current) { 8.dp.toPx() }
    return this
        .onPlaced { focus.rows[item] = it }
        .drawBehind {
            if (focus.target == item) {
                val a = focus.glow.value
                if (a > 0f) {
                    drawRoundRect(
                        accent.copy(alpha = 0.22f * a),
                        topLeft = Offset(-outset, -outset / 2),
                        size = Size(size.width + 2 * outset, size.height + outset),
                        cornerRadius = CornerRadius(16.dp.toPx()),
                    )
                }
            }
        }
}

/** A group of rows that search treats as one option (a title and its slider, say) */
@Composable
internal fun Anchored(item: SettingItem, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.settingAnchor(item), content = content)
}

/**
 *  Once [target]'s row (or, while that is hidden, the row it shows with) is laid out: scroll it
 *  to just under the title bar and pulse its glow twice, then [onDone].
 */
@Composable
internal fun RevealSetting(focus: SettingsFocus, scroll: ScrollState, target: SettingItem?, onDone: () -> Unit) {
    val margin = with(LocalDensity.current) { 16.dp.toPx() }
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        //Let the page slide in first
        delay(220)
        var item: SettingItem? = null
        var top: Float? = null
        //A few frames for the page to lay out
        for (frame in 0 until 30) {
            top = focus.topOf(target)
            if (top != null) {
                item = target
                break
            }
            withFrameNanos { }
        }
        if (top == null) target.shownWith?.let { w -> focus.topOf(w)?.let { top = it; item = w } }
        val y = top
        if (y == null || item == null) {
            onDone()
            return@LaunchedEffect
        }
        focus.target = item
        scroll.animateScrollTo((y - margin).toInt().coerceAtLeast(0))
        repeat(2) {
            focus.glow.animateTo(1f, tween(260))
            focus.glow.animateTo(0.25f, tween(380))
        }
        focus.glow.animateTo(0f, tween(600))
        focus.target = null
        onDone()
    }
}
