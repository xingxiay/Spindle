package com.spindle.vinyl.lyrics

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Ignore
import org.junit.Test

/**
 *  Asks the real QQ Music, Kugou and lyrics.ovh for three well-known songs and prints only the shape of
 *  the answer (found, synced, line and translation counts), never the words. Off by default: remove
 *  the @Ignore and run with the environment variable SPINDLE_LIVE=1 to check the endpoints still work.
 */
class LiveProvidersTest {
    private val songs = listOf(
        Triple("Lemon", "米津玄師", 255_000L),
        Triple("Shape of You", "Ed Sheeran", 233_000L),
        Triple("晴天", "周杰伦", 269_000L),
        Triple("夜に駆ける", "YOASOBI", 261_000L),
    )

    @Ignore("Live network probe; see the class doc")
    @Test
    fun probe() = runBlocking {
        assumeTrue(System.getenv("SPINDLE_LIVE") == "1")
        //The failure's kind only (an exception's text could quote a response)
        val log: (String) -> Unit = { println("    (logged) " + it.substringBefore(":") + " / " + it.substringAfterLast("HttpStatusException", "-")) }
        val providers = listOf(QQMusicProvider(log = log), KugouProvider(log = log), LyricsOvhProvider(log = log))
        for (p in providers) {
            for ((i, song) in songs.withIndex()) {
                val (title, artist, duration) = song
                val line = try {
                    val hit = p.find(TitleCleaner.query(title, artist), title, duration, emptySet())
                    if (hit == null) {
                        "found=false"
                    } else {
                        val l = hit.lyrics
                        "found=true synced=${l.synced} instrumental=${l.instrumental} lines=${l.lines.count { it.text.isNotBlank() }} " +
                            "translations=${l.lines.count { it.translation != null }} chinese=${LyricsResolver.hasChineseTranslation(l)} " +
                            "strong=${hit.match.strong} delta=${hit.match.durationDeltaMs}"
                    }
                } catch (e: Exception) {
                    "error=${e.javaClass.simpleName}"
                }
                println("LIVE ${p.name} song#$i $line")
            }
        }
    }
}
