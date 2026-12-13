package com.spindle.vinyl.ui.player

import com.spindle.vinyl.core.StageLines
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import com.spindle.vinyl.ui.lyrics.LyricWindow
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.rounded.FormatSize
import com.spindle.vinyl.core.StageLyrics
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import com.spindle.vinyl.core.LyricsHub
import com.spindle.vinyl.ui.lyrics.LyricTicker
import com.spindle.vinyl.ui.lyrics.LyricsBody
import com.spindle.vinyl.ui.lyrics.syncedLines
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.ui.burnin.LocalBurnIn
import com.spindle.vinyl.ui.burnin.burnInChrome
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.theme.LocalAmbient
import kotlinx.coroutines.delay

/** The setting's name, for pickers. */
val StageLyrics.label: Int
    @StringRes get() = when (this) {
        StageLyrics.Normal -> R.string.ui_stage_lyrics_normal
        StageLyrics.Large -> R.string.ui_stage_lyrics_large
        StageLyrics.Huge -> R.string.ui_stage_lyrics_huge
    }

/** The setting's name, for pickers. */
val StageLines.label: Int
    @StringRes get() = when (this) {
        StageLines.Auto -> R.string.ui_stage_lines_auto
        StageLines.One -> R.string.ui_stage_lines_one
        StageLines.Three -> R.string.ui_stage_lines_three
        StageLines.Five -> R.string.ui_stage_lines_five
        StageLines.All -> R.string.ui_stage_lines_all
    }

/** Lyric text size in stage mode, relative to its normal size */
private val StageLyrics.scale: Float
    get() = when (this) {
        StageLyrics.Normal -> 1f
        StageLyrics.Large -> 1.45f
        StageLyrics.Huge -> 1.9f
    }

/** How much of its space the record takes in stage mode, so more and bigger lyrics have room */
private fun deckFraction(size: StageLyrics, lines: StageLines, wide: Boolean): Float {
    val bySize = when (size) {
        StageLyrics.Normal -> 1f
        StageLyrics.Large -> 0.85f
        StageLyrics.Huge -> 0.72f
    }
    val byLines = when (lines) {
        StageLines.Auto, StageLines.One -> 1f
        StageLines.Three -> 0.85f
        StageLines.Five -> 0.72f
        //Beside the lyrics on a wide screen; above them, small, on a tall one
        StageLines.All -> if (wide) 0.9f else 0.5f
    }
    return bySize * byLines
}

/**
 *  Docked: immersive, a big record and the lyrics. Tap away from the record or press back to
 *  leave. With synced lyrics, buttons change their size (Aa) and how many lines show at once;
 *  "all lines" is the scrolling lyrics view beside (or under) the record. [large]: a tablet.
 */
@Composable
internal fun StageLayout(ui: PlayerUi, wide: Boolean, large: Boolean) {
    var hint by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(3500)
        hint = false
    }
    val ambient = LocalAmbient.current
    Box(
        Modifier
            .fillMaxSize()
            .clickable(remember { MutableInteractionSource() }, null) { ui.vm.stage = false }
    ) {
        val np = ui.np
        val size = ui.settings.stageLyrics
        val lines = when (val chosen = ui.settings.stageLines) {
            StageLines.Auto -> if (wide || large) StageLines.All else StageLines.One
            else -> chosen
        }
        val synced = np != null && ui.lyrics.syncedLines() != null
        //"All" shows whatever the lyrics view would (loading, not found...); fewer lines need synced lyrics
        val showsLyrics = np != null && (synced || (lines == StageLines.All && ui.settings.lyricsEnabled))
        //Only make room when there are lyrics to fill it
        val deck by animateFloatAsState(if (showsLyrics) deckFraction(size, lines, wide) else 1f, spring(stiffness = 300f), label = "stageDeck")
        val scale by animateFloatAsState(size.scale, spring(stiffness = 300f), label = "stageLyrics")
        if (wide) {
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Deck(ui, Modifier.fillMaxHeight(deck).aspectRatio(1f))
                }
                Spacer(Modifier.width(24.dp))
                StageText(ui, np, lines, scale, Modifier.weight(1f).fillMaxHeight(), centered = false)
            }
        } else {
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Deck(ui, Modifier.fillMaxWidth(deck).aspectRatio(1f))
                Spacer(Modifier.height(if (lines == StageLines.All) 12.dp else 28.dp))
                val fill = lines == StageLines.All && showsLyrics
                StageText(
                    ui, np, lines, scale,
                    (if (fill) Modifier.weight(1f) else Modifier).fillMaxWidth().padding(horizontal = 20.dp),
                    centered = true,
                )
            }
        }
        if (showsLyrics) {
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .burnInChrome(LocalBurnIn.current)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 12.dp, end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val linesLabel = stringResource(ui.settings.stageLines.label)
                GlassIconButton(
                    Icons.Rounded.ViewAgenda,
                    stringResource(R.string.ui_cd_stage_lines),
                    onClick = {
                        ui.haptics.click()
                        //Cycle through what this screen shows, starting from what Auto chose
                        val next = StageLines.entries[(lines.ordinal % (StageLines.entries.size - 1)) + 1]
                        ui.vm.update { it.copy(stageLines = next) }
                    },
                    behind = Behind.Everything,
                    modifier = Modifier.semantics { stateDescription = linesLabel },
                )
                val sizeLabel = stringResource(size.label)
                GlassIconButton(
                    Icons.Rounded.FormatSize,
                    stringResource(R.string.ui_cd_stage_lyrics_size),
                    onClick = {
                        ui.haptics.click()
                        ui.vm.update { it.copy(stageLyrics = StageLyrics.entries[(size.ordinal + 1) % StageLyrics.entries.size]) }
                    },
                    behind = Behind.Everything,
                    modifier = Modifier.semantics { stateDescription = sizeLabel },
                )
            }
        }
        AnimatedVisibility(
            visible = hint,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut(tween(600)) + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 28.dp),
        ) {
            Text(
                stringResource(R.string.ui_stage_hint),
                style = MaterialTheme.typography.labelLarge,
                color = ambient.content,
                modifier = Modifier
                    .frosted(RoundedCornerShape(50), Behind.Everything, Thickness.Regular)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun StageText(ui: PlayerUi, np: NowPlaying?, lines: StageLines, lyricScale: Float, modifier: Modifier, centered: Boolean) {
    val ambient = LocalAmbient.current
    val all = lines == StageLines.All && np != null && ui.settings.lyricsEnabled
    Column(
        modifier,
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = if (all) Arrangement.Top else Arrangement.Center,
    ) {
        if (all) Spacer(Modifier.height(64.dp))
        Text(
            np?.track?.title?.ifBlank { null } ?: stringResource(R.string.ui_nothing_playing),
            style = if (all) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
            color = ambient.content,
            maxLines = 2,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        )
        val sub = listOfNotNull(np?.track?.artist, np?.track?.album).filter { it.isNotBlank() }.joinToString("  ·  ")
        if (sub.isNotEmpty()) {
            Text(
                sub,
                style = MaterialTheme.typography.titleMedium,
                color = ambient.contentVariant,
                maxLines = 2,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (np == null) return@Column
        val synced = ui.lyrics.syncedLines()
        when {
            //The whole lyrics view, every state included, its text scaled like the rest of stage mode
            all -> {
                val d = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * lyricScale)) {
                    LyricsBody(
                        state = ui.lyrics,
                        nowPlaying = np,
                        showTranslation = ui.settings.lyricsTranslation,
                        sources = ui.settings.enabledLyricsSources,
                        haptics = ui.haptics,
                        onSeek = { ui.commands.seekTo(it) },
                        onEnable = { ui.vm.update { it.copy(lyricsEnabled = true) } },
                        onRetry = { LyricsHub.retry() },
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
            synced == null -> Unit
            lines == StageLines.Three || lines == StageLines.Five -> LyricWindow(
                synced, np,
                lines = if (lines == StageLines.Three) 3 else 5,
                showTranslation = ui.settings.lyricsTranslation,
                centered = centered,
                scale = lyricScale,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
            //Sing along: the current line
            else -> LyricTicker(synced, np, onOpen = null, centered = centered, scale = lyricScale, wordByWord = true, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}
