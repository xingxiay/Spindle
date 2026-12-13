package com.spindle.vinyl.ui.turntable

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.core.RecordDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableIntStateOf
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.Tabular
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.formatTime
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animate
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.roundToInt

/** Sliding the record this far (a share of its radius) changes songs on letting go ([RecordDrag.Skip]) */
private const val SKIP_SLIDE = 0.45f
/** ...or this far, flicked at least this fast (px a second) */
private const val SKIP_FLICK_SLIDE = 0.12f
private const val SKIP_FLICK_SPEED = 900f
/** How long a swapped-out record waits for the next song's cover before coming back in anyway */
private const val SKIP_WAIT_MS = 1500L

/** One revolution of scratching scrubs this far */
private const val MS_PER_REVOLUTION = 10_000f

/** How the record moves over (DeckGeometry's arm room) when the tonearm is shown or hidden */
val ArmRoomSpring = spring<Float>(dampingRatio = 0.85f, stiffness = 200f)

/**
 *  The tonearm's animated state. Lives in the ViewModel next to the [SpinEngine], so neither
 *  layout changes (rotation, stage mode) nor activity recreation reset it.
 */
@Stable
class DeckMotion {
    /** -1 = on the rest, 0 = outer groove, 1 = inner groove */
    val arm = Animatable(-1f)
    /** 0 = stylus down, 1 = raised */
    val lift = Animatable(0f)
}

/**
 *  Runs the platter and the arm: the platter turns at the record speed while playing; the arm
 *  rests when paused, swings in when playing, follows the song inwards and lifts between songs.
 */
@Composable
fun DeckDriver(engine: SpinEngine, motion: DeckMotion, nowPlaying: NowPlaying?, settings: Settings, frozen: Boolean = false) {
    val playing = nowPlaying?.playback?.isPlaying == true
    val speed = nowPlaying?.playback?.speed?.takeIf { it > 0f }?.coerceIn(0.25f, 3f) ?: 1f
    SpinDriver(engine, if (playing) rpmToDegrees(settings.rpm.value) * speed else 0f, settings.inertia, frozen)

    val arm = motion.arm
    val lift = motion.lift
    val np by rememberUpdatedState(nowPlaying)
    LaunchedEffect(motion) {
        var lastKey: String? = null
        //A song change still waiting for its lift: a switch often passes through a moment of pause
        var newSong = false
        snapshotFlow { Triple(np?.playback?.isPlaying == true, np?.track?.key, np?.track?.durationMs ?: 0L) }
            .collectLatest { (isPlaying, key, duration) ->
                if (key != null && lastKey != null && key != lastKey) newSong = true
                lastKey = key
                //Each branch ends with the stylus down: the next change may have cut a lift short
                if (!isPlaying) {
                    //Don't fly back for a momentary pause (buffering, track switches)
                    delay(700)
                    //Back to the rest; playing again swings the arm in, no lift needed
                    newSong = false
                    if (arm.value > -0.98f) {
                        lift.animateTo(1f, tween(180))
                        arm.animateTo(-1f, spring(dampingRatio = 0.9f, stiffness = 45f))
                    }
                    lift.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 300f))
                    return@collectLatest
                }
                coroutineScope {
                    fun progress(): Float {
                        val n = np ?: return 0f
                        return if (duration > 0) (n.positionAt(SystemClock.elapsedRealtime()).toFloat() / duration).coerceIn(0f, 1f) else 0f
                    }
                    if (arm.value < -0.02f) {
                        newSong = false
                        lift.animateTo(1f, tween(180))
                        arm.animateTo(progress(), spring(dampingRatio = 0.88f, stiffness = 38f))
                        lift.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 320f))
                    } else if (newSong) {
                        //New song: the stylus lifts, finds the lead-in (the loop below swings the arm there), drops again
                        newSong = false
                        launch {
                            lift.animateTo(1f, tween(160))
                            delay(520)
                            lift.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 260f))
                        }
                    } else if (lift.value != 0f) {
                        launch { lift.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 260f)) }
                    }
                    while (isActive) {
                        val t = progress()
                        if (abs(t - arm.targetValue) > 0.0004f) {
                            launch { arm.animateTo(t, spring(dampingRatio = 1f, stiffness = 50f)) }
                        }
                        delay(500)
                    }
                }
            }
    }
}

/**
 *  The record player: disc, tonearm and the hands-on gestures. Tap the record to play/pause;
 *  drag it round to scratch (and scrub, when the player can seek).
 */
@Composable
fun TurntableDeck(
    engine: SpinEngine,
    motion: DeckMotion,
    nowPlaying: NowPlaying?,
    settings: Settings,
    haptics: Haptics,
    onTap: () -> Unit,
    onSeek: (Long) -> Unit,
    /** Sliding the record off to change songs ([RecordDrag.Skip]): true for the next one */
    onSkip: (Boolean) -> Unit,
    /** The scrub preview position while the record is being scratched; shared with the seek bar */
    scrub: MutableState<Long?>,
    modifier: Modifier = Modifier,
    /** Applied to the disc + arm layer only (e.g. a haze source), never to the scrub bubble above it */
    deckLayer: Modifier = Modifier,
    /** 0..1: the deck folding down to just its record (the lyrics view shrinks it); read while drawing */
    collapse: () -> Float = { 0f },
) {
    val playing = nowPlaying?.playback?.isPlaying == true
    val armRoom by animateFloatAsState(if (settings.showTonearm) 1f else 0f, ArmRoomSpring, label = "armRoom")
    //Grows or shrinks the label when the cover size is changed in Settings
    val label by animateFloatAsState(Disc.label(settings.coverSize), spring(dampingRatio = 1f, stiffness = 120f), label = "label")
    val art: ImageBitmap? = remember(nowPlaying?.artKey, nowPlaying?.art) { nowPlaying?.art?.asImageBitmap() }
    val np by rememberUpdatedState(nowPlaying)
    val arm = motion.arm
    val lift = motion.lift

    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val currentSettings by rememberUpdatedState(settings)
    val tap by rememberUpdatedState(onTap)
    val seek by rememberUpdatedState(onSeek)
    val skip by rememberUpdatedState(onSkip)
    /** Slid far enough to change songs on letting go ([RecordDrag.Skip]): 1 next, -1 previous, 0 not */
    val skipping = remember { mutableIntStateOf(0) }
    /** The record slid sideways off the platter (px): followed by the finger, then swapped for the next song's */
    val shift = remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val swapJob = remember { arrayOfNulls<Job>(1) }
    val armRoomNow by rememberUpdatedState(armRoom)
    val playDesc = stringResource(if (playing) R.string.ui_cd_pause else R.string.ui_cd_play)
    val recordDesc = stringResource(R.string.ui_cd_record)
    val stateDesc = stringResource(if (playing) R.string.ui_state_spinning else R.string.ui_state_stopped)

    BoxWithConstraints(
        modifier
            .semantics {
                contentDescription = recordDesc
                stateDescription = stateDesc
                role = Role.Button
                onClick(playDesc) { tap(); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val side = minOf(size.width, size.height).toFloat()
                    val g = DeckGeometry.of(side, armRoomNow)
                    val origin = Offset((size.width - side) / 2f, (size.height - side) / 2f)
                    val c = origin + g.center
                    if ((down.position - c).getDistance() > g.radius) return@awaitEachGesture
                    //The record owns this touch (so e.g. stage mode's tap-to-exit doesn't also fire)
                    down.consume()

                    fun angleOf(p: Offset) = Math.toDegrees(atan2((p.y - c.y).toDouble(), (p.x - c.x).toDouble())).toFloat()
                    var dragging = false
                    var lastAngle = angleOf(down.position)
                    var total = 0f
                    var startPos = 0L
                    val n0 = np
                    val duration = n0?.track?.durationMs ?: 0L
                    val mode = currentSettings.recordDrag
                    val seekable = mode == RecordDrag.Scratch && n0?.capabilities?.canSeek == true && duration > 0
                    fun canSkip(forward: Boolean) = n0 != null && n0.capabilities.let { if (forward) it.canSkipNext else it.canSkipPrevious }
                    //Cumulative degrees over time, for the release velocity
                    val velocity = VelocityTracker1D(isDataDifferential = false)
                    var lastSample = Long.MIN_VALUE
                    fun sample(time: Long) {
                        if (time > lastSample) velocity.addDataPoint(time, total)
                        lastSample = time
                    }
                    var lastTick = 0f
                    //Change song: the record slides sideways under the finger instead of turning
                    var shiftBase = 0f
                    val slideVelocity = VelocityTracker1D(isDataDifferential = false)

                    try {
                        var cancelled = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                cancelled = true
                                break
                            }
                            if (!change.pressed) {
                                //A cancelled gesture arrives as an up that is already consumed: not a release
                                cancelled = change.isConsumed
                                if (!cancelled) {
                                    change.consume()
                                    //The release itself is a sample, so a finger held still before letting go flings nothing
                                    sample(change.uptimeMillis)
                                }
                                break
                            }
                            if (!dragging && (change.position - down.position).getDistance() > touchSlop) {
                                //Set to do nothing: a drag is neither a tap nor anything else
                                if (mode == RecordDrag.Nothing) return@awaitEachGesture
                                dragging = true
                                if (mode == RecordDrag.Skip) {
                                    //Take over from a swap under way, from wherever the record is
                                    swapJob[0]?.cancel()
                                    shiftBase = shift.floatValue - change.position.x + down.position.x
                                } else {
                                    engine.beginScratch()
                                }
                                haptics.threshold()
                                startPos = np?.positionAt(SystemClock.elapsedRealtime()) ?: 0L
                                lastAngle = angleOf(change.position)
                                sample(change.uptimeMillis)
                                if (seekable) scrub.value = startPos
                            }
                            if (dragging && mode == RecordDrag.Skip) {
                                val dx = shiftBase + change.position.x - down.position.x
                                //Left for the next song, right for the previous; a way there is none resists
                                val open = if (dx < 0) canSkip(true) else canSkip(false)
                                shift.floatValue = if (open) dx else dx * 0.25f
                                slideVelocity.addDataPoint(change.uptimeMillis, dx)
                                val now = when {
                                    dx <= -g.radius * SKIP_SLIDE && canSkip(true) -> 1
                                    dx >= g.radius * SKIP_SLIDE && canSkip(false) -> -1
                                    else -> 0
                                }
                                if (now != skipping.intValue) {
                                    skipping.intValue = now
                                    if (now != 0) haptics.threshold()
                                }
                                change.consume()
                            } else if (dragging) {
                                //Near the spindle the angle is meaningless; just follow along
                                val a = angleOf(change.position)
                                if ((change.position - c).getDistance() > g.radius * 0.12f) {
                                    var d = a - lastAngle
                                    if (d > 180f) d -= 360f
                                    if (d < -180f) d += 360f
                                    engine.scratchBy(d)
                                    total += d
                                    sample(change.uptimeMillis)
                                    if (floor(total / 30f) != floor(lastTick / 30f)) {
                                        haptics.tick()
                                    }
                                    lastTick = total
                                    if (seekable) {
                                        scrub.value = (startPos + (total / 360f * MS_PER_REVOLUTION).toLong()).coerceIn(0L, duration)
                                    }
                                }
                                lastAngle = a
                                change.consume()
                            }
                        }
                        if (cancelled) return@awaitEachGesture
                        if (!dragging) {
                            tap()
                        } else {
                            val target = scrub.value
                            if (mode == RecordDrag.Skip) {
                                //Far enough over, or a quick flick that way
                                val dx = shift.floatValue
                                val v = slideVelocity.calculateVelocity()
                                val way = when {
                                    skipping.intValue != 0 -> skipping.intValue
                                    abs(dx) >= g.radius * SKIP_FLICK_SLIDE && abs(v) >= SKIP_FLICK_SPEED && (v < 0) == (dx < 0) && canSkip(dx < 0) -> if (dx < 0) 1 else -1
                                    else -> 0
                                }
                                val oldArt = n0?.artKey
                                swapJob[0] = scope.launch {
                                    if (way == 0) {
                                        animate(shift.floatValue, 0f, animationSpec = spring(dampingRatio = 0.75f, stiffness = 380f)) { x, _ -> shift.floatValue = x }
                                        return@launch
                                    }
                                    //Off the way it was going, the next song's record in from the other side once its cover is here
                                    val out = side * 1.15f
                                    animate(shift.floatValue, -way * out, animationSpec = tween(200, easing = FastOutLinearInEasing)) { x, _ -> shift.floatValue = x }
                                    //The coroutines one, not the pointer scope's
                                    kotlinx.coroutines.withTimeoutOrNull(SKIP_WAIT_MS) { snapshotFlow { np?.artKey }.first { it != oldArt } }
                                    animate(way * out, 0f, animationSpec = spring(dampingRatio = 0.82f, stiffness = 260f)) { x, _ -> shift.floatValue = x }
                                }
                                if (way != 0) {
                                    skip(way > 0)
                                    haptics.confirm()
                                }
                            } else if (seekable && target != null) {
                                engine.endScratch(0f)
                                seek(target)
                                haptics.confirm()
                            } else {
                                engine.endScratch(velocity.calculateVelocity())
                            }
                        }
                    } finally {
                        //Also when cancelled, or when the deck leaves the screen mid-drag: never leave
                        //the record held or the bubble up
                        if (dragging) {
                            if (engine.scratching) engine.endScratch(0f)
                            scrub.value = null
                            skipping.intValue = 0
                            //A slide that ended without a release (cancelled) goes back on the platter
                            if (mode == RecordDrag.Skip && swapJob[0]?.isActive != true && shift.floatValue != 0f) {
                                swapJob[0] = scope.launch {
                                    animate(shift.floatValue, 0f, animationSpec = spring(dampingRatio = 0.75f, stiffness = 380f)) { x, _ -> shift.floatValue = x }
                                }
                            }
                        }
                    }
                }
            }
    ) {
        val sideDp = minOf(maxWidth, maxHeight)
        val sidePx = with(density) { sideDp.toPx() }
        Box(
            Modifier
                .align(Alignment.Center)
                .size(sideDp)
        ) {
            DeckScene(
                angle = { engine.angle },
                style = settings.discStyle,
                art = art,
                artKey = nowPlaying?.artKey,
                label = { label },
                armRoom = { armRoom },
                discShift = { shift.floatValue },
                arm = { arm.value },
                lift = { lift.value },
                chrome = { 1f - collapse() },
                labelText = stringResource(R.string.ui_label_brand),
                labelSubText = stringResource(R.string.ui_label_rpm, settings.rpm.label),
                modifier = Modifier.matchParentSize().then(deckLayer),
            )

            //Scrub bubble over the upper part of the record. While it fades out the preview is
            //already gone: keep showing the last one.
            val preview = scrub.value
            val lastPreview by produceState(0L, scrub) {
                snapshotFlow { scrub.value }.filterNotNull().collect { value = it }
            }
            AnimatedVisibility(
                visible = preview != null,
                enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.85f),
                exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .layout { measurable, constraints ->
                        val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val g = DeckGeometry.of(sidePx, armRoomNow)
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            p.place(
                                (g.center.x - p.width / 2f).roundToInt(),
                                (g.center.y - g.radius * 0.66f - p.height / 2f).roundToInt(),
                            )
                        }
                    },
            ) {
                ScrubBubble(preview ?: lastPreview, nowPlaying)
            }
            //Where letting go will take the song, in the same place
            val way = skipping.intValue
            val lastWay by produceState(1, skipping) {
                snapshotFlow { skipping.intValue }.collect { if (it != 0) value = it }
            }
            AnimatedVisibility(
                visible = way != 0,
                enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.85f),
                exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .layout { measurable, constraints ->
                        val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val g = DeckGeometry.of(sidePx, armRoomNow)
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            p.place(
                                (g.center.x - p.width / 2f).roundToInt(),
                                (g.center.y - g.radius * 0.66f - p.height / 2f).roundToInt(),
                            )
                        }
                    },
            ) {
                SkipBubble(forward = (if (way != 0) way else lastWay) > 0)
            }
        }
    }
}

/**
 *  The turntable as drawn, without gestures: the skin's plinth and platter, the record and the
 *  tonearm, in a square. Everything moving is read from lambdas while drawing.
 */
@Composable
fun DeckScene(
    angle: () -> Float,
    style: DiscStyle,
    art: ImageBitmap?,
    artKey: String?,
    /** The label's radius as a fraction of the record's ([Disc.label]) */
    label: () -> Float,
    /** 0..1: how much room the tonearm takes */
    armRoom: () -> Float,
    /** The arm's position and lift, see [Tonearm] */
    arm: () -> Float,
    lift: () -> Float,
    modifier: Modifier = Modifier,
    /** 0..1 visibility of everything but the record (plinth and arm) */
    chrome: () -> Float = { 1f },
    labelText: String = "",
    labelSubText: String = "",
    /** The record slid sideways off the platter (px), changing songs */
    discShift: () -> Float = { 0f },
) {
    val skin = LocalAmbient.current.skin
    BoxWithConstraints(modifier) {
        val sidePx = constraints.maxWidth.coerceAtMost(constraints.maxHeight).toFloat()
        val g0 = DeckGeometry.of(sidePx, 0f)
        //Changing skins crossfades the plinth along with the colours
        Crossfade(skin, Modifier.fillMaxSize().graphicsLayer { alpha = chrome() }, tween(650), label = "plinth") { s ->
            Plinth(s, geometry = { DeckGeometry.of(sidePx, armRoom()) }, modifier = Modifier.fillMaxSize())
        }
        VinylDisc(
            angle = angle,
            style = style,
            art = art,
            artKey = artKey,
            labelText = labelText,
            labelSubText = labelSubText,
            label = label,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    //Move/scale the record (cheap layer transform) to make room for the arm
                    val g = DeckGeometry.of(sidePx, armRoom())
                    val s = g.radius / g0.radius
                    scaleX = s
                    scaleY = s
                    val slid = discShift()
                    translationX = g.center.x - g0.center.x + slid
                    translationY = g.center.y - g0.center.y
                    //Fades as it leaves, so it never sits over the rest of the screen
                    alpha = 1f - (abs(slid) / sidePx).coerceIn(0f, 1f) * 0.7f
                },
        )
        Tonearm(
            geometry = { DeckGeometry.of(sidePx, armRoom(), label()) },
            position = arm,
            lift = lift,
            alpha = { armRoom() * chrome() },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun SkipBubble(forward: Boolean) {
    val ambient = LocalAmbient.current
    Row(
        Modifier
            .frosted(RoundedCornerShape(22.dp), Behind.Everything, Thickness.Regular)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!forward) Icon(Icons.Rounded.SkipPrevious, null, tint = ambient.content, modifier = Modifier.size(22.dp))
        Text(
            stringResource(if (forward) R.string.ui_cd_next else R.string.ui_cd_previous),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = ambient.content,
        )
        if (forward) Icon(Icons.Rounded.SkipNext, null, tint = ambient.content, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun ScrubBubble(position: Long, nowPlaying: NowPlaying?) {
    val ambient = LocalAmbient.current
    val start = remember { position }
    val delta = position - start
    Column(
        Modifier
            .frosted(RoundedCornerShape(22.dp), Behind.Everything, Thickness.Regular)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            formatTime(position),
            style = MaterialTheme.typography.headlineSmall.merge(Tabular),
            fontWeight = FontWeight.SemiBold,
            color = ambient.content,
        )
        val total = nowPlaying?.track?.durationMs ?: 0L
        Text(
            (if (delta >= 0) "+" else "−") + formatTime(abs(delta)) + (if (total > 0) "  ·  " + formatTime(total) else ""),
            style = MaterialTheme.typography.labelMedium.merge(Tabular),
            color = ambient.contentVariant,
        )
    }
}
