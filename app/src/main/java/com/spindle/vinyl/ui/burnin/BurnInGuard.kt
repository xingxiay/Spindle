package com.spindle.vinyl.ui.burnin

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Resources
import android.os.SystemClock
import android.provider.Settings as SystemSettings
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.spindle.vinyl.core.BurnIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlin.math.pow

/**
 *  OLED burn-in protection in the app (see [BurnIn] for the numbers): present only while the
 *  setting is on, so with it off nothing here exists or runs.
 *
 *  Everything it changes is read in layer blocks or effects, never in composition: the shift moves
 *  the player's layer a pixel at a time, the button fade is one [Animatable] read in layers, the
 *  dim is the window's brightness. Idle, it costs a coroutine waiting on a timer.
 */
@Stable
class BurnInGuard {
    /** The player's content, offset in pixels (see [BurnIn.orbit]) */
    var shiftX by mutableIntStateOf(0)
        private set
    var shiftY by mutableIntStateOf(0)
        private set

    private var counted by mutableStateOf(BurnIn.Idle.Awake)

    /** How long it has been untouched, as a stage; always awake while exploring by touch */
    val idle: BurnIn.Idle get() = if (touchExploration) BurnIn.Idle.Awake else counted

    /** The player shows a song with nothing over it: its buttons may fade */
    var playerActive by mutableStateOf(false)

    /** TalkBack (or the like) explores by touch: touches don't come as touches, so never fade, dim or shield */
    var touchExploration by mutableStateOf(false)

    /** The window is dimmed right now */
    var dimmed by mutableStateOf(false)
        internal set

    /** 1 = the buttons show, 0 = faded out; read in layers only */
    internal val chrome = Animatable(1f)

    /** The buttons, seek bar and times, faded while idle: put on each of them */
    val chromeLayer: Modifier = Modifier.graphicsLayer { alpha = chrome.value }

    val chromeHidden: Boolean get() = playerActive && idle >= BurnIn.Idle.ChromeHidden

    /** The next touch only wakes the screen: the buttons it would land on can't be seen */
    val shielding: Boolean get() = chromeHidden || dimmed

    private data class Touch(val seq: Long, val atMs: Long, val down: Boolean)

    private val touches = MutableStateFlow(Touch(0, SystemClock.elapsedRealtime(), down = false))

    fun touchStarted() {
        counted = BurnIn.Idle.Awake
        touches.update { Touch(it.seq + 1, SystemClock.elapsedRealtime(), down = true) }
    }

    fun touchEnded() {
        touches.update { Touch(it.seq + 1, SystemClock.elapsedRealtime(), down = false) }
    }

    /** Counts the idle time, one wake-up per stage; a touch starts it afresh. */
    internal suspend fun watchIdle() {
        //Back on screen counts as a touch: the time away doesn't
        touchStarted()
        touchEnded()
        touches.collectLatest { t ->
            if (t.down) {
                counted = BurnIn.Idle.Awake
                return@collectLatest
            }
            while (true) {
                val idleMs = SystemClock.elapsedRealtime() - t.atMs
                counted = BurnIn.Idle.at(idleMs)
                val next = BurnIn.Idle.nextIn(idleMs) ?: break
                delay(next)
            }
        }
    }

    /** Walks the orbit, a pixel at a time, a new place every [BurnIn.Timing.shiftEveryMs]. */
    internal suspend fun walkOrbit(density: Float) {
        BurnIn.walkOrbit(density, shiftX to shiftY, SystemClock::elapsedRealtime) { (x, y) ->
            shiftX = x
            shiftY = y
        }
    }

    /** Fades the buttons out slowly when idle; back quickly on a touch. */
    internal suspend fun fadeChrome() {
        snapshotFlow { chromeHidden }.distinctUntilChanged().collectLatest { hidden ->
            if (hidden) chrome.animateTo(0f, tween(1_400)) else chrome.animateTo(1f, tween(140))
        }
    }
}

/** The guard while OLED burn-in protection is on, else null */
val LocalBurnIn = staticCompositionLocalOf<BurnInGuard?> { null }

/** [BurnInGuard.chromeLayer] when protection is on */
fun Modifier.burnInChrome(guard: BurnInGuard?): Modifier = if (guard == null) this else then(guard.chromeLayer)

/** Notes every touch on the app, without taking it: put on the app's root. */
fun Modifier.burnInTouches(guard: BurnInGuard?): Modifier = if (guard == null) this else pointerInput(guard) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        guard.touchStarted()
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
            } while (event.changes.any { it.pressed })
        } finally {
            guard.touchEnded()
        }
    }
}

/**
 *  Runs the guard: idle stages, the orbit, the button fade, TalkBack's state, and while [keptOn]
 *  (Spindle keeps the screen on) the dim and, after long enough, letting the screen sleep.
 *  The window's brightness and keep-screen-on are put back when it leaves.
 */
@Composable
fun BurnInEffects(guard: BurnInGuard, activity: Activity?, keptOn: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current.density
    val view = LocalView.current
    LaunchedEffect(guard, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { guard.watchIdle() } }
    LaunchedEffect(guard, lifecycle, density) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { guard.walkOrbit(density) } }
    LaunchedEffect(guard) { guard.fadeChrome() }
    DisposableEffect(guard) {
        val am = view.context.getSystemService(AccessibilityManager::class.java)
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { guard.touchExploration = it }
        guard.touchExploration = am?.isTouchExplorationEnabled == true
        am?.addTouchExplorationStateChangeListener(listener)
        onDispose { am?.removeTouchExplorationStateChangeListener(listener) }
    }
    //The dim: eased down in a couple of dozen window updates, straight back on a touch
    LaunchedEffect(guard, keptOn, activity) {
        if (activity == null) return@LaunchedEffect
        snapshotFlow { keptOn && guard.idle >= BurnIn.Idle.Dimmed }.distinctUntilChanged().collectLatest { dim ->
            if (!dim) {
                guard.dimmed = false
                setBrightness(activity, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
                return@collectLatest
            }
            guard.dimmed = true
            val start = currentBrightness(activity)
            val end = minOf(start, BurnIn.DIM_BRIGHTNESS)
            for (i in 1..BurnIn.DIM_STEPS) {
                //Even steps to the eye: brightness is perceived roughly logarithmically
                val t = i.toFloat() / BurnIn.DIM_STEPS
                setBrightness(activity, start * (end / start).pow(t))
                delay(BurnIn.DIM_RAMP_MS / BurnIn.DIM_STEPS)
            }
        }
    }
    DisposableEffect(guard, activity) {
        onDispose {
            guard.dimmed = false
            activity?.let { setBrightness(it, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
        }
    }
}

/** Should Spindle keep the screen on: [keptOn] unless idle long enough to let it sleep */
fun BurnInGuard?.keepsScreenOn(keptOn: Boolean): Boolean = keptOn && this?.idle != BurnIn.Idle.Sleep

/** Swallows the touch that wakes the screen while the buttons are faded or the screen dimmed. */
@Composable
fun WakeShield(guard: BurnInGuard) {
    if (!guard.shielding) return
    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
    )
}

private fun setBrightness(activity: Activity, value: Float) {
    val lp = activity.window.attributes
    if (lp.screenBrightness == value) return
    lp.screenBrightness = value
    activity.window.attributes = lp
}

/**
 *  The brightness the dim starts from: the window's own if set, else the system's (0..1, see
 *  [BurnIn.systemBrightness]); when that can't be trusted, the dim's own level, so it never flashes.
 */
private fun currentBrightness(activity: Activity): Float {
    val own = activity.window.attributes.screenBrightness
    if (own >= 0f) return own.coerceIn(BurnIn.DIM_BRIGHTNESS, 1f)
    val resolver = activity.contentResolver
    //Hidden setting: missing before Android 11, and may be unreadable (SecurityException) on some builds
    val float = try {
        SystemSettings.System.getFloat(resolver, SCREEN_BRIGHTNESS_FLOAT)
    } catch (_: Exception) {
        null
    }
    val setting = try {
        SystemSettings.System.getInt(resolver, SystemSettings.System.SCREEN_BRIGHTNESS)
    } catch (_: Exception) {
        null
    }
    val system = BurnIn.systemBrightness(float, setting, brightnessSettingMaximum()) ?: return BurnIn.DIM_BRIGHTNESS
    return system.coerceIn(BurnIn.DIM_BRIGHTNESS, 1f)
}

private const val SCREEN_BRIGHTNESS_FLOAT = "screen_brightness_float"

/** The device's top SCREEN_BRIGHTNESS value (255 on stock Android, 4095 or more on some OEM ROMs), null if unknown */
@SuppressLint("DiscouragedApi")
private fun brightnessSettingMaximum(): Int? {
    val res = Resources.getSystem()
    val id = res.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
    if (id == 0) return null
    return try {
        res.getInteger(id).takeIf { it > 0 }
    } catch (_: Resources.NotFoundException) {
        null
    }
}
