package com.spindle.vinyl.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.WidthWide
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.TouchApp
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spindle.vinyl.R
import com.spindle.vinyl.core.ArtPalette
import com.spindle.vinyl.core.FLOATING_TEXT_MAX
import com.spindle.vinyl.core.FLOATING_TEXT_MIN
import com.spindle.vinyl.core.FLOATING_TEXT_STEP
import com.spindle.vinyl.core.FloatingColor
import com.spindle.vinyl.core.FloatingLines
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.floating.FloatingColors
import com.spindle.vinyl.floating.FloatingWidth
import com.spindle.vinyl.floating.Slot
import com.spindle.vinyl.floating.after
import com.spindle.vinyl.floating.before
import com.spindle.vinyl.floating.OverlayPermission
import com.spindle.vinyl.ui.SpindleViewModel
import com.spindle.vinyl.ui.theme.DefaultPalette
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.toColors
import com.spindle.vinyl.ui.util.Haptics
import kotlin.math.abs
import kotlin.math.roundToInt

/** Floating lyrics: the switch and, once on, the permission notice, a preview, lock, lines, size, width, colour and glass. */
@Composable
internal fun FloatingLyricsCard(vm: SpindleViewModel, s: Settings, palette: ArtPalette?, haptics: Haptics) {
    val context = LocalContext.current
    val ambient = LocalAmbient.current
    val allowed by vm.overlayAllowed.collectAsStateWithLifecycle()
    val on = s.floatingLyrics && s.lyricsEnabled
    Card {
        SwitchRow(
            Icons.Rounded.PictureInPictureAlt, stringResource(R.string.ui_float_title), stringResource(R.string.ui_float_desc),
            s.floatingLyrics, haptics, enabled = s.lyricsEnabled, modifier = Modifier.settingAnchor(SettingItem.FloatingLyrics),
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
                SwitchRow(Icons.Rounded.Lock, stringResource(R.string.ui_float_lock_title), stringResource(R.string.ui_float_lock_desc), s.floatingLocked, haptics, modifier = Modifier.settingAnchor(SettingItem.FloatingLock)) { locked ->
                    vm.update { it.copy(floatingLocked = locked) }
                }
                Divider()
                Anchored(SettingItem.FloatingLines) {
                    RowLabel(Icons.Rounded.ViewAgenda, stringResource(R.string.ui_float_lines_title), stringResource(R.string.ui_float_lines_desc))
                    Segmented(
                        options = FloatingLines.entries.map { stringResource(it.label) },
                        selected = FloatingLines.entries.indexOf(s.floatingLines),
                        haptics = haptics,
                        modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
                    ) { i -> vm.update { it.copy(floatingLines = FloatingLines.entries[i]) } }
                }
                Divider()
                Anchored(SettingItem.FloatingSize) {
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
                }
                Divider()
                Anchored(SettingItem.FloatingWidth) {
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
                }
                Divider()
                Anchored(SettingItem.FloatingColor) {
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
                }
                Divider()
                Anchored(SettingItem.FloatingBackground) {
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
                }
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
    val halo = FloatingColors.halo(glass)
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
                //Clear glass as the overlay draws it (see FloatingColors.fillAlpha), less the blur of what's behind
                .background(panel.copy(alpha = FloatingColors.fillAlpha(glass)))
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = FloatingColors.sheenAlpha(glass)), Color.Transparent)))
                .border(0.5.dp, Color.White.copy(alpha = FloatingColors.rimAlpha(glass)), shape)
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
