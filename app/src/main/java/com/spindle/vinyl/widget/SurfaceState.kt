package com.spindle.vinyl.widget

import com.spindle.vinyl.core.ArtPalette
import com.spindle.vinyl.core.Capabilities
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.Rpm
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.core.ThemeMode
import com.spindle.vinyl.core.Turntable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 *  What the widget and the pinned notification show, distilled from [PlayerState]: everything
 *  except the art bitmap, so it can be persisted (see [WidgetStore]) and compared cheaply.
 */
data class SurfaceState(
    val mode: Mode,
    val title: String = "",
    val artist: String = "",
    val appLabel: String = "",
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val capabilities: Capabilities = Capabilities(),
    val palette: ArtPalette? = null,
    /** Empty when the track has no art */
    val artKey: String = "",
    val durationMs: Long = 0,
    /** < 0 when unknown */
    val positionMs: Long = -1,
    /** SystemClock.elapsedRealtime() at which [positionMs] was measured */
    val positionElapsed: Long = 0,
    val speed: Float = 1f,
    /** [Turntable.angle] when this state was captured; the static disc is drawn at it */
    val angle: Float = 0f,
) {
    enum class Mode {
        /** A track is loaded (playing or paused) */
        Track,

        /** Listener connected, nothing to show: offer "play" to resume the last player */
        Idle,

        /** Notification access is not granted */
        NoAccess,
    }

    val hasTrack get() = mode == Mode.Track
    val positionKnown get() = positionMs >= 0

    /**
     *  The elapsed time may be a self-ticking Chronometer: playing at normal speed from a known
     *  position, not buffering. Otherwise the surfaces show it as static text.
     */
    val clockLive get() = isPlaying && positionKnown && !buffering && abs(speed - 1f) < SPEED_TOLERANCE

    /** Live position at [elapsedRealtime], extrapolated while playing (same rule as NowPlaying.positionAt). */
    fun positionAt(elapsedRealtime: Long): Long {
        if (positionMs < 0) return 0
        val pos = if (isPlaying) positionMs + ((elapsedRealtime - positionElapsed) * speed).toLong() else positionMs
        return if (durationMs > 0) pos.coerceIn(0, durationMs) else pos.coerceAtLeast(0)
    }

    /** 0..1 progress through the track at [elapsedRealtime]; 0 when the duration is unknown. */
    fun progressAt(elapsedRealtime: Long): Float =
        if (durationMs > 0 && positionKnown) (positionAt(elapsedRealtime).toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    /**
     *  Everything that changes what the surfaces draw, except the clock: two states with equal keys
     *  render identically (the Chronometer / extrapolation covers position). The static disc's angle
     *  only matters while it isn't playing.
     */
    fun visibleKey(): SurfaceState =
        copy(positionMs = 0, positionElapsed = 0, angle = if (isPlaying) 0f else angleBucket(angle).toFloat())

    /** This state stopped at [now]: neither playing nor buffering, its position re-based to where it had got to. */
    fun frozen(now: Long): SurfaceState =
        copy(isPlaying = false, buffering = false, positionMs = if (positionKnown) positionAt(now) else -1, positionElapsed = now)

    /** True when this state's position disagrees with [previous]'s extrapolation, e.g. after a seek. */
    fun jumpedFrom(previous: SurfaceState, now: Long): Boolean =
        positionKnown != previous.positionKnown ||
            abs(positionAt(now) - previous.positionAt(now)) > SEEK_TOLERANCE_MS

    companion object {
        private const val SEEK_TOLERANCE_MS = 2_000L
        private const val SPEED_TOLERANCE = 0.01f

        /**
         *  How long the listener may stay disconnected, with access granted, before the surfaces stop
         *  vouching for the last state they showed.
         */
        private const val LISTENER_LOST_GRACE_MS = 10_000L

        /**
         *  True once [PlayerHub] has reported no connected listener for [LISTENER_LOST_GRACE_MS] -
         *  after process start, or when the system unbound the listener (some ROMs do so freely) -
         *  and false again as soon as it is connected.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun listenerLost(): Flow<Boolean> =
            PlayerHub.state.map { it.listenerConnected }.distinctUntilChanged().transformLatest { connected ->
                emit(false)
                if (!connected) {
                    delay(LISTENER_LOST_GRACE_MS)
                    emit(true)
                }
            }.distinctUntilChanged()

        /** The disc angle rounded to [VinylArt.ANGLE_STEP] degrees, so caches and diffs stay small. */
        fun angleBucket(angle: Float): Int {
            val step = VinylArt.ANGLE_STEP
            return ((angle.mod(360f) / step).roundToInt() * step) % 360
        }

        /**
         *  Maps the hub state; null when it is not known yet (access granted but the listener hasn't
         *  connected, e.g. right after the process started) - callers keep what they showed before,
         *  [frozen] once [listenerLost].
         */
        fun from(state: PlayerState, accessGranted: Boolean): SurfaceState? {
            val np = state.nowPlaying
            val angle = Turntable.angle
            return when {
                np != null -> SurfaceState(
                    mode = Mode.Track,
                    title = np.track.title.ifBlank { np.source.label },
                    artist = np.track.artist.ifBlank { np.track.album },
                    appLabel = np.source.label,
                    isPlaying = np.playback.isPlaying,
                    buffering = np.playback.buffering,
                    capabilities = np.capabilities,
                    palette = np.palette,
                    artKey = if (np.art != null) np.artKey else "",
                    durationMs = np.track.durationMs,
                    positionMs = np.playback.positionMs,
                    positionElapsed = np.playback.updateTimeElapsed,
                    speed = np.playback.speed,
                    angle = angle,
                )
                state.listenerConnected -> SurfaceState(Mode.Idle, angle = angle)
                !accessGranted -> SurfaceState(Mode.NoAccess, angle = angle)
                else -> null
            }
        }
    }
}

/** The settings that change how the surfaces look. */
data class SurfaceLook(
    val discStyle: DiscStyle = DiscStyle.Classic,
    val spin: Boolean = true,
    val rpm: Rpm = Rpm.R33,
    val themeMode: ThemeMode = ThemeMode.System,
    /** Picks the turntable widget's plinth material */
    val skin: Skin = Skin.Album,
) {
    companion object {
        fun of(s: Settings) = SurfaceLook(s.discStyle, s.spinOnSurfaces, s.rpm, s.themeMode, s.skin)
    }
}
