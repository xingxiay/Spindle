package com.spindle.vinyl.core

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.spindle.vinyl.core.LyricsSourceId.LyricsOvh
import com.spindle.vinyl.core.LyricsSourceId.Kugou
import com.spindle.vinyl.core.LyricsSourceId.Lrclib
import com.spindle.vinyl.core.LyricsSourceId.Netease
import com.spindle.vinyl.core.LyricsSourceId.QQMusic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 *  Every field of [Settings] must survive being saved and loaded. A setting added without its
 *  line in [SettingsCodec.write] or [SettingsCodec.read] silently resets itself; this fails instead.
 */
class SettingsCodecTest {
    private val defaults = Settings()

    /** The values of [s] in constructor order (component1()..componentN()). */
    private fun values(s: Settings): List<Any?> =
        generateSequence(1) { it + 1 }
            .map { n -> Settings::class.java.methods.firstOrNull { it.name == "component$n" } }
            .takeWhile { it != null }
            .map { it!!.invoke(s) }
            .toList()

    private fun build(values: List<Any?>): Settings {
        val ctor = Settings::class.java.constructors.single { it.parameterCount == values.size }
        return ctor.newInstance(*values.toTypedArray()) as Settings
    }

    /** A valid value that differs from [v]: one the loader won't clamp or reject. */
    private fun other(v: Any?): Any = when (v) {
        is Boolean -> !v
        //Inside both 0..1 and the floating text size's range, whichever this field is
        is Float -> if (v > 1f) (if (v == 22f) 24f else 22f) else (if (v == 0.25f) 0.75f else 0.25f)
        is Enum<*> -> v.javaClass.enumConstants!!.first { it != v }
        is String -> if (v == "ja") "ko" else "ja"
        is Set<*> -> setOf("com.example.player")
        //The saved playlists (empty by default): a couple, one renamed
        is List<*> if (v.isEmpty() || v.first() is SavedPlaylist) ->
            listOf(SavedPlaylist("PLabc_123-x", "Road trip | 自驾", "https://i.ytimg.com/vi/x/hq.jpg"), SavedPlaylist(Playlists.LIKED, "Mine", renamed = true))
        //The lyrics sources: another order, one switched off
        is List<*> -> LyricsSources.normalize(listOf(SourcePref(Netease, true), SourcePref(Lrclib, false))).let { if (it == v) LyricsSources.DEFAULT else it }
        else -> error("SettingsCodecTest doesn't know how to vary a ${v?.javaClass}: teach it")
    }

    private fun roundTrip(s: Settings): Settings {
        val prefs = mutablePreferencesOf()
        SettingsCodec.write(prefs, s)
        return SettingsCodec.read(prefs)
    }

    @Test
    fun emptyPreferencesAreTheDefaults() {
        assertEquals(defaults, SettingsCodec.read(mutablePreferencesOf()))
    }

    @Test
    fun defaultsSurvive() {
        assertEquals(defaults, roundTrip(defaults))
    }

    @Test
    fun everyFieldSurvivesOnItsOwn() {
        val base = values(defaults)
        assertEquals("component methods found for every constructor parameter", Settings::class.java.declaredFields.count { !it.isSynthetic && !java.lang.reflect.Modifier.isStatic(it.modifiers) }, base.size)
        for (i in base.indices) {
            val changed = build(base.toMutableList().also { it[i] = other(it[i]) })
            assertNotEquals("field #${i + 1} was varied", defaults, changed)
            assertEquals("field #${i + 1} (${values(changed)[i]}) is saved and loaded", changed, roundTrip(changed))
        }
    }

    @Test
    fun allFieldsSurviveTogether() {
        val changed = build(values(defaults).map(::other))
        assertEquals(changed, roundTrip(changed))
    }

    // ---- Lyrics sources ----

    private fun sources(stored: String?, legacyNetease: Boolean? = null): List<SourcePref> {
        val prefs = mutablePreferencesOf()
        if (stored != null) prefs[stringPreferencesKey("lyrics_sources")] = stored
        if (legacyNetease != null) prefs[booleanPreferencesKey("lyrics_netease")] = legacyNetease
        return SettingsCodec.read(prefs).lyricsSources
    }

    /** The sources added after LRCLIB and NetEase, appended (on, in this order) to any list that lacks them */
    private val added = listOf(SourcePref(QQMusic, true), SourcePref(Kugou, true), SourcePref(LyricsOvh, true))

    @Test
    fun theDefaultOrder() {
        assertEquals(listOf(Lrclib, Netease, QQMusic, Kugou, LyricsOvh), LyricsSources.DEFAULT.map { it.id })
        assertTrue(LyricsSources.DEFAULT.all { it.enabled })
        assertEquals(listOf(LyricsOvh), LyricsSourceId.entries.filter { it.plainOnly })
        assertEquals(listOf(Netease, QQMusic, Kugou), LyricsSourceId.entries.filter { it.translations })
        assertEquals(LyricsSources.DEFAULT, sources(LyricsSources.encode(LyricsSources.DEFAULT)))
    }

    @Test
    fun sourcesAreStoredAsOneString() {
        assertEquals("lrclib:1,netease:0", LyricsSources.encode(listOf(SourcePref(Lrclib, true), SourcePref(Netease, false))))
        assertEquals(listOf(SourcePref(Netease, true), SourcePref(Lrclib, false)) + added, sources("netease:1,lrclib:0"))
        val custom = listOf(SourcePref(LyricsOvh, false), SourcePref(Kugou, true), SourcePref(Lrclib, false), SourcePref(QQMusic, true), SourcePref(Netease, true))
        assertEquals("lyricsovh:0,kugou:1,lrclib:0,qqmusic:1,netease:1", LyricsSources.encode(custom))
        assertEquals(custom, sources(LyricsSources.encode(custom)))
    }

    @Test
    fun sourcesMigrateFromTheNeteaseSwitch() {
        assertEquals(listOf(SourcePref(Lrclib, true), SourcePref(Netease, true)) + added, sources(null))
        assertEquals(listOf(SourcePref(Lrclib, true), SourcePref(Netease, true)) + added, sources(null, legacyNetease = true))
        assertEquals(listOf(SourcePref(Lrclib, true), SourcePref(Netease, false)) + added, sources(null, legacyNetease = false))
        //Once a list is stored, the old switch no longer counts
        assertEquals(listOf(SourcePref(Netease, true), SourcePref(Lrclib, true)) + added, sources("netease:1,lrclib:1", legacyNetease = false))
    }

    @Test
    fun unknownSourcesAreDroppedAndMissingOnesAppended() {
        //A provider from a newer version, then one this version has that the stored list lacks
        assertEquals(listOf(SourcePref(Netease, false), SourcePref(Lrclib, true)) + added, sources("musixmatch:1,netease:0"))
        //Repeats and junk
        assertEquals(listOf(SourcePref(Netease, true), SourcePref(Lrclib, true)) + added, sources("netease:1,,netease:0, lrclib:1"))
        assertEquals(LyricsSources.DEFAULT, sources("nonsense"))
        //A list from before Kugou and lyrics.ovh: they come after it, in the default order; its own order and switches stay
        assertEquals(
            listOf(SourcePref(QQMusic, false), SourcePref(Netease, true), SourcePref(Lrclib, true), SourcePref(Kugou, true), SourcePref(LyricsOvh, true)),
            sources("qqmusic:0,netease:1,lrclib:1"),
        )
    }

    @Test
    fun aListNamingGeniusDropsItAndGainsLyricsOvh() {
        //Saved by a build that had Genius (since removed): the rest keep their order and switches
        assertEquals(
            listOf(SourcePref(Kugou, true), SourcePref(Lrclib, false), SourcePref(QQMusic, true), SourcePref(Netease, true), SourcePref(LyricsOvh, true)),
            sources("genius:1,kugou:1,lrclib:0,qqmusic:1,netease:1"),
        )
        //Genius the only one on: lyrics.ovh, appended on, takes its place
        assertEquals(
            listOf(SourcePref(Lrclib, false), SourcePref(Netease, false), SourcePref(QQMusic, false), SourcePref(Kugou, false), SourcePref(LyricsOvh, true)),
            sources("lrclib:0,netease:0,qqmusic:0,kugou:0,genius:1"),
        )
        assertEquals(listOf(Lrclib, Netease, QQMusic, Kugou, LyricsOvh), LyricsSourceId.entries)
    }

    @Test
    fun oneSourceStaysOn() {
        val allOff = LyricsSources.encode((listOf(SourcePref(Netease, false), SourcePref(Lrclib, false)) + added).map { it.copy(enabled = false) })
        assertEquals(listOf(SourcePref(Netease, true), SourcePref(Lrclib, false)) + added.map { it.copy(enabled = false) }, sources(allOff))
        val s = Settings(lyricsSources = listOf(SourcePref(Netease, true), SourcePref(Lrclib, false)))
        assertEquals(listOf(Netease), s.enabledLyricsSources)
    }

    // ---- Chinese translation ----

    private fun translation(language: String? = null, oldSwitch: Boolean? = null): Pair<Boolean, ChineseScript> {
        val prefs = mutablePreferencesOf()
        if (language != null) prefs[stringPreferencesKey("lyrics_translation_language")] = language
        if (oldSwitch != null) prefs[booleanPreferencesKey("lyrics_translation")] = oldSwitch
        val s = SettingsCodec.read(prefs)
        return s.translateToChinese to s.chineseScript
    }

    @Test
    fun translationMigratesFromTheLanguagePicker() {
        assertEquals(true to ChineseScript.Hans, translation())
        assertEquals(false to ChineseScript.Hans, translation("off"))
        assertEquals(true to ChineseScript.Hans, translation("system"))
        assertEquals(true to ChineseScript.Hans, translation("zh-Hans"))
        assertEquals(true to ChineseScript.Hant, translation("zh-Hant"))
        assertEquals(true to ChineseScript.Hant, translation("zh-TW"))
        assertEquals(true to ChineseScript.Hant, translation("zh-HK"))
        assertEquals(true to ChineseScript.Hant, translation("zh-MO"))
        assertEquals(true to ChineseScript.Hans, translation("ja"))
        assertEquals(true to ChineseScript.Hans, translation("de"))
        //Older still: the plain on/off switch
        assertEquals(false to ChineseScript.Hans, translation(oldSwitch = false))
        assertEquals(true to ChineseScript.Hans, translation(oldSwitch = true))
    }

    @Test
    fun oldKeysAreRemovedOnSave() {
        val prefs = mutablePreferencesOf()
        prefs[stringPreferencesKey("lyrics_translation_language")] = "zh-Hant"
        prefs[booleanPreferencesKey("lyrics_netease")] = false
        SettingsCodec.write(prefs, SettingsCodec.read(prefs))
        assertNull(prefs[stringPreferencesKey("lyrics_translation_language")])
        assertNull(prefs[booleanPreferencesKey("lyrics_netease")])
        val s = SettingsCodec.read(prefs)
        assertEquals(ChineseScript.Hant, s.chineseScript)
        //NetEase stays off; the sources added since are on
        assertEquals(listOf(Lrclib, QQMusic, Kugou, LyricsOvh), s.enabledLyricsSources)
    }

    @Test
    fun translationTarget() {
        assertEquals("zh-Hans", Settings().translationTarget)
        assertEquals("zh-Hant", Settings(chineseScript = ChineseScript.Hant).translationTarget)
        assertNull(Settings(translateToChinese = false).translationTarget)
        assertFalse(Settings(translateToChinese = false).lyricsTranslation)
        assertTrue(Settings().lyricsTranslation)
    }
}
