package com.spindle.vinyl.ui.settings

import androidx.annotation.StringRes
import com.spindle.vinyl.R
import java.util.Locale

/** The pages Settings is split into, in the order the home page lists them. */
internal enum class SettingsCategory(@StringRes val title: Int) {
    Look(R.string.ui_cat_look),
    Turntable(R.string.ui_cat_turntable),
    Lyrics(R.string.ui_cat_lyrics),
    Floating(R.string.ui_cat_floating),
    Surfaces(R.string.ui_cat_surfaces),
    Players(R.string.ui_cat_players),
    System(R.string.ui_cat_system),
    About(R.string.ui_cat_about),
}

/**
 *  Every option in Settings, for search: where it lives, its title (and description, if any) in
 *  the app's language, and [keywords] in both English and Chinese, so either finds it whatever
 *  the app's language. A row marks itself with Modifier.settingAnchor(item) so a search result can
 *  scroll to it and light it up. [shownWith]: the row that is there when this one is hidden (the
 *  floating lyrics' options only show once they are on), scrolled to instead.
 */
internal enum class SettingItem(
    val category: SettingsCategory,
    @StringRes val title: Int,
    @StringRes val desc: Int?,
    val keywords: String,
) {
    Theme(SettingsCategory.Look, R.string.ui_theme_title, null, "theme skin look colour color album noir walnut ivory aurora neon 主题 皮肤 外观 颜色 专辑 暗夜 胡桃木 象牙 极光 霓虹"),
    ThemeMode(SettingsCategory.Look, R.string.ui_theme_mode_title, R.string.ui_theme_mode_desc, "dark light mode night system 深色 浅色 暗色 亮色 夜间 模式 跟随系统"),
    Ambient(SettingsCategory.Look, R.string.ui_ambient_title, R.string.ui_ambient_desc, "ambient glow backdrop background blur 氛围 光晕 背景 模糊"),
    Effects(SettingsCategory.Look, R.string.ui_effects_title, R.string.ui_effects_desc, "effects performance blur quality balanced smooth battery lag fps 效果 性能 模糊 质量 平衡 流畅 卡顿 省电"),

    Speed(SettingsCategory.Turntable, R.string.ui_rpm_title, R.string.ui_rpm_desc, "speed rpm 33 45 78 转速 速度"),
    Record(SettingsCategory.Turntable, R.string.ui_disc_title, null, "record disc vinyl classic coloured colored clear black 唱片 黑胶 经典 彩色 透明"),
    CoverSize(SettingsCategory.Turntable, R.string.ui_cover_title, R.string.ui_cover_desc, "cover size label album art 封面 大小 标签"),
    Inertia(SettingsCategory.Turntable, R.string.ui_inertia_title, R.string.ui_inertia_desc, "inertia spin up wind down platter 惯性 转盘"),
    Tonearm(SettingsCategory.Turntable, R.string.ui_tonearm_title, R.string.ui_tonearm_desc, "tonearm arm needle stylus 唱臂 唱针"),
    RecordDrag(SettingsCategory.Turntable, R.string.ui_record_drag_title, null, "drag swipe turn spin record scratch seek scrub skip next previous slide swipe swap off gesture 拖动 滑动 转动 唱片 搓碟 进度 快进 后退 切歌 换唱片 左滑 右滑 下一首 上一首 关闭 手势"),

    ShowLyrics(SettingsCategory.Lyrics, R.string.ui_lyrics_title, R.string.ui_lyrics_desc, "lyrics show synced 歌词 显示 同步"),
    Sources(SettingsCategory.Lyrics, R.string.ui_lyrics_sources_title, R.string.ui_lyrics_sources_desc, "sources source provider order priority lrclib netease cloud music 163 qq music tencent kugou lyrics.ovh lyricsovh ovh plain english 来源 歌词源 顺序 优先 网易云 网易 QQ音乐 腾讯 酷狗 纯文本 英文"),
    Translate(SettingsCategory.Lyrics, R.string.ui_translate_title, R.string.ui_translate_desc, "translate translation chinese language google 翻译 中文 语言 译文"),
    Script(SettingsCategory.Lyrics, R.string.ui_script_title, null, "simplified traditional chinese script characters 简体 繁体 繁體 简繁 字体"),
    StageSize(SettingsCategory.Lyrics, R.string.ui_stage_lyrics_title, R.string.ui_stage_lyrics_desc, "stage full screen fullscreen lyrics size big large font 全屏 舞台 歌词 大小 字号"),
    StageLines(SettingsCategory.Lyrics, R.string.ui_stage_lines_title, R.string.ui_stage_lines_desc, "stage full screen fullscreen lines 全屏 舞台 行数"),

    FloatingLyrics(SettingsCategory.Floating, R.string.ui_float_title, R.string.ui_float_desc, "floating lyrics overlay window desktop over apps 悬浮 歌词 桌面歌词 浮窗 悬浮窗"),
    FloatingLock(SettingsCategory.Floating, R.string.ui_float_lock_title, R.string.ui_float_lock_desc, "lock floating click through 锁定 悬浮 穿透"),
    FloatingLines(SettingsCategory.Floating, R.string.ui_float_lines_title, R.string.ui_float_lines_desc, "floating lines rows 悬浮 行数"),
    FloatingSize(SettingsCategory.Floating, R.string.ui_float_size_title, null, "floating text size font 悬浮 文字 大小 字号"),
    FloatingWidth(SettingsCategory.Floating, R.string.ui_float_width_title, R.string.ui_float_width_desc, "floating width wide narrow 悬浮 宽度"),
    FloatingColor(SettingsCategory.Floating, R.string.ui_float_color_title, null, "floating text colour color white accent 悬浮 文字 颜色 白色"),
    FloatingBackground(SettingsCategory.Floating, R.string.ui_float_background_title, R.string.ui_float_background_desc, "floating background glass opacity transparent 悬浮 背景 玻璃 透明度"),

    PinCard(SettingsCategory.Surfaces, R.string.ui_pin_title, R.string.ui_pin_desc, "notification card pinned shade media 通知 卡片 通知栏 固定"),
    SpinSurfaces(SettingsCategory.Surfaces, R.string.ui_spin_surfaces_title, R.string.ui_spin_surfaces_desc, "spin widget notification rotate 旋转 小组件 通知 转动"),
    Widget(SettingsCategory.Surfaces, R.string.ui_widget_title, R.string.ui_widget_desc, "widget home screen launcher add 小组件 小部件 桌面 添加 插件"),

    HiddenApps(SettingsCategory.Players, R.string.ui_cat_players, R.string.ui_hidden_desc, "players apps hide hidden video ignore 播放器 应用 隐藏 视频 忽略"),

    Access(SettingsCategory.System, R.string.ui_access_title, null, "notification access permission listener reconnect connect 通知使用权 权限 读取通知 重新连接 连接"),
    Background(SettingsCategory.System, R.string.ui_section_background, R.string.ui_page_background_body, "background autostart auto-launch auto start battery optimisation optimization killed stops restricted 后台 自启动 自动启动 关联启动 电池 优化 省电 被杀 停止 限制"),
    KeepScreenOn(SettingsCategory.System, R.string.ui_screen_on_title, R.string.ui_screen_on_desc, "keep screen on awake sleep 屏幕 常亮 休眠"),
    Oled(SettingsCategory.System, R.string.ui_oled_title, R.string.ui_oled_desc, "oled burn-in burn in dim pixel shift screen 烧屏 防烧屏 调暗 像素 屏幕"),
    Haptics(SettingsCategory.System, R.string.ui_haptics_title, null, "haptic haptics vibration vibrate feedback 振动 震动 触感 反馈"),

    About(SettingsCategory.About, R.string.ui_cat_about, null, "about version privacy spindle 关于 版本 隐私"),
    ;

    val shownWith: SettingItem?
        get() = when (this) {
            ThemeMode -> Theme
            Script -> Translate
            FloatingLock, FloatingLines, FloatingSize, FloatingWidth, FloatingColor, FloatingBackground -> FloatingLyrics
            else -> null
        }
}

/** Matching typed text against [SettingItem]s. Pure Kotlin, unit-tested. */
internal object SettingsSearch {
    /** One option as search sees it: its words in the app's language, then its keywords */
    data class Entry(val item: SettingItem, val title: String, val desc: String)

    /**
     *  The entries matching [query], best first: every word typed must appear somewhere (case
     *  and accents ignored); a match in the title ranks above one in the keywords or description.
     *  A blank query matches nothing.
     */
    fun search(query: String, entries: List<Entry>): List<SettingItem> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return entries.mapNotNull { e ->
            val title = normalize(e.title)
            val rest = normalize(e.desc + " " + e.item.keywords)
            var score = 0
            for (w in words) {
                score += when {
                    title.startsWith(w) -> 3
                    w in title -> 2
                    w in rest -> 1
                    else -> return@mapNotNull null
                }
            }
            e to score
        }
            //Stable: within a score, the order the settings show them in
            .sortedByDescending { it.second }
            .map { it.first.item }
    }

    /** Lower case, no accents, "burn-in" as "burn in", runs of spaces as one */
    fun normalize(s: String): String {
        val decomposed = java.text.Normalizer.normalize(s.lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
        return decomposed.replace(MARKS, "").replace(SEPARATORS, " ").trim()
    }

    private val MARKS = Regex("\\p{Mn}+")
    private val SEPARATORS = Regex("[\\s\\-_/·,，、]+")
}
