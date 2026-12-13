package com.spindle.vinyl.ui.lyrics

import com.spindle.vinyl.ui.glass.lyricsSource
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.Lyrics
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt

/** User scrolling pauses following the song for this long */
private const val FOLLOW_PAUSE_MS = 4_000L

/** Blur (API 31+) per line of distance from the one being sung, up to [MAX_BLUR_LINES] lines' worth */
private const val BLUR_DP_PER_LINE = 1.1f
private const val MAX_BLUR_LINES = 3
/** Blur moves in steps of this fraction of a line's worth, so there are few enough to make each effect once */
private const val BLUR_STEPS_PER_LINE = 2

/**
 *  Time-synced lines that keep the one being sung centred, bright and full size, the others
 *  dimmer, smaller and (API 31+) softly blurred with distance. Scrolling by hand reads freely for
 *  a few seconds, then the view glides back; tap a line to play from it.
 */
@Composable
internal fun SyncedLyrics(
    lyrics: Lyrics,
    nowPlaying: NowPlaying,
    showTranslation: Boolean,
    haptics: Haptics,
    onSeek: (Long) -> Unit,
    onSearchAgain: () -> Unit,
    bottomInset: Dp,
    fadeTo: Float = EDGE_FADE,
    /** Glass over the top this much: the current line is placed in the room below it */
    topInset: Dp = 0.dp,
    fadeFrom: Float = TOP_FADE,
    /** See [LyricsBody]'s onScreen */
    onScreen: Modifier = Modifier,
) {
    val ambient = LocalAmbient.current
    val index by rememberLyricIndex(lyrics, nowPlaying)
    val listState = remember(lyrics.trackKey) { LazyListState() }
    var following by remember(lyrics.trackKey) { mutableStateOf(true) }
    var dragging by remember { mutableStateOf(false) }
    var placed by remember(lyrics.trackKey) { mutableStateOf(false) }
    val canSeek = nowPlaying.capabilities.canSeek
    val blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    //Index = blur in steps ([BLUR_STEPS_PER_LINE] per line), made once rather than per line per frame
    val density = LocalDensity.current
    val blurEffects = remember(blurs, density) {
        if (!blurs) emptyList()
        else List(MAX_BLUR_LINES * BLUR_STEPS_PER_LINE + 1) { i ->
            val px = with(density) { (BLUR_DP_PER_LINE * i / BLUR_STEPS_PER_LINE).dp.toPx() }
            if (i == 0) null else BlurEffect(px, px, TileMode.Decal)
        }
    }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            when (it) {
                is DragInteraction.Start -> {
                    dragging = true
                    following = false
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> dragging = false
            }
        }
    }
    //Back to following once the hand has been off the list for a while
    val settling = listState.isScrollInProgress
    LaunchedEffect(following, dragging, settling) {
        if (!following && !dragging && !settling) {
            delay(FOLLOW_PAUSE_MS)
            following = true
        }
    }
    val topPx = with(density) { topInset.toPx() }
    LaunchedEffect(index, following, lyrics.trackKey, topPx) {
        if (!following) return@LaunchedEffect
        listState.centre(index.coerceAtLeast(0), animate = placed, top = topPx)
        placed = true
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val anchor = 0.4f
        LazyColumn(
            state = listState,
            //The room below the top glass, as if it were the whole view
            contentPadding = (maxHeight - topInset).coerceAtLeast(0.dp).let { room ->
                PaddingValues(top = topInset + room * anchor, bottom = room * (1f - anchor))
            },
            modifier = Modifier
                .fillMaxSize()
                .then(onScreen)
                //Glass over the lines (the controls, the pill below) shows them
                .lyricsSource()
                .fadingEdges(fadeTo, fadeFrom)
                //Nothing to see until the first centring has happened
                .graphicsLayer { alpha = if (placed) 1f else 0f },
        ) {
            itemsIndexed(lyrics.lines, key = { i, _ -> i }) { i, line ->
                val active = i == index
                val distance = if (index < 0) i + 1 else abs(i - index)
                val targetAlpha = when {
                    active -> 1f
                    !following -> 0.62f
                    distance == 1 -> 0.5f
                    distance == 2 -> 0.36f
                    else -> 0.24f
                }
                val alpha = animateFloatAsState(targetAlpha, tween(420), label = "lineAlpha")
                val scale = animateFloatAsState(if (active) 1f else 0.93f, spring(dampingRatio = 0.8f, stiffness = 260f), label = "lineScale")
                //In lines' worth of blur; drawn in steps (see blurEffects)
                val blur = animateFloatAsState(if (blurs && following && distance >= 2) minOf(distance - 1, MAX_BLUR_LINES).toFloat() else 0f, tween(420), label = "lineBlur")
                val playFrom = stringResource(R.string.ui_lyrics_play_from)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .then(
                            if (canSeek && line.timeMs >= 0) Modifier.clickable(interactionSource = null, indication = ripple(), role = Role.Button, onClickLabel = playFrom) {
                                haptics.click()
                                following = true
                                onSeek(line.timeMs)
                            } else Modifier
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .graphicsLayer {
                            this.alpha = alpha.value
                            scaleX = scale.value
                            scaleY = scale.value
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            renderEffect = blurEffects.getOrNull((blur.value * BLUR_STEPS_PER_LINE).roundToInt())
                        },
                ) {
                    val words = line.words
                    //Word by word only where the source timed the words; every other line lights up whole
                    if (active && words != null) SungLine(line.text, words, nowPlaying, MaterialTheme.typography.headlineSmall, ambient.content)
                    else Text(
                        line.text.ifBlank { "♪" },
                        style = MaterialTheme.typography.headlineSmall,
                        color = ambient.content,
                    )
                    val tr = line.translation
                    if (showTranslation && !tr.isNullOrBlank()) {
                        Text(
                            tr,
                            style = MaterialTheme.typography.titleMedium,
                            color = ambient.contentVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            item(key = "source") { SourceNote(lyrics.source, showTranslation && lyrics.machineTranslated, haptics, onSearchAgain) }
        }

        AnimatedVisibility(
            visible = !following,
            enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.85f),
            exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInset + 12.dp),
        ) {
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    //Over the lines: the words show through it (not the player's details, hidden under this view)
                    .frosted(RoundedCornerShape(50), Behind.Lyrics, Thickness.Regular)
                    .clickable(interactionSource = null, indication = ripple(), role = Role.Button) {
                        haptics.click()
                        following = true
                    }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.MyLocation, null, tint = ambient.accent, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.ui_lyrics_back_to_current), style = MaterialTheme.typography.labelLarge, color = ambient.content)
            }
        }
    }
}

/**
 *  Puts item [index]'s centre at [anchor] of the viewport (of its part below [top] px): a glide when it is on screen (or after
 *  a jump close to it when it is far away), a snap when [animate] is false.
 */
private suspend fun LazyListState.centre(index: Int, animate: Boolean, anchor: Float = 0.4f, top: Float = 0f) {
    if (layoutInfo.viewportSize.height == 0) snapshotFlow { layoutInfo.viewportSize.height }.first { it > 0 }
    var info = layoutInfo
    var item = info.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        scrollToItem(index)
        info = layoutInfo
        item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    }
    val target = top + (info.viewportSize.height - top).coerceAtLeast(0f) * anchor
    val delta = item.offset - info.viewportStartOffset + item.size / 2f - target
    if (abs(delta) < 1f) return
    if (animate) animateScrollBy(delta, spring(dampingRatio = 1f, stiffness = 80f)) else scrollBy(delta)
}
