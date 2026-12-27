package com.calendarwidget.shared.timeline

import com.calendarwidget.shared.model.EntryCategory

data class Offset(val x: Float, val y: Float) {
    operator fun plus(other: Offset) = Offset(x + other.x, y + other.y)
    operator fun minus(other: Offset) = Offset(x - other.x, y - other.y)
    operator fun times(factor: Float) = Offset(x * factor, y * factor)
}

data class Size(val width: Float, val height: Float)

data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    constructor(topLeft: Offset, size: Size) : this(topLeft.x, topLeft.y, topLeft.x + size.width, topLeft.y + size.height)
    constructor(center: Offset, radius: Float) : this(center.x - radius, center.y - radius, center.x + radius, center.y + radius)

    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val topLeft: Offset get() = Offset(left, top)

    operator fun contains(point: Offset) = point.x >= left && point.x < right && point.y >= top && point.y < bottom
    fun overlaps(other: Rect) = left < other.right && other.left < right && top < other.bottom && other.top < bottom
    fun intersect(other: Rect) = Rect(maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom))
    fun moved(x: Float) = copy(left = left + x, right = right + x)
}

sealed interface Shape {
    data class Oval(val area: Rect) : Shape

    /** The half of an oval that lies clockwise from [startAngle], where 0 is at the right. */
    data class HalfOval(val area: Rect, val startAngle: Float) : Shape

    data class Box(val area: Rect, val corner: Float = 0f, val roundRight: Boolean = true) : Shape

    class Polygon(val points: List<Offset>) : Shape

    data class Union(val first: Shape, val second: Shape) : Shape

    data class Difference(val first: Shape, val second: Shape) : Shape
}

sealed interface Paint {
    data class Plain(val color: Rgba) : Paint

    /** From the left to the right edge of the canvas. */
    class Across(val colors: List<Rgba>) : Paint

    data class Down(val from: Rgba, val to: Rgba, val top: Float, val bottom: Float) : Paint

    /** Fades out towards [radius]. */
    data class Glow(val color: Rgba, val center: Offset, val radius: Float) : Paint
}

/** A line of text that is ready to be drawn. */
interface Label {
    val width: Float
    val height: Float
}

/** Lays out text in the app's font. [size] follows the phone's text size, [maxWidth] is in pixels. */
fun interface TextRuler {
    fun measure(text: String, size: Int, weight: Int, color: Rgba, maxWidth: Float?): Label
}

/**
 * What the timeline is drawn on. Each platform implements it with its own graphics, so that the
 * drawing itself is written only once. Everything is in pixels, or in points on iOS.
 */
interface SkyCanvas {
    val size: Size

    fun fill(shape: Shape, paint: Paint)

    /** Covers the canvas with [colors] from left to right, invisible above [from] and solid below [to]. */
    fun fillFadingIn(colors: List<Rgba>, from: Float, to: Float)

    fun line(paint: Paint, from: Offset, to: Offset, width: Float, round: Boolean = false)

    fun text(label: Label, at: Offset, alpha: Float = 1f)

    fun icon(category: EntryCategory, area: Rect, color: Rgba)

    /** Draws on a part of this canvas with this [width], as if it were a canvas of its own. */
    fun part(left: Float, width: Float, draw: SkyCanvas.() -> Unit)
}

internal fun SkyCanvas.fill(shape: Shape, color: Rgba) = fill(shape, Paint.Plain(color))
internal fun SkyCanvas.circle(color: Rgba, radius: Float, center: Offset) = fill(Shape.Oval(Rect(center, radius)), color)
internal fun SkyCanvas.line(color: Rgba, from: Offset, to: Offset, width: Float, round: Boolean = false) =
    line(Paint.Plain(color), from, to, width, round)
