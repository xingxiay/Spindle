package com.spindle.vinyl.widget

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 *  Keeps the home screen widget in step with [PlayerHub.state] and the settings: debounced, it
 *  persists a [SurfaceState] snapshot (see [WidgetStore]) whenever something visible changes - not
 *  for position ticks, only for seeks - and then asks Glance to re-render placed widgets, which read
 *  the snapshot through [WidgetModelState]. That updateAll is the only path by which a change
 *  reaches the widget. While no widget is placed nothing is persisted at all.
 */
object WidgetSync {
    private const val TAG = "WidgetSync"
    private const val DEBOUNCE_MS = 300L

    /** Whether a widget is placed; null until first needed, then kept current by [onPlacementChanged]. */
    @Volatile
    private var placed: Boolean? = null

    /** Bumped when the first widget is placed, so the current state is saved for it even if unchanged. */
    private val placements = MutableStateFlow(0)

    private data class Input(val player: PlayerState, val look: SurfaceLook, val listenerLost: Boolean, val placement: Int)

    fun start(app: Application, scope: CoroutineScope) {
        val looks = SettingsRepository.get(app).settings.map(SurfaceLook::of).distinctUntilChanged()
        val inputs = combine(PlayerHub.state, looks, SurfaceState.listenerLost(), placements, ::Input)
            .stateIn(scope, SharingStarted.Eagerly, null)

        scope.launch {
            val store = withContext(Dispatchers.IO) { WidgetStore.get(app) }
            var shownKey: Pair<SurfaceState, SurfaceLook>? = null
            var shown: SurfaceState? = null
            var savedPlacement = placements.value
            // Collecting a StateFlow is conflated: after the delay we act on the newest value only
            inputs.filterNotNull().collect {
                delay(DEBOUNCE_MS)
                val input = inputs.value ?: return@collect
                val changed = withContext(Dispatchers.IO) {
                    if (!isPlaced(app)) return@withContext false
                    val surface = SurfaceState.from(input.player, ListenerAccess.isGranted(app))
                    if (surface == null) {
                        // Not known: keep what is shown - frozen once the listener has been gone a while
                        if (!input.listenerLost || !store.markStopped()) return@withContext false
                        val stopped = store.state.value
                        shownKey = stopped.visibleKey() to input.look
                        shown = stopped
                        return@withContext true
                    }
                    val key = surface.visibleKey() to input.look
                    val previous = shown ?: store.state.value
                    if (key == shownKey && input.placement == savedPlacement &&
                        !surface.jumpedFrom(previous, SystemClock.elapsedRealtime())
                    ) return@withContext false
                    store.save(surface, input.player.nowPlaying?.art)
                    shownKey = key
                    shown = surface
                    savedPlacement = input.placement
                    true
                }
                if (changed) updateWidgets(app)
            }
        }
    }

    /**
     *  From [SpindleWidgetReceiver]: the first widget of one kind was placed, or the last one of a kind
     *  removed. Other kinds may still be placed, so placement is looked up again when next needed.
     */
    internal fun onPlacementChanged(placed: Boolean) {
        this.placed = if (placed) true else null
        if (placed) placements.update { it + 1 }
    }

    private suspend fun isPlaced(context: Context): Boolean {
        placed?.let { return it }
        return try {
            val manager = GlanceAppWidgetManager(context)
            SpindleWidgets.all.any { manager.getGlanceIds(it.javaClass).isNotEmpty() }.also { placed = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not list placed widgets", e)
            true
        }
    }

    /** Re-renders every placed widget of every kind. */
    private suspend fun updateWidgets(context: Context) {
        for (widget in SpindleWidgets.all) {
            try {
                widget.updateAll(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update of ${widget.javaClass.simpleName} failed", e)
            }
        }
    }
}
