package com.spindle.vinyl.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings search finds an option by its keywords in either language, whatever the app's language. */
class SettingsSearchTest {
    /** Titles as the app shows them in English, for the few that matter here; keywords for the rest */
    private val titles = mapOf(
        SettingItem.FloatingLines to "Lines",
        SettingItem.StageLines to "Stage lyrics lines",
        SettingItem.Haptics to "Haptic feedback",
    )
    private val entries = SettingItem.entries.map { SettingsSearch.Entry(it, titles[it].orEmpty(), "") }

    private fun search(q: String) = SettingsSearch.search(q, entries)

    @Test
    fun keywordsInBothLanguages() {
        assertEquals(SettingItem.Oled, search("烧屏").first())
        assertEquals(SettingItem.Oled, search("burn-in").first())
        assertEquals(SettingItem.Oled, search("OLED 烧屏").first())
        assertEquals(SettingItem.Oled, search("  oled  ").first())
        assertTrue(SettingItem.Sources in search("网易"))
        assertTrue(SettingItem.Sources in search("NetEase"))
        assertEquals(SettingItem.Translate, search("翻译").first())
        assertEquals(SettingItem.Script, search("繁体").first())
        assertEquals(SettingItem.FloatingLyrics, search("悬浮窗").first())
    }

    @Test
    fun everyWordMustMatch() {
        assertEquals(emptyList<SettingItem>(), search("oled netease"))
        assertEquals(emptyList<SettingItem>(), search(""))
        assertEquals(emptyList<SettingItem>(), search("   "))
    }

    @Test
    fun titlesRankFirst() {
        assertEquals(listOf(SettingItem.FloatingLines, SettingItem.StageLines), search("lines"))
        assertEquals(SettingItem.Haptics, search("feedback").first())
    }

    @Test
    fun everyOptionHasEnglishAndChineseKeywords() {
        for (item in SettingItem.entries) {
            assertTrue("$item has English keywords", item.keywords.any { it in 'a'..'z' })
            assertTrue("$item has Chinese keywords", item.keywords.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN })
        }
    }
}
