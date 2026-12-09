package com.spindle.vinyl.ui

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.SettingsOverride
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.core.resolved
import com.spindle.vinyl.core.ThemeMode
import com.spindle.vinyl.ui.burnin.BurnInEffects
import com.spindle.vinyl.ui.burnin.BurnInGuard
import com.spindle.vinyl.ui.burnin.LocalBurnIn
import com.spindle.vinyl.ui.burnin.burnInTouches
import com.spindle.vinyl.ui.burnin.keepsScreenOn
import com.spindle.vinyl.ui.glass.BACKDROP_KEY
import com.spindle.vinyl.ui.glass.LocalHaze
import com.spindle.vinyl.ui.glass.holdsStillUnderSettings
import com.spindle.vinyl.ui.glass.LocalEffects
import com.spindle.vinyl.ui.onboarding.OnboardingScreen
import com.spindle.vinyl.ui.onboarding.OnboardingState
import com.spindle.vinyl.ui.player.SkinBackdrop
import com.spindle.vinyl.ui.player.PlayerScreen
import com.spindle.vinyl.ui.settings.openNotificationSettings
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.SpindleTheme
import com.spindle.vinyl.ui.theme.isDark
import com.spindle.vinyl.ui.util.rememberHaptics
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

class MainActivity : ComponentActivity() {
    private val vm: SpindleViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        //No grey scrim behind 3-button navigation: the glass is the chrome
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        DemoMode.handle(this, intent)
        DemoMode.handleBurnIn(this, intent)
        //Not when brought back from Recents, which hands over the intent the task started with
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) openSettingsIfAsked(intent)
        setContent {
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                vm.onNotificationPermissionResult()
            }
            SpindleApp(vm) {
                if (Build.VERSION.SDK_INT >= 33) {
                    //Once denied for good the system answers without showing anything: take the user
                    //to the app's notification settings instead of silently doing nothing
                    if (vm.askedNotifications && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                        openNotificationSettings(this)
                    } else {
                        vm.askedNotifications = true
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        //The user may be back from granting access in Settings
        vm.refresh()
        //Re-read the players' sessions now: a callback the system dropped while we were away
        //would otherwise leave the record showing nothing until the next resync
        com.spindle.vinyl.media.MediaLayer.onForeground(application)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DemoMode.handle(this, intent)
        DemoMode.handleBurnIn(this, intent)
        openSettingsIfAsked(intent)
        vm.refresh()
    }

    /** App info's and the Quick Settings tile's "settings" shortcuts open the settings over the player (once there is one). */
    private fun openSettingsIfAsked(intent: Intent?) {
        val action = intent?.action
        if ((action == Intent.ACTION_APPLICATION_PREFERENCES || action == TileService.ACTION_QS_TILE_PREFERENCES) && vm.accessGranted.value) {
            vm.settingsRequested = true
        }
    }

    fun applySystemBars(dark: Boolean, immersive: Boolean) {
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (immersive) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
fun SpindleApp(vm: SpindleViewModel, requestNotifications: () -> Unit) {
    val state by vm.player.collectAsStateWithLifecycle()
    val loaded by vm.settings.collectAsStateWithLifecycle()
    val access by vm.accessGranted.collectAsStateWithLifecycle()
    val notificationsAllowed by vm.notificationsAllowed.collectAsStateWithLifecycle()
    val batteryUnrestricted by vm.batteryUnrestricted.collectAsStateWithLifecycle()
    val overlayAllowed by vm.overlayAllowed.collectAsStateWithLifecycle()
    val apps by vm.musicApps.collectAsStateWithLifecycle()
    val settings = (loaded ?: Settings()).let { SettingsOverride.transform?.invoke(it) ?: it }
    val albumDark = when (settings.themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }
    //Fixed skins are light or dark by design; only Album follows the theme mode
    val dark = settings.skin.isDark(albumDark)
    val view = LocalView.current
    val activity = view.context as? MainActivity
    val stage = vm.stage && access
    LaunchedEffect(dark, stage) { activity?.applySystemBars(dark, stage) }
    val keepOn = settings.keepScreenOn || stage
    val burnIn = remember(settings.oledProtection) { if (settings.oledProtection) BurnInGuard() else null }
    if (burnIn != null) BurnInEffects(burnIn, activity, keepOn)
    //With burn-in protection, a long idle lets the system's timeout turn the screen off (read here, not in composition)
    LaunchedEffect(keepOn, burnIn) {
        snapshotFlow { burnIn.keepsScreenOn(keepOn) }.collect { view.keepScreenOn = it }
    }
    DisposableEffect(Unit) {
        onDispose { view.keepScreenOn = false }
    }

    val np = if (access) state.nowPlaying else null
    SpindleTheme(palette = np?.palette, skin = settings.skin, albumDark = albumDark) {
        val haze = rememberHazeState()
        val ambient = LocalAmbient.current
        CompositionLocalProvider(LocalHaze provides haze, LocalEffects provides settings.effects.resolved(), LocalBurnIn provides burnIn) {
            Box(
                Modifier
                    .fillMaxSize()
                    .burnInTouches(burnIn)
                    //Read while drawing: the colour crossfade doesn't recompose the app
                    .drawBehind { drawRect(ambient.base) }
            ) {
                SkinBackdrop(
                    skin = settings.skin,
                    art = np?.art,
                    artKey = np?.artKey,
                    strength = settings.ambientStrength,
                    //Below Quality the backdrop holds still while Settings covers it
                    drifting = np?.playback?.isPlaying == true && !(vm.playerCovered && holdsStillUnderSettings(settings.effects.resolved())),
                    modifier = Modifier
                        .fillMaxSize()
                        .hazeSource(haze, zIndex = 0f, key = BACKDROP_KEY),
                )
                if (loaded != null) {
                    //The guide stays until its last button, even once access is on; after that only lost access brings it back
                    AnimatedContent(
                        targetState = access && settings.onboardingDone,
                        transitionSpec = {
                            (fadeIn(tween(600, delayMillis = 150)) + scaleIn(tween(700), initialScale = 0.94f))
                                .togetherWith(fadeOut(tween(300)) + scaleOut(tween(400), targetScale = 1.04f))
                        },
                        label = "access",
                    ) { granted ->
                        if (granted) {
                            PlayerScreen(
                                vm = vm,
                                state = state,
                                settings = settings,
                                apps = apps,
                                notificationsAllowed = notificationsAllowed,
                                onRequestNotifications = requestNotifications,
                            )
                        } else {
                            OnboardingScreen(
                                state = OnboardingState(access, notificationsAllowed, batteryUnrestricted, overlayAllowed),
                                returning = settings.onboardingDone,
                                canAskNotifications = { vm.needsNotificationPermission() && !vm.askedNotifications },
                                haptics = rememberHaptics(settings.haptics),
                                onRequestNotifications = requestNotifications,
                                onFinish = vm::finishOnboarding,
                            )
                        }
                    }
                }
            }
        }
    }
}
