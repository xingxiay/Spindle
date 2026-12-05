package com.spindle.vinyl.ui.player

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.ui.theme.LocalAmbient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val TWO_PI = (2 * PI).toFloat()

/**
 *  The room the turntable sits in: the album art blown up and heavily blurred, slow drifting
 *  light in the album's colours, film grain and a vignette. [strength] 0..1 fades it all down
 *  to a plain tinted dark (or light) backdrop. The light drifts only while [drifting] (the
 *  music plays); otherwise the room holds still and costs no frames.
 */
@Composable
fun AmbientBackdrop(art: Bitmap?, artKey: String?, strength: Float, drifting: Boolean, modifier: Modifier = Modifier) {
    val ambient = LocalAmbient.current
    val dark = ambient.dark

    //A tiny copy of the art, scaled back up with bilinear filtering: a blur that works on every API
    val soft by produceState<ImageBitmap?>(null, artKey, art) {
        value = if (art == null) null else withContext(Dispatchers.Default) { softCopy(art) }
    }

    //Slow drift; only layer transforms read the phase, so a tick re-renders nothing but those layers
    val phaseState = rememberDriftPhase(strength > 0f && drifting, 60_000)
    val phase by phaseState

    Box(modifier) {
        //Base: the palette's darkest (or lightest) colour
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val base = Brush.verticalGradient(
                        listOf(
                            ambient.base,
                            if (dark) androidx.compose.ui.graphics.lerp(ambient.base, ambient.darkMuted, 0.55f)
                            else androidx.compose.ui.graphics.lerp(ambient.base, ambient.lightVibrant, 0.35f),
                            ambient.base,
                        )
                    )
                    onDrawBehind { drawRect(base) }
                }
        )

        //The art, blurred and slowly turning. Crossfades between songs.
        Crossfade(targetState = soft, animationSpec = tween(1400), label = "ambientArt") { image ->
            if (image != null && strength > 0f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            //Parent transform only: the blurred child isn't re-rendered for it
                            val s = 1.55f + 0.08f * sin(phase)
                            scaleX = s
                            scaleY = s
                            rotationZ = 14f * sin(phase + 0.8f)
                            alpha = strength * if (dark) 0.85f else 0.6f
                        }
                ) {
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High,
                        //Already blurred by softCopy: a live blur here was a full-screen pass
                        //redone with every frame of the drift
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        //Drifting colour light
        if (strength > 0f) {
            val a = (if (dark) 0.5f else 0.38f) * strength
            LightBlob({ ambient.vibrant }, a, 0.2f, 0.18f, 0.75f) { Offset(0.12f * cos(phase), 0.07f * sin(phase)) }
            LightBlob({ ambient.lightVibrant }, a * 0.55f, 0.88f, 0.36f, 0.6f) { Offset(0.08f * sin(phase + 1.3f), 0.1f * cos(phase * 2f)) }
            LightBlob({ ambient.muted }, a * 0.6f, 0.3f, 0.82f, 0.72f) { Offset(0.14f * sin(phase + 2.6f), 0.06f * cos(phase + 0.7f)) }
            LightBlob({ ambient.dominant }, a * 0.5f, 0.82f, 0.95f, 0.6f) { Offset(0.07f * cos(phase + 4f), 0.04f * sin(phase)) }
        }

        //A readability scrim, grain and vignette
        val grain = remember { grainBrush() }
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    //Scrim so text stays readable on the brightest art
                    val scrim = Brush.verticalGradient(
                        if (dark) listOf(Color.Black.copy(alpha = 0.18f), Color.Black.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.42f))
                        else listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.5f))
                    )
                    val vignette = Brush.radialGradient(
                        0.45f to Color.Transparent,
                        1f to (if (dark) Color.Black.copy(alpha = 0.55f) else ambient.darkMuted.copy(alpha = 0.14f)),
                        center = size.center,
                        radius = size.maxDimension * 0.75f,
                    )
                    onDrawBehind {
                        drawRect(scrim)
                        drawRect(grain, alpha = if (dark) 0.07f else 0.05f)
                        drawRect(vignette)
                    }
                }
        )
    }
}

/**
 *  A soft disc of [colour] light centred at ([cx], [cy]), as fractions of the size, and shifted by
 *  [offset] (also fractions). The shift is a layer translation, so drifting never redraws it.
 */
@Composable
private fun LightBlob(colour: () -> Color, alpha: Float, cx: Float, cy: Float, radiusFraction: Float, offset: () -> Offset) {
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val o = offset()
                translationX = o.x * size.width
                translationY = o.y * size.height
            }
            .drawWithCache {
                val c = Offset(cx * size.width, cy * size.height)
                val r = radiusFraction * maxOf(size.width, size.height * 0.75f)
                val tint = colour()
                val light = Brush.radialGradient(
                    0f to tint.copy(alpha = alpha),
                    0.5f to tint.copy(alpha = alpha * 0.35f),
                    1f to Color.Transparent,
                    center = c, radius = r,
                )
                onDrawBehind { drawCircle(light, radius = r, center = c) }
            }
    )
}

/**
 *  Downscale to a few pixels, then back up with filtering, twice, then a small box blur to
 *  melt the bilinear steps: a smooth blur computed once per cover, so drawing it costs nothing.
 */
internal fun softCopy(art: Bitmap): ImageBitmap {
    val tiny = Bitmap.createScaledBitmap(art, 12, 12, true)
    val mid = Bitmap.createScaledBitmap(tiny, 48, 48, true)
    val soft = Bitmap.createScaledBitmap(mid, SOFT_SIZE, SOFT_SIZE, true).copy(Bitmap.Config.ARGB_8888, true)
    val px = IntArray(SOFT_SIZE * SOFT_SIZE)
    soft.getPixels(px, 0, SOFT_SIZE, 0, 0, SOFT_SIZE, SOFT_SIZE)
    //Three box passes each way approximate a Gaussian
    repeat(3) {
        boxBlur(px, SOFT_SIZE, SOFT_SIZE, horizontal = true)
        boxBlur(px, SOFT_SIZE, SOFT_SIZE, horizontal = false)
    }
    soft.setPixels(px, 0, SOFT_SIZE, 0, 0, SOFT_SIZE, SOFT_SIZE)
    return soft.asImageBitmap()
}

private const val SOFT_SIZE = 192
private const val SOFT_RADIUS = 3

/** One box-blur pass along rows or columns, edges clamped. Opaque art, so alpha is kept as is. */
private fun boxBlur(px: IntArray, w: Int, h: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val len = if (horizontal) w else h
    val r = SOFT_RADIUS
    val span = 2 * r + 1
    val red = IntArray(len); val green = IntArray(len); val blue = IntArray(len)
    for (line in 0 until lines) {
        fun at(i: Int) = px[if (horizontal) line * w + i.coerceIn(0, len - 1) else i.coerceIn(0, len - 1) * w + line]
        var sr = 0; var sg = 0; var sb = 0
        for (i in -r..r) { val c = at(i); sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF }
        for (i in 0 until len) {
            red[i] = sr / span; green[i] = sg / span; blue[i] = sb / span
            val out = at(i - r); val inn = at(i + r + 1)
            sr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
            sg += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
            sb += (inn and 0xFF) - (out and 0xFF)
        }
        for (i in 0 until len) {
            val idx = if (horizontal) line * w + i else i * w + line
            px[idx] = (px[idx] and 0xFF000000.toInt()) or (red[i] shl 16) or (green[i] shl 8) or blue[i]
        }
    }
}

/**
 *  A slow phase, 0 until 2π over [periodMs], ticking at a light 30 fps while [running] (soft
 *  light doesn't need more, and every glass panel re-samples it). Holds still otherwise, so a
 *  paused room costs no frames. Read it in layer or draw lambdas only.
 */
@Composable
fun rememberDriftPhase(running: Boolean, periodMs: Long): State<Float> {
    val phase = remember { mutableFloatStateOf(0f) }
    //Light this slow still looks smooth at 20 fps (Balanced) or 15 fps (Smooth)
    val tickMs = when (com.spindle.vinyl.ui.glass.LocalEffects.current) {
        com.spindle.vinyl.core.Effects.Smooth -> 66L
        com.spindle.vinyl.core.Effects.Balanced -> 50L
        else -> 33L
    }
    LaunchedEffect(running, periodMs, tickMs) {
        if (!running) return@LaunchedEffect
        val start = withFrameMillis { it } - (phase.floatValue / TWO_PI * periodMs).toLong()
        while (true) {
            withFrameMillis { now -> phase.floatValue = ((now - start) % periodMs) / periodMs.toFloat() * TWO_PI }
            delay(tickMs)
        }
    }
    return phase
}

/** Monochrome noise, tiled over the screen as film grain; one bitmap for every backdrop */
private val grain: ImageBitmap by lazy { grainBitmap() }

fun grainBrush(): ShaderBrush = ShaderBrush(ImageShader(grain, TileMode.Repeated, TileMode.Repeated))

private fun grainBitmap(): ImageBitmap {
    val n = 128
    val rnd = Random(42)
    val px = IntArray(n * n) {
        val v = rnd.nextInt(256)
        val a = 40 + rnd.nextInt(200)
        (a shl 24) or (v shl 16) or (v shl 8) or v
    }
    return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
}
