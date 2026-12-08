package com.spindle.vinyl

import android.app.Application
import android.util.Log
import com.spindle.vinyl.floating.FloatingLyrics
import com.spindle.vinyl.lyrics.LyricsLayer
import com.spindle.vinyl.media.MediaLayer
import com.spindle.vinyl.media.SessionTracker
import com.spindle.vinyl.notify.PinnedNotification
import com.spindle.vinyl.ui.turntable.releaseDrawingCaches
import com.spindle.vinyl.widget.VinylArt
import com.spindle.vinyl.widget.WidgetStore
import com.spindle.vinyl.widget.WidgetSync
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    /**
     *  Lives as long as the process; the notification listener keeps the process alive. A failing
     *  job is logged and ends on its own instead of taking the process down.
     */
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> Log.e(TAG, "Background job failed", e) }
    )

    override fun onCreate() {
        super.onCreate()
        MediaLayer.start(this, appScope)
        LyricsLayer.start(this, appScope)
        PinnedNotification.start(this, appScope)
        WidgetSync.start(this, appScope)
        FloatingLyrics.start(this, appScope)
    }

    /**
     *  The listener keeps the process alive behind other apps: don't keep the turntable's bitmaps,
     *  cached album art and rendered widget records (or a hidden lyrics window) there too. At
     *  UI_HIDDEN, not BACKGROUND: the system binds the listener, so the process may never be ranked
     *  background. What the notification and widgets still need is simply made again, once.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            releaseDrawingCaches()
            FloatingLyrics.trimMemory()
            SessionTracker.trimMemory()
            VinylArt.trimMemory()
            WidgetStore.trimMemory()
        }
    }

    private companion object {
        const val TAG = "Spindle"
    }
}
