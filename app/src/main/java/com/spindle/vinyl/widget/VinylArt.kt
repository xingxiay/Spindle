package com.spindle.vinyl.widget

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import com.spindle.vinyl.core.ArtPalette
import com.spindle.vinyl.core.DiscStyle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 *  Draws the vinyl record for the widget and the pinned notification with android.graphics.Canvas.
 *
 *  Three compositions, each matching a spinning-layer drawable (res/drawable/widget_spin_*.xml) so
 *  the system-animated overlay lands exactly on the disc:
 *  - [disc]: a centred record (radius 47 % of the square) - widget_spin_disc.xml
 *  - [deck]: a record placed for a turntable deck with room for the tonearm - widget_spin_deck.xml,
 *    widget_arm_*.xml
 *  - [sleeveRecord] + [sleeveCover]: a 1.4 : 1 composition of a square album sleeve with the record
 *    sliding half out of it, split in two layers so the spinning layer can sit between them -
 *    widget_spin_sleeve.xml
 *  - [turntableRecord]: the record on the turntable widget's platter, a 1.18 : 1 composition -
 *    widget_tt_deck.xml, widget_spin_tt.xml, widget_tt_arm_*.xml
 *
 *  Results are cached by (art, style, tint, size, angle bucket); rendering is pure CPU and safe off
 *  the main thread. Bitmaps are returned shared/immutable where supported, so RemoteViews can
 *  parcel them without copying.
 */
object VinylArt {
    /** Static discs are drawn at the shown angle rounded to this many degrees. */
    const val ANGLE_STEP = 5

    /** Width / height of the sleeve composition. */
    const val SLEEVE_ASPECT = 1.4f

    // Geometry shared with the XML drawables: keep in sync with widget_spin_*.xml and widget_arm_*.xml
    private const val DISC_R = 0.47f
    private const val DECK_CX = 0.42f
    private const val DECK_CY = 0.56f
    private const val DECK_R = 0.40f
    private const val SLEEVE_X = 0.03f
    private const val SLEEVE_Y = 0.03f
    private const val SLEEVE_SIZE = 0.90f
    private const val RECORD_CX = 0.93f
    private const val RECORD_CY = 0.48f
    private const val RECORD_R = 0.435f

    /** Width / height of the turntable composition (widget_tt_deck.xml: viewport 118 x 100). */
    const val TURNTABLE_ASPECT = 1.18f
    private const val TT_CX = 0.50f
    private const val TT_CY = 0.50f
    private const val TT_R = 0.44f

    /** Label radius / disc radius (widget_spin_face.xml prints the label rim at 42 %). */
    private const val LABEL = 0.42f

    /** Spindle's own warm amber, for records without art or palette. */
    const val BRAND = 0xFFFF8A3D.toInt()

    private val cache = object : LruCache<String, Bitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val artCache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    /** Lets go of the rendered records (up to 14 MB) while the app is out of sight; they are drawn again when asked for. */
    fun trimMemory() {
        cache.evictAll()
        artCache.evictAll()
    }

    /** A centred record filling [sizePx] square (with room for its shadow). */
    fun disc(art: Bitmap?, artKey: String, palette: ArtPalette?, style: DiscStyle, sizePx: Int, angle: Float): Bitmap =
        cached("disc", art, artKey, palette, style, sizePx, angle) {
            val s = sizePx.toFloat()
            createBitmap(sizePx, sizePx).also { drawDisc(Canvas(it), s / 2, s / 2, s * DISC_R, art, artKey, palette, style, angle) }
        }

    /** The record as it sits on a turntable deck: lower left, leaving the top right for the tonearm. */
    fun deck(art: Bitmap?, artKey: String, palette: ArtPalette?, style: DiscStyle, sizePx: Int, angle: Float): Bitmap =
        cached("deck", art, artKey, palette, style, sizePx, angle) {
            val s = sizePx.toFloat()
            createBitmap(sizePx, sizePx).also {
                drawDisc(Canvas(it), s * DECK_CX, s * DECK_CY, s * DECK_R, art, artKey, palette, style, angle)
            }
        }

    /** Bottom layer of the sleeve composition: just the record, half of which the sleeve will cover. */
    fun sleeveRecord(art: Bitmap?, artKey: String, palette: ArtPalette?, style: DiscStyle, heightPx: Int, angle: Float): Bitmap =
        cached("record", art, artKey, palette, style, heightPx, angle) {
            val h = heightPx.toFloat()
            createBitmap((h * SLEEVE_ASPECT).roundToInt(), heightPx).also {
                drawDisc(Canvas(it), h * RECORD_CX, h * RECORD_CY, h * RECORD_R, art, artKey, palette, style, angle)
            }
        }

    /** The record as it lies on the turntable widget's platter (in units of the height: centre (0.5, 0.5), radius 0.44). */
    fun turntableRecord(art: Bitmap?, artKey: String, palette: ArtPalette?, style: DiscStyle, heightPx: Int, angle: Float): Bitmap =
        cached("turntable", art, artKey, palette, style, heightPx, angle) {
            val h = heightPx.toFloat()
            createBitmap((h * TURNTABLE_ASPECT).roundToInt(), heightPx).also {
                drawDisc(Canvas(it), h * TT_CX, h * TT_CY, h * TT_R, art, artKey, palette, style, angle)
            }
        }

    /** Top layer of the sleeve composition: the album sleeve and the shadow it casts on the record. */
    fun sleeveCover(art: Bitmap?, artKey: String, palette: ArtPalette?, heightPx: Int): Bitmap =
        cached("sleeve", art, artKey, palette, null, heightPx, 0f) {
            val h = heightPx.toFloat()
            createBitmap((h * SLEEVE_ASPECT).roundToInt(), heightPx).also { drawSleeve(Canvas(it), h, art, artKey, palette) }
        }

    private inline fun cached(
        kind: String, art: Bitmap?, artKey: String, palette: ArtPalette?, style: DiscStyle?,
        size: Int, angle: Float, render: () -> Bitmap,
    ): Bitmap {
        val key = "$kind|${if (art != null) artKey else ""}|${palette?.vibrant}|$style|$size|${SurfaceState.angleBucket(angle)}"
        cache.get(key)?.let { return it }
        val rendered = render()
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) rendered.asShared() else rendered
        cache.put(key, bitmap)
        return bitmap
    }

    // ------------------------------------------------------------------------------------- disc

    private fun drawDisc(
        c: Canvas, cx: Float, cy: Float, r: Float,
        art: Bitmap?, artKey: String, palette: ArtPalette?, style: DiscStyle, angle: Float,
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val seed = artKey.hashCode()

        // Soft contact shadow. A translucent record must show the surface through it, not its own
        // shadow, so the shadow is cut away under the disc.
        p.color = Color.BLACK
        p.alpha = when (style) {
            DiscStyle.Classic -> 120
            DiscStyle.Tinted -> 70
            DiscStyle.Clear -> 50
        }
        p.maskFilter = BlurMaskFilter(r * 0.045f, BlurMaskFilter.Blur.NORMAL)
        c.drawCircle(cx, cy + r * 0.028f, r * 0.985f, p)
        p.maskFilter = null
        if (style != DiscStyle.Classic) {
            p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            c.drawCircle(cx, cy, r, p)
            p.xfermode = null
        }

        // Body: a little lighter towards the light (top left)
        p.color = Color.WHITE
        p.shader = RadialGradient(
            cx - r * 0.2f, cy - r * 0.25f, r * 1.3f, bodyColors(style, palette), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r, p)

        // Static sheen: the bow-tie reflection of a fixed light, across the grooved band
        val inner = r * 0.47f
        val outer = r * 0.975f
        val hi = if (style == DiscStyle.Classic) 0x3C else 0x4C
        fun w(a: Int) = Color.argb(a.coerceIn(0, 255), 255, 255, 255)
        val clear = w(0)
        p.shader = SweepGradient(
            cx, cy,
            intArrayOf(clear, clear, w(hi * 65 / 100), clear, clear, w(hi / 8), clear, clear, w(hi), clear, clear, w(hi / 6), clear, clear),
            floatArrayOf(0f, 0.08f, 0.125f, 0.17f, 0.335f, 0.375f, 0.415f, 0.565f, 0.625f, 0.685f, 0.835f, 0.875f, 0.915f, 1f),
        )
        p.style = Paint.Style.STROKE
        p.strokeWidth = outer - inner
        c.drawCircle(cx, cy, (inner + outer) / 2, p)
        p.shader = null

        // Grooves: fine concentric lines of random tone; their density/brightness drifts from track to
        // track, like the loud and quiet passages of a real pressing
        val rnd = Random(seed)
        val pitch = max(1f, r / 160f)
        val phase = (seed and 0xFF) / 40f
        var rr = r * 0.49f
        while (rr < r * 0.955f) {
            val tone = 0.7f + 0.6f * (0.5f + 0.5f * sin(rr / r * 41f + phase))
            p.strokeWidth = pitch * 0.42f
            if (rnd.nextBoolean()) {
                p.color = Color.WHITE
                p.alpha = ((6 + rnd.nextInt(11)) * tone).toInt()
            } else {
                p.color = Color.BLACK
                p.alpha = ((28 + rnd.nextInt(40)) * tone).toInt()
            }
            c.drawCircle(cx, cy, rr, p)
            rr += pitch * (0.85f + rnd.nextFloat() * 0.3f)
        }

        // Track gaps: smooth, darker bands with a thin glossy line
        for (gap in trackGaps(seed)) {
            val gr = r * gap
            p.color = Color.BLACK
            p.alpha = 46
            p.strokeWidth = max(1.2f, r * 0.014f)
            c.drawCircle(cx, cy, gr, p)
            p.color = Color.WHITE
            p.alpha = 30
            p.strokeWidth = max(0.6f, r * 0.004f)
            c.drawCircle(cx, cy, gr, p)
        }

        // Run-out with its lock groove, and the edge of the grooved area
        p.color = Color.WHITE
        p.alpha = 30
        p.strokeWidth = max(0.6f, pitch * 0.5f)
        c.drawCircle(cx, cy, r * 0.455f, p)
        p.color = Color.BLACK
        p.alpha = 60
        c.drawCircle(cx, cy, r * 0.487f, p)
        c.drawCircle(cx, cy, r * 0.957f, p)

        // Rim: a bevel catching the light, then a crisp outer edge
        p.color = Color.WHITE
        p.alpha = 42
        p.strokeWidth = max(0.8f, r * 0.007f)
        c.drawCircle(cx, cy, r * 0.988f, p)
        p.color = Color.BLACK
        p.alpha = 100
        p.strokeWidth = 1f
        c.drawCircle(cx, cy, r - 0.5f, p)

        // Label
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        val lr = r * LABEL
        val labelArt = art?.let { scaledArt(it, artKey, (lr * 2).roundToInt()) }
        if (labelArt != null) {
            val shader = BitmapShader(labelArt, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = lr * 2 / min(labelArt.width, labelArt.height)
            shader.setLocalMatrix(Matrix().apply {
                setTranslate(-labelArt.width / 2f, -labelArt.height / 2f)
                postScale(scale, scale)
                postRotate(angle)
                postTranslate(cx, cy)
            })
            p.shader = shader
            c.drawCircle(cx, cy, lr, p)
        } else {
            drawDefaultLabel(c, cx, cy, lr, palette, angle, p)
        }
        // Paper edge, a faint vignette and a soft static gloss from the light
        p.shader = RadialGradient(cx, cy, lr, intArrayOf(0, 0, 0x38000000), floatArrayOf(0f, 0.84f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, lr, p)
        p.shader = LinearGradient(cx - lr, cy - lr, cx + lr * 0.25f, cy + lr * 0.25f, 0x24FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, lr, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.color = 0x47000000
        p.strokeWidth = max(1f, r * 0.006f)
        c.drawCircle(cx, cy, lr, p)

        // Spindle hole with the platter's metal spindle through it
        val hr = max(1.2f, r * 0.036f)
        p.style = Paint.Style.FILL
        p.color = 0xE60E0E10.toInt()
        c.drawCircle(cx, cy, hr, p)
        p.shader = RadialGradient(
            cx - hr * 0.3f, cy - hr * 0.35f, hr * 0.9f,
            intArrayOf(0xFFF4F4F7.toInt(), 0xFFA9A9B1.toInt(), 0xFF55555C.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, hr * 0.66f, p)
        p.shader = null
    }

    /** Gradient stops of the vinyl itself, translucent for Tinted and Clear. */
    private fun bodyColors(style: DiscStyle, palette: ArtPalette?): IntArray = when (style) {
        DiscStyle.Classic -> intArrayOf(0xFF1D1D21.toInt(), 0xFF111113.toInt(), 0xFF070709.toInt())
        DiscStyle.Tinted -> {
            val base = SurfaceColors.seed(palette)
            intArrayOf(
                ColorUtils.setAlphaComponent(ColorUtils.blendARGB(base, Color.WHITE, 0.12f), 0xDC),
                ColorUtils.setAlphaComponent(ColorUtils.blendARGB(base, Color.BLACK, 0.12f), 0xD4),
                ColorUtils.setAlphaComponent(ColorUtils.blendARGB(base, Color.BLACK, 0.42f), 0xE6),
            )
        }
        DiscStyle.Clear -> intArrayOf(0x7A9AA3AE, 0x6A6F7782, 0x99343840.toInt())
    }

    /** 4-6 gaps between tracks at radii (fraction of the disc) unique to each album. */
    private fun trackGaps(seed: Int): List<Float> {
        val rnd = Random(seed * 31 + 7)
        val count = 4 + rnd.nextInt(3)
        val span = 0.93f - 0.53f
        return List(count) { i -> 0.53f + span * (i + 0.25f + rnd.nextFloat() * 0.5f) / count }
    }

    /** A printed paper label for records without art: warm gradient, rim rings, a small mark. */
    private fun drawDefaultLabel(c: Canvas, cx: Float, cy: Float, lr: Float, palette: ArtPalette?, angle: Float, p: Paint) {
        val base = SurfaceColors.seed(palette)
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            cx, cy - lr * 0.3f, lr * 1.3f,
            intArrayOf(ColorUtils.blendARGB(base, Color.WHITE, 0.14f), base, ColorUtils.blendARGB(base, Color.BLACK, 0.38f)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, lr, p)
        p.shader = null

        c.save()
        c.rotate(angle, cx, cy)
        p.style = Paint.Style.STROKE
        p.color = Color.WHITE
        p.strokeWidth = max(0.6f, lr * 0.025f)
        p.alpha = 72
        c.drawCircle(cx, cy, lr * 0.86f, p)
        p.alpha = 44
        c.drawCircle(cx, cy, lr * 0.79f, p)
        p.alpha = 160
        p.strokeWidth = max(0.8f, lr * 0.05f)
        p.strokeCap = Paint.Cap.ROUND
        c.drawArc(RectF(cx - lr * 0.22f, cy - lr * 0.64f, cx + lr * 0.22f, cy - lr * 0.2f), 200f, 140f, false, p)
        p.alpha = 96
        p.strokeWidth = max(0.8f, lr * 0.045f)
        c.drawLine(cx - lr * 0.32f, cy + lr * 0.4f, cx + lr * 0.32f, cy + lr * 0.4f, p)
        p.alpha = 60
        c.drawLine(cx - lr * 0.2f, cy + lr * 0.54f, cx + lr * 0.2f, cy + lr * 0.54f, p)
        p.strokeCap = Paint.Cap.BUTT
        p.style = Paint.Style.FILL
        p.alpha = 190
        c.drawCircle(cx, cy - lr * 0.42f, lr * 0.05f, p)
        c.restore()
    }

    // ----------------------------------------------------------------------------------- sleeve

    private fun drawSleeve(c: Canvas, h: Float, art: Bitmap?, artKey: String, palette: ArtPalette?) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val s = h * SLEEVE_SIZE
        val rect = RectF(h * SLEEVE_X, h * SLEEVE_Y, h * SLEEVE_X + s, h * SLEEVE_Y + s)
        val corner = s * 0.028f

        // Shadow under the sleeve
        p.color = Color.BLACK
        p.alpha = 96
        p.maskFilter = BlurMaskFilter(h * 0.03f, BlurMaskFilter.Blur.NORMAL)
        c.drawRoundRect(RectF(rect).apply { offset(0f, h * 0.018f) }, corner, corner, p)
        p.maskFilter = null

        // The shadow the sleeve's open edge casts onto the record sliding out of it
        p.shader = LinearGradient(rect.right, 0f, rect.right + h * 0.07f, 0f, 0x73000000, 0, Shader.TileMode.CLAMP)
        c.drawCircle(h * RECORD_CX, h * RECORD_CY, h * RECORD_R, p)

        // Cover art (centre-cropped) or a designed default sleeve; opaque card, so reset the
        // alpha the shadows above left on the paint
        p.alpha = 255
        val cover = art?.let { scaledArt(it, artKey, s.roundToInt()) }
        if (cover != null) {
            val shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = max(rect.width() / cover.width, rect.height() / cover.height)
            shader.setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(rect.centerX() - cover.width * scale / 2, rect.centerY() - cover.height * scale / 2)
            })
            p.shader = shader
            c.drawRoundRect(rect, corner, corner, p)
        } else {
            drawDefaultSleeve(c, rect, corner, palette, p)
        }

        // Ring wear: the record's outline pressed through the card over the years
        val ring = h * RECORD_R * 0.98f
        p.shader = null
        p.style = Paint.Style.STROKE
        p.color = Color.WHITE
        p.alpha = 16
        p.strokeWidth = s * 0.018f
        c.drawCircle(rect.centerX(), rect.centerY(), ring, p)
        p.color = Color.BLACK
        p.alpha = 14
        p.strokeWidth = s * 0.008f
        c.drawCircle(rect.centerX(), rect.centerY(), ring - s * 0.013f, p)

        // Gloss of the laminated card
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(rect.left, rect.top, rect.left + s * 0.55f, rect.top + s * 0.55f, 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, corner, corner, p)
        p.shader = null

        // Edges: a light inner bevel, and the darker open side the record comes out of
        val sw = max(1f, s * 0.004f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = sw
        p.color = Color.WHITE
        p.alpha = 48
        c.drawRoundRect(RectF(rect).apply { inset(sw / 2, sw / 2) }, corner, corner, p)
        p.color = Color.BLACK
        p.alpha = 80
        p.strokeWidth = max(1f, s * 0.006f)
        c.drawLine(rect.right - sw, rect.top + corner, rect.right - sw, rect.bottom - corner, p)
    }

    /** Minimal sleeve for tracks without art: a diagonal gradient with concentric circles. */
    private fun drawDefaultSleeve(c: Canvas, rect: RectF, corner: Float, palette: ArtPalette?, p: Paint) {
        val base = SurfaceColors.seed(palette)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(ColorUtils.blendARGB(base, Color.WHITE, 0.3f), base, ColorUtils.blendARGB(base, 0xFF1A0B24.toInt(), 0.6f)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRoundRect(rect, corner, corner, p)
        p.shader = null
        val s = rect.width()
        p.style = Paint.Style.STROKE
        p.color = Color.WHITE
        p.strokeWidth = s * 0.012f
        p.alpha = 64
        c.drawCircle(rect.centerX(), rect.centerY(), s * 0.24f, p)
        p.alpha = 36
        c.drawCircle(rect.centerX(), rect.centerY(), s * 0.34f, p)
        p.style = Paint.Style.FILL
        p.alpha = 230
        c.drawCircle(rect.centerX(), rect.centerY(), s * 0.065f, p)
    }

    // -------------------------------------------------------------------------------------- art

    /**
     *  The art reduced by repeated halving to just above [targetPx] (one big bilinear step would
     *  alias), converted to a software bitmap a Canvas can sample. Null if it can't be read.
     */
    private fun scaledArt(art: Bitmap, artKey: String, targetPx: Int): Bitmap? {
        val target = ((targetPx + 63) / 64 * 64).coerceAtLeast(64)
        val key = "$artKey|$target"
        artCache.get(key)?.let { return it }
        var b = if (art.config == Bitmap.Config.ARGB_8888 || art.config == Bitmap.Config.RGB_565) art
        else art.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        while (min(b.width, b.height) / 2 >= target) {
            b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        }
        artCache.put(key, b)
        return b
    }
}
