package com.spindle.vinyl.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.turntable.Disc
import com.spindle.vinyl.ui.turntable.VinylDisc
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.rememberAppIcon
import com.spindle.vinyl.ui.util.rememberAppLabel

@Composable
internal fun DiscStylePicker(selected: DiscStyle, haptics: Haptics, onSelect: (DiscStyle) -> Unit) {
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
internal fun AppVisibilityRow(pkg: String, knownLabel: String?, hidden: Boolean, haptics: Haptics, onHidden: (Boolean) -> Unit) {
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
internal fun WidgetRow(haptics: Haptics, onOpen: () -> Unit) {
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
internal fun CoverSizeRow(s: Settings, record: PreviewRecord, haptics: Haptics, onCommit: (Float) -> Unit) {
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
