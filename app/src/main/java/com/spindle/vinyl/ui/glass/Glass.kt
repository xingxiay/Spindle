package com.spindle.vinyl.ui.glass

import android.os.Build
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.ui.theme.Ambient
import com.spindle.vinyl.ui.theme.LocalAmbient
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.GlassTransformPivot
import dev.chrisbanes.haze.glass.GlassTransformTarget
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.glass.hazeGlassContainer
import dev.chrisbanes.haze.hazeSource

/**
 *  Blur sources, bottom to top: the ambient backdrop, the turntable, and the player's controls.
 *  Haze can't sample an ancestor source, so glass inside the controls samples only the layers
 *  below it, while sheets floating over everything sample all of them.
 */
const val BACKDROP_KEY = "backdrop"
const val DECK_KEY = "deck"
const val CONTENT_KEY = "content"
/** The scrolling settings list, sampled only by the settings page's own top bar */
const val SETTINGS_KEY = "settings"
/** The lyrics lines (lyrics view and stage): glass floating over them bends and blurs the words */
const val LYRICS_KEY = "lyrics"

val LocalHaze = staticCompositionLocalOf<HazeState> { error("No HazeState provided") }

/**
 *  The effects level from settings, resolved (never Auto). Quality: every glass surface is Haze's
 *  refractive liquid glass. Balanced: every surface is a live blur. Smooth: tinted, no live blur
 *  (every blurred panel is re-blurred each frame while the record turns, which a big Android 12
 *  tablet can't keep up with).
 */
val LocalEffects = staticCompositionLocalOf { Effects.Quality }

/**
 *  Below Android 13 every live blur is re-recorded on the main thread with each frame the record
 *  turns, whether or not the record is behind it: ten glass surfaces took the frame rate of a
 *  120 Hz tablet from 120 to 100. Glass with only the backdrop behind it is drawn clear there
 *  instead (see [frosted]), and Settings is drawn as in [Effects.Smooth].
 */
val slowLiveBlur: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

/** The player holds still (record and backdrop) while the settled Settings sheet covers it (all but a blurred strip) */
fun holdsStillUnderSettings(effects: Effects): Boolean = effects != Effects.Quality || slowLiveBlur

/** The level Settings is drawn with: its list of cards re-blurs with every frame of a scroll */
fun settingsEffects(effects: Effects): Effects = if (slowLiveBlur) Effects.Smooth else effects

/** Where the turntable is on screen, in root coordinates; empty until it is placed */
class DeckArea {
    var bounds by mutableStateOf(Rect.Zero)
}

val LocalDeckArea = staticCompositionLocalOf { DeckArea() }

/** Marks the turntable, so glass can tell whether it lies over it */
fun Modifier.deckArea(area: DeckArea): Modifier = onGloballyPositioned { area.bounds = it.boundsInRoot() }

/**
 *  A modifier that watches where a glass surface is, and whether the turntable is behind it.
 *  False until the surface is placed. Follows layout, not layer transforms: a surface that only
 *  slides or scales over the turntable in an animation keeps its answer until it is placed again.
 */
@Composable
private fun rememberOverDeck(): Pair<Modifier, State<Boolean>> {
    val deck = LocalDeckArea.current
    val bounds = remember { mutableStateOf(Rect.Zero) }
    val over = remember(deck) { derivedStateOf { bounds.value.overlaps(deck.bounds) } }
    return Modifier.onGloballyPositioned { bounds.value = it.boundsInRoot() } to over
}

/** Glass that may only show the backdrop and the turntable: without the turntable behind it, the backdrop alone */
private fun Behind.atMostDeck() = this == Behind.Backdrop || this == Behind.BackdropAndDeck

/**
 *  Grow on press (Quality): how far pressed liquid glass swells past its bounds, without moving
 *  anything in the layout. Inside a [glassGroup] the swollen edge melts into its neighbours.
 *  Wide surfaces swell less ([GROW_ON_PRESS]) than round buttons ([GROW_ON_PRESS_SMALL]).
 */
const val GROW_ON_PRESS = 1.04f
const val GROW_ON_PRESS_SMALL = 1.07f

/**
 *  Liquid glass inside this merges with its neighbours closer than [mergeDistance] (Haze's glass
 *  container): pressed buttons that grow into each other fuse. Quality only; nothing elsewhere.
 */
@Composable
fun Modifier.glassGroup(mergeDistance: Dp): Modifier =
    if (LocalEffects.current == Effects.Quality) hazeGlassContainer(mergeDistance = mergeDistance) else this

/** Marks lyrics lines as something glass above them shows (see [Behind.Lyrics]); no live blur, no source */
@Composable
fun Modifier.lyricsSource(): Modifier =
    if (LocalEffects.current == Effects.Smooth) this else hazeSource(LocalHaze.current, zIndex = 2.5f, key = LYRICS_KEY)

/** Which sources a glass surface may blur. [All] includes the settings list, for sheets over Settings. */
/**
 *  What glass shows through it. [BackdropAndLyrics]: glass under the record (the lyrics view's
 *  header frame) that the lines run under, without the turntable it sits beneath
 */
enum class Behind { Backdrop, BackdropAndDeck, BackdropAndLyrics, Lyrics, Everything, All }

private val backdropOnly: HazeSourceSelection = HazeSourceSelection.All.where { it.key == BACKDROP_KEY }
private val underContent: HazeSourceSelection = HazeSourceSelection.All.where { it.key == BACKDROP_KEY || it.key == DECK_KEY }
private val besideLyrics: HazeSourceSelection = HazeSourceSelection.All.where { it.key == BACKDROP_KEY || it.key == LYRICS_KEY }
private val overLyrics: HazeSourceSelection = HazeSourceSelection.All.where { it.key == BACKDROP_KEY || it.key == DECK_KEY || it.key == LYRICS_KEY }
private val wholePlayer: HazeSourceSelection = HazeSourceSelection.All.where { it.key == BACKDROP_KEY || it.key == DECK_KEY || it.key == CONTENT_KEY || it.key == LYRICS_KEY }
val settingsOnly: HazeSourceSelection = HazeSourceSelection.All.where { it.key == SETTINGS_KEY }

private fun Behind.selection() = when (this) {
    Behind.Backdrop -> backdropOnly
    Behind.BackdropAndDeck -> underContent
    Behind.BackdropAndLyrics -> besideLyrics
    Behind.Lyrics -> overLyrics
    Behind.Everything -> wholePlayer
    Behind.All -> HazeSourceSelection.All
}

enum class Thickness { UltraThin, Thin, Regular, Thick }

/**
 *  Haze's materials (a 24 dp blur, tinted with the surface colour more or less heavily), with
 *  the ambient glass colour read when Haze resolves the style rather than in composition: Haze
 *  observes that read, so the glass follows the album crossfade by redrawing alone.
 */
private fun ambientMaterial(ambient: Ambient, thickness: Thickness): HazeBlurStyle {
    val (light, dark) = tintAlpha(thickness)
    return HazeBlurStyle {
        val surface = ambient.glass
        blurRadius(24.dp)
        backgroundColor(surface)
        colorEffects(listOf(HazeColorEffect.tint(surface.copy(alpha = if (surface.luminance() >= 0.5f) light else dark))))
    }
}

/** The material's tint alpha for [thickness], over a light surface and over a dark one */
private fun tintAlpha(thickness: Thickness) = when (thickness) {
    Thickness.UltraThin -> 0.35f to 0.55f
    Thickness.Thin -> 0.6f to 0.65f
    Thickness.Regular -> 0.73f to 0.8f
    Thickness.Thick -> 0.83f to 0.9f
}

/**
 *  A glass panel, as the effects level has it: Quality, Haze's liquid glass (refracting at its
 *  edges, lit where it is touched) filled with the album colour as densely as [thickness] says,
 *  so text on it stays readable; Balanced, a live blur with that tint and a fine lit edge;
 *  Smooth, the tint alone.
 */
@Composable
fun Modifier.frosted(
    shape: Shape,
    behind: Behind = Behind.BackdropAndDeck,
    thickness: Thickness = Thickness.Thin,
    edge: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    /** Quality: how much the glass (and what is on it) grows while pressed through [interactionSource]; 1 = not at all */
    grow: Float = 1f,
): Modifier {
    val ambient = LocalAmbient.current
    val effects = LocalEffects.current
    if (effects == Effects.Quality) {
        //Haze's glass takes rounded rectangles; anything else (a full-screen pane) gets square corners
        val rounded = shape as? RoundedCornerShape ?: RoundedCornerShape(0.dp)
        val fill = remember(ambient, thickness) {
            {
                val surface = ambient.glass
                val (light, dark) = tintAlpha(thickness)
                surface.copy(alpha = if (surface.luminance() >= 0.5f) light else dark)
            }
        }
        return liquidPanel(rounded, null, behind, interactionSource, edge, grow, fill)
    }
    val style = remember(ambient, thickness) { ambientMaterial(ambient, thickness) }
    val m = if (effects == Effects.Smooth) {
        this.clip(shape).tinted(ambient, thickness)
    } else {
        //Where live blur is slow, glass off the turntable shows the backdrop through its tint
        //unblurred: the backdrops are soft light already, so it looks the same and costs nothing
        val (watch, overDeck) = if (slowLiveBlur && behind.atMostDeck()) rememberOverDeck() else null to null
        if (overDeck?.value == false) {
            this.then(watch!!).clip(shape).clear(ambient, thickness)
        } else {
            val input = HazeInput.Sources(LocalHaze.current, behind.selection())
            //Balanced: a quarter-resolution input, which a 24 dp blur hides
            val performance = if (effects == Effects.Balanced) HazePerformanceMode.Performance else HazePerformanceMode.Default
            this.then(watch ?: Modifier).clip(shape).hazeBlur(input = input, style = style, performanceMode = performance)
        }
    }
    return if (edge) m.glassBorder(shape, ambient) else m
}

/**
 *  The lit edge of a glass surface: light catching the top edge and fading further down, in the
 *  look's colours; on Neon a tube of light with a soft inner glow. Colours are read while drawing,
 *  so crossfades only redraw the edge. Draw it inside the surface's clip: the outer half of the
 *  stroke falls outside the shape and is cut away, leaving a crisp inner line.
 */
fun Modifier.glassBorder(shape: Shape, ambient: Ambient, width: Dp = 1.dp): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val w = width.toPx()
    val brush = Brush.verticalGradient(listOf(ambient.edgeTop, ambient.edgeBottom))
    val neon = ambient.skin == Skin.Neon
    onDrawWithContent {
        drawContent()
        if (neon) {
            drawPath(path, brush, alpha = 0.12f, style = Stroke(w * 16f))
            drawPath(path, brush, alpha = 0.28f, style = Stroke(w * 6f))
        }
        drawPath(path, brush, style = Stroke(w * 2f))
    }
}

/**
 *  Refractive liquid glass that bends what is behind it at the edges, with highlights that
 *  follow the touch. Below API 33 Haze falls back to a frosted tint on its own. [body] (the fill,
 *  by default the ambient glass colour) is read, like the ambient colours, when Haze resolves the
 *  style: a colour crossfade redraws the glass without recomposing its owner.
 */
@Composable
fun Modifier.liquidGlass(
    radius: Dp,
    body: (() -> Color)? = null,
    behind: Behind = Behind.BackdropAndDeck,
    interactionSource: MutableInteractionSource? = null,
    /** How much it grows while pressed (Quality) */
    grow: Float = GROW_ON_PRESS,
): Modifier {
    val ambient = LocalAmbient.current
    val effects = LocalEffects.current
    //Balanced: a live blur, filled like the glass would be
    if (effects == Effects.Balanced && !(slowLiveBlur && behind.atMostDeck())) {
        val fill = remember(ambient, body) { body ?: { ambient.glass.copy(alpha = if (ambient.dark) 0.45f else 0.55f) } }
        val style = remember(ambient, fill) {
            HazeBlurStyle {
                blurRadius(24.dp)
                backgroundColor(ambient.glass)
                colorEffects(listOf(HazeColorEffect.tint(fill())))
            }
        }
        val shape = RoundedCornerShape(radius)
        val m = this
            .clip(shape)
            .hazeBlur(input = HazeInput.Sources(LocalHaze.current, behind.selection()), style = style, performanceMode = HazePerformanceMode.Performance)
        return if (ambient.skin == Skin.Neon) m.glassBorder(shape, ambient) else m
    }
    //Smooth (and Balanced where live blur is slow): the small liquid-glass controls are tinted
    if (effects != Effects.Quality) {
        //The colour Haze itself falls back to where it can't refract
        val m = this
            .clip(RoundedCornerShape(radius))
            .drawBehind { drawRect(body?.invoke() ?: ambient.glass.copy(alpha = 0.88f)) }
        return if (ambient.skin == Skin.Neon) m.glassBorder(RoundedCornerShape(radius), ambient) else m
    }
    val fill = remember(ambient, body) { { body?.invoke() ?: ambient.glass.copy(alpha = if (ambient.dark) 0.28f else 0.36f) } }
    //Small controls keep the continuous (squircle) corners
    return liquidPanel(RoundedCornerShape(radius), ContinuousRoundedCornerShape(radius), behind, interactionSource, edge = ambient.skin == Skin.Neon, grow = grow, fill = fill)
}

/** How much of the frosted levels' fill clear liquid glass keeps */
private const val CLEAR_TINT = 0.35f
private const val CLEAR_TINT_DARK = 0.6f

/**
 *  Haze's clear liquid glass in [shape], faintly filled with [fill] (read when Haze resolves the style, so a
 *  colour crossfade only redraws it). [edge] adds the lit edge of the other levels (Neon always
 *  gets it: it lights the rim of every glass surface).
 */
@Composable
private fun Modifier.liquidPanel(
    shape: RoundedCornerShape,
    /** The glass's own outline when it differs from [shape] (which clips) */
    continuous: ContinuousRoundedCornerShape?,
    behind: Behind,
    interactionSource: MutableInteractionSource?,
    edge: Boolean,
    grow: Float,
    fill: () -> Color,
): Modifier {
    val ambient = LocalAmbient.current
    val lit = edge || ambient.skin == Skin.Neon
    val grows = interactionSource != null && grow > 1f
    val style = remember(ambient, shape, continuous, fill, grows, grow) {
        GlassStyle.clear.then {
            if (continuous != null) shape(continuous) else shape(shape)
            //Clear glass: a trace of the fill, enough to tint it with the album, not to frost it
            backgroundColor(fill().let { it.copy(alpha = it.alpha * if (ambient.dark) CLEAR_TINT_DARK else CLEAR_TINT) })
            //Haze's clear glass has only a light look, which lifts what is behind it (white point
            //+0.17): in the dark that greys the white text on it. Darken and flatten it instead,
            //as Haze's own dark regular glass does
            if (ambient.dark) {
                whitePoint(-0.23f)
                contrast(-0.31f)
            }
            fallbackColor(ambient.glass.copy(alpha = 0.88f))
            //Grow on press: the glass swells under the finger, and what is on it with it
            if (grows) pressed { scale(grow) }
        }
    }
    //Where live blur is slow Haze can't refract either: it blurs and fills. Off the turntable the
    //fill alone looks the same (see frosted)
    val (watch, overDeck) = if (slowLiveBlur && behind.atMostDeck()) rememberOverDeck() else null to null
    if (overDeck?.value == false) {
        val m = this
            .then(watch!!)
            .clip(shape)
            .drawBehind { drawRect(fill()) }
            .rim(shape, ambient)
        return if (lit) m.glassBorder(shape, ambient) else m
    }
    //Glass that grows isn't clipped: it draws its own shape, and swells and merges past its bounds.
    //Panels are, so what scrolls on them stays inside
    return this
        .then(watch ?: Modifier)
        .then(if (grows) Modifier else Modifier.clip(shape))
        .hazeGlass(
            input = HazeInput.Sources(LocalHaze.current, behind.selection()),
            style = style,
            interactionSource = interactionSource,
            interactionTransformTarget = GlassTransformTarget.MaterialOnly,
            interactionTransformPivot = GlassTransformPivot.Center,
        )
        .then(if (lit) Modifier.glassBorder(shape, ambient) else Modifier)
}

/**
 *  Frosted glass without the blur: the material's tint a little denser, since nothing behind
 *  is softened. Read while drawing, so the album crossfade only redraws it.
 */
private fun Modifier.tinted(ambient: Ambient, thickness: Thickness): Modifier = drawBehind {
    val surface = ambient.glass
    val (light, dark) = when (thickness) {
        Thickness.UltraThin -> 0.5f to 0.68f
        Thickness.Thin -> 0.72f to 0.78f
        Thickness.Regular -> 0.84f to 0.88f
        Thickness.Thick -> 0.9f to 0.94f
    }
    drawRect(surface.copy(alpha = if (surface.luminance() >= 0.5f) light else dark))
}

/** Frosted glass without the blur, for where what is behind is soft already: the material's own tint */
private fun Modifier.clear(ambient: Ambient, thickness: Thickness): Modifier = drawBehind {
    val surface = ambient.glass
    val (light, dark) = when (thickness) {
        Thickness.UltraThin -> 0.35f to 0.55f
        Thickness.Thin -> 0.6f to 0.65f
        Thickness.Regular -> 0.73f to 0.8f
        Thickness.Thick -> 0.83f to 0.9f
    }
    drawRect(surface.copy(alpha = if (surface.luminance() >= 0.5f) light else dark))
}

/** The faint dark rim Haze gives liquid glass where it can't refract. Draw it inside the surface's clip. */
private fun Modifier.rim(shape: Shape, ambient: Ambient): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    val stroke = Stroke(2.dp.toPx())
    onDrawWithContent {
        drawContent()
        drawPath(path, Color.Black, alpha = if (ambient.dark) 0.14f else 0.07f, style = stroke)
    }
}

/** Progressive blur for a top bar: full strength at the very top, fading out at its lower edge. */
@Composable
fun Modifier.scrollEdgeBlur(behind: HazeSourceSelection = HazeSourceSelection.All): Modifier {
    val effects = LocalEffects.current
    //Smooth: no live blur (callers draw a tinted fade as well). It sits over everything, so with
    //the record turning beneath it was re-blurred every frame the settings page was open.
    if (effects == Effects.Smooth) return this
    val ambient = LocalAmbient.current
    val style = remember(ambient) {
        ambientMaterial(ambient, Thickness.Thin).then {
            mask(
                Brush.verticalGradient(
                    0f to Color.Black,
                    0.6f to Color.Black,
                    1f to Color.Transparent,
                )
            )
        }
    }
    val performance = if (effects == Effects.Balanced) HazePerformanceMode.Performance else HazePerformanceMode.Default
    return hazeBlur(input = HazeInput.Sources(LocalHaze.current, behind), style = style, performanceMode = performance)
}

/**
 *  Makes a floating panel a touch target of its own, so taps on it never fall through to what's
 *  underneath: Compose hands a touch to the topmost sibling with pointer input at that spot.
 *  It must not consume anything: a parent consuming in the main pass cancels every button and
 *  clickable inside the panel (they check for that before reporting a tap).
 */
fun Modifier.blockTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    behind: Behind = Behind.BackdropAndDeck,
    thickness: Thickness = Thickness.Thin,
    contentPadding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .frosted(RoundedCornerShape(26.dp), behind, thickness)
            .padding(contentPadding),
        content = content,
    )
}
