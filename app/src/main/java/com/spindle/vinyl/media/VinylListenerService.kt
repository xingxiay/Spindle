package com.spindle.vinyl.media

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.spindle.vinyl.core.ListenerAccess

/**
 *  Our window onto the system's media sessions: Notification Access is what lets us call
 *  MediaSessionManager.getActiveSessions. The service itself is thin; [SessionTracker] holds the
 *  state, so it survives the service being unbound and rebound. All callbacks arrive on the main thread.
 */
class VinylListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        SessionTracker.attach(this)
    }

    override fun onListenerDisconnected() {
        SessionTracker.detach(this)
        super.onListenerDisconnected()
        // The system may unbind us (e.g. low memory); access is still granted, so ask to come back
        ListenerAccess.requestRebind(this)
    }

    override fun onDestroy() {
        SessionTracker.detach(this)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        SessionTracker.onNotificationPosted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        SessionTracker.onNotificationRemoved(sbn)
    }
}
