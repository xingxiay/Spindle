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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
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
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.Rpm
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.core.StageLines
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.core.resolved
import com.spindle.vinyl.core.StageLyrics
import com.spindle.vinyl.ui.player.label
import com.spindle.vinyl.core.ThemeMode
import com.spindle.vinyl.ui.SpindleViewModel
import com.spindle.vinyl.ui.theme.DefaultPalette
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.LocalSystemDark
import com.spindle.vinyl.ui.theme.blurb
import com.spindle.vinyl.ui.theme.toColors
import com.spindle.vinyl.ui.turntable.Disc
import com.spindle.vinyl.ui.util.Haptics

@Composable
internal fun ColumnScope.SettingsContent(
    vm: SpindleViewModel,
    s: Settings,
    state: PlayerState,
    notificationsAllowed: Boolean,
    onRequestNotifications: () -> Unit,
    haptics: Haptics,
    onTranslationLanguage: () -> Unit,
    onAddWidget: () -> Unit,
) {
    val context = LocalContext.current
    val ambient = LocalAmbient.current
    val np = state.nowPlaying
    val artImage = remember(np?.artKey, np?.art) { np?.art?.asImageBitmap() }
    val palette = remember(np?.palette) { (np?.palette ?: DefaultPalette).toColors() }
    val albumDark = when (s.themeMode) {
        ThemeMode.System -> LocalSystemDark.current
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }
    val spin = vm.spin
    val record = remember(np?.art, np?.artKey, artImage, palette, s.discStyle, s.coverSize) {
        PreviewRecord(np?.art, artImage, np?.artKey, palette, s.discStyle, Disc.label(s.coverSize)) { spin.angle }
    }

    //Look & feel
    Section(stringResource(R.string.ui_section_look))
    Card {
        RowLabel(Icons.Rounded.Palette, stringResource(R.string.ui_theme_title), stringResource(s.skin.blurb))
        SkinPicker(s.skin, record, albumDark, haptics) { skin -> vm.update { it.copy(skin = skin) } }
        AnimatedVisibility(s.skin == Skin.Album) {
            Column {
                Divider()
                RowLabel(Icons.Rounded.BrightnessMedium, stringResource(R.string.ui_theme_mode_title), stringResource(R.string.ui_theme_mode_desc))
                Segmented(
                    options = listOf(stringResource(R.string.ui_theme_system), stringResource(R.string.ui_theme_dark), stringResource(R.string.ui_theme_light)),
                    selected = ThemeMode.entries.indexOf(s.themeMode),
                    haptics = haptics,
                    modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
                ) { i -> vm.update { it.copy(themeMode = ThemeMode.entries[i]) } }
            }
        }
        Divider()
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
        Divider()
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
            options = listOf(
                stringResource(R.string.ui_effects_auto),
                stringResource(R.string.ui_effects_quality),
                stringResource(R.string.ui_effects_balanced),
                stringResource(R.string.ui_effects_smooth),
            ),
            selected = Effects.entries.indexOf(s.effects),
            haptics = haptics,
            modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
        ) { i -> vm.update { it.copy(effects = Effects.entries[i]) } }
        Divider()
        SwitchRow(Icons.Rounded.LightMode, stringResource(R.string.ui_screen_on_title), stringResource(R.string.ui_screen_on_desc), s.keepScreenOn, haptics) { on ->
            vm.update { it.copy(keepScreenOn = on) }
        }
        Divider()
        SwitchRow(Icons.Rounded.Shield, stringResource(R.string.ui_oled_title), stringResource(R.string.ui_oled_desc), s.oledProtection, haptics) { on ->
            vm.update { it.copy(oledProtection = on) }
        }
        Divider()
        SwitchRow(Icons.Rounded.Vibration, stringResource(R.string.ui_haptics_title), null, s.haptics, haptics) { on ->
            vm.update { it.copy(haptics = on) }
        }
    }

    //The turntable
    Section(stringResource(R.string.ui_section_turntable))
    Card {
        RowLabel(Icons.Rounded.Speed, stringResource(R.string.ui_rpm_title), stringResource(R.string.ui_rpm_desc))
        Segmented(
            options = Rpm.entries.map { it.label },
            selected = Rpm.entries.indexOf(s.rpm),
            haptics = haptics,
            modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
        ) { i -> vm.update { it.copy(rpm = Rpm.entries[i]) } }
        Divider()
        RowLabel(Icons.Rounded.Album, stringResource(R.string.ui_disc_title), null)
        DiscStylePicker(s.discStyle, haptics) { style -> vm.update { it.copy(discStyle = style) } }
        Divider()
        CoverSizeRow(s, record, haptics) { size -> vm.update { it.copy(coverSize = size) } }
        Divider()
        SwitchRow(Icons.Rounded.Gesture, stringResource(R.string.ui_inertia_title), stringResource(R.string.ui_inertia_desc), s.inertia, haptics) { on ->
            vm.update { it.copy(inertia = on) }
        }
        Divider()
        SwitchRow(Icons.Rounded.Straighten, stringResource(R.string.ui_tonearm_title), stringResource(R.string.ui_tonearm_desc), s.showTonearm, haptics) { on ->
            vm.update { it.copy(showTonearm = on) }
        }
        Divider()
        SwitchRow(Icons.Rounded.MusicNote, stringResource(R.string.ui_scratch_title), stringResource(R.string.ui_scratch_desc), s.scratchToSeek, haptics) { on ->
            vm.update { it.copy(scratchToSeek = on) }
        }
    }

    //Lyrics
    Section(stringResource(R.string.ui_section_lyrics))
    Card {
        SwitchRow(Icons.Rounded.Lyrics, stringResource(R.string.ui_lyrics_title), stringResource(R.string.ui_lyrics_desc), s.lyricsEnabled, haptics) { on ->
            vm.update { it.copy(lyricsEnabled = on) }
        }
        Divider()
        TranslationLanguageRow(s.translationLanguage, enabled = s.lyricsEnabled, haptics = haptics, onOpen = onTranslationLanguage)
        Divider()
        RowLabel(Icons.Rounded.FormatSize, stringResource(R.string.ui_stage_lyrics_title), stringResource(R.string.ui_stage_lyrics_desc))
        Segmented(
            options = StageLyrics.entries.map { stringResource(it.label) },
            selected = StageLyrics.entries.indexOf(s.stageLyrics),
            haptics = haptics,
            modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
        ) { i -> vm.update { it.copy(stageLyrics = StageLyrics.entries[i]) } }
        Divider()
        RowLabel(Icons.Rounded.ViewAgenda, stringResource(R.string.ui_stage_lines_title), stringResource(R.string.ui_stage_lines_desc))
        Segmented(
            options = StageLines.entries.map { stringResource(it.label) },
            selected = StageLines.entries.indexOf(s.stageLines),
            haptics = haptics,
            modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
        ) { i -> vm.update { it.copy(stageLines = StageLines.entries[i]) } }
        Divider()
        SwitchRow(
            Icons.Rounded.Public, stringResource(R.string.ui_lyrics_netease_title), stringResource(R.string.ui_lyrics_netease_desc),
            s.lyricsNetease, haptics, enabled = s.lyricsEnabled,
        ) { on -> vm.update { it.copy(lyricsNetease = on) } }
        Row(Modifier.padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Lock, null, tint = ambient.contentVariant, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.ui_lyrics_privacy), style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant)
        }
    }
    FloatingLyricsCard(vm, s, np?.palette, haptics)

    //Now playing card & widget
    Section(stringResource(R.string.ui_section_surfaces))
    Card {
        SwitchRow(Icons.Rounded.PushPin, stringResource(R.string.ui_pin_title), stringResource(R.string.ui_pin_desc), s.pinNotification, haptics) { on ->
            vm.update { it.copy(pinNotification = on) }
            if (on && vm.needsNotificationPermission()) onRequestNotifications()
        }
        AnimatedVisibility(s.pinNotification && !notificationsAllowed) {
            Notice(
                icon = Icons.Rounded.Warning,
                text = stringResource(R.string.ui_notifications_blocked),
                action = stringResource(R.string.ui_notifications_open),
            ) {
                //The request itself opens the notification settings once the permission is denied for good
                if (vm.needsNotificationPermission()) onRequestNotifications() else openNotificationSettings(context)
            }
        }
        Divider()
        SwitchRow(Icons.Rounded.Autorenew, stringResource(R.string.ui_spin_surfaces_title), stringResource(R.string.ui_spin_surfaces_desc), s.spinOnSurfaces, haptics) { on ->
            vm.update { it.copy(spinOnSurfaces = on) }
        }
        Divider()
        WidgetRow(haptics, onAddWidget)
    }

    //Players
    Section(stringResource(R.string.ui_section_players))
    Card {
        val packages = remember(state.sessions, s.ignoredPackages) {
            (state.sessions.map { it.source.packageName to it.source.label } + s.ignoredPackages.map { it to null })
                .distinctBy { it.first }
        }
        Text(stringResource(R.string.ui_hidden_desc), style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant)
        if (packages.isEmpty()) {
            Text(
                stringResource(R.string.ui_hidden_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = ambient.contentVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        packages.forEach { (pkg, label) ->
            AppVisibilityRow(pkg, label, hidden = pkg in s.ignoredPackages, haptics) { hidden -> vm.setHidden(pkg, hidden) }
        }
    }

    //Access
    Section(stringResource(R.string.ui_section_access))
    Card {
        val granted by vm.accessGranted.collectAsStateWithLifecycle()
        Row(verticalAlignment = Alignment.CenterVertically) {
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
                PillButton(stringResource(R.string.ui_access_reconnect)) { haptics.click(); ListenerAccess.requestRebind(context) }
            }
        }
    }

    //About
    Section(stringResource(R.string.ui_section_about))
    Card {
        val version = remember {
            try {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
            } catch (_: Exception) {
                ""
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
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
