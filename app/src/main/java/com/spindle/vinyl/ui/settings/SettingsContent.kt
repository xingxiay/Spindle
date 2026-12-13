package com.spindle.vinyl.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spindle.vinyl.R
import com.spindle.vinyl.core.ChineseScript
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.ui.onboarding.BackgroundSteps
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.RecordDrag
import com.spindle.vinyl.core.Rpm
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.core.StageLines
import com.spindle.vinyl.core.StageLyrics
import com.spindle.vinyl.core.ThemeMode
import com.spindle.vinyl.core.resolved
import com.spindle.vinyl.ui.SpindleViewModel
import com.spindle.vinyl.ui.color
import com.spindle.vinyl.ui.message
import com.spindle.vinyl.ui.player.label
import com.spindle.vinyl.ui.theme.DefaultPalette
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.LocalSystemDark
import com.spindle.vinyl.ui.theme.blurb
import com.spindle.vinyl.ui.theme.toColors
import com.spindle.vinyl.ui.turntable.Disc
import com.spindle.vinyl.ui.util.Haptics

/** What every settings page is drawn from */
internal class SettingsDeps(
    val vm: SpindleViewModel,
    val s: Settings,
    val state: PlayerState,
    val notificationsAllowed: Boolean,
    val onRequestNotifications: () -> Unit,
    val haptics: Haptics,
    val onAddWidget: () -> Unit,
)

/** The rows of one category's page */
@Composable
internal fun ColumnScope.SettingsCategoryContent(category: SettingsCategory, d: SettingsDeps) {
    when (category) {
        SettingsCategory.Look -> LookPage(d)
        SettingsCategory.Turntable -> TurntablePage(d)
        SettingsCategory.Lyrics -> LyricsPage(d)
        SettingsCategory.Floating -> FloatingLyricsCard(d.vm, d.s, d.state.nowPlaying?.palette, d.haptics)
        SettingsCategory.Surfaces -> SurfacesPage(d)
        SettingsCategory.Players -> PlayersPage(d)
        SettingsCategory.System -> SystemPage(d)
        SettingsCategory.About -> AboutPage()
    }
}

/** The record the skin and cover-size previews show: the playing album's, turning with the real one */
@Composable
private fun rememberPreviewRecord(d: SettingsDeps): PreviewRecord {
    val np = d.state.nowPlaying
    val s = d.s
    val artImage = remember(np?.artKey, np?.art) { np?.art?.asImageBitmap() }
    val palette = remember(np?.palette) { (np?.palette ?: DefaultPalette).toColors() }
    val spin = d.vm.spin
    return remember(np?.art, np?.artKey, artImage, palette, s.discStyle, s.coverSize) {
        PreviewRecord(np?.art, artImage, np?.artKey, palette, s.discStyle, Disc.label(s.coverSize)) { spin.angle }
    }
}

@Composable
private fun LookPage(d: SettingsDeps) {
    val (vm, s) = d.vm to d.s
    val haptics = d.haptics
    val record = rememberPreviewRecord(d)
    val albumDark = when (s.themeMode) {
        ThemeMode.System -> LocalSystemDark.current
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }
    Card {
        Anchored(SettingItem.Theme) {
            RowLabel(Icons.Rounded.Palette, stringResource(R.string.ui_theme_title), stringResource(s.skin.blurb))
            SkinPicker(s.skin, record, albumDark, haptics) { skin -> vm.update { it.copy(skin = skin) } }
        }
        AnimatedVisibility(s.skin == Skin.Album) {
            Column {
                Divider()
                Anchored(SettingItem.ThemeMode) {
                    RowLabel(Icons.Rounded.BrightnessMedium, stringResource(R.string.ui_theme_mode_title), stringResource(R.string.ui_theme_mode_desc))
                    Segmented(
                        options = listOf(stringResource(R.string.ui_theme_system), stringResource(R.string.ui_theme_dark), stringResource(R.string.ui_theme_light)),
                        selected = ThemeMode.entries.indexOf(s.themeMode),
                        haptics = haptics,
                        modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
                    ) { i -> vm.update { it.copy(themeMode = ThemeMode.entries[i]) } }
                }
            }
        }
        Divider()
        Anchored(SettingItem.Ambient) {
            RowLabel(Icons.Rounded.Lightbulb, stringResource(R.string.ui_ambient_title), stringResource(R.string.ui_ambient_desc))
            var ambientDraft by remember(s.ambientStrength) { mutableFloatStateOf(s.ambientStrength) }
            val pct = (ambientDraft * 100).toInt()
            val ambientLabel = stringResource(R.string.ui_ambient_title)
            Slider(
                value = ambientDraft,
                onValueChange = { ambientDraft = it },
                onValueChangeFinished = { vm.update { it.copy(ambientStrength = ambientDraft) } },
                colors = sliderColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = ambientLabel
                        stateDescription = "$pct%"
                    },
            )
        }
        Divider()
        Anchored(SettingItem.Effects) {
            //With Auto, say which level this device got
            val autoNote = if (s.effects == Effects.Auto) {
                "\n" + stringResource(if (s.effects.resolved() == Effects.Smooth) R.string.ui_effects_auto_smooth else R.string.ui_effects_auto_quality)
            } else ""
            RowLabel(
                Icons.Rounded.Bolt,
                stringResource(R.string.ui_effects_title),
                stringResource(R.string.ui_effects_desc) + autoNote,
            )
            Segmented(
                options = Effects.entries.map { stringResource(it.label) },
                selected = Effects.entries.indexOf(s.effects),
                haptics = haptics,
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
            ) { i -> vm.update { it.copy(effects = Effects.entries[i]) } }
        }
    }
}

/** The effects levels' names */
internal val Effects.label: Int
    get() = when (this) {
        Effects.Auto -> R.string.ui_effects_auto
        Effects.Quality -> R.string.ui_effects_quality
        Effects.Balanced -> R.string.ui_effects_balanced
        Effects.Smooth -> R.string.ui_effects_smooth
    }

@Composable
private fun TurntablePage(d: SettingsDeps) {
    val (vm, s) = d.vm to d.s
    val haptics = d.haptics
    val record = rememberPreviewRecord(d)
    Card {
        Anchored(SettingItem.Speed) {
            RowLabel(Icons.Rounded.Speed, stringResource(R.string.ui_rpm_title), stringResource(R.string.ui_rpm_desc))
            Segmented(
                options = Rpm.entries.map { it.label },
                selected = Rpm.entries.indexOf(s.rpm),
                haptics = haptics,
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
            ) { i -> vm.update { it.copy(rpm = Rpm.entries[i]) } }
        }
        Divider()
        Anchored(SettingItem.Record) {
            RowLabel(Icons.Rounded.Album, stringResource(R.string.ui_disc_title), null)
            DiscStylePicker(s.discStyle, haptics) { style -> vm.update { it.copy(discStyle = style) } }
        }
        Divider()
        Anchored(SettingItem.CoverSize) {
            CoverSizeRow(s, record, haptics) { size -> vm.update { it.copy(coverSize = size) } }
        }
        Divider()
        SwitchRow(
            Icons.Rounded.Gesture, stringResource(R.string.ui_inertia_title), stringResource(R.string.ui_inertia_desc), s.inertia, haptics,
            modifier = Modifier.settingAnchor(SettingItem.Inertia),
        ) { on -> vm.update { it.copy(inertia = on) } }
        Divider()
        SwitchRow(
            Icons.Rounded.Straighten, stringResource(R.string.ui_tonearm_title), stringResource(R.string.ui_tonearm_desc), s.showTonearm, haptics,
            modifier = Modifier.settingAnchor(SettingItem.Tonearm),
        ) { on -> vm.update { it.copy(showTonearm = on) } }
        Divider()
        Anchored(SettingItem.RecordDrag) {
            RowLabel(
                Icons.Rounded.TouchApp,
                stringResource(R.string.ui_record_drag_title),
                stringResource(
                    when (s.recordDrag) {
                        RecordDrag.Nothing -> R.string.ui_record_drag_nothing_desc
                        RecordDrag.Scratch -> R.string.ui_record_drag_scratch_desc
                        RecordDrag.Skip -> R.string.ui_record_drag_skip_desc
                    }
                ),
            )
            Segmented(
                options = listOf(
                    stringResource(R.string.ui_record_drag_nothing),
                    stringResource(R.string.ui_record_drag_scratch),
                    stringResource(R.string.ui_record_drag_skip),
                ),
                selected = RecordDrag.entries.indexOf(s.recordDrag),
                haptics = haptics,
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
            ) { i -> vm.update { it.copy(recordDrag = RecordDrag.entries[i]) } }
        }
    }
}

@Composable
private fun LyricsPage(d: SettingsDeps) {
    val (vm, s) = d.vm to d.s
    val haptics = d.haptics
    val ambient = LocalAmbient.current
    Card {
        SwitchRow(
            Icons.Rounded.Lyrics, stringResource(R.string.ui_lyrics_title), stringResource(R.string.ui_lyrics_desc), s.lyricsEnabled, haptics,
            modifier = Modifier.settingAnchor(SettingItem.ShowLyrics),
        ) { on -> vm.update { it.copy(lyricsEnabled = on) } }
    }

    Section(stringResource(R.string.ui_lyrics_sources_title))
    Card {
        Anchored(SettingItem.Sources) {
            Text(stringResource(R.string.ui_lyrics_sources_desc), style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant)
            LyricsSourcesList(s.lyricsSources, enabled = s.lyricsEnabled, haptics = haptics) { list ->
                vm.update { it.copy(lyricsSources = list) }
            }
        }
        Row(Modifier.padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Lock, null, tint = ambient.contentVariant, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.ui_lyrics_privacy), style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant)
        }
    }

    Section(stringResource(R.string.ui_section_translation))
    Card {
        SwitchRow(
            Icons.Rounded.Translate, stringResource(R.string.ui_translate_title), stringResource(R.string.ui_translate_desc),
            s.translateToChinese, haptics, enabled = s.lyricsEnabled,
            modifier = Modifier.settingAnchor(SettingItem.Translate),
        ) { on -> vm.update { it.copy(translateToChinese = on) } }
        AnimatedVisibility(s.translateToChinese) {
            Anchored(SettingItem.Script) {
                Segmented(
                    options = listOf(stringResource(R.string.ui_script_hans), stringResource(R.string.ui_script_hant)),
                    selected = ChineseScript.entries.indexOf(s.chineseScript),
                    haptics = haptics,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                ) { i -> vm.update { it.copy(chineseScript = ChineseScript.entries[i]) } }
                Text(
                    stringResource(R.string.ui_translate_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = ambient.contentVariant,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
                )
            }
        }
    }

    Section(stringResource(R.string.ui_section_stage))
    Card {
        Anchored(SettingItem.StageSize) {
            RowLabel(Icons.Rounded.FormatSize, stringResource(R.string.ui_stage_lyrics_title), stringResource(R.string.ui_stage_lyrics_desc))
            Segmented(
                options = StageLyrics.entries.map { stringResource(it.label) },
                selected = StageLyrics.entries.indexOf(s.stageLyrics),
                haptics = haptics,
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
            ) { i -> vm.update { it.copy(stageLyrics = StageLyrics.entries[i]) } }
        }
        Divider()
        Anchored(SettingItem.StageLines) {
            RowLabel(Icons.Rounded.ViewAgenda, stringResource(R.string.ui_stage_lines_title), stringResource(R.string.ui_stage_lines_desc))
            Segmented(
                options = StageLines.entries.map { stringResource(it.label) },
                selected = StageLines.entries.indexOf(s.stageLines),
                haptics = haptics,
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
            ) { i -> vm.update { it.copy(stageLines = StageLines.entries[i]) } }
        }
    }
}

@Composable
private fun SurfacesPage(d: SettingsDeps) {
    val (vm, s) = d.vm to d.s
    val haptics = d.haptics
    val context = LocalContext.current
    Card {
        Column(Modifier.settingAnchor(SettingItem.PinCard)) {
            SwitchRow(Icons.Rounded.PushPin, stringResource(R.string.ui_pin_title), stringResource(R.string.ui_pin_desc), s.pinNotification, haptics) { on ->
                vm.update { it.copy(pinNotification = on) }
                if (on && vm.needsNotificationPermission()) d.onRequestNotifications()
            }
            AnimatedVisibility(s.pinNotification && !d.notificationsAllowed) {
                Notice(
                    icon = Icons.Rounded.Warning,
                    text = stringResource(R.string.ui_notifications_blocked),
                    action = stringResource(R.string.ui_notifications_open),
                ) {
                    //The request itself opens the notification settings once the permission is denied for good
                    if (vm.needsNotificationPermission()) d.onRequestNotifications() else openNotificationSettings(context)
                }
            }
        }
        Divider()
        SwitchRow(
            Icons.Rounded.Autorenew, stringResource(R.string.ui_spin_surfaces_title), stringResource(R.string.ui_spin_surfaces_desc), s.spinOnSurfaces, haptics,
            modifier = Modifier.settingAnchor(SettingItem.SpinSurfaces),
        ) { on -> vm.update { it.copy(spinOnSurfaces = on) } }
        Divider()
        Anchored(SettingItem.Widget) {
            WidgetRow(haptics, d.onAddWidget)
        }
    }
}

@Composable
private fun PlayersPage(d: SettingsDeps) {
    val (vm, s) = d.vm to d.s
    val state = d.state
    val ambient = LocalAmbient.current
    Card {
        val packages = remember(state.sessions, s.ignoredPackages) {
            (state.sessions.map { it.source.packageName to it.source.label } + s.ignoredPackages.map { it to null })
                .distinctBy { it.first }
        }
        Text(
            stringResource(R.string.ui_hidden_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = ambient.contentVariant,
            modifier = Modifier.settingAnchor(SettingItem.HiddenApps),
        )
        if (packages.isEmpty()) {
            Text(
                stringResource(R.string.ui_hidden_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = ambient.contentVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        packages.forEach { (pkg, label) ->
            AppVisibilityRow(pkg, label, hidden = pkg in s.ignoredPackages, d.haptics) { hidden -> vm.setHidden(pkg, hidden) }
        }
    }
}

@Composable
private fun SystemPage(d: SettingsDeps) {
    val (vm, s) = d.vm to d.s
    val state = d.state
    val haptics = d.haptics
    val context = LocalContext.current
    val ambient = LocalAmbient.current

    Section(stringResource(R.string.ui_section_access))
    Card {
        val granted by vm.accessGranted.collectAsStateWithLifecycle()
        Row(Modifier.settingAnchor(SettingItem.Access), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning, null,
                tint = if (granted) ambient.accent else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ui_access_title), style = MaterialTheme.typography.titleMedium, color = ambient.content)
                Text(
                    stringResource(
                        when {
                            !granted -> R.string.ui_access_off
                            state.listenerConnected -> R.string.ui_access_connected
                            else -> R.string.ui_access_waiting
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant,
                )
            }
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.ui_access_open)) { haptics.click(); ListenerAccess.openSettings(context) }
            if (granted && !state.listenerConnected) {
                PillButton(stringResource(R.string.ui_access_reconnect)) { haptics.click(); vm.reconnect() }
            }
        }
        //How the last reconnect went: shown even once connected, when the button itself is gone
        val reconnect by vm.reconnect.collectAsStateWithLifecycle()
        reconnect.message()?.let { msg ->
            Text(
                stringResource(msg),
                style = MaterialTheme.typography.bodyMedium,
                color = reconnect.color(),
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }

    Section(stringResource(R.string.ui_section_background))
    Column(Modifier.settingAnchor(SettingItem.Background), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val battery by vm.batteryUnrestricted.collectAsStateWithLifecycle()
        Text(stringResource(R.string.ui_page_background_body), style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant, modifier = Modifier.padding(horizontal = 4.dp))
        BackgroundSteps(battery, haptics)
    }

    Section(stringResource(R.string.ui_section_screen))
    Card {
        SwitchRow(
            Icons.Rounded.LightMode, stringResource(R.string.ui_screen_on_title), stringResource(R.string.ui_screen_on_desc), s.keepScreenOn, haptics,
            modifier = Modifier.settingAnchor(SettingItem.KeepScreenOn),
        ) { on -> vm.update { it.copy(keepScreenOn = on) } }
        Divider()
        SwitchRow(
            Icons.Rounded.Shield, stringResource(R.string.ui_oled_title), stringResource(R.string.ui_oled_desc), s.oledProtection, haptics,
            modifier = Modifier.settingAnchor(SettingItem.Oled),
        ) { on -> vm.update { it.copy(oledProtection = on) } }
        Divider()
        SwitchRow(
            Icons.Rounded.Vibration, stringResource(R.string.ui_haptics_title), null, s.haptics, haptics,
            modifier = Modifier.settingAnchor(SettingItem.Haptics),
        ) { on -> vm.update { it.copy(haptics = on) } }
    }
}

/** The app's version, for the About page and its summary on the home page */
@Composable
internal fun rememberAppVersion(): String {
    val context = LocalContext.current
    return remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (_: Exception) {
            ""
        }
    }
}

@Composable
private fun AboutPage() {
    val ambient = LocalAmbient.current
    val version = rememberAppVersion()
    Card {
        Row(Modifier.settingAnchor(SettingItem.About), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Info, null, tint = ambient.content, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = ambient.content)
                Text(stringResource(R.string.ui_version, version), style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant)
            }
        }
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Lock, null, tint = ambient.contentVariant, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.ui_privacy), style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant)
        }
    }
}
