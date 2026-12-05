package com.spindle.vinyl.floating

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.spindle.vinyl.core.ArtPalette
import com.spindle.vinyl.core.FloatingColor
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.ui.theme.DefaultPalette
import com.spindle.vinyl.ui.theme.LookKey
import com.spindle.vinyl.ui.theme.ambientFor
import com.spindle.vinyl.ui.theme.ensureContrast
import com.spindle.vinyl.ui.theme.isDark
import com.spindle.vinyl.ui.theme.toColors

/**
 *  Colours of the floating lyrics, shared by the overlay and its preview in settings. The words are
 *  always light, on dark glass or a dark halo, so they read over light and dark screens alike.
 */
object FloatingColors {
    /** What the light text is measured against: the darkest the glass or halo behind it gets */
    private val Ink = Color(0xFF15131A)

    /** ARGB of the words for [choice], from the album's [palette] and the app's [skin]. */
    fun text(choice: FloatingColor, palette: ArtPalette?, skin: Skin): Int {
        val p = (palette ?: DefaultPalette).toColors()
        val color = when (choice) {
            FloatingColor.Album -> lerp(Color.White, p.lightVibrant, 0.32f).ensureContrast(Ink, 8f)
            FloatingColor.White -> Color(0xFFFCFBFA)
            //The skin's accent as on its dark look; Ivory's ink-red is lifted until it reads on the glass
            FloatingColor.Accent -> ambientFor(p, LookKey(skin, skin.isDark(albumDark = true))).accent.ensureContrast(Ink, 5f)
        }
        return color.toArgb()
    }

    /** ARGB of the glass behind the words, opaque: a deep shade of the album's colours ([background] sets its alpha). */
    fun panel(palette: ArtPalette?): Int {
        val p = (palette ?: DefaultPalette).toColors()
        return lerp(p.darkMuted, Ink, 0.55f).toArgb()
    }
}
