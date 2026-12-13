package com.spindle.vinyl.playlists

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.spindle.vinyl.App
import com.spindle.vinyl.R
import kotlinx.coroutines.launch

/**
 *  "Share → Spindle" from YouTube Music (or any app): saves the shared playlist and says so in a
 *  toast, without leaving the app that shared it. Invisible; it finishes at once and the saving
 *  (which looks the name up online) carries on in the app's scope.
 */
class ShareReceiverActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.let {
            it.getStringExtra(Intent.EXTRA_TEXT) ?: it.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        }
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
        finish()
        if (savedInstanceState != null) return
        val app = application as App
        Toast.makeText(app, R.string.ui_playlist_saving, Toast.LENGTH_SHORT).show()
        app.appScope.launch {
            val message = PlaylistMessages.added(app, PlaylistStore.add(app, text, subject))
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }
}
