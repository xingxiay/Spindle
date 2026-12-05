package com.spindle.vinyl.ui.turntable

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.SweepGradient
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.ui.theme.NeonCyan
import com.spindle.vinyl.ui.theme.NeonPink
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.readableOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Proportions of a 12" LP, as fractions of the record's radius */
object Disc {
    /** The label's radius at cover size 0 (a classic label) and 1 (art over nearly the whole disc) */
    const val LABEL_MIN = 0.36f
    const val LABEL_MAX = 0.82f
    /** Smooth vinyl between the label and the first groove */
    const val RUN_OUT_WIDTH = 0.035f
    /** Where the grooves in [GrooveCache] begin: just outside the smallest label's run-out */
    const val RUN_OUT = LABEL_MIN + RUN_OUT_WIDTH
    const val GROOVES_OUT = 0.945f
    const val LEAD_IN = 0.978f
    const val SPINDLE = 0.032f

    /** Label radius for a cover size 0..1 (Settings.coverSize) */
    fun label(coverSize: Float): Float = LABEL_MIN + (LABEL_MAX - LABEL_MIN) * coverSize.coerceIn(0f, 1f)

    /** The first groove outside a label of radius [label] */
    fun groovesStart(label: Float): Float = maxOf(RUN_OUT, label + RUN_OUT_WIDTH)
}

/**
 *  The grooves, rendered once per size into a bitmap that is then only rotated. Neutral
 *  (light and dark lines on transparent), so one bitmap serves every disc style and colour.
 *  It covers the playing area of the smallest label; a bigger label masks its inner part off
 *  while drawing, so changing the label size never renders grooves again.
 */
object GrooveCache {
    /** The deck's grooves (up to 9.4 MB at the biggest size) and a few small ones for Settings' previews */
    private const val MAX_BYTES = 16 * 1024 * 1024

    private val cache = object : LruCache<Int, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: Int, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun bucket(px: Int): Int = (((px + 127) / 128) * 128).coerceIn(128, 1536)

    fun peek(px: Int): ImageBitmap? = cache.get(px)

    fun obtain(px: Int): ImageBitmap = cache.get(px) ?: render(px).also { cache.put(px, it) }

    /** Lets the bitmaps go (records on screen keep theirs until they next need a size) */
    fun clear() = cache.evictAll()

    private fun render(px: Int): ImageBitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val r = px / 2f
        val cx = r
        val cy = r
        val rnd = Random(1958)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        fun ring(radius: Float, width: Float, argb: Int) {
            p.strokeWidth = width
            p.color = argb
            c.drawCircle(cx, cy, radius, p)
        }

        fun white(a: Float) = android.graphics.Color.argb((a.coerceIn(0f, 1f) * 255).roundToInt(), 255, 255, 255)
        fun black(a: Float) = android.graphics.Color.argb((a.coerceIn(0f, 1f) * 255).roundToInt(), 0, 0, 0)

        //Track gaps: smooth, darker bands between songs, at slightly irregular places
        val gaps = listOf(0.47f, 0.56f, 0.655f, 0.745f, 0.85f).map { it + (rnd.nextFloat() - 0.5f) * 0.02f }
        val gapHalf = 0.0075f

        //The modulated groove field: each "song" has its own loudness, so its sheen differs a touch
        val step = max(1.15f, r / 360f)
        var rr = Disc.RUN_OUT * r
        val bandSeed = List(8) { 0.75f + rnd.nextFloat() * 0.5f }
        while (rr < Disc.GROOVES_OUT * r) {
            val f = rr / r
            val inGap = gaps.any { kotlin.math.abs(f - it) < gapHalf }
            if (!inGap) {
                val band = bandSeed[gaps.count { it < f }]
                val wobble = 0.8f + 0.2f * sin(f * 97f) * cos(f * 41f) + (rnd.nextFloat() - 0.5f) * 0.25f
                ring(rr, step * 0.42f, white(0.055f * band * wobble))
                ring(rr + step * 0.5f, step * 0.34f, black(0.22f * wobble))
            }
            rr += step
        }
        //Gap bands: glossy, with crisp edges
        gaps.forEach { g ->
            ring(g * r, gapHalf * 2f * r, black(0.28f))
            ring((g - gapHalf) * r, 1f, white(0.07f))
            ring((g + gapHalf) * r, 1f, white(0.05f))
        }
        //(The run-out inside the grooves follows the label's size, so it is drawn live, see VinylDisc)
        //Lead-in and the bevelled rim
        ring((Disc.GROOVES_OUT + Disc.LEAD_IN) / 2f * r, (Disc.LEAD_IN - Disc.GROOVES_OUT) * r, white(0.018f))
        ring((Disc.LEAD_IN + 1f) / 2f * r, (1f - Disc.LEAD_IN) * r, white(0.04f))
        ring(r - 0.75f, 1.5f, white(0.14f))

        //A faint uneven sheen that turns with the record, so the motion reads even on plain grooves
        val sweepColors = IntArray(9) { i -> white(if (i % 2 == 0) 0.0f else 0.018f + rnd.nextFloat() * 0.03f) }
        sweepColors[8] = sweepColors[0]
        p.shader = SweepGradient(cx, cy, sweepColors, null)
        p.strokeWidth = (Disc.GROOVES_OUT - Disc.RUN_OUT) * r
        c.drawCircle(cx, cy, (Disc.GROOVES_OUT + Disc.RUN_OUT) / 2f * r, p)
        p.shader = null

        //A few specks of dust
        val dust = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(7) {
            val a = rnd.nextFloat() * 2f * PI.toFloat()
            val d = (Disc.RUN_OUT + rnd.nextFloat() * (Disc.GROOVES_OUT - Disc.RUN_OUT)) * r
            dust.color = white(0.12f + rnd.nextFloat() * 0.18f)
            c.drawCircle(cx + cos(a) * d, cy + sin(a) * d, (0.5f + rnd.nextFloat()) * px / 1024f * 1.4f, dust)
        }
        return bmp.asImageBitmap()
    }
}

/**
 *  Drops the turntable's rendered bitmaps (grooves, wood), for when the UI is hidden and the
 *  memory is better given back. They are rendered again the next time a record is shown.
 */
fun releaseDrawingCaches() {
    GrooveCache.clear()
    WoodTexture.clear()
}

/**
 *  A record: static under-layer (shadow, platter edge, body), a rotating layer (grooves and
 *  label) moved by a graphicsLayer rotation only, and a static over-layer (light sheen that
 *  stays put like real reflections, the spindle). Spinning costs a layer transform per frame.
 */
@Composable
fun VinylDisc(
    angle: () -> Float,
    style: DiscStyle,
    art: ImageBitmap?,
    artKey: String?,
    modifier: Modifier = Modifier,
    labelText: String = "",
    labelSubText: String = "",
    platter: Boolean = true,
    /** The label's radius as a fraction of the record's ([Disc.label]); read while drawing */
    label: () -> Float = { Disc.LABEL_MIN },
) {
    val ambient = LocalAmbient.current
    //Neon lights the rim of the record
    val neon = ambient.skin == Skin.Neon
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val px = with(density) { minOf(maxWidth, maxHeight).toPx() }.roundToInt().coerceAtLeast(1)
        val bucket = GrooveCache.bucket(px)
        //Keeps the previous size's grooves until the new ones are ready
        val grooves by produceState<ImageBitmap?>(GrooveCache.peek(bucket), bucket) {
            value = GrooveCache.peek(bucket) ?: withContext(Dispatchers.Default) { GrooveCache.obtain(bucket) }
        }

        val grooveAlpha = when (style) {
            DiscStyle.Classic -> 1f
            DiscStyle.Tinted -> 0.8f
            DiscStyle.Clear -> 0.9f
        }
        val sheen = when (style) {
            DiscStyle.Classic -> 0.15f
            DiscStyle.Tinted -> 0.2f
            DiscStyle.Clear -> 0.24f
        }

        //Under: drop shadow, platter rim, the body of the disc
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val r = size.minDimension / 2f
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val shadowCenter = c + Offset(0f, r * 0.035f)
                    val shadow = Brush.radialGradient(
                        //Translucent discs let some light through: a softer shadow
                        0.86f to Color.Black.copy(alpha = (if (ambient.dark) 0.6f else 0.35f) * (if (style == DiscStyle.Clear) 0.45f else 1f)),
                        1f to Color.Transparent,
                        center = shadowCenter, radius = r * 1.1f,
                    )
                    //Read here rather than in composition: the album crossfade only rebuilds this cache
                    val tint = when (style) {
                        DiscStyle.Classic -> Color(0xFF141416)
                        DiscStyle.Tinted -> lerp(ambient.vibrant, ambient.dominant, 0.3f)
                        DiscStyle.Clear -> Color(0xFF2B3038)
                    }
                    //The platter's edge, in the same metal as the tonearm
                    val metal = ambient.arm.base
                    val platterRing = Brush.sweepGradient(listOf(metal[0], metal[1], metal[2], metal[3], metal[0]), center = c)
                    val body = when (style) {
                        DiscStyle.Classic -> Brush.radialGradient(
                            0f to Color(0xFF1E1E21), 0.6f to Color(0xFF111113), 1f to Color(0xFF09090A),
                            center = c, radius = r,
                        )
                        DiscStyle.Tinted -> Brush.radialGradient(
                            0f to lerp(tint, Color.White, 0.12f).copy(alpha = 0.92f),
                            0.7f to tint.copy(alpha = 0.86f),
                            1f to lerp(tint, Color.Black, 0.4f).copy(alpha = 0.92f),
                            center = c, radius = r,
                        )
                        DiscStyle.Clear -> Brush.radialGradient(
                            0f to tint.copy(alpha = 0.32f),
                            0.75f to tint.copy(alpha = 0.42f),
                            1f to tint.copy(alpha = 0.62f),
                            center = c, radius = r,
                        )
                    }
                    onDrawBehind {
                        drawCircle(shadow, radius = r * 1.1f, center = shadowCenter)
                        if (platter) drawCircle(platterRing, radius = r * 1.012f, center = c, style = Stroke(r * 0.018f), alpha = 0.55f)
                        drawCircle(body, radius = r, center = c)
                    }
                }
        )

        //Rotating: grooves + label. Offscreen, so the record is rasterised once and each frame
        //only turns the finished texture (on a 2560 px tablet, re-drawing it every frame cost
        //the GPU more than the whole rest of the screen).
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    rotationZ = angle()
                }
        ) {
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val d = size.minDimension
                        val r = d / 2f
                        val c = Offset(size.width / 2f, size.height / 2f)
                        //The cached grooves as a shader, so only the ring outside the label is drawn
                        val brush = grooves?.let { g ->
                            val shader = BitmapShader(g.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                            shader.setLocalMatrix(
                                Matrix().apply {
                                    setScale(d / g.width, d / g.height)
                                    postTranslate((size.width - d) / 2f, (size.height - d) / 2f)
                                }
                            )
                            ShaderBrush(shader)
                        }
                        val hair = maxOf(1f, d / 900f)
                        onDrawBehind {
                            val l = label()
                            val start = Disc.groovesStart(l) * r
                            if (brush != null) drawCircle(brush, radius = (start + r) / 2f, center = c, style = Stroke(r - start), alpha = grooveAlpha)
                            //Run-out: smooth, with a couple of locked grooves and the label's pressing ring
                            drawCircle(Color.White.copy(alpha = 0.05f * grooveAlpha), radius = (l + 0.012f) * r, center = c, style = Stroke(hair * 1.2f))
                            drawCircle(Color.White.copy(alpha = 0.07f * grooveAlpha), radius = start - 0.018f * r, center = c, style = Stroke(hair))
                            drawCircle(Color.White.copy(alpha = 0.06f * grooveAlpha), radius = start - 0.008f * r, center = c, style = Stroke(hair))
                        }
                    }
            )
            Crossfade(targetState = art to artKey, animationSpec = tween(700), label = "label") { (image, _) ->
                if (image != null) ArtLabel(image, label) else DefaultLabel(labelText, labelSubText, label)
            }
        }

        //Over: the light that doesn't turn, and the spindle
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val r = size.minDimension / 2f
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val w = Color.White
                    fun wedgeStops(peak: Float): Array<Pair<Float, Color>> = arrayOf(
                        0f to w.copy(alpha = 0f),
                        0.06f to w.copy(alpha = peak * 0.15f),
                        0.115f to w.copy(alpha = peak),
                        0.15f to w.copy(alpha = peak * 0.25f),
                        0.22f to w.copy(alpha = 0f),
                        0.5f to w.copy(alpha = 0f),
                        0.56f to w.copy(alpha = peak * 0.15f),
                        0.615f to w.copy(alpha = peak * 0.85f),
                        0.65f to w.copy(alpha = peak * 0.2f),
                        0.72f to w.copy(alpha = 0f),
                        1f to w.copy(alpha = 0f),
                    )
                    //Two opposite broad highlights, the classic "bow tie" of light on a record
                    val sweep = Brush.sweepGradient(*wedgeStops(sheen), center = c)
                    val core = Brush.sweepGradient(*wedgeStops(sheen * 0.9f).map { (f, col) -> ((f + 0.006f).coerceAtMost(1f)) to col }.toTypedArray(), center = c)
                    //Fade the sheen towards the rim so it looks curved, not painted on
                    val falloff = Brush.radialGradient(
                        0f to Color.Transparent,
                        0.55f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.18f),
                        center = c, radius = r,
                    )
                    val neonRim = if (neon) Brush.sweepGradient(listOf(NeonPink, NeonCyan, NeonPink, NeonCyan, NeonPink), center = c) else null
                    val rim = Brush.sweepGradient(
                        0f to w.copy(alpha = 0.10f), 0.15f to w.copy(alpha = 0.35f), 0.35f to w.copy(alpha = 0.06f),
                        0.62f to w.copy(alpha = 0.28f), 0.85f to w.copy(alpha = 0.05f), 1f to w.copy(alpha = 0.10f),
                        center = c,
                    )
                    val spindleR = r * Disc.SPINDLE
                    val metal = Brush.radialGradient(
                        0f to Color(0xFFFFFFFF), 0.35f to Color(0xFFCFD0D4), 0.8f to Color(0xFF7D7F86), 1f to Color(0xFF3C3D42),
                        center = c - Offset(spindleR * 0.35f, spindleR * 0.35f), radius = spindleR * 1.3f,
                    )
                    onDrawBehind {
                        //The sheen lies on the grooves only: matte paper doesn't catch it
                        val innerR = Disc.groovesStart(label()) * r * 0.97f
                        val ringR = (innerR + r * Disc.LEAD_IN) / 2f
                        val ringW = r * Disc.LEAD_IN - innerR
                        drawCircle(sweep, radius = ringR, center = c, style = Stroke(ringW))
                        drawCircle(core, radius = ringR, center = c, style = Stroke(ringW), alpha = 0.6f)
                        drawCircle(falloff, radius = r, center = c)
                        drawCircle(rim, radius = r - 1f, center = c, style = Stroke(1.6f))
                        if (neonRim != null) {
                            //A tube of light round the edge: wide and faint, then bright and fine
                            drawCircle(neonRim, radius = r * 1.012f, center = c, style = Stroke(r * 0.07f), alpha = 0.1f)
                            drawCircle(neonRim, radius = r * 1.006f, center = c, style = Stroke(r * 0.03f), alpha = 0.25f)
                            drawCircle(neonRim, radius = r * 1.003f, center = c, style = Stroke(r * 0.008f), alpha = 0.95f)
                        }
                        //Spindle: soft shadow, polished steel, a pin-point highlight
                        drawCircle(Color.Black.copy(alpha = 0.45f), radius = spindleR * 1.35f, center = c + Offset(spindleR * 0.2f, spindleR * 0.35f))
                        drawCircle(metal, radius = spindleR, center = c)
                        drawCircle(Color.White.copy(alpha = 0.9f), radius = spindleR * 0.22f, center = c - Offset(spindleR * 0.38f, spindleR * 0.38f))
                    }
                }
        )
    }
}

@Composable
private fun ArtLabel(image: ImageBitmap, label: () -> Float) {
    Spacer(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val path = Path()
                var pathR = -1f
                //Centre-crop the art into the circle
                val side = min(image.width, image.height)
                val src = IntOffset((image.width - side) / 2, (image.height - side) / 2)
                onDrawBehind {
                    val r = size.minDimension / 2f * label()
                    val c = center
                    if (r != pathR) {
                        path.reset()
                        path.addOval(Rect(c, r))
                        pathR = r
                    }
                    clipPath(path) {
                        drawImage(
                            image,
                            srcOffset = src,
                            srcSize = IntSize(side, side),
                            dstOffset = IntOffset((c.x - r).roundToInt(), (c.y - r).roundToInt()),
                            dstSize = IntSize((2 * r).roundToInt(), (2 * r).roundToInt()),
                            filterQuality = FilterQuality.High,
                        )
                    }
                    labelFinish(c, r)
                }
            }
    )
}

/** Paper: a soft darkening at the edge and a pressed ring, like a real label */
private fun DrawScope.labelFinish(c: Offset, r: Float) {
    drawCircle(
        Brush.radialGradient(0.78f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.28f), center = c, radius = r),
        radius = r, center = c,
    )
    drawCircle(Color.Black.copy(alpha = 0.35f), radius = r, center = c, style = Stroke(r * 0.02f))
    drawCircle(Color.White.copy(alpha = 0.08f), radius = r * 0.93f, center = c, style = Stroke(r * 0.008f))
}

@Composable
private fun DefaultLabel(title: String, sub: String, label: () -> Float) {
    val ambient = LocalAmbient.current
    val measurer = rememberTextMeasurer()
    Spacer(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                //The text is laid out once, for the biggest label, and scaled down to the label's
                //size while drawing: that size animates, and measuring text every frame is costly
                val rRef = size.minDimension / 2f * Disc.LABEL_MAX
                val titleText = if (title.isEmpty() || rRef <= 12f) null else measurer.measure(
                    title,
                    TextStyle(fontSize = (rRef * 0.17f / density / fontScale).sp, fontWeight = FontWeight.Bold, letterSpacing = 0.22.em),
                )
                val subText = if (sub.isEmpty() || rRef <= 12f) null else measurer.measure(
                    sub,
                    TextStyle(fontSize = (rRef * 0.11f / density / fontScale).sp, fontWeight = FontWeight.Medium, letterSpacing = 0.12.em),
                )
                onDrawBehind {
                    //Paper in the album colour, read while drawing so the crossfade only redraws the label
                    val paper = lerp(ambient.vibrant, Color(0xFFF2E6D0), 0.22f)
                    val ink = paper.readableOn().copy(alpha = 0.82f)
                    val r = size.minDimension / 2f * label()
                    val c = center
                    drawCircle(
                        Brush.radialGradient(0f to lerp(paper, Color.White, 0.12f), 1f to lerp(paper, Color.Black, 0.12f), center = c - Offset(r * 0.3f, r * 0.3f), radius = r * 1.6f),
                        radius = r, center = c,
                    )
                    drawCircle(ink.copy(alpha = 0.25f), radius = r * 0.86f, center = c, style = Stroke(r * 0.012f))
                    drawCircle(ink.copy(alpha = 0.18f), radius = r * 0.82f, center = c, style = Stroke(r * 0.006f))
                    drawCircle(ink.copy(alpha = 0.2f), radius = r * 0.2f, center = c, style = Stroke(r * 0.01f))
                    if (r > 12f) {
                        scale(r / rRef, pivot = c) {
                            titleText?.let { t ->
                                drawText(t, ink, topLeft = Offset(c.x - t.size.width / 2f, c.y - rRef * 0.5f - t.size.height / 2f))
                            }
                            subText?.let { t ->
                                drawText(t, ink.copy(alpha = 0.7f), topLeft = Offset(c.x - t.size.width / 2f, c.y + rRef * 0.45f - t.size.height / 2f))
                            }
                        }
                    }
                    labelFinish(c, r)
                }
            }
    )
}
