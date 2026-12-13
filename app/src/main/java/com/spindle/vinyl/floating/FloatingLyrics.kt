package com.spindle.vinyl.floating

import android.app.Activity
import android.app.AppOpsManager
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.spindle.vinyl.R
import com.spindle.vinyl.core.BurnIn
import com.spindle.vinyl.core.FLOATING_TEXT_MAX
import com.spindle.vinyl.core.FLOATING_TEXT_MIN
import com.spindle.vinyl.core.FLOATING_TEXT_STEP
import com.spindle.vinyl.core.FloatingLines
import com.spindle.vinyl.core.Lyrics
import com.spindle.vinyl.core.LyricsHub
import com.spindle.vinyl.core.LyricsState
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.core.neighbourLines
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.SettingsRepository
import com.spindle.vinyl.ui.lyrics.LYRIC_LEAD_MS
import com.spindle.vinyl.ui.lyrics.effectiveLyrics
import com.spindle.vinyl.ui.lyrics.syncedLines
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

/**
 *  Floating lyrics: the line being sung, in a small window over other apps (see [LyricsWindow]),
 *  for whatever [PlayerHub] says is playing.
 *
 *  **What it shows.** The line being sung, with as many lines around it as [FloatingLines] says,
 *  dimmer with distance; under it its translation when the song has translations (the lyrics
 *  layer leaves them out when they are turned off). Before the first line, the song's name stands
 *  in for it. Without synced lyrics (plain lyrics, none, still loading, instrumental), the song's
 *  name, dimmed, alone.
 *
 *  **When.** Only while turned on, with lyrics on, with the overlay permission, with the screen on
 *  and while none of Spindle's own activities is started (they show lyrics already). Nothing
 *  playing hides it; [HIDE_AFTER_PAUSE_MS] after a pause (or after the last touch on it, whichever
 *  is later) it steps aside, and comes back when the music does.
 *
 *  **Cost.** No clock: it sleeps until the next line is due, and any change of song, position
 *  (a seek), play state, lyrics or settings starts the wait afresh. With the screen off or the
 *  feature off, nothing runs and the window is removed. The permission is re-checked when it
 *  changes (AppOps), when an activity of ours resumes, and whenever adding the window fails, so
 *  revoking it never crashes.
 */
object FloatingLyrics {
    private const val HIDE_AFTER_PAUSE_MS = 5_000L

    private val permitted = MutableStateFlow(false)
    /** One of Spindle's activities is started */
    private val appVisible = MutableStateFlow(false)
    private val screenOn = MutableStateFlow(true)
    /** elapsedRealtime of the last touch on the floating lyrics */
    private val touchedAt = MutableStateFlow(0L)

    /** Main thread only; created when first shown, dropped by [trimMemory] while hidden */
    private var window: LyricsWindow? = null
    /** Burn-in protection's pixel shift, in pixels (main thread) */
    private var shift = 0 to 0
    private lateinit var app: Application
    private lateinit var scope: CoroutineScope

    private data class Conditions(val permitted: Boolean, val appVisible: Boolean, val screenOn: Boolean)

    private data class Input(
        val settings: Settings,
        val nowPlaying: NowPlaying?,
        val lyrics: LyricsState,
        val conditions: Conditions,
        val touchedAt: Long,
    )

    fun start(app: Application, scope: CoroutineScope) {
        this.app = app
        this.scope = scope
        recheckPermission()
        watchActivities(app)
        watchScreen(app)
        watchPermission(app)

        //Only what is shown matters: not the session list, art bitmaps or custom actions
        val nowPlaying = PlayerHub.state
            .map { it.nowPlaying }
            .distinctUntilChanged { a, b -> a?.track == b?.track && a?.playback == b?.playback && a?.palette == b?.palette }
        val conditions = combine(permitted, appVisible, screenOn, ::Conditions)
        scope.launch {
            combine(SettingsRepository.get(app).settings, nowPlaying, LyricsHub.state, conditions, touchedAt, ::Input)
                .collectLatest { run(it) }
        }
        //Burn-in protection: the window drifts round a small orbit, a pixel at a time, while the screen is on
        scope.launch {
            val shifting = SettingsRepository.get(app).settings.map { it.oledProtection && it.floatingLyrics }.distinctUntilChanged()
            combine(shifting, screenOn) { on, screen -> on to screen }.collectLatest { (on, screen) ->
                if (!on) setShift(0 to 0)
                if (!on || !screen) return@collectLatest
                BurnIn.walkOrbit(app.resources.displayMetrics.density, shift, SystemClock::elapsedRealtime, ::setShift)
            }
        }
    }

    private fun setShift(px: Pair<Int, Int>) {
        shift = px
        window?.setShift(px.first, px.second)
    }

    /** The process is trimming memory: let go of a window that isn't showing. */
    fun trimMemory() {
        val w = window ?: return
        if (w.isShowing) return
        w.release()
        window = null
    }

    private fun recheckPermission() {
        permitted.value = OverlayPermission.isGranted(app)
    }

    /** Shows [input] until it is replaced: one wake-up per line while playing, none while paused. */
    private suspend fun run(input: Input) {
        val s = input.settings
        val c = input.conditions
        val np = input.nowPlaying
        if (!s.floatingLyrics || !s.lyricsEnabled || !c.permitted || c.appVisible || !c.screenOn || np == null) {
            window?.hide()
            return
        }
        val lyrics = effectiveLyrics(input.lyrics, np, s.lyricsEnabled).syncedLines()
        val look = lookOf(s, np)
        val playback = np.playback
        val speed = playback.speed.takeIf { it > 0f } ?: 1f
        while (true) {
            val now = SystemClock.elapsedRealtime()
            //Paused: shown until a while after the pause or the last touch, then hidden until playing again
            val hideIn = if (playback.isPlaying) null else HIDE_AFTER_PAUSE_MS - (now - max(playback.updateTimeElapsed, input.touchedAt))
            if (hideIn != null && hideIn <= 0) {
                window?.hide()
                return
            }
            val pos = np.positionAt(now) + LYRIC_LEAD_MS
            val index = lyrics?.lineIndexAt(pos) ?: -1
            val w = window ?: LyricsWindow(app, Actions).also {
                window = it
                it.setShift(shift.first, shift.second)
            }
            if (!w.show(look, rowsOf(np, lyrics, index, s.floatingLines), playback.isPlaying) { np.positionAt(SystemClock.elapsedRealtime()) + LYRIC_LEAD_MS }) {
                recheckPermission()
                return
            }
            val nextLine = if (playback.isPlaying) lyrics?.lines?.getOrNull(index + 1)?.let { ((it.timeMs - pos) / speed).toLong() + 8L } else null
            val wait = listOfNotNull(nextLine, hideIn).minOrNull() ?: return
            delay(wait.coerceIn(16L, 60_000L))
        }
    }

    /**
     *  The rows for line [index] (-1: before the first, where the song's name stands in for it).
     *  The same rows, in the same slots, for every line of a song: the window keeps its size.
     */
    private fun rowsOf(np: NowPlaying, lyrics: Lyrics?, index: Int, shown: FloatingLines): List<LyricRow> {
        val song = listOf(np.track.title, np.track.artist).filter { it.isNotBlank() }.joinToString(" · ")
        val lines = lyrics?.lines
        val translated = lines?.any { !it.translation.isNullOrBlank() } == true
        val rows = ArrayList<LyricRow>(shown.count + 1)
        //The neighbours skip blank lines (gaps between verses): ♪ only for the line being sung
        val around = neighbourLines(lines, index, shown.before, shown.after)
        for ((p, k) in around.withIndex()) {
            val distance = abs(p - shown.before)
            val slot = when (distance) {
                0 -> Slot.Current
                1 -> Slot.Near
                else -> Slot.Far
            }
            val line = lines?.getOrNull(k)
            val text = when {
                lines == null -> if (distance == 0) song else ""
                k == -1 -> song
                line == null -> ""
                line.text.isBlank() -> if (distance == 0) "♪" else ""
                else -> line.text
            }
            rows += LyricRow(slot, text, standIn = line == null || line.text.isBlank(), words = if (distance == 0) line?.words else null)
            if (distance == 0 && translated) rows += LyricRow(Slot.Translation, line?.translation.orEmpty())
        }
        return rows
    }

    private fun lookOf(s: Settings, np: NowPlaying) = LyricsWindow.Look(
        textSizeSp = s.floatingTextSize,
        textColor = FloatingColors.text(s.floatingColor, np.palette, s.skin).let { if (s.oledProtection) BurnIn.dimmed(it) else it },
        panelColor = FloatingColors.panel(np.palette),
        background = s.floatingBackground,
        locked = s.floatingLocked,
        canShrink = s.floatingTextSize > FLOATING_TEXT_MIN,
        canGrow = s.floatingTextSize < FLOATING_TEXT_MAX,
        lines = s.floatingLines,
        width = s.floatingWidth,
        x = s.floatingX,
        y = s.floatingY,
    )

    private fun update(transform: (Settings) -> Settings) {
        scope.launch { SettingsRepository.get(app).update(transform) }
    }

    /** What the user does on the floating lyrics */
    private object Actions : LyricsWindow.Listener {
        override fun onMoved(x: Float, y: Float) = update { it.copy(floatingX = x, floatingY = y) }

        override fun onTouched() {
            touchedAt.value = SystemClock.elapsedRealtime()
        }

        override fun onLock() {
            update { it.copy(floatingLocked = true) }
            //Otherwise there is no telling how to get them back
            Toast.makeText(app, R.string.float_locked_toast, Toast.LENGTH_LONG).show()
        }

        override fun onTextSize(step: Int) = update {
            it.copy(floatingTextSize = (it.floatingTextSize + step * FLOATING_TEXT_STEP).coerceIn(FLOATING_TEXT_MIN, FLOATING_TEXT_MAX))
        }

        override fun onResized(textSizeSp: Float, width: Float, x: Float, y: Float) = update {
            it.copy(floatingTextSize = textSizeSp, floatingWidth = width, floatingX = x, floatingY = y)
        }

        override fun onLines() = update {
            it.copy(floatingLines = FloatingLines.entries[(it.floatingLines.ordinal + 1) % FloatingLines.entries.size])
        }

        override fun onClose() = update { it.copy(floatingLyrics = false) }
    }

    /** Tracks whether an activity of ours is started; a resume may also follow a visit to the permission screen. */
    private fun watchActivities(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var started = 0

            override fun onActivityStarted(activity: Activity) {
                started++
                appVisible.value = true
            }

            override fun onActivityStopped(activity: Activity) {
                started = max(0, started - 1)
                appVisible.value = started > 0
            }

            override fun onActivityResumed(activity: Activity) = recheckPermission()
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun watchScreen(app: Application) {
        screenOn.value = app.getSystemService(PowerManager::class.java).isInteractive
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                screenOn.value = intent.action == Intent.ACTION_SCREEN_ON
            }
        }, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** The permission can be granted or revoked while we run, from Settings or the shell. */
    private fun watchPermission(app: Application) {
        val main = Handler(Looper.getMainLooper())
        val recheck = Runnable(::recheckPermission)
        app.getSystemService(AppOpsManager::class.java).startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, app.packageName) { _, _ ->
            //Called on a binder thread, and on some versions a moment before canDrawOverlays() agrees
            main.post(recheck)
            main.postDelayed(recheck, 500)
        }
    }
}
