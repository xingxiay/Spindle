package com.spindle.vinyl.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.Capabilities
import com.spindle.vinyl.core.CustomActionUi
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.glass.liquidGlass
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.rememberActionIcon

/**
 *  Play ↔ pause as one shape: the triangle splits into two halves that straighten into bars.
 *  [t] 0 = play triangle, 1 = pause bars.
 */
@Composable
fun PlayPauseGlyph(t: () -> Float, color: Color, modifier: Modifier = Modifier) {
    val path = remember { Path() }
    Canvas(modifier) {
        val p = t().coerceIn(0f, 1f)
        //Two quads each: play halves → pause bars (unit square, then scaled)
        val left = quad(
            p,
            floatArrayOf(0.25f, 0.12f, 0.565f, 0.31f, 0.565f, 0.69f, 0.25f, 0.88f),
            floatArrayOf(0.2f, 0.15f, 0.41f, 0.15f, 0.41f, 0.85f, 0.2f, 0.85f),
        )
        val right = quad(
            p,
            floatArrayOf(0.565f, 0.31f, 0.88f, 0.5f, 0.88f, 0.5f, 0.565f, 0.69f),
            floatArrayOf(0.59f, 0.15f, 0.8f, 0.15f, 0.8f, 0.85f, 0.59f, 0.85f),
        )
        val round = Stroke(width = size.minDimension * 0.07f, join = StrokeJoin.Round, cap = StrokeCap.Round)
        for (q in listOf(left, right)) {
            path.reset()
            path.moveTo(q[0] * size.width, q[1] * size.height)
            for (i in 1 until 4) path.lineTo(q[i * 2] * size.width, q[i * 2 + 1] * size.height)
            path.close()
            drawPath(path, color)
            //Same outline with a round join: soft corners on both shapes
            drawPath(path, color, style = round)
        }
    }
}

private fun quad(t: Float, a: FloatArray, b: FloatArray) = FloatArray(8) { a[it] + (b[it] - a[it]) * t }

/** A round frosted button with a press squish. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
    tint: Color = LocalAmbient.current.content,
    behind: Behind = Behind.BackdropAndDeck,
    content: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "press")
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .frosted(CircleShape, behind, Thickness.UltraThin)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        if (content != null) content()
        else Icon(icon, null, tint = tint, modifier = Modifier.size(iconSize).alpha(if (enabled) 1f else 0.35f))
    }
}

/**
 *  Previous · play/pause · next in a pill of liquid glass. Disabled buttons fade out.
 */
@Composable
fun ControlPill(
    playing: Boolean,
    buffering: Boolean,
    capabilities: Capabilities,
    haptics: Haptics,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val ambient = LocalAmbient.current
    val morph = remember { Animatable(if (playing) 1f else 0f) }
    LaunchedEffect(playing) { morph.animateTo(if (playing) 1f else 0f, spring(dampingRatio = 0.62f, stiffness = 420f)) }
    val pillInteraction = remember { MutableInteractionSource() }
    val h = if (compact) 68.dp else 80.dp
    Row(
        modifier
            .height(h)
            .liquidGlass(radius = h / 2, interactionSource = pillInteraction)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        PillButton(
            stringResource(R.string.ui_cd_previous), capabilities.canSkipPrevious, pillInteraction, h,
            onClick = { haptics.click(); onPrevious() },
        ) {
            Icon(Icons.Rounded.SkipPrevious, null, tint = ambient.content, modifier = Modifier.size(if (compact) 30.dp else 34.dp))
        }
        PillButton(
            stringResource(if (playing) R.string.ui_cd_pause else R.string.ui_cd_play), capabilities.canPlayPause, pillInteraction, h,
            wide = true,
            onClick = { haptics.confirm(); onPlayPause() },
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (buffering) BufferingRing(ambient.accent, Modifier.size(if (compact) 52.dp else 60.dp))
                PlayPauseGlyph({ morph.value }, ambient.content, Modifier.size(if (compact) 32.dp else 38.dp))
            }
        }
        PillButton(
            stringResource(R.string.ui_cd_next), capabilities.canSkipNext, pillInteraction, h,
            onClick = { haptics.click(); onNext() },
        ) {
            Icon(Icons.Rounded.SkipNext, null, tint = ambient.content, modifier = Modifier.size(if (compact) 30.dp else 34.dp))
        }
    }
}

@Composable
private fun RowScope.PillButton(
    description: String,
    enabled: Boolean,
    pill: MutableInteractionSource,
    height: Dp,
    wide: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, spring(dampingRatio = 0.45f, stiffness = 700f), label = "press")
    val alpha by animateFloatAsState(if (enabled) 1f else 0.3f, label = "enabled")
    //The pill's glass lights up under presses on any of its buttons
    LaunchedEffect(interaction) { interaction.interactions.collect { pill.emit(it) } }
    Box(
        Modifier
            .size(width = if (wide) height + 8.dp else height - 4.dp, height = height - 12.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun BufferingRing(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "buffering")
    val sweep by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "spin")
    Canvas(modifier) {
        drawArc(
            color.copy(alpha = 0.85f), startAngle = sweep, sweepAngle = 90f, useCenter = false,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
        )
        drawArc(
            color.copy(alpha = 0.2f), startAngle = 0f, sweepAngle = 360f, useCenter = false,
            style = Stroke(width = 2.5.dp.toPx()),
        )
    }
}

/** The player's own extra buttons (like, shuffle, repeat…), icons loaded from its package. */
@Composable
fun CustomActionsRow(actions: List<CustomActionUi>, haptics: Haptics, onAction: (String) -> Unit, modifier: Modifier = Modifier) {
    if (actions.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        actions.take(5).forEach { action ->
            val bitmap = rememberActionIcon(action.packageName, action.iconRes)
            val tint = LocalAmbient.current.content
            GlassIconButton(
                icon = fallbackIcon(action.name),
                contentDescription = action.name,
                onClick = { haptics.click(); onAction(action.id) },
                size = 48.dp,
            ) {
                if (bitmap != null) Icon(bitmap, null, tint = tint, modifier = Modifier.size(22.dp))
                else Icon(fallbackIcon(action.name), null, tint = tint, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** A sensible icon from the action's name when the player's own can't be loaded */
private fun fallbackIcon(name: String): ImageVector {
    val n = name.lowercase()
    return when {
        "unlike" in n || "remove from" in n || "取消" in n -> Icons.Rounded.Favorite
        "like" in n || "love" in n || "heart" in n || "favo" in n || "收藏" in n || "喜欢" in n -> Icons.Rounded.FavoriteBorder
        "dislike" in n || "thumbs down" in n -> Icons.Rounded.ThumbDown
        "thumb" in n -> Icons.Rounded.ThumbUp
        "shuffle" in n || "随机" in n -> Icons.Rounded.Shuffle
        "repeat one" in n || "单曲" in n -> Icons.Rounded.RepeatOne
        "repeat" in n || "循环" in n -> Icons.Rounded.Repeat
        "rewind" in n || "back" in n || "replay" in n -> Icons.Rounded.Replay10
        "forward" in n || "skip 30" in n -> Icons.Rounded.Forward30
        "speed" in n || "倍速" in n -> Icons.Rounded.Speed
        "queue" in n || "playlist" in n -> Icons.AutoMirrored.Rounded.QueueMusic
        else -> Icons.Rounded.AutoAwesome
    }
}
