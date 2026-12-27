package com.calendarwidget.shared.ios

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
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.value
import platform.CoreGraphics.CGBlendMode
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGContextAddPath
import platform.CoreGraphics.CGContextBeginPath
import platform.CoreGraphics.CGContextBeginTransparencyLayer
import platform.CoreGraphics.CGContextClip
import platform.CoreGraphics.CGContextClipToRect
import platform.CoreGraphics.CGContextDrawLinearGradient
import platform.CoreGraphics.CGContextDrawRadialGradient
import platform.CoreGraphics.CGContextEndTransparencyLayer
import platform.CoreGraphics.CGContextFillPath
import platform.CoreGraphics.CGContextMoveToPoint
import platform.CoreGraphics.CGContextAddLineToPoint
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextReplacePathWithStrokedPath
import platform.CoreGraphics.CGContextRestoreGState
import platform.CoreGraphics.CGContextSaveGState
import platform.CoreGraphics.CGContextSetAlpha
import platform.CoreGraphics.CGContextSetBlendMode
import platform.CoreGraphics.CGContextSetLineCap
import platform.CoreGraphics.CGContextSetLineWidth
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGFloatVar
import platform.CoreGraphics.CGGradientCreateWithColorComponents
import platform.CoreGraphics.CGGradientRef
import platform.CoreGraphics.CGGradientRelease
import platform.CoreGraphics.CGLineCap
import platform.CoreGraphics.CGPathAddArc
import platform.CoreGraphics.CGPathAddLineToPoint
import platform.CoreGraphics.CGPathCloseSubpath
import platform.CoreGraphics.CGPathCreateCopy
import platform.CoreGraphics.CGPathCreateCopyBySubtractingPath
import platform.CoreGraphics.CGPathCreateCopyByUnioningPath
import platform.CoreGraphics.CGPathCreateMutable
import platform.CoreGraphics.CGPathCreateWithEllipseInRect
import platform.CoreGraphics.CGPathCreateWithRoundedRect
import platform.CoreGraphics.CGPathMoveToPoint
import platform.CoreGraphics.CGPathRef
import platform.CoreGraphics.CGPathRelease
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.kCGGradientDrawsAfterEndLocation
import platform.CoreGraphics.kCGGradientDrawsBeforeStartLocation
import platform.Foundation.NSAttributedString
import platform.Foundation.create
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.NSLineBreakByTruncatingTail
import platform.UIKit.NSMutableParagraphStyle
import platform.UIKit.NSParagraphStyleAttributeName
import platform.UIKit.NSStringDrawingUsesLineFragmentOrigin
import platform.UIKit.UIBezierPath
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIFontDescriptor
import platform.UIKit.UIImage
import platform.UIKit.UIRectCornerBottomLeft
import platform.UIKit.UIRectCornerTopLeft
import platform.UIKit.drawWithRect
import platform.UIKit.size
import kotlin.math.PI
import kotlin.math.ceil

fun Rgba.toUIColor() = UIColor(red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble())

@OptIn(ExperimentalForeignApi::class)
internal fun UIColor.argb(): Int = memScoped {
    val parts = List(4) { alloc<CGFloatVar>() }
    getRed(parts[0].ptr, parts[1].ptr, parts[2].ptr, parts[3].ptr)
    Rgba(parts[0].value.toFloat(), parts[1].value.toFloat(), parts[2].value.toFloat()).argb
}

private const val WEIGHT_AXIS = 0x77676874L // "wght"

/** The app's font, which is one file with every weight in it. */
fun figtree(size: Double, weight: Int): UIFont {
    val descriptor = UIFontDescriptor.fontDescriptorWithFontAttributes(
        mapOf<Any?, Any?>("NSFontNameAttribute" to "Figtree-Light", "NSCTFontVariationAttribute" to mapOf<Any?, Any?>(WEIGHT_AXIS to weight)),
    )
    return UIFont.fontWithDescriptor(descriptor, size)
}

private class IosLabel(val text: NSAttributedString, override val width: Float, override val height: Float) : Label

/** Text in the app's font. [scale] is how much larger or smaller than usual the iPhone's text is. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class IosRuler(private val scale: Double) : TextRuler {
    private val fonts = HashMap<Pair<Int, Int>, UIFont>()

    override fun measure(text: String, size: Int, weight: Int, color: Rgba, maxWidth: Float?): Label {
        val font = fonts.getOrPut(size to weight) { figtree(size * scale, weight) }
        val style = NSMutableParagraphStyle().apply { setLineBreakMode(NSLineBreakByTruncatingTail) }
        val attributes = mapOf<Any?, Any?>(
            NSFontAttributeName to font, NSForegroundColorAttributeName to color.toUIColor(), NSParagraphStyleAttributeName to style,
        )
        val line = NSAttributedString.create(string = text, attributes = attributes)
        val (width, height) = line.size().useContents { ceil(width).toFloat() to ceil(height).toFloat() }
        return IosLabel(line, if (maxWidth == null) width else minOf(width, maxWidth), height)
    }
}

/** Draws with Core Graphics, in points and with the origin at the top left, as in every UIKit drawing. */
@OptIn(ExperimentalForeignApi::class)
internal class IosSkyCanvas(private val context: CGContextRef, override val size: Size) : SkyCanvas {
    override fun fill(shape: Shape, paint: Paint) {
        val path = path(shape)
        CGContextBeginPath(context)
        CGContextAddPath(context, path)
        CGPathRelease(path)
        fillPath(paint)
    }

    override fun line(paint: Paint, from: Offset, to: Offset, width: Float, round: Boolean) {
        CGContextSetLineWidth(context, width.toDouble())
        CGContextSetLineCap(context, if (round) CGLineCap.kCGLineCapRound else CGLineCap.kCGLineCapButt)
        CGContextBeginPath(context)
        CGContextMoveToPoint(context, from.x.toDouble(), from.y.toDouble())
        CGContextAddLineToPoint(context, to.x.toDouble(), to.y.toDouble())
        CGContextReplacePathWithStrokedPath(context)
        fillPath(paint)
    }

    private fun fillPath(paint: Paint) {
        if (paint is Paint.Plain) {
            val color = paint.color
            CGContextSetRGBFillColor(context, color.red.toDouble(), color.green.toDouble(), color.blue.toDouble(), color.alpha.toDouble())
            CGContextFillPath(context)
            return
        }
        saved {
            CGContextClip(context)
            gradient(paint)
        }
    }

    override fun fillFadingIn(colors: List<Rgba>, from: Float, to: Float) = saved {
        CGContextBeginTransparencyLayer(context, null)
        gradient(Paint.Across(colors))
        CGContextSetBlendMode(context, CGBlendMode.kCGBlendModeDestinationIn)
        withGradient(listOf(0f, 0.4f, 1f).map { Rgba.White.alpha(it) }) { down(it, from, to) }
        CGContextEndTransparencyLayer(context)
    }

    override fun text(label: Label, at: Offset, alpha: Float) {
        label as IosLabel
        saved {
            CGContextSetAlpha(context, alpha.toDouble())
            label.text.drawWithRect(
                CGRectMake(at.x.toDouble(), at.y.toDouble(), label.width.toDouble(), label.height.toDouble()),
                NSStringDrawingUsesLineFragmentOrigin, null,
            )
        }
    }

    override fun icon(category: EntryCategory, area: Rect, color: Rgba) {
        // Always there: the icons are part of the app.
        val image = UIImage.imageNamed(category.iconName) ?: return
        image.imageWithTintColor(color.alpha(1f).toUIColor())
            .drawInRect(area.toCGRect(), CGBlendMode.kCGBlendModeNormal, color.alpha.toDouble())
    }

    override fun part(left: Float, width: Float, draw: SkyCanvas.() -> Unit) = saved {
        CGContextTranslateCTM(context, left.toDouble(), 0.0)
        CGContextClipToRect(context, CGRectMake(0.0, 0.0, width.toDouble(), size.height.toDouble()))
        IosSkyCanvas(context, Size(width, size.height)).draw()
    }

    private inline fun saved(draw: () -> Unit) {
        CGContextSaveGState(context)
        draw()
        CGContextRestoreGState(context)
    }

    private fun gradient(paint: Paint) = when (paint) {
        is Paint.Plain -> Unit
        is Paint.Across -> withGradient(paint.colors) {
            CGContextDrawLinearGradient(context, it, CGPointMake(0.0, 0.0), CGPointMake(size.width.toDouble(), 0.0), BOTH_ENDS)
        }
        is Paint.Down -> withGradient(listOf(paint.from, paint.to)) { down(it, paint.top, paint.bottom) }
        is Paint.Glow -> withGradient(listOf(paint.color, paint.color.alpha(0f))) {
            val center = CGPointMake(paint.center.x.toDouble(), paint.center.y.toDouble())
            CGContextDrawRadialGradient(context, it, center, 0.0, center, paint.radius.toDouble(), 0u)
        }
    }

    private fun down(gradient: CGGradientRef?, from: Float, to: Float) =
        CGContextDrawLinearGradient(context, gradient, CGPointMake(0.0, from.toDouble()), CGPointMake(0.0, to.toDouble()), BOTH_ENDS)

    private fun withGradient(colors: List<Rgba>, draw: (CGGradientRef?) -> Unit) = memScoped {
        val parts = colors.flatMap { listOf(it.red.toDouble(), it.green.toDouble(), it.blue.toDouble(), it.alpha.toDouble()) }
        // Without places, the colours are spread evenly.
        val gradient = CGGradientCreateWithColorComponents(SRGB, parts.toDoubleArray().let { values -> allocArray<CGFloatVar>(values.size) { value = values[it] } }, null, colors.size.toULong())
        draw(gradient)
        CGGradientRelease(gradient)
    }
}

@OptIn(ExperimentalForeignApi::class)
private val SRGB = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)

private val BOTH_ENDS = kCGGradientDrawsBeforeStartLocation or kCGGradientDrawsAfterEndLocation

@OptIn(ExperimentalForeignApi::class)
private fun Rect.toCGRect() = CGRectMake(left.toDouble(), top.toDouble(), maxOf(width, 0f).toDouble(), maxOf(height, 0f).toDouble())

/** The caller releases it. */
@OptIn(ExperimentalForeignApi::class)
private fun path(shape: Shape): CGPathRef? = when (shape) {
    is Shape.Oval -> CGPathCreateWithEllipseInRect(shape.area.toCGRect(), null)
    is Shape.HalfOval -> CGPathCreateMutable().also {
        val area = shape.area
        val start = shape.startAngle * PI / 180
        CGPathAddArc(
            it, null, (area.left + area.right) / 2.0, (area.top + area.bottom) / 2.0, area.width / 2.0, start, start + PI, false,
        )
        CGPathCloseSubpath(it)
    }
    is Shape.Box -> {
        // Core Graphics stops the app when a corner is larger than half a side.
        val corner = minOf(shape.corner, shape.area.width / 2, shape.area.height / 2).coerceAtLeast(0f).toDouble()
        if (shape.roundRight) {
            CGPathCreateWithRoundedRect(shape.area.toCGRect(), corner, corner, null)
        } else {
            val corners = UIRectCornerTopLeft or UIRectCornerBottomLeft
            val rounded = UIBezierPath.bezierPathWithRoundedRect(shape.area.toCGRect(), corners, CGSizeMake(corner, corner))
            CGPathCreateCopy(rounded.CGPath)
        }
    }
    is Shape.Polygon -> CGPathCreateMutable().also {
        shape.points.forEachIndexed { i, point ->
            if (i == 0) CGPathMoveToPoint(it, null, point.x.toDouble(), point.y.toDouble())
            else CGPathAddLineToPoint(it, null, point.x.toDouble(), point.y.toDouble())
        }
        CGPathCloseSubpath(it)
    }
    is Shape.Union -> combined(shape.first, shape.second) { a, b -> CGPathCreateCopyByUnioningPath(a, b, false) }
    is Shape.Difference -> combined(shape.first, shape.second) { a, b -> CGPathCreateCopyBySubtractingPath(a, b, false) }
}

@OptIn(ExperimentalForeignApi::class)
private fun combined(first: Shape, second: Shape, combine: (CGPathRef?, CGPathRef?) -> CGPathRef?): CGPathRef? {
    val a = path(first)
    val b = path(second)
    return combine(a, b).also {
        CGPathRelease(a)
        CGPathRelease(b)
    }
}

/** The name of its picture in the app's assets. */
val EntryCategory.iconName: String
    get() = "ic_" + when (this) {
        EntryCategory.BIRTHDAY -> "cake"
        EntryCategory.BUSY -> "lock"
        EntryCategory.DENTIST -> "tooth"
        EntryCategory.HEALTH -> "medical"
        EntryCategory.OTHER -> "event"
        else -> name.lowercase()
    }
