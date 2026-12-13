package com.spindle.vinyl.media

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.spindle.vinyl.core.PlayerCommands

/**
 *  [PlayerCommands] for the whole app. Callable from any thread (receivers, UI): work that needs
 *  session state hops to the main thread. Without a session to control (no access yet, listener
 *  not bound, nothing shown) transport commands become system media key events, which the system
 *  routes to the most recent player and can even resume it.
 */
internal class MediaCommands(private val context: Context) : PlayerCommands {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)

    override fun play() = onMain { if (!SessionTracker.play()) mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY) }

    override fun pause() = onMain { if (!SessionTracker.pause()) mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE) }

    override fun playPause() = onMain { if (!SessionTracker.playPause()) mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }

    override fun next() = onMain { if (!SessionTracker.next()) mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) }

    override fun previous() = onMain { if (!SessionTracker.previous()) mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }

    override fun seekTo(positionMs: Long) = onMain { SessionTracker.seekTo(positionMs) }

    override fun customAction(actionId: String) = onMain { SessionTracker.customAction(actionId) }

    override fun skipToQueueItem(id: Long) = onMain { SessionTracker.skipToQueueItem(id) }

    override fun selectSession(sessionId: String) = onMain { SessionTracker.selectSession(sessionId) }

    /** Synchronous by contract, so it reads the shown controller directly (binder calls are thread-safe). */
    override fun openSourceApp(): Boolean {
        val c = SessionTracker.shownController ?: return false
        val activity = try {
            c.sessionActivity
        } catch (_: Exception) {
            null
        }
        if (activity != null && send(activity)) return true
        val launch = try {
            context.packageManager.getLaunchIntentForPackage(c.packageName)
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     *  Android 14+ only lets a PendingIntent start an activity from the background when the
     *  sender opts in; we are usually in the background (widget / notification button).
     */
    @Suppress("DEPRECATION")
    private fun send(pi: PendingIntent): Boolean = try {
        val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            ).toBundle()
        } else null
        pi.send(context, 0, null, null, null, null, options)
        true
    } catch (_: Exception) {
        false
    }

    private fun mediaKey(code: Int) {
        try {
            val t = SystemClock.uptimeMillis()
            audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
        } catch (_: Exception) {
        }
    }

    private inline fun onMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() === Looper.getMainLooper()) block() else main.post { block() }
    }
}
