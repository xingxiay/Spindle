package com.spindle.vinyl.ui.player

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.ui.burnin.LocalBurnIn
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.Tabular
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.formatTime
import kotlinx.coroutines.delay
import kotlin.math.max

/** How often the elapsed and remaining times may change: twice a second, so none is skipped */
private const val TEXT_TICK_MS = 500L

/** SystemClock.elapsedRealtime(), refreshed every [intervalMs] while [running]. Read it in draw lambdas. */
@Composable
fun rememberPlaybackClock(running: Boolean, intervalMs: Long): State<Long> {
    val clock = remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(running, intervalMs) {
        clock.longValue = SystemClock.elapsedRealtime()
        while (running) {
            delay(intervalMs)
            withFrameMillis { clock.longValue = SystemClock.elapsedRealtime() }
        }
    }
    return clock
}

/**
 *  A glass seek bar: thin at rest, thickening under the finger. Elapsed and remaining time
 *  below. Read-only when the player can't seek; an indeterminate shimmer while buffering.
 */
@Composable
fun SeekBar(
    nowPlaying: NowPlaying,
    scrubPreview: Long?,
    haptics: Haptics,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ambient = LocalAmbient.current
    val duration = nowPlaying.track.durationMs
    val seekable = nowPlaying.capabilities.canSeek && duration > 0
    val buffering = nowPlaying.playback.buffering
    //Tick when the playhead has moved a pixel, but no more than four times a second
    var widthPx by remember { mutableIntStateOf(0) }
    val tick = if (duration > 0 && widthPx > 0) max(duration / widthPx, 250L) else 250L
    val clock = rememberPlaybackClock(nowPlaying.playback.isPlaying, tick)
    //The times count in seconds: on a long track the bar's tick (a pixel) is several, so they get their
    //own clock, while they can be seen (burn-in protection fades them out when idle)
    val timesShown = LocalBurnIn.current?.chromeHidden != true
    val textClock = rememberPlaybackClock(nowPlaying.playback.isPlaying && tick > TEXT_TICK_MS && timesShown, TEXT_TICK_MS)
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val np by rememberUpdatedState(nowPlaying)
    val preview by rememberUpdatedState(scrubPreview)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val position: () -> Long = {
        dragFraction?.let { (it * duration).toLong() } ?: preview ?: np.positionAt(clock.value)
    }
    //Whichever clock ticked last: the text's own one only runs when the bar's is too slow for it
    val textPosition: () -> Long = {
        dragFraction?.let { (it * duration).toLong() } ?: preview ?: np.positionAt(max(clock.value, textClock.value))
    }
    val seconds by remember(duration) { derivedStateOf { textPosition() / 1000 } }
    val thick by animateFloatAsState(if (dragFraction != null || scrubPreview != null) 1f else 0f, spring(stiffness = 500f), label = "thick")
    val shimmer = if (buffering) {
        val t = rememberInfiniteTransition(label = "shimmer")
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "shimmerX")
    } else null

    val desc = stringResource(R.string.ui_cd_seek)
    val stateText = stringResource(R.string.ui_time_of, formatTime(seconds * 1000), formatTime(duration))
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .semantics {
                    contentDescription = desc
                    stateDescription = stateText
                    if (duration > 0) {
                        progressBarRangeInfo = ProgressBarRangeInfo((seconds * 1000f / duration).coerceIn(0f, 1f), 0f..1f)
                    }
                    if (seekable) {
                        setProgress { f ->
                            onSeek((f.coerceIn(0f, 1f) * duration).toLong()); true
                        }
                    }
                }
                .then(
                    //Another song restarts it too: a drag never carries over into the next song
                    if (!seekable) Modifier else Modifier.pointerInput(duration, rtl, nowPlaying.track.key) {
                        fun fractionAt(x: Float): Float {
                            val f = (x / size.width).coerceIn(0f, 1f)
                            return if (rtl) 1f - f else f
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            dragFraction = fractionAt(down.position.x)
                            haptics.threshold()
                            try {
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!c.pressed) break
                                    dragFraction = fractionAt(c.position.x)
                                    c.consume()
                                }
                                dragFraction?.let { onSeek((it * duration).toLong()) }
                                haptics.confirm()
                            } finally {
                                //Also when cancelled (a new song, seeking no longer allowed): don't leave the bar held
                                dragFraction = null
                            }
                        }
                    }
                )
                .onSizeChanged { widthPx = it.width }
                //Its own layer: redrawing the bar re-records neither the panel nor the glass around it
                .graphicsLayer {}
                .drawWithCache {
                    val h = (5.dp + 5.dp * thick).toPx()
                    val y = size.height / 2f - h / 2f
                    val r = CornerRadius(h / 2f)
                    //Track: a sliver of glass
                    val track = ambient.content.copy(alpha = if (ambient.dark) 0.16f else 0.14f)
                    val trackShine = Color.White.copy(alpha = if (ambient.dark) 0.06f else 0.4f)
                    val accent = ambient.accent
                    //Rebuilt at most once a clock tick: the position is read here, not per frame
                    val w = if (duration > 0) (size.width * (position().toFloat() / duration).coerceIn(0f, 1f)).coerceAtLeast(h) else 0f
                    val x0 = if (rtl) size.width - w else 0f
                    val fillBrush = Brush.horizontalGradient(
                        listOf(accent.copy(alpha = 0.75f), accent),
                        startX = if (rtl) size.width else 0f, endX = if (rtl) size.width - w else w,
                    )
                    //A soft glow at the playhead
                    val head = Offset(if (rtl) size.width - w + h / 2f else w - h / 2f, size.height / 2f)
                    val glow = Brush.radialGradient(listOf(accent.copy(alpha = 0.45f), Color.Transparent), center = head, radius = h * 2.6f)
                    val knob = 3.dp.toPx() + 4.dp.toPx() * thick
                    //Centred on x = 0 and moved while drawing, so the sweep needs no new brush per frame
                    val sheen = Brush.horizontalGradient(
                        listOf(Color.Transparent, ambient.content.copy(alpha = 0.35f), Color.Transparent),
                        startX = -size.width * 0.2f, endX = size.width * 0.2f,
                    )
                    onDrawBehind {
                        drawRoundRect(track, Offset(0f, y), Size(size.width, h), r)
                        drawRoundRect(trackShine, Offset(0f, y), Size(size.width, h / 2f), r)
                        if (duration > 0) {
                            drawRoundRect(fillBrush, Offset(x0, y), Size(w, h), r, alpha = if (seekable) 1f else 0.75f)
                            drawCircle(glow, radius = h * 2.6f, center = head)
                            if (seekable) {
                                drawCircle(Color.Black.copy(alpha = 0.25f), knob + 1.dp.toPx(), head + Offset(0f, 1.dp.toPx()))
                                drawCircle(Color.White, knob, head)
                            }
                        }
                        shimmer?.let { s ->
                            val sx = (s.value * 1.6f - 0.3f) * size.width
                            translate(left = sx) {
                                drawRoundRect(sheen, Offset(-sx, y), Size(size.width, h), r)
                            }
                        }
                    }
                }
        )
        Row(Modifier.fillMaxWidth().offset(y = (-4).dp)) {
            val style = MaterialTheme.typography.labelMedium.merge(Tabular)
            Text(
                if (buffering) stringResource(R.string.ui_buffering) else formatTime(seconds * 1000),
                style = style,
                color = ambient.contentVariant,
            )
            Spacer(Modifier.weight(1f))
            if (duration > 0) {
                Text("−" + formatTime(duration - seconds * 1000), style = style, color = ambient.contentVariant)
            }
        }
    }
}
