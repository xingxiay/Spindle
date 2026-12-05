package com.spindle.vinyl.core

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 *  Receives the playback buttons of the pinned notification and the home screen widget and
 *  forwards them to [PlayerHub.commands]. Use [pendingIntent] to build the buttons.
 */
class ControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = PlayerHub.commands
        when (intent.action) {
            ACTION_PLAY_PAUSE -> c.playPause()
            ACTION_PLAY -> c.play()
            ACTION_PAUSE -> c.pause()
            ACTION_NEXT -> c.next()
            ACTION_PREVIOUS -> c.previous()
            ACTION_CUSTOM -> intent.getStringExtra(EXTRA_ID)?.let(c::customAction)
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.spindle.vinyl.PLAY_PAUSE"
        const val ACTION_PLAY = "com.spindle.vinyl.PLAY"
        const val ACTION_PAUSE = "com.spindle.vinyl.PAUSE"
        const val ACTION_NEXT = "com.spindle.vinyl.NEXT"
        const val ACTION_PREVIOUS = "com.spindle.vinyl.PREVIOUS"
        const val ACTION_CUSTOM = "com.spindle.vinyl.CUSTOM"
        const val EXTRA_ID = "id"

        fun intent(context: Context, action: String, customId: String? = null): Intent =
            Intent(context, ControlReceiver::class.java).setAction(action).apply {
                if (customId != null) putExtra(EXTRA_ID, customId)
            }

        fun pendingIntent(context: Context, action: String, customId: String? = null): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                (action + (customId ?: "")).hashCode(),
                intent(context, action, customId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
    }
}
