package com.spindle.vinyl.ui.turntable

import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.Behind
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.NeonCyan
import com.spindle.vinyl.ui.theme.NeonPink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.sin

/**
 *  The turntable's body under the record, as each skin builds it: Album, a slab of glass over
 *  the album's light; the others a slab with a platter. Drawn in the deck's square ([geometry]
 *  is in its pixels), only again when the record moves over for the arm.
 */
@Composable
fun Plinth(skin: Skin, geometry: () -> DeckGeometry, modifier: Modifier = Modifier) {
    if (skin == Skin.Album) {
        GlassPlinth(modifier)
        return
    }
    val ambient = LocalAmbient.current
    val wood by produceState(if (skin == Skin.Walnut) WoodTexture.peek() else null, skin) {
        if (skin == Skin.Walnut && value == null) value = withContext(Dispatchers.Default) { WoodTexture.obtain() }
    }
    Spacer(
        modifier.drawWithCache {
            val side = size.minDimension
            val inset = side * 0.012f
            val slabTopLeft = Offset((size.width - side) / 2f + inset, (size.height - side) / 2f + inset)
            val slabSize = Size(side - 2 * inset, side - 2 * inset)
            val corner = CornerRadius(side * 0.05f)
            val woodBrush = wood?.let { w ->
                val shader = BitmapShader(w.asAndroidBitmap(), Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
                shader.setLocalMatrix(
                    Matrix().apply {
                        setScale(slabSize.width / w.width, slabSize.height / w.height)
                        postTranslate(slabTopLeft.x, slabTopLeft.y)
                    }
                )
                ShaderBrush(shader)
            }
            val look = SlabLook.of(skin)
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = look.shadowFill.toArgb()
                setShadowLayer(side * look.shadowBlur, 0f, side * look.shadowDrop, look.shadow.toArgb())
            }
            val slabFill = Brush.verticalGradient(look.slab, startY = slabTopLeft.y, endY = slabTopLeft.y + slabSize.height)
            val edge = Brush.verticalGradient(listOf(look.edgeTop, look.edgeBottom), startY = slabTopLeft.y, endY = slabTopLeft.y + slabSize.height)
            //A light falling on the slab from the top left
            val light = Brush.radialGradient(
                listOf(Color.White.copy(alpha = look.lightAlpha), Color.Transparent),
                center = slabTopLeft + Offset(slabSize.width * 0.18f, slabSize.height * 0.1f),
                radius = side * 0.85f,
            )
            val varnish = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.10f), 0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.28f),
                startY = slabTopLeft.y, endY = slabTopLeft.y + slabSize.height,
            )
            val neonEdge = Brush.linearGradient(listOf(NeonPink, NeonCyan), start = slabTopLeft, end = slabTopLeft + Offset(slabSize.width, slabSize.height))
            //Read while building the cache: the skin blend only rebuilds this
            val metal = ambient.arm.base
            val metalRing = { c: Offset -> Brush.sweepGradient(listOf(metal[0], metal[1], metal[2], metal[3], metal[0]), center = c) }
            val accent = ambient.accent

            onDrawBehind {
                //Slab, with its shadow (or, on Neon, its glow) on whatever it stands on
                drawIntoCanvas {
                    it.nativeCanvas.drawRoundRect(
                        slabTopLeft.x, slabTopLeft.y, slabTopLeft.x + slabSize.width, slabTopLeft.y + slabSize.height,
                        corner.x, corner.y, shadowPaint,
                    )
                }
                if (woodBrush != null) {
                    drawRoundRect(woodBrush, slabTopLeft, slabSize, corner)
                    drawRoundRect(varnish, slabTopLeft, slabSize, corner)
                } else {
                    drawRoundRect(slabFill, slabTopLeft, slabSize, corner)
                }
                drawRoundRect(light, slabTopLeft, slabSize, corner)
                when (skin) {
                    Skin.Neon -> {
                        drawRoundRect(neonEdge, slabTopLeft, slabSize, corner, style = Stroke(side * 0.03f), alpha = 0.12f)
                        drawRoundRect(neonEdge, slabTopLeft, slabSize, corner, style = Stroke(side * 0.01f), alpha = 0.3f)
                        drawRoundRect(neonEdge, slabTopLeft, slabSize, corner, style = Stroke(side * 0.003f), alpha = 0.95f)
                    }
                    Skin.Walnut -> {
                        //A brass inlay just inside the edge
                        val trimInset = side * 0.022f
                        drawRoundRect(
                            metalRing(center), slabTopLeft + Offset(trimInset, trimInset),
                            Size(slabSize.width - 2 * trimInset, slabSize.height - 2 * trimInset),
                            CornerRadius(corner.x - trimInset * 0.6f), style = Stroke(side * 0.004f), alpha = 0.85f,
                        )
                        drawRoundRect(edge, slabTopLeft, slabSize, corner, style = Stroke(side * 0.004f))
                    }
                    else -> drawRoundRect(edge, slabTopLeft, slabSize, corner, style = Stroke(side * 0.003f))
                }
                controls(skin, Offset((size.width - side) / 2f, (size.height - side) / 2f), side, metal, accent)

                //The platter under the record
                val g = geometry()
                val pr = g.radius * 1.035f
                val pc = g.center + Offset((size.width - side) / 2f, (size.height - side) / 2f)
                drawCircle(Color.Black.copy(alpha = look.platterShadow), pr * 1.01f, pc + Offset(0f, pr * 0.025f))
                drawCircle(Brush.radialGradient(look.platter, center = pc, radius = pr), pr, pc)
                when (skin) {
                    Skin.Neon -> {
                        drawCircle(NeonCyan, pr, pc, alpha = 0.16f, style = Stroke(pr * 0.05f))
                        drawCircle(NeonCyan, pr, pc, alpha = 0.9f, style = Stroke(pr * 0.008f))
                    }
                    Skin.Aurora -> drawCircle(
                        Brush.sweepGradient(listOf(Color(0x66CFFFF0), Color(0x14FFFFFF), Color(0x55B9A8FF), Color(0x14FFFFFF), Color(0x66CFFFF0)), center = pc),
                        pr, pc, style = Stroke(pr * 0.012f),
                    )
                    else -> drawCircle(metalRing(pc), pr, pc, style = Stroke(pr * 0.03f))
                }
            }
        }
    )
}

/** A knob, a speed button and a pilot light in the corner: enough to read as a machine. */
private fun DrawScope.controls(skin: Skin, origin: Offset, side: Float, metal: List<Color>, accent: Color) {
    val c = origin + Offset(side * 0.08f, side * 0.92f)
    when (skin) {
        Skin.Walnut -> {
            //A knurled brass speed knob with a pointer
            val r = side * 0.032f
            drawCircle(Color.Black.copy(alpha = 0.45f), r * 1.08f, c + Offset(r * 0.12f, r * 0.22f))
            drawCircle(Brush.sweepGradient(listOf(metal[0], metal[1], metal[2], metal[3], metal[0]), center = c), r, c)
            drawCircle(Brush.radialGradient(listOf(metal[2], metal[1]), center = c - Offset(r * 0.3f, r * 0.3f), radius = r), r * 0.72f, c)
            drawLine(Color(0xFF2A1C10), c, c + Offset(r * 0.5f, -r * 0.5f), r * 0.12f)
        }
        Skin.Neon -> {
            drawCircle(NeonCyan, side * 0.02f, c, alpha = 0.18f)
            drawCircle(NeonCyan, side * 0.008f, c)
        }
        else -> {
            //A flush speed button and its pilot light
            val w = side * 0.07f
            val h = side * 0.024f
            drawRoundRect(
                Brush.verticalGradient(listOf(metal[2], metal[1]), startY = c.y - h / 2f, endY = c.y + h / 2f),
                Offset(c.x - w / 2f, c.y - h / 2f), Size(w, h), CornerRadius(h / 2f),
            )
            val led = c + Offset(w * 0.85f, 0f)
            drawCircle(accent, side * 0.012f, led, alpha = 0.25f)
            drawCircle(accent, side * 0.0055f, led)
        }
    }
}

/** The materials of a slab and its platter */
private class SlabLook(
    val slab: List<Color>,
    val edgeTop: Color,
    val edgeBottom: Color,
    val lightAlpha: Float,
    val shadow: Color,
    val shadowFill: Color,
    val shadowBlur: Float,
    val shadowDrop: Float,
    val platter: List<Color>,
    val platterShadow: Float,
) {
    companion object {
        fun of(skin: Skin) = when (skin) {
            //Matte black, a silver hairline, a spotlight
            Skin.Noir -> SlabLook(
                slab = listOf(Color(0xFF161619), Color(0xFF0B0B0D)),
                edgeTop = Color.White.copy(alpha = 0.22f), edgeBottom = Color.White.copy(alpha = 0.03f),
                lightAlpha = 0.07f,
                shadow = Color.Black.copy(alpha = 0.7f), shadowFill = Color(0xFF0B0B0D), shadowBlur = 0.04f, shadowDrop = 0.018f,
                platter = listOf(Color(0xFF1C1C20), Color(0xFF101012)),
                platterShadow = 0.5f,
            )
            //Walnut (the texture), a dark rubber mat
            Skin.Walnut -> SlabLook(
                slab = listOf(Color(0xFF6A4326), Color(0xFF3E2414)),
                edgeTop = Color(0xFFFFE2B0).copy(alpha = 0.35f), edgeBottom = Color.Black.copy(alpha = 0.4f),
                lightAlpha = 0.1f,
                shadow = Color.Black.copy(alpha = 0.6f), shadowFill = Color(0xFF3E2414), shadowBlur = 0.04f, shadowDrop = 0.02f,
                platter = listOf(Color(0xFF1E1714), Color(0xFF120D0B)),
                platterShadow = 0.45f,
            )
            //Cream lacquer with a soft shadow, a light aluminium platter
            Skin.Ivory -> SlabLook(
                slab = listOf(Color(0xFFFFFDF8), Color(0xFFEFE8DC)),
                edgeTop = Color.White, edgeBottom = Color(0xFF1A1712).copy(alpha = 0.08f),
                lightAlpha = 0.25f,
                shadow = Color(0xFF3A2E1E).copy(alpha = 0.22f), shadowFill = Color(0xFFF6F1E8), shadowBlur = 0.05f, shadowDrop = 0.022f,
                platter = listOf(Color(0xFFE9E5DE), Color(0xFFD4CFC6)),
                platterShadow = 0.12f,
            )
            //Clear acrylic catching the sky
            Skin.Aurora -> SlabLook(
                slab = listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.03f)),
                edgeTop = Color(0xFFCFFFF0).copy(alpha = 0.45f), edgeBottom = Color(0xFFB9A8FF).copy(alpha = 0.12f),
                lightAlpha = 0.06f,
                shadow = Color.Black.copy(alpha = 0.35f), shadowFill = Color(0x10FFFFFF), shadowBlur = 0.05f, shadowDrop = 0.02f,
                platter = listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.03f)),
                platterShadow = 0.3f,
            )
            //Midnight with a pink glow beneath
            else -> SlabLook(
                slab = listOf(Color(0xFF150B26), Color(0xFF0B0614)),
                edgeTop = NeonPink, edgeBottom = NeonCyan,
                lightAlpha = 0.03f,
                shadow = NeonPink.copy(alpha = 0.4f), shadowFill = Color(0xFF0B0614), shadowBlur = 0.05f, shadowDrop = 0.0f,
                platter = listOf(Color(0xFF1A0F2E), Color(0xFF0E0819)),
                platterShadow = 0.4f,
            )
        }
    }
}

/**
 *  Album's plinth: the same slab as the other skins' (inset, rounded), made of the app's glass, so
 *  the album's colours show through it. It is part of the turntable, so only the backdrop is behind it.
 */
@Composable
private fun GlassPlinth(modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        Box(
            Modifier
                .size(side)
                .padding(side * 0.012f)
                .frosted(RoundedCornerShape(side * 0.05f), Behind.Backdrop, Thickness.UltraThin)
        )
    }
}

/**
 *  Walnut, grown procedurally once (and again after [clear]): wavy grain with a couple of knots,
 *  open pores and figure. Rendered off the main thread, then only drawn (scaled) as a shader.
 */
object WoodTexture {
    private const val W = 640
    private const val H = 640

    @Volatile
    private var texture: ImageBitmap? = null

    fun peek(): ImageBitmap? = texture

    @Synchronized
    fun obtain(): ImageBitmap = texture ?: render().also { texture = it }

    /** Lets the texture go; the next plinth to need it grows it again */
    @Synchronized
    fun clear() {
        texture = null
    }

    private fun render(): ImageBitmap {
        val px = IntArray(W * H)
        val dark = 0xFF2E1A0E.toInt()
        val mid = 0xFF5A3720.toInt()
        val light = 0xFF8A5A34.toInt()
        //Knots: centre, horizontal and vertical reach
        val knots = listOf(floatArrayOf(W * 0.28f, H * 0.62f, 46f, 15f), floatArrayOf(W * 0.78f, H * 0.2f, 30f, 10f))
        var seed = 1958
        fun noise(): Float {
            seed = seed * 1103515245 + 12345
            return ((seed ushr 16) and 0x7fff) / 32767f
        }
        for (y in 0 until H) {
            for (x in 0 until W) {
                var warp = 10f * sin(x * 0.0105f + 1.3f) + 4f * sin(x * 0.031f + y * 0.006f) + 2f * sin(x * 0.083f)
                for (k in knots) {
                    val dx = (x - k[0]) / k[2]
                    val dy = (y - k[1]) / k[3]
                    warp += 16f * exp(-(dx * dx + dy * dy)) * (if (y < k[1]) -1f else 1f)
                }
                val ring = (y + warp) * 0.19f
                //Growth rings: soft bands with a sharper late-wood edge
                val band = 0.5f + 0.5f * sin(ring + 0.9f * sin(ring * 0.31f))
                val late = band * band * band
                //Pores: fine dark dashes along the grain
                val pore = if (noise() < 0.035f + 0.05f * late) 0.22f else 0f
                //Figure: broad light and dark streaks across the board
                val figure = 0.5f + 0.5f * sin(x * 0.006f + sin(y * 0.02f) * 0.8f)
                val t = (0.25f + 0.55f * (1f - late) * (0.7f + 0.3f * figure) - pore + (noise() - 0.5f) * 0.06f).coerceIn(0f, 1f)
                px[y * W + x] = if (t < 0.5f) mix(dark, mid, t * 2f) else mix(mid, light, (t - 0.5f) * 2f)
            }
        }
        return Bitmap.createBitmap(px, W, H, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    /** Opaque ARGB blend, channel by channel (fast enough for every pixel) */
    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val ca = (a shr shift) and 0xFF
            val cb = (b shr shift) and 0xFF
            return (ca + (cb - ca) * t).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
