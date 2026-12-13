package com.spindle.vinyl.ui

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spindle.vinyl.ui.player.LibraryMemory
import com.spindle.vinyl.ui.settings.SettingsMemory
import com.spindle.vinyl.core.BackgroundAccess
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.core.PlayerCommands
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.SavedPlaylist
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.SettingsRepository
import com.spindle.vinyl.floating.OverlayPermission
import com.spindle.vinyl.media.MediaLayer
import com.spindle.vinyl.media.ReconnectResult
import com.spindle.vinyl.playlists.PlaylistStore
import com.spindle.vinyl.ui.turntable.DeckMotion
import com.spindle.vinyl.ui.turntable.SpinEngine
import com.spindle.vinyl.ui.util.MusicApp
import com.spindle.vinyl.ui.util.Packages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds everything that must survive configuration changes: above all, the platter's angle and the arm. */
class SpindleViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SettingsRepository.get(app)

    val player: StateFlow<PlayerState> = PlayerHub.state

    /** Null until the first read from disk, so the theme doesn't flash */
    val settings: StateFlow<Settings?> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _access = MutableStateFlow(ListenerAccess.isGranted(app))
    val accessGranted: StateFlow<Boolean> = _access.asStateFlow()

    private val _notifications = MutableStateFlow(notificationsAllowed())
    /** The app may post notifications (permission granted and not blocked in settings) */
    val notificationsAllowed: StateFlow<Boolean> = _notifications.asStateFlow()

    private val _overlay = MutableStateFlow(OverlayPermission.isGranted(app))
    /** "Display over other apps" is allowed, which the floating lyrics need */
    val overlayAllowed: StateFlow<Boolean> = _overlay.asStateFlow()

    private val _battery = MutableStateFlow(BackgroundAccess.ignoringBatteryOptimizations(app))
    /** Battery optimisation leaves Spindle alone */
    val batteryUnrestricted: StateFlow<Boolean> = _battery.asStateFlow()

    private val _musicApps = MutableStateFlow<List<MusicApp>>(emptyList())
    val musicApps: StateFlow<List<MusicApp>> = _musicApps.asStateFlow()

    /** The record itself */
    val spin = SpinEngine()

    /** The tonearm, kept with the record so recreating the activity doesn't fly it in again */
    val deckMotion = DeckMotion()

    /** Docked "stage" mode: immersive, bigger record, screen kept on */
    var stage by mutableStateOf(false)

    /** Opened through a "settings" entry point (App info, the Quick Settings tile): the player shows its settings, then clears this */
    var settingsRequested by mutableStateOf(false)

    /** Bumped by each of those requests: Settings, if it is already open on a page, goes back to its home page */
    var settingsHomeRequests by mutableIntStateOf(0)

    /** Where Settings was left: it opens there again */
    val settingsMemory = SettingsMemory()

    /** Where the library sheet (queue, playlists) was left: it opens there again */
    val libraryMemory = LibraryMemory()

    /**
     *  The settled Settings sheet covers the player (all but a blurred strip). Below Quality the record and the backdrop then
     *  hold still: anything moving makes every frame redraw the whole (heavy) settings page.
     */
    var playerCovered by mutableStateOf(false)

    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Asked for POST_NOTIFICATIONS before, in this process or an earlier one */
    var askedNotifications: Boolean
        get() = prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false)
        set(value) = prefs.edit().putBoolean(KEY_ASKED_NOTIFICATIONS, value).apply()

    val commands: PlayerCommands get() = PlayerHub.commands

    /** Where a reconnect the user asked for stands, for the access card and the idle screen */
    enum class Reconnect { Idle, Working, Connected, Failed, NoAccess }

    private val _reconnect = MutableStateFlow(Reconnect.Idle)
    val reconnect: StateFlow<Reconnect> = _reconnect.asStateFlow()
    private var reconnectJob: Job? = null

    init {
        //Connected some other way (the background retries, Settings) after a failed try: the error is stale
        viewModelScope.launch {
            PlayerHub.state.map { it.listenerConnected }.distinctUntilChanged().collect { connected ->
                if (connected && (_reconnect.value == Reconnect.Failed || _reconnect.value == Reconnect.NoAccess)) _reconnect.value = Reconnect.Idle
            }
        }
    }

    /** Reconnects the listener and reports how it went in [reconnect]; a press while one runs is ignored. */
    fun reconnect() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = viewModelScope.launch {
            _reconnect.value = Reconnect.Working
            val result = MediaLayer.reconnect(getApplication())
            _access.value = ListenerAccess.isGranted(getApplication())
            _reconnect.value = when (result) {
                ReconnectResult.Connected -> Reconnect.Connected
                ReconnectResult.NoAccess -> Reconnect.NoAccess
                ReconnectResult.NoAnswer -> Reconnect.Failed
            }
            //Success is said for a moment; a failure stays until it's tried again or connects
            if (result == ReconnectResult.Connected) {
                delay(RECONNECTED_SHOWN_MS)
                _reconnect.value = Reconnect.Idle
            }
        }
    }

    /**
     *  "Resume" on the idle screen: the play key goes out at once (it reaches the last player even
     *  without the listener), and a listener that isn't attached is reconnected meanwhile, so the
     *  song that starts shows up.
     */
    fun resume() {
        commands.play()
        if (!PlayerHub.state.value.listenerConnected) reconnect()
    }

    /** Called on every resume: the user may be coming back from Settings. */
    fun refresh() {
        val ctx = getApplication<Application>()
        val granted = ListenerAccess.isGranted(ctx)
        _access.value = granted
        if (granted) ListenerAccess.requestRebind(ctx)
        _notifications.value = notificationsAllowed()
        _overlay.value = OverlayPermission.isGranted(ctx)
        _battery.value = BackgroundAccess.ignoringBatteryOptimizations(ctx)
        loadMusicApps()
    }

    /** The first-run guide's last button: the player from now on. */
    fun finishOnboarding() = update { it.copy(onboardingDone = true) }

    fun onNotificationPermissionResult() {
        _notifications.value = notificationsAllowed()
    }

    private fun notificationsAllowed(): Boolean {
        val ctx = getApplication<Application>()
        val permission = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permission && NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    fun needsNotificationPermission(): Boolean {
        val ctx = getApplication<Application>()
        return Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    }

    private fun loadMusicApps() {
        viewModelScope.launch {
            _musicApps.value = withContext(Dispatchers.IO) { Packages.musicApps(getApplication()) }
        }
    }

    fun update(transform: (Settings) -> Settings) {
        viewModelScope.launch { repo.update(transform) }
    }

    fun setHidden(pkg: String, hidden: Boolean) = update {
        it.copy(ignoredPackages = if (hidden) it.ignoredPackages + pkg else it.ignoredPackages - pkg)
    }

    // ---- Saved playlists ----------------------------------------------------------------------

    /** Saves the playlist [text] links to; [done] gets the outcome (on the main thread). */
    fun addPlaylist(text: String, done: (PlaylistStore.AddResult) -> Unit) {
        viewModelScope.launch { done(PlaylistStore.add(getApplication(), text)) }
    }

    /** Looks up names and covers that are still missing (e.g. saved while offline). */
    fun fillPlaylistInfo() {
        viewModelScope.launch { PlaylistStore.fillMissing(getApplication()) }
    }

    /** A blank [title] goes back to the playlist's own name. */
    fun renamePlaylist(id: String, title: String) {
        val t = title.trim()
        viewModelScope.launch {
            repo.update { s -> s.copy(savedPlaylists = s.savedPlaylists.map { if (it.id == id) it.copy(title = t, renamed = t.isNotEmpty()) else it }) }
            if (t.isEmpty()) PlaylistStore.fillMissing(getApplication())
        }
    }

    fun movePlaylist(id: String, by: Int) = update { s ->
        val list = s.savedPlaylists.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return@update s
        val to = (from + by).coerceIn(0, list.lastIndex)
        list.add(to, list.removeAt(from))
        s.copy(savedPlaylists = list)
    }

    fun removePlaylist(id: String) = update { s -> s.copy(savedPlaylists = s.savedPlaylists.filterNot { it.id == id }) }

    /** Puts a removed playlist back where it was. */
    fun restorePlaylist(playlist: SavedPlaylist, index: Int) = update { s ->
        if (s.savedPlaylists.any { it.id == playlist.id }) s
        else s.copy(savedPlaylists = s.savedPlaylists.toMutableList().also { it.add(index.coerceIn(0, it.size), playlist) })
    }

    private companion object {
        const val PREFS = "spindle_ui"
        const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
        const val RECONNECTED_SHOWN_MS = 3_000L
    }
}
