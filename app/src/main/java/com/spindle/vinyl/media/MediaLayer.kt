package com.spindle.vinyl.media

import android.app.Application
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Entry point of the media layer, started once from Application.onCreate. */
object MediaLayer {
    /**
     *  While the listener isn't attached we ask the system to rebind it, first after this long (after
     *  process start the system normally binds it within moments, and asking earlier races that bind),
     *  then at doubling intervals up to [REBIND_MAX_DELAY_MS]: some ROMs unbind listeners freely.
     */
    private const val REBIND_FIRST_DELAY_MS = 3_000L
    private const val REBIND_MAX_DELAY_MS = 5 * 60_000L
    private const val RESYNC_MS = 60_000L

    /** Coming back to the app: re-read the sessions at once rather than at the next resync */
    fun onForeground(app: Application) {
        if (!SessionTracker.refresh()) ListenerAccess.requestRebind(app)
    }

    fun start(app: Application, scope: CoroutineScope) {
        SessionTracker.init(app)
        PlayerHub.commands = MediaCommands(app)

        scope.launch(Dispatchers.Main.immediate) {
            SettingsRepository.get(app).settings
                .map { it.ignoredPackages }
                .catch { emit(emptySet()) }
                .distinctUntilChanged()
                .collect { SessionTracker.setIgnored(it) }
        }

        scope.launch {
            PlayerHub.state.map { it.listenerConnected }.distinctUntilChanged().collectLatest { connected ->
                if (connected) {
                    //Connected: still re-read the sessions now and then, in case a callback was lost
                    while (true) {
                        delay(RESYNC_MS)
                        withContext(Dispatchers.Main) { SessionTracker.refresh() }
                    }
                }
                var wait = REBIND_FIRST_DELAY_MS
                var tries = 0
                while (true) {
                    delay(wait)
                    val ok = withContext(Dispatchers.Main) { SessionTracker.refresh() }
                    if (!ok) {
                        //A polite request first; then the way that works when the system ignores it
                        if (tries++ < 1) ListenerAccess.requestRebind(app) else ListenerAccess.forceRebind(app)
                    }
                    wait = (wait * 2).coerceAtMost(REBIND_MAX_DELAY_MS)
                }
            }
        }
    }
}
