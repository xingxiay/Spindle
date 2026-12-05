package com.spindle.vinyl.media

import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.PlaybackState
import com.spindle.vinyl.core.Capabilities
import com.spindle.vinyl.core.CustomActionUi
import com.spindle.vinyl.core.PlaybackSnapshot
import com.spindle.vinyl.core.Track

/** Pure conversions from the framework's media types into the shared contract models. */
internal object MediaMapping {

    /** The title the player actually sent, or null when it sent none (the UI then shows the app label). */
    fun realTitle(m: MediaMetadata?): String? =
        m.text(MediaMetadata.METADATA_KEY_TITLE) ?: m.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)

    fun track(pkg: String, appLabel: String, m: MediaMetadata?): Track {
        val title = realTitle(m) ?: appLabel
        val artist = m.text(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m.text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: m.text(MediaMetadata.METADATA_KEY_AUTHOR)
            ?: m.text(MediaMetadata.METADATA_KEY_WRITER)
            ?: m.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""
        val album = m.text(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val duration = (m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L)
        //No album in the key: players often add it a moment after the title, which isn't a new song
        return Track(title, artist, album, duration, "$pkg|$title|$artist")
    }

    /**
     *  BUFFERING / CONNECTING count as playing: players (Media3 included) only report them while
     *  they intend to play, so the disc keeps spinning across a skip or a network stall instead of
     *  stuttering. The speed is reported as 0 meanwhile, so the extrapolated position stands still
     *  until real playback resumes.
     */
    fun snapshot(s: PlaybackState?, now: Long): PlaybackSnapshot {
        if (s == null) return PlaybackSnapshot(isPlaying = false, positionMs = -1, updateTimeElapsed = now, speed = 1f)
        val buffering = s.state == PlaybackState.STATE_BUFFERING || s.state == PlaybackState.STATE_CONNECTING
        val playing = buffering || s.state == PlaybackState.STATE_PLAYING ||
            s.state == PlaybackState.STATE_FAST_FORWARDING || s.state == PlaybackState.STATE_REWINDING
        val speed = when {
            buffering -> 0f
            s.playbackSpeed == 0f -> 1f // some players report PLAYING at speed 0
            else -> s.playbackSpeed
        }
        return PlaybackSnapshot(
            isPlaying = playing,
            positionMs = if (s.position >= 0) s.position else -1,
            updateTimeElapsed = if (s.lastPositionUpdateTime > 0) s.lastPositionUpdateTime else now,
            speed = speed,
            buffering = buffering,
        )
    }

    /** A zero actions mask usually means "not filled in", not "nothing works": assume the basics then. */
    fun capabilities(s: PlaybackState?): Capabilities {
        val a = s?.actions ?: 0L
        if (a == 0L) return Capabilities()
        fun has(flag: Long) = a and flag != 0L
        return Capabilities(
            canPlayPause = has(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE),
            canSkipNext = has(PlaybackState.ACTION_SKIP_TO_NEXT),
            canSkipPrevious = has(PlaybackState.ACTION_SKIP_TO_PREVIOUS),
            canSeek = has(PlaybackState.ACTION_SEEK_TO),
        )
    }

    fun customActions(s: PlaybackState?, pkg: String): List<CustomActionUi> =
        s?.customActions.orEmpty().map { CustomActionUi(it.action, it.name?.toString().orEmpty(), it.icon, pkg) }

    /** Same extrapolation as NowPlaying.positionAt, for re-basing an optimistic snapshot. */
    fun positionAt(p: PlaybackSnapshot, durationMs: Long, now: Long): Long {
        if (p.positionMs < 0) return -1
        val pos = if (p.isPlaying) p.positionMs + ((now - p.updateTimeElapsed) * p.speed).toLong() else p.positionMs
        return if (durationMs > 0) pos.coerceIn(0, durationMs) else pos.coerceAtLeast(0)
    }

    private fun MediaMetadata?.text(key: String): String? =
        this?.getText(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}

/** Application labels, looked up once per package. Main thread only. */
internal class AppLabels(private val pm: PackageManager) {
    private val cache = HashMap<String, String>()

    fun label(pkg: String): String = cache.getOrPut(pkg) {
        try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().ifBlank { pkg }
        } catch (_: Exception) {
            pkg
        }
    }
}
