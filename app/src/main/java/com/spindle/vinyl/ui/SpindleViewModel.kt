package com.spindle.vinyl.ui

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.core.PlayerCommands
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.SettingsRepository
import com.spindle.vinyl.floating.OverlayPermission
import com.spindle.vinyl.ui.turntable.DeckMotion
import com.spindle.vinyl.ui.turntable.SpinEngine
import com.spindle.vinyl.ui.util.MusicApp
import com.spindle.vinyl.ui.util.Packages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    /**
     *  The settled Settings page hides the player. Below Quality the record and the backdrop then
     *  hold still: anything moving makes every frame redraw the whole (heavy) settings page.
     */
    var playerCovered by mutableStateOf(false)

    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Asked for POST_NOTIFICATIONS before, in this process or an earlier one */
    var askedNotifications: Boolean
        get() = prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false)
        set(value) = prefs.edit().putBoolean(KEY_ASKED_NOTIFICATIONS, value).apply()

    val commands: PlayerCommands get() = PlayerHub.commands

    /** Called on every resume: the user may be coming back from Settings. */
    fun refresh() {
        val ctx = getApplication<Application>()
        val granted = ListenerAccess.isGranted(ctx)
        _access.value = granted
        if (granted) ListenerAccess.requestRebind(ctx)
        _notifications.value = notificationsAllowed()
        _overlay.value = OverlayPermission.isGranted(ctx)
        loadMusicApps()
    }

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

    private companion object {
        const val PREFS = "spindle_ui"
        const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
    }
}
