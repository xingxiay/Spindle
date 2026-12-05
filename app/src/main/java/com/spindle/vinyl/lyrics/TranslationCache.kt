package com.spindle.vinyl.lyrics

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 *  A finished machine translation of one song's lines into one language. [skipped]: the song was
 *  already in that language, so nothing was translated. [found]: source line → translation.
 */
internal data class TranslationEntry(val skipped: Boolean, val found: Map<String, String>, val savedAt: Long)

internal interface TranslationStore {
    /** Memory only: cheap enough for the main thread */
    fun peek(key: String): TranslationEntry?
    suspend fun get(key: String): TranslationEntry?
    suspend fun put(key: String, entry: TranslationEntry)
}

/**
 *  Machine translations, like [LyricsCache]: an in-memory LRU of [MEMORY_ENTRIES] and one JSON file
 *  per (lines, language) in cacheDir/lyrics-translations, named by [LyricsTranslator.keyOf]. Entries
 *  live [TTL_MS]; the folder is kept under [MAX_DISK_BYTES], least recently used first. Only
 *  complete answers are stored: a translation that failed part-way is asked again later.
 */
internal class TranslationCache(private val dir: File) : TranslationStore {
    private val memory = object : LinkedHashMap<String, TranslationEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TranslationEntry>?) = size > MEMORY_ENTRIES
    }

    override fun peek(key: String): TranslationEntry? = synchronized(memory) { memory[key] }?.takeIf { !expired(it) }

    override suspend fun get(key: String): TranslationEntry? {
        peek(key)?.let { return it }
        val entry = withContext(Dispatchers.IO) { readDisk(key) } ?: return null
        synchronized(memory) { memory[key] = entry }
        return entry
    }

    override suspend fun put(key: String, entry: TranslationEntry) {
        synchronized(memory) { memory[key] = entry }
        withContext(Dispatchers.IO) { writeDisk(key, entry) }
    }

    private fun expired(e: TranslationEntry): Boolean = System.currentTimeMillis() - e.savedAt !in 0..TTL_MS

    private fun readDisk(key: String): TranslationEntry? {
        val f = File(dir, "$key.json")
        if (!f.isFile) return null
        val entry = try {
            decode(JSONObject(f.readText()))
        } catch (e: Exception) {
            Log.w(TAG, "Dropping unreadable translation cache file", e)
            null
        }
        if (entry == null || expired(entry)) {
            f.delete()
            return null
        }
        f.setLastModified(System.currentTimeMillis())
        return entry
    }

    private fun writeDisk(key: String, entry: TranslationEntry) {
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
            Log.w(TAG, "Could not write translation cache", e)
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

    private fun encode(e: TranslationEntry): JSONObject = JSONObject().apply {
        put("v", VERSION)
        put("savedAt", e.savedAt)
        put("skipped", e.skipped)
        put("lines", JSONArray().apply {
            for ((src, tr) in e.found) put(JSONArray().apply { put(src); put(tr) })
        })
    }

    private fun decode(o: JSONObject): TranslationEntry? {
        if (o.optInt("v") != VERSION) return null
        val arr = o.optJSONArray("lines") ?: JSONArray()
        val found = LinkedHashMap<String, String>(arr.length())
        for (i in 0 until arr.length()) {
            val pair = arr.getJSONArray(i)
            found[pair.getString(0)] = pair.getString(1)
        }
        return TranslationEntry(o.optBoolean("skipped"), found, o.optLong("savedAt", 0))
    }

    companion object {
        private const val TAG = "SpindleLyrics"
        private const val VERSION = 1
        const val MEMORY_ENTRIES = 30
        const val TTL_MS = 60L * 24 * 60 * 60 * 1000
        const val MAX_DISK_BYTES = 4L * 1024 * 1024
    }
}
