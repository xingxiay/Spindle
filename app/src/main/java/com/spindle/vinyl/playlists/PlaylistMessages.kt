package com.spindle.vinyl.playlists

import android.content.Context
import com.spindle.vinyl.R
import com.spindle.vinyl.core.Playlists
import com.spindle.vinyl.core.SavedPlaylist

/** What the user is told about adding or opening a playlist. */
object PlaylistMessages {
    /** The name shown for [p]: its title, or a stand-in while it has none */
    fun name(context: Context, p: SavedPlaylist): String = when {
        p.title.isNotBlank() -> p.title
        p.id == Playlists.LIKED -> context.getString(R.string.ui_playlist_liked)
        else -> context.getString(R.string.ui_playlist_unnamed)
    }

    fun added(context: Context, r: PlaylistStore.AddResult): String = when (r) {
        is PlaylistStore.AddResult.Added -> context.getString(R.string.ui_playlist_added, name(context, r.playlist))
        is PlaylistStore.AddResult.AlreadySaved -> context.getString(R.string.ui_playlist_already, name(context, r.playlist))
        PlaylistStore.AddResult.Song -> context.getString(R.string.ui_playlist_err_song)
        PlaylistStore.AddResult.Page -> context.getString(R.string.ui_playlist_err_page)
        PlaylistStore.AddResult.NotALink -> context.getString(R.string.ui_playlist_err_link)
        PlaylistStore.AddResult.Failed -> context.getString(R.string.ui_playlist_err_save)
    }
}
