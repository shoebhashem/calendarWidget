package com.calendarwidget.shared.timeline

import kotlin.jvm.JvmInline
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.roundToInt

/** A colour as 0xAARRGGBB. */
@JvmInline
value class Rgba(val argb: Int) {
    constructor(red: Float, green: Float, blue: Float, alpha: Float = 1f) :
        this((byte(alpha) shl 24) or (byte(red) shl 16) or (byte(green) shl 8) or byte(blue))

    val alpha: Float get() = (argb ushr 24) / 255f
    val red: Float get() = (argb shr 16 and 0xFF) / 255f
    val green: Float get() = (argb shr 8 and 0xFF) / 255f
    val blue: Float get() = (argb and 0xFF) / 255f

    fun alpha(value: Float) = Rgba((argb and 0xFFFFFF) or (byte(value) shl 24))

    companion object {
        val White = rgb(0xFFFFFF)
        val Black = rgb(0x000000)
    }
}

/** An opaque colour as 0xRRGGBB. */
fun rgb(value: Int) = Rgba(value or (0xFF shl 24))

private fun byte(value: Float) = (value.coerceIn(0f, 1f) * 255).roundToInt()

/** Mixes the way the eye sees it (in Oklab), so that nothing in between looks grey. */
fun mix(from: Rgba, to: Rgba, fraction: Float): Rgba {
    if (fraction <= 0f) return from
    if (fraction >= 1f) return to
    val a = oklab(from)
    val b = oklab(to)
    fun between(i: Int) = a[i] + (b[i] - a[i]) * fraction
    val l = (between(0) + 0.3963377774 * between(1) + 0.2158037573 * between(2)).pow(3)
    val m = (between(0) - 0.1055613458 * between(1) - 0.0638541728 * between(2)).pow(3)
    val s = (between(0) - 0.0894841775 * between(1) - 1.2914855480 * between(2)).pow(3)
    return Rgba(
        encode(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s),
        encode(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s),
        encode(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s),
        from.alpha + (to.alpha - from.alpha) * fraction,
    )
}

private fun oklab(color: Rgba): DoubleArray {
    val r = LINEAR[color.argb shr 16 and 0xFF]
    val g = LINEAR[color.argb shr 8 and 0xFF]
    val b = LINEAR[color.argb and 0xFF]
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return doubleArrayOf(
        0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
    )
}

private val LINEAR = DoubleArray(256) {
    val value = it / 255.0
    if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
}

private fun encode(linear: Double): Float =
    (if (linear <= 0.0031308) linear * 12.92 else 1.055 * linear.pow(1 / 2.4) - 0.055).toFloat()
