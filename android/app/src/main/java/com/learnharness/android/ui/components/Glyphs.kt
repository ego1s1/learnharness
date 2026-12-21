package com.learnharness.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * The icon set, drawn with Canvas paths.
 *
 * The desktop imports lucide icons; the Android module has no icon
 * dependency and the design rules allow only custom primitives, so each glyph
 * is a normalized vector path (0..1 on both axes) stroked with the desktop's
 * 1.5px weight. Geometry follows the lucide originals where they exist.
 */

/** A point in the glyph's normalized 0..1 box. */
private fun DrawScope.point(x: Float, y: Float) = Offset(size.width * x, size.height * y)

@Composable
private fun Glyph(
    tint: Color,
    modifier: Modifier,
    strokeWidth: Dp,
    draw: DrawScope.(Stroke) -> Unit,
) {
    Canvas(modifier) {
        draw(Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** ← : the top bar's back affordance. */
@Composable
fun BackGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 16.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawLine(tint, point(0.85f, 0.5f), point(0.15f, 0.5f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.15f, 0.5f), point(0.42f, 0.22f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.15f, 0.5f), point(0.42f, 0.78f), stroke.width, StrokeCap.Round)
    }
}

/** → : the practice-next line. */
@Composable
fun ForwardGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 12.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawLine(tint, point(0.15f, 0.5f), point(0.85f, 0.5f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.85f, 0.5f), point(0.58f, 0.22f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.85f, 0.5f), point(0.58f, 0.78f), stroke.width, StrokeCap.Round)
    }
}

/** + : new session. */
@Composable
fun PlusGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 12.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawLine(tint, point(0.5f, 0.12f), point(0.5f, 0.88f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.12f, 0.5f), point(0.88f, 0.5f), stroke.width, StrokeCap.Round)
    }
}

/** House outline: the floating navbar's home destination. */
@Composable
fun HomeGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 20.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawLine(tint, point(0.15f, 0.45f), point(0.5f, 0.12f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.5f, 0.12f), point(0.85f, 0.45f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.24f, 0.38f), point(0.24f, 0.85f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.76f, 0.38f), point(0.76f, 0.85f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.24f, 0.85f), point(0.76f, 0.85f), stroke.width, StrokeCap.Round)
    }
}

/** Three nodes and their links: the graph destination. */
@Composable
fun GraphGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 20.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawLine(tint, point(0.28f, 0.30f), point(0.72f, 0.42f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.28f, 0.30f), point(0.48f, 0.74f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.72f, 0.42f), point(0.48f, 0.74f), stroke.width, StrokeCap.Round)
        drawCircle(tint, radius = size.minDimension * 0.10f, center = point(0.28f, 0.30f), style = stroke)
        drawCircle(tint, radius = size.minDimension * 0.10f, center = point(0.72f, 0.42f), style = stroke)
        drawCircle(tint, radius = size.minDimension * 0.10f, center = point(0.48f, 0.74f), style = stroke)
    }
}

/** Palette with paint dots: the appearance category. */
@Composable
fun PaletteGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 20.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawCircle(tint, radius = size.minDimension * 0.36f, center = point(0.5f, 0.5f), style = stroke)
        drawCircle(tint, radius = size.minDimension * 0.045f, center = point(0.36f, 0.38f))
        drawCircle(tint, radius = size.minDimension * 0.045f, center = point(0.54f, 0.32f))
        drawCircle(tint, radius = size.minDimension * 0.045f, center = point(0.62f, 0.48f))
    }
}

/** Key: the models and keys category. */
@Composable
fun KeyGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 20.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawCircle(tint, radius = size.minDimension * 0.20f, center = point(0.34f, 0.34f), style = stroke)
        drawLine(tint, point(0.48f, 0.48f), point(0.84f, 0.84f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.68f, 0.68f), point(0.84f, 0.56f), stroke.width, StrokeCap.Round)
    }
}

/** Microphone: the dictation category. */
@Composable
fun MicGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 20.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawArc(
            color = tint,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = point(0.24f, 0.40f),
            size = Size(size.width * 0.52f, size.height * 0.44f),
            style = stroke,
        )
        drawLine(tint, point(0.5f, 0.20f), point(0.5f, 0.62f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.5f, 0.84f), point(0.5f, 0.92f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.34f, 0.92f), point(0.66f, 0.92f), stroke.width, StrokeCap.Round)
    }
}

/** Keyboard outline with key dots: the keyboard category. */
@Composable
fun KeyboardGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 20.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawRoundRect(
            color = tint,
            topLeft = point(0.08f, 0.28f),
            size = Size(size.width * 0.84f, size.height * 0.44f),
            cornerRadius = CornerRadius(size.minDimension * 0.08f),
            style = stroke,
        )
        for (x in listOf(0.26f, 0.42f, 0.58f, 0.74f)) {
            drawCircle(tint, radius = size.minDimension * 0.035f, center = point(x, 0.42f))
        }
        drawLine(tint, point(0.34f, 0.60f), point(0.66f, 0.60f), stroke.width, StrokeCap.Round)
    }
}

/** Puzzle piece: the plugins category. */
@Composable
fun PuzzleGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 20.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        val path = Path().apply {
            moveTo(point(0.30f, 0.16f).x, point(0.30f, 0.16f).y)
            lineTo(point(0.46f, 0.16f).x, point(0.46f, 0.16f).y)
            cubicTo(
                point(0.46f, 0.34f).x, point(0.46f, 0.34f).y,
                point(0.66f, 0.34f).x, point(0.66f, 0.34f).y,
                point(0.66f, 0.16f).x, point(0.66f, 0.16f).y,
            )
            lineTo(point(0.84f, 0.16f).x, point(0.84f, 0.16f).y)
            lineTo(point(0.84f, 0.84f).x, point(0.84f, 0.84f).y)
            lineTo(point(0.16f, 0.84f).x, point(0.16f, 0.84f).y)
            lineTo(point(0.16f, 0.16f).x, point(0.16f, 0.16f).y)
            close()
        }
        drawPath(path, tint, style = stroke)
    }
}

/** The magnifier: the sessions search field's leading glyph. */
@Composable
fun SearchGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 12.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        val extent = this.size.minDimension
        drawCircle(tint, radius = extent * 0.3f, center = point(0.42f, 0.42f), style = stroke)
        drawLine(tint, point(0.64f, 0.64f), point(0.88f, 0.88f), stroke.width, StrokeCap.Round)
    }
}

/** The paperclip: the composer's attach affordance. */
@Composable
fun PaperclipGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 16.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.62f, h * 0.2f)
            cubicTo(w * 0.82f, h * 0.1f, w * 0.94f, h * 0.32f, w * 0.76f, h * 0.5f)
            lineTo(w * 0.4f, h * 0.86f)
            cubicTo(w * 0.24f, h * 1.02f, w * 0.06f, h * 0.8f, w * 0.22f, h * 0.62f)
            lineTo(w * 0.56f, h * 0.26f)
            cubicTo(w * 0.68f, h * 0.14f, w * 0.84f, h * 0.3f, w * 0.7f, h * 0.44f)
            lineTo(w * 0.42f, h * 0.72f)
        }
        drawPath(path, tint, style = stroke)
    }
}

/** ↵ : send. */
@Composable
fun SendGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 18.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawLine(tint, point(0.8f, 0.18f), point(0.8f, 0.52f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.8f, 0.52f), point(0.56f, 0.72f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.56f, 0.72f), point(0.16f, 0.72f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.16f, 0.72f), point(0.4f, 0.48f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.16f, 0.72f), point(0.4f, 0.96f), stroke.width, StrokeCap.Round)
    }
}

/** ■ : stop the running turn. */
@Composable
fun StopGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 14.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { _ ->
        val extent = size.minDimension
        drawRoundRect(
            color = tint,
            topLeft = Offset(extent * 0.2f, extent * 0.2f),
            size = Size(extent * 0.6f, extent * 0.6f),
            cornerRadius = CornerRadius(extent * 0.08f),
        )
    }
}

/** The disclosure chevron; rotates a quarter turn when [expanded]. */
@Composable
fun ChevronGlyph(
    expanded: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    dimension: Dp = 12.dp,
) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        rotate(if (expanded) 90f else 0f) {
            drawLine(tint, point(0.38f, 0.2f), point(0.64f, 0.5f), stroke.width, StrokeCap.Round)
            drawLine(tint, point(0.64f, 0.5f), point(0.38f, 0.8f), stroke.width, StrokeCap.Round)
        }
    }
}

/** The practice session marker (desktop: lucide dumbbell). */
@Composable
fun DumbbellGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 14.dp) {
    Canvas(modifier.size(dimension)) {
        val bar = size.minDimension * 0.09f
        drawLine(tint, point(0.24f, 0.5f), point(0.76f, 0.5f), bar, StrokeCap.Round)
        drawLine(tint, point(0.24f, 0.3f), point(0.24f, 0.7f), bar * 1.6f, StrokeCap.Round)
        drawLine(tint, point(0.76f, 0.3f), point(0.76f, 0.7f), bar * 1.6f, StrokeCap.Round)
        drawLine(tint, point(0.1f, 0.38f), point(0.1f, 0.62f), bar * 1.2f, StrokeCap.Round)
        drawLine(tint, point(0.9f, 0.38f), point(0.9f, 0.62f), bar * 1.2f, StrokeCap.Round)
    }
}

/** The settings gear: hub, rim, and eight teeth. */
@Composable
fun GearGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 14.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        val extent = size.minDimension
        drawCircle(tint, radius = extent * 0.24f, center = point(0.5f, 0.5f), style = stroke)
        drawCircle(tint, radius = extent * 0.4f, center = point(0.5f, 0.5f), style = stroke)
        for (step in 0 until 8) {
            val angle = step * (Math.PI / 4).toFloat()
            drawLine(
                tint,
                point(0.5f + cos(angle) * 0.4f, 0.5f + sin(angle) * 0.4f),
                point(0.5f + cos(angle) * 0.5f, 0.5f + sin(angle) * 0.5f),
                stroke.width,
                StrokeCap.Round,
            )
        }
    }
}

/** × : remove an attachment chip. */
@Composable
fun CloseGlyph(tint: Color, modifier: Modifier = Modifier, dimension: Dp = 10.dp) {
    Glyph(tint, modifier.size(dimension), 1.5.dp) { stroke ->
        drawLine(tint, point(0.2f, 0.2f), point(0.8f, 0.8f), stroke.width, StrokeCap.Round)
        drawLine(tint, point(0.8f, 0.2f), point(0.2f, 0.8f), stroke.width, StrokeCap.Round)
    }
}
