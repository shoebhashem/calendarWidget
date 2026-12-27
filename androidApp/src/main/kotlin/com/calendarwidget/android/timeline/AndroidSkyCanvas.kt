package com.calendarwidget.android.timeline

import android.content.Context
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.calendarwidget.android.entryIcon
import com.calendarwidget.android.ui.Figtree
import com.calendarwidget.shared.model.EntryCategory
import com.calendarwidget.shared.timeline.Label
import com.calendarwidget.shared.timeline.Offset
import com.calendarwidget.shared.timeline.Paint
import com.calendarwidget.shared.timeline.Rect
import com.calendarwidget.shared.timeline.Rgba
import com.calendarwidget.shared.timeline.Shape
import com.calendarwidget.shared.timeline.Size
import com.calendarwidget.shared.timeline.SkyCanvas
import com.calendarwidget.shared.timeline.TextRuler
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Offset as ComposeOffset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size as ComposeSize

val Rgba.color: Color get() = Color(argb)

fun Size.toCompose() = ComposeSize(width, height)
private fun Offset.toCompose() = ComposeOffset(x, y)
private fun Rect.toCompose() = ComposeRect(left, top, right, bottom)

private class ComposeLabel(val text: TextLayoutResult) : Label {
    override val width get() = text.size.width.toFloat()
    override val height get() = text.size.height.toFloat()
}

/** Text in the app's font. */
class ComposeRuler(private val measurer: TextMeasurer, private val density: Density) : TextRuler {
    override fun measure(text: String, size: Int, weight: Int, color: Rgba, maxWidth: Float?): Label {
        val style = TextStyle(color = color.color, fontSize = size.sp, fontWeight = FontWeight(weight), fontFamily = Figtree)
        return ComposeLabel(
            if (maxWidth == null) measurer.measure(text, style, maxLines = 1, softWrap = false, density = density)
            else measurer.measure(
                text, style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = maxWidth.toInt()), density = density,
            ),
        )
    }
}

/** Loads each icon only once. */
class EntryIcons(private val context: Context) {
    private val loaded = HashMap<EntryCategory, Drawable>()

    operator fun get(category: EntryCategory): Drawable =
        loaded.getOrPut(category) { requireNotNull(context.getDrawable(entryIcon(category))).mutate() }
}

class AndroidSkyCanvas(private val scope: DrawScope, private val icons: EntryIcons, override val size: Size) : SkyCanvas {
    override fun fill(shape: Shape, paint: Paint) {
        val brush = brush(paint)
        when (shape) {
            is Shape.Oval -> scope.drawOval(brush, shape.area.topLeft.toCompose(), ComposeSize(shape.area.width, shape.area.height))
            is Shape.Box if shape.roundRight -> scope.drawRoundRect(
                brush, shape.area.topLeft.toCompose(), ComposeSize(shape.area.width, shape.area.height), CornerRadius(shape.corner),
            )
            else -> scope.drawPath(path(shape), brush)
        }
    }

    override fun fillFadingIn(colors: List<Rgba>, from: Float, to: Float) {
        val fade = LinearGradient(
            0f, from, 0f, to,
            intArrayOf(0x00FFFFFF, 0x66FFFFFF, -1), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        scope.drawRect(ShaderBrush(ComposeShader(across(colors), fade, PorterDuff.Mode.DST_IN)), size = size.toCompose())
    }

    override fun line(paint: Paint, from: Offset, to: Offset, width: Float, round: Boolean) =
        scope.drawLine(brush(paint), from.toCompose(), to.toCompose(), width, if (round) StrokeCap.Round else StrokeCap.Butt)

    override fun text(label: Label, at: Offset, alpha: Float) =
        scope.drawText((label as ComposeLabel).text, topLeft = at.toCompose(), alpha = alpha)

    override fun icon(category: EntryCategory, area: Rect, color: Rgba) {
        val drawable = icons[category]
        drawable.setTint(color.alpha(1f).argb)
        drawable.alpha = (color.alpha * 255).roundToInt()
        scope.translate(area.left, area.top) {
            drawable.setBounds(0, 0, area.width.roundToInt(), area.height.roundToInt())
            drawIntoCanvas { drawable.draw(it.nativeCanvas) }
        }
    }

    override fun part(left: Float, width: Float, draw: SkyCanvas.() -> Unit) = scope.translate(left) {
        clipRect(0f, 0f, width, this@AndroidSkyCanvas.size.height) {
            AndroidSkyCanvas(this, icons, Size(width, this@AndroidSkyCanvas.size.height)).draw()
        }
    }

    private fun brush(paint: Paint): Brush = when (paint) {
        is Paint.Plain -> SolidColor(paint.color.color)
        is Paint.Across -> ShaderBrush(across(paint.colors))
        is Paint.Down -> Brush.verticalGradient(listOf(paint.from.color, paint.to.color), paint.top, paint.bottom)
        is Paint.Glow -> Brush.radialGradient(
            listOf(paint.color.color, paint.color.color.copy(alpha = 0f)), paint.center.toCompose(), paint.radius,
        )
    }

    private fun across(colors: List<Rgba>) =
        LinearGradient(0f, 0f, size.width, 0f, IntArray(colors.size) { colors[it].argb }, null, Shader.TileMode.CLAMP)
}

private fun path(shape: Shape): Path = when (shape) {
    is Shape.Oval -> Path().apply { addOval(shape.area.toCompose()) }
    is Shape.HalfOval -> Path().apply { arcTo(shape.area.toCompose(), shape.startAngle, 180f, true); close() }
    is Shape.Box -> Path().apply {
        val left = CornerRadius(shape.corner)
        val right = if (shape.roundRight) left else CornerRadius.Zero
        addRoundRect(RoundRect(shape.area.toCompose(), topLeft = left, bottomLeft = left, topRight = right, bottomRight = right))
    }
    is Shape.Polygon -> Path().apply {
        shape.points.forEachIndexed { i, point -> if (i == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) }
        close()
    }
    is Shape.Union -> Path.combine(PathOperation.Union, path(shape.first), path(shape.second))
    is Shape.Difference -> Path.combine(PathOperation.Difference, path(shape.first), path(shape.second))
}
