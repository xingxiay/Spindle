package com.spindle.vinyl.ui.theme

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.tween
import android.content.res.Configuration
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.spindle.vinyl.core.ArtPalette
import com.spindle.vinyl.core.Skin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/** Plum and amber: the look when nothing is playing or the art has no colours. */
val DefaultPalette = ArtPalette(
    dominant = 0xFF3B2F4F.toInt(),
    vibrant = 0xFFE0A458.toInt(),
    muted = 0xFF7A6A8F.toInt(),
    darkMuted = 0xFF231C2E.toInt(),
    lightVibrant = 0xFFF3C98B.toInt(),
    onDominant = 0xFFFFFFFF.toInt(),
)

/** The ambient colours for one palette: the album colours plus those derived to keep text readable. */
@Immutable
data class AmbientColors(
    val dominant: Color,
    val vibrant: Color,
    val muted: Color,
    val darkMuted: Color,
    val lightVibrant: Color,
    /** The backdrop's base colour */
    val base: Color,
    /** Accent with at least 4.5:1 contrast on [base] */
    val accent: Color,
    val onAccent: Color,
    /** Main text and icon colour on the backdrop */
    val content: Color,
    val contentVariant: Color,
    /** Fill for glass, before blur */
    val glass: Color,
    /** The lit edge of glass panels, at their top and their bottom */
    val edgeTop: Color,
    val edgeBottom: Color,
    /** A second accent for glows (Neon's cyan); the accent's partner elsewhere */
    val glow: Color,
)

/**
 *  The current look: the skin's colours for the album playing, crossfading between songs and
 *  between skins, plus the colours derived from them that keep text readable whatever the art
 *  looks like. One instance per [look]: each colour is backed by snapshot state that changes
 *  every frame of a crossfade, so read them in draw, layer or Haze style lambdas wherever they
 *  feed drawing; a read in composition recomposes that scope on every frame of the crossfade.
 */
@Stable
class Ambient(val look: LookKey, colors: () -> AmbientColors, arm: () -> ArmFinish = { armFinish(look.skin) }) {
    private val colors by derivedStateOf(colors)
    private val armFinish by derivedStateOf(arm)

    val dark: Boolean get() = look.dark
    val skin: Skin get() = look.skin

    val dominant: Color get() = colors.dominant
    val vibrant: Color get() = colors.vibrant
    val muted: Color get() = colors.muted
    val darkMuted: Color get() = colors.darkMuted
    val lightVibrant: Color get() = colors.lightVibrant
    /** The backdrop's base colour */
    val base: Color get() = colors.base
    /** Accent with at least 4.5:1 contrast on [base] */
    val accent: Color get() = colors.accent
    val onAccent: Color get() = colors.onAccent
    /** Main text and icon colour on the backdrop */
    val content: Color get() = colors.content
    val contentVariant: Color get() = colors.contentVariant
    /** Fill for glass, before blur */
    val glass: Color get() = colors.glass
    val edgeTop: Color get() = colors.edgeTop
    val edgeBottom: Color get() = colors.edgeBottom
    val glow: Color get() = colors.glow
    /** The tonearm's materials; read while drawing */
    val arm: ArmFinish get() = armFinish

    companion object {
        /** A fixed look, e.g. for a preview of a skin that isn't the current one */
        fun fixed(look: LookKey, palette: PaletteColors): Ambient {
            val c = ambientFor(palette, look)
            val a = armFinish(look.skin)
            return Ambient(look, { c }, { a })
        }
    }
}

val LocalAmbient = staticCompositionLocalOf { Ambient.fixed(LookKey(Skin.Album, dark = true), DefaultPalette.toColors()) }

data class PaletteColors(val dominant: Color, val vibrant: Color, val muted: Color, val darkMuted: Color, val lightVibrant: Color)

fun ArtPalette.toColors() = PaletteColors(Color(dominant), Color(vibrant), Color(muted), Color(darkMuted), Color(lightVibrant))

fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return max(la, lb) / min(la, lb)
}

/** Moves the colour towards white or black (whichever is away from [bg]) until it reads well. */
fun Color.ensureContrast(bg: Color, ratio: Float): Color {
    val towards = if (bg.luminance() < 0.4f) Color.White else Color.Black
    var c = this.copy(alpha = 1f)
    var i = 0
    while (contrast(c, bg) < ratio && i < 24) {
        c = lerp(c, towards, 0.08f)
        i++
    }
    return c
}

/** Black or white, whichever is more legible on this colour. */
fun Color.readableOn(): Color = if (contrast(Color.White, this) >= contrast(Color(0xFF111014), this)) Color.White else Color(0xFF111014)

/** The Album skin: everything derived from the art */
fun albumAmbient(p: PaletteColors, dark: Boolean): AmbientColors {
    return if (dark) {
        val base = lerp(p.darkMuted, Color(0xFF070609), 0.72f)
        val accent = lerp(p.vibrant, p.lightVibrant, 0.35f).ensureContrast(base, 4.5f)
        AmbientColors(
            dominant = p.dominant, vibrant = p.vibrant, muted = p.muted, darkMuted = p.darkMuted, lightVibrant = p.lightVibrant,
            base = base,
            accent = accent,
            onAccent = accent.readableOn(),
            content = lerp(Color(0xFFF7F3EE), p.lightVibrant, 0.08f),
            contentVariant = lerp(Color(0xFFF7F3EE), p.lightVibrant, 0.12f).copy(alpha = 0.66f),
            glass = lerp(base, p.dominant, 0.25f),
            edgeTop = Color.White.copy(alpha = 0.22f),
            edgeBottom = Color.White.copy(alpha = 0.04f),
            glow = accent,
        )
    } else {
        val base = lerp(p.lightVibrant, Color(0xFFFBFAF8), 0.86f)
        val accent = lerp(p.vibrant, p.darkMuted, 0.3f).ensureContrast(base, 4.5f)
        AmbientColors(
            dominant = p.dominant, vibrant = p.vibrant, muted = p.muted, darkMuted = p.darkMuted, lightVibrant = p.lightVibrant,
            base = base,
            accent = accent,
            onAccent = accent.readableOn(),
            content = lerp(Color(0xFF16141A), p.darkMuted, 0.15f),
            contentVariant = lerp(Color(0xFF16141A), p.darkMuted, 0.2f).copy(alpha = 0.62f),
            glass = lerp(base, Color.White, 0.5f),
            edgeTop = Color.White.copy(alpha = 0.95f),
            edgeBottom = Color.White.copy(alpha = 0.35f),
            glow = accent,
        )
    }
}

/** The five album colours, each easing towards the current song's */
@Stable
private class AnimatedPalette(initial: PaletteColors) {
    private val dominant = Animatable(initial.dominant)
    private val vibrant = Animatable(initial.vibrant)
    private val muted = Animatable(initial.muted)
    private val darkMuted = Animatable(initial.darkMuted)
    private val lightVibrant = Animatable(initial.lightVibrant)

    val value: PaletteColors
        get() = PaletteColors(dominant.value, vibrant.value, muted.value, darkMuted.value, lightVibrant.value)

    suspend fun animateTo(target: PaletteColors) = coroutineScope {
        val spec = tween<Color>(durationMillis = 1100)
        launch { dominant.animateTo(target.dominant, spec) }
        launch { vibrant.animateTo(target.vibrant, spec) }
        launch { muted.animateTo(target.muted, spec) }
        launch { darkMuted.animateTo(target.darkMuted, spec) }
        launch { lightVibrant.animateTo(target.lightVibrant, spec) }
    }
}

internal val SpindleType = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.015).em),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.005).em),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Medium),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Small caps-like section labels */
val Eyebrow = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.12.em)

/** Tabular figures, so times don't jitter as they count */
val Tabular = TextStyle(fontFeatureSettings = "tnum")

/**
 *  The look of the app: [skin] (light or dark by [albumDark] for the Album skin) in the album's
 *  colours. [LocalAmbient] crossfades with the art and between skins (see [Ambient]); the
 *  Material colour scheme and typography snap to the target, so a song or skin change
 *  recomposes the Material components once rather than on every frame of the crossfade.
 */
@Composable
fun SpindleTheme(palette: ArtPalette?, skin: Skin, albumDark: Boolean, content: @Composable () -> Unit) {
    val target = (palette ?: DefaultPalette).toColors()
    val animated = remember { AnimatedPalette(target) }
    LaunchedEffect(target) { animated.animateTo(target) }
    val look = skin.look(albumDark)
    val blend = remember { LookBlend(look) }
    LaunchedEffect(look) { blend.go(look) }
    val ambient = remember(look) { Ambient(look, { blend.colors(animated.value) }, { blend.arm() }) }

    val scheme = remember(target, look) { colorSchemeFor(ambientFor(target, look), look.dark) }
    val type = remember(skin) { typographyFor(skin) }
    //Haze's liquid glass picks its light or dark tint from the configuration's night flag, so a
    //dark skin on a phone in light mode would get the milky light glass: report the look's night
    //mode instead, and keep the phone's own setting in LocalSystemDark for the theme pickers.
    val system = LocalConfiguration.current
    val systemDark = system.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val config = remember(system, look.dark) {
        Configuration(system).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (look.dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
    }
    CompositionLocalProvider(
        LocalAmbient provides ambient,
        LocalSystemDark provides systemDark,
        LocalConfiguration provides config,
    ) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}

/**
 *  Whether the phone itself is in dark mode. Inside [SpindleTheme] LocalConfiguration (and so
 *  isSystemInDarkTheme) follows the skin instead; read this where the phone's setting matters.
 */
val LocalSystemDark = compositionLocalOf { false }

/** A fixed [look] for previews: the same tokens as the app, without any animation. */
@Composable
fun PreviewTheme(look: LookKey, palette: PaletteColors, content: @Composable () -> Unit) {
    val ambient = remember(look, palette) { Ambient.fixed(look, palette) }
    CompositionLocalProvider(LocalAmbient provides ambient, content = content)
}

private fun colorSchemeFor(ambient: AmbientColors, dark: Boolean): ColorScheme {
    val surface = ambient.glass
    return if (dark) {
        darkColorScheme(
            primary = ambient.accent,
            onPrimary = ambient.onAccent,
            primaryContainer = ambient.accent.copy(alpha = 0.24f).compositeOver(ambient.base),
            onPrimaryContainer = ambient.content,
            secondary = ambient.lightVibrant.ensureContrast(ambient.base, 3f),
            tertiary = ambient.muted.ensureContrast(ambient.base, 3f),
            background = ambient.base,
            onBackground = ambient.content,
            surface = surface,
            onSurface = ambient.content,
            surfaceVariant = lerp(surface, Color.White, 0.08f),
            onSurfaceVariant = ambient.contentVariant.copy(alpha = 1f).let { lerp(it, ambient.base, 0.3f) },
            surfaceContainerHigh = lerp(surface, Color.White, 0.06f),
            outline = ambient.content.copy(alpha = 0.3f),
            outlineVariant = ambient.content.copy(alpha = 0.14f),
        )
    } else {
        lightColorScheme(
            primary = ambient.accent,
            onPrimary = ambient.onAccent,
            primaryContainer = ambient.accent.copy(alpha = 0.16f).compositeOver(ambient.base),
            onPrimaryContainer = ambient.content,
            secondary = ambient.darkMuted.ensureContrast(ambient.base, 3f),
            tertiary = ambient.muted.ensureContrast(ambient.base, 3f),
            background = ambient.base,
            onBackground = ambient.content,
            surface = surface,
            onSurface = ambient.content,
            surfaceVariant = lerp(surface, Color.Black, 0.05f),
            onSurfaceVariant = lerp(ambient.content, ambient.base, 0.3f),
            surfaceContainerHigh = lerp(surface, Color.Black, 0.04f),
            outline = ambient.content.copy(alpha = 0.3f),
            outlineVariant = ambient.content.copy(alpha = 0.12f),
        )
    }
}
