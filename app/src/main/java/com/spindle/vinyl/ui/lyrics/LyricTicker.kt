package com.spindle.vinyl.ui.lyrics

import androidx.compose.ui.text.TextStyle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.Lyrics
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.core.neighbourLines
import com.spindle.vinyl.ui.theme.LocalAmbient
import kotlin.math.abs

/**
 *  The line being sung, with its translation beneath it (or, without one, the next line faintly),
 *  under the title on the player. Lines roll upwards as the song moves on. Tap to open the lyrics
 *  view. [scale] enlarges the text for stage mode, where long lines wrap instead of being cut.
 */
@Composable
fun LyricTicker(
    lyrics: Lyrics,
    nowPlaying: NowPlaying,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
    scale: Float = 1f,
    /** Fill the line word by word where the source timed its words (stage mode) */
    wordByWord: Boolean = false,
) {
    val ambient = LocalAmbient.current
    val index by rememberLyricIndex(lyrics, nowPlaying)
    val lineStyle = MaterialTheme.typography.titleMedium.scaled(scale)
    val subStyle = MaterialTheme.typography.bodyMedium.scaled(scale)
    //Big stage lyrics may wrap rather than be cut off
    val lineMaxLines = if (scale > 1.2f) 3 else 1
    val openLabel = stringResource(R.string.ui_lyrics_open)
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (onOpen != null) Modifier.clickable(interactionSource = null, indication = ripple(), role = Role.Button, onClickLabel = openLabel, onClick = onOpen)
                else Modifier
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
    ) {
        AnimatedContent(
            targetState = index,
            transitionSpec = {
                (slideInVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 2 } + fadeIn(tween(260)))
                    .togetherWith(slideOutVertically(tween(220)) { -it / 2 } + fadeOut(tween(160)))
                    .using(SizeTransform(clip = false))
            },
            contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
            label = "ticker",
        ) { i ->
            val line = lyrics.lines.getOrNull(i)
            //The line's translation when it has one, otherwise a peek at the next line
            val translation = line?.translation?.takeIf { it.isNotBlank() }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
                val words = line?.words
                if (wordByWord && words != null) SungLine(
                    line.text, words, nowPlaying, lineStyle, ambient.content,
                    modifier = Modifier.fillMaxWidth(), textAlign = align, maxLines = lineMaxLines, overflow = TextOverflow.Ellipsis,
                ) else Text(
                    line?.text?.takeIf { it.isNotBlank() } ?: "♪",
                    style = lineStyle,
                    color = ambient.content,
                    maxLines = lineMaxLines,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    translation ?: lyrics.lines.getOrNull(i + 1)?.text?.takeIf { it.isNotBlank() } ?: "",
                    style = subStyle,
                    color = ambient.content.copy(alpha = if (translation != null) 0.72f else 0.42f),
                    maxLines = lineMaxLines,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 *  A few lines of the song at once for stage mode: the one being sung in the middle, bright (word by word where timed), with
 *  its translation under it ([showTranslation]); [lines] in all, fading with distance. The window
 *  rolls up a line at a time. [scale] enlarges the text; long lines wrap.
 */
@Composable
fun LyricWindow(
    lyrics: Lyrics,
    nowPlaying: NowPlaying,
    lines: Int,
    showTranslation: Boolean,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
    scale: Float = 1f,
) {
    val ambient = LocalAmbient.current
    val index by rememberLyricIndex(lyrics, nowPlaying)
    val before = (lines - 1) / 2
    val after = lines - 1 - before
    val currentStyle = MaterialTheme.typography.headlineSmall.scaled(scale)
    val otherStyle = MaterialTheme.typography.titleMedium.scaled(scale)
    val translationStyle = MaterialTheme.typography.titleSmall.scaled(scale)
    val align = if (centered) TextAlign.Center else TextAlign.Start
    val horizontal = if (centered) Alignment.CenterHorizontally else Alignment.Start
    AnimatedContent(
        targetState = index,
        transitionSpec = {
            (slideInVertically(spring(dampingRatio = 0.9f, stiffness = 300f)) { it / 4 } + fadeIn(tween(280)))
                .togetherWith(slideOutVertically(tween(240)) { -it / 4 } + fadeOut(tween(180)))
                .using(SizeTransform(clip = false))
        },
        contentAlignment = Alignment.Center,
        modifier = modifier,
        label = "lyricWindow",
    ) { i ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = horizontal, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            //The neighbours skip blank lines (gaps between verses): ♪ only for the line being sung
            val around = neighbourLines(lyrics.lines, i, before, after)
            for ((p, k) in around.withIndex()) {
                val line = lyrics.lines.getOrNull(k)
                val current = p == before
                val distance = abs(p - before)
                //Before the first line there is nothing above to show: keep the window's shape
                val text = when {
                    line == null -> " "
                    line.text.isBlank() -> if (current) "♪" else " "
                    else -> line.text
                }
                val words = line?.words
                //The line being sung fills word by word where its source timed the words; every other lights up whole
                if (current && words != null) SungLine(
                    line.text, words, nowPlaying, currentStyle, ambient.content,
                    modifier = Modifier.fillMaxWidth(), textAlign = align, maxLines = 3, overflow = TextOverflow.Ellipsis,
                ) else Text(
                    text,
                    style = if (current) currentStyle else otherStyle,
                    color = if (current) ambient.content else ambient.content.copy(alpha = if (distance == 1) 0.45f else 0.28f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth(),
                )
                val tr = line?.translation
                if (current && showTranslation && !tr.isNullOrBlank()) {
                    Text(
                        tr,
                        style = translationStyle,
                        color = ambient.contentVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = align,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** This style with its font size and line height multiplied by [factor]. */
private fun TextStyle.scaled(factor: Float): TextStyle =
    if (factor == 1f) this else copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)
