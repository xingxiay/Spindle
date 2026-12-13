package com.spindle.vinyl.lyrics

import android.util.Log
import com.spindle.vinyl.core.LyricLine
import com.spindle.vinyl.core.LyricWord
import com.spindle.vinyl.core.LyricsSourceId
import com.spindle.vinyl.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** A remembered lookup result. */
internal sealed interface CacheEntry {
    val savedAt: Long

    /** The sources this answer has heard from: a source switched on later isn't in it */
    val tried: Set<LyricsSourceId>

    /**
     *  [id]: the record at its source ([ProviderHit.id]); "" in entries saved before it was kept.
     *  [tried]: the sources asked for it, so a NetEase not yet asked can still offer its translation.
     */
    data class Found(
        val lyrics: ParsedLyrics,
        val source: String,
        val id: String,
        override val savedAt: Long,
        override val tried: Set<LyricsSourceId> = emptySet(),
    ) : CacheEntry

    /**
     *  Nothing matched in [tried]: a source switched on since is asked instead of trusting this.
     *  [partial]: a source could not be asked (server error, timeout), so this is kept only briefly.
     */
    data class NotFound(override val tried: Set<LyricsSourceId>, val partial: Boolean, override val savedAt: Long) : CacheEntry
}

/** Every source on now ([sources]) was asked for this "not found": it still holds. A source switched on (or added) since is asked instead. */
internal fun CacheEntry.NotFound.covers(sources: List<LyricsSourceId>): Boolean = tried.containsAll(sources)

/** The sources these lyrics are known to have come from or been asked of */
internal fun CacheEntry.Found.asked(): Set<LyricsSourceId> = tried + setOfNotNull(LyricsCache.sourceIdOf(source))

/**
 *  The sources on now ([sources], in order) that might better these remembered lyrics and haven't
 *  been asked: for plain lyrics, those that can have timing; for synced lyrics with no Chinese
 *  translation, when [translate] is on, those that carry translations. Empty: keep them as they are.
 */
internal fun CacheEntry.Found.worthAsking(sources: List<LyricsSourceId>, translate: Boolean): List<LyricsSourceId> {
    if (lyrics.instrumental) return emptyList()
    val asked = asked()
    return when {
        !lyrics.synced -> sources.filter { !it.plainOnly && it !in asked }
        translate && !LyricsResolver.hasChineseTranslation(lyrics) -> sources.filter { it.translations && it !in asked }
        else -> emptyList()
    }
}

/**
 *  Two levels: an in-memory LRU of [MEMORY_ENTRIES] tracks, and one JSON file per track in
 *  cacheDir/lyrics (name = SHA-1 of the song's identity). Found lyrics live [FOUND_TTL_MS],
 *  "not found" [NOT_FOUND_TTL_MS], or [PARTIAL_NOT_FOUND_TTL_MS] when a source could not be asked. The folder is kept under [MAX_DISK_BYTES], least recently used
 *  files first. The system may also clear it (it is cache).
 */
internal class LyricsCache(private val dir: File) {
    private val memory = object : LinkedHashMap<String, CacheEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?) = size > MEMORY_ENTRIES
    }

    /** The same song from another app, or after a restart, hits the same entry; the player package isn't part of it. */
    fun keyOf(track: Track): String {
        val id = listOf(
            TextMatch.compact(track.title),
            TextMatch.compact(track.artist),
            TextMatch.compact(track.album),
            if (track.durationMs > 0) ((track.durationMs + 500) / 1000).toString() else "",
        ).joinToString("\u0001")
        val digest = MessageDigest.getInstance("SHA-1").digest(id.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Memory only: cheap enough for the main thread. */
    fun peek(key: String): CacheEntry? = synchronized(memory) { memory[key] }?.takeIf { !expired(it) }

    suspend fun get(key: String): CacheEntry? {
        peek(key)?.let { return it }
        val entry = withContext(Dispatchers.IO) { readDisk(key) } ?: return null
        synchronized(memory) { memory[key] = entry }
        return entry
    }

    suspend fun put(key: String, entry: CacheEntry) {
        synchronized(memory) { memory[key] = entry }
        withContext(Dispatchers.IO) { writeDisk(key, entry) }
    }

    private fun expired(e: CacheEntry): Boolean {
        val age = System.currentTimeMillis() - e.savedAt
        val ttl = when (e) {
            is CacheEntry.Found -> FOUND_TTL_MS
            is CacheEntry.NotFound -> if (e.partial) PARTIAL_NOT_FOUND_TTL_MS else NOT_FOUND_TTL_MS
        }
        return age !in 0..ttl
    }

    private fun readDisk(key: String): CacheEntry? {
        val f = File(dir, "$key.json")
        if (!f.isFile) return null
        val entry = try {
            decode(JSONObject(f.readText()))
        } catch (e: Exception) {
            Log.w(TAG, "Dropping unreadable lyrics cache file", e)
            null
        }
        if (entry == null || expired(entry)) {
            f.delete()
            return null
        }
        f.setLastModified(System.currentTimeMillis()) //recently used: trimmed last
        return entry
    }

    private fun writeDisk(key: String, entry: CacheEntry) {
        try {
            if (!dir.isDirectory && !dir.mkdirs()) return
            val tmp = File(dir, "$key.tmp")
            tmp.writeText(encode(entry).toString())
            val target = File(dir, "$key.json")
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
            trim()
        } catch (e: Exception) {
            Log.w(TAG, "Could not write lyrics cache", e)
        }
    }

    private fun trim() {
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= MAX_DISK_BYTES * 4 / 5) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun encode(e: CacheEntry): JSONObject = JSONObject().apply {
        put("v", VERSION)
        put("savedAt", e.savedAt)
        put("tried", JSONArray().apply { for (id in e.tried) put(id.key) })
        when (e) {
            is CacheEntry.NotFound -> {
                put("status", "notfound")
                put("partial", e.partial)
            }
            is CacheEntry.Found -> {
                put("status", "found")
                put("source", e.source)
                put("id", e.id)
                put("synced", e.lyrics.synced)
                put("instrumental", e.lyrics.instrumental)
                put("lines", JSONArray().apply {
                    for (l in e.lyrics.lines) {
                        put(JSONArray().apply {
                            put(l.timeMs)
                            put(l.text)
                            val words = l.words
                            if (l.translation != null || words != null) put(l.translation ?: JSONObject.NULL)
                            //[[start, end, text], ...]
                            if (words != null) put(JSONArray().apply { for (w in words) put(JSONArray().put(w.startMs).put(w.endMs).put(w.text)) })
                        })
                    }
                })
            }
        }
    }

    private fun decode(o: JSONObject): CacheEntry? {
        if (o.optInt("v") != VERSION) return null
        val savedAt = o.optLong("savedAt", 0)
        val tried = o.optJSONArray("tried")?.let { arr ->
            (0 until arr.length()).mapNotNullTo(HashSet()) { i -> LyricsSourceId.entries.firstOrNull { it.key == arr.optString(i) } }
        }
        return when (o.optString("status")) {
            //Saved before the source list: LRCLIB always, NetEase when it was on
            "notfound" -> CacheEntry.NotFound(
                tried ?: if (o.optBoolean("neteaseTried")) setOf(LyricsSourceId.Lrclib, LyricsSourceId.Netease) else setOf(LyricsSourceId.Lrclib),
                o.optBoolean("partial"),
                savedAt,
            )
            "found" -> {
                val arr = o.getJSONArray("lines")
                val lines = ArrayList<LyricLine>(arr.length())
                for (i in 0 until arr.length()) {
                    val l = arr.getJSONArray(i)
                    val translation = if (l.length() > 2 && !l.isNull(2)) l.getString(2) else null
                    val words = if (l.length() > 3) l.getJSONArray(3).let { ws ->
                        (0 until ws.length()).map { j -> ws.getJSONArray(j).let { w -> LyricWord(w.getLong(0), w.getLong(1), w.getString(2)) } }
                    } else null
                    lines += LyricLine(l.getLong(0), l.getString(1), translation, words)
                }
                CacheEntry.Found(
                    ParsedLyrics(o.optBoolean("synced"), lines, o.optBoolean("instrumental")),
                    o.optString("source"),
                    o.optString("id"),
                    savedAt,
                    //Saved before the source list: only the source it came from is known to have been asked
                    tried ?: listOfNotNull(sourceIdOf(o.optString("source"))).toSet(),
                )
            }
            else -> null
        }
    }

    companion object {
        private const val TAG = "SpindleLyrics"

        /** The source a [CacheEntry.Found.source] name came from */
        fun sourceIdOf(name: String): LyricsSourceId? = when (name) {
            LrclibProvider.NAME -> LyricsSourceId.Lrclib
            NeteaseProvider.NAME -> LyricsSourceId.Netease
            QQMusicProvider.NAME -> LyricsSourceId.QQMusic
            KugouProvider.NAME -> LyricsSourceId.Kugou
            LyricsOvhProvider.NAME -> LyricsSourceId.LyricsOvh
            else -> null
        }
        /**
         *  2: LRCLIB answers are now swapped for NetEase ones with translations; 3: word timing
         *  (KRC, yrc, QRC) is kept, so older entries are dropped to be looked up again with it
         */
        private const val VERSION = 3
        const val MEMORY_ENTRIES = 50
        const val FOUND_TTL_MS = 60L * 24 * 60 * 60 * 1000
        const val NOT_FOUND_TTL_MS = 3L * 24 * 60 * 60 * 1000
        const val PARTIAL_NOT_FOUND_TTL_MS = 8L * 60 * 60 * 1000
        const val MAX_DISK_BYTES = 5L * 1024 * 1024
    }
}
