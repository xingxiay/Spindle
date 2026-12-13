package com.spindle.vinyl.playlists

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.spindle.vinyl.core.PlaylistLink
import com.spindle.vinyl.core.Playlists
import com.spindle.vinyl.core.SavedPlaylist
import com.spindle.vinyl.core.SettingsRepository
import com.spindle.vinyl.lyrics.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Saving playlists (from a share or a pasted link) and starting them in YouTube Music. */
object PlaylistStore {

    sealed interface AddResult {
        data class Added(val playlist: SavedPlaylist) : AddResult
        data class AlreadySaved(val playlist: SavedPlaylist) : AddResult
        /** A link to one song, not a playlist */
        data object Song : AddResult
        /** An album or artist page link without a list id */
        data object Page : AddResult
        data object NotALink : AddResult
        /** Saving failed (storage error) */
        data object Failed : AddResult
    }

    enum class Launch {
        /** YouTube Music opened it */
        YouTubeMusic,
        /** YouTube Music isn't installed: another app (a browser) opened the link */
        OtherApp,
        /** Nothing can open it */
        Failed,
    }

    private const val LOOKUP_TIMEOUT_MS = 6_000L

    /**
     *  Saves the playlist [text] links to (at the end of the list), after looking up its name and
     *  cover; a private list, or no network, saves it nameless. [subject] is the share's subject,
     *  used as the name if the lookup finds none.
     */
    suspend fun add(context: Context, text: String?, subject: String? = null): AddResult = try {
        save(context, text, subject)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        AddResult.Failed
    }

    private suspend fun save(context: Context, text: String?, subject: String?): AddResult {
        val id = when (val link = Playlists.parse(text)) {
            is PlaylistLink.Playlist -> link.id
            PlaylistLink.Song -> return AddResult.Song
            PlaylistLink.Page -> return AddResult.Page
            PlaylistLink.None -> return AddResult.NotALink
        }
        val repo = SettingsRepository.get(context)
        repo.settings.first().savedPlaylists.firstOrNull { it.id == id }?.let { return AddResult.AlreadySaved(it) }
        val info = if (id == Playlists.LIKED) null else lookup(id)
        val title = info?.title ?: subject?.trim()?.takeIf { it.isNotEmpty() && Playlists.parse(it) == PlaylistLink.None }.orEmpty()
        val playlist = SavedPlaylist(id, title, info?.thumbnail)
        var result: AddResult = AddResult.Added(playlist)
        repo.update { s ->
            val existing = s.savedPlaylists.firstOrNull { it.id == id }
            if (existing != null) {
                result = AddResult.AlreadySaved(existing)
                s
            } else {
                s.copy(savedPlaylists = s.savedPlaylists + playlist)
            }
        }
        return result
    }

    /** Fills in the name and cover of saved playlists that have none yet (not ones the user renamed). */
    suspend fun fillMissing(context: Context) = try {
        fill(context)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
    }

    private suspend fun fill(context: Context) {
        val repo = SettingsRepository.get(context)
        val missing = repo.settings.first().savedPlaylists.filter { (it.title.isBlank() || it.thumbnail == null) && !it.renamed && it.id != Playlists.LIKED }
        for (p in missing) {
            val info = lookup(p.id) ?: continue
            repo.update { s ->
                s.copy(savedPlaylists = s.savedPlaylists.map {
                    if (it.id != p.id) it
                    else it.copy(title = if (it.renamed || it.title.isNotBlank()) it.title else info.title, thumbnail = it.thumbnail ?: info.thumbnail)
                })
            }
        }
    }

    private class Info(val title: String, val thumbnail: String?)

    /** The public name and cover of a list, from YouTube's oEmbed; null when private or unreachable. */
    private suspend fun lookup(id: String): Info? = try {
        withTimeoutOrNull(LOOKUP_TIMEOUT_MS) {
            val body = Http.get(Playlists.oembedUrl(id), emptyMap()) ?: return@withTimeoutOrNull null
            val json = JSONObject(body)
            val title = json.optString("title").trim().takeIf { it.isNotEmpty() } ?: return@withTimeoutOrNull null
            Info(title.take(200), json.optString("thumbnail_url").takeIf { it.startsWith("https://") })
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /**
     *  Opens [playlist] in YouTube Music: playing it ([page] false) or on its page. Falls back to
     *  any app that opens the link when YouTube Music isn't installed. Call from an activity.
     */
    fun open(context: Context, playlist: SavedPlaylist, page: Boolean = false): Launch {
        val uri = Uri.parse(if (page) Playlists.pageUrl(playlist.id) else Playlists.playUrl(playlist.id))
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(Intent(intent).setPackage(Playlists.YOUTUBE_MUSIC))
            return Launch.YouTubeMusic
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
        return try {
            context.startActivity(intent)
            Launch.OtherApp
        } catch (_: Exception) {
            Launch.Failed
        }
    }
}
