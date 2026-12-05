package com.spindle.vinyl.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.lyrics.TranslationLanguages
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.player.GlassSheet
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics

/** The setting [value] as the user reads it: "Off", "Follow system (English)" or the language's own name. */
@Composable
fun translationLanguageLabel(value: String): String = when (value) {
    TranslationLanguages.OFF -> stringResource(R.string.ui_tr_off)
    TranslationLanguages.SYSTEM -> {
        val system = TranslationLanguages.fromLocale(LocalConfiguration.current.locales[0])
        if (system == null) stringResource(R.string.ui_tr_system)
        else stringResource(R.string.ui_tr_system_current, TranslationLanguages.nativeName(system))
    }
    else -> TranslationLanguages.nativeName(value)
}

/** The Lyrics card's row: what lyrics are translated into; opens [TranslationLanguageSheet]. */
@Composable
fun TranslationLanguageRow(value: String, enabled: Boolean, haptics: Haptics, onOpen: () -> Unit) {
    val ambient = LocalAmbient.current
    val fade by animateFloatAsState(if (enabled) 1f else 0.4f, label = "trRowEnabled")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, interactionSource = null, indication = ripple(), role = Role.Button) {
                haptics.click()
                onOpen()
            }
            .graphicsLayer { alpha = fade }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Translate, null, tint = ambient.content, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ui_tr_title), style = MaterialTheme.typography.titleMedium, color = ambient.content)
            Text(
                translationLanguageLabel(value),
                style = MaterialTheme.typography.bodyMedium,
                color = if (value == TranslationLanguages.OFF) ambient.contentVariant else ambient.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ambient.contentVariant, modifier = Modifier.size(24.dp))
    }
}

/** Off, follow the system, or one language: a glass sheet of choices, each named in its own language. */
@Composable
fun TranslationLanguageSheet(visible: Boolean, selected: String, haptics: Haptics, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    GlassSheet(visible = visible, onDismiss = onDismiss, behind = Behind.All) {
        val ambient = LocalAmbient.current
        Text(
            stringResource(R.string.ui_tr_sheet_title).uppercase(),
            style = Eyebrow,
            color = ambient.contentVariant,
            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
        )
        val options = listOf(TranslationLanguages.OFF, TranslationLanguages.SYSTEM) + TranslationLanguages.choices.map { it.first }
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEach { value ->
                    val isSel = value == selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (isSel) ambient.accent.copy(alpha = 0.16f) else Color.Transparent)
                            .selectable(isSel, role = Role.RadioButton) {
                                haptics.segment()
                                onSelect(value)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            translationLanguageLabel(value),
                            style = MaterialTheme.typography.titleMedium,
                            color = ambient.content,
                            modifier = Modifier.weight(1f),
                        )
                        if (isSel) Icon(Icons.Rounded.Check, null, tint = ambient.accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
            Text(
                stringResource(R.string.ui_tr_hint),
                style = MaterialTheme.typography.bodySmall,
                color = ambient.contentVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}
