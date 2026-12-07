package com.spindle.vinyl.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.ui.glass.LocalEffects
import com.spindle.vinyl.ui.glass.settingsEffects
import com.spindle.vinyl.ui.SpindleViewModel
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.LocalHaze
import com.spindle.vinyl.ui.glass.SETTINGS_KEY
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.blockTouches
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.glass.scrollEdgeBlur
import dev.chrisbanes.haze.HazeSourceSelection
import com.spindle.vinyl.ui.player.GlassIconButton
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.rememberHaptics
import dev.chrisbanes.haze.hazeSource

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
        CompositionLocalProvider(LocalEffects provides settingsEffects(LocalEffects.current)) {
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
}

fun openNotificationSettings(context: Context) {
    val intent = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}
