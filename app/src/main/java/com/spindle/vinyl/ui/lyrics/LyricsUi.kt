package com.spindle.vinyl.ui.lyrics

import androidx.compose.ui.text.TextStyle
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.Lyrics
import com.spindle.vinyl.core.LyricsState
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.player.EqualizerBars
import com.spindle.vinyl.ui.settings.PillButton
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lines light up this much early, so the eye arrives with the voice rather than after it (here and in the floating lyrics) */
const val LYRIC_LEAD_MS = 150L

/** User scrolling pauses following the song for this long */
private const val FOLLOW_PAUSE_MS = 4_000L

/** Blur (API 31+) per line of distance from the one being sung, up to [MAX_BLUR_LINES] lines' worth */
private const val BLUR_DP_PER_LINE = 1.1f
private const val MAX_BLUR_LINES = 3
/** Blur moves in steps of this fraction of a line's worth, so there are few enough to make each effect once */
private const val BLUR_STEPS_PER_LINE = 2

/**
 *  What the lyrics UI should show for [nowPlaying]: [raw] from the lyrics layer, corrected for
 *  the setting (it may not have caught up yet) and for answers about an earlier song.
 */
fun effectiveLyrics(raw: LyricsState, nowPlaying: NowPlaying?, enabled: Boolean): LyricsState {
    val key = nowPlaying?.track?.key ?: return LyricsState.Idle
    if (!enabled) return LyricsState.Disabled
    return when (raw) {
        is LyricsState.Found -> if (raw.lyrics.trackKey == key) raw else LyricsState.Loading(key)
        is LyricsState.NotFound -> if (raw.trackKey == key) raw else LyricsState.Loading(key)
        is LyricsState.Failed -> if (raw.trackKey == key) raw else LyricsState.Loading(key)
        is LyricsState.Loading -> LyricsState.Loading(key)
        LyricsState.Idle, LyricsState.Disabled -> LyricsState.Loading(key)
    }
}

/** Synced, worded lyrics for the ticker under the title; null otherwise */
fun LyricsState.syncedLines(): Lyrics? =
    (this as? LyricsState.Found)?.lyrics?.takeIf { it.synced && !it.instrumental && it.lines.isNotEmpty() }

/**
 *  The index of the line being sung. Rather than a clock it sleeps until the next line is due,
 *  so it costs one wake-up per line while playing and nothing while paused or off screen.
 */
@Composable
fun rememberLyricIndex(lyrics: Lyrics?, nowPlaying: NowPlaying?): State<Int> {
    val index = remember { mutableIntStateOf(-1) }
    LaunchedEffect(lyrics, nowPlaying?.playback, nowPlaying?.track?.key) {
        val np = nowPlaying
        if (lyrics == null || !lyrics.synced || np == null || lyrics.lines.isEmpty()) {
            index.intValue = -1
            return@LaunchedEffect
        }
        while (true) {
            val pos = np.positionAt(SystemClock.elapsedRealtime()) + LYRIC_LEAD_MS
            val i = lyrics.lineIndexAt(pos)
            index.intValue = i
            if (!np.playback.isPlaying) break
            val next = lyrics.lines.getOrNull(i + 1)?.timeMs ?: break
            val speed = np.playback.speed.takeIf { it > 0f } ?: 1f
            delay((((next - pos) / speed).toLong() + 8L).coerceIn(16L, 60_000L))
        }
    }
    return index
}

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
                Text(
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
 *  A few lines of the song at once for stage mode: the one being sung in the middle, bright, with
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
            for (k in i - before..i + after) {
                val line = lyrics.lines.getOrNull(k)
                val current = k == i
                //Before the first line there is nothing above to show: keep the window's shape
                val text = when {
                    line == null -> " "
                    line.text.isBlank() -> if (current) "♪" else " "
                    else -> line.text
                }
                Text(
                    text,
                    style = if (current) currentStyle else otherStyle,
                    color = if (current) ambient.content else ambient.content.copy(alpha = if (abs(k - i) == 1) 0.45f else 0.28f),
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

/**
 *  The lyrics view's body for every state: synced lines that follow the song, plain text,
 *  or a message (loading, not found, offline, turned off, instrumental). [bottomInset] keeps
 *  the "back to current" pill clear of anything floating over the bottom. [onRetry] looks the
 *  song up again: "Try again" after nothing was found, "Search again" under lyrics that are wrong.
 */
@Composable
fun LyricsBody(
    state: LyricsState,
    nowPlaying: NowPlaying?,
    showTranslation: Boolean,
    neteaseOn: Boolean,
    haptics: Haptics,
    onSeek: (Long) -> Unit,
    onEnable: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    AnimatedContent(
        targetState = state,
        modifier = modifier,
        transitionSpec = { fadeIn(tween(350, delayMillis = 60)).togetherWith(fadeOut(tween(250))) },
        contentKey = { it.kind() },
        label = "lyricsState",
    ) { s ->
        val ambient = LocalAmbient.current
        when (s) {
            is LyricsState.Found -> {
                val l = s.lyrics
                when {
                    l.instrumental || l.lines.isEmpty() -> LyricsMessage(
                        icon = Icons.Rounded.MusicNote,
                        title = stringResource(R.string.ui_lyrics_instrumental),
                        body = stringResource(R.string.ui_lyrics_instrumental_body),
                        extra = if (nowPlaying?.playback?.isPlaying == true) {
                            { EqualizerBars(ambient.accent, Modifier.size(22.dp)) }
                        } else null,
                    )
                    l.synced && nowPlaying != null -> SyncedLyrics(l, nowPlaying, showTranslation, haptics, onSeek, onRetry, bottomInset)
                    else -> PlainLyrics(l, showTranslation, haptics, onRetry, bottomInset)
                }
            }
            is LyricsState.Loading -> LyricsShimmer()
            is LyricsState.NotFound -> {
                val lrclib = stringResource(R.string.ui_lyrics_source_lrclib)
                val sources = if (neteaseOn) stringResource(R.string.ui_lyrics_sources_both, lrclib, stringResource(R.string.ui_lyrics_source_netease)) else lrclib
                LyricsMessage(
                    icon = Icons.Rounded.SearchOff,
                    title = stringResource(R.string.ui_lyrics_not_found_title),
                    body = stringResource(R.string.ui_lyrics_not_found_body, sources),
                    action = stringResource(R.string.ui_try_again),
                    onAction = { haptics.click(); onRetry() },
                )
            }
            is LyricsState.Failed -> LyricsMessage(
                icon = if (s.offline) Icons.Rounded.CloudOff else Icons.Rounded.ErrorOutline,
                title = stringResource(if (s.offline) R.string.ui_lyrics_offline_title else R.string.ui_lyrics_failed_title),
                body = stringResource(if (s.offline) R.string.ui_lyrics_offline_body else R.string.ui_lyrics_failed_body),
                action = stringResource(R.string.ui_try_again),
                onAction = { haptics.click(); onRetry() },
            )
            LyricsState.Disabled -> LyricsMessage(
                icon = Icons.Rounded.Lyrics,
                title = stringResource(R.string.ui_lyrics_disabled_title),
                body = stringResource(R.string.ui_lyrics_disabled_body),
                action = stringResource(R.string.ui_lyrics_enable),
                onAction = { haptics.confirm(); onEnable() },
                note = stringResource(R.string.ui_lyrics_privacy),
            )
            LyricsState.Idle -> LyricsMessage(
                icon = Icons.Rounded.Lyrics,
                title = stringResource(R.string.ui_nothing_playing),
                body = stringResource(R.string.ui_lyrics_nothing),
            )
        }
    }
}

/** Equal for states that should not crossfade into each other (the same answer for the same song) */
private fun LyricsState.kind(): Any = when (this) {
    is LyricsState.Found -> "found|${lyrics.trackKey}|${lyrics.synced}|${lyrics.instrumental}"
    is LyricsState.Loading -> "loading"
    is LyricsState.NotFound -> "none|$trackKey"
    is LyricsState.Failed -> "failed|$trackKey|$offline"
    LyricsState.Disabled -> "disabled"
    LyricsState.Idle -> "idle"
}

/**
 *  Time-synced lines that keep the one being sung centred, bright and full size, the others
 *  dimmer, smaller and (API 31+) softly blurred with distance. Scrolling by hand reads freely for
 *  a few seconds, then the view glides back; tap a line to play from it.
 */
@Composable
private fun SyncedLyrics(
    lyrics: Lyrics,
    nowPlaying: NowPlaying,
    showTranslation: Boolean,
    haptics: Haptics,
    onSeek: (Long) -> Unit,
    onSearchAgain: () -> Unit,
    bottomInset: Dp,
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
    LaunchedEffect(index, following, lyrics.trackKey) {
        if (!following) return@LaunchedEffect
        listState.centre(index.coerceAtLeast(0), animate = placed)
        placed = true
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val anchor = 0.4f
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = maxHeight * anchor, bottom = maxHeight * (1f - anchor)),
            modifier = Modifier
                .fillMaxSize()
                .fadingEdges()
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
                    Text(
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
                    //Not the player's details: they are hidden (and not drawn) under this view
                    .frosted(RoundedCornerShape(50), Behind.BackdropAndDeck, Thickness.Regular)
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
 *  Puts item [index]'s centre at [anchor] of the viewport: a glide when it is on screen (or after
 *  a jump close to it when it is far away), a snap when [animate] is false.
 */
private suspend fun LazyListState.centre(index: Int, animate: Boolean, anchor: Float = 0.4f) {
    if (layoutInfo.viewportSize.height == 0) snapshotFlow { layoutInfo.viewportSize.height }.first { it > 0 }
    var info = layoutInfo
    var item = info.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        scrollToItem(index)
        info = layoutInfo
        item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    }
    val target = info.viewportSize.height * anchor
    val delta = item.offset - info.viewportStartOffset + item.size / 2f - target
    if (abs(delta) < 1f) return
    if (animate) animateScrollBy(delta, spring(dampingRatio = 1f, stiffness = 80f)) else scrollBy(delta)
}

/** Lines dissolve at the top and bottom edges instead of being cut off */
private fun Modifier.fadingEdges(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, 0.1f to Color.Black, 0.86f to Color.Black, 1f to Color.Transparent),
            blendMode = BlendMode.DstIn,
        )
    }

/** Unsynced lyrics: just the words, to read at your own pace */
@Composable
private fun PlainLyrics(lyrics: Lyrics, showTranslation: Boolean, haptics: Haptics, onSearchAgain: () -> Unit, bottomInset: Dp) {
    val ambient = LocalAmbient.current
    Column(
        Modifier
            .fillMaxSize()
            .fadingEdges()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = bottomInset + 40.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.ui_lyrics_unsynced).uppercase(), style = Eyebrow, color = ambient.contentVariant)
        Spacer(Modifier.height(4.dp))
        lyrics.lines.forEach { line ->
            Column {
                Text(line.text.ifBlank { " " }, style = MaterialTheme.typography.titleLarge, color = ambient.content)
                val tr = line.translation
                if (showTranslation && !tr.isNullOrBlank()) {
                    Text(tr, style = MaterialTheme.typography.bodyLarge, color = ambient.contentVariant, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        SourceNote(lyrics.source, showTranslation && lyrics.machineTranslated, haptics, onSearchAgain)
    }
}

/** Where the lyrics (and any machine translation) came from, and a way out when they belong to another song */
@Composable
private fun SourceNote(source: String, machineTranslated: Boolean, haptics: Haptics, onSearchAgain: () -> Unit) {
    val ambient = LocalAmbient.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (source.isNotBlank()) {
            Text(
                stringResource(R.string.ui_lyrics_source, source),
                style = MaterialTheme.typography.labelMedium,
                color = ambient.contentVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
        if (machineTranslated) {
            Text(
                stringResource(R.string.ui_lyrics_machine_translated),
                style = MaterialTheme.typography.labelMedium,
                color = ambient.contentVariant.copy(alpha = 0.8f),
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            )
        }
        Box(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(50))
                .clickable(interactionSource = null, indication = ripple(), role = Role.Button) {
                    haptics.click()
                    onSearchAgain()
                }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(stringResource(R.string.ui_lyrics_wrong), style = MaterialTheme.typography.labelLarge, color = ambient.accent)
        }
    }
}

/** Placeholder lines with light sweeping across them */
@Composable
private fun LyricsShimmer() {
    val ambient = LocalAmbient.current
    val t = rememberInfiniteTransition(label = "lyricsShimmer")
    val sweep = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        listOf(0.82f, 0.6f, 0.9f, 0.48f, 0.74f, 0.56f).forEach { w ->
            Box(
                Modifier
                    .fillMaxWidth(w)
                    .height(22.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .drawBehind {
                        drawRect(ambient.content.copy(alpha = 0.08f))
                        val x = (sweep.value * 1.8f - 0.4f) * size.width
                        drawRect(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, ambient.content.copy(alpha = 0.12f), Color.Transparent),
                                startX = x - size.width * 0.3f, endX = x + size.width * 0.3f,
                            )
                        )
                    }
            )
        }
        Text(stringResource(R.string.ui_lyrics_loading), style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant)
    }
}

@Composable
private fun LyricsMessage(
    icon: ImageVector,
    title: String,
    body: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    note: String? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    val ambient = LocalAmbient.current
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(64.dp)
                    .background(ambient.content.copy(alpha = 0.08f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = ambient.content, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    color = ambient.content,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                if (extra != null) {
                    Spacer(Modifier.width(10.dp))
                    extra()
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant, textAlign = TextAlign.Center)
            if (action != null && onAction != null) {
                Spacer(Modifier.height(18.dp))
                PillButton(action, onAction)
            }
            if (note != null) {
                Spacer(Modifier.height(16.dp))
                Text(note, style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

/** This style with its font size and line height multiplied by [factor]. */
private fun TextStyle.scaled(factor: Float): TextStyle =
    if (factor == 1f) this else copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)
