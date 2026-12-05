package com.spindle.vinyl.ui.turntable

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import com.spindle.vinyl.ui.theme.ArmFinish
import com.spindle.vinyl.ui.theme.LocalAmbient
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 *  Where things sit on the deck, as fractions of the deck's side. The record moves over a
 *  little to make room for the arm when it's shown.
 */
data class DeckGeometry(val center: Offset, val radius: Float, val pivot: Offset, val armLength: Float, val label: Float = Disc.LABEL_MIN) {
    /** Grooves the stylus travels between: the lead-in down to the run-out of a label of radius [label] */
    val outer get() = radius * 0.93f
    val inner get() = radius * minOf(Disc.groovesStart(label) + 0.015f, 0.9f)

    /** Arm angle (radians, screen coordinates) that puts the stylus at [r] from the centre */
    fun angleFor(r: Float): Float {
        val d = pivot - center
        val dl = d.getDistance()
        val cosv = ((r * r - dl * dl - armLength * armLength) / (2f * armLength * dl)).coerceIn(-1f, 1f)
        return atan2(d.y, d.x) + acos(cosv)
    }

    /** Resting on its post, clear of the record */
    val restAngle: Float get() = (PI / 2).toFloat()

    companion object {
        /**
         *  [arm] 0..1 = how much room the tonearm takes (animated when it's toggled); [label] = the
         *  label's radius as a fraction of the record's, where the stylus stops.
         */
        fun of(side: Float, arm: Float, label: Float = Disc.LABEL_MIN): DeckGeometry {
            val r = side * (0.47f - 0.05f * arm)
            val c = Offset(side * (0.5f - 0.05f * arm), side * (0.5f + 0.02f * arm))
            val pivot = c + Offset(r * 1.08f, -r * 0.92f)
            return DeckGeometry(c, r, pivot, r * 1.2f, label)
        }
    }
}

/**
 *  The tonearm, drawn in the draw phase from lambdas so its motion never recomposes.
 *  [position]: -1 = on the rest, 0 = outer groove, 1 = inner groove (in between: interpolated).
 *  [lift]: 0 = stylus down, 1 = raised (bigger, softer shadow).
 */
@Composable
fun Tonearm(
    geometry: () -> DeckGeometry,
    position: () -> Float,
    lift: () -> Float,
    alpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    val ambient = LocalAmbient.current
    Spacer(
        modifier.drawWithCache {
            onDrawBehind {
                //The look's metal; blended while the skin changes
                val f = ambient.arm
                val a = alpha()
                if (a <= 0.001f) return@onDrawBehind
                val g = geometry()
                val p = position()
                val angle = when {
                    p < 0f -> lerpF(g.angleFor(g.outer), g.restAngle, -p)
                    else -> g.angleFor(lerpF(g.outer, g.inner, p.coerceAtMost(1f)))
                }
                val l = lift().coerceIn(0f, 1f)
                val deg = angle * 180f / PI.toFloat()
                val unit = g.armLength
                val tubeW = unit * 0.034f

                //Rest post
                //Under the tube, which runs a few degrees off the pivot→stylus line (the headshell is offset)
                val postAngle = g.restAngle - TUBE_OFFSET
                val post = g.pivot + Offset(cos(postAngle), sin(postAngle)) * (unit * 0.74f)
                drawCircle(Color.Black.copy(alpha = 0.35f * a), unit * 0.05f, post + Offset(unit * 0.012f, unit * 0.02f))
                drawCircle(Brush.radialGradient(f.post, center = post, radius = unit * 0.05f), unit * 0.045f, post, alpha = a)
                drawCircle(Color.White.copy(alpha = 0.18f * a), unit * 0.045f, post, style = Stroke(1.2f))

                //Base: a turned aluminium plinth with a dark bearing housing
                drawCircle(Color.Black.copy(alpha = 0.4f * a), unit * 0.14f, g.pivot + Offset(unit * 0.02f, unit * 0.035f))
                drawCircle(
                    Brush.sweepGradient(f.base + f.base[0], center = g.pivot),
                    unit * 0.13f, g.pivot, alpha = a,
                )
                drawCircle(f.bearing, unit * 0.085f, g.pivot, alpha = a)

                //Shadow of the arm, further away and softer when lifted
                val sh = Offset(unit * (0.025f + 0.05f * l), unit * (0.04f + 0.07f * l))
                translate(sh.x, sh.y) {
                    rotate(deg, g.pivot) {
                        armShape(g.pivot, unit, tubeW, Color.Black.copy(alpha = (0.32f - 0.12f * l) * a), f)
                    }
                }
                //The arm, scaled up a touch when lifted towards the viewer
                scale(1f + 0.03f * l, g.pivot) {
                    rotate(deg, g.pivot) {
                        armShape(g.pivot, unit, tubeW, null, f, a)
                    }
                }
                //Gimbal cap on top of the pivot
                drawCircle(
                    Brush.radialGradient(f.cap, center = g.pivot - Offset(unit * 0.02f, unit * 0.02f), radius = unit * 0.07f),
                    unit * 0.055f, g.pivot, alpha = a,
                )
            }
        }
    )
}

/** Angle between the pivot→stylus line and the tube, from the headshell geometry in [armShape] */
private val TUBE_OFFSET = atan2(0.17f * sin(0.42f), 1f - 0.17f * cos(0.42f))

private fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

/**
 *  The arm in its own frame: pivot at [o], pointing along +x, stylus at exactly (L, 0).
 *  Solid [shadow] colour, or the real thing in [finish].
 */
private fun DrawScope.armShape(o: Offset, l: Float, tubeW: Float, shadow: Color?, finish: ArmFinish, alpha: Float = 1f) {
    val headLen = l * 0.17f
    val offsetAngle = 0.42f //headshell offset towards the record's centre (~24°)
    val stylus = o + Offset(l, 0f)
    val headStart = stylus - Offset(cos(offsetAngle) * headLen, sin(offsetAngle) * headLen)

    //Counterweight behind the pivot
    val cwStart = o + Offset(-l * 0.13f, 0f)
    val cwSize = Size(l * 0.13f, l * 0.1f)
    val cwTopLeft = cwStart - Offset(cwSize.width, cwSize.height / 2f)
    if (shadow != null) {
        drawRoundRect(shadow, cwTopLeft, cwSize, CornerRadius(l * 0.02f))
        drawLine(shadow, o + Offset(-l * 0.13f, 0f), headStart, tubeW, StrokeCap.Round)
        rotate(offsetAngle * 180f / PI.toFloat(), headStart) {
            drawRoundRect(shadow, headStart - Offset(0f, l * 0.035f), Size(headLen, l * 0.07f), CornerRadius(l * 0.012f))
        }
        return
    }
    //Stub that carries the counterweight
    val cw = finish.counterweight
    drawLine(cw[1], o + Offset(-l * 0.2f, 0f), o, tubeW * 0.7f, StrokeCap.Round, alpha = alpha)
    drawRoundRect(
        Brush.verticalGradient(
            0f to cw[0], 0.35f to cw[1], 0.6f to cw[2], 1f to cw[3],
            startY = cwTopLeft.y, endY = cwTopLeft.y + cwSize.height,
        ),
        cwTopLeft, cwSize, CornerRadius(l * 0.022f), alpha = alpha,
    )
    //Knurled rings on the counterweight
    for (i in 1..3) {
        val x = cwTopLeft.x + cwSize.width * i / 4f
        drawLine(Color.Black.copy(alpha = 0.35f), Offset(x, cwTopLeft.y + 2f), Offset(x, cwTopLeft.y + cwSize.height - 2f), 1.2f, alpha = alpha)
    }
    //The tube: brushed metal across its width (brush is in the arm's frame, centred on y = 0)
    val t = finish.tube
    val tube = Brush.verticalGradient(0f to t[0], 0.3f to t[1], 0.55f to t[2], 1f to t[3], startY = -tubeW / 2f, endY = tubeW / 2f)
    translate(0f, o.y) {
        val start = Offset(o.x, 0f)
        val end = Offset(headStart.x, headStart.y - o.y)
        drawLine(tube, start, end, tubeW, StrokeCap.Round, alpha = alpha)
    }
    //Headshell, angled in, with the cartridge and finger lift
    rotate(offsetAngle * 180f / PI.toFloat(), headStart) {
        val hs = Size(headLen, l * 0.068f)
        val tl = headStart - Offset(0f, hs.height / 2f)
        drawRoundRect(
            Brush.verticalGradient(finish.headshell, startY = tl.y, endY = tl.y + hs.height),
            tl, hs, CornerRadius(l * 0.012f), alpha = alpha,
        )
        //Cartridge body, with a coloured accent
        val cart = Size(headLen * 0.5f, hs.height * 0.7f)
        val ctl = Offset(tl.x + headLen * 0.42f, headStart.y - cart.height / 2f)
        drawRoundRect(Color(0xFF0E0E10), ctl, cart, CornerRadius(l * 0.006f), alpha = alpha)
        drawRect(finish.accent, Offset(ctl.x + cart.width * 0.72f, ctl.y), Size(cart.width * 0.14f, cart.height), alpha = alpha * 0.9f)
        //Finger lift
        drawLine(
            finish.fingerLift, Offset(tl.x + headLen * 0.25f, tl.y), Offset(tl.x + headLen * 0.05f, tl.y - l * 0.06f),
            l * 0.012f, StrokeCap.Round, alpha = alpha,
        )
        drawRoundRect(Color.White.copy(alpha = 0.12f), tl, Size(hs.width, hs.height * 0.3f), CornerRadius(l * 0.01f), alpha = alpha)
    }
}
