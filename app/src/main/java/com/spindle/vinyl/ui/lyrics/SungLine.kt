package com.spindle.vinyl.ui.lyrics

import android.os.SystemClock
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.core.LyricWord
import com.spindle.vinyl.core.NowPlaying

/** The part of the line still to come, against the sung part at full strength */
private const val UNSUNG_ALPHA = 0.4f

/**
 *  The line being sung, filled word by word as the source timed it (KRC, QRC, yrc). Only lines
 *  that carry real word timing come here; the rest light up whole. The position is read only
 *  while drawing, so following the song redraws this line and recomposes nothing.
 */
@Composable
internal fun SungLine(
    text: String,
    words: List<LyricWord>,
    nowPlaying: NowPlaying,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    var position by remember { mutableLongStateOf(nowPlaying.positionAt(SystemClock.elapsedRealtime()) + LYRIC_LEAD_MS) }
    LaunchedEffect(nowPlaying.playback, nowPlaying.track.key) {
        while (true) {
            position = nowPlaying.positionAt(SystemClock.elapsedRealtime()) + LYRIC_LEAD_MS
            if (!nowPlaying.playback.isPlaying) break
            withFrameMillis { }
        }
    }
    //Where each word starts in [text] (words' texts make it up exactly)
    val starts = remember(words) { words.runningFold(0) { at, w -> at + w.text.length } }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val feather = with(LocalDensity.current) { 14.dp.toPx() }
    Text(
        text,
        style = style,
        color = color,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = overflow,
        onTextLayout = { layout = it },
        modifier = modifier.drawWithContent {
            val l = layout ?: return@drawWithContent drawContent()
            val sung = sungChars(words, starts, position)
            drawText(l, color.copy(alpha = color.alpha * UNSUNG_ALPHA))
            if (sung <= 0f) return@drawWithContent
            for (k in 0 until l.lineCount) {
                val from = l.getLineStart(k)
                val to = l.getLineEnd(k, visibleEnd = true)
                if (sung <= from || to <= from) break
                val top = l.getLineTop(k)
                val bottom = l.getLineBottom(k)
                val left = l.getLineLeft(k)
                val right = l.getLineRight(k)
                if (sung >= to) {
                    clipRect(left = 0f, top = top, right = size.width, bottom = bottom) { drawText(l, color) }
                    continue
                }
                //Part way along this row: up to the point reached in the character being sung, softened
                val i = sung.toInt().coerceIn(from, to - 1)
                val box = l.getBoundingBox(i)
                val rtl = l.getParagraphDirection(i) == ResolvedTextDirection.Rtl
                val x = if (rtl) box.right - box.width * (sung - i) else box.left + box.width * (sung - i)
                val half = feather / 2
                val brush = Brush.horizontalGradient(
                    if (rtl) listOf(Color.Transparent, color) else listOf(color, Color.Transparent),
                    startX = x - half, endX = x + half,
                )
                clipRect(
                    left = if (rtl) x - half else minOf(left, 0f),
                    top = top,
                    right = if (rtl) maxOf(right, size.width) else x + half,
                    bottom = bottom,
                ) { drawText(l, brush) }
            }
        },
    )
}

/** How far into the line's characters the voice is at [t]: whole words sung, plus the share of the one under way */
internal fun sungChars(words: List<LyricWord>, starts: List<Int>, t: Long): Float {
    var sung = 0f
    for ((n, w) in words.withIndex()) {
        if (t < w.startMs) break
        val length = w.text.length
        sung = if (t >= w.endMs || w.endMs <= w.startMs) (starts[n] + length).toFloat()
        else starts[n] + length * (t - w.startMs).toFloat() / (w.endMs - w.startMs)
    }
    return sung
}

