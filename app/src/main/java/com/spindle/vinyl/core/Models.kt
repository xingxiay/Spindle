package com.spindle.vinyl.core

import android.graphics.Bitmap

/**
 *  Shared contract between the media layer (which fills it in), the app UI, the widget and the
 *  pinned notification (which only read it). Everything here is immutable.
 */

data class Track(
    val title: String,
    val artist: String,
    val album: String,
    /** <= 0 when the player doesn't say */
    val durationMs: Long,
    /** Stable identity of the track, e.g. "pkg|title|artist"; changes exactly when the song changes */
    val key: String,
)

data class SourceApp(
    val packageName: String,
    val label: String,
)

data class PlaybackSnapshot(
    val isPlaying: Boolean,
    /** Position when it was measured; < 0 when unknown */
    val positionMs: Long,
    /** SystemClock.elapsedRealtime() at which positionMs was measured */
    val updateTimeElapsed: Long,
    val speed: Float,
    /** True while the player is buffering / connecting (show a subtle loading state) */
    val buffering: Boolean = false,
)

data class Capabilities(
    val canPlayPause: Boolean = true,
    val canSkipNext: Boolean = true,
    val canSkipPrevious: Boolean = true,
    val canSeek: Boolean = false,
)

/** A player-defined button such as like, shuffle or repeat. The icon lives in the player's package. */
data class CustomActionUi(
    val id: String,
    val name: String,
    /** Drawable resource id inside [packageName]; 0 when absent */
    val iconRes: Int,
    val packageName: String,
)

/** One song in the player's "up next" queue (MediaSession.QueueItem). */
data class QueueEntry(
    /** The player's queue item id, for [PlayerCommands.skipToQueueItem] */
    val id: Long,
    val title: String,
    val subtitle: String,
    /** Art the player put in the queue itself, if any */
    val art: Bitmap?,
    /** Or where to fetch it (http(s) or content); untrusted, from the player */
    val artUri: String?,
)

/** The player's queue, as far as it shares one with other apps. */
data class PlayQueue(
    /** E.g. "Up next", or the playlist's name; null when the player gives none */
    val title: String?,
    val items: List<QueueEntry>,
    /** The playing item's id, or [UNKNOWN_ID] */
    val activeId: Long,
    /** The player says it can jump straight to a queue item (it may still work without saying so) */
    val canSkipTo: Boolean,
) {
    companion object {
        const val UNKNOWN_ID = -1L
    }
}

/** Colours pulled from the album art, all ARGB ints. */
data class ArtPalette(
    val dominant: Int,
    val vibrant: Int,
    val muted: Int,
    val darkMuted: Int,
    val lightVibrant: Int,
    /** Readable text colour on top of [dominant] */
    val onDominant: Int,
)

data class NowPlaying(
    /** Identifies the media session (stable while that session lives) */
    val sessionId: String,
    val source: SourceApp,
    val track: Track,
    /** Resolved album art (max 1024 px edge), null when no source had any */
    val art: Bitmap?,
    /** Changes whenever [art] changes; use as a cache key */
    val artKey: String,
    val palette: ArtPalette?,
    val playback: PlaybackSnapshot,
    val capabilities: Capabilities,
    val customActions: List<CustomActionUi>,
    /** The player's queue; null when it shares none */
    val queue: PlayQueue? = null,
) {
    /** The live position at [elapsedRealtime], extrapolated while playing and clamped to the duration. */
    fun positionAt(elapsedRealtime: Long): Long {
        val p = playback
        if (p.positionMs < 0) return 0
        val pos = if (p.isPlaying) p.positionMs + ((elapsedRealtime - p.updateTimeElapsed) * p.speed).toLong() else p.positionMs
        return if (track.durationMs > 0) pos.coerceIn(0, track.durationMs) else pos.coerceAtLeast(0)
    }
}

/** One media session the system knows about, for the session switcher. */
data class SessionInfo(
    val sessionId: String,
    val source: SourceApp,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    /** The user hid this app in settings; listed so it can be un-hidden, never auto-selected */
    val ignored: Boolean,
    /** The session currently shown as [PlayerState.nowPlaying] */
    val selected: Boolean,
)

data class PlayerState(
    /** The NotificationListenerService is connected (access granted and bound) */
    val listenerConnected: Boolean = false,
    /** Null = idle: nothing to show */
    val nowPlaying: NowPlaying? = null,
    val sessions: List<SessionInfo> = emptyList(),
)
