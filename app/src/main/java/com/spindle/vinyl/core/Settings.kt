package com.spindle.vinyl.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class Rpm(val value: Float, val label: String) { R33(100f / 3f, "33⅓"), R45(45f, "45"), R78(78f, "78") }

/** Classic = black vinyl; Tinted = coloured vinyl from the album palette; Clear = smoky translucent */
enum class DiscStyle { Classic, Tinted, Clear }

enum class ThemeMode { System, Dark, Light }

/** What dragging the record round does: nothing (Off; taps still play and pause), scratch it (scrubbing through the song), or turn it to the next or previous song */
enum class RecordDrag { Nothing, Scratch, Skip }

/**
 *  The look of the app as a whole: backdrop, colours, glass tint and the turntable's plinth.
 *  Album follows the album art (and [ThemeMode]); the others are fixed, designed looks.
 */
enum class Skin { Album, Noir, Walnut, Ivory, Aurora, Neon }

/** How big the lyrics are in stage (full-screen) mode; bigger lyrics leave less room for the record. */
enum class StageLyrics { Normal, Large, Huge }

/**
 *  How many lines of lyrics stage mode shows: [All] is the scrolling lyrics view beside the record;
 *  [Auto] means all of them on a tablet or in landscape, one on a phone held upright.
 */
enum class StageLines { Auto, One, Three, Five, All }

/**
 *  How much the effects may cost. [Quality]: live blur on every glass surface. [Balanced]: live
 *  blur at a lower resolution on the big panels only, tinted small buttons, a slower drift.
 *  [Smooth]: tinted glass everywhere and the slowest drift. [Auto] picks [Smooth] below
 *  Android 13, where live blur takes a far slower path, and [Quality] otherwise. Below Android 13
 *  [Quality] and [Balanced] only blur glass that has the turntable behind it (see slowLiveBlur in
 *  Glass.kt): the rest shows the soft backdrop through its tint, which looks the same.
 */
enum class Effects { Auto, Quality, Balanced, Smooth }

/** The level that applies on this device: never [Effects.Auto] */
fun Effects.resolved(): Effects = when (this) {
    Effects.Auto -> if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) Effects.Smooth else Effects.Quality
    else -> this
}

/** The floating lyrics' text colour: a pale tint of the album, plain white, or the theme's accent */
enum class FloatingColor { Album, White, Accent }

/**
 *  How many lines the floating lyrics show: the one being sung alone, with the next, between the
 *  previous and the next, or between two before and two after. A translation, when there is one,
 *  comes on top of these, under the line being sung.
 */
enum class FloatingLines { One, Two, Three, Five }

/** The script Chinese translations are shown in: Simplified or Traditional */
enum class ChineseScript(val tag: String) { Hans("zh-Hans"), Hant("zh-Hant") }

/**
 *  A place lyrics are looked up. [key] is how it is stored (never change one); [official]: false
 *  for an unofficial API that may stop working any day. [plainOnly]: never has timing, so it is
 *  asked only when no other source on had synced lyrics. [translations]: often has a Chinese
 *  translation of the lines. New providers go at the end (the order here is also the default
 *  order): stored lists that don't name them get them appended, switched on.
 */
enum class LyricsSourceId(val key: String, val official: Boolean, val plainOnly: Boolean = false, val translations: Boolean = false) {
    Lrclib("lrclib", official = true),
    Netease("netease", official = false, translations = true),
    QQMusic("qqmusic", official = false, translations = true),
    Kugou("kugou", official = false, translations = true),
    LyricsOvh("lyricsovh", official = true, plainOnly = true),
}

/** One lyrics source in the user's order, and whether it is asked at all */
data class SourcePref(val id: LyricsSourceId, val enabled: Boolean)

/** The lyrics source list's storage and rules. Pure Kotlin, unit-tested in SettingsCodecTest. */
object LyricsSources {
    /** Every source, in the order they were added, all on */
    val DEFAULT: List<SourcePref> = LyricsSourceId.entries.map { SourcePref(it, true) }

    /** "lrclib:1,netease:0" */
    fun encode(list: List<SourcePref>): String = list.joinToString(",") { "${it.id.key}:${if (it.enabled) 1 else 0}" }

    /**
     *  The stored [value] as a usable list: unknown ids dropped, repeats dropped, missing sources
     *  appended (on), and never all off. With nothing stored, the list from before the order could
     *  be changed: LRCLIB, then NetEase as its old switch [legacyNetease] said (on by default).
     */
    fun decode(value: String?, legacyNetease: Boolean?): List<SourcePref> {
        if (value.isNullOrBlank()) {
            return normalize(listOf(SourcePref(LyricsSourceId.Lrclib, true), SourcePref(LyricsSourceId.Netease, legacyNetease ?: true)))
        }
        val parsed = value.split(',').mapNotNull { part ->
            val key = part.substringBefore(':').trim()
            val id = LyricsSourceId.entries.firstOrNull { it.key == key } ?: return@mapNotNull null
            SourcePref(id, part.substringAfter(':', "1").trim() != "0")
        }
        return normalize(parsed)
    }

    /** No repeats, every source present (missing ones appended, on), at least one on (the first, if none was). */
    fun normalize(list: List<SourcePref>): List<SourcePref> {
        val out = list.distinctBy { it.id }.toMutableList()
        for (id in LyricsSourceId.entries) if (out.none { it.id == id }) out += SourcePref(id, true)
        if (out.none { it.enabled }) out[0] = out[0].copy(enabled = true)
        return out
    }
}

/** Floating lyrics text sizes, in sp: from [FLOATING_TEXT_MIN] to [FLOATING_TEXT_MAX] in steps of [FLOATING_TEXT_STEP] */
const val FLOATING_TEXT_MIN = 14f
const val FLOATING_TEXT_MAX = 30f
const val FLOATING_TEXT_STEP = 2f

data class Settings(
    /** Keep a "now playing" vinyl card pinned in the notification shade */
    val pinNotification: Boolean = true,
    /** Spin the disc in the widget and notification while playing (system-animated, no wakeups) */
    val spinOnSurfaces: Boolean = true,
    val rpm: Rpm = Rpm.R33,
    val discStyle: DiscStyle = DiscStyle.Classic,
    /** Spin up / spin down like a real platter instead of starting and stopping instantly */
    val inertia: Boolean = true,
    val showTonearm: Boolean = true,
    /** Scratching also scrubs through the song, when the player can seek */
    val recordDrag: RecordDrag = RecordDrag.Scratch,
    val keepScreenOn: Boolean = false,
    /** OLED burn-in protection: pixel shift, idle button fade, idle dim (see [BurnIn]). Off by default: OLED can't be detected */
    val oledProtection: Boolean = false,
    /** 0..1, strength of the blurred album-colour backdrop */
    val ambientStrength: Float = 1f,
    val haptics: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.System,
    /** Packages the user hid (e.g. video apps); never chosen automatically */
    val ignoredPackages: Set<String> = emptySet(),
    val skin: Skin = Skin.Album,
    /** 0..1: how much of the record the album-art label covers; 0 = a classic small label, 1 = nearly the whole disc */
    val coverSize: Float = 0.55f,
    /** Look up synced lyrics online for the playing song */
    val lyricsEnabled: Boolean = true,
    /** Show a Chinese translation under each lyric (a song already in Chinese gets none) */
    val translateToChinese: Boolean = true,
    /** Simplified or Traditional characters for those translations */
    val chineseScript: ChineseScript = ChineseScript.Hans,
    /** Where lyrics are looked up, in the order they are asked; see [LyricsSources] */
    val lyricsSources: List<SourcePref> = LyricsSources.DEFAULT,
    val stageLyrics: StageLyrics = StageLyrics.Normal,
    val stageLines: StageLines = StageLines.Auto,
    val effects: Effects = Effects.Auto,
    /** Show the line being sung in a small window over other apps (needs "display over other apps") */
    val floatingLyrics: Boolean = false,
    /** The floating lyrics ignore touches: they can't be moved and taps reach the app beneath */
    val floatingLocked: Boolean = false,
    /** Size of the floating line being sung, in sp */
    val floatingTextSize: Float = 18f,
    val floatingColor: FloatingColor = FloatingColor.Album,
    /** 0..1: opacity of the glass behind the floating lyrics; 0 = text only */
    val floatingBackground: Float = 0.45f,
    /** Where the floating lyrics sit, as fractions (0..1) of the room left beside and above them */
    val floatingX: Float = 0.5f,
    val floatingY: Float = 0.12f,
    val floatingLines: FloatingLines = FloatingLines.Two,
    /** 0..1: the floating lyrics' width, from the narrowest they go (0) to the widest (1) */
    val floatingWidth: Float = 1f,
    /** The first-run guide was gone through to the end (it shows until then, even with access on) */
    val onboardingDone: Boolean = false,
    /** Playlists saved to start from Spindle, in the user's order (see [Playlists]) */
    val savedPlaylists: List<SavedPlaylist> = emptyList(),
) {
    /** Translations are shown under the lyrics */
    val lyricsTranslation: Boolean get() = translateToChinese

    /** The language tag lyrics are translated into, or null for none */
    val translationTarget: String? get() = if (translateToChinese) chineseScript.tag else null

    /** The sources that are on, in the order they are asked */
    val enabledLyricsSources: List<LyricsSourceId> get() = lyricsSources.filter { it.enabled }.map { it.id }
}

/**
 *  Measuring only: changes the settings the screen is drawn with while the process lives, without
 *  touching what the user saved. Nothing in a release build sets it (see the perf build type's
 *  DemoMode). Snapshot state, so the screen follows a change.
 */
object SettingsOverride {
    var transform: ((Settings) -> Settings)? by mutableStateOf(null)
}

/** A corrupt settings file is replaced by the defaults rather than failing every read. */
private val Context.dataStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 *  How [Settings] are stored: the one place that knows the keys. A new setting needs a key, a line
 *  in [write] and a line in [read]; SettingsCodecTest fails when one of them is missing.
 */
internal object SettingsCodec {
    private object K {
        val pin = booleanPreferencesKey("pin_notification")
        val spin = booleanPreferencesKey("spin_on_surfaces")
        val rpm = stringPreferencesKey("rpm")
        val disc = stringPreferencesKey("disc_style")
        val inertia = booleanPreferencesKey("inertia")
        val tonearm = booleanPreferencesKey("show_tonearm")
        val recordDrag = stringPreferencesKey("record_drag")
        val screenOn = booleanPreferencesKey("keep_screen_on")
        val oled = booleanPreferencesKey("oled_protection")
        val ambient = floatPreferencesKey("ambient_strength")
        val haptics = booleanPreferencesKey("haptics")
        val theme = stringPreferencesKey("theme_mode")
        val ignored = stringSetPreferencesKey("ignored_packages")
        val skin = stringPreferencesKey("skin")
        val coverSize = floatPreferencesKey("cover_size")
        val lyrics = booleanPreferencesKey("lyrics_enabled")
        val translateChinese = booleanPreferencesKey("translate_chinese")
        val chineseScript = stringPreferencesKey("chinese_script")
        val lyricsSources = stringPreferencesKey("lyrics_sources")
        //Older settings, read only to carry the user's choice over, then removed
        /** Before the language picker: show translations or not */
        val lyricsTranslation = booleanPreferencesKey("lyrics_translation")
        /** The language picker: "off", "system" or a BCP-47 tag */
        val translationLanguage = stringPreferencesKey("lyrics_translation_language")
        /** Before the source order: also ask NetEase after LRCLIB */
        val lyricsNetease = booleanPreferencesKey("lyrics_netease")
        val stageLyrics = stringPreferencesKey("stage_lyrics")
        val stageLines = stringPreferencesKey("stage_lines")
        val effects = stringPreferencesKey("effects")
        val floating = booleanPreferencesKey("floating_lyrics")
        val floatingLocked = booleanPreferencesKey("floating_locked")
        val floatingTextSize = floatPreferencesKey("floating_text_size")
        val floatingColor = stringPreferencesKey("floating_color")
        val floatingBackground = floatPreferencesKey("floating_background")
        val floatingX = floatPreferencesKey("floating_x")
        val floatingY = floatPreferencesKey("floating_y")
        val floatingLines = stringPreferencesKey("floating_lines")
        val floatingWidth = floatPreferencesKey("floating_width")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val savedPlaylists = stringPreferencesKey("saved_playlists")
    }

    fun write(prefs: MutablePreferences, s: Settings) {
        prefs[K.pin] = s.pinNotification
        prefs[K.spin] = s.spinOnSurfaces
        prefs[K.rpm] = s.rpm.name
        prefs[K.disc] = s.discStyle.name
        prefs[K.inertia] = s.inertia
        prefs[K.tonearm] = s.showTonearm
        prefs[K.recordDrag] = s.recordDrag.name
        prefs[K.screenOn] = s.keepScreenOn
        prefs[K.oled] = s.oledProtection
        prefs[K.ambient] = s.ambientStrength
        prefs[K.haptics] = s.haptics
        prefs[K.theme] = s.themeMode.name
        prefs[K.ignored] = s.ignoredPackages
        prefs[K.skin] = s.skin.name
        prefs[K.coverSize] = s.coverSize
        prefs[K.lyrics] = s.lyricsEnabled
        prefs[K.translateChinese] = s.translateToChinese
        prefs[K.chineseScript] = s.chineseScript.name
        prefs[K.lyricsSources] = LyricsSources.encode(s.lyricsSources)
        prefs.remove(K.lyricsTranslation)
        prefs.remove(K.translationLanguage)
        prefs.remove(K.lyricsNetease)
        prefs[K.stageLyrics] = s.stageLyrics.name
        prefs[K.stageLines] = s.stageLines.name
        prefs[K.effects] = s.effects.name
        prefs[K.floating] = s.floatingLyrics
        prefs[K.floatingLocked] = s.floatingLocked
        prefs[K.floatingTextSize] = s.floatingTextSize
        prefs[K.floatingColor] = s.floatingColor.name
        prefs[K.floatingBackground] = s.floatingBackground
        prefs[K.floatingX] = s.floatingX
        prefs[K.floatingY] = s.floatingY
        prefs[K.floatingLines] = s.floatingLines.name
        prefs[K.floatingWidth] = s.floatingWidth
        prefs[K.onboardingDone] = s.onboardingDone
        prefs[K.savedPlaylists] = Playlists.encode(Playlists.normalize(s.savedPlaylists))
    }

    fun read(prefs: Preferences): Settings = prefs.toSettings()

    /**
     *  The translation setting from before the Chinese switch, if one was saved: "off", "system", or
     *  a language tag (only the Chinese script of it still matters).
     */
    private fun Preferences.legacyTranslation(): String? =
        this[K.translationLanguage]?.takeIf { it.isNotBlank() } ?: if (this[K.lyricsTranslation] == false) "off" else null

    /** A language tag that means Traditional characters: zh-Hant, or Chinese for Taiwan, Hong Kong or Macau */
    private fun traditional(tag: String): Boolean {
        val parts = tag.lowercase().split('-', '_')
        return parts.firstOrNull() == "zh" && ("hant" in parts || "tw" in parts || "hk" in parts || "mo" in parts)
    }

    private fun Preferences.toSettings(): Settings {
        val d = Settings()
        val legacy = legacyTranslation()
        return Settings(
            pinNotification = this[K.pin] ?: d.pinNotification,
            spinOnSurfaces = this[K.spin] ?: d.spinOnSurfaces,
            rpm = this[K.rpm]?.let { n -> Rpm.entries.firstOrNull { it.name == n } } ?: d.rpm,
            discStyle = this[K.disc]?.let { n -> DiscStyle.entries.firstOrNull { it.name == n } } ?: d.discStyle,
            inertia = this[K.inertia] ?: d.inertia,
            showTonearm = this[K.tonearm] ?: d.showTonearm,
            recordDrag = this[K.recordDrag]?.let { n -> RecordDrag.entries.firstOrNull { it.name == n } } ?: d.recordDrag,
            keepScreenOn = this[K.screenOn] ?: d.keepScreenOn,
            oledProtection = this[K.oled] ?: d.oledProtection,
            ambientStrength = this[K.ambient] ?: d.ambientStrength,
            haptics = this[K.haptics] ?: d.haptics,
            themeMode = this[K.theme]?.let { n -> ThemeMode.entries.firstOrNull { it.name == n } } ?: d.themeMode,
            ignoredPackages = this[K.ignored] ?: d.ignoredPackages,
            skin = this[K.skin]?.let { n -> Skin.entries.firstOrNull { it.name == n } } ?: d.skin,
            coverSize = (this[K.coverSize] ?: d.coverSize).coerceIn(0f, 1f),
            lyricsEnabled = this[K.lyrics] ?: d.lyricsEnabled,
            translateToChinese = this[K.translateChinese] ?: legacy?.let { it != "off" } ?: d.translateToChinese,
            chineseScript = this[K.chineseScript]?.let { n -> ChineseScript.entries.firstOrNull { it.name == n } }
                ?: legacy?.let { if (traditional(it)) ChineseScript.Hant else ChineseScript.Hans } ?: d.chineseScript,
            lyricsSources = LyricsSources.decode(this[K.lyricsSources], this[K.lyricsNetease]),
            stageLyrics = this[K.stageLyrics]?.let { n -> StageLyrics.entries.firstOrNull { it.name == n } } ?: d.stageLyrics,
            stageLines = this[K.stageLines]?.let { n -> StageLines.entries.firstOrNull { it.name == n } } ?: d.stageLines,
            effects = this[K.effects]?.let { n -> Effects.entries.firstOrNull { it.name == n } } ?: d.effects,
            floatingLyrics = this[K.floating] ?: d.floatingLyrics,
            floatingLocked = this[K.floatingLocked] ?: d.floatingLocked,
            floatingTextSize = (this[K.floatingTextSize] ?: d.floatingTextSize).coerceIn(FLOATING_TEXT_MIN, FLOATING_TEXT_MAX),
            floatingColor = this[K.floatingColor]?.let { n -> FloatingColor.entries.firstOrNull { it.name == n } } ?: d.floatingColor,
            floatingBackground = (this[K.floatingBackground] ?: d.floatingBackground).coerceIn(0f, 1f),
            floatingX = (this[K.floatingX] ?: d.floatingX).coerceIn(0f, 1f),
            floatingY = (this[K.floatingY] ?: d.floatingY).coerceIn(0f, 1f),
            floatingLines = this[K.floatingLines]?.let { n -> FloatingLines.entries.firstOrNull { it.name == n } } ?: d.floatingLines,
            floatingWidth = (this[K.floatingWidth] ?: d.floatingWidth).coerceIn(0f, 1f),
            onboardingDone = this[K.onboardingDone] ?: d.onboardingDone,
            savedPlaylists = Playlists.decode(this[K.savedPlaylists]),
        )
    }
}

class SettingsRepository private constructor(private val context: Context) {
    /** The current settings; the defaults if the file can't be read (I/O error). */
    val settings: Flow<Settings> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { SettingsCodec.read(it) }
        .distinctUntilChanged()

    suspend fun update(transform: (Settings) -> Settings) {
        context.dataStore.edit { prefs -> SettingsCodec.write(prefs, transform(SettingsCodec.read(prefs))) }
    }

    companion object {
        @Volatile
        private var instance: SettingsRepository? = null

        fun get(context: Context): SettingsRepository =
            instance ?: synchronized(this) {
                instance ?: SettingsRepository(context.applicationContext).also { instance = it }
            }
    }
}
