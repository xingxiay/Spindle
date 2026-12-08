package com.spindle.vinyl.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.spindle.vinyl.core.LyricsHub
import com.spindle.vinyl.ui.glass.blockTouches
import com.spindle.vinyl.ui.lyrics.LyricsBody
import com.spindle.vinyl.ui.turntable.ArmRoomSpring
import com.spindle.vinyl.ui.turntable.DeckGeometry
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.ui.burnin.LocalBurnIn
import com.spindle.vinyl.ui.burnin.burnInChrome
import com.spindle.vinyl.ui.theme.LocalAmbient

/** Where the record goes when the lyrics view opens: its own bounds and the slot it shrinks into */
@Stable
private class LyricsMorph {
    var deck by mutableStateOf(Rect.Zero)
    var slot by mutableStateOf(Rect.Zero)
}

/**
 *  Scales and moves the deck so its record lands in the lyrics view's slot, [t] 0..1. A layer
 *  transform only: the record keeps turning on the same platter, nothing is re-laid out.
 *  [armRoom] is the deck's own, animated, so the record is measured where it is drawn.
 */
private fun GraphicsLayerScope.shrinkInto(m: LyricsMorph, t: Float, armRoom: Float) {
    val slot = m.slot
    val deck = m.deck
    if (t <= 0f || slot.isEmpty || deck.isEmpty) return
    val side = minOf(size.width, size.height)
    val g = DeckGeometry.of(side, armRoom)
    val disc = Offset((size.width - side) / 2f + g.center.x, (size.height - side) / 2f + g.center.y)
    //The record is drawn filling the deck's square, then scaled by the arm room (see DeckScene)
    val drawnR = side / 2f * g.radius / DeckGeometry.of(side, 0f).radius
    val s = 1f + (slot.width / (2f * drawnR) - 1f) * t
    scaleX = s
    scaleY = s
    transformOrigin = TransformOrigin(disc.x / size.width, disc.y / size.height)
    val to = slot.center - (deck.topLeft + disc)
    translationX = to.x * t
    translationY = to.y * t
}

/** How far into the lyrics morph the song's details have faded out completely */
private const val PANEL_GONE_AT = 1f / 1.6f

@Composable
internal fun TallLayout(ui: PlayerUi) {
    val morph = remember { LyricsMorph() }
    val open = ui.lyricsOpen && ui.np != null
    val t = animateFloatAsState(if (open) 1f else 0f, spring(dampingRatio = 0.88f, stiffness = 210f), label = "lyricsMorph")
    //Moves with the deck's own (same spring), read only in the layer
    val armRoom = animateFloatAsState(if (ui.settings.showTonearm) 1f else 0f, ArmRoomSpring, label = "morphArmRoom")
    //Faded out under the lyrics view: keep its place, but stop running it (the ticker, the seek bar, its haze source)
    val panelHidden by remember(open) { derivedStateOf { open && t.value >= PANEL_GONE_AT } }
    //Kept across recreation: the view may come back already open, before the panel was ever measured
    var panelHeight by rememberSaveable { mutableIntStateOf(0) }
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TopBar(ui)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Deck(
                        ui,
                        Modifier
                            .aspectRatio(1f)
                            .onGloballyPositioned { morph.deck = it.boundsInRoot() }
                            .graphicsLayer { shrinkInto(morph, t.value, armRoom.value) }
                            .then(if (open) Modifier.clearAndSetSemantics {} else Modifier),
                        collapse = { t.value },
                    )
                }
                if (panelHidden) {
                    Spacer(Modifier.height(with(LocalDensity.current) { panelHeight.toDp() }))
                } else {
                    Panel(
                        ui, centered = true, swipeForLyrics = true,
                        modifier = Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .onSizeChanged { panelHeight = it.height }
                            .padding(start = 24.dp, end = 24.dp, bottom = 18.dp)
                            .graphicsLayer {
                                val k = t.value
                                alpha = (1f - k / PANEL_GONE_AT).coerceAtLeast(0f)
                                translationY = k * 56.dp.toPx()
                            }
                            .then(if (open) Modifier.clearAndSetSemantics {} else Modifier),
                    )
                }
            }
            //(Not the Column's own: this one fills the Box over the deck and panel)
            androidx.compose.animation.AnimatedVisibility(
                visible = open,
                enter = fadeIn(tween(320, delayMillis = 120)),
                exit = fadeOut(tween(160)),
                modifier = Modifier.fillMaxSize(),
            ) {
                //Keeps showing the last song while fading out after playback stops
                val last = remember { mutableStateOf(ui.np) }
                ui.np?.let { last.value = it }
                last.value?.let { np ->
                    LyricsView(ui, np, slot = { morph.slot = it.boundsInRoot() }, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

/**
 *  The lyrics over the room: the song (and, in the tall layout, a slot the record shrinks into),
 *  the lines, and compact controls. Tap the record or swipe the header down to go back.
 */
@Composable
private fun LyricsView(ui: PlayerUi, np: NowPlaying, slot: ((LayoutCoordinates) -> Unit)?, modifier: Modifier = Modifier) {
    val ambient = LocalAmbient.current
    val close by rememberUpdatedState { ui.haptics.click(); ui.setLyricsOpen(false) }
    Column(modifier.blockTouches()) {
        Row(
            Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (total > 56.dp.toPx()) close() },
                    ) { change, dy ->
                        total += dy
                        change.consume()
                    }
                }
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (slot != null) {
                val back = stringResource(R.string.ui_cd_back_to_record)
                Box(
                    Modifier
                        .size(64.dp)
                        .onGloballyPositioned(slot)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = back) { close() }
                        .semantics { contentDescription = back }
                )
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    np.track.title.ifBlank { stringResource(R.string.ui_unknown_title) },
                    style = MaterialTheme.typography.titleLarge,
                    color = ambient.content,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 2200, initialDelayMillis = 1800),
                )
                if (np.track.artist.isNotBlank()) {
                    Text(
                        np.track.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ambient.contentVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        LyricsBody(
            state = ui.lyrics,
            nowPlaying = np,
            showTranslation = ui.settings.lyricsTranslation,
            sources = ui.settings.enabledLyricsSources,
            haptics = ui.haptics,
            onSeek = { ui.commands.seekTo(it) },
            onEnable = { ui.vm.update { it.copy(lyricsEnabled = true) } },
            onRetry = { LyricsHub.retry() },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
        ControlPill(
            playing = np.playback.isPlaying,
            buffering = np.playback.buffering,
            capabilities = np.capabilities,
            haptics = ui.haptics,
            onPrevious = { ui.direction.value = -1; ui.commands.previous() },
            onPlayPause = { ui.commands.playPause() },
            onNext = { ui.direction.value = 1; ui.commands.next() },
            compact = true,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .burnInChrome(LocalBurnIn.current)
                .padding(top = 6.dp, bottom = 14.dp),
        )
    }
}

@Composable
internal fun WideLayout(ui: PlayerUi) {
    Row(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .weight(1.1f)
                .fillMaxHeight()
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Deck(ui, Modifier.aspectRatio(1f))
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .widthIn(max = 560.dp),
        ) {
            TopBar(ui)
            //The record stays put here: the lyrics take the place of the song's details
            Crossfade(targetState = ui.lyricsOpen && ui.np != null, modifier = Modifier.weight(1f), animationSpec = tween(350), label = "wideLyrics") { open ->
                val np = ui.np
                if (open && np != null) {
                    LyricsView(ui, np, slot = null, modifier = Modifier.fillMaxSize().padding(end = 8.dp))
                } else {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 24.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Spacer(Modifier.height(4.dp))
                        Panel(ui, centered = false, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
