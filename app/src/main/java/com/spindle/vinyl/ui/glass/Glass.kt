package com.spindle.vinyl.ui.glass

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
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
import dev.chrisbanes.haze.glass.hazeGlass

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

val LocalHaze = staticCompositionLocalOf<HazeState> { error("No HazeState provided") }

/**
 *  The effects level from settings, resolved (never Auto). Every blurred panel is re-blurred
 *  each frame while the record turns, which a big Android 12 tablet can't keep up with, so the
 *  lower levels tint the glass instead.
 */
val LocalEffects = staticCompositionLocalOf { Effects.Quality }

/** Which sources a glass surface may blur. [All] includes the settings list, for sheets over Settings. */
enum class Behind { Backdrop, BackdropAndDeck, Everything, All }

private val backdropOnly: HazeSourceSelection = HazeSourceSelection.All.where { it.key == BACKDROP_KEY }
private val underContent: HazeSourceSelection = HazeSourceSelection.All.where { it.key == BACKDROP_KEY || it.key == DECK_KEY }
private val wholePlayer: HazeSourceSelection = HazeSourceSelection.All.where { it.key == BACKDROP_KEY || it.key == DECK_KEY || it.key == CONTENT_KEY }
val settingsOnly: HazeSourceSelection = HazeSourceSelection.All.where { it.key == SETTINGS_KEY }

private fun Behind.selection() = when (this) {
    Behind.Backdrop -> backdropOnly
    Behind.BackdropAndDeck -> underContent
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
    //Tint alpha over light surfaces and over dark ones, as in HazeMaterials
    val (light, dark) = when (thickness) {
        Thickness.UltraThin -> 0.35f to 0.55f
        Thickness.Thin -> 0.6f to 0.65f
        Thickness.Regular -> 0.73f to 0.8f
        Thickness.Thick -> 0.83f to 0.9f
    }
    return HazeBlurStyle {
        val surface = ambient.glass
        blurRadius(24.dp)
        backgroundColor(surface)
        colorEffects(listOf(HazeColorEffect.tint(surface.copy(alpha = if (surface.luminance() >= 0.5f) light else dark))))
    }
}

/** A frosted glass panel: a live blur of what is behind it, a tint of the album colour, a fine lit edge. */
@Composable
fun Modifier.frosted(
    shape: Shape,
    behind: Behind = Behind.BackdropAndDeck,
    thickness: Thickness = Thickness.Thin,
    edge: Boolean = true,
): Modifier {
    val ambient = LocalAmbient.current
    val style = remember(ambient, thickness) { ambientMaterial(ambient, thickness) }
    val effects = LocalEffects.current
    val m = if (effects == Effects.Smooth) {
        this.clip(shape).tinted(ambient, thickness)
    } else {
        val input = HazeInput.Sources(LocalHaze.current, behind.selection())
        //Balanced: a quarter-resolution input, which a 24 dp blur hides
        val performance = if (effects == Effects.Balanced) HazePerformanceMode.Performance else HazePerformanceMode.Default
        this.clip(shape).hazeBlur(input = input, style = style, performanceMode = performance)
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
): Modifier {
    val ambient = LocalAmbient.current
    //Balanced and Smooth: the small liquid-glass controls are tinted
    if (LocalEffects.current != Effects.Quality) {
        //The colour Haze itself falls back to where it can't refract
        val m = this
            .clip(RoundedCornerShape(radius))
            .drawBehind { drawRect(body?.invoke() ?: ambient.glass.copy(alpha = 0.88f)) }
        return if (ambient.skin == Skin.Neon) m.glassBorder(RoundedCornerShape(radius), ambient) else m
    }
    val style = remember(ambient, radius, body) {
        val shape = ContinuousRoundedCornerShape(radius)
        GlassStyle.regular.then {
            shape(shape)
            backgroundColor(body?.invoke() ?: ambient.glass.copy(alpha = if (ambient.dark) 0.28f else 0.36f))
            fallbackColor(ambient.glass.copy(alpha = 0.88f))
        }
    }
    return this
        .clip(RoundedCornerShape(radius))
        .hazeGlass(
            input = HazeInput.Sources(LocalHaze.current, behind.selection()),
            style = style,
            interactionSource = interactionSource,
        )
        //Neon lights the rim of every glass surface
        .then(if (ambient.skin == Skin.Neon) Modifier.glassBorder(RoundedCornerShape(radius), ambient) else Modifier)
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
