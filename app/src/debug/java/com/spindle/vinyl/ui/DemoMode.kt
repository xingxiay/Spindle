package com.spindle.vinyl.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.spindle.vinyl.R
import com.spindle.vinyl.core.ArtPalette
import com.spindle.vinyl.core.BurnIn
import com.spindle.vinyl.core.Capabilities
import com.spindle.vinyl.core.CustomActionUi
import com.spindle.vinyl.core.LyricLine
import com.spindle.vinyl.core.Lyrics
import com.spindle.vinyl.core.LyricsHub
import com.spindle.vinyl.core.LyricsState
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.core.PlayQueue
import com.spindle.vinyl.core.PlaybackSnapshot
import com.spindle.vinyl.core.PlayerCommands
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.QueueEntry
import com.spindle.vinyl.core.SessionInfo
import com.spindle.vinyl.core.SourceApp
import com.spindle.vinyl.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 *  Testing hook: launched with `--ez demo true` (optionally `--ez demo_idle true`), publishes a
 *  fake player into [PlayerHub] and installs commands that drive it, so the UI can be seen with
 *  no real music app. Inactive without that extra, and in builds that aren't debuggable: the
 *  launcher activity is exported, so any app could send it. Demo data is the "player's" own
 *  content, like any real app's titles, so it isn't localised.
 *
 *  It also stands in for the lyrics layer, so every lyrics state can be seen: song 1 has synced
 *  lyrics with translations, song 2 synced lyrics without, song 3 plain (unsynced) lyrics, and
 *  the podcast none. Each lookup "loads" for a moment first; retry repeats it.
 */
object DemoMode {
    private class Song(val title: String, val artist: String, val album: String, val hueA: Float, val hueB: Float, val durationMs: Long)

    private val songs = listOf(
        Song("Midnight Groove", "The Velvet Static", "Analog Hearts", 18f, 330f, 210_000),
        Song("A Very Long Song Title That Has To Scroll Across The Screen (2026 Remaster)", "Lumen & The Tides", "Long Way Home", 200f, 262f, 245_000),
        Song("Sunday Paper", "Mira Okafor", "Little Rooms", 95f, 42f, 188_000),
    )
    private val podcast = Song("Episode 42: The Vinyl Revival", "Groove Talk", "Groove Talk", 150f, 190f, 1_920_000)

    private const val DEMO_SOURCE = "Spindle Demo"
    private val LYRICS_TOKEN = Any()

    private val midnightGroove = listOf(
        "Needle drops, the room goes quiet" to "唱针落下，房间安静下来",
        "City hum beneath the static" to "城市的嗡鸣藏在杂音之下",
        "We spin slow at thirty-three" to "我们以三十三转慢慢旋转",
        "Velvet light on you and me" to "天鹅绒般的光洒在你我身上",
        "" to null,
        "Hold the groove, don't let it go" to "守住这段律动，别让它溜走",
        "Every crackle feels like home" to "每一声噼啪都像回到家",
        "Midnight turning, round and round" to "午夜在旋转，一圈又一圈",
        "Lost and found in vinyl sound" to "在黑胶声里迷失又重逢",
        "Count the rings back to the start" to "数着纹路回到起点",
        "Every one a beating heart" to "每一圈都是跳动的心",
        "Turn it over, side B waits" to "翻个面，B 面在等待",
        "Dust and gold on dinner plates" to "餐盘上落着尘埃与金光",
        "" to null,
        "Hold the groove, don't let it go" to "守住这段律动，别让它溜走",
        "Every crackle feels like home" to "每一声噼啪都像回到家",
        "Midnight turning, round and round" to "午夜在旋转，一圈又一圈",
        "Lost and found in vinyl sound" to "在黑胶声里迷失又重逢",
        "Round and round" to "一圈又一圈",
        "Round and round" to "一圈又一圈",
        "Needle lifts, the night is done" to "唱针抬起，夜已散场",
    )

    private val longWayHome = listOf<Pair<String, String?>>(
        "Out past the harbour where the tide lines bend" to null,
        "I kept a light on for the long way home" to null,
        "The radio was humming every song we used to know by heart" to null,
        "And all the miles folded up like paper in my hand" to null,
        "" to null,
        "Oh, carry me across the water" to null,
        "Oh, I can hear the tides" to null,
        "We were never lost, we were only taking the long way round" to null,
        "Leave the porch light burning" to null,
        "" to null,
        "Salt on the window and a song on the wire" to null,
        "Every little station fading into one" to null,
        "Oh, carry me across the water" to null,
        "Oh, I can hear the tides" to null,
        "The long way home" to null,
    )

    private val sundayPaper = listOf<Pair<String, String?>>(
        "Coffee rings on the Sunday paper" to "周日报纸上的咖啡渍",
        "Crosswords we never finish" to "永远填不完的填字游戏",
        "Light through the little rooms" to "阳光穿过小小的房间",
        "" to null,
        "Read me the headlines slowly" to "慢慢给我念念头条",
        "Nothing that can't wait till Monday" to "没有什么不能等到周一",
        "Stay a while, stay a while" to "多待一会儿，多待一会儿",
    )

    private lateinit var app: Context
    private var index = 0
    private var onPodcast = false
    private var playing = true
    private var position = 0L
    private var measuredAt = 0L
    private var liked = false
    private val arts = HashMap<String, Bitmap>()
    private val main = Handler(Looper.getMainLooper())
    private var lyricsWatch = false

    fun handle(context: Context, intent: Intent?) {
        if (intent?.getBooleanExtra("demo", false) != true) return
        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return
        app = context.applicationContext
        PlayerHub.commands = Commands
        LyricsHub.retry = { publishLyrics() }
        watchLyrics()
        if (intent.getBooleanExtra("demo_idle", false)) {
            PlayerHub.publish(PlayerState(listenerConnected = true))
            return
        }
        position = 64_000
        measuredAt = SystemClock.elapsedRealtime()
        publish()
    }

    /**
     *  Testing hook, debuggable builds only: `--ez oled_fast true` shortens burn-in protection's
     *  timers (see [BurnIn.Timing.Fast]) until the process ends; `false` puts them back.
     */
    fun handleBurnIn(context: Context, intent: Intent?) {
        if (intent?.hasExtra("oled_fast") != true) return
        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return
        BurnIn.timing = if (intent.getBooleanExtra("oled_fast", false)) BurnIn.Timing.Fast else BurnIn.Timing.Default
    }

    private fun now() = SystemClock.elapsedRealtime()
    private fun current() = if (onPodcast) podcast else songs[index]
    private fun livePosition() = if (playing) (position + now() - measuredAt).coerceAtMost(current().durationMs) else position

    private fun publish() {
        val s = current()
        val songChanged = PlayerHub.state.value.nowPlaying?.track?.key != key(s)
        val pkg = app.packageName
        val np = NowPlaying(
            sessionId = if (onPodcast) "demo-2" else "demo-1",
            source = SourceApp(pkg, if (onPodcast) "Demo Podcasts" else "Demo Player"),
            track = Track(s.title, s.artist, s.album, s.durationMs, key(s)),
            art = arts.getOrPut(s.title) { art(s) },
            artKey = "demo-art-${s.title}",
            palette = palette(s),
            playback = PlaybackSnapshot(playing, position, measuredAt, 1f),
            capabilities = Capabilities(canSeek = true),
            customActions = listOf(
                CustomActionUi("like", if (liked) "Unlike" else "Like", if (liked) R.drawable.ui_demo_heart_filled else R.drawable.ui_demo_heart, pkg),
                CustomActionUi("shuffle", "Shuffle", 0, pkg),
            ),
            //The songs as a queue; the podcast has none
            queue = if (onPodcast) null else PlayQueue(
                title = "Up next",
                items = songs.mapIndexed { i, song -> QueueEntry(i.toLong(), song.title, song.artist, null, null) },
                activeId = index.toLong(),
                canSkipTo = true,
            ),
        )
        PlayerHub.publish(
            PlayerState(
                listenerConnected = true,
                nowPlaying = np,
                sessions = listOf(
                    SessionInfo("demo-1", SourceApp(pkg, "Demo Player"), songs[index].title, songs[index].artist, playing && !onPodcast, false, !onPodcast),
                    SessionInfo("demo-2", SourceApp(pkg, "Demo Podcasts"), podcast.title, podcast.artist, playing && onPodcast, false, onPodcast),
                ),
            )
        )
        if (songChanged) publishLyrics()
    }

    private fun key(s: Song) = "demo|${s.title}"

    /** As a lyrics lookup would: loading for a moment, then the answer */
    private fun publishLyrics() {
        val s = current()
        val k = key(s)
        main.removeCallbacksAndMessages(LYRICS_TOKEN)
        LyricsHub.publish(LyricsState.Loading(k))
        main.postAtTime({ if (key(current()) == k) LyricsHub.publish(lyricsFor(s)) }, LYRICS_TOKEN, SystemClock.uptimeMillis() + 900)
    }

    /**
     *  Once the real lyrics layer is merged it looks the demo songs up too, and finds nothing;
     *  put the demo lyrics back when it answers about a demo song.
     */
    private fun watchLyrics() {
        if (lyricsWatch) return
        lyricsWatch = true
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            LyricsHub.state.collect { st ->
                val k = when (st) {
                    is LyricsState.NotFound -> st.trackKey
                    is LyricsState.Failed -> st.trackKey
                    is LyricsState.Found -> st.lyrics.trackKey.takeIf { st.lyrics.source != DEMO_SOURCE }
                    else -> null
                }
                if (k != null && k == PlayerHub.state.value.nowPlaying?.track?.key && k.startsWith("demo|")) {
                    LyricsHub.publish(lyricsFor(current()))
                }
            }
        }
    }

    private fun lyricsFor(s: Song): LyricsState {
        val k = key(s)
        return when (s) {
            songs[0] -> LyricsState.Found(Lyrics(k, synced = true, lines = timed(midnightGroove, 9_000, 5_600), source = DEMO_SOURCE))
            songs[1] -> LyricsState.Found(Lyrics(k, synced = true, lines = timed(longWayHome, 12_000, 6_400), source = DEMO_SOURCE))
            songs[2] -> LyricsState.Found(Lyrics(k, synced = false, lines = sundayPaper.map { LyricLine(-1, it.first, it.second) }, source = DEMO_SOURCE))
            else -> LyricsState.NotFound(k)
        }
    }

    /** Lines from [start] ms, every [gap] ms give or take a little, so the timing feels sung */
    private fun timed(lines: List<Pair<String, String?>>, start: Long, gap: Long): List<LyricLine> {
        var t = start
        return lines.mapIndexed { i, (text, tr) ->
            LyricLine(t, text, tr).also { t += gap + ((i * 37) % 5 - 2) * 300L + (if (text.isEmpty()) gap else 0L) }
        }
    }

    private fun setPlaying(p: Boolean) {
        position = livePosition()
        measuredAt = now()
        playing = p
        publish()
    }

    private fun jump(to: Int) {
        index = (to + songs.size) % songs.size
        position = 0
        measuredAt = now()
        publish()
    }

    private object Commands : PlayerCommands {
        override fun play() = if (::app.isInitialized) setPlaying(true) else Unit
        override fun pause() = setPlaying(false)
        override fun playPause() = setPlaying(!playing)
        override fun next() = jump(index + 1)
        override fun previous() = if (livePosition() > 3_000) seekTo(0) else jump(index - 1)
        override fun seekTo(positionMs: Long) {
            position = positionMs.coerceIn(0, current().durationMs)
            measuredAt = now()
            publish()
        }
        override fun customAction(actionId: String) {
            if (actionId == "like") liked = !liked
            publish()
        }
        override fun skipToQueueItem(id: Long) {
            if (!onPodcast && id in songs.indices.map(Int::toLong)) jump(id.toInt())
        }
        override fun selectSession(sessionId: String) {
            onPodcast = sessionId == "demo-2"
            position = 0
            measuredAt = now()
            publish()
        }
        override fun openSourceApp() = false
    }

    private fun hsv(h: Float, s: Float, v: Float) = android.graphics.Color.HSVToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s, v))

    private fun palette(s: Song) = ArtPalette(
        dominant = hsv(s.hueB, 0.65f, 0.5f),
        vibrant = hsv(s.hueA, 0.75f, 0.92f),
        muted = hsv(s.hueA, 0.3f, 0.55f),
        darkMuted = hsv(s.hueB, 0.55f, 0.2f),
        lightVibrant = hsv(s.hueA, 0.4f, 1f),
        onDominant = android.graphics.Color.WHITE,
    )

    /** Generated "album art": a gradient sky, a sun and some bands */
    private fun art(s: Song): Bitmap {
        val n = 600
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, n * 0.3f, n.toFloat(), hsv(s.hueA, 0.7f, 0.95f), hsv(s.hueB, 0.85f, 0.3f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, n.toFloat(), n.toFloat(), p)
        p.shader = RadialGradient(n * 0.62f, n * 0.42f, n * 0.24f, hsv(s.hueA + 30f, 0.35f, 1f), hsv(s.hueA + 10f, 0.8f, 0.9f), Shader.TileMode.CLAMP)
        c.drawCircle(n * 0.62f, n * 0.42f, n * 0.22f, p)
        p.shader = null
        for (i in 0 until 6) {
            p.color = hsv(s.hueB + i * 8f, 0.7f, 0.25f + i * 0.06f)
            p.alpha = 210
            val y = n * (0.6f + i * 0.07f)
            c.drawRect(0f, y, n.toFloat(), y + n * 0.045f, p)
        }
        return bmp
    }
}
