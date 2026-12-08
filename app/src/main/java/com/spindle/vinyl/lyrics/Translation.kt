package com.spindle.vinyl.lyrics

import com.spindle.vinyl.core.LyricLine
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale

/**
 *  The languages lyrics can be translated into, as stored in settings: [OFF], [SYSTEM] (follow the
 *  device language) or a BCP-47 tag from [choices].
 */
object TranslationLanguages {
    const val OFF = "off"
    const val SYSTEM = "system"
    const val DEFAULT = "zh-Hans"

    /** The picker's languages (BCP-47 tag to the language's name in itself) */
    val choices: List<Pair<String, String>> = listOf(
        "zh-Hans" to "简体中文",
        "zh-Hant" to "繁體中文",
        "en" to "English",
        "ja" to "日本語",
        "ko" to "한국어",
        "ms" to "Bahasa Melayu",
        "id" to "Bahasa Indonesia",
        "th" to "ไทย",
        "vi" to "Tiếng Việt",
        "es" to "Español",
        "fr" to "Français",
        "de" to "Deutsch",
    )

    /** The language to translate into for the setting [value] (a tag), or null for none. */
    fun resolve(value: String, system: Locale): String? = when (value) {
        OFF -> null
        SYSTEM -> fromLocale(system)
        else -> value.ifBlank { DEFAULT }
    }

    /** The tag for a device language: Chinese by script (or region), others by language alone. */
    fun fromLocale(locale: Locale): String? {
        val lang = locale.language.lowercase(Locale.ROOT)
        if (lang.isEmpty() || lang == "und") return null
        return when (lang) {
            "zh" -> {
                val hant = locale.script.equals("Hant", ignoreCase = true) ||
                    (locale.script.isEmpty() && locale.country.uppercase(Locale.ROOT) in TRADITIONAL_REGIONS)
                if (hant) "zh-Hant" else "zh-Hans"
            }
            "in" -> "id"
            "iw" -> "he"
            "ji" -> "yi"
            else -> lang
        }
    }

    /** [tag]'s name in its own language: "日本語" for "ja". */
    fun nativeName(tag: String): String {
        choices.firstOrNull { it.first == tag }?.let { return it.second }
        val l = Locale.forLanguageTag(tag)
        return l.getDisplayName(l).replaceFirstChar { it.titlecase(l) }.ifBlank { tag }
    }

    /** Google Translate's code for [tag] */
    fun googleCode(tag: String): String = when (tag) {
        "zh-Hans" -> "zh-CN"
        "zh-Hant" -> "zh-TW"
        else -> when (val base = tag.substringBefore('-').lowercase(Locale.ROOT)) {
            "he" -> "iw"
            "jv" -> "jw"
            "fil" -> "tl"
            "nb" -> "no"
            else -> base
        }
    }

    private val TRADITIONAL_REGIONS = setOf("TW", "HK", "MO")
}

/** What to do about translations for one song's lyrics. */
internal sealed interface TranslationPlan {
    /** Show none */
    data object None : TranslationPlan

    /** Keep the source's own (human) translations */
    data object Human : TranslationPlan

    /**
     *  Machine-translate [sources] (one per lyric line; null = leave that line without) from [from]
     *  ("auto", or a Google code) into [to] (a Google code). [detect]: skip the song when the
     *  translator says it is already in the target language.
     */
    data class Machine(val sources: List<String?>, val from: String, val to: String, val detect: Boolean) : TranslationPlan {
        /** Each text to send once, in order of first appearance */
        val unique: List<String> get() = sources.filterNotNull().distinct()
    }
}

/**
 *  Which lines get translated, from what, and when not to bother. Pure Kotlin, unit-tested.
 *
 *  Into Simplified Chinese, NetEase's human translation is kept when the song has one. Into
 *  Traditional Chinese, that human translation is converted (zh-CN → zh-TW) rather than the
 *  original translated afresh. Anything else is a machine translation of the original lines — so is
 *  a song whose own translations aren't Chinese (a bilingual LRC's romaji or English line), which
 *  the machine translation then replaces.
 *  Lines without letters (gaps, ♪, "...") are never sent; a song whose script already says it is in
 *  the target language (kana for Japanese, hangul for Korean, Han for Chinese, Thai) isn't either.
 */
internal object TranslationRules {

    fun plan(lines: List<LyricLine>, target: String?): TranslationPlan {
        if (target == null || lines.isEmpty()) return TranslationPlan.None
        //A bilingual LRC's second line may be romaji or English: only Chinese counts as NetEase's human translation
        val human = hasChineseTranslation(lines)
        if (target == "zh-Hans" && human) return TranslationPlan.Human
        val plan = if (target == "zh-Hant" && human) {
            TranslationPlan.Machine(
                lines.map { l -> l.translation?.let(::clean)?.takeIf { translatable(it) && translatable(l.text) } },
                from = "zh-CN", to = "zh-TW", detect = false,
            )
        } else {
            if (alreadyIn(lines.map { it.text }, target)) return TranslationPlan.None
            TranslationPlan.Machine(
                lines.map { l -> clean(l.text).takeIf(::translatable) },
                from = "auto", to = TranslationLanguages.googleCode(target), detect = true,
            )
        }
        return if (plan.sources.all { it == null }) TranslationPlan.None else plan
    }

    /**
     *  The lines' own translations are Chinese: most of those there are pass [isChinese]. A folded
     *  romaji or English line is the source's, but no Chinese translation to keep or convert.
     */
    fun hasChineseTranslation(lines: List<LyricLine>): Boolean {
        var n = 0
        var zh = 0
        for (l in lines) {
            val t = l.translation
            if (t.isNullOrBlank()) continue
            n++
            if (isChinese(t)) zh++
        }
        return zh > 0 && zh * 2 >= n
    }

    /** Chinese script: Han characters, and no kana or hangul (which make it Japanese or Korean). */
    fun isChinese(text: String): Boolean {
        var han = false
        for (ch in text) {
            when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL -> return false
                Character.UnicodeScript.HAN -> han = true
                else -> {}
            }
        }
        return han
    }

    /** [lines] with the translations in [found] (source text → translation) filled in by [plan]. */
    fun apply(lines: List<LyricLine>, plan: TranslationPlan.Machine, found: Map<String, String>): List<LyricLine> =
        lines.mapIndexed { i, l ->
            val tr = plan.sources.getOrNull(i)?.let(found::get)?.let(::clean)?.takeIf { it.isNotEmpty() && !sameText(l.text, it) }
            if (tr == l.translation) l else l.copy(translation = tr)
        }

    fun stripped(lines: List<LyricLine>): List<LyricLine> =
        if (lines.none { it.translation != null }) lines else lines.map { if (it.translation == null) it else it.copy(translation = null) }

    /** One line, trimmed, with no line breaks inside (they would split it in a batch). */
    fun clean(text: String): String = text.replace(BREAKS, " ").trim()

    /** Has something to translate: a letter in any script, not just ♪, digits or punctuation. */
    fun translatable(text: String): Boolean = text.any { Character.isLetter(it) }

    /**
     *  A translation not worth showing under [line]: the same words (ignoring case, punctuation,
     *  accents and Chinese script), or nothing left once those go.
     */
    fun sameText(line: String, translation: String): Boolean {
        val t = TextMatch.compact(translation)
        return t.isEmpty() || t == TextMatch.compact(line)
    }

    /** The translator's detected source language is the [target] language (a tag) itself. */
    fun sameLanguage(detected: String?, target: String): Boolean {
        if (detected.isNullOrBlank()) return false
        return base(detected) == base(TranslationLanguages.googleCode(target))
    }

    private fun base(code: String): String = when (val b = code.substringBefore('-').lowercase(Locale.ROOT)) {
        "iw" -> "he"
        "jw" -> "jv"
        "tl" -> "fil"
        "no" -> "nb"
        "in" -> "id"
        else -> b
    }

    /** Judging by script alone, the lines are already in [target] (a tag). Latin-script languages can't be told apart this way. */
    fun alreadyIn(texts: List<String>, target: String): Boolean {
        var n = 0
        var kana = 0
        var hangul = 0
        var han = 0
        var thai = 0
        for (t in texts) {
            if (!translatable(t)) continue
            n++
            var k = false
            var g = false
            var h = false
            var th = false
            for (ch in t) {
                when (Character.UnicodeScript.of(ch.code)) {
                    Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> k = true
                    Character.UnicodeScript.HANGUL -> g = true
                    Character.UnicodeScript.HAN -> h = true
                    Character.UnicodeScript.THAI -> th = true
                    else -> {}
                }
            }
            when {
                k -> kana++
                g -> hangul++
                h -> han++
                th -> thai++
            }
        }
        if (n == 0) return false
        val japanese = kana * 5 >= n
        return when (target.substringBefore('-')) {
            //Lines all in kanji count as Japanese in a song with kana
            "ja" -> (kana + if (japanese) han else 0) * 5 >= n * 3
            "ko" -> hangul * 5 >= n * 3
            "zh" -> !japanese && han * 5 >= n * 3
            "th" -> thai * 5 >= n * 3
            else -> false
        }
    }

    /** [texts] in batches of at most [maxChars] each, joined by line breaks (a longer text goes alone). Indices into [texts]. */
    fun batches(texts: List<String>, maxChars: Int): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        var cur = ArrayList<Int>()
        var size = 0
        for ((i, t) in texts.withIndex()) {
            val add = t.length + if (cur.isEmpty()) 0 else 1
            if (cur.isNotEmpty() && size + add > maxChars) {
                out += cur
                cur = ArrayList()
                size = 0
            }
            size += t.length + if (cur.isEmpty()) 0 else 1
            cur += i
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    private val BREAKS = Regex("[\\r\\n\\u2028\\u2029]+")
}

/** Machine translation of lyric lines. */
internal interface Translator {
    /** Short name, for logs and the cache key */
    val name: String

    /** The most characters to hand [translate] at once */
    val maxBatchChars: Int

    /**
     *  [texts] (single lines) from [from] ("auto" or a code) into [to]: one result per text (null
     *  when there is no usable one) and the source language the service detected, if it says.
     *  Throws [IOException] when the service can't be asked.
     */
    suspend fun translate(texts: List<String>, from: String, to: String): Translated
}

/**
 *  [complete]: false when some of the nulls in [lines] weren't really answered (out of requests, or
 *  a batch that didn't map back and wasn't asked again), so the result mustn't be kept as final.
 */
internal data class Translated(val lines: List<String?>, val detected: String?, val complete: Boolean = true)

/**
 *  Google Translate's free web endpoint (translate.googleapis.com, client=gtx): no key, no Google
 *  Play Services. Only the lyric text is sent (as a POST form, so a whole song fits in one request),
 *  with a generic browser User-Agent and no cookies. Lines go newline-joined and come back one
 *  segment per line; when a batch doesn't map back line for line, it is split and asked again, down
 *  to single lines, within [MAX_REQUESTS] requests per call.
 */
internal class GoogleTranslator(
    /** POSTs a form body; returns the response body, null for 404, throws [IOException] otherwise */
    private val post: suspend (url: String, form: String, headers: Map<String, String>) -> String?,
) : Translator {
    override val name = "google"
    override val maxBatchChars = 4_000

    override suspend fun translate(texts: List<String>, from: String, to: String): Translated {
        var budget = MAX_REQUESTS
        var detected: String? = null
        var complete = true
        val out = arrayOfNulls<String>(texts.size)

        suspend fun ask(start: Int, end: Int) {
            if (budget <= 0) {
                //These lines go unasked: say so, or the caller would keep them as untranslatable
                complete = false
                return
            }
            budget--
            val r = request(texts.subList(start, end), from, to)
            if (detected == null) detected = r.detected
            val lines = r.lines
            for (i in lines.indices) out[start + i] = lines[i]
            if (end - start > 1 && lines.all { it == null }) {
                //Didn't map back: smaller batches
                val mid = (start + end) / 2
                ask(start, mid)
                ask(mid, end)
            } else if (end - start > 1) {
                //Part of the batch didn't map back: ask each run of those lines again on its own (the
                //same batch would split the same way). A single line that still has none has none.
                var i = 0
                while (i < lines.size) {
                    if (lines[i] != null) { i++; continue }
                    val runStart = i
                    while (i < lines.size && lines[i] == null) i++
                    ask(start + runStart, start + i)
                }
            }
        }

        if (texts.isNotEmpty()) ask(0, texts.size)
        return Translated(out.toList(), detected, complete)
    }

    private suspend fun request(texts: List<String>, from: String, to: String): Translated {
        val form = "q=" + URLEncoder.encode(texts.joinToString("\n"), "UTF-8")
        val body = post(GoogleTranslateApi.url(from, to), form, HEADERS) ?: throw IOException("Translate endpoint not found")
        val r = GoogleTranslateApi.parse(body)
        return Translated(GoogleTranslateApi.align(texts.size, r.segments), r.detected)
    }

    companion object {
        const val MAX_REQUESTS = 12
        val HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36",
        )
    }
}

/** The gtx endpoint's request and response format. Pure Kotlin, unit-tested. */
internal object GoogleTranslateApi {
    /** [segments]: (translation, original) pairs in order; [detected]: the source language Google saw */
    data class Response(val segments: List<Pair<String, String>>, val detected: String?)

    fun url(from: String, to: String): String =
        "https://translate.googleapis.com/translate_a/single?client=gtx&sl=${enc(from)}&tl=${enc(to)}&dt=t"

    /** `[[["译文\n","original\n",null,null,3,...],...],null,"en",...]` */
    fun parse(body: String): Response {
        val root = try {
            MiniJson.parse(body)
        } catch (e: IllegalArgumentException) {
            throw IOException("Unreadable translation response", e)
        } as? List<*> ?: throw IOException("Unexpected translation response")
        val segments = (root.getOrNull(0) as? List<*>).orEmpty().mapNotNull { s ->
            val seg = s as? List<*> ?: return@mapNotNull null
            val tr = seg.getOrNull(0) as? String
            val orig = seg.getOrNull(1) as? String
            if (tr == null || orig == null) null else tr to orig
        }
        return Response(segments, (root.getOrNull(2) as? String)?.takeIf { it.isNotBlank() })
    }

    /**
     *  The translation of each of [count] newline-joined lines, from [segments]. A segment whose
     *  translation has a different number of line breaks than its original can't be split back:
     *  the lines it covers get null. All null when the line count doesn't come out right.
     */
    fun align(count: Int, segments: List<Pair<String, String>>): List<String?> {
        if (count <= 0) return emptyList()
        val out = arrayOfNulls<String>(count)
        val bad = BooleanArray(count)
        var line = 0
        val cur = StringBuilder()
        fun finish() {
            if (line < count && !bad[line]) out[line] = cur.toString().trim().ifEmpty { null }
            cur.setLength(0)
            line++
        }
        for ((tr, orig) in segments) {
            val breaks = orig.count { it == '\n' }
            val parts = tr.split('\n')
            if (parts.size - 1 == breaks) {
                parts.forEachIndexed { i, p ->
                    if (i > 0) finish()
                    cur.append(p)
                }
            } else {
                //The lines it has text in: a break at its very end only starts the next
                val last = line + orig.trimEnd('\n').count { it == '\n' }
                for (k in line..minOf(last, count - 1)) bad[k] = true
                repeat(breaks) { finish() }
            }
        }
        finish()
        return if (line != count) arrayOfNulls<String>(count).toList() else out.toList()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}

/**
 *  Just enough JSON for [GoogleTranslateApi]: arrays, objects (as maps), strings, numbers (Double),
 *  booleans and null. Throws [IllegalArgumentException] on malformed input. (org.json is only a stub
 *  in plain-JVM unit tests.)
 */
internal object MiniJson {
    fun parse(s: String): Any? {
        val p = Parser(s)
        p.ws()
        val v = p.value()
        p.ws()
        require(p.i == s.length) { "Trailing characters at ${p.i}" }
        return v
    }

    private class Parser(val s: String) {
        var i = 0

        fun ws() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(): Any? {
            require(i < s.length) { "Unexpected end" }
            return when (val c = s[i]) {
                '[' -> array()
                '{' -> obj()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else throw IllegalArgumentException("Unexpected '$c' at $i")
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            require(s.startsWith(word, i)) { "Bad literal at $i" }
            i += word.length
            return v
        }

        private fun number(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDoubleOrNull() ?: throw IllegalArgumentException("Bad number at $start")
        }

        private fun array(): List<Any?> {
            i++ //[
            val out = ArrayList<Any?>()
            ws()
            if (i < s.length && s[i] == ']') {
                i++
                return out
            }
            while (true) {
                ws()
                out += value()
                ws()
                require(i < s.length) { "Unterminated array" }
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return out
                    else -> throw IllegalArgumentException("Expected , or ] at ${i - 1}")
                }
            }
        }

        private fun obj(): Map<String, Any?> {
            i++ //{
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (i < s.length && s[i] == '}') {
                i++
                return out
            }
            while (true) {
                ws()
                require(i < s.length && s[i] == '"') { "Expected key at $i" }
                val k = string()
                ws()
                require(i < s.length && s[i] == ':') { "Expected : at $i" }
                i++
                ws()
                out[k] = value()
                ws()
                require(i < s.length) { "Unterminated object" }
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return out
                    else -> throw IllegalArgumentException("Expected , or } at ${i - 1}")
                }
            }
        }

        private fun string(): String {
            i++ //"
            val sb = StringBuilder()
            while (true) {
                require(i < s.length) { "Unterminated string" }
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(i < s.length) { "Unterminated escape" }
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(i + 4 <= s.length) { "Bad unicode escape" }
                                val code = s.substring(i, i + 4).toIntOrNull(16) ?: throw IllegalArgumentException("Bad unicode escape at $i")
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> throw IllegalArgumentException("Bad escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
    }
}
