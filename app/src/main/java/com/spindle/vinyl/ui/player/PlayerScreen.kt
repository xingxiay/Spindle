package com.spindle.vinyl.ui.player

import com.spindle.vinyl.ui.glass.Thickness
import androidx.compose.runtime.snapshotFlow
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.ui.glass.LocalEffects
import com.spindle.vinyl.ui.glass.holdsStillUnderSettings
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spindle.vinyl.core.LyricsHub
import com.spindle.vinyl.core.LyricsState
import com.spindle.vinyl.ui.lyrics.effectiveLyrics
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.ui.SpindleViewModel
import com.spindle.vinyl.ui.burnin.LocalBurnIn
import com.spindle.vinyl.ui.burnin.WakeShield
import com.spindle.vinyl.ui.settings.SettingsPage
import com.spindle.vinyl.ui.turntable.DeckDriver
import com.spindle.vinyl.ui.turntable.DeckMotion
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.MusicApp
import com.spindle.vinyl.ui.util.rememberHaptics
import kotlinx.coroutines.delay

enum class PlayerSheet { None, Sessions, Library, Settings }

/** Everything the layouts need, gathered once */
internal class PlayerUi(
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
    //The sheet last opened, kept while it slides away (the player's look follows it until it's gone)
    var lastSheet by remember { mutableStateOf(PlayerSheet.None) }
    if (sheet != PlayerSheet.None) lastSheet = sheet
    var lyricsOpen by rememberSaveable { mutableStateOf(false) }
    val rawLyrics by LyricsHub.state.collectAsStateWithLifecycle()
    val lyrics = effectiveLyrics(rawLyrics, state.nowPlaying, settings.lyricsEnabled)
    DeckDriver(vm.spin, vm.deckMotion, state.nowPlaying, settings, frozen = vm.playerCovered && holdsStillUnderSettings(LocalEffects.current))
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
            vm.settingsHomeRequests++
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
                    //(Settings is a sheet now, the player showing above it: it is drawn under it too)
                    val r = recede.value
                    val s = 1f - 0.06f * r
                    scaleX = s
                    scaleY = s
                    val blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    //The playlists sheet is glass the player should be seen through, sharp: no blur behind it
                    val blur = if (blurs && r > 0.01f && lastSheet != PlayerSheet.Library) (10 * r).dp.toPx() else 0f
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
        //Thinner glass than the other sheets: the player shows through, bent at the edges
        GlassSheet(visible = sheet == PlayerSheet.Library, onDismiss = { sheet = PlayerSheet.None }, thickness = Thickness.Thin) {
            LibrarySheet(np = state.nowPlaying, playlists = settings.savedPlaylists, vm = vm, haptics = haptics, onClose = { sheet = PlayerSheet.None })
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
