package com.calendarwidget.android.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import com.calendarwidget.android.EntryText
import com.calendarwidget.android.timeline.MAX_FONT_SCALE
import com.calendarwidget.android.timeline.TimelineData
import com.calendarwidget.android.timeline.TimelinePainter
import com.calendarwidget.android.timeline.TimelineStyle
import com.calendarwidget.android.theme.SkyTheme
import com.calendarwidget.android.ui.Figtree

/** Launchers limit all pictures of a widget together to one and a half screens; this stays far below. */
private const val MAX_SCALE = 2.5f

/** Hours before the current time that are still in view. */
private const val HOURS_BEFORE = 2.5f

/** Where a later day starts, so its night is short and its day is in the middle. */
private const val LATER_DAY_START = 5f

/** The app's timeline as a picture, since widgets can't draw themselves. [day] 0 starts around now. */
fun timelineBitmap(
    context: Context,
    data: TimelineData,
    theme: SkyTheme,
    size: DpSize,
    style: TimelineStyle,
    contentTop: Dp,
    day: Int,
): Bitmap {
    val density = pictureDensity(context, MAX_SCALE)
    val painter = painter(context, data, theme, style.fitting(size.height, contentTop), density)
    return with(density) {
        val pixels = Size(size.width.toPx(), size.height.toPx())
        val bitmap = Bitmap.createBitmap(pixels.width.toInt(), pixels.height.toInt(), Bitmap.Config.ARGB_8888)
        val start = if (day == 0) data.hour(data.now) - HOURS_BEFORE else day * 24 + LATER_DAY_START
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), pixels) {
            with(painter) { paint(start * style.hourWidth.toPx(), contentTop.toPx()) }
        }
        bitmap
    }
}

internal fun pictureDensity(context: Context, maxScale: Float) = Density(
    minOf(context.resources.displayMetrics.density, maxScale),
    context.resources.configuration.fontScale.coerceAtMost(MAX_FONT_SCALE),
)

internal fun painter(context: Context, data: TimelineData, theme: SkyTheme, style: TimelineStyle, density: Density): TimelinePainter {
    val measurer = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr, cacheSize = 64)
    return TimelinePainter(context, data, theme, style, density, measurer, Figtree, EntryText(context))
}
