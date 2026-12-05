package com.spindle.vinyl.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.SessionInfo
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.rememberAppIcon
import kotlin.math.sin

/**
 *  A bottom sheet of heavy frosted glass, in the same window as the page so it can blur the
 *  live player behind it. Back and a tap on the scrim close it.
 */
@Composable
fun GlassSheet(visible: Boolean, onDismiss: () -> Unit, behind: Behind = Behind.Everything, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(visible, onDismiss)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(tween(250)), exit = fadeOut(tween(250))) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.3f))
                    .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss)
            )
        }
        AnimatedVisibility(
            visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 380f)) { it } + fadeIn(),
            exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(220)),
        ) {
            Column(
                Modifier
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 24.dp)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .frosted(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), behind, Thickness.Thick)
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp)
            ) {
                Box(
                    Modifier
                        .padding(vertical = 12.dp)
                        .size(width = 40.dp, height = 5.dp)
                        .clip(CircleShape)
                        .background(LocalAmbient.current.content.copy(alpha = 0.25f))
                        .align(Alignment.CenterHorizontally)
                )
                content()
            }
        }
    }
}

/** Every media session the system knows about; pick one, or hide an app you never want shown. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SessionsList(
    sessions: List<SessionInfo>,
    haptics: Haptics,
    onSelect: (SessionInfo) -> Unit,
    onHide: (SessionInfo, Boolean) -> Unit,
) {
    val ambient = LocalAmbient.current
    Text(
        stringResource(R.string.ui_sessions_title).uppercase(),
        style = Eyebrow,
        color = ambient.contentVariant,
        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
    )
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        sessions.forEach { s ->
            key(s.sessionId) {
                var menu by remember { mutableStateOf(false) }
                val icon = rememberAppIcon(s.source.packageName)
                val playingText = stringResource(if (s.isPlaying) R.string.ui_state_playing else R.string.ui_state_paused)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (s.selected) ambient.accent.copy(alpha = 0.16f) else Color.Transparent)
                        .combinedClickable(
                            role = Role.Button,
                            onLongClick = { haptics.longPress(); menu = true },
                            onClick = { haptics.click(); onSelect(s) },
                        )
                        .semantics { stateDescription = playingText }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .alpha(if (s.ignored) 0.55f else 1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(44.dp)) {
                        if (icon != null) Image(icon, null, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
                        else Icon(Icons.Rounded.MusicNote, null, tint = ambient.content, modifier = Modifier.size(44.dp).padding(8.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                s.source.label, style = MaterialTheme.typography.labelLarge, color = ambient.contentVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                            )
                            if (s.ignored) {
                                Text(
                                    stringResource(R.string.ui_hidden_tag),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ambient.contentVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(ambient.content.copy(alpha = 0.1f))
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Text(
                            s.title.ifBlank { stringResource(R.string.ui_unknown_title) },
                            style = MaterialTheme.typography.titleMedium, color = ambient.content,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (s.artist.isNotBlank()) {
                            Text(s.artist, style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (s.isPlaying) EqualizerBars(ambient.accent, Modifier.size(18.dp))
                    if (s.selected) Icon(Icons.Rounded.Check, null, tint = ambient.accent, modifier = Modifier.size(22.dp))
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Rounded.MoreVert, stringResource(R.string.ui_cd_more), tint = ambient.contentVariant)
                        }
                        DropdownMenu(menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(16.dp)) {
                            DropdownMenuItem(
                                text = { Text(stringResource(if (s.ignored) R.string.ui_show_app else R.string.ui_hide_app, s.source.label)) },
                                leadingIcon = { Icon(if (s.ignored) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, null) },
                                onClick = {
                                    menu = false
                                    haptics.toggle(!s.ignored)
                                    onHide(s, !s.ignored)
                                },
                            )
                        }
                    }
                }
            }
        }
        Text(
            stringResource(R.string.ui_sessions_hint),
            style = MaterialTheme.typography.bodySmall,
            color = ambient.contentVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
        Spacer(Modifier.size(4.dp))
    }
}

/** Three bouncing bars: "this one is playing" */
@Composable
fun EqualizerBars(color: Color, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "eq")
    val phase by t.animateFloat(0f, 6.2832f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "eqPhase")
    Canvas(modifier) {
        val w = size.width / 5f
        for (i in 0 until 3) {
            val h = size.height * (0.35f + 0.65f * (0.5f + 0.5f * sin(phase * (i + 1) + i * 1.7f)))
            drawRoundRect(
                color,
                topLeft = androidx.compose.ui.geometry.Offset(w * (i * 2), size.height - h),
                size = androidx.compose.ui.geometry.Size(w, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f),
            )
        }
    }
}
