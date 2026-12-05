package com.spindle.vinyl.ui.theme

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.spindle.vinyl.R
import com.spindle.vinyl.core.Skin

/** A skin as it is actually shown: Album is light or dark by [com.spindle.vinyl.core.ThemeMode], the others are fixed. */
@Immutable
data class LookKey(val skin: Skin, val dark: Boolean)

/** Whether a skin is a dark look; Album follows the theme mode ([albumDark]). */
fun Skin.isDark(albumDark: Boolean): Boolean = when (this) {
    Skin.Album -> albumDark
    Skin.Ivory -> false
    Skin.Noir, Skin.Walnut, Skin.Aurora, Skin.Neon -> true
}

fun Skin.look(albumDark: Boolean) = LookKey(this, isDark(albumDark))

@get:StringRes
val Skin.title: Int
    get() = when (this) {
        Skin.Album -> R.string.ui_skin_album
        Skin.Noir -> R.string.ui_skin_noir
        Skin.Walnut -> R.string.ui_skin_walnut
        Skin.Ivory -> R.string.ui_skin_ivory
        Skin.Aurora -> R.string.ui_skin_aurora
        Skin.Neon -> R.string.ui_skin_neon
    }

@get:StringRes
val Skin.blurb: Int
    get() = when (this) {
        Skin.Album -> R.string.ui_skin_album_desc
        Skin.Noir -> R.string.ui_skin_noir_desc
        Skin.Walnut -> R.string.ui_skin_walnut_desc
        Skin.Ivory -> R.string.ui_skin_ivory_desc
        Skin.Aurora -> R.string.ui_skin_aurora_desc
        Skin.Neon -> R.string.ui_skin_neon_desc
    }

/**
 *  The colours of a look for one album palette. Every fixed skin has its own text and glass
 *  colours (so contrast never depends on the art); the album only nudges their accent, and the
 *  accent is then pushed until it reads at 4.5:1 on the skin's base.
 */
fun ambientFor(p: PaletteColors, look: LookKey): AmbientColors = when (look.skin) {
    Skin.Album -> albumAmbient(p, look.dark)
    Skin.Noir -> fixedAmbient(
        p,
        dark = true,
        base = Color(0xFF08080A),
        content = Color(0xFFF4F4F6),
        accent = lerp(Color(0xFFD4D7DE), p.lightVibrant, 0.1f),
        glass = Color(0xFF1B1C20),
        edgeTop = Color.White.copy(alpha = 0.26f),
        edgeBottom = Color.White.copy(alpha = 0.05f),
        glow = Color(0xFFE6E8EE),
    )
    Skin.Walnut -> fixedAmbient(
        p,
        dark = true,
        base = Color(0xFF1B120C),
        content = Color(0xFFF7EBD8),
        accent = lerp(Color(0xFFE0AE62), p.vibrant, 0.12f),
        glass = Color(0xFF3B281B),
        edgeTop = Color(0xFFFFE2B0).copy(alpha = 0.3f),
        edgeBottom = Color(0xFFFFE2B0).copy(alpha = 0.05f),
        glow = Color(0xFFF0C27A),
    )
    Skin.Ivory -> fixedAmbient(
        p,
        dark = false,
        base = Color(0xFFF4EFE6),
        content = Color(0xFF1A1712),
        accent = lerp(Color(0xFFA8432F), p.darkMuted, 0.15f),
        glass = Color(0xFFFFFCF5),
        edgeTop = Color.White.copy(alpha = 0.95f),
        //A hairline of ink at the bottom edge: paper casting the faintest shadow
        edgeBottom = Color(0xFF1A1712).copy(alpha = 0.1f),
        glow = Color(0xFFA8432F),
    )
    Skin.Aurora -> fixedAmbient(
        p,
        dark = true,
        base = Color(0xFF070B18),
        content = Color(0xFFF1F5FF),
        accent = lerp(Color(0xFF6EF3C0), p.lightVibrant, 0.1f),
        glass = Color(0xFF12203A),
        edgeTop = Color(0xFFCFFFF0).copy(alpha = 0.32f),
        edgeBottom = Color(0xFFB9A8FF).copy(alpha = 0.08f),
        glow = Color(0xFF9B87FF),
    )
    Skin.Neon -> fixedAmbient(
        p,
        dark = true,
        base = Color(0xFF0C0717),
        content = Color(0xFFFFF5FF),
        accent = lerp(Color(0xFFFF4FD8), p.vibrant, 0.06f),
        glass = Color(0xFF1B1030),
        edgeTop = NeonPink.copy(alpha = 0.9f),
        edgeBottom = NeonCyan.copy(alpha = 0.7f),
        glow = NeonCyan,
    )
}

val NeonPink = Color(0xFFFF4FD8)
val NeonCyan = Color(0xFF3EE6FF)

private fun fixedAmbient(
    p: PaletteColors,
    dark: Boolean,
    base: Color,
    content: Color,
    accent: Color,
    glass: Color,
    edgeTop: Color,
    edgeBottom: Color,
    glow: Color,
): AmbientColors {
    val a = accent.ensureContrast(base, 4.5f)
    return AmbientColors(
        dominant = p.dominant, vibrant = p.vibrant, muted = p.muted, darkMuted = p.darkMuted, lightVibrant = p.lightVibrant,
        base = base,
        accent = a,
        onAccent = a.readableOn(),
        content = content,
        contentVariant = content.copy(alpha = if (dark) 0.68f else 0.66f),
        glass = glass,
        edgeTop = edgeTop,
        edgeBottom = edgeBottom,
        glow = glow,
    )
}

/**
 *  The tonearm's materials. Lists are gradient stops: [tube] across the tube's width, [base] round
 *  the pivot plinth, [cap] the gimbal cap, [counterweight] down it, [headshell] down it, [post] the rest.
 */
@Immutable
data class ArmFinish(
    val tube: List<Color>,
    val base: List<Color>,
    val bearing: Color,
    val cap: List<Color>,
    val counterweight: List<Color>,
    val headshell: List<Color>,
    /** The stripe on the cartridge */
    val accent: Color,
    val fingerLift: Color,
    val post: List<Color>,
)

private fun c(vararg argb: Long) = argb.map { Color(it) }

fun armFinish(skin: Skin): ArmFinish = when (skin) {
    //Turned aluminium
    Skin.Album -> ArmFinish(
        tube = c(0xFF6B6D73, 0xFFF4F5F7, 0xFFB5B7BD, 0xFF55575D),
        base = c(0xFFB9BBC0, 0xFF6E7076, 0xFFE9EAEE, 0xFF7A7C82),
        bearing = Color(0xFF2A2B2F),
        cap = c(0xFFF2F3F5, 0xFF8C8E94, 0xFF3C3D41),
        counterweight = c(0xFF2B2C30, 0xFF6A6C72, 0xFF3A3B40, 0xFF151518),
        headshell = c(0xFF3B3C41, 0xFF1B1C1F),
        accent = Color(0xFFD94A38),
        fingerLift = Color(0xFFC9CBD0),
        post = c(0xFF55575C, 0xFF202124),
    )
    //Black chrome with a silver stripe
    Skin.Noir -> ArmFinish(
        tube = c(0xFF1C1D20, 0xFFC8CAD0, 0xFF4A4C52, 0xFF0E0E10),
        base = c(0xFF3A3B40, 0xFF141416, 0xFF8A8C92, 0xFF1E1F22),
        bearing = Color(0xFF0B0B0C),
        cap = c(0xFFD9DBE0, 0xFF55575C, 0xFF151517),
        counterweight = c(0xFF111113, 0xFF4A4B50, 0xFF202124, 0xFF08080A),
        headshell = c(0xFF26272B, 0xFF0E0E10),
        accent = Color(0xFFE8E9ED),
        fingerLift = Color(0xFF9A9CA2),
        post = c(0xFF2A2B2F, 0xFF0E0E10),
    )
    //Polished brass, a bronze counterweight
    Skin.Walnut -> ArmFinish(
        tube = c(0xFF6E4E1C, 0xFFFFE6A8, 0xFFC9A050, 0xFF5A3E14),
        base = c(0xFFD8B46A, 0xFF7A5826, 0xFFF6DFA0, 0xFF8F6A2E),
        bearing = Color(0xFF2A1C10),
        cap = c(0xFFFFF1C8, 0xFFB88E45, 0xFF5A3E14),
        counterweight = c(0xFF2A1E14, 0xFF6A5034, 0xFF3A2A1C, 0xFF150E08),
        headshell = c(0xFF3A2A1C, 0xFF1A120B),
        accent = Color(0xFFC0392B),
        fingerLift = Color(0xFFE8C77E),
        post = c(0xFF6A4A22, 0xFF2A1C10),
    )
    //Satin white with an ink-black headshell
    Skin.Ivory -> ArmFinish(
        tube = c(0xFF9EA0A6, 0xFFFFFFFF, 0xFFDADBDF, 0xFF8A8C92),
        base = c(0xFFEFEDE8, 0xFFB7B4AE, 0xFFFFFFFF, 0xFFC9C6C0),
        bearing = Color(0xFF2B2B2E),
        cap = c(0xFFFFFFFF, 0xFFC8C9CE, 0xFF7A7C82),
        counterweight = c(0xFFD9D7D2, 0xFFF7F6F2, 0xFFC2C0BA, 0xFF8F8D88),
        headshell = c(0xFF2A2A2D, 0xFF121214),
        accent = Color(0xFFA8432F),
        fingerLift = Color(0xFFB5B7BC),
        post = c(0xFFCFCBC4, 0xFF8F8B85),
    )
    //Cool satin silver, an aurora-green stripe
    Skin.Aurora -> ArmFinish(
        tube = c(0xFF5C6A80, 0xFFEAF6FF, 0xFFA9B8CC, 0xFF46526A),
        base = c(0xFFAFC0D6, 0xFF5E6E86, 0xFFE6F3FF, 0xFF6E7E98),
        bearing = Color(0xFF1A2234),
        cap = c(0xFFF2FAFF, 0xFF8EA0B8, 0xFF34405A),
        counterweight = c(0xFF222B3C, 0xFF5C6A82, 0xFF2E3A50, 0xFF101624),
        headshell = c(0xFF2E3A50, 0xFF141A28),
        accent = Color(0xFF4FF0B0),
        fingerLift = Color(0xFFC6D4E6),
        post = c(0xFF4A5870, 0xFF1A2234),
    )
    //Dark violet chrome catching pink light, a cyan stripe
    Skin.Neon -> ArmFinish(
        tube = c(0xFF2A1A3A, 0xFFFF8BE6, 0xFF7A4C9A, 0xFF1A0F28),
        base = c(0xFF5A3A7A, 0xFF1E1230, 0xFFC07AE0, 0xFF2E1C48),
        bearing = Color(0xFF120A1E),
        cap = c(0xFFFFD6F6, 0xFFA04CC0, 0xFF2A1440),
        counterweight = c(0xFF1A1028, 0xFF4A2C6A, 0xFF2A1A40, 0xFF0C0614),
        headshell = c(0xFF2A1A3A, 0xFF120A1E),
        accent = NeonCyan,
        fingerLift = Color(0xFFFF8BE6),
        post = c(0xFF3A2456, 0xFF140A22),
    )
}

private fun List<Color>.mix(other: List<Color>, t: Float) = mapIndexed { i, col -> lerp(col, other[i], t) }

fun lerp(a: ArmFinish, b: ArmFinish, t: Float): ArmFinish = if (t <= 0f) a else if (t >= 1f) b else ArmFinish(
    tube = a.tube.mix(b.tube, t),
    base = a.base.mix(b.base, t),
    bearing = lerp(a.bearing, b.bearing, t),
    cap = a.cap.mix(b.cap, t),
    counterweight = a.counterweight.mix(b.counterweight, t),
    headshell = a.headshell.mix(b.headshell, t),
    accent = lerp(a.accent, b.accent, t),
    fingerLift = lerp(a.fingerLift, b.fingerLift, t),
    post = a.post.mix(b.post, t),
)

fun lerp(a: AmbientColors, b: AmbientColors, t: Float): AmbientColors = if (t <= 0f) a else if (t >= 1f) b else AmbientColors(
    dominant = lerp(a.dominant, b.dominant, t),
    vibrant = lerp(a.vibrant, b.vibrant, t),
    muted = lerp(a.muted, b.muted, t),
    darkMuted = lerp(a.darkMuted, b.darkMuted, t),
    lightVibrant = lerp(a.lightVibrant, b.lightVibrant, t),
    base = lerp(a.base, b.base, t),
    accent = lerp(a.accent, b.accent, t),
    onAccent = lerp(a.onAccent, b.onAccent, t),
    content = lerp(a.content, b.content, t),
    contentVariant = lerp(a.contentVariant, b.contentVariant, t),
    glass = lerp(a.glass, b.glass, t),
    edgeTop = lerp(a.edgeTop, b.edgeTop, t),
    edgeBottom = lerp(a.edgeBottom, b.edgeBottom, t),
    glow = lerp(a.glow, b.glow, t),
)

/**
 *  Moves between two looks: colours and the arm's finish blend over [DURATION] ms. A switch made
 *  mid-blend starts from the look it was heading to (a rare, small jump).
 */
@Stable
internal class LookBlend(initial: LookKey) {
    var from by mutableStateOf(initial)
        private set
    var to by mutableStateOf(initial)
        private set
    val progress = Animatable(1f)

    suspend fun go(target: LookKey) {
        if (target == to) return
        from = to
        to = target
        progress.snapTo(0f)
        progress.animateTo(1f, tween(DURATION, easing = FastOutSlowInEasing))
    }

    fun colors(p: PaletteColors): AmbientColors {
        val t = progress.value
        val b = ambientFor(p, to)
        return if (t >= 1f) b else lerp(ambientFor(p, from), b, t)
    }

    fun arm(): ArmFinish {
        val t = progress.value
        val b = armFinish(to.skin)
        return if (t >= 1f) b else lerp(armFinish(from.skin), b, t)
    }

    companion object {
        const val DURATION = 650
    }
}

private val BaseType = Typography()

/** Typography per skin: the weight and voice of the type is part of each look. */
fun typographyFor(skin: Skin): Typography = when (skin) {
    Skin.Album -> SpindleType
    //Crisp, a little lighter, tight tracking
    Skin.Noir -> BaseType.tuned(FontWeight.Medium, FontWeight.Normal, display = (-0.025).em, title = (-0.01).em, label = 0.02.em)
    //Warm serif titles, like the badge on a vintage receiver
    Skin.Walnut -> BaseType.tuned(FontWeight.SemiBold, FontWeight.Medium, display = (-0.01).em, title = 0.em, label = 0.03.em, family = FontFamily.Serif)
    //Airy: light headlines, plain titles
    Skin.Ivory -> BaseType.tuned(FontWeight.Light, FontWeight.Normal, display = (-0.02).em, title = 0.em, label = 0.01.em)
    Skin.Aurora -> BaseType.tuned(FontWeight.Medium, FontWeight.Medium, display = (-0.015).em, title = (-0.005).em, label = 0.01.em)
    //Bold and widely tracked
    Skin.Neon -> BaseType.tuned(FontWeight.Bold, FontWeight.SemiBold, display = 0.01.em, title = 0.02.em, label = 0.08.em)
}

private fun Typography.tuned(
    headline: FontWeight,
    titleWeight: FontWeight,
    display: androidx.compose.ui.unit.TextUnit,
    title: androidx.compose.ui.unit.TextUnit,
    label: androidx.compose.ui.unit.TextUnit,
    family: FontFamily? = null,
): Typography {
    fun TextStyle.h() = copy(fontWeight = headline, letterSpacing = display, fontFamily = family ?: fontFamily)
    fun TextStyle.t(w: FontWeight = titleWeight) = copy(fontWeight = w, letterSpacing = title, fontFamily = family ?: fontFamily)
    return copy(
        displaySmall = displaySmall.h(),
        headlineMedium = headlineMedium.h(),
        headlineSmall = headlineSmall.h(),
        titleLarge = titleLarge.t(),
        titleMedium = titleMedium.t(),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = label),
    )
}
