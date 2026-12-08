package com.spindle.vinyl.media

import android.app.Notification
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.service.notification.StatusBarNotification
import androidx.core.os.BundleCompat

/**
 *  Remembers the large icon of every media notification, as an album-art fallback for players
 *  that put no art in their metadata. Main thread only.
 */
internal class NotificationArtStore {

    private class Record(
        val pkg: String,
        val token: MediaSession.Token?,
        val icon: Icon,
        val title: String?,
        val postTime: Long,
    )

    private val byKey = HashMap<String, Record>()

    /** Stores (or forgets) the notification; returns true if it is a media notification with an icon. */
    fun put(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        //Another app's extras are unparcelled here: one with a class we can't load throws
        //(BadParcelableException on Android 10-12). Skip that notification rather than crash.
        val read = try {
            val extras = n.extras
            val token = BundleCompat.getParcelable(extras, Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            val isMedia = token != null || n.category == Notification.CATEGORY_TRANSPORT ||
                extras.getString(Notification.EXTRA_TEMPLATE)?.contains("MediaStyle") == true
            val icon = n.getLargeIcon()
            if (!isMedia || icon == null) {
                null
            } else {
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                Record(sbn.packageName, token, icon, title, sbn.postTime)
            }
        } catch (_: RuntimeException) {
            null
        }
        if (read == null) {
            byKey.remove(sbn.key)
            return false
        }
        byKey[sbn.key] = read
        return true
    }

    fun remove(sbn: StatusBarNotification) {
        byKey.remove(sbn.key)
    }

    fun clear() = byKey.clear()

    /**
     *  The icon for a session: by session token first, else the package's newest media notification.
     *  Players often update the notification a moment after the metadata, so when both titles are
     *  known and differ the icon belongs to the previous song and is not used.
     *
     *  @param title the title the player sent in its metadata, null if none
     */
    fun find(token: MediaSession.Token, pkg: String, title: String?): Icon? {
        val r = byKey.values.firstOrNull { it.token == token }
            ?: byKey.values.filter { it.pkg == pkg }.maxByOrNull { it.postTime }
            ?: return null
        if (title != null && r.title != null && !r.title.equals(title, ignoreCase = true)) return null
        return r.icon
    }
}
