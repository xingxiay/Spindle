package com.spindle.vinyl.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 *  The pinned card's deleteIntent. Since Android 14 users can swipe away even ongoing
 *  notifications; while "pin notification" is on, the card comes back after a moment, unless the
 *  user swipes it away twice in a row (see [PinnedNotification.onDismissed]).
 *  (Must be declared in the manifest; without it the card still returns on the next player change.)
 */
class NotificationDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PinnedNotification.onDismissed()
    }

    internal companion object {
        fun pendingIntent(context: Context): PendingIntent =
            PendingIntent.getBroadcast(
                context, 0, Intent(context, NotificationDismissReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
    }
}
