package com.spindle.vinyl.ui.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 *  Where Settings was left, kept by the view model while it is closed: it opens again on the
 *  same page, scrolled to the same place, with the same search. An entry point that asks for
 *  Settings (App info, the Quick Settings tile) starts from the home page instead.
 */
class SettingsMemory {
    internal var page by mutableStateOf<SettingsCategory?>(null)
    var query by mutableStateOf("")
    val homeScroll = ScrollState(0)
    /** Each category page's scroll position when last left */
    internal val pageScrolls = mutableMapOf<SettingsCategory, Int>()
    /** The view model's settingsHomeRequests already acted on */
    var seenHomeRequests by mutableIntStateOf(0)

    internal fun goHome() {
        page = null
        query = ""
    }
}
