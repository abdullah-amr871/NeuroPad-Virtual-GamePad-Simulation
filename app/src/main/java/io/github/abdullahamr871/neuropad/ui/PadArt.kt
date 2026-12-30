package io.github.abdullahamr871.neuropad.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * The logo, large and alive: a phone held in a mobile gamepad. The grips snap to the phone when a
 * gamepad is connected, its screen lights up while NeuroPad is on, and the arcs beside each grip
 * show the rumble of that motor. [onClick] is the phone's screen; [screen] is drawn on it.
 */
@Composable
fun PadArt(
    gripped: Boolean,
    lit: Boolean,
    heavy: Int,
    light: Int,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    screen: @Composable BoxScope.() -> Unit,
) {
    val apart by animateFloatAsState(if (gripped) 0f else 5f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "grips")
    val left by animateColorAsState(if (gripped) Np.Violet else Np.SurfaceHigh, tween(300), label = "left")
    val right by animateColorAsState(if (gripped) Np.Cyan else Np.SurfaceHigh, tween(300), label = "right")
    val glass by animateColorAsState(if (lit) Color.White else Np.Surface, tween(300), label = "screen")
    val shapes = remember { PadShapes() }
    val rumble = maxOf(heavy, light) / 255f
    Box(modifier.fillMaxWidth().aspectRatio(PAD_ART_RATIO), contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.fillMaxSize()) {
            val unit = size.width / WIDTH
            scale(unit, unit, pivot = Offset.Zero) {
                translate(-LEFT, -TOP) {
                    for (side in listOf(-1f, 1f)) {
                        val level = (if (side < 0) heavy else light) / 255f
                        val color = if (side < 0) Np.Violet else Np.Cyan
                        val arcs = if (side < 0) shapes.leftArcs else shapes.rightArcs
                        if (level > 0f) drawPath(arcs[0], color, alpha = 0.35f + 0.65f * level, style = ARC)
                        if (level > 0.4f) drawPath(arcs[1], color, alpha = level * 0.7f, style = ARC)
                        translate(side * apart, 0f) {
                            drawPath(if (side < 0) shapes.left else shapes.right, if (side < 0) left else right)
                            drawPath(if (side < 0) shapes.leftKeys else shapes.rightKeys, Np.Background)
                        }
                    }
                    drawPath(shapes.phone, glass)
                    if (lit) {
                        // The pulse of the logo; it grows with the rumble.
                        scale(1f, 0.55f + 0.6f * rumble, pivot = Offset(54f, 52.2f)) {
                            drawPath(shapes.wave, Np.Background, style = Stroke(2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    } else {
                        drawPath(shapes.phone, if (gripped) Np.Violet else Np.Outline, style = Stroke(0.8f))
                    }
                }
            }
        }
        // The phone's screen, as a button.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val unit = maxWidth / WIDTH
            Box(
                Modifier.padding(start = unit * (38.6f - LEFT), top = unit * (40f - TOP)).size(unit * 30.8f, unit * 23.6f)
                    .clip(RoundedCornerShape(unit * 3.4f)).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
                content = screen,
            )
        }
    }
}

private const val LEFT = 11f
private const val TOP = 37f
private const val WIDTH = 86f
private const val HEIGHT = 38f

/** Width of the drawing for its height. */
internal const val PAD_ART_RATIO = WIDTH / HEIGHT
private val ARC = Stroke(1.5f, cap = StrokeCap.Round)

/** The shapes of docs/logo.svg, in the same 108 x 108 grid. */
private class PadShapes {
    val left = path("M36.6,40 H31.5 C26,40 23.2,43.4 22.4,48.4 L20.1,63 C19.2,69 22.2,72.6 26,72.6 C29.3,72.6 31.1,70.2 32.4,67.4 C33.6,64.8 34.4,63.6 36.6,63.6 Z")
    val right = path("M 71.4 40 H 76.5 C 82 40 84.8 43.4 85.6 48.4 L 87.9 63 C 88.8 69 85.8 72.6 82 72.6 C 78.7 72.6 76.9 70.2 75.6 67.4 C 74.4 64.8 73.6 63.6 71.4 63.6 Z")
    val leftKeys = path("M26.6,48a3,3 0,1 0,6 0a3,3 0,1 0,-6 0zM28.35,54.3h2.1v2.05h2.05v2.1h-2.05v2.05h-2.1v-2.05h-2.05v-2.1h2.05z")
    val rightKeys = path("M77.15,44.8a1.25,1.25 0,1 0,2.5 0a1.25,1.25 0,1 0,-2.5 0zM77.15,50.4a1.25,1.25 0,1 0,2.5 0a1.25,1.25 0,1 0,-2.5 0zM74.35,47.6a1.25,1.25 0,1 0,2.5 0a1.25,1.25 0,1 0,-2.5 0zM79.95,47.6a1.25,1.25 0,1 0,2.5 0a1.25,1.25 0,1 0,-2.5 0zM75.6,57.4a3,3 0,1 0,6 0a3,3 0,1 0,-6 0z")
    val phone = path("M42,40H66a3.4,3.4 0,0 1,3.4 3.4V60.2a3.4,3.4 0,0 1,-3.4 3.4H42a3.4,3.4 0,0 1,-3.4 -3.4V43.4a3.4,3.4 0,0 1,3.4 -3.4z")
    val wave = path("M42.8,52.2h3.8l2.9,-6.2l9,12.2l2.9,-6h3.8")
    val leftArcs = listOf(path("M17.8,45q-3.4,7 -2.6,14"), path("M14.2,42.6q-4.4,8.6 -3,18"))
    val rightArcs = listOf(path("M90.2,45q3.4,7 2.6,14"), path("M93.8,42.6q4.4,8.6 3,18"))

    private fun path(data: String) = PathParser().parsePathString(data).toPath()
}
