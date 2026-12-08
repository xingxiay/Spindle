package com.spindle.vinyl.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.annotation.WorkerThread
import androidx.core.content.edit
import com.spindle.vinyl.core.ArtPalette
import com.spindle.vinyl.core.Capabilities
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.core.PlayerHub
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest
import kotlin.math.min

/**
 *  The widget's persisted view of "now playing", so it renders correctly in a fresh process (after
 *  process death or reboot) before - or without - the media layer: a [SurfaceState] in
 *  SharedPreferences plus the album art as a WebP file in filesDir keyed by artKey (only the current
 *  one is kept). [state] is what the widget renders, see [WidgetModelState]. Construction reads
 *  SharedPreferences: get it off the main thread.
 */
internal class WidgetStore private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val artDir = File(context.filesDir, ART_DIR)
    private val decoded = LruCache<String, Bitmap>(2)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<SurfaceState> = _state.asStateFlow()

    /** Persists [s], with [art] as its artwork, and publishes it to [state]. Blocking I/O. */
    @WorkerThread
    fun save(s: SurfaceState, art: Bitmap?) {
        val keep = s.artKey.takeIf { it.isNotEmpty() }?.let(::artFile)
        if (keep != null && art != null && !keep.exists()) writeArt(keep, art)
        artDir.listFiles()?.forEach { if (it != keep) it.delete() }
        prefs.edit(commit = true) {
            putString(K_MODE, s.mode.name)
            putString(K_TITLE, s.title)
            putString(K_ARTIST, s.artist)
            putString(K_APP, s.appLabel)
            putBoolean(K_PLAYING, s.isPlaying)
            putBoolean(K_BUFFERING, s.buffering)
            putBoolean(K_CAN_PP, s.capabilities.canPlayPause)
            putBoolean(K_CAN_NEXT, s.capabilities.canSkipNext)
            putBoolean(K_CAN_PREV, s.capabilities.canSkipPrevious)
            putBoolean(K_CAN_SEEK, s.capabilities.canSeek)
            val pal = s.palette
            putBoolean(K_HAS_PALETTE, pal != null)
            if (pal != null) {
                putInt(K_PAL + 0, pal.dominant)
                putInt(K_PAL + 1, pal.vibrant)
                putInt(K_PAL + 2, pal.muted)
                putInt(K_PAL + 3, pal.darkMuted)
                putInt(K_PAL + 4, pal.lightVibrant)
                putInt(K_PAL + 5, pal.onDominant)
            }
            putString(K_ART, s.artKey)
            putLong(K_DURATION, s.durationMs)
            putLong(K_POSITION, s.positionMs)
            putLong(K_POSITION_AT, s.positionElapsed)
            putFloat(K_SPEED, s.speed)
            putFloat(K_ANGLE, s.angle)
        }
        _state.value = s
    }

    /**
     *  Freezes a "playing" snapshot that nobody can vouch for any more (the listener has been
     *  disconnected for a while, see [SurfaceState.listenerLost]), so the widget doesn't spin forever
     *  for a player that may long have stopped. True if something changed.
     */
    @WorkerThread
    fun markStopped(): Boolean {
        val s = _state.value
        if (!s.isPlaying && !s.buffering) return false
        save(s.frozen(SystemClock.elapsedRealtime()), null)
        return true
    }

    /** The artwork of [s]: the live bitmap if the hub still has it, else the saved file (null if short of memory). */
    fun art(s: SurfaceState): Bitmap? {
        if (s.artKey.isEmpty()) return null
        PlayerHub.state.value.nowPlaying?.takeIf { it.artKey == s.artKey }?.art?.let { return it }
        decoded.get(s.artKey)?.let { return it }
        val file = artFile(s.artKey)
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.path)?.also { decoded.put(s.artKey, it) }
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun load(): SurfaceState {
        val mode = prefs.getString(K_MODE, null)?.let { n -> SurfaceState.Mode.entries.firstOrNull { it.name == n } }
            ?: return SurfaceState(if (ListenerAccess.isGranted(context)) SurfaceState.Mode.Idle else SurfaceState.Mode.NoAccess)
        val positionAt = prefs.getLong(K_POSITION_AT, 0)
        val s = SurfaceState(
            mode = mode,
            title = prefs.getString(K_TITLE, null).orEmpty(),
            artist = prefs.getString(K_ARTIST, null).orEmpty(),
            appLabel = prefs.getString(K_APP, null).orEmpty(),
            isPlaying = prefs.getBoolean(K_PLAYING, false),
            buffering = prefs.getBoolean(K_BUFFERING, false),
            capabilities = Capabilities(
                canPlayPause = prefs.getBoolean(K_CAN_PP, true),
                canSkipNext = prefs.getBoolean(K_CAN_NEXT, true),
                canSkipPrevious = prefs.getBoolean(K_CAN_PREV, true),
                canSeek = prefs.getBoolean(K_CAN_SEEK, false),
            ),
            palette = if (prefs.getBoolean(K_HAS_PALETTE, false)) ArtPalette(
                dominant = prefs.getInt(K_PAL + 0, 0),
                vibrant = prefs.getInt(K_PAL + 1, 0),
                muted = prefs.getInt(K_PAL + 2, 0),
                darkMuted = prefs.getInt(K_PAL + 3, 0),
                lightVibrant = prefs.getInt(K_PAL + 4, 0),
                onDominant = prefs.getInt(K_PAL + 5, 0),
            ) else null,
            artKey = prefs.getString(K_ART, null).orEmpty(),
            durationMs = prefs.getLong(K_DURATION, 0),
            positionMs = prefs.getLong(K_POSITION, -1),
            positionElapsed = positionAt,
            speed = prefs.getFloat(K_SPEED, 1f),
            angle = prefs.getFloat(K_ANGLE, 0f),
        )
        // Saved before a reboot: the elapsed-realtime clock restarted, so the playing state is stale
        return if (positionAt > SystemClock.elapsedRealtime()) s.copy(isPlaying = false, positionElapsed = 0) else s
    }

    private fun artFile(artKey: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(artKey.toByteArray())
        return File(artDir, digest.take(10).joinToString("") { "%02x".format(it) } + ".webp")
    }

    private fun writeArt(file: File, art: Bitmap) {
        try {
            artDir.mkdirs()
            val soft = if (art.config == Bitmap.Config.HARDWARE) art.copy(Bitmap.Config.ARGB_8888, false) ?: return else art
            val scale = min(1f, ART_MAX_PX.toFloat() / maxOf(soft.width, soft.height))
            val out = if (scale < 1f) {
                Bitmap.createScaledBitmap(soft, (soft.width * scale).toInt(), (soft.height * scale).toInt(), true)
            } else soft
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
            else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
            val tmp = File(artDir, file.name + ".tmp")
            tmp.outputStream().use { out.compress(format, 90, it) }
            if (!tmp.renameTo(file)) tmp.delete()
        } catch (e: Exception) {
            Log.w(TAG, "Could not save widget art", e)
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Could not save widget art", e)
        }
    }

    companion object {
        private const val TAG = "WidgetStore"
        private const val PREFS = "widget_snapshot"
        private const val ART_DIR = "widget_art"
        private const val ART_MAX_PX = 512
        private const val K_MODE = "mode"
        private const val K_TITLE = "title"
        private const val K_ARTIST = "artist"
        private const val K_APP = "app"
        private const val K_PLAYING = "playing"
        private const val K_BUFFERING = "buffering"
        private const val K_CAN_PP = "can_play_pause"
        private const val K_CAN_NEXT = "can_next"
        private const val K_CAN_PREV = "can_previous"
        private const val K_CAN_SEEK = "can_seek"
        private const val K_HAS_PALETTE = "has_palette"
        private const val K_PAL = "palette_"
        private const val K_ART = "art_key"
        private const val K_DURATION = "duration"
        private const val K_POSITION = "position"
        private const val K_POSITION_AT = "position_at"
        private const val K_SPEED = "speed"
        private const val K_ANGLE = "angle"

        @Volatile
        private var instance: WidgetStore? = null

        fun get(context: Context): WidgetStore =
            instance ?: synchronized(this) {
                instance ?: WidgetStore(context.applicationContext).also { instance = it }
            }

        /** Lets go of the decoded art files, if the store was ever made (never makes one: that reads prefs) */
        fun trimMemory() {
            instance?.decoded?.evictAll()
        }
    }
}
