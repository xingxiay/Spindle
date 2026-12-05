package com.spindle.vinyl.ui

import android.content.Context
import android.content.Intent

/** The testing hook only exists in debug builds (src/debug); a release build ignores its extras. */
@Suppress("UNUSED_PARAMETER")
object DemoMode {
    fun handle(context: Context, intent: Intent?) {}

    fun handleBurnIn(context: Context, intent: Intent?) {}
}
