package com.spindle.vinyl.floating

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Application
import android.app.Dialog
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import com.spindle.vinyl.R
import com.spindle.vinyl.core.BurnIn
import com.spindle.vinyl.core.FLOATING_TEXT_MAX
import com.spindle.vinyl.core.FLOATING_TEXT_MIN
import com.spindle.vinyl.core.FLOATING_TEXT_STEP
import com.spindle.vinyl.core.FloatingLines
import com.spindle.vinyl.core.PlayerHub
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 *  The floating lyrics' window over other apps (TYPE_APPLICATION_OVERLAY): a rounded pane of
 *  album-tinted glass holding [LyricLinesView], and below it, for a few seconds after a tap, the
 *  controls (in one row, or two if the window is narrow). Drag it to move it, pinch it to make the
 *  words and the window bigger or smaller together; it always stays inside the screen, clear of
 *  the system bars.
 *
 *  It is a [Dialog]'s window only because that is the public way to get a window whose background
 *  blurs just what is behind it (Android 12+, when the device allows cross-window blur): the blur
 *  follows the pane's rounded outline, and nothing else on screen is blurred. Locked, the window
 *  takes no touches at all ([WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE]) and is drawn at the
 *  opacity Android 12+ requires for touches to pass through an overlay to the app beneath.
 *
 *  Each showing gets a window of its own (a background blur stays tied to the window it was
 *  first shown in), which [hide] removes. Adding it fails without the overlay permission; [show]
 *  then answers false and nothing is left behind. Main thread only.
 */
internal class LyricsWindow(app: Application, private val listener: Listener) {

    interface Listener {
        /** The user moved the window: where to, as fractions of the room beside and above it */
        fun onMoved(x: Float, y: Float)
        /** Any touch; holds off hiding the window after a pause */
        fun onTouched()
        fun onLock()
        /** One step bigger (+1) or smaller (-1) */
        fun onTextSize(step: Int)
        /** A pinch ended: the text size and width setting it left, and where the window now sits (see [onMoved]) */
        fun onResized(textSizeSp: Float, width: Float, x: Float, y: Float)
        /** On to the next of [FloatingLines]' choices */
        fun onLines()
        fun onClose()
    }

    /** How the window looks and where it sits, from settings and the album */
    data class Look(
        val textSizeSp: Float,
        val textColor: Int,
        /** Opaque; [background] is its alpha */
        val panelColor: Int,
        val background: Float,
        val locked: Boolean,
        val canShrink: Boolean,
        val canGrow: Boolean,
        val lines: FloatingLines,
        /** The width setting, see [FloatingWidth] */
        val width: Float,
        /** Fractions of the room beside and above the window, see [Listener.onMoved] */
        val x: Float,
        val y: Float,
    )

    private val context: Context = overlayContext(app)
    private val wm = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val hideControls = Runnable { setControls(false) }

    private val panel = GradientDrawable()
    private val lines = LyricLinesView(context)
    private val controls = LinearLayout(context)
    private val root = LinearLayout(context)
    /** The controls' two halves: side by side in a wide window, one above the other in a narrow one */
    private val playRow = LinearLayout(context)
    private val toolRow = LinearLayout(context)
    private val buttons = ArrayList<ImageButton>()
    private val playPause: ImageButton
    private val shrink: ImageButton
    private val grow: ImageButton
    private val linesButton: ImageButton
    private val playDisc = GradientDrawable().apply { shape = GradientDrawable.OVAL }

    private var dialog: Dialog? = null
    private var look: Look? = null
    private var playing = false
    private var controlsShown = false
    private var controlRows = 1
    private var dragging = false
    /** Burn-in protection's pixel shift, added to where the settings put the window */
    private var shiftX = 0
    private var shiftY = 0
    /** While a pinch is resizing the window: the text size and width it has reached, ahead of the settings */
    private var pinch: Pinch? = null
    /** What a drag or pinch has just set, until the settings come back with it (see [holding]) */
    private var held: Held? = null

    private class Held(val x: Float, val y: Float, val textSizeSp: Float, val width: Float, val until: Long)

    /**
     *  [look] with the place and size a drag or pinch has just set, while the settings haven't caught up
     *  yet: saving them takes a moment, and a look from before (the touch itself redraws the window) would
     *  put the window back where it was for a frame or two, then on its new place again.
     */
    private fun holding(look: Look): Look {
        val h = held ?: return look
        val caughtUp = abs(look.x - h.x) < 1e-4f && abs(look.y - h.y) < 1e-4f &&
            abs(look.textSizeSp - h.textSizeSp) < 1e-3f && abs(look.width - h.width) < 1e-4f
        //Not forever: should saving fail, the settings have the last word
        if (caughtUp || SystemClock.uptimeMillis() > h.until) {
            held = null
            return look
        }
        return look.copy(
            x = h.x, y = h.y, textSizeSp = h.textSizeSp, width = h.width,
            canShrink = h.textSizeSp > FLOATING_TEXT_MIN, canGrow = h.textSizeSp < FLOATING_TEXT_MAX,
        )
    }

    private fun hold(l: Look) {
        held = Held(l.x, l.y, l.textSizeSp, l.width, SystemClock.uptimeMillis() + HOLD_MS)
    }

    private class Pinch(var textSizeSp: Float, var width: Int)

    /** Opacity of the glass right now: the setting, or more while the controls are out */
    private var glass = 0f
    private var glassAnimator: ValueAnimator? = null

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            //Rotated, resized, font scale: refit the words and put the window back where it belongs
            handler.post { look?.let { if (isShowing) applyLook(it) } }
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {}
    }

    val isShowing: Boolean get() = dialog?.isShowing == true

    init {
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(18), dp(10), dp(18), dp(10))
        root.addView(lines, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.setOnClickListener { setControls(!controlsShown) }
        root.setOnTouchListener(DragOrTap())

        controls.visibility = View.GONE
        root.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(CONTROL_GAP_DP) })
        playRow.gravity = Gravity.CENTER_HORIZONTAL
        controls.addView(playRow)
        controls.addView(toolRow)
        button(playRow, R.drawable.widget_ic_previous, R.string.widget_action_previous) { PlayerHub.commands.previous() }
        playPause = button(playRow, R.drawable.widget_ic_play, R.string.widget_action_play) { PlayerHub.commands.playPause() }
        button(playRow, R.drawable.widget_ic_next, R.string.widget_action_next) { PlayerHub.commands.next() }
        shrink = button(toolRow, R.drawable.float_ic_text_smaller, R.string.float_cd_smaller) { listener.onTextSize(-1) }
        grow = button(toolRow, R.drawable.float_ic_text_larger, R.string.float_cd_larger) { listener.onTextSize(+1) }
        linesButton = button(toolRow, R.drawable.float_ic_lines_2, R.string.float_cd_lines) { listener.onLines() }
        button(toolRow, R.drawable.float_ic_lock, R.string.float_cd_lock) { listener.onLock() }
        button(toolRow, R.drawable.float_ic_close, R.string.float_cd_close) { listener.onClose() }
        arrangeControls(rows = 1)
        //The play button is a filled disc: the row's anchor
        playPause.background = RippleDrawable(ColorStateList.valueOf(0x33000000), playDisc, null)

        panel.cornerRadius = dp(PANEL_RADIUS_DP).toFloat()
        context.registerComponentCallbacks(configCallbacks)
    }

    /**
     *  Shows [rows] in [look] (the playback button as [playing]), adding the window if it isn't up.
     *  False if the window could not be added (no overlay permission).
     */
    /** [position]: where the song is now (with the lyrics' lead), for a line filled word by word */
    fun show(look: Look, rows: List<LyricRow>, playing: Boolean, position: () -> Long): Boolean {
        this.playing = playing
        lines.setClock(position, playing)
        applyLook(holding(look))
        val showing = isShowing
        lines.setRows(rows, animate = showing)
        if (showing) {
            //The rows may have changed the height
            if (!adjusting) place()
            return true
        }
        val d = newDialog().also { dialog = it }
        place()
        return try {
            d.show()
            //Once attached: the blur belongs to the window as shown
            applyGlass()
            true
        } catch (e: RuntimeException) {
            //BadTokenException / SecurityException: the permission is gone. Start afresh next time.
            Log.w(TAG, "Could not add the floating lyrics", e)
            discardDialog()
            false
        }
    }

    /** Moves the window [x], [y] pixels from its place (burn-in protection), unless the user is moving it. */
    fun setShift(x: Int, y: Int) {
        if (x == shiftX && y == shiftY) return
        shiftX = x
        shiftY = y
        if (isShowing && !adjusting) place()
    }

    fun hide() {
        setControls(false)
        dragging = false
        pinch = null
        val d = dialog ?: return
        try {
            d.dismiss()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not remove the floating lyrics", e)
        }
        discardDialog()
    }

    /** Hides the window and lets go of it for good; this object is not used again. */
    fun release() {
        hide()
        glassAnimator?.cancel()
        handler.removeCallbacksAndMessages(null)
        context.unregisterComponentCallbacks(configCallbacks)
    }

    private fun newDialog(): Dialog = Dialog(context, R.style.Theme_Spindle_FloatingLyrics).apply {
        setCancelable(false)
        setCanceledOnTouchOutside(false)
        setContentView(root)
        val w = window ?: error("A dialog without a window")
        w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        w.setBackgroundDrawable(panel)
        w.setFormat(PixelFormat.TRANSLUCENT)
        w.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        )
        w.setGravity(Gravity.TOP or Gravity.START)
        w.attributes = w.attributes.apply {
            title = "Spindle lyrics"
            //Placed in screen coordinates: system bars showing or hiding never shift it
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        w.attributes = applyTouchability(w.attributes)
    }

    private fun discardDialog() {
        (root.parent as? ViewGroup)?.removeView(root)
        dialog = null
    }

    private fun applyLook(look: Look) {
        val old = this.look
        this.look = look
        lines.setStyle(pinch?.textSizeSp ?: look.textSizeSp, look.textColor, look.background)
        val tint = ColorStateList.valueOf(look.textColor)
        for (b in buttons) b.imageTintList = tint
        playDisc.setColor(look.textColor)
        playPause.imageTintList = ColorStateList.valueOf(look.panelColor)
        playPause.setImageResource(if (playing) R.drawable.widget_ic_pause else R.drawable.widget_ic_play)
        playPause.contentDescription = context.getString(if (playing) R.string.widget_action_pause else R.string.widget_action_play)
        enable(shrink, look.canShrink)
        enable(grow, look.canGrow)
        linesButton.setImageResource(
            when (look.lines) {
                FloatingLines.One -> R.drawable.float_ic_lines_1
                FloatingLines.Two -> R.drawable.float_ic_lines_2
                FloatingLines.Three -> R.drawable.float_ic_lines_3
                FloatingLines.Five -> R.drawable.float_ic_lines_5
            }
        )
        linesButton.contentDescription = context.getString(R.string.float_cd_lines, look.lines.count)
        if (look.locked) setControls(false)
        if (old?.background != look.background || old.panelColor != look.panelColor) animateGlass()
        dialog?.window?.let { w ->
            if (old?.locked != look.locked) w.attributes = applyTouchability(w.attributes)
        }
        if (!adjusting) place()
    }

    /** The user is moving or resizing the window: it goes where the finger says, not where the settings say */
    private val adjusting: Boolean get() = dragging || pinch != null

    /** Locked: no touches, and translucent enough (Android 12+) that they reach the app beneath. */
    private fun applyTouchability(lp: WindowManager.LayoutParams): WindowManager.LayoutParams {
        val locked = look?.locked == true
        lp.flags = if (locked) lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        lp.alpha = if (locked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch
        } else 1f
        return lp
    }

    private fun enable(b: ImageButton, on: Boolean) {
        b.isEnabled = on
        b.alpha = if (on) 1f else 0.35f
    }

    private fun button(row: LinearLayout, @DrawableRes icon: Int, @StringRes label: Int, action: () -> Unit): ImageButton {
        val b = ImageButton(context).apply {
            setImageResource(icon)
            contentDescription = context.getString(label)
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
            setPadding(0, 0, 0, 0)
            setOnClickListener {
                listener.onTouched()
                scheduleControlsHide()
                action()
            }
        }
        //Equal slots across the row, each with a round button in its middle
        val slot = FrameLayout(context)
        slot.addView(b, FrameLayout.LayoutParams(dp(BUTTON_DP), dp(BUTTON_DP), Gravity.CENTER))
        row.addView(slot, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        buttons += b
        return b
    }

    /**
     *  The controls in one row, or in [rows] = 2 with playback above the rest. Every slot is the same
     *  width either way: a row's weightSum leaves the playback half's slots as wide as the others.
     */
    private fun arrangeControls(rows: Int) {
        controlRows = rows
        val all = (playRow.childCount + toolRow.childCount).toFloat()
        val oneRow = rows == 1
        controls.orientation = if (oneRow) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        playRow.weightSum = if (oneRow) playRow.childCount.toFloat() else toolRow.childCount.toFloat()
        toolRow.weightSum = toolRow.childCount.toFloat()
        playRow.layoutParams = if (oneRow) {
            LinearLayout.LayoutParams(0, dp(CONTROL_ROW_DP), playRow.childCount / all)
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(CONTROL_ROW_DP))
        }
        toolRow.layoutParams = if (oneRow) {
            LinearLayout.LayoutParams(0, dp(CONTROL_ROW_DP), toolRow.childCount / all)
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(CONTROL_ROW_DP))
        }
    }

    /** One row if every button gets its full size across [width], else two. */
    private fun controlRowsFor(width: Int): Int {
        val inside = width - root.paddingLeft - root.paddingRight
        return if (inside >= (playRow.childCount + toolRow.childCount) * dp(BUTTON_DP)) 1 else 2
    }

    private fun setControls(show: Boolean) {
        if (show && look?.locked != false) return
        handler.removeCallbacks(hideControls)
        if (show == controlsShown) {
            if (show) scheduleControlsHide()
            return
        }
        controlsShown = show
        controls.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            controls.alpha = 0f
            controls.animate().alpha(1f).setDuration(200).start()
            scheduleControlsHide()
        }
        animateGlass()
        if (!dragging) place()
    }

    private fun scheduleControlsHide() {
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, CONTROLS_MS)
    }

    /** Eases the glass to the setting's opacity, or to at least [CONTROLS_GLASS] behind the controls. */
    private fun animateGlass() {
        val l = look ?: return
        val target = if (controlsShown) max(l.background, CONTROLS_GLASS) else l.background
        glassAnimator?.cancel()
        if (!isShowing) {
            glass = target
            applyGlass()
            return
        }
        glassAnimator = ValueAnimator.ofFloat(glass, target).apply {
            duration = 220
            addUpdateListener {
                glass = it.animatedValue as Float
                applyGlass()
            }
            start()
        }
    }

    /** The pane at [glass] opacity as clear glass ([FloatingColors.fillAlpha]): light tint with a sheen at the top, a lit rim, and on Android 12+ a blur of what's behind. */
    private fun applyGlass() {
        val l = look ?: return
        val fill = ColorUtils.setAlphaComponent(l.panelColor, (FloatingColors.fillAlpha(glass) * 255).roundToInt())
        val sheen = ColorUtils.compositeColors(Color.argb((FloatingColors.sheenAlpha(glass) * 255).roundToInt(), 255, 255, 255), fill)
        panel.orientation = GradientDrawable.Orientation.TOP_BOTTOM
        panel.colors = intArrayOf(sheen, fill, fill)
        panel.setStroke(max(1, dp(1) / 2), Color.argb((FloatingColors.rimAlpha(glass) * 255).roundToInt(), 255, 255, 255))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            dialog?.window?.setBackgroundBlurRadius((dp(BLUR_DP) * min(1f, glass / FULL_BLUR_AT)).roundToInt())
        }
    }

    /** The room the window may use: the screen less the system bars and cutouts (shown or not), and a margin. */
    private fun area(): Rect {
        val area = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            Rect(metrics.bounds).apply {
                left += insets.left
                top += insets.top
                right -= insets.right
                bottom -= insets.bottom
            }
        } else {
            val dm = context.resources.displayMetrics
            Rect(0, 0, dm.widthPixels, dm.heightPixels)
        }
        area.inset(dp(EDGE_DP), dp(EDGE_DP) / 2)
        return area
    }

    /** The width setting's width in this room (or the pinch's, while there is one) */
    private fun windowWidth(area: Rect): Int {
        pinch?.let { return min(it.width, area.width()) }
        val l = look ?: return area.width()
        val density = context.resources.displayMetrics.density
        return min(area.width(), (FloatingWidth.of(l.width, area.width() / density, l.textSizeSp) * density).roundToInt())
    }

    /** Height without the controls: where the window sits is measured with this, so the words stay put when they open. */
    private fun collapsedHeight(): Int = lines.preferredHeight() + root.paddingTop + root.paddingBottom

    private fun currentHeight(): Int = collapsedHeight() + if (controlsShown) dp(CONTROL_GAP_DP) + controlRows * dp(CONTROL_ROW_DP) else 0

    /**
     *  Sizes the window and puts it at the look's fractions. The controls open downwards, unless that
     *  would leave the screen; then the window rises just enough.
     */
    private fun place() {
        val l = look ?: return
        val area = area()
        val width = windowWidth(area)
        fitControls(width)
        val height = currentHeight()
        val x = area.left + ((area.width() - width).coerceAtLeast(0) * l.x).roundToInt()
        val y = area.top + ((area.height() - collapsedHeight()).coerceAtLeast(0) * l.y).roundToInt()
        //The shift may take it into the margin (never off the screen or under a bar): it isn't undone at an edge
        val slack = dp(BurnIn.SHIFT_DP.roundToInt())
        setBounds(
            (x + shiftX).coerceIn(area.left - slack, max(area.left - slack, area.right + slack - width)),
            (min(y, area.bottom - height).coerceAtLeast(area.top) + shiftY).coerceIn(area.top - slack, max(area.top - slack, area.bottom + slack - height)),
            width, height,
        )
    }

    private fun fitControls(width: Int) {
        val rows = controlRowsFor(width)
        if (rows != controlRows) arrangeControls(rows)
    }

    private fun setBounds(x: Int, y: Int, width: Int, height: Int) {
        val w = dialog?.window ?: return
        val lp = w.attributes
        if (lp.x == x && lp.y == y && lp.width == width && lp.height == height) return
        lp.x = x
        lp.y = y
        lp.width = width
        lp.height = height
        w.attributes = lp
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()

    /**
     *  A drag moves the window (within the screen) and is saved when let go; a tap opens or closes
     *  the controls. Two fingers pinching scale the words and the window together, around the
     *  window's middle; the result is saved once, when the pinch ends.
     */
    private inner class DragOrTap : View.OnTouchListener, ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        /** This touch became a pinch: no drag or tap until every finger is up */
        private var pinched = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val scaler = ScaleGestureDetector(context, this).apply { isQuickScaleEnabled = false }

        //Where the pinch started from
        private var pinchCenterX = 0
        private var pinchTop = 0
        private var pinchScale = 1f
        private var pinchStartText = 0f
        private var pinchStartWidth = 0

        @SuppressLint("ClickableViewAccessibility") // a tap is performClick()
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val lp = dialog?.window?.attributes ?: return false
            scaler.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    pinched = false
                    listener.onTouched()
                    handler.removeCallbacks(hideControls)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    //A second finger: whatever the first was doing, this is a pinch now (or nothing)
                    if (dragging) {
                        dragging = false
                        commitPosition(lp)
                    }
                    pinched = true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (pinched) return true
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && hypot(dx, dy) > slop) dragging = true
                    if (dragging) {
                        val area = area()
                        setBounds(
                            (startX + dx.roundToInt()).coerceIn(area.left, max(area.left, area.right - lp.width)),
                            (startY + dy.roundToInt()).coerceIn(area.top, max(area.top, area.bottom - lp.height)),
                            lp.width, lp.height,
                        )
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (pinch != null) endPinch()
                    if (dragging) {
                        dragging = false
                        commitPosition(lp)
                    } else if (e.actionMasked == MotionEvent.ACTION_UP && !pinched) {
                        v.performClick()
                    }
                    if (controlsShown) scheduleControlsHide()
                    listener.onTouched()
                }
            }
            return true
        }

        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            val l = look ?: return false
            val lp = dialog?.window?.attributes ?: return false
            pinchCenterX = lp.x + lp.width / 2
            pinchTop = lp.y
            pinchScale = 1f
            pinchStartText = l.textSizeSp
            pinchStartWidth = lp.width
            pinch = Pinch(l.textSizeSp, lp.width)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val p = pinch ?: return false
            val l = look ?: return false
            pinchScale *= detector.scaleFactor
            val area = area()
            val density = context.resources.displayMetrics.density
            p.textSizeSp = (pinchStartText * pinchScale).coerceIn(FLOATING_TEXT_MIN, FLOATING_TEXT_MAX)
            val room = area.width() / density
            p.width = (pinchStartWidth * pinchScale)
                .coerceIn(FloatingWidth.narrowest(room, p.textSizeSp) * density, FloatingWidth.widest(room, p.textSizeSp) * density)
                .roundToInt()
            lines.setStyle(p.textSizeSp, l.textColor, l.background)
            fitControls(p.width)
            val height = currentHeight()
            setBounds(
                (pinchCenterX - p.width / 2).coerceIn(area.left, max(area.left, area.right - p.width)),
                pinchTop.coerceIn(area.top, max(area.top, area.bottom - height)),
                p.width, height,
            )
            listener.onTouched()
            return true
        }

        /** Saves the size the pinch left, on the text size setting's steps, with the window's place. */
        private fun endPinch() {
            val p = pinch ?: return
            val l = look ?: return
            val lp = dialog?.window?.attributes ?: return
            pinch = null
            val text = (FLOATING_TEXT_MIN + ((p.textSizeSp - FLOATING_TEXT_MIN) / FLOATING_TEXT_STEP).roundToInt() * FLOATING_TEXT_STEP)
                .coerceIn(FLOATING_TEXT_MIN, FLOATING_TEXT_MAX)
            val area = area()
            val density = context.resources.displayMetrics.density
            val width = FloatingWidth.settingFor(p.width / density, area.width() / density, text)
            val (fx, fy) = fractions(lp)
            look = l.copy(textSizeSp = text, width = width, x = fx, y = fy, canShrink = text > FLOATING_TEXT_MIN, canGrow = text < FLOATING_TEXT_MAX)
            look?.let { hold(it) }
            //Settle on the saved size now, rather than when the settings come back
            look?.let { applyLook(it) }
            listener.onResized(text, width, fx, fy)
        }

        private fun commitPosition(lp: WindowManager.LayoutParams) {
            val l = look ?: return
            val (fx, fy) = fractions(lp)
            look = l.copy(x = fx, y = fy).also { hold(it) }
            listener.onMoved(fx, fy)
        }

        /** Where the window is, as fractions of the room beside and above it */
        private fun fractions(lp: WindowManager.LayoutParams): Pair<Float, Float> {
            val area = area()
            val roomX = area.width() - lp.width
            val roomY = area.height() - collapsedHeight()
            //Where it would be without the shift: the shift isn't saved
            val fx = if (roomX > 0) ((lp.x - shiftX - area.left).toFloat() / roomX).coerceIn(0f, 1f) else 0.5f
            val fy = if (roomY > 0) ((lp.y - shiftY - area.top).toFloat() / roomY).coerceIn(0f, 1f) else 0f
            return fx to fy
        }
    }

    private companion object {
        const val TAG = "FloatingLyrics"
        const val PANEL_RADIUS_DP = 22
        const val EDGE_DP = 12
        const val CONTROL_ROW_DP = 48
        const val CONTROL_GAP_DP = 4
        const val BUTTON_DP = 40
        const val BLUR_DP = 24
        /** The glass's opacity from which the blur is at full strength */
        const val FULL_BLUR_AT = 0.3f
        /** The glass is at least this opaque behind the controls */
        const val CONTROLS_GLASS = 0.72f
        /** The controls close this long after the last touch */
        const val CONTROLS_MS = 4_000L
        /** How long a place or size just set waits for the settings to come back with it */
        const val HOLD_MS = 3_000L

        /** A context for an overlay window: on Android 11+ a window context, which follows the display's size and density. */
        fun overlayContext(app: Application): Context {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return app
            val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return app
            return app.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        }
    }
}
