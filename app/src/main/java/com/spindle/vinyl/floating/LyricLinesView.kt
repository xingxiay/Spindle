package com.spindle.vinyl.floating

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import com.spindle.vinyl.core.LyricWord
import com.spindle.vinyl.ui.lyrics.sungChars
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 *  The floating lyrics' rows ([LyricRow], top to bottom), drawn with a soft dark halo so they read
 *  over any wallpaper or app: the line being sung large and bright, the others smaller and dimmer
 *  the further they are from it. The height depends on the text size and the rows' [Slot]s only,
 *  never on the words, so the window doesn't jump from line to line. New rows roll up into place
 *  while the old ones lift away and fade: a short animation, after which nothing runs until the
 *  next line. A row too wide for the window shrinks a little, then ends in "…".
 */
internal class LyricLinesView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    /** The line being sung */
    private val strongPaint = textPaint(weight = 600)
    /** Every other row */
    private val softPaint = textPaint(weight = 500)
    private val strongMetrics = Paint.FontMetrics()
    private val softMetrics = Paint.FontMetrics()

    private var textColor = Color.WHITE
    /** 0..1: how strong the dark halo is; less is needed on a more opaque glass */
    private var halo = 1f

    private var current: Frame? = null
    private var leaving: Frame? = null
    /** 0 → 1 while [current] replaces [leaving] */
    private var progress = 1f
    private var animator: ValueAnimator? = null

    /** Where the song is, for a row filled word by word; [running] while it plays */
    private var clock: (() -> Long)? = null
    private var running = false
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    /** A row fitted to the width: [text] cut short if need be, at the [size] actually used; [starts]: where its words begin in it */
    private class Fitted(val row: LyricRow, val text: CharSequence, val size: Float) {
        val starts: List<Int>? = row.words?.runningFold(0) { at, w -> at + w.text.length }
    }

    private class Frame(val rows: List<LyricRow>, val fitted: List<Fitted>)

    private fun textPaint(weight: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        strokeJoin = Paint.Join.ROUND
    }

    /** The size in sp of the line being sung (the other rows are their [Slot.scale] of it), the words' ARGB and the glass's opacity. */
    fun setStyle(textSizeSp: Float, color: Int, background: Float) {
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSizeSp, resources.displayMetrics)
        val resized = size != strongPaint.textSize
        strongPaint.textSize = size
        softPaint.textSize = size
        strongPaint.getFontMetrics(strongMetrics)
        softPaint.getFontMetrics(softMetrics)
        textColor = color
        halo = FloatingColors.halo(background)
        if (resized) {
            requestLayout()
            refit()
        }
        invalidate()
    }

    /** Where the song is now, and whether it is moving: a row with words fills as they are sung. */
    fun setClock(position: () -> Long, playing: Boolean) {
        clock = position
        val was = running
        running = playing
        if (was != playing) invalidate()
    }

    /** Shows [rows]; with [animate], the previous ones make way for them. */
    fun setRows(rows: List<LyricRow>, animate: Boolean) {
        if (rows == current?.rows && (animator == null || !animate)) return
        animator?.cancel()
        val old = current
        if (old == null || old.rows.map { it.slot } != rows.map { it.slot }) requestLayout()
        current = fit(rows)
        leaving = if (animate) old else null
        contentDescription = rows.map { it.text }.filter { it.isNotBlank() }.joinToString("\n")
        if (leaving == null || !isAttachedToWindow) {
            leaving = null
            progress = 1f
            invalidate()
            return
        }
        progress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = TRANSITION_MS
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    leaving = null
                    progress = 1f
                    animator = null
                    invalidate()
                }
            })
            start()
        }
    }

    /** Height of the rows plus padding, whatever they say. */
    fun preferredHeight(): Int {
        val rows = current?.rows?.takeIf { it.isNotEmpty() } ?: return paddingTop + paddingBottom
        return ceil(tops(rows).last() + rowHeight(rows.last().slot)).toInt() + paddingBottom
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(preferredHeight(), heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        refit()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.end()
    }

    override fun onDraw(canvas: Canvas) {
        val p = progress
        val now = current ?: return
        //One row's step: the line after the one being sung takes its place
        val step = rollStep(now.rows)
        //The old words go quickly; the new ones take the whole transition to settle
        leaving?.let { draw(canvas, it, alpha = (1f - p * 1.8f).coerceAtLeast(0f), dy = -step * p) }
        draw(canvas, now, alpha = p, dy = step * (1f - p))
    }

    private fun draw(canvas: Canvas, frame: Frame, alpha: Float, dy: Float) {
        if (alpha <= 0f) return
        val x = width / 2f
        val tops = tops(frame.rows)
        frame.fitted.forEachIndexed { i, f ->
            if (f.text.isBlank()) return@forEachIndexed
            val slot = f.row.slot
            val paint = paintFor(slot)
            val metrics = if (slot == Slot.Current) strongMetrics else softMetrics
            //Centred in the row's height, whatever size it had to shrink to
            val rowH = rowHeight(slot)
            val scale = f.size / paint.textSize
            val baseline = tops[i] + dy + (rowH - metrics.height() * scale) / 2f - metrics.ascent * scale
            val words = f.row.words
            val starts = f.starts
            val t = clock?.invoke()
            if (words != null && starts != null && t != null && f.row.slot == Slot.Current) drawSung(canvas, f, words, starts, t, paint, x, baseline, alpha)
            else drawRow(canvas, f.text, f.size, paint, colorFor(f.row), slot, x, baseline, alpha)
        }
    }

    /**
     *  The line being sung, filled word by word: all of it in [UNSUNG_DIM] first, then the part
     *  sung so far in full colour, softened at its edge. It redraws [SUNG_FRAME_MS] apart while a
     *  word is under way (not every frame: it's a window over other apps), and not at all between.
     */
    private fun drawSung(canvas: Canvas, f: Fitted, words: List<LyricWord>, starts: List<Int>, t: Long, paint: TextPaint, x: Float, baseline: Float, alpha: Float) {
        val text = f.text
        drawRow(canvas, text, f.size, paint, ColorUtils.blendARGB(textColor, UNSUNG_TOWARDS, UNSUNG_DIM), Slot.Current, x, baseline, alpha)
        //A row cut short with "…" fills no further than the words it shows
        val sung = sungChars(words, starts, t).coerceAtMost(text.length.toFloat())
        if (sung > 0f) {
            val base = paint.textSize
            paint.textSize = f.size
            val left = x - paint.measureText(text, 0, text.length) / 2f
            val i = sung.toInt()
            val reached = left + paint.measureText(text, 0, i) +
                if (i < text.length) paint.measureText(text, i, i + 1) * (sung - i) else 0f
            val half = SUNG_FEATHER_DP * density / 2f
            fill.set(paint)
            fill.style = Paint.Style.FILL
            //A soft glow of its own colour, so the sung part stands out from the rest
            fill.setShadowLayer(SUNG_GLOW_DP * density, 0f, 0f, ColorUtils.setAlphaComponent(textColor, (255 * SUNG_GLOW_ALPHA * alpha).roundToInt()))
            fill.shader = LinearGradient(reached - half, 0f, reached + half, 0f, textColor, textColor and 0x00FFFFFF, Shader.TileMode.CLAMP)
            fill.alpha = (Color.alpha(textColor) * alpha).roundToInt()
            canvas.save()
            canvas.clipRect(0f, 0f, reached + half, height.toFloat())
            canvas.drawText(text, 0, text.length, x, baseline, fill)
            canvas.restore()
            fill.shader = null
            fill.clearShadowLayer()
            paint.textSize = base
        }
        if (!running || leaving != null) return
        //Next: soon while a word is being sung, at the next word's start in a pause, never once the line is done
        val next = words.firstOrNull { it.endMs > t } ?: return
        val wait = if (t < next.startMs) next.startMs - t else SUNG_FRAME_MS
        postInvalidateDelayed(wait.coerceIn(SUNG_FRAME_MS, 60_000L))
    }

    /** One row: a thin dark outline under the words, then the words with a soft shadow. */
    private fun drawRow(canvas: Canvas, text: CharSequence, size: Float, paint: TextPaint, color: Int, slot: Slot, x: Float, baseline: Float, alpha: Float) {
        val base = paint.textSize
        paint.textSize = size
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.09f
        paint.clearShadowLayer()
        paint.color = Color.BLACK
        //Dimmer rows need less of an edge to read
        paint.alpha = (255 * OUTLINE_ALPHA * halo * (1f - 0.4f * slot.dim) * alpha).roundToInt()
        canvas.drawText(text, 0, text.length, x, baseline, paint)

        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = (Color.alpha(color) * alpha).roundToInt()
        val shadowAlpha = (255 * SHADOW_ALPHA * max(halo, 0.5f) * alpha).roundToInt()
        paint.setShadowLayer(4f * density, 0f, density, Color.argb(shadowAlpha, 0, 0, 0))
        canvas.drawText(text, 0, text.length, x, baseline, paint)
        paint.textSize = base
    }

    /** Toward grey with distance from the line being sung; opaque, so the outline never shows through. */
    private fun colorFor(row: LyricRow): Int {
        val dim = if (row.slot == Slot.Current && row.standIn) STAND_IN_DIM else row.slot.dim
        return if (dim == 0f) textColor else ColorUtils.blendARGB(textColor, DIM_TOWARDS, dim)
    }

    private fun paintFor(slot: Slot): TextPaint = if (slot == Slot.Current) strongPaint else softPaint

    private fun rowHeight(slot: Slot): Float = (if (slot == Slot.Current) strongMetrics else softMetrics).height() * slot.scale

    /** Where each row starts, from the top of the view; a translation sits closer to its line than rows do to each other */
    private fun tops(rows: List<LyricRow>): FloatArray {
        val tops = FloatArray(rows.size)
        var y = paddingTop.toFloat()
        rows.forEachIndexed { i, row ->
            if (i > 0) y += if (row.slot == Slot.Translation) TRANSLATION_GAP_DP * density else ROW_GAP_DP * density
            tops[i] = y
            y += rowHeight(row.slot)
        }
        return tops
    }

    /** How far the rows roll on a new line: from the line being sung to the row after it (and its translation), or a little if there is none. */
    private fun rollStep(rows: List<LyricRow>): Float {
        val at = rows.indexOfFirst { it.slot == Slot.Current }
        var next = at + 1
        while (next < rows.size && rows[next].slot == Slot.Translation) next++
        if (at < 0 || next >= rows.size) return rowHeight(Slot.Current) * 0.45f
        val tops = tops(rows)
        return tops[next] - tops[at]
    }

    private fun refit() {
        current = current?.let { fit(it.rows) }
        leaving = leaving?.let { fit(it.rows) }
    }

    private fun fit(rows: List<LyricRow>) = Frame(rows, rows.map { fitRow(it) })

    /** The row at its size if it fits; else shrunk up to [MIN_SHRINK], and cut short with "…" if still too wide. */
    private fun fitRow(row: LyricRow): Fitted {
        val paint = paintFor(row.slot)
        val base = paint.textSize
        val size = base * row.slot.scale
        val room = (width - paddingLeft - paddingRight).toFloat()
        if (room <= 0f || row.text.isEmpty()) return Fitted(row, row.text, size)
        paint.textSize = size
        val wide = paint.measureText(row.text)
        if (wide <= room) {
            paint.textSize = base
            return Fitted(row, row.text, size)
        }
        val shrunk = max(size * MIN_SHRINK, size * room / wide)
        paint.textSize = shrunk
        val cut = TextUtils.ellipsize(row.text, paint, room, TextUtils.TruncateAt.END)
        paint.textSize = base
        return Fitted(row, cut, shrunk)
    }

    private fun Paint.FontMetrics.height(): Float = descent - ascent

    private companion object {
        const val MIN_SHRINK = 0.8f
        /** How far a stand-in for the line being sung goes toward [DIM_TOWARDS] */
        const val STAND_IN_DIM = 0.25f
        val DIM_TOWARDS = Color.rgb(128, 128, 136)
        const val ROW_GAP_DP = 4f
        const val TRANSLATION_GAP_DP = 1f
        const val OUTLINE_ALPHA = 0.5f
        const val SHADOW_ALPHA = 0.85f
        const val TRANSITION_MS = 360L
        /** The words still to come in the line being sung go this far toward [UNSUNG_TOWARDS]: well apart from the sung ones */
        const val UNSUNG_DIM = 0.58f
        val UNSUNG_TOWARDS = Color.rgb(92, 92, 100)
        const val SUNG_GLOW_DP = 5f
        const val SUNG_GLOW_ALPHA = 0.55f
        const val SUNG_FEATHER_DP = 12f
        /** About 30 a second: smooth enough for a fill, light enough for a window that's always up */
        const val SUNG_FRAME_MS = 33L
    }
}
