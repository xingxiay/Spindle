package com.spindle.vinyl.ui.player

import androidx.compose.runtime.snapshotFlow
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.ui.glass.LocalEffects
import com.spindle.vinyl.core.StageLines
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import com.spindle.vinyl.ui.lyrics.LyricWindow
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.rounded.FormatSize
import com.spindle.vinyl.core.StageLyrics
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.material.icons.rounded.Lyrics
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spindle.vinyl.core.LyricsHub
import com.spindle.vinyl.core.LyricsState
import com.spindle.vinyl.ui.glass.blockTouches
import com.spindle.vinyl.ui.lyrics.LyricTicker
import com.spindle.vinyl.ui.lyrics.LyricsBody
import com.spindle.vinyl.ui.lyrics.effectiveLyrics
import com.spindle.vinyl.ui.lyrics.syncedLines
import com.spindle.vinyl.ui.turntable.ArmRoomSpring
import com.spindle.vinyl.ui.turntable.DeckGeometry
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.ui.SpindleViewModel
import com.spindle.vinyl.ui.burnin.LocalBurnIn
import com.spindle.vinyl.ui.burnin.WakeShield
import com.spindle.vinyl.ui.burnin.burnInChrome
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.CONTENT_KEY
import com.spindle.vinyl.ui.glass.DECK_KEY
import com.spindle.vinyl.ui.glass.LocalHaze
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.settings.SettingsPage
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.turntable.DeckDriver
import com.spindle.vinyl.ui.turntable.DeckMotion
import com.spindle.vinyl.ui.turntable.TurntableDeck
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.MusicApp
import com.spindle.vinyl.ui.util.rememberHaptics
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay

enum class PlayerSheet { None, Sessions, Settings }

/** Everything the layouts need, gathered once */
private class PlayerUi(
    val vm: SpindleViewModel,
    val state: PlayerState,
    val settings: Settings,
    val apps: List<MusicApp>,
    val haptics: Haptics,
    val scrub: MutableState<Long?>,
    val direction: SlideDirection,
    val motion: DeckMotion,
    val openSheet: (PlayerSheet) -> Unit,
    /** What the lyrics view shows, already matched to the playing song */
    val lyrics: LyricsState,
    val lyricsOpen: Boolean,
    val setLyricsOpen: (Boolean) -> Unit,
) {
    val np: NowPlaying? get() = state.nowPlaying
    //Always the current commands: the media layer installs its own once connected
    val commands get() = PlayerHub.commands
}

@Composable
fun PlayerScreen(
    vm: SpindleViewModel,
    state: PlayerState,
    settings: Settings,
    apps: List<MusicApp>,
    notificationsAllowed: Boolean,
    onRequestNotifications: () -> Unit,
) {
    val haptics = rememberHaptics(settings.haptics)
    val scrub = remember { mutableStateOf<Long?>(null) }
    val direction = remember { SlideDirection() }
    var sheet by rememberSaveable { mutableStateOf(PlayerSheet.None) }
    var lyricsOpen by rememberSaveable { mutableStateOf(false) }
    val rawLyrics by LyricsHub.state.collectAsStateWithLifecycle()
    val lyrics = effectiveLyrics(rawLyrics, state.nowPlaying, settings.lyricsEnabled)
    DeckDriver(vm.spin, vm.deckMotion, state.nowPlaying, settings, frozen = vm.playerCovered && LocalEffects.current != Effects.Quality)
    val ui = remember(vm, state, settings, apps, haptics, scrub, direction, lyrics, lyricsOpen) {
        PlayerUi(vm, state, settings, apps, haptics, scrub, direction, vm.deckMotion, { sheet = it }, lyrics, lyricsOpen) { lyricsOpen = it }
    }

    //The pinned card needs notification permission; ask once (ever), a moment after the player appears
    LaunchedEffect(settings.pinNotification) {
        if (settings.pinNotification && vm.needsNotificationPermission() && !vm.askedNotifications) {
            delay(1200)
            onRequestNotifications()
        }
    }
    BackHandler(vm.stage && sheet == PlayerSheet.None) { vm.stage = false }
    BackHandler(lyricsOpen && !vm.stage && sheet == PlayerSheet.None) { lyricsOpen = false }
    //Nothing playing: nothing to read along to
    LaunchedEffect(state.nowPlaying == null) { if (state.nowPlaying == null) lyricsOpen = false }
    //Opened through a "settings" shortcut
    LaunchedEffect(vm.settingsRequested) {
        if (vm.settingsRequested) {
            sheet = PlayerSheet.Settings
            vm.settingsRequested = false
        }
    }
    //Nothing left to switch between: close the switcher
    LaunchedEffect(state.sessions.isEmpty()) { if (state.sessions.isEmpty() && sheet == PlayerSheet.Sessions) sheet = PlayerSheet.None }

    //Read in the layer block only: a sheet animating in or out never recomposes the player
    val recede = animateFloatAsState(if (sheet != PlayerSheet.None) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 300f), label = "recede")
    LaunchedEffect(Unit) {
        snapshotFlow { sheet == PlayerSheet.Settings && recede.value == 1f }.collect { vm.playerCovered = it }
    }
    val burnIn = LocalBurnIn.current
    //Only a song on the player, with nothing over it, fades its buttons when left alone
    val playerActive = state.nowPlaying != null && sheet == PlayerSheet.None
    LaunchedEffect(burnIn, playerActive) { burnIn?.playerActive = playerActive }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    //Burn-in protection's pixel shift: whole pixels, moved a step at a time
                    if (burnIn != null) {
                        translationX = burnIn.shiftX.toFloat()
                        translationY = burnIn.shiftY.toFloat()
                    }
                    val r = recede.value
                    val s = 1f - 0.06f * r
                    scaleX = s
                    scaleY = s
                    //With real blur (API 31+) the settled Settings pane is opaque and its glass samples
                    //the haze sources directly: stop drawing, and blurring, a player nobody can see
                    val blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    val covered = blurs && sheet == PlayerSheet.Settings && r == 1f
                    alpha = if (covered) 0f else 1f
                    val blur = if (blurs && r > 0.01f && !covered) (10 * r).dp.toPx() else 0f
                    renderEffect = if (blur > 0f) BlurEffect(blur, blur, TileMode.Clamp) else null
                    clip = blur > 0f
                }
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth > maxHeight
                Crossfade(targetState = vm.stage, animationSpec = tween(450), label = "stage") { stage ->
                    when {
                        stage -> StageLayout(ui, wide, large = minOf(maxWidth, maxHeight) >= 600.dp)
                        wide -> WideLayout(ui)
                        else -> TallLayout(ui)
                    }
                }
            }
        }

        GlassSheet(visible = sheet == PlayerSheet.Sessions, onDismiss = { sheet = PlayerSheet.None }) {
            SessionsList(
                sessions = state.sessions,
                haptics = haptics,
                onSelect = {
                    PlayerHub.commands.selectSession(it.sessionId)
                    sheet = PlayerSheet.None
                },
                onHide = { s, hide -> vm.setHidden(s.source.packageName, hide) },
            )
        }
        SettingsPage(
            visible = sheet == PlayerSheet.Settings,
            onClose = { sheet = PlayerSheet.None },
            vm = vm,
            settings = settings,
            state = state,
            notificationsAllowed = notificationsAllowed,
            onRequestNotifications = onRequestNotifications,
        )
        //Over everything: the touch that wakes faded buttons or a dimmed screen does only that
        if (burnIn != null) WakeShield(burnIn)
    }
}

@Composable
private fun Deck(ui: PlayerUi, modifier: Modifier, collapse: () -> Float = { 0f }) {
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
        scrub = ui.scrub,
        modifier = modifier,
        deckLayer = Modifier.hazeSource(haze, zIndex = 1f, key = DECK_KEY),
        collapse = collapse,
    )
}

@Composable
private fun TopBar(ui: PlayerUi, modifier: Modifier = Modifier) {
    val np = ui.np
    Row(
        modifier
            .burnInChrome(LocalBurnIn.current)
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) {
            if (np != null) {
                SourceChip(np.source, ui.haptics, onOpen = { ui.commands.openSourceApp() })
            }
        }
        if (ui.state.sessions.size > 1) {
            GlassIconButton(
                Icons.Rounded.SwapHoriz,
                stringResource(R.string.ui_cd_switch_player, ui.state.sessions.size),
                onClick = { ui.haptics.click(); ui.openSheet(PlayerSheet.Sessions) },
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
            )
        }
        GlassIconButton(
            Icons.Rounded.Fullscreen,
            stringResource(R.string.ui_cd_stage),
            onClick = { ui.haptics.click(); ui.vm.stage = true },
        )
        GlassIconButton(
            Icons.Rounded.Tune,
            stringResource(R.string.ui_cd_settings),
            onClick = { ui.haptics.click(); ui.openSheet(PlayerSheet.Settings) },
        )
    }
}

@Composable
private fun Panel(ui: PlayerUi, centered: Boolean, modifier: Modifier = Modifier, swipeForLyrics: Boolean = false) {
    val haze = LocalHaze.current
    val np = ui.np
    Column(
        modifier.hazeSource(haze, zIndex = 2f, key = CONTENT_KEY),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Crossfade(targetState = np == null, animationSpec = tween(500), label = "idle") { idle ->
            if (idle || np == null) {
                IdlePanel(
                    connected = ui.state.listenerConnected,
                    apps = ui.apps,
                    haptics = ui.haptics,
                    onResume = { ui.commands.play() },
                    modifier = Modifier.fillMaxWidth(),
                    centered = centered,
                )
            } else {
                NowPlayingPanel(ui, np, centered, swipeForLyrics)
            }
        }
    }
}

@Composable
private fun NowPlayingPanel(ui: PlayerUi, np: NowPlaying, centered: Boolean, swipeForLyrics: Boolean) {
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
        TrackInfo(
            nowPlaying = np,
            haptics = ui.haptics,
            direction = ui.direction,
            onNext = { ui.commands.next() },
            onPrevious = { ui.commands.previous() },
            centered = centered,
            modifier = Modifier.fillMaxWidth(),
        )
        //The line being sung, when there are synced lyrics; keeps the last ones while it folds away
        val lines = ui.lyrics.syncedLines()
        val shown = remember { mutableStateOf(lines) }
        if (lines != null) shown.value = lines
        AnimatedVisibility(
            visible = lines != null,
            enter = expandVertically(spring(dampingRatio = 0.9f, stiffness = 380f)) + fadeIn(tween(300, delayMillis = 80)),
            exit = shrinkVertically(tween(250)) + fadeOut(tween(150)),
        ) {
            shown.value?.let {
                LyricTicker(it, np, onOpen = { openLyrics() }, centered = centered, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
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
}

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
private fun TallLayout(ui: PlayerUi) {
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
            neteaseOn = ui.settings.lyricsNetease,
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
private fun WideLayout(ui: PlayerUi) {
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
private fun StageLayout(ui: PlayerUi, wide: Boolean, large: Boolean) {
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
                        neteaseOn = ui.settings.lyricsNetease,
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
            else -> LyricTicker(synced, np, onOpen = null, centered = centered, scale = lyricScale, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}
