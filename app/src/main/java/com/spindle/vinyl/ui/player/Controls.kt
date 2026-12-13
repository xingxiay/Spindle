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
import com.spindle.vinyl.ui.glass.glassGroup
import com.spindle.vinyl.ui.glass.GROW_ON_PRESS_SMALL
import com.spindle.vinyl.ui.glass.LocalEffects
import com.spindle.vinyl.core.Effects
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
    //Liquid glass (Quality) grows under the finger by itself; the other levels press in
    val grows = LocalEffects.current == Effects.Quality
    val scale by animateFloatAsState(if (pressed && !grows) 0.9f else 1f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "press")
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .frosted(CircleShape, behind, Thickness.UltraThin, interactionSource = interaction, grow = GROW_ON_PRESS_SMALL)
            .then(if (grows) Modifier else Modifier.clip(CircleShape))
            .clickable(
                interactionSource = interaction,
                indication = if (grows) null else ripple(),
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
 *  Previous · play/pause · next: three liquid glass buttons, play/pause the biggest. With
 *  Quality a pressed button swells, and melts into its neighbour as it reaches it. Disabled
 *  buttons fade their icon.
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
    behind: Behind = Behind.BackdropAndDeck,
) {
    val ambient = LocalAmbient.current
    val morph = remember { Animatable(if (playing) 1f else 0f) }
    LaunchedEffect(playing) { morph.animateTo(if (playing) 1f else 0f, spring(dampingRatio = 0.62f, stiffness = 420f)) }
    val big = if (compact) 68.dp else 80.dp
    val small = if (compact) 54.dp else 62.dp
    Row(
        //At rest the gap is wider than the merge distance; a pressed button grows across it
        //(A 7% swell closes about 2-3 dp of the 12 dp gap: just under the merge distance)
        modifier.glassGroup(mergeDistance = 10.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassControl(stringResource(R.string.ui_cd_previous), capabilities.canSkipPrevious, small, behind, onClick = { haptics.click(); onPrevious() }) {
            Icon(Icons.Rounded.SkipPrevious, null, tint = ambient.content, modifier = Modifier.size(if (compact) 28.dp else 32.dp))
        }
        GlassControl(
            stringResource(if (playing) R.string.ui_cd_pause else R.string.ui_cd_play), capabilities.canPlayPause, big, behind,
            onClick = { haptics.confirm(); onPlayPause() },
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (buffering) BufferingRing(ambient.accent, Modifier.size(big - 12.dp))
                PlayPauseGlyph({ morph.value }, ambient.content, Modifier.size(if (compact) 30.dp else 36.dp))
            }
        }
        GlassControl(stringResource(R.string.ui_cd_next), capabilities.canSkipNext, small, behind, onClick = { haptics.click(); onNext() }) {
            Icon(Icons.Rounded.SkipNext, null, tint = ambient.content, modifier = Modifier.size(if (compact) 28.dp else 32.dp))
        }
    }
}

/** One round liquid glass button: grows when pressed (Quality), presses in elsewhere */
@Composable
private fun GlassControl(
    description: String,
    enabled: Boolean,
    size: Dp,
    behind: Behind,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val grows = LocalEffects.current == Effects.Quality
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !grows) 0.88f else 1f, spring(dampingRatio = 0.45f, stiffness = 700f), label = "press")
    val alpha by animateFloatAsState(if (enabled) 1f else 0.3f, label = "enabled")
    Box(
        Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .liquidGlass(radius = size / 2, behind = behind, interactionSource = interaction, grow = GROW_ON_PRESS_SMALL)
            //The glass lights up and swells under the finger: no ripple on top of it
            .then(if (grows) Modifier else Modifier.clip(CircleShape))
            .clickable(
                interactionSource = interaction,
                indication = if (grows) null else ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.graphicsLayer { this.alpha = alpha }, contentAlignment = Alignment.Center) { content() }
    }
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
