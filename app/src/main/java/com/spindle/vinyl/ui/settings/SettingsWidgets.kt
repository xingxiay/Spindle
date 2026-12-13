package com.spindle.vinyl.ui.settings

import androidx.compose.runtime.setValue
import com.spindle.vinyl.ui.glass.frosted
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.ui.glass.glassBorder
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics

@Composable
internal fun Section(text: String) {
    Text(
        text.uppercase(),
        style = Eyebrow,
        color = LocalAmbient.current.contentVariant,
        modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 2.dp),
    )
}

/** A tile on the frosted pane: already behind glass, so just a lighter sheet with a lit edge */
@Composable
internal fun Card(content: @Composable ColumnScope.() -> Unit) {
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
internal fun Divider() {
    Box(
        Modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(LocalAmbient.current.content.copy(alpha = 0.08f))
    )
}

@Composable
internal fun RowLabel(icon: ImageVector, title: String, subtitle: String?, modifier: Modifier = Modifier) {
    val ambient = LocalAmbient.current
    Row(modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = ambient.content, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ambient.content)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant)
        }
    }
}

@Composable
internal fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    haptics: Haptics,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    val ambient = LocalAmbient.current
    val fade by animateFloatAsState(if (enabled) 1f else 0.4f, label = "rowEnabled")
    Row(
        modifier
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
        Switch(checked = checked, onCheckedChange = null, colors = switchColors())
    }
}

/** A switch in the ambient colours */
@Composable
internal fun switchColors() = LocalAmbient.current.let { ambient ->
    SwitchDefaults.colors(
        checkedThumbColor = ambient.onAccent,
        checkedTrackColor = ambient.accent,
        uncheckedThumbColor = ambient.content.copy(alpha = 0.7f),
        uncheckedTrackColor = ambient.content.copy(alpha = 0.1f),
        uncheckedBorderColor = ambient.content.copy(alpha = 0.3f),
    )
}

@Composable
internal fun Notice(icon: ImageVector, text: String, action: String, onAction: () -> Unit) {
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
internal fun Segmented(options: List<String>, selected: Int, haptics: Haptics, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val ambient = LocalAmbient.current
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
                //offset { } mirrors in RTL already (placeRelative): no flip of our own
                .offset { IntOffset(with(density) { x.roundToPx() }, 0) }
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
internal fun sliderColors() = LocalAmbient.current.let { ambient ->
    SliderDefaults.colors(
        thumbColor = ambient.accent,
        activeTrackColor = ambient.accent,
        inactiveTrackColor = ambient.content.copy(alpha = 0.16f),
    )
}
