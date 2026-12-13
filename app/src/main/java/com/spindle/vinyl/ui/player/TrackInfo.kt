package com.spindle.vinyl.ui.player

import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.ui.glass.LocalEffects
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.core.SourceApp
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.glass.GROW_ON_PRESS
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.rememberAppIcon
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Which way the next track info slides in: +1 from the end side (next), -1 from the start side */
class SlideDirection {
    var value by mutableIntStateOf(1)
}

/**
 *  Title (marquee when long) and artist · album. Swipe sideways for next / previous; the text
 *  follows the finger and the new song slides in from the side it was flung towards.
 */
@Composable
fun TrackInfo(
    nowPlaying: NowPlaying,
    haptics: Haptics,
    direction: SlideDirection,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
    large: Boolean = false,
) {
    val ambient = LocalAmbient.current
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val caps = nowPlaying.capabilities
    val nextLabel = stringResource(R.string.ui_cd_next)
    val prevLabel = stringResource(R.string.ui_cd_previous)

    Box(
        modifier
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(nextLabel) { onNext(); true },
                    CustomAccessibilityAction(prevLabel) { onPrevious(); true },
                )
            }
            .pointerInput(caps.canSkipNext, caps.canSkipPrevious, rtl) {
                var armed = false
                detectHorizontalDragGestures(
                    onDragStart = { armed = false },
                    onDragEnd = {
                        val w = size.width.toFloat()
                        val v = offset.value
                        //Towards the start edge = next (mirrored in RTL)
                        val towardsStart = if (rtl) v > 0 else v < 0
                        val past = abs(v) > w * 0.22f
                        scope.launch {
                            if (past && towardsStart && caps.canSkipNext) {
                                direction.value = 1
                                haptics.confirm()
                                onNext()
                            } else if (past && !towardsStart && caps.canSkipPrevious) {
                                direction.value = -1
                                haptics.confirm()
                                onPrevious()
                            }
                            offset.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 380f))
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f) } },
                ) { change, drag ->
                    change.consume()
                    val w = size.width.toFloat()
                    //Rubber band: easy at first, stiffer further out
                    val next = offset.value + drag * (1f - (abs(offset.value) / w).coerceIn(0f, 0.8f))
                    scope.launch { offset.snapTo(next) }
                    val crossed = abs(next) > w * 0.22f
                    if (crossed != armed) {
                        armed = crossed
                        if (crossed) haptics.threshold()
                    }
                }
            }
            .graphicsLayer {
                translationX = offset.value
                alpha = 1f - (abs(offset.value) / (size.width.coerceAtLeast(1f))) * 0.7f
            }
    ) {
        AnimatedContent(
            targetState = nowPlaying.track,
            //Players fill in a new song's metadata in steps (title first, artist or album a moment
            //later); keyed on the title alone the slide plays once and the rest updates in place
            contentKey = { it.title.trim().lowercase() },
            transitionSpec = {
                val d = direction.value * (if (rtl) -1 else 1)
                (slideInHorizontally(spring(dampingRatio = 0.82f, stiffness = 300f)) { it / 3 * d } + fadeIn(tween(260)))
                    .togetherWith(slideOutHorizontally(tween(200)) { -it / 3 * d } + fadeOut(tween(160)))
            },
            label = "track",
        ) { track ->
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                Text(
                    track.title.ifBlank { stringResource(R.string.ui_unknown_title) },
                    style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
                    color = ambient.content,
                    maxLines = 1,
                    textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 2200, initialDelayMillis = 1800),
                )
                val sub = listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString("  ·  ")
                if (sub.isNotEmpty()) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.titleMedium,
                        color = ambient.contentVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

/** A frosted capsule with the player app's icon and name; tap to open that app. */
@Composable
fun SourceChip(source: SourceApp, haptics: Haptics, onOpen: () -> Unit, modifier: Modifier = Modifier, behind: Behind = Behind.BackdropAndDeck) {
    val ambient = LocalAmbient.current
    val icon = rememberAppIcon(source.packageName)
    val desc = stringResource(R.string.ui_cd_open_app, source.label)
    val interaction = remember { MutableInteractionSource() }
    val grows = LocalEffects.current == Effects.Quality
    Row(
        modifier
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp)
            .frosted(RoundedCornerShape(50), behind, Thickness.UltraThin, interactionSource = interaction, grow = GROW_ON_PRESS)
            .then(if (grows) Modifier else Modifier.clip(RoundedCornerShape(50)))
            .clickable(
                interactionSource = interaction,
                indication = if (grows) null else ripple(),
                role = Role.Button,
                onClickLabel = desc,
            ) { haptics.click(); onOpen() }
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp)
            .widthIn(max = 220.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Image(icon, null, Modifier.size(26.dp).clip(CircleShape))
        } else {
            Icon(Icons.Rounded.MusicNote, null, tint = ambient.content, modifier = Modifier.size(26.dp))
        }
        Text(
            source.label,
            style = MaterialTheme.typography.labelLarge,
            color = ambient.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = ambient.contentVariant, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(0.dp))
    }
}
