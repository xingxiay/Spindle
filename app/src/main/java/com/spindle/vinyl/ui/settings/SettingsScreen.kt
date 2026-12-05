package com.spindle.vinyl.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.WidthWide
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spindle.vinyl.R
import com.spindle.vinyl.core.ArtPalette
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.core.FLOATING_TEXT_MAX
import com.spindle.vinyl.core.FLOATING_TEXT_MIN
import com.spindle.vinyl.core.FLOATING_TEXT_STEP
import com.spindle.vinyl.core.FloatingColor
import com.spindle.vinyl.core.FloatingLines
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.Rpm
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.core.StageLines
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.ui.glass.LocalEffects
import com.spindle.vinyl.core.resolved
import com.spindle.vinyl.core.StageLyrics
import com.spindle.vinyl.ui.player.label
import com.spindle.vinyl.core.ThemeMode
import com.spindle.vinyl.floating.FloatingColors
import com.spindle.vinyl.floating.FloatingWidth
import com.spindle.vinyl.floating.Slot
import com.spindle.vinyl.floating.after
import com.spindle.vinyl.floating.before
import com.spindle.vinyl.floating.OverlayPermission
import com.spindle.vinyl.ui.SpindleViewModel
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.glassBorder
import com.spindle.vinyl.ui.glass.LocalHaze
import com.spindle.vinyl.ui.glass.SETTINGS_KEY
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.blockTouches
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.glass.scrollEdgeBlur
import dev.chrisbanes.haze.HazeSourceSelection
import com.spindle.vinyl.ui.player.GlassIconButton
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.DefaultPalette
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.LocalSystemDark
import com.spindle.vinyl.ui.theme.blurb
import com.spindle.vinyl.ui.theme.toColors
import com.spindle.vinyl.ui.turntable.Disc
import com.spindle.vinyl.ui.turntable.VinylDisc
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.rememberAppIcon
import com.spindle.vinyl.ui.util.rememberAppLabel
import com.spindle.vinyl.ui.util.rememberHaptics
import dev.chrisbanes.haze.hazeSource
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 *  Settings as a full-height pane of thick frosted glass over the (receding) player, with a
 *  progressive blur under the title so the list scrolls away beneath it.
 */
@Composable
fun SettingsPage(
    visible: Boolean,
    onClose: () -> Unit,
    vm: SpindleViewModel,
    settings: Settings,
    state: PlayerState,
    notificationsAllowed: Boolean,
    onRequestNotifications: () -> Unit,
) {
    BackHandler(visible, onClose)
    AnimatedVisibility(
        visible,
        enter = slideInVertically(spring(dampingRatio = 0.88f, stiffness = 340f)) { it / 5 } + fadeIn(tween(220)),
        exit = slideOutVertically(tween(220)) { it / 6 } + fadeOut(tween(200)),
    ) {
        val haze = LocalHaze.current
        val haptics = rememberHaptics(settings.haptics)
        var widgets by rememberSaveable { mutableStateOf(false) }
        var language by rememberSaveable { mutableStateOf(false) }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Box(
            Modifier
                .fillMaxSize()
                .frosted(RectangleShape, Behind.Everything, Thickness.Thick, edge = false)
                .clickable(interactionSource = null, indication = null) {}
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    //Only blur needs the list recorded as a source; Smooth has none
                    .then(if (LocalEffects.current != Effects.Smooth) Modifier.hazeSource(haze, zIndex = 3f, key = SETTINGS_KEY) else Modifier)
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(top = top + 76.dp, bottom = bottom + 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SettingsContent(vm, settings, state, notificationsAllowed, onRequestNotifications, haptics, { language = true }) { widgets = true }
                }
            }
            //Title bar: progressive blur of the list scrolling under it
            Row(
                Modifier
                    .fillMaxWidth()
                    .scrollEdgeBlur(HazeSourceSelection.All)
                    //A tinted fade too, so the title reads well even where blur is unavailable (API < 31)
                    .background(
                        Brush.verticalGradient(
                            0f to LocalAmbient.current.glass.copy(alpha = 0.85f),
                            0.6f to LocalAmbient.current.glass.copy(alpha = 0.55f),
                            1f to Color.Transparent,
                        )
                    )
                    .padding(bottom = 22.dp)
                    .blockTouches()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(start = 24.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.ui_settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = LocalAmbient.current.content,
                    modifier = Modifier.weight(1f),
                )
                GlassIconButton(Icons.Rounded.Close, stringResource(R.string.ui_cd_close), onClick = { haptics.click(); onClose() }, behind = Behind.Everything)
            }
            WidgetGallerySheet(visible = widgets, haptics = haptics, onDismiss = { widgets = false })
            TranslationLanguageSheet(
                visible = language,
                selected = settings.translationLanguage,
                haptics = haptics,
                onSelect = { v -> vm.update { it.copy(translationLanguage = v) } },
                onDismiss = { language = false },
            )
        }
    }
}

@Composable
private fun ColumnScope.SettingsContent(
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

/** Floating lyrics: the switch and, once on, the permission notice, a preview, lock, lines, size, width, colour and glass. */
@Composable
private fun FloatingLyricsCard(vm: SpindleViewModel, s: Settings, palette: ArtPalette?, haptics: Haptics) {
    val context = LocalContext.current
    val ambient = LocalAmbient.current
    val allowed by vm.overlayAllowed.collectAsStateWithLifecycle()
    val on = s.floatingLyrics && s.lyricsEnabled
    Card {
        SwitchRow(
            Icons.Rounded.PictureInPictureAlt, stringResource(R.string.ui_float_title), stringResource(R.string.ui_float_desc),
            s.floatingLyrics, haptics, enabled = s.lyricsEnabled,
        ) { checked -> vm.update { it.copy(floatingLyrics = checked) } }
        AnimatedVisibility(on && !allowed) {
            Notice(
                icon = Icons.Rounded.Warning,
                text = stringResource(R.string.ui_float_permission),
                action = stringResource(R.string.ui_float_permission_open),
            ) { haptics.click(); OverlayPermission.openSettings(context) }
        }
        AnimatedVisibility(on) {
            Column {
                //Drafts while dragging, so the preview follows the sliders
                var size by remember(s.floatingTextSize) { mutableFloatStateOf(s.floatingTextSize) }
                var width by remember(s.floatingWidth) { mutableFloatStateOf(s.floatingWidth) }
                var glass by remember(s.floatingBackground) { mutableFloatStateOf(s.floatingBackground) }
                FloatingPreview(s, palette, size, width, glass)
                Divider()
                SwitchRow(Icons.Rounded.Lock, stringResource(R.string.ui_float_lock_title), stringResource(R.string.ui_float_lock_desc), s.floatingLocked, haptics) { locked ->
                    vm.update { it.copy(floatingLocked = locked) }
                }
                Divider()
                RowLabel(Icons.Rounded.ViewAgenda, stringResource(R.string.ui_float_lines_title), stringResource(R.string.ui_float_lines_desc))
                Segmented(
                    options = FloatingLines.entries.map { stringResource(it.label) },
                    selected = FloatingLines.entries.indexOf(s.floatingLines),
                    haptics = haptics,
                    modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
                ) { i -> vm.update { it.copy(floatingLines = FloatingLines.entries[i]) } }
                Divider()
                val sizeLabel = stringResource(R.string.ui_float_size_title)
                val sizeValue = stringResource(R.string.ui_float_size_value, size.roundToInt())
                RowLabel(Icons.Rounded.FormatSize, sizeLabel, sizeValue)
                Slider(
                    value = size,
                    onValueChange = { size = it },
                    onValueChangeFinished = {
                        haptics.confirm()
                        vm.update { it.copy(floatingTextSize = size) }
                    },
                    valueRange = FLOATING_TEXT_MIN..FLOATING_TEXT_MAX,
                    steps = ((FLOATING_TEXT_MAX - FLOATING_TEXT_MIN) / FLOATING_TEXT_STEP).roundToInt() - 1,
                    colors = sliderColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = sizeLabel
                            stateDescription = sizeValue
                        },
                )
                Divider()
                val widthLabel = stringResource(R.string.ui_float_width_title)
                RowLabel(Icons.Rounded.WidthWide, widthLabel, stringResource(R.string.ui_float_width_desc))
                Slider(
                    value = width,
                    onValueChange = { width = it },
                    onValueChangeFinished = { vm.update { it.copy(floatingWidth = width) } },
                    colors = sliderColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = widthLabel
                            stateDescription = "${(width * 100).roundToInt()}%"
                        },
                )
                Divider()
                RowLabel(Icons.Rounded.FormatColorText, stringResource(R.string.ui_float_color_title), null)
                Segmented(
                    options = listOf(
                        stringResource(R.string.ui_float_color_album),
                        stringResource(R.string.ui_float_color_white),
                        stringResource(R.string.ui_float_color_accent),
                    ),
                    selected = FloatingColor.entries.indexOf(s.floatingColor),
                    haptics = haptics,
                    modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
                ) { i -> vm.update { it.copy(floatingColor = FloatingColor.entries[i]) } }
                Divider()
                RowLabel(Icons.Rounded.Opacity, stringResource(R.string.ui_float_background_title), stringResource(R.string.ui_float_background_desc))
                val glassLabel = stringResource(R.string.ui_float_background_title)
                Slider(
                    value = glass,
                    onValueChange = { glass = it },
                    onValueChangeFinished = { vm.update { it.copy(floatingBackground = glass) } },
                    colors = sliderColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = glassLabel
                            stateDescription = "${(glass * 100).roundToInt()}%"
                        },
                )
                Row(Modifier.padding(top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.TouchApp, null, tint = ambient.contentVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.ui_float_hint), style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant)
                }
            }
        }
    }
}

/**
 *  The floating lyrics as they will look, in the same colours, sizes, rows, width and glass as the
 *  overlay (see [FloatingColors], [Slot] and [FloatingWidth]), over a strip running from light to
 *  the album's darkest colour: they have to read over anything. The pane takes the share of the
 *  strip that the window would take of the screen.
 */
@Composable
private fun FloatingPreview(s: Settings, palette: ArtPalette?, size: Float, width: Float, glass: Float) {
    val p = remember(palette) { (palette ?: DefaultPalette).toColors() }
    val text = Color(FloatingColors.text(s.floatingColor, palette, s.skin))
    val panel = Color(FloatingColors.panel(palette))
    val density = LocalDensity.current
    val halo = 1f - 0.6f * glass
    val shadow = with(density) { Shadow(Color.Black.copy(alpha = 0.85f * maxOf(halo, 0.5f)), Offset(0f, 1.dp.toPx()), 4.dp.toPx()) }
    val shape = RoundedCornerShape(22.dp)
    //The screen less the window's margins, as LyricsWindow leaves them
    val room = LocalConfiguration.current.screenWidthDp - 24f
    val share = (FloatingWidth.of(width, room, size) / room).coerceIn(0f, 1f)
    val samples = listOf(
        R.string.ui_float_preview_prev2,
        R.string.ui_float_preview_prev,
        R.string.ui_float_preview_line,
        R.string.ui_float_preview_next,
        R.string.ui_float_preview_next2,
    )
    Box(
        Modifier
            .padding(top = 12.dp, bottom = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFFF1EEE9), p.lightVibrant, p.vibrant, p.darkMuted)))
            .padding(horizontal = 12.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth(share)
                .clip(shape)
                .background(panel.copy(alpha = glass))
                .border(0.5.dp, Color.White.copy(alpha = 0.22f * glass), shape)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (k in -s.floatingLines.before..s.floatingLines.after) {
                val slot = when (abs(k)) {
                    0 -> Slot.Current
                    1 -> Slot.Near
                    else -> Slot.Far
                }
                Text(
                    stringResource(samples[k + 2]),
                    style = TextStyle(
                        fontSize = (size * slot.scale).sp,
                        fontWeight = if (slot == Slot.Current) FontWeight.SemiBold else FontWeight.Medium,
                        color = lerp(text, Color(0xFF808088), slot.dim),
                        shadow = shadow,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The choices' names, as the settings show them */
private val FloatingLines.label: Int
    get() = when (this) {
        FloatingLines.One -> R.string.ui_float_lines_one
        FloatingLines.Two -> R.string.ui_float_lines_two
        FloatingLines.Three -> R.string.ui_float_lines_three
        FloatingLines.Five -> R.string.ui_float_lines_five
    }

@Composable
private fun Section(text: String) {
    Text(
        text.uppercase(),
        style = Eyebrow,
        color = LocalAmbient.current.contentVariant,
        modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 2.dp),
    )
}

/** A tile on the frosted pane: already behind glass, so just a lighter sheet with a lit edge */
@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val ambient = LocalAmbient.current
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (ambient.dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.55f))
            .glassBorder(shape, ambient)
            .padding(16.dp),
        content = content,
    )
}

@Composable
private fun Divider() {
    Box(
        Modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(LocalAmbient.current.content.copy(alpha = 0.08f))
    )
}

@Composable
private fun RowLabel(icon: ImageVector, title: String, subtitle: String?) {
    val ambient = LocalAmbient.current
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = ambient.content, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ambient.content)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant)
        }
    }
}

@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    haptics: Haptics,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val ambient = LocalAmbient.current
    val fade by animateFloatAsState(if (enabled) 1f else 0.4f, label = "rowEnabled")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .toggleable(checked, enabled = enabled, role = Role.Switch) { haptics.toggle(it); onChange(it) }
            .graphicsLayer { alpha = fade }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = ambient.content, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ambient.content)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ambient.onAccent,
                checkedTrackColor = ambient.accent,
                uncheckedThumbColor = ambient.content.copy(alpha = 0.7f),
                uncheckedTrackColor = ambient.content.copy(alpha = 0.1f),
                uncheckedBorderColor = ambient.content.copy(alpha = 0.3f),
            ),
        )
    }
}

@Composable
private fun Notice(icon: ImageVector, text: String, action: String, onAction: () -> Unit) {
    val ambient = LocalAmbient.current
    Column(
        Modifier
            .padding(vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = ambient.content)
        }
        Spacer(Modifier.height(8.dp))
        PillButton(action, onAction)
    }
}

@Composable
fun PillButton(text: String, onClick: () -> Unit) {
    val ambient = LocalAmbient.current
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = ambient.onAccent,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(ambient.accent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    )
}

/** A capsule of options with a sliding glass selection. */
@Composable
private fun Segmented(options: List<String>, selected: Int, haptics: Haptics, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val ambient = LocalAmbient.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(ambient.content.copy(alpha = 0.08f))
            .padding(4.dp)
    ) {
        val segW = maxWidth / options.size
        val x by animateDpAsState(segW * selected, spring(dampingRatio = 0.75f, stiffness = 500f), label = "seg")
        val density = LocalDensity.current
        Box(
            Modifier
                .offset { IntOffset(with(density) { (if (rtl) -x else x).roundToPx() }, 0) }
                .width(segW)
                .fillMaxHeight()
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(50))
                .background(ambient.accent.copy(alpha = if (ambient.dark) 0.85f else 0.9f))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
        )
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            options.forEachIndexed { i, label ->
                val isSel = i == selected
                val alpha by animateFloatAsState(if (isSel) 1f else 0.75f, label = "segAlpha")
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(50))
                        .selectable(isSel, role = Role.RadioButton) {
                            if (!isSel) {
                                haptics.segment()
                                onSelect(i)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = (if (isSel) ambient.onAccent else ambient.content).copy(alpha = alpha),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscStylePicker(selected: DiscStyle, haptics: Haptics, onSelect: (DiscStyle) -> Unit) {
    val ambient = LocalAmbient.current
    val names = mapOf(
        DiscStyle.Classic to stringResource(R.string.ui_disc_classic),
        DiscStyle.Tinted to stringResource(R.string.ui_disc_tinted),
        DiscStyle.Clear to stringResource(R.string.ui_disc_clear),
    )
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DiscStyle.entries.forEach { style ->
            val isSel = style == selected
            val border by animateFloatAsState(if (isSel) 1f else 0f, label = "discSel")
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(ambient.content.copy(alpha = 0.05f + 0.07f * border))
                    .border(1.5.dp, ambient.accent.copy(alpha = border), RoundedCornerShape(20.dp))
                    .selectable(isSel, role = Role.RadioButton) { haptics.segment(); onSelect(style) }
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                //Mini record: the selected one has a slight turn so the sheen shows
                VinylDisc(
                    angle = { if (isSel) 35f else 0f },
                    style = style,
                    art = null,
                    artKey = null,
                    platter = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .padding(4.dp),
                )
                Text(
                    names.getValue(style),
                    style = MaterialTheme.typography.labelLarge,
                    color = ambient.content,
                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun AppVisibilityRow(pkg: String, knownLabel: String?, hidden: Boolean, haptics: Haptics, onHidden: (Boolean) -> Unit) {
    val ambient = LocalAmbient.current
    val icon = rememberAppIcon(pkg)
    val label = knownLabel ?: rememberAppLabel(pkg)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .toggleable(!hidden, role = Role.Switch) { show -> haptics.toggle(show); onHidden(!show) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Image(icon, null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
        else Icon(Icons.Rounded.MusicNote, null, tint = ambient.content, modifier = Modifier.size(36.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = ambient.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(if (hidden) R.string.ui_app_hidden else R.string.ui_app_shown),
                style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant,
            )
        }
        Icon(Icons.Rounded.Visibility, null, tint = ambient.contentVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = !hidden,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ambient.onAccent,
                checkedTrackColor = ambient.accent,
                uncheckedThumbColor = ambient.content.copy(alpha = 0.7f),
                uncheckedTrackColor = ambient.content.copy(alpha = 0.1f),
                uncheckedBorderColor = ambient.content.copy(alpha = 0.3f),
            ),
        )
    }
}

/** Opens the widget gallery: the launcher's own add-widget flow is too unreliable to be the only way */
@Composable
private fun WidgetRow(haptics: Haptics, onOpen: () -> Unit) {
    val ambient = LocalAmbient.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(interactionSource = null, indication = ripple(), role = Role.Button) {
                haptics.click()
                onOpen()
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Widgets, null, tint = ambient.content, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ui_widget_title), style = MaterialTheme.typography.titleMedium, color = ambient.content)
            Text(stringResource(R.string.ui_widget_desc), style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant)
        }
        Box(
            Modifier
                .size(32.dp)
                .background(ambient.accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, null, tint = ambient.onAccent, modifier = Modifier.size(20.dp))
        }
    }
}

/** The cover size: a slider with a little record that grows its label as you drag */
@Composable
private fun CoverSizeRow(s: Settings, record: PreviewRecord, haptics: Haptics, onCommit: (Float) -> Unit) {
    val ambient = LocalAmbient.current
    var draft by remember(s.coverSize) { mutableFloatStateOf(s.coverSize) }
    RowLabel(Icons.Rounded.PhotoSizeSelectLarge, stringResource(R.string.ui_cover_title), stringResource(R.string.ui_cover_desc))
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        //Only the label is redrawn while dragging: the grooves are a cached bitmap, masked
        VinylDisc(
            angle = record.angle,
            style = s.discStyle,
            art = record.artImage,
            artKey = record.artKey,
            labelText = stringResource(R.string.ui_label_brand),
            labelSubText = stringResource(R.string.ui_label_rpm, s.rpm.label),
            platter = false,
            label = { Disc.label(draft) },
            modifier = Modifier.size(88.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            val pct = (draft * 100).toInt()
            val coverLabel = stringResource(R.string.ui_cover_title)
            Slider(
                value = draft,
                onValueChange = { draft = it },
                onValueChangeFinished = {
                    haptics.confirm()
                    onCommit(draft)
                },
                colors = sliderColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = coverLabel
                        stateDescription = "$pct%"
                    },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_cover_small), style = MaterialTheme.typography.labelMedium, color = ambient.contentVariant)
                Spacer(Modifier.weight(1f))
                Text(stringResource(R.string.ui_cover_large), style = MaterialTheme.typography.labelMedium, color = ambient.contentVariant)
            }
        }
    }
}

@Composable
private fun sliderColors() = LocalAmbient.current.let { ambient ->
    SliderDefaults.colors(
        thumbColor = ambient.accent,
        activeTrackColor = ambient.accent,
        inactiveTrackColor = ambient.content.copy(alpha = 0.16f),
    )
}

fun openNotificationSettings(context: Context) {
    val intent = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}
