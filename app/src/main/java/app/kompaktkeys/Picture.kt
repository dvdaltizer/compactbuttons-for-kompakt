package app.kompaktkeys

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Pictures of a press, so a shortcut can be seen as well as read. The Kompakt's right side is drawn as on the phone:
// the long volume rocker, and the shorter power button under it. The pressed end of the rocker is black (both ends
// for both buttons). The press is marked beside it, like Morse: a dot a tap, a dash a hold ("• •" is a double press).
// Wired headphones are drawn as an earbud whose button is black. Line drawings in Mudita's manner: its fingerprint
// setup draws the phone's side in a circle.

/**
 * A press drawn in a circle: large at the top of a shortcut's screen (nothing pressed until one is chosen), small before
 * each of the welcome screen's shortcuts. Mudita's 3 px line when large, a little finer when small.
 */
@Composable
internal fun PressPicture(input: Input?, gesture: Gesture?, diameter: Dp) {
    Canvas(Modifier.size(diameter)) {
        val u = size.width / 132f
        val small = diameter < 100.dp
        val line = (if (small) 1.75.dp else 2.25.dp).toPx()
        val ring = Path().apply { addOval(Rect(Offset.Zero, size).deflate(line / 2)) }
        clipPath(ring) {
            // Small dots are hard to see, so they're drawn a fifth bigger there.
            if (input == Input.Headset) earbud(u, line, if (small) Circle.earbudSmall else Circle.earbud, gesture)
            else side(u, line, if (small) Circle.sideSmall else Circle.side, input, gesture)
        }
        drawPath(ring, Color.Black, style = Stroke(line))
    }
}

/**
 * Where things are in a picture, in dp of its own size. [edge]: the phone's side; [top] and [corner]: its top edge
 * and the rounded corner between; [screen]: how far in the screen's edge is (0 for none); [rocker] and [power]: the
 * buttons' tops and bottoms; [out]: how far they stand out; [marks]: where the dots start; [dot] and [gap]: a dot's
 * size and the space between dots.
 */
private class Side(val edge: Float, val top: Float, val corner: Float, val screen: Float, val rocker: ClosedFloatingPointRange<Float>,
                   val power: ClosedFloatingPointRange<Float>, val out: Float, val marks: Float, val dot: Float, val gap: Float)

/** An earbud: the bud's [center] and radius [bud], its button's top and bottom ([button]) and half its width. */
private class Earbud(val center: Offset, val bud: Float, val button: ClosedFloatingPointRange<Float>, val half: Float,
                     val marks: Float, val dot: Float, val gap: Float)

/** Where things are in the circle, which is 132 across. */
private object Circle {
    val side = Side(edge = 56f, top = 14f, corner = 18f, screen = 11f, rocker = 36f..88f, power = 98f..124f, out = 11f, marks = 78f,
        dot = 9f, gap = 6f)
    val earbud = Earbud(Offset(50f, 24f), bud = 13f, button = 46f..90f, half = 10f, marks = 76f, dot = 9f, gap = 6f)
    val sideSmall = Side(edge = 56f, top = 14f, corner = 18f, screen = 11f, rocker = 36f..88f, power = 98f..124f, out = 11f, marks = 77f,
        dot = 10.8f, gap = 7.2f)
    val earbudSmall = Earbud(Offset(50f, 24f), bud = 13f, button = 46f..90f, half = 10f, marks = 75f, dot = 10.8f, gap = 7.2f)
}

/** The phone's top right corner and side, the rocker with [input]'s end (or both) filled, and [gesture]'s marks. */
private fun DrawScope.side(u: Float, line: Float, s: Side, input: Input?, gesture: Gesture?) {
    val edge = s.edge * u
    val body = Path().apply {
        moveTo(-line, s.top * u)
        lineTo(edge - s.corner * u, s.top * u)
        arcTo(Rect(edge - 2 * s.corner * u, s.top * u, edge, (s.top + 2 * s.corner) * u), -90f, 90f, false)
        lineTo(edge, size.height + line)
    }
    drawPath(body, Color.Black, style = Stroke(line))
    if (s.screen > 0) {
        val inner = edge - s.screen * u
        val top = (s.top + s.screen) * u
        val round = s.corner * u / 2
        drawPath(Path().apply {
            moveTo(-line, top)
            lineTo(inner - round, top)
            arcTo(Rect(inner - 2 * round, top, inner, top + 2 * round), -90f, 90f, false)
            lineTo(inner, size.height + line)
        }, Color.Black, style = Stroke(line))
    }

    // A button stands out of the side: its outside end is rounded, and it meets the side square.
    fun button(range: ClosedFloatingPointRange<Float>, fill: ClosedFloatingPointRange<Float>?) {
        val top = range.start * u
        val bottom = range.endInclusive * u
        val radius = CornerRadius(s.out * u * 0.6f)
        val shape = Rect(edge - s.out * u, top, edge + s.out * u, bottom)
        clipRect(left = edge, top = -line, right = size.width, bottom = size.height + line) {
            if (fill != null) clipRect(top = fill.start * u, bottom = fill.endInclusive * u) {
                drawRoundRect(Color.Black, shape.topLeft, shape.size, radius)
            }
            drawRoundRect(Color.Black, shape.topLeft + Offset(line / 2, line / 2), Size(shape.width - line, shape.height - line),
                radius, style = Stroke(line))
        }
    }

    val middle = (s.rocker.start + s.rocker.endInclusive) / 2
    val pressed = when (input) {
        Input.VolumeUp -> s.rocker.start..middle
        Input.VolumeDown -> middle..s.rocker.endInclusive
        Input.BothVolume -> s.rocker
        else -> null
    }
    button(s.rocker, pressed)
    button(s.power, null)
    if (pressed != null && gesture != null) marks(gesture, s.marks * u, (pressed.start + pressed.endInclusive) / 2 * u, s.dot * u, s.gap * u)
}

/** A wired earbud, its bud on a short stem, then its button (black: it's the one pressed), then the cable. */
private fun DrawScope.earbud(u: Float, line: Float, e: Earbud, gesture: Gesture?) {
    val c = e.center * u
    val top = e.button.start * u
    val bottom = e.button.endInclusive * u
    drawCircle(Color.Black, e.bud * u, c, style = Stroke(line))
    drawLine(Color.Black, Offset(c.x, c.y + e.bud * u), Offset(c.x, top), line)
    drawRoundRect(Color.Black, Offset(c.x - e.half * u, top), Size(2 * e.half * u, bottom - top), CornerRadius(e.half * u))
    drawLine(Color.Black, Offset(c.x, bottom), Offset(c.x, size.height + line), line)
    if (gesture != null) marks(gesture, e.marks * u, (top + bottom) / 2, e.dot * u, e.gap * u)
}

/** A dot a tap, a dash a hold (as long as three dots), from [start] across, centred on [y]. */
private fun DrawScope.marks(gesture: Gesture, start: Float, y: Float, dot: Float, gap: Float) {
    val taps = when (gesture) { Gesture.Press -> 1; Gesture.Double -> 2; Gesture.Triple -> 3; Gesture.Hold -> 0 }
    if (taps == 0) {
        drawLine(Color.Black, Offset(start + dot / 2, y), Offset(start + 3 * dot + 2 * gap - dot / 2, y), dot, StrokeCap.Round)
    } else for (i in 0 until taps) {
        drawCircle(Color.Black, dot / 2, Offset(start + dot / 2 + i * (dot + gap), y))
    }
}
