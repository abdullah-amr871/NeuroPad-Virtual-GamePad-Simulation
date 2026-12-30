package io.github.abdullahamr871.neuropad.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import io.github.abdullahamr871.neuropad.core.Buttons
import io.github.abdullahamr871.neuropad.core.PadState

/** Size of the drawing in its own units; everything below is in these units. */
private const val W = 420f
private const val H = 246f

private val Line = Color(0xFF7C8AB0)
private val Idle = Color(0xFF26304A)

/**
 * The gamepad as it looks from the front, after the device layout of the GameSir G8 Plus:
 * offset sticks, buttons on both grips and the phone in between. The shoulder buttons, which
 * sit behind the grips, are drawn above them. Shows the physical buttons, before any mapping.
 */
@Composable
fun GamepadView(state: PadState, modifier: Modifier = Modifier) {
    val text = rememberTextMeasurer()
    Canvas(modifier.fillMaxWidth().aspectRatio(W / H).semantics { contentDescription = "Live view of the gamepad" }) {
        val scale = size.width / W
        withTransform({ scale(scale, scale, Offset.Zero) }) { drawGamepad(state, text) }
    }
}

private fun DrawScope.drawGamepad(state: PadState, text: TextMeasurer) {
    fun down(button: Int) = state.buttons and (1 shl button) != 0
    fun fill(button: Int) = if (down(button)) Np.Cyan else Idle
    fun ink(button: Int) = if (down(button)) Np.Background else Np.Text
    val outline = Stroke(1.6f)

    fun label(value: String, center: Offset, color: Color, size: Float = 9f) {
        // Font sizes are in the drawing's units, so undo the density and the user's font scale.
        val layout = text.measure(value, TextStyle(color = color, fontSize = (size / density / fontScale).sp, fontWeight = FontWeight.Bold))
        drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
    }

    fun button(button: Int, center: Offset, radius: Float, name: String) {
        drawCircle(fill(button), radius, center)
        drawCircle(Line, radius, center, style = outline)
        if (name.isNotEmpty()) label(name, center, ink(button))
    }

    // Triggers fill from the bottom with their travel; the bumpers lie below them.
    fun shoulder(right: Boolean, travel: Int, trigger: Int, bumper: Int, names: Pair<String, String>) {
        fun x(value: Float) = if (right) W - value else value
        val shape = Path().apply {
            moveTo(x(34f), 34f)
            lineTo(x(41f), 9f)
            quadraticTo(x(43f), 3f, x(50f), 3f)
            lineTo(x(80f), 3f)
            quadraticTo(x(87f), 3f, x(88f), 10f)
            lineTo(x(91f), 34f)
            close()
        }
        drawPath(shape, Idle)
        clipPath(shape) {
            val level = 31f * (if (down(trigger) && travel == 0) 1f else travel / 255f)
            drawRect(Np.Cyan, Offset(x(if (right) 95f else 30f), 34f - level), Size(65f, level))
        }
        drawPath(shape, Line, style = outline)
        label(names.first, Offset(x(63f), 19f), if (travel > 150 || down(trigger)) Np.Background else Np.Text)
        val left = if (right) W - 97f else 27f
        drawRoundRect(fill(bumper), Offset(left, 38f), Size(70f, 14f), CornerRadius(7f))
        drawRoundRect(Line, Offset(left, 38f), Size(70f, 14f), CornerRadius(7f), style = outline)
        label(names.second, Offset(left + 35f, 45f), ink(bumper))
    }
    shoulder(false, state.lt, Buttons.LT, Buttons.LB, "L2" to "L1")
    shoulder(true, state.rt, Buttons.RT, Buttons.RB, "R2" to "R1")

    // Body: two grips joined by the phone holder.
    val body = Path().apply {
        moveTo(102f, 60f)
        lineTo(46f, 60f)
        cubicTo(32f, 60f, 26f, 70f, 24f, 82f)
        cubicTo(18f, 122f, 6f, 160f, 6f, 198f)
        cubicTo(6f, 226f, 14f, 240f, 28f, 240f)
        cubicTo(46f, 240f, 50f, 222f, 62f, 210f)
        cubicTo(74f, 199f, 86f, 197f, 102f, 197f)
        lineTo(W - 102f, 197f)
        cubicTo(W - 86f, 197f, W - 74f, 199f, W - 62f, 210f)
        cubicTo(W - 50f, 222f, W - 46f, 240f, W - 28f, 240f)
        cubicTo(W - 14f, 240f, W - 6f, 226f, W - 6f, 198f)
        cubicTo(W - 6f, 160f, W - 18f, 122f, W - 24f, 82f)
        cubicTo(W - 26f, 70f, W - 32f, 60f, W - 46f, 60f)
        close()
    }
    drawPath(body, Np.SurfaceHigh)
    drawPath(body, Line, style = outline)

    // Phone holder with its rails and grille.
    drawRect(Np.Background, Offset(102f, 60f), Size(W - 204f, 137f))
    for (row in 0 until 13) {
        for (column in 0 until 21) {
            val center = Offset(120f + column * 9f + (row % 2) * 4.5f - 2f, 68f + row * 10f)
            drawCircle(Line.copy(alpha = 0.35f), 1.5f, center)
        }
    }
    for (x in floatArrayOf(102f, 111f, W - 111f, W - 102f)) drawLine(Line, Offset(x, 60f), Offset(x, 197f), 1.6f)
    drawLine(Line, Offset(102f, 60f), Offset(W - 102f, 60f), 1.6f)
    drawLine(Line, Offset(102f, 197f), Offset(W - 102f, 197f), 1.6f)
    // Type-C plug
    drawRoundRect(Idle, Offset(W - 124f, 122f), Size(13f, 12f), CornerRadius(3f))
    drawRoundRect(Line, Offset(W - 124f, 122f), Size(13f, 12f), CornerRadius(3f), style = outline)

    fun stick(center: Offset, x: Int, y: Int, click: Int) {
        drawCircle(Np.Background, 20f, center)
        drawCircle(if (down(click)) Np.Cyan else Line, 20f, center, style = Stroke(if (down(click)) 3f else 1.6f))
        val cap = center + Offset((x - 128) / 128f * 9f, (y - 128) / 128f * 9f)
        drawCircle(if (down(click)) Np.Cyan else Np.Violet, 12f, cap)
        drawCircle(Color.White.copy(alpha = 0.35f), 7.5f, cap, style = Stroke(1.2f))
    }

    // Left grip: three dots (View / Select), stick, D-pad, screenshot (Share)
    button(Buttons.SELECT, Offset(89f, 73f), 6.5f, "")
    for (dx in -1..1) drawCircle(ink(Buttons.SELECT), 1f, Offset(89f + dx * 3.2f, 73f))
    stick(Offset(61f, 101f), state.lx, state.ly, Buttons.L3)

    val pad = Offset(67f, 155f)
    val arm = 13f
    val cross = Path().apply {
        val h = arm / 2
        val l = 21f
        moveTo(pad.x - h, pad.y - l); lineTo(pad.x + h, pad.y - l); lineTo(pad.x + h, pad.y - h)
        lineTo(pad.x + l, pad.y - h); lineTo(pad.x + l, pad.y + h); lineTo(pad.x + h, pad.y + h)
        lineTo(pad.x + h, pad.y + l); lineTo(pad.x - h, pad.y + l); lineTo(pad.x - h, pad.y + h)
        lineTo(pad.x - l, pad.y + h); lineTo(pad.x - l, pad.y - h); lineTo(pad.x - h, pad.y - h)
        close()
    }
    drawPath(cross, Idle)
    clipPath(cross) {
        if (state.hat == 7 || state.hat in 0..1) drawRect(Np.Cyan, Offset(pad.x - 7f, pad.y - 21f), Size(14f, 14.5f))
        if (state.hat in 1..3) drawRect(Np.Cyan, Offset(pad.x + 6.5f, pad.y - 7f), Size(14.5f, 14f))
        if (state.hat in 3..5) drawRect(Np.Cyan, Offset(pad.x - 7f, pad.y + 6.5f), Size(14f, 14.5f))
        if (state.hat in 5..7) drawRect(Np.Cyan, Offset(pad.x - 21f, pad.y - 7f), Size(14.5f, 14f))
    }
    drawPath(cross, Line, style = outline)

    button(Buttons.SHARE, Offset(63f, 190f), 6.5f, "")
    drawRoundRect(ink(Buttons.SHARE), Offset(60f, 187.8f), Size(6f, 4.4f), CornerRadius(1f), style = Stroke(1f))
    // The M button switches the gamepad's own modes; Android never sees it.
    drawCircle(Idle, 6.5f, Offset(79f, 190f))
    drawCircle(Line.copy(alpha = 0.5f), 6.5f, Offset(79f, 190f), style = outline)
    label("M", Offset(79f, 190f), Np.TextDim, 7f)

    // Right grip: menu (Start), face buttons, stick, home
    button(Buttons.START, Offset(W - 89f, 73f), 6.5f, "")
    for (dy in -1..1) drawLine(ink(Buttons.START), Offset(W - 92f, 73f + dy * 2.4f), Offset(W - 86f, 73f + dy * 2.4f), 1.1f)
    val face = Offset(W - 60f, 98f)
    button(Buttons.Y, face + Offset(0f, -17f), 8.5f, "Y")
    button(Buttons.X, face + Offset(-17f, 0f), 8.5f, "X")
    button(Buttons.B, face + Offset(17f, 0f), 8.5f, "B")
    button(Buttons.A, face + Offset(0f, 17f), 8.5f, "A")
    stick(Offset(W - 69f, 156f), state.rx, state.ry, Buttons.R3)
    button(Buttons.GUIDE, Offset(W - 47f, 192f), 8f, "")
    val home = Path().apply {
        val c = Offset(W - 47f, 192f)
        moveTo(c.x - 4f, c.y); lineTo(c.x, c.y - 4f); lineTo(c.x + 4f, c.y)
        moveTo(c.x - 2.6f, c.y - 1f); lineTo(c.x - 2.6f, c.y + 3.4f); lineTo(c.x + 2.6f, c.y + 3.4f); lineTo(c.x + 2.6f, c.y - 1f)
    }
    drawPath(home, ink(Buttons.GUIDE), style = Stroke(1.2f))
}
