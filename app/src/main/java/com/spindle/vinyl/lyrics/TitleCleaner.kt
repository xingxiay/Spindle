package com.spindle.vinyl.lyrics

/**
 *  Turns what a player reports ("孤勇者（《英雄联盟：双城之战》动画剧集中文主题曲）", "The Weeknd - Blinding
 *  Lights (Official Video)" by "TheWeekndVEVO") into the title and artists a lyrics site knows.
 *  Pure Kotlin, unit-tested.
 */
internal object TitleCleaner {

    /** What to search for: [titles] best first (never empty), [artists] split into names (may be empty). */
    data class Query(
        val titles: List<String>,
        val artists: List<String>,
        /** False when the artist is a channel name ("XYZ - Topic", "...VEVO") or missing: don't insist on it */
        val artistTrusted: Boolean = artists.isNotEmpty(),
    ) {
        val title: String get() = titles.first()
        val artist: String get() = artists.joinToString(" ")
    }

    fun query(rawTitle: String, rawArtist: String): Query {
        var title = TextMatch.nfkc(rawTitle)
        val artistRaw = TextMatch.nfkc(rawArtist)
        var artists = splitArtists(cleanArtist(artistRaw))
        val channel = artistRaw.isBlank() || isChannel(artistRaw)
        var fromTitle = false

        val variants = ArrayList<String>()

        //"Artist - Title" (typical of YouTube videos) when the artist is missing, a channel, or repeated in the title
        val dash = DASH_SPLIT.find(title)
        if (dash != null) {
            val left = title.substring(0, dash.range.first).trim()
            val right = title.substring(dash.range.last + 1).trim()
            val leftIsArtist = artists.isNotEmpty() && TextMatch.artistSimilarity(artists, splitArtists(left)) >= 0.8
            val rightIsArtist = artists.isNotEmpty() && TextMatch.artistSimilarity(artists, splitArtists(right)) >= 0.8
            when {
                left.isNotEmpty() && right.isNotEmpty() && !isVersionSuffix(right) && (leftIsArtist || channel) -> {
                    if (channel) {
                        artists = splitArtists(cleanArtist(left))
                        fromTitle = true
                    }
                    title = right
                }
                rightIsArtist && left.isNotEmpty() -> title = left
            }
        }

        val cleaned = clean(title)
        if (cleaned.isNotEmpty()) variants += cleaned

        //A title in 《》『』「」“”"" or 【】 next to the artist's name ("陈奕迅《孤勇者》", "米津玄師 MV「Lemon」"):
        //the quoted part is the song. Quotes inside a bracketed note ("(《英雄联盟》主题曲)") are ignored.
        val unbracketed = PAREN_GROUP.replace(title, " ")
        for (m in QUOTED.findAll(unbracketed)) {
            val inner = clean(m.groupValues[1])
            if (inner.isEmpty() || TextMatch.compact(inner) == TextMatch.compact(cleaned)) continue
            val outside = clean(unbracketed.removeRange(m.range))
            val outsideIsArtist = TextMatch.compact(outside).isEmpty() ||
                (artists.isNotEmpty() && TextMatch.artistSimilarity(artists, splitArtists(outside)) >= 0.6)
            if (outsideIsArtist || cleaned.isEmpty()) {
                variants.add(0, inner)
                if (artists.isEmpty() && outside.isNotEmpty()) {
                    artists = splitArtists(cleanArtist(outside))
                    fromTitle = true
                }
            }
        }

        val original = TextMatch.nfkc(rawTitle)
        if (variants.isEmpty()) variants += original.ifBlank { rawTitle.trim() }
        return Query(
            titles = variants.distinctBy { TextMatch.compact(it) }.filter { it.isNotBlank() }.ifEmpty { listOf(original) },
            artists = artists,
            artistTrusted = artists.isNotEmpty() && (!channel || fromTitle),
        )
    }

    /**
     *  Strips decorations from one title: bracketed notes (except a leading one that is part of the
     *  name, like "(I Can't Get No) Satisfaction"), "feat." credits, " - Remastered 2011"-style
     *  suffixes and video noise ("Official Video", "MV", "高清"...). Returns "" when nothing is left.
     */
    fun clean(raw: String): String {
        var s = TextMatch.nfkc(raw)
        s = FEAT_BRACKETED.replace(s, " ")
        s = FEAT_TAIL.replace(s, "")
        //Repeat: brackets can nest one level ("Title (Live (2011))")
        repeat(3) {
            s = BRACKETED.replace(s) { m ->
                val inner = m.groupValues[1]
                if (m.range.first == 0 && !isNoise(inner) && m.range.last < s.trimEnd().length - 1) m.value else " "
            }
        }
        s = VERSION_SUFFIX.replace(s, "")
        s = NOISE_WORDS.replace(s, " ")
        s = CJK_NOISE.replace(s, " ")
        s = s.replace(Regex("\\s+"), " ").trim().trim('-', '–', '—', '|', ':', '/', '·', ',', '~', ' ')
        return s
    }

    /** Words that mark a different recording than the studio version; a candidate carrying one the track doesn't is penalised. */
    fun versionMarkers(s: String): Set<String> {
        val lower = TextMatch.nfkc(s).lowercase()
        return VERSION_MARKERS.filterTo(HashSet()) { (_, re) -> re.containsMatchIn(lower) }.mapTo(HashSet()) { it.first }
    }

    private fun cleanArtist(s: String): String {
        var a = s
        a = a.replace(Regex("(?i)\\s*-\\s*topic$"), "")
        a = a.replace(Regex("(?i)vevo$"), "")
        a = a.replace(Regex("(?i)\\b(official|channel)\\b"), " ")
        a = a.replace(Regex("官方(频道|頻道|账号|帳號)?|频道|頻道"), " ")
        return a.replace(Regex("\\s+"), " ").trim()
    }

    /** "A、B & C" → its names (a source's own artist field, as for the track's) */
    fun splitArtists(s: String): List<String> =
        s.split(ARTIST_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }

    private fun isChannel(artist: String): Boolean =
        Regex("(?i)(-\\s*topic$|vevo|official|records|channel|官方|频道|頻道|\\bTV\\b)").containsMatchIn(artist)

    private fun isNoise(inner: String): Boolean =
        NOISE_WORDS.containsMatchIn(inner) || CJK_NOISE.containsMatchIn(inner) || VERSION_MARKERS.any { it.second.containsMatchIn(inner.lowercase()) }

    private fun isVersionSuffix(s: String) = VERSION_SUFFIX.matches(" - $s")

    private val DASH_SPLIT = Regex("\\s+[-–—|]\\s+|\\s*[｜]\\s*")
    private val QUOTED = Regex("[《『「“\"【]([^《》『』「」“”\"【】]+)[》』」”\"】]")
    private val PAREN_GROUP = Regex("[(\\[{]([^()\\[\\]{}]*)[)\\]}]")
    private val FEAT_BRACKETED = Regex("(?i)\\s*[(\\[]\\s*(feat|ft|featuring|with)\\.?\\s[^)\\]]*[)\\]]")
    private val FEAT_TAIL = Regex("(?i)\\s+(feat|ft|featuring)\\.?\\s.*$")
    private val BRACKETED = Regex("[(\\[【〔{<]([^()\\[\\]【】〔〕{}<>]*)[)\\]】〕}>]")
    private val VERSION_SUFFIX = Regex(
        "(?i)\\s+[-–—]\\s+[^-–—]*(remaster|live|version|ver\\.|edit|mix|mono|stereo|demo|acoustic|instrumental|single|bonus|anniversary|deluxe|from\\s|soundtrack|版)[^-–—]*$"
    )
    private val NOISE_WORDS = Regex(
        "(?i)(?<![\\p{L}\\p{N}])(official\\s+(music\\s+)?video|official\\s+audio|official\\s+mv|official\\s+lyric\\s+video|lyric\\s+video|lyrics?|visualizer|music\\s+video|audio|m/v|mv|pv|hd|hq|4k|1080p)(?![\\p{L}\\p{N}])"
    )
    private val CJK_NOISE = Regex(
        "(?i)官方(完整)?(版)?(mv|高清)?|高清(mv)?|动态歌词|動態歌詞|歌词版|歌詞版|歌词|歌詞|高音质|高音質|无损音质|無損音質|(?<![a-z])(mv|m/v)(?![a-z])"
    )
    private val ARTIST_SPLIT = Regex("(?i)\\s*(,|，|、|&|/|;|×|\\sx\\s|\\sfeat\\.?\\s|\\sft\\.?\\s|\\sand\\s)\\s*")

    private val VERSION_MARKERS: List<Pair<String, Regex>> = listOf(
        "live" to Regex("(?<![\\p{L}])live(?![\\p{L}])|现场|現場|演唱会|演唱會|live版"),
        "remix" to Regex("remix|(?<![\\p{L}])mix(?![\\p{L}])|dj版|(?<![\\p{L}])dj(?![\\p{L}])|混音版"),
        "instrumental" to Regex("instrumental|伴奏|(?<![\\p{L}])inst\\.?(?![\\p{L}])|off\\s*vocal|纯音乐|純音樂|karaoke|卡拉ok"),
        "cover" to Regex("(?<![\\p{L}])cover(?![\\p{L}])|翻唱|翻自|原唱"),
        "acoustic" to Regex("acoustic|不插电|不插電"),
        "piano" to Regex("piano|钢琴|鋼琴"),
        "sped" to Regex("sped\\s*up|slowed|reverb|nightcore|加速版|降速版|0\\.8x|1\\.2x"),
        "kids" to Regex("童声|童聲|儿童版|兒童版"),
    )
}
