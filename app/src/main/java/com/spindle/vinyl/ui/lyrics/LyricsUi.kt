package com.spindle.vinyl.ui.lyrics

import com.spindle.vinyl.ui.glass.lyricsSource
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.Lyrics
import com.spindle.vinyl.core.LyricsSourceId
import com.spindle.vinyl.core.LyricsState
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.ui.player.EqualizerBars
import com.spindle.vinyl.ui.settings.PillButton
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics
import kotlinx.coroutines.delay

/** Lines light up this much early, so the eye arrives with the voice rather than after it (here and in the floating lyrics) */
const val LYRIC_LEAD_MS = 150L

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
 *  The lyrics view's body for every state: synced lines that follow the song, plain text,
 *  or a message (loading, not found, offline, turned off, instrumental). [bottomInset] keeps
 *  the "back to current" pill clear of anything floating over the bottom; [topInset] is glass
 *  floating over the top, which the lines run on under (messages stay below it). [onRetry] looks the
 *  song up again: "Try again" after nothing was found, "Search again" under lyrics that are wrong.
 */
@Composable
fun LyricsBody(
    state: LyricsState,
    nowPlaying: NowPlaying?,
    showTranslation: Boolean,
    /** The lyrics sources switched on, in order: named when nothing was found */
    sources: List<LyricsSourceId>,
    haptics: Haptics,
    onSeek: (Long) -> Unit,
    onEnable: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    /** Glass floats over the bottom [bottomInset]: let the lines run on under it instead of fading out above it */
    underGlass: Boolean = false,
    topInset: Dp = 0.dp,
    /**
     *  Applied to the lines as they appear on screen only, not as glass sees them: hides them
     *  where glass drawn beneath this view shows them instead
     */
    onScreen: Modifier = Modifier,
) {
    val fadeTo = if (underGlass) UNDER_GLASS_FADE else EDGE_FADE
    val fadeFrom = if (topInset > 0.dp) UNDER_GLASS_TOP_FADE else TOP_FADE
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
                    l.synced && nowPlaying != null -> SyncedLyrics(l, nowPlaying, showTranslation, haptics, onSeek, onRetry, bottomInset, fadeTo, topInset, fadeFrom, onScreen)
                    else -> PlainLyrics(l, showTranslation, haptics, onRetry, bottomInset, fadeTo, topInset, fadeFrom, onScreen)
                }
            }
            is LyricsState.Loading -> Box(Modifier.padding(top = topInset)) { LyricsShimmer() }
            is LyricsState.NotFound -> Box(Modifier.padding(top = topInset)) {
                LyricsMessage(
                    icon = Icons.Rounded.SearchOff,
                    title = stringResource(R.string.ui_lyrics_not_found_title),
                    body = stringResource(R.string.ui_lyrics_not_found_body, sourceList(sources)),
                    action = stringResource(R.string.ui_try_again),
                    onAction = { haptics.click(); onRetry() },
                )
            }
            is LyricsState.Failed -> Box(Modifier.padding(top = topInset)) { LyricsMessage(
                icon = if (s.offline) Icons.Rounded.CloudOff else Icons.Rounded.ErrorOutline,
                title = stringResource(if (s.offline) R.string.ui_lyrics_offline_title else R.string.ui_lyrics_failed_title),
                body = stringResource(if (s.offline) R.string.ui_lyrics_offline_body else R.string.ui_lyrics_failed_body),
                action = stringResource(R.string.ui_try_again),
                onAction = { haptics.click(); onRetry() },
            ) }
            LyricsState.Disabled -> Box(Modifier.padding(top = topInset)) { LyricsMessage(
                icon = Icons.Rounded.Lyrics,
                title = stringResource(R.string.ui_lyrics_disabled_title),
                body = stringResource(R.string.ui_lyrics_disabled_body),
                action = stringResource(R.string.ui_lyrics_enable),
                onAction = { haptics.confirm(); onEnable() },
                note = stringResource(R.string.ui_lyrics_privacy),
            ) }
            LyricsState.Idle -> Box(Modifier.padding(top = topInset)) { LyricsMessage(
                icon = Icons.Rounded.Lyrics,
                title = stringResource(R.string.ui_nothing_playing),
                body = stringResource(R.string.ui_lyrics_nothing),
            ) }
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

/** Where the bottom fade starts: above the edge, or (lines running on under glass) right at it */
internal const val EDGE_FADE = 0.86f
internal const val UNDER_GLASS_FADE = 0.97f
/** Where the top fade ends: below the edge, or (lines running on under glass) right at it */
internal const val TOP_FADE = 0.1f
internal const val UNDER_GLASS_TOP_FADE = 0.03f

/**
 *  Lines dissolve at the top and bottom edges instead of being cut off; the top fade ends at
 *  [topTo], the bottom fade starts at [bottomFrom]
 */
internal fun Modifier.fadingEdges(bottomFrom: Float = EDGE_FADE, topTo: Float = TOP_FADE): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, topTo to Color.Black, bottomFrom to Color.Black, 1f to Color.Transparent),
            blendMode = BlendMode.DstIn,
        )
    }

/** Unsynced lyrics: just the words, to read at your own pace */
@Composable
private fun PlainLyrics(
    lyrics: Lyrics,
    showTranslation: Boolean,
    haptics: Haptics,
    onSearchAgain: () -> Unit,
    bottomInset: Dp,
    fadeTo: Float,
    topInset: Dp,
    fadeFrom: Float,
    onScreen: Modifier,
) {
    val ambient = LocalAmbient.current
    Column(
        Modifier
            .fillMaxSize()
            .then(onScreen)
            //Glass over the lines shows them (as they look here, faded edges and all)
            .lyricsSource()
            .fadingEdges(fadeTo, fadeFrom)
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = topInset + 28.dp, bottom = bottomInset + 40.dp),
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
internal fun SourceNote(source: String, machineTranslated: Boolean, haptics: Haptics, onSearchAgain: () -> Unit) {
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

/** A lyrics source's name, as the settings and messages show it */
@Composable
fun lyricsSourceName(id: LyricsSourceId): String = stringResource(
    when (id) {
        LyricsSourceId.Lrclib -> R.string.ui_lyrics_source_lrclib
        LyricsSourceId.Netease -> R.string.ui_lyrics_source_netease
        LyricsSourceId.QQMusic -> R.string.ui_lyrics_source_qqmusic
        LyricsSourceId.Kugou -> R.string.ui_lyrics_source_kugou
        LyricsSourceId.LyricsOvh -> R.string.ui_lyrics_source_lyricsovh
    }
)

/** "LRCLIB", "LRCLIB and NetEase Cloud Music", "A, B and C" */
@Composable
private fun sourceList(sources: List<LyricsSourceId>): String {
    val names = sources.map { lyricsSourceName(it) }
    return when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> stringResource(R.string.ui_lyrics_sources_both, names.dropLast(1).joinToString(", "), names.last())
    }
}
