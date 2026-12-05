package com.spindle.vinyl.widget

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.spindle.vinyl.core.ArtPalette
import com.spindle.vinyl.core.ThemeMode

/** Album-tinted colours for the widget and notification, with guaranteed contrast. */
object SurfaceColors {
    /** The colour the surfaces are tinted with: the art's vibrant swatch, else Spindle's amber. */
    fun seed(palette: ArtPalette?): Int =
        listOfNotNull(palette?.vibrant, palette?.dominant).firstOrNull { Color.alpha(it) > 0 }
            ?.let { ColorUtils.setAlphaComponent(it, 255) } ?: VinylArt.BRAND

    /** Black-ish or white, whichever reads better on [color]. */
    fun onColor(color: Int): Int =
        if (ColorUtils.calculateContrast(Color.WHITE, color) >= ColorUtils.calculateContrast(INK, color)) Color.WHITE else INK

    /**
     *  A filled accent that works on both light and dark notification shades: the seed pulled to a
     *  medium lightness (greys stay grey), so it is distinct on either background; its icon colour
     *  comes from [onColor].
     */
    fun notificationAccent(palette: ArtPalette?): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(seed(palette), hsl)
        if (hsl[1] > 0.08f) hsl[1] = hsl[1].coerceAtLeast(0.38f)
        hsl[2] = hsl[2].coerceIn(0.40f, 0.58f)
        return ColorUtils.HSLToColor(hsl)
    }

    /** Day and night colours of the widget. */
    data class Scheme(
        val background: Pair<Int, Int>,
        val content: Pair<Int, Int>,
        val contentVariant: Pair<Int, Int>,
        val disabled: Pair<Int, Int>,
        val accent: Pair<Int, Int>,
        val onAccent: Pair<Int, Int>,
    )

    /**
     *  A soft card tinted by the album: a near-white / near-black background with a hint of the seed,
     *  neutral text (>= 4.5 : 1) and an accent nudged until it has >= 3 : 1 against the background.
     *  [themeMode] Light/Dark pins the widget to that look regardless of the system.
     */
    fun widgetScheme(palette: ArtPalette?, themeMode: ThemeMode): Scheme {
        val seed = seed(palette)
        val bgDay = ColorUtils.blendARGB(seed, 0xFFFAF8F7.toInt(), 0.90f)
        val bgNight = ColorUtils.blendARGB(seed, 0xFF0E0D12.toInt(), 0.84f)
        val fgDay = ensureContrast(INK, bgDay, 7.0, Color.BLACK)
        val fgNight = ensureContrast(0xFFF5F2F7.toInt(), bgNight, 7.0, Color.WHITE)
        val fg2Day = ensureContrast(0xFF5B5660.toInt(), bgDay, 4.5, Color.BLACK)
        val fg2Night = ensureContrast(0xFFB8B2BD.toInt(), bgNight, 4.5, Color.WHITE)
        val accentDay = ensureContrast(seed, bgDay, 3.0, Color.BLACK)
        val accentNight = ensureContrast(seed, bgNight, 3.0, Color.WHITE)

        fun pair(day: Int, night: Int) = when (themeMode) {
            ThemeMode.System -> day to night
            ThemeMode.Light -> day to day
            ThemeMode.Dark -> night to night
        }
        return Scheme(
            background = pair(bgDay, bgNight),
            content = pair(fgDay, fgNight),
            contentVariant = pair(fg2Day, fg2Night),
            disabled = pair(ColorUtils.blendARGB(fg2Day, bgDay, 0.55f), ColorUtils.blendARGB(fg2Night, bgNight, 0.55f)),
            accent = pair(accentDay, accentNight),
            onAccent = pair(onColor(accentDay), onColor(accentNight)),
        )
    }

    private const val INK = 0xFF1C1A1F.toInt()

    /** Moves [color] towards [towards] in small steps until it reaches [min] contrast on [background]. */
    private fun ensureContrast(color: Int, background: Int, min: Double, towards: Int): Int {
        var c = ColorUtils.setAlphaComponent(color, 255)
        var steps = 0
        while (ColorUtils.calculateContrast(c, background) < min && steps++ < 20) {
            c = ColorUtils.blendARGB(c, towards, 0.1f)
        }
        return c
    }
}
