package com.spindle.vinyl.ui.player

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.NeonCyan
import com.spindle.vinyl.ui.theme.NeonPink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 *  The room for the current skin; switching skins crossfades one room into the next. Only Album,
 *  Aurora and Neon move, and only while [drifting] (the music plays); the rest are still images
 *  that cost nothing after their first frame.
 */
@Composable
fun SkinBackdrop(skin: Skin, art: Bitmap?, artKey: String?, strength: Float, drifting: Boolean, modifier: Modifier = Modifier) {
    Crossfade(skin, modifier, tween(700), label = "skinBackdrop") { s ->
        SkinRoom(s, art, artKey, strength, drifting, Modifier.fillMaxSize())
    }
}

/** One skin's room, also used (still) in the skin previews in Settings */
@Composable
fun SkinRoom(skin: Skin, art: Bitmap?, artKey: String?, strength: Float, drifting: Boolean, modifier: Modifier = Modifier) {
    when (skin) {
        Skin.Album -> AmbientBackdrop(art, artKey, strength, drifting, modifier)
        Skin.Noir -> NoirRoom(art, artKey, strength, modifier)
        Skin.Walnut -> WalnutRoom(strength, modifier)
        Skin.Ivory -> IvoryRoom(strength, modifier)
        Skin.Aurora -> AuroraRoom(strength, drifting, modifier)
        Skin.Neon -> NeonRoom(strength, drifting, modifier)
    }
}

@Composable
private fun rememberSoftArt(art: Bitmap?, artKey: String?): State<ImageBitmap?> =
    produceState<ImageBitmap?>(null, artKey, art) {
        value = if (art == null) null else withContext(Dispatchers.Default) { softCopy(art) }
    }

/** Grain and a vignette over a room */
private fun Modifier.finish(grainAlpha: Float, vignette: Color, reach: Float = 0.75f): Modifier = drawWithCache {
    val grain = grainBrush()
    val v = Brush.radialGradient(0.45f to Color.Transparent, 1f to vignette, center = size.center, radius = size.maxDimension * reach)
    onDrawBehind {
        drawRect(grain, alpha = grainAlpha)
        drawRect(v)
    }
}

/** Deep black, a soft spotlight from above, the art as a faint grey memory */
@Composable
private fun NoirRoom(art: Bitmap?, artKey: String?, strength: Float, modifier: Modifier) {
    val soft by rememberSoftArt(art, artKey)
    Box(modifier) {
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val base = Brush.verticalGradient(listOf(Color(0xFF0B0B0D), Color(0xFF060607), Color(0xFF0A0A0C)))
                    val spot = Brush.radialGradient(
                        0f to Color.White.copy(alpha = 0.13f * strength),
                        0.45f to Color.White.copy(alpha = 0.05f * strength),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.5f, -size.height * 0.05f),
                        radius = size.height * 0.75f,
                    )
                    onDrawBehind {
                        drawRect(base)
                        //An oval pool of light, wider than tall
                        scale(1.4f, 1f, Offset(size.width * 0.5f, 0f)) { drawRect(spot) }
                    }
                }
        )
        Crossfade(soft, animationSpec = tween(1400), label = "noirArt") { image ->
            if (image != null && strength > 0f) {
                val mono = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    colorFilter = mono,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.6f
                            scaleY = 1.6f
                            alpha = 0.2f * strength
                        },
                )
            }
        }
        Spacer(Modifier.fillMaxSize().finish(0.08f, Color.Black.copy(alpha = 0.7f)))
    }
}

/** A warm room lit by a lamp: deep brown, amber light pooling from the top left */
@Composable
private fun WalnutRoom(strength: Float, modifier: Modifier) {
    val ambient = LocalAmbient.current
    Spacer(
        modifier
            .drawWithCache {
                val base = Brush.verticalGradient(listOf(Color(0xFF26170D), Color(0xFF1B110A), Color(0xFF120B06)))
                val lamp = Brush.radialGradient(
                    0f to Color(0xFFFFB766).copy(alpha = 0.24f * strength),
                    0.5f to Color(0xFFFF9A40).copy(alpha = 0.08f * strength),
                    1f to Color.Transparent,
                    center = Offset(size.width * 0.12f, size.height * 0.04f),
                    radius = size.maxDimension * 0.8f,
                )
                //The album's colour, just warming the far corner
                val glow = Brush.radialGradient(
                    listOf(lerp(Color(0xFFE0AE62), ambient.vibrant, 0.3f).copy(alpha = 0.1f * strength), Color.Transparent),
                    center = Offset(size.width * 0.92f, size.height * 0.78f),
                    radius = size.maxDimension * 0.55f,
                )
                onDrawBehind {
                    drawRect(base)
                    drawRect(lamp)
                    drawRect(glow)
                }
            }
            .finish(0.09f, Color.Black.copy(alpha = 0.6f))
    )
}

/** Cream paper: a wash of the album's lightest colour at the top, fibres, a soft edge */
@Composable
private fun IvoryRoom(strength: Float, modifier: Modifier) {
    val ambient = LocalAmbient.current
    Spacer(
        modifier
            .drawWithCache {
                val base = Brush.verticalGradient(listOf(Color(0xFFF7F3EB), Color(0xFFF3EEE4), Color(0xFFECE5D8)))
                val wash = Brush.radialGradient(
                    listOf(lerp(Color(0xFFF3E3C8), ambient.lightVibrant, 0.5f).copy(alpha = 0.45f * strength), Color.Transparent),
                    center = Offset(size.width * 0.3f, 0f),
                    radius = size.maxDimension * 0.7f,
                )
                val warm = Brush.radialGradient(
                    listOf(Color(0xFFFFFFFF).copy(alpha = 0.7f * strength), Color.Transparent),
                    center = Offset(size.width * 0.75f, size.height * 0.35f),
                    radius = size.maxDimension * 0.5f,
                )
                onDrawBehind {
                    drawRect(base)
                    drawRect(wash)
                    drawRect(warm)
                }
            }
            .finish(0.045f, Color(0xFF6B5A42).copy(alpha = 0.12f), reach = 0.85f)
    )
}

/** Curtains of northern light over a night sky, drifting while the music plays */
@Composable
private fun AuroraRoom(strength: Float, drifting: Boolean, modifier: Modifier) {
    val ambient = LocalAmbient.current
    val phaseState = rememberDriftPhase(strength > 0f && drifting, 48_000)
    val phase = { phaseState.value }
    Box(modifier) {
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val sky = Brush.verticalGradient(
                        0f to Color(0xFF040814), 0.5f to Color(0xFF09132A), 1f to Color(0xFF060A16),
                    )
                    val stars = stars(70, 0.55f)
                    onDrawBehind {
                        drawRect(sky)
                        stars.forEach { (o, r, a) -> drawCircle(Color.White, r * size.minDimension, Offset(o.x * size.width, o.y * size.height), alpha = a) }
                    }
                }
        )
        if (strength > 0f) {
            val a = strength
            //Each ribbon: an elongated glow, bright at its lower edge, swaying and breathing
            Ribbon(phase, { Color(0xFF2EF2A0) }, 0.55f * a, 0.32f, 0.2f, 1.5f, 0.44f, -14f) { p -> RibbonMotion(0.07f * sin(p), 0.02f * cos(p * 2f), 4f * sin(p + 0.5f), 1f + 0.18f * sin(p * 2f + 1f)) }
            Ribbon(phase, { Color(0xFF1FC8E0) }, 0.42f * a, 0.7f, 0.28f, 1.3f, 0.36f, 12f) { p -> RibbonMotion(0.06f * cos(p + 1.4f), 0.025f * sin(p), -5f * sin(p + 2f), 1f + 0.2f * cos(p * 2f)) }
            Ribbon(phase, { lerp(Color(0xFF8B5CF6), ambient.vibrant, 0.3f) }, 0.4f * a, 0.5f, 0.1f, 1.6f, 0.4f, -4f) { p -> RibbonMotion(0.08f * sin(p + 2.4f), 0.02f * sin(p * 2f), 3f * cos(p), 1f + 0.15f * sin(p + 3f)) }
            Ribbon(phase, { Color(0xFFE14BD8) }, 0.22f * a, 0.86f, 0.08f, 0.9f, 0.3f, 18f) { p -> RibbonMotion(0.05f * sin(p + 4f), 0.015f * cos(p), 4f * sin(p * 2f), 1f + 0.25f * sin(p + 1.7f)) }
        }
        //Keep the lower half calm and dark enough for text
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val scrim = Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xFF050814).copy(alpha = 0.65f))
                    onDrawBehind { drawRect(scrim) }
                }
                .finish(0.06f, Color.Black.copy(alpha = 0.55f))
        )
    }
}

private class RibbonMotion(val dx: Float, val dy: Float, val rotation: Float, val stretch: Float)

/** An aurora ribbon centred at ([cx], [cy]) (fractions), [w] × [h] of the width, tilted [tilt]°. Moves as a layer only. */
@Composable
private fun Ribbon(phase: () -> Float, colour: () -> Color, alpha: Float, cx: Float, cy: Float, w: Float, h: Float, tilt: Float, motion: (Float) -> RibbonMotion) {
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val m = motion(phase())
                translationX = m.dx * size.width
                translationY = m.dy * size.height
                rotationZ = tilt + m.rotation
                scaleY = m.stretch
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(cx, cy)
            }
            .drawWithCache {
                val c = Offset(cx * size.width, cy * size.height)
                val rw = w * size.width / 2f
                val rh = h * size.width / 2f
                val tint = colour()
                //Brightest at the curtain's foot, fading upwards
                val body = Brush.radialGradient(
                    0f to tint.copy(alpha = alpha),
                    0.4f to tint.copy(alpha = alpha * 0.45f),
                    1f to Color.Transparent,
                    center = c + Offset(0f, rh * 0.35f), radius = rh,
                )
                val haze = Brush.radialGradient(
                    0f to lerp(tint, Color.White, 0.3f).copy(alpha = alpha * 0.35f),
                    1f to Color.Transparent,
                    center = c + Offset(0f, rh * 0.55f), radius = rh * 0.45f,
                )
                onDrawBehind {
                    scale(rw / rh, 1f, c) {
                        drawCircle(body, rh, c + Offset(0f, rh * 0.35f))
                        drawCircle(haze, rh * 0.45f, c + Offset(0f, rh * 0.55f))
                    }
                }
            }
    )
}

/** Synthwave: a midnight sky, a hot horizon and a grid rolling towards you while the music plays */
@Composable
private fun NeonRoom(strength: Float, drifting: Boolean, modifier: Modifier) {
    val phase by rememberDriftPhase(strength > 0f && drifting, 6_000)
    Box(modifier) {
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val horizon = size.height * 0.64f
                    val sky = Brush.verticalGradient(
                        0f to Color(0xFF07040F), 0.6f to Color(0xFF1A0B33), 0.64f to Color(0xFF2A0D3D), 1f to Color(0xFF0B0614),
                    )
                    val glow = Brush.radialGradient(
                        0f to NeonPink.copy(alpha = 0.5f * strength),
                        0.35f to Color(0xFFFF7A59).copy(alpha = 0.16f * strength),
                        1f to Color.Transparent,
                        center = Offset(size.width / 2f, horizon), radius = size.width * 0.75f,
                    )
                    val stars = stars(60, 0.5f)
                    onDrawBehind {
                        drawRect(sky)
                        stars.forEach { (o, r, a) -> drawCircle(Color.White, r * size.minDimension, Offset(o.x * size.width, o.y * size.height), alpha = a * 0.8f) }
                        scale(1f, 0.45f, Offset(size.width / 2f, horizon)) { drawRect(glow) }
                    }
                }
        )
        if (strength > 0f) {
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val horizon = size.height * 0.64f
                        val vx = size.width / 2f
                        val depth = size.height - horizon
                        val line = 1.dp.toPx()
                        onDrawBehind {
                            //Horizontal lines at depth z = 1, 2, 3…, rolling forward with the phase
                            val f = (phase / (2f * Math.PI.toFloat()))
                            for (i in 0 until 16) {
                                val z = i + 1f - f
                                if (z <= 0.35f) continue
                                val y = horizon + depth / z * 0.9f
                                if (y > size.height) continue
                                val a = strength * (0.55f / z).coerceAtMost(0.5f)
                                drawLine(NeonPink, Offset(0f, y), Offset(size.width, y), line * 3f, alpha = a * 0.25f)
                                drawLine(NeonPink, Offset(0f, y), Offset(size.width, y), line, alpha = a)
                            }
                            //Lines running to the vanishing point
                            for (j in -9..9) {
                                val bottom = Offset(vx + j * size.width * 0.16f, size.height)
                                val top = Offset(vx + j * size.width * 0.012f, horizon)
                                drawLine(NeonPink, top, bottom, line * 3f, alpha = strength * 0.07f)
                                drawLine(NeonPink, top, bottom, line, alpha = strength * 0.28f)
                            }
                            drawLine(lerp(NeonPink, Color.White, 0.4f), Offset(0f, horizon), Offset(size.width, horizon), line * 1.5f, alpha = 0.8f * strength)
                        }
                    }
            )
        }
        //Fade the grid into the dark at the bottom, where the controls sit, and add a cyan rim of sky
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val floor = Brush.verticalGradient(0.72f to Color.Transparent, 1f to Color(0xFF0B0614).copy(alpha = 0.85f))
                    val cyan = Brush.radialGradient(
                        listOf(NeonCyan.copy(alpha = 0.12f * strength), Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.05f), radius = size.maxDimension * 0.5f,
                    )
                    onDrawBehind {
                        drawRect(floor)
                        drawRect(cyan)
                    }
                }
                .finish(0.06f, Color.Black.copy(alpha = 0.6f))
        )
    }
}

/** A fixed scatter of stars in the top [band] of the sky: position, radius (of the short side) and alpha */
private fun stars(count: Int, band: Float): List<Triple<Offset, Float, Float>> {
    val rnd = Random(7)
    return List(count) {
        val y = rnd.nextFloat()
        Triple(Offset(rnd.nextFloat(), y * y * band), 0.0008f + rnd.nextFloat() * 0.0016f, 0.25f + rnd.nextFloat() * 0.6f)
    }
}
