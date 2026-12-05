package com.spindle.vinyl.floating

import android.app.PendingIntent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.spindle.vinyl.App
import com.spindle.vinyl.R
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 *  Quick Settings tile for the floating lyrics. A tap turns them on or off; while they are locked
 *  (taking no touches) a tap unlocks them instead, so the tile is always the way back. Turned on
 *  without the overlay permission, the tile also opens its settings. Long-press opens Spindle's
 *  settings (MainActivity handles QS_TILE_PREFERENCES).
 */
class FloatingLyricsTile : TileService() {
    private var listening: Job? = null

    private val app get() = application as App

    override fun onStartListening() {
        listening?.cancel()
        listening = app.appScope.launch { SettingsRepository.get(app).settings.collect(::render) }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
    }

    override fun onClick() {
        app.appScope.launch {
            val repo = SettingsRepository.get(app)
            val s = repo.settings.first()
            when {
                !s.floatingLyrics -> {
                    repo.update { it.copy(floatingLyrics = true) }
                    if (!OverlayPermission.isGranted(app)) {
                        if (isLocked) unlockAndRun(::openPermissionSettings) else openPermissionSettings()
                    }
                }
                s.floatingLocked -> repo.update { it.copy(floatingLocked = false) }
                else -> repo.update { it.copy(floatingLyrics = false) }
            }
        }
    }

    private fun render(s: Settings) {
        val tile = qsTile ?: return
        val state = when {
            !s.floatingLyrics -> R.string.float_tile_off
            !OverlayPermission.isGranted(this) -> R.string.float_tile_needs_permission
            s.floatingLocked -> R.string.float_tile_locked
            else -> R.string.float_tile_on
        }
        tile.state = if (s.floatingLyrics) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.float_tile_label)
        tile.subtitle = getString(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = getString(state)
        tile.icon = Icon.createWithResource(this, if (s.floatingLyrics && s.floatingLocked) R.drawable.float_ic_lock else R.drawable.float_tile_ic)
        tile.updateTile()
    }

    /** On Android 14+ only the PendingIntent overload may be used; before, only the Intent one exists. */
    private fun openPermissionSettings() {
        val intent = OverlayPermission.settingsIntent(this)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        } catch (_: Exception) {
            OverlayPermission.openSettings(this)
        }
    }
}
