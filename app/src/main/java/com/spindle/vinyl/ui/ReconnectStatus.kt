package com.spindle.vinyl.ui

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.spindle.vinyl.R
import com.spindle.vinyl.ui.SpindleViewModel.Reconnect
import com.spindle.vinyl.ui.theme.LocalAmbient

/** What to tell the user about a reconnect they asked for; null when there is nothing to say. */
@StringRes
internal fun Reconnect.message(): Int? = when (this) {
    Reconnect.Idle -> null
    Reconnect.Working -> R.string.ui_reconnect_working
    Reconnect.Connected -> R.string.ui_reconnect_done
    Reconnect.Failed -> R.string.ui_reconnect_failed
    Reconnect.NoAccess -> R.string.ui_reconnect_no_access
}

/** Errors in the error colour, success in the accent, "working" as quiet secondary text. */
@Composable
internal fun Reconnect.color(): Color = when (this) {
    Reconnect.Failed, Reconnect.NoAccess -> MaterialTheme.colorScheme.error
    Reconnect.Connected -> LocalAmbient.current.accent
    else -> LocalAmbient.current.contentVariant
}
