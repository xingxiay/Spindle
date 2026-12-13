package com.spindle.vinyl.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.spindle.vinyl.ui.lyrics.LyricTicker
import com.spindle.vinyl.ui.lyrics.syncedLines
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.spindle.vinyl.ui.glass.CONTENT_KEY
import com.spindle.vinyl.ui.glass.DECK_KEY
import com.spindle.vinyl.ui.glass.LocalDeckArea
import com.spindle.vinyl.ui.glass.deckArea
import com.spindle.vinyl.ui.glass.glassGroup
import com.spindle.vinyl.ui.glass.LocalHaze
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.turntable.TurntableDeck
import dev.chrisbanes.haze.hazeSource

@Composable
internal fun Deck(ui: PlayerUi, modifier: Modifier, collapse: () -> Float = { 0f }) {
    val haze = LocalHaze.current
    TurntableDeck(
        engine = ui.vm.spin,
        motion = ui.motion,
        nowPlaying = ui.np,
        settings = ui.settings,
        haptics = ui.haptics,
        onTap = {
            ui.haptics.confirm()
            if (ui.np == null) ui.commands.play() else ui.commands.playPause()
        },
        onSeek = { ui.commands.seekTo(it) },
        onSkip = { forward -> if (forward) ui.commands.next() else ui.commands.previous() },
        scrub = ui.scrub,
        modifier = modifier,
        deckLayer = Modifier.hazeSource(haze, zIndex = 1f, key = DECK_KEY).deckArea(LocalDeckArea.current),
        collapse = collapse,
    )
}

@Composable
internal fun TopBar(
    ui: PlayerUi,
    modifier: Modifier = Modifier,
    /** What the buttons' glass shows: the lines too while they run on under it */
    behind: Behind = Behind.BackdropAndDeck,
) {
    val np = ui.np
    Row(
        modifier
            .burnInChrome(LocalBurnIn.current)
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .glassGroup(mergeDistance = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) {
            if (np != null) {
                SourceChip(np.source, ui.haptics, onOpen = { ui.commands.openSourceApp() }, behind = behind)
            }
        }
        if (ui.state.sessions.size > 1) {
            GlassIconButton(
                Icons.Rounded.SwapHoriz,
                stringResource(R.string.ui_cd_switch_player, ui.state.sessions.size),
                onClick = { ui.haptics.click(); ui.openSheet(PlayerSheet.Sessions) },
                behind = behind,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(Icons.Rounded.SwapHoriz, null, tint = LocalAmbient.current.content, modifier = Modifier.size(22.dp))
                    Text(
                        ui.state.sessions.size.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalAmbient.current.onAccent,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 3.dp, end = 3.dp)
                            .size(16.dp)
                            .background(LocalAmbient.current.accent, CircleShape),
                    )
                }
            }
        }
        if (np != null) {
            val ambient = LocalAmbient.current
            GlassIconButton(
                Icons.Rounded.Lyrics,
                stringResource(if (ui.lyricsOpen) R.string.ui_cd_lyrics_hide else R.string.ui_cd_lyrics_show),
                onClick = { ui.haptics.click(); ui.setLyricsOpen(!ui.lyricsOpen) },
                tint = if (ui.lyricsOpen) ambient.accent else ambient.content,
                modifier = Modifier.semantics { selected = ui.lyricsOpen },
                behind = behind,
            )
        }
        GlassIconButton(
            Icons.AutoMirrored.Rounded.QueueMusic,
            stringResource(R.string.ui_cd_library),
            onClick = { ui.haptics.click(); ui.openSheet(PlayerSheet.Library) },
            behind = behind,
        )
        GlassIconButton(
            Icons.Rounded.Fullscreen,
            stringResource(R.string.ui_cd_stage),
            onClick = { ui.haptics.click(); ui.vm.stage = true },
            behind = behind,
        )
        GlassIconButton(
            Icons.Rounded.Tune,
            stringResource(R.string.ui_cd_settings),
            onClick = { ui.haptics.click(); ui.openSheet(PlayerSheet.Settings) },
            behind = behind,
        )
    }
}

internal enum class PanelPart {
    /** Everything, in one column */
    All,
    /** The song's title and artist (the tall layout puts these over the record) */
    Details,
    /** The line being sung, the seek bar, the buttons, the app's own actions; or, with nothing playing, the idle panel */
    Controls,
}

@Composable
internal fun Panel(ui: PlayerUi, centered: Boolean, modifier: Modifier = Modifier, swipeForLyrics: Boolean = false, part: PanelPart = PanelPart.All) {
    val haze = LocalHaze.current
    val np = ui.np
    Column(
        modifier.hazeSource(haze, zIndex = 2f, key = CONTENT_KEY),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val reconnect by ui.vm.reconnect.collectAsStateWithLifecycle()
        Crossfade(targetState = np == null, animationSpec = tween(500), label = "idle") { idle ->
            if (part == PanelPart.Details) {
                //Nothing over the record while idle: the idle panel is the controls' part
                if (!idle && np != null) NowPlayingPanel(ui, np, centered, swipeForLyrics, part)
            } else if (idle || np == null) {
                IdlePanel(
                    connected = ui.state.listenerConnected,
                    reconnect = reconnect,
                    apps = ui.apps,
                    haptics = ui.haptics,
                    //Also reconnects when not connected, and the hint says how that went
                    onResume = { ui.vm.resume() },
                    modifier = Modifier.fillMaxWidth(),
                    centered = centered,
                )
            } else {
                NowPlayingPanel(ui, np, centered, swipeForLyrics, part)
            }
        }
    }
}

@Composable
private fun NowPlayingPanel(ui: PlayerUi, np: NowPlaying, centered: Boolean, swipeForLyrics: Boolean, part: PanelPart) {
    val openLyrics by rememberUpdatedState { ui.haptics.click(); ui.setLyricsOpen(true) }
    Column(
        Modifier
            .fillMaxWidth()
            //Swipe up on the song's details for the lyrics (not where the panel scrolls, in landscape)
            .then(
                if (!swipeForLyrics) Modifier else Modifier.pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (total < -56.dp.toPx()) openLyrics() },
                    ) { change, dy ->
                        total += dy
                        change.consume()
                    }
                }
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (part != PanelPart.Controls) NowPlayingDetails(ui, np, centered)
        if (part != PanelPart.Details) {
            //Under the title in one column; on its own under the record, a little room below it
            val all = part == PanelPart.All
            NowPlayingTicker(
                np, ui, centered, openLyrics,
                Modifier.fillMaxWidth().padding(top = if (all) 4.dp else 0.dp, bottom = if (all) 0.dp else 10.dp),
            )
            NowPlayingControls(ui, np, gap = all)
        }
    }
}

@Composable
private fun NowPlayingDetails(ui: PlayerUi, np: NowPlaying, centered: Boolean) {
    TrackInfo(
        nowPlaying = np,
        haptics = ui.haptics,
        direction = ui.direction,
        onNext = { ui.commands.next() },
        onPrevious = { ui.commands.previous() },
        centered = centered,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The line being sung, when there are synced lyrics; keeps the last ones while it folds away */
@Composable
private fun NowPlayingTicker(np: NowPlaying, ui: PlayerUi, centered: Boolean, openLyrics: () -> Unit, modifier: Modifier) {
    val lines = ui.lyrics.syncedLines()
    val shown = remember { mutableStateOf(lines) }
    if (lines != null) shown.value = lines
    AnimatedVisibility(
        visible = lines != null,
        enter = expandVertically(spring(dampingRatio = 0.9f, stiffness = 380f)) + fadeIn(tween(300, delayMillis = 80)),
        exit = shrinkVertically(tween(250)) + fadeOut(tween(150)),
    ) {
        shown.value?.let {
            LyricTicker(it, np, onOpen = { openLyrics() }, centered = centered, modifier = modifier)
        }
    }
}

@Composable
private fun NowPlayingControls(ui: PlayerUi, np: NowPlaying, gap: Boolean) {
    if (gap) Spacer(Modifier.height(14.dp))
    //Burn-in protection fades these when left alone; the song's details and lyrics stay
    val chrome = Modifier.burnInChrome(LocalBurnIn.current)
    SeekBar(np, ui.scrub.value, ui.haptics, onSeek = { ui.commands.seekTo(it) }, modifier = chrome.fillMaxWidth())
    Spacer(Modifier.height(10.dp))
    ControlPill(
        playing = np.playback.isPlaying,
        buffering = np.playback.buffering,
        capabilities = np.capabilities,
        haptics = ui.haptics,
        onPrevious = { ui.direction.value = -1; ui.commands.previous() },
        onPlayPause = { ui.commands.playPause() },
        onNext = { ui.direction.value = 1; ui.commands.next() },
        modifier = chrome,
    )
    if (np.customActions.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        CustomActionsRow(np.customActions, ui.haptics, onAction = { ui.commands.customAction(it) }, modifier = chrome.fillMaxWidth())
    }
}
