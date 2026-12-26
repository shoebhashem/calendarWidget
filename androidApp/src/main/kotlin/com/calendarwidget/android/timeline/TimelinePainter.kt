package com.calendarwidget.android.timeline

import android.content.Context
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calendarwidget.android.EntryText
import com.calendarwidget.android.R
import com.calendarwidget.android.entryIcon
import com.calendarwidget.android.theme.SkyColors
import com.calendarwidget.android.theme.SkyTheme
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.sky.WeatherKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.time.Instant

/** Sizes that differ between the app and the widget's different heights. */
data class TimelineStyle(
    val hourWidth: Dp,
    /** The dark ground at the bottom, which carries the weather, the hours and the days. */
    val landHeight: Dp,
    /** One row for both hours and days, for low widgets. */
    val compact: Boolean = false,
    val lanes: Int = 3,
    /** Room between the ground and the lowest card, where sunrise and sunset are written. */
    val cardGap: Dp = 28.dp,
    /** Whether the drawing is renewed every minute, so minutes left can be shown. */
    val live: Boolean = true,
) {
    /** Only as many rows of cards as fit; the day's name then says how many more events there are. */
    fun fitting(height: Dp, contentTop: Dp): TimelineStyle {
        val room = height - contentTop - landHeight - cardGap + (LANE_HEIGHT - CARD_HEIGHT)
        return copy(lanes = (room / LANE_HEIGHT).toInt().coerceIn(0, lanes))
    }

    companion object {
        val App = TimelineStyle(hourWidth = 16.dp, landHeight = 104.dp, lanes = 2)
        val Widget = TimelineStyle(hourWidth = 14.dp, landHeight = 80.dp, lanes = 3, cardGap = 24.dp, live = false)
        val LowWidget = TimelineStyle(hourWidth = 14.dp, landHeight = 46.dp, compact = true, lanes = 2, cardGap = 10.dp, live = false)

        /** A day takes less room where the timeline can be swiped through. */
        fun strip(style: TimelineStyle) = style.copy(hourWidth = 11.dp)
    }
}

private val CARD_HEIGHT = 44.dp
/** A card and the space above it. */
private val LANE_HEIGHT = 50.dp
/** Long titles are cut short to keep the timeline tidy; tapping the card shows all of it. */
private val CARD_MAX_WIDTH = 188.dp

/** The coloured start of a card, with the time left. */
private val COUNTDOWN_MIN_WIDTH = 46.dp

private val CardColor = Color(0xFFFDFDFF)
private val CardText = Color(0xFF17181F)
private val CardMuted = Color(0xFF5A5C68)
private val OnSky = Color.White
private val Rain = Color(0xFF8EC9FF)

/** The card for an event's end has a paler start, to tell it from an event that begins. */
private const val ENDING_TINT = 0.82f

private val CARD_ICON = 15.dp

/** Days at the start of the strip that are shown even when nothing happens on them. */
private const val NEAR_DAYS = 3

/** Every day of an event is on the strip when it takes no more days than this. */
private const val SHORT_TRIP_DAYS = 5

/** Each day of the strip is a picture, so their number is limited. The list has the dates after them. */
private const val MAX_STRIP_DAYS = 16

/** Hours before the current time that are still on the strip. */
private const val HOURS_BEFORE = 2.5f

private val GAP_WIDTH = 78.dp

private val SUN_ICON = 13.dp

private val NAME_DISTANCE = 290.dp

/** Hours of dawn and dusk that are blended on either side. */
private const val DAWN_SPREAD = 2.4f

/** How far a cloud reaches above its centre, as a share of its width. */
private const val CLOUD_RISE = 0.35f

/**
 * Draws the timeline: sky, moon, weather, events and hours. The app and
 * the widget share it. Drawing only covers the visible hours, so the timeline
 * can be as long as needed.
 */
class TimelinePainter(
    private val context: Context,
    val data: TimelineData,
    private val theme: SkyTheme,
    private val style: TimelineStyle,
    private val density: Density,
    private val measurer: TextMeasurer,
    private val font: FontFamily,
    private val text: EntryText,
) {
    private val hourPx = with(density) { style.hourWidth.toPx() }
    private val icons = HashMap<Int, Drawable>()

    private class CardLabels(
        val left: TextLayoutResult,
        val unit: TextLayoutResult?,
        /** Width of the coloured part. */
        val leftWidth: Float,
        val title: TextLayoutResult,
        val detail: TextLayoutResult,
        val width: Float,
    )

    private val labels = HashMap<TimelineCard, CardLabels>()
    private fun labels(card: TimelineCard) = labels.getOrPut(card) { measureCard(card) }
    private val layout = with(density) {
        val sizes = CardSizes({ labels(it).width }, style.lanes, gap = 8.dp.toPx(), smallShift = 20.dp.toPx())
        TimelineLayout(data, hourPx, sizes, firstHour = data.hour(data.now) - HOURS_BEFORE)
    }
    val items: List<TimelineItem> get() = layout.items

    /** Width of the whole timeline, starting at midnight today. */
    val totalWidth: Float = layout.width

    fun position(at: Instant): Float = layout.x(data.hour(at))

    fun position(entry: CalendarEntry): Float = layout.x(data.span(entry).start)

    fun dayAt(position: Float): LocalDate = data.day(layout.hour(position))

    fun startOf(day: LocalDate): Float = layout.x(data.startOf(day))

    /**
     * The next days, and every later day on which something starts or ends, with a short step over the days in
     * between. Short trips are shown whole.
     */
    fun strip(): List<StripPart> {
        val gapWidth = with(density) { GAP_WIDTH.toPx() }
        val days = items.map { maxOf(data.day(it.start), data.today) }.toSortedSet()
        for (item in items.filter { it.ending }) {
            val first = maxOf(item.entry.date, data.today)
            val length = first.daysUntil(item.entry.endDate)
            if (length < SHORT_TRIP_DAYS) for (i in 1 until length) days.add(first.plus(i, DateTimeUnit.DAY))
        }
        for (i in 0 until NEAR_DAYS) days.add(data.today.plus(i, DateTimeUnit.DAY))
        val parts = mutableListOf<StripPart>()
        var travel = 0f
        val shown = days.take(MAX_STRIP_DAYS)
        shown.forEachIndexed { index, day ->
            val end = data.startOf(day.plus(1, DateTimeUnit.DAY))
            val next = shown.getOrNull(index + 1)
            val skipped = next?.let { day.daysUntil(it) - 1 } ?: 0
            val alone = next == null || skipped > 0
            // Late in the evening it starts earlier, to leave room for the day's name.
            val from = if (index == 0) minOf(data.hour(data.now) - HOURS_BEFORE, end - 9) else data.startOf(day)
            // Cards of the evening may reach past midnight.
            val lastCard = items.filter { it.lane != null && it.left >= layout.x(from) && it.left < layout.x(end) }
                .maxOfOrNull { it.left + labels(it.card).width + 8 * density.density }
            val until = if (!alone || lastCard == null) end else maxOf(end, layout.hour(lastCard))
            val afterGap = parts.lastOrNull()?.skipped?.let { it > 0 } == true
            val scroll = layout.x(from)
            val part = StripPart(from, until, end, scroll, travel, layout.x(until) - scroll, afterGap = afterGap, beforeGap = alone)
            parts += part
            travel += part.width
            if (next != null && skipped > 0) {
                parts += StripPart(until, data.startOf(next), end, layout.x(until), travel, gapWidth, skipped = skipped)
                travel += gapWidth
            }
        }
        return parts
    }

    /** Draws one piece of the strip. Neighbouring pieces fit together. */
    fun DrawScope.paintPart(part: StripPart, contentTop: Float) {
        if (part.skipped == 0) {
            paint(View(part.scroll, contentTop, size.height - style.landHeight.toPx(), size, part))
            return
        }
        val view = View(0f, contentTop, size.height - style.landHeight.toPx(), size, part)
        sky(view)
        val random = Random(part.skipped * 7919 + part.from.toInt())
        repeat(26) {
            val at = Offset(random.nextFloat() * size.width, random.nextFloat() * (view.ground - 30.dp.toPx()))
            drawCircle(OnSky.copy(alpha = 0.25f + 0.5f * random.nextFloat()), (0.5f + random.nextFloat()).dp.toPx(), at)
        }
        ground(view)
        val track = trackY(view)
        items.filter { !it.ending && it.start < part.from && it.end > part.dayEnd + 1 }.forEach { item ->
            val share = ((item.end - part.dayEnd) / (part.to - part.dayEnd)).coerceIn(0f, 1f)
            val height = barHeight(item)
            drawRect(barColor(item), Offset(0f, track - height / 2), Size(size.width * share, height))
        }
        val step = 9.dp.toPx()
        var x = step / 2 + (size.width % step) / 2
        while (x < size.width) {
            drawCircle(OnSky.copy(alpha = 0.55f), 1.5.dp.toPx(), Offset(x, track))
            x += step
        }
        val ahead = part.skipped + 1
        val days = measure(context.resources.getQuantityString(R.plurals.days_left, ahead, ahead), label(14.sp, OnSky, FontWeight.Bold))
        val later = measure(context.getString(R.string.timeline_later), label(12.sp, OnSky.copy(alpha = 0.8f)))
        val top = view.ground + 8.dp.toPx() + (style.landHeight.toPx() - 8.dp.toPx() - days.size.height - later.size.height) / 2
        drawText(days, topLeft = Offset((size.width - days.size.width) / 2, top))
        drawText(later, topLeft = Offset((size.width - later.size.width) / 2, top + days.size.height))
    }

    /** The cards on one piece of the strip, to make them react to taps. */
    fun cards(part: StripPart, size: Size, contentTop: Float): List<Pair<TimelineCard, Rect>> =
        if (part.skipped > 0) emptyList()
        else items.mapNotNull { item -> cardRect(item, part.scroll, size, contentTop)?.let { item.card to it } }

    /** The entry whose card is under a tap. */
    fun entryAt(tap: Offset, scroll: Float, size: Size, contentTop: Float): CalendarEntry? =
        items.firstOrNull { cardRect(it, scroll, size, contentTop)?.contains(tap) == true }?.entry

    /**
     * [scroll] is how many pixels the left edge lies after midnight today.
     * Clouds and cards stay below [contentTop], which is left for text on top.
     */
    fun DrawScope.paint(scroll: Float, contentTop: Float) {
        paint(View(scroll, contentTop, size.height - style.landHeight.toPx(), size, part = null))
    }

    private fun DrawScope.paint(view: View) {
        sky(view)
        stars(view)
        // A low widget has no sky left below its text.
        val roomy = view.ground - view.top > 40.dp.toPx()
        if (roomy) moons(view)
        farHills(view)
        if (roomy) clouds(view)
        land(view)
        days(view)
        nowLine(view)
        events(view)
        sunMarkers(view)
        nowDot(view)
    }

    private fun DrawScope.ground(view: View) {
        farHills(view)
        land(view)
    }

    private fun DrawScope.farHills(view: View) =
        // Pieces of a strip only fit together when everything moves at the same speed.
        hills(view, view.ground - 14.dp.toPx(), 11.dp.toPx(), 210.dp.toPx(), if (view.part == null) 0.45f else 1f, land = false)

    private fun DrawScope.land(view: View) =
        hills(view, view.ground, 4.dp.toPx(), 260.dp.toPx(), 1f, land = true)

    private inner class View(val scroll: Float, val top: Float, val ground: Float, val size: Size, val part: StripPart?) {
        /** Pixels drawn before the left edge. */
        val travel = part?.travel ?: scroll

        /** Whether something this wide would be cut off next to skipped days. */
        fun cut(center: Float, halfWidth: Float) = part != null &&
            (part.afterGap && center < halfWidth || part.beforeGap && center > size.width - halfWidth)

        val firstHour = layout.hour(scroll)
        val lastHour = layout.hour(scroll + size.width)
        fun x(hour: Float) = layout.x(hour) - scroll
        fun hour(x: Float) = when {
            part == null || part.skipped == 0 -> layout.hour(x + scroll)
            // Skipped days stay in the night around them.
            x < size.width / 2 -> part.from
            else -> part.to
        }
    }

    // Sky

    private fun DrawScope.sky(view: View) {
        val steps = (size.width / 20.dp.toPx()).toInt().coerceAtLeast(8)
        val tops = IntArray(steps + 1)
        val horizons = IntArray(steps + 1)
        for (i in 0..steps) {
            val hour = view.hour(size.width * i / steps)
            val colors = softSky(hour)
            val gray = cloudiness(hour)
            tops[i] = lerp(colors.top, lerp(colors.top, theme.overcast, 0.5f), gray).toArgb()
            horizons[i] = lerp(colors.horizon, theme.overcast, gray * 0.45f).toArgb()
        }
        fun across(colors: IntArray) = LinearGradient(0f, 0f, size.width, 0f, colors, null, Shader.TileMode.CLAMP)
        drawRect(ShaderBrush(across(tops)))
        val glow = LinearGradient(
            0f, view.top * 0.85f, 0f, view.ground,
            intArrayOf(0x00FFFFFF, 0x66FFFFFF, -1), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        drawRect(ShaderBrush(ComposeShader(across(horizons), glow, PorterDuff.Mode.DST_IN)))
    }

    /** Averaged over some hours around it. In winter, dawn is over so soon that it would look like a stripe. */
    private fun softSky(hour: Float): SkyColors {
        val skies = List(7) { theme.at(data.altitude(hour + DAWN_SPREAD * (it / 3f - 1))) }
        fun mean(color: (SkyColors) -> Color): Color {
            var red = 0f
            var green = 0f
            var blue = 0f
            for (sky in skies) {
                val part = color(sky)
                red += part.red
                green += part.green
                blue += part.blue
            }
            return Color(red / skies.size, green / skies.size, blue / skies.size)
        }
        return SkyColors(mean { it.top }, mean { it.horizon }, mean { it.farHills }, mean { it.land })
    }

    /** 0 for a clear sky, 1 for a grey one, without jumps between hours. */
    private fun cloudiness(hour: Float): Float {
        fun at(h: Float) = when (data.weather(h)?.kind) {
            null, WeatherKind.CLEAR -> 0f
            WeatherKind.PARTLY_CLOUDY -> 0.35f
            else -> 1f
        }
        return (at(hour - 1.5f) + at(hour - 0.5f) + at(hour + 0.5f) + at(hour + 1.5f)) / 4
    }

    private fun DrawScope.stars(view: View) {
        for (hour in floor(view.firstHour).toInt()..ceil(view.lastHour).toInt()) {
            val dark = ((-data.altitude(hour + 0.5f) - 5) / 7).coerceIn(0.0, 1.0).toFloat()
            val visible = dark * (1 - 0.85f * cloudiness(hour + 0.5f))
            if (visible <= 0.02f) continue
            val random = Random(hour * 7919)
            repeat(4) {
                val x = view.x(hour + random.nextFloat())
                val y = random.nextFloat() * (view.ground - 30.dp.toPx())
                val radius = (0.5f + random.nextFloat() * random.nextFloat() * 1.3f).dp.toPx()
                drawCircle(OnSky.copy(alpha = visible * (0.35f + 0.6f * random.nextFloat())), radius, Offset(x, y))
            }
        }
    }

    /** There is no sun in the sky: next to rain or clouds it looked like part of the forecast. */
    private fun DrawScope.moons(view: View) {
        forEachDay(view, margin = 4f) { _, start, end ->
            val midnight = highest(start, end) + 12
            if (data.altitude(midnight) < -4 && !view.cut(view.x(midnight), 36.dp.toPx())) {
                val height = view.top + (view.ground - view.top) * 0.24f
                moon(Offset(view.x(midnight), height), data.instant(midnight), 1 - 0.6f * cloudiness(midnight), midnight)
            }
        }
    }

    /** The hour when the sun is highest. */
    private fun highest(start: Float, end: Float): Float {
        var best = start
        var hour = start
        while (hour < end) {
            if (data.altitude(hour) > data.altitude(best)) best = hour
            hour += 0.25f
        }
        return best
    }

    private fun DrawScope.moon(center: Offset, at: Instant, strength: Float, hour: Float) {
        val radius = 12.dp.toPx()
        val sky = theme.at(data.altitude(hour)).top
        val light = lerp(sky, Color(0xFFF6F1DE), 0.35f + 0.65f * strength)
        drawCircle(
            Brush.radialGradient(
                listOf(light.copy(alpha = 0.32f * strength), light.copy(alpha = 0f)), center, radius * 3.4f,
            ),
            radius * 3.4f, center,
        )
        val disc = Rect(center, radius)
        drawOval(lerp(sky, light, 0.16f), disc.topLeft, disc.size)
        // Days since a known new moon, as a share of the moon's cycle.
        val phase = ((at.epochSeconds - 947_182_440) / 86_400.0 / 29.530588).let { it - floor(it) }
        val edge = cos(2 * PI * phase).toFloat()
        val growing = phase < 0.5
        val half = Path().apply { arcTo(disc, if (growing) -90f else 90f, 180f, true); close() }
        val middle = Path().apply { addOval(Rect(center.x - radius * abs(edge), disc.top, center.x + radius * abs(edge), disc.bottom)) }
        val lit = Path.combine(if (edge > 0) PathOperation.Difference else PathOperation.Union, half, middle)
        drawPath(lit, light)
    }

    private fun DrawScope.hills(view: View, base: Float, swing: Float, wave: Float, speed: Float, land: Boolean) {
        val outline = Path()
        outline.moveTo(0f, size.height)
        var x = 0f
        val step = 6.dp.toPx()
        while (x <= size.width + step) {
            val at = ((x + view.travel * speed) / wave * 2 * PI)
            val height = sin(at) + 0.5 * sin(at * 2.3 + 1) + 0.25 * sin(at * 5.1 + 2)
            outline.lineTo(x, base - swing * (height.toFloat() + 0.4f))
            x += step
        }
        outline.lineTo(size.width, size.height)
        outline.close()
        val steps = 12
        val colors = List(steps + 1) {
            val sky = softSky(view.hour(size.width * it / steps))
            if (land) sky.land else sky.farHills
        }
        drawPath(outline, Brush.horizontalGradient(colors))
    }

    // Weather

    private fun DrawScope.clouds(view: View) {
        val block = 3
        val first = floor(view.firstHour / block).toInt() - 2
        for (i in first..ceil(view.lastHour / block).toInt() + 1) {
            val hour = i * block + 1.5f
            val kind = data.weather(hour)?.kind ?: continue
            if (kind == WeatherKind.CLEAR) continue
            val night = data.altitude(hour) < -3
            val random = Random(i * 104_729)
            val space = view.ground - view.top
            val tint = lerp(Color.White, theme.at(data.altitude(hour)).top, if (night) 0.72f else 0.12f)
            val largest = if (kind == WeatherKind.PARTLY_CLOUDY) 72 else 112
            val width = minOf((largest - random.nextInt(30)).dp.toPx(), space * 0.9f)
            // Its top stays below the text on the sky, which is white too.
            val center = Offset(
                view.x(hour + (random.nextFloat() - 0.5f) * block * 0.7f),
                view.top + width * CLOUD_RISE + (space * 0.5f - width * CLOUD_RISE).coerceAtLeast(0f) * random.nextFloat(),
            )
            if (view.cut(center.x, width * 0.6f)) continue
            if (kind == WeatherKind.RAIN || kind == WeatherKind.THUNDER || kind == WeatherKind.SNOW) {
                falling(center, width, view.ground - 20.dp.toPx(), kind == WeatherKind.SNOW, random)
            }
            cloud(center, width, tint, if (night) 0.75f else 0.88f)
            if (kind == WeatherKind.THUNDER) bolt(center + Offset(0f, width * 0.2f), width * 0.32f)
            if (kind == WeatherKind.FOG) {
                repeat(3) { row ->
                    val y = view.ground - (14 + row * 11).dp.toPx()
                    val x = view.x(hour + random.nextFloat() - 0.5f)
                    drawLine(
                        OnSky.copy(alpha = 0.28f), Offset(x - 34.dp.toPx(), y), Offset(x + 34.dp.toPx(), y),
                        5.dp.toPx(), StrokeCap.Round,
                    )
                }
            }
        }
    }

    private fun DrawScope.cloud(center: Offset, width: Float, color: Color, alpha: Float) {
        val shape = cloudShape(center, width)
        val bounds = shape.getBounds()
        drawPath(
            shape,
            Brush.verticalGradient(
                listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.45f)), bounds.top, bounds.bottom,
            ),
        )
    }

    private fun DrawScope.falling(cloud: Offset, width: Float, bottom: Float, snow: Boolean, random: Random) {
        val depth = (bottom - cloud.y).coerceAtMost(90.dp.toPx())
        repeat(if (snow) 16 else 14) {
            val y = random.nextFloat()
            val x = cloud.x + (random.nextFloat() - 0.5f) * width * 0.95f - y * 8.dp.toPx()
            val top = cloud.y + width * 0.12f + y * depth
            val alpha = 0.85f * (1 - y * 0.7f)
            if (snow) {
                drawCircle(OnSky.copy(alpha = alpha), (1.1f + random.nextFloat() * 1.1f).dp.toPx(), Offset(x, top))
            } else {
                drawLine(
                    Rain.copy(alpha = alpha), Offset(x, top), Offset(x - 2.5.dp.toPx(), top + 8.dp.toPx()),
                    1.4.dp.toPx(), StrokeCap.Round,
                )
            }
        }
    }

    private fun DrawScope.bolt(at: Offset, height: Float) {
        val shape = Path().apply {
            moveTo(at.x + height * 0.12f, at.y - height * 0.1f)
            lineTo(at.x - height * 0.28f, at.y + height * 0.55f)
            lineTo(at.x - height * 0.02f, at.y + height * 0.55f)
            lineTo(at.x - height * 0.14f, at.y + height)
            lineTo(at.x + height * 0.30f, at.y + height * 0.36f)
            lineTo(at.x + height * 0.04f, at.y + height * 0.36f)
            close()
        }
        drawPath(shape, theme.sun)
    }

    /** The small weather picture on the ground, [size] wide. */
    private fun DrawScope.weatherIcon(kind: WeatherKind, night: Boolean, center: Offset, size: Float) {
        val alone = kind == WeatherKind.CLEAR
        if (alone || kind == WeatherKind.PARTLY_CLOUDY) {
            val at = if (alone) center else center + Offset(size * 0.16f, -size * 0.14f)
            val radius = size * if (alone) 0.27f else 0.22f
            if (night) {
                val disc = Path().apply { addOval(Rect(at, radius * 1.25f)) }
                val bite = Path().apply { addOval(Rect(at + Offset(radius * 0.75f, -radius * 0.4f), radius * 1.1f)) }
                drawPath(Path.combine(PathOperation.Difference, disc, bite), Color(0xFFF3EBCB))
            } else {
                drawCircle(theme.sun, radius, at)
                repeat(8) {
                    val angle = it * PI / 4
                    val out = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                    drawLine(theme.sun, at + out * (radius * 1.42f), at + out * (radius * 1.78f), size * 0.075f, StrokeCap.Round)
                }
            }
        }
        if (alone) return
        val drops = kind == WeatherKind.RAIN || kind == WeatherKind.SNOW || kind == WeatherKind.THUNDER
        val cloudAt = center + Offset(-size * 0.02f, if (drops) -size * 0.08f else size * 0.08f)
        drawPath(cloudShape(cloudAt, size * 0.86f), Color(0xFFE6EAF3))
        val y = cloudAt.y + size * 0.26f
        when (kind) {
            WeatherKind.RAIN -> for (i in -1..1) {
                val x = cloudAt.x + i * size * 0.2f
                drawLine(Rain, Offset(x, y), Offset(x - size * 0.06f, y + size * 0.17f), size * 0.085f, StrokeCap.Round)
            }
            WeatherKind.SNOW -> for (i in -1..1) {
                drawCircle(Color.White, size * 0.06f, Offset(cloudAt.x + i * size * 0.21f, y + size * if (i == 0) 0.17f else 0.07f))
            }
            WeatherKind.THUNDER -> bolt(Offset(cloudAt.x, y - size * 0.1f), size * 0.42f)
            WeatherKind.FOG -> for (i in 0..1) {
                val line = y + size * (0.03f + i * 0.13f)
                drawLine(Color(0xFFB9C1D0), Offset(cloudAt.x - size * 0.3f, line), Offset(cloudAt.x + size * 0.3f, line), size * 0.07f, StrokeCap.Round)
            }
            else -> Unit
        }
    }

    // Ground: days, hours and weather

    private fun DrawScope.days(view: View) {
        val hourStyle = label(11.sp, OnSky.copy(alpha = 0.72f))
        val dayStyle = label(if (style.compact) 11.sp else 14.sp, OnSky, FontWeight.Bold)
        forEachDay(view, margin = 0f) { day, start, end ->
            // The rest of a card may reach into a day that isn't shown.
            if (view.part?.beforeGap == true && start >= view.part.dayEnd) return@forEachDay
            val left = view.x(start)
            val right = view.x(end)
            if (start > 0) {
                drawLine(
                    Brush.verticalGradient(listOf(OnSky.copy(alpha = 0f), OnSky.copy(alpha = 0.28f)), view.top, view.ground),
                    Offset(left, view.top), Offset(left, size.height), 1.dp.toPx(),
                )
            }
            val hidden = items.count { it.lane == null && !it.ending && it.start >= start && it.start < end }
            val more = if (hidden > 0) "  +$hidden" else ""
            val name = measure(text.shortDay(day) + more, dayStyle)
            val pad = 10.dp.toPx()
            val nameX = maxOf(left + pad, minOf(maxOf(left + pad, pad * 1.4f), right - name.size.width - pad))
            val nameY = if (style.compact) size.height - 18.dp.toPx() else size.height - 27.dp.toPx()
            // Fades in at the right edge instead of being cut off.
            val cut = (nameX + name.size.width + 4.dp.toPx() - size.width) / (name.size.width * 0.4f)
            if (cut < 1) drawText(name, topLeft = Offset(nameX, nameY), alpha = 1 - cut.coerceAtLeast(0f))
            // In the app the name stays in view by itself. Pictures can't do that, so a wide day repeats it.
            val repeats = if (view.part == null) emptyList() else {
                generateSequence(nameX + NAME_DISTANCE.toPx()) { it + NAME_DISTANCE.toPx() }.takeWhile { it + name.size.width * 2 < right }.toList()
            }
            repeats.forEach { drawText(name, topLeft = Offset(it, nameY)) }
            val names = repeats + nameX

            var hour = start
            while (hour < end - 0.5f) {
                val time = data.instant(hour).toLocalDateTime(data.zone).time
                if (time.minute == 0 && time.hour % hourStep(hour) == 0) {
                    val center = view.x(hour + if (style.compact) 1.5f else 0f)
                    if (!view.cut(view.x(hour), 8.dp.toPx()) && center > -hourPx * 3 && center < size.width + hourPx * 3) {
                        val label = measure(text.hour(time), hourStyle)
                        val at = view.x(hour) - label.size.width / 2
                        when {
                            !style.compact -> drawText(label, topLeft = Offset(at, view.ground + 54.dp.toPx() * landScale))
                            names.none { at <= it + name.size.width + 6.dp.toPx() && at + label.size.width >= it - 6.dp.toPx() } ->
                                drawText(label, topLeft = Offset(at, nameY))
                        }
                        weatherAt(view, hour)
                    }
                }
                hour += 1
            }
        }
    }

    /** Hours between two times and forecasts: as close as there is room for. */
    private fun hourStep(hour: Float): Int {
        val width = (layout.x(hour + 0.5f) - layout.x(hour)) * 2 / density.density
        return listOf(1, 3).firstOrNull { it * width >= 40 } ?: 6
    }

    /** The ground's rows are laid out for the app's height and move closer in the widget. */
    private val landScale = (style.landHeight / TimelineStyle.App.landHeight).coerceAtMost(1f)

    private fun DrawScope.weatherAt(view: View, hour: Float) {
        val weather = data.weather(hour) ?: return
        val night = data.altitude(hour) < -0.8
        val degrees = "${weather.temperature.roundToInt()}°"
        val x = view.x(hour)
        if (style.compact) {
            val label = measure(degrees, label(11.sp, OnSky, FontWeight.SemiBold))
            val icon = 17.dp.toPx()
            val left = x - (icon + label.size.width) / 2
            val y = view.ground + 15.dp.toPx()
            weatherIcon(weather.kind, night, Offset(left + icon / 2, y), icon)
            drawText(label, topLeft = Offset(left + icon + 2.5.dp.toPx(), y - label.size.height / 2))
        } else {
            val label = measure(degrees, label(13.sp, OnSky, FontWeight.SemiBold))
            weatherIcon(weather.kind, night, Offset(x, view.ground + 24.dp.toPx() * landScale), 24.dp.toPx())
            drawText(label, topLeft = Offset(x - label.size.width / 2 + 2.dp.toPx(), view.ground + 37.dp.toPx() * landScale))
        }
    }

    private fun DrawScope.sunMarkers(view: View) {
        if (style.compact) return
        // Also those just out of view, because neighbours make room for each other.
        val markers = mutableListOf<SunMarker>()
        forEachDay(view, margin = 26f) { day, _, _ ->
            val sun = data.sun(day)
            sun?.sunrise?.let { markers += sunMarker(it, rising = true) }
            sun?.sunset?.let { markers += sunMarker(it, rising = false) }
        }
        fun overlap(left: SunMarker?, right: SunMarker?) =
            if (left == null || right == null) 0f else {
                ((left.width + right.width) / 2 + 4.dp.toPx() - (right.x - left.x)).coerceAtLeast(0f)
            }
        markers.sortBy { it.x }
        markers.forEachIndexed { i, marker ->
            val aside = (overlap(markers.getOrNull(i - 1), marker) - overlap(marker, markers.getOrNull(i + 1))) / 2
            draw(marker, marker.x + aside, view)
        }
    }

    private class SunMarker(val x: Float, val rising: Boolean, val label: TextLayoutResult, val width: Float)

    private fun DrawScope.sunMarker(at: Instant, rising: Boolean): SunMarker {
        val label = measure(text.time(at.toLocalDateTime(data.zone).time), label(11.sp, OnSky, FontWeight.SemiBold))
        return SunMarker(layout.x(data.hour(at)), rising, label, SUN_ICON.toPx() + label.size.width + 17.dp.toPx())
    }

    /** [x] is its middle, on the whole timeline. */
    private fun DrawScope.draw(marker: SunMarker, x: Float, view: View) {
        val label = marker.label
        val rising = marker.rising
        val width = marker.width
        val icon = SUN_ICON.toPx()
        val height = 19.dp.toPx()
        val topLeft = Offset(x - view.scroll - width / 2, view.ground - 23.dp.toPx())
        drawRoundRect(Color(0xFF10132A).copy(alpha = 0.55f), topLeft, Size(width, height), CornerRadius(height / 2))
        // A half sun on a line, with an arrow for up or down.
        val base = Offset(topLeft.x + 6.dp.toPx() + icon / 2, topLeft.y + height * 0.72f)
        val radius = icon * 0.30f
        drawArc(theme.sun, 180f, 180f, true, base - Offset(radius, radius), Size(radius * 2, radius * 2))
        val line = 1.3.dp.toPx()
        drawLine(theme.sun, base - Offset(icon / 2, 0f), base + Offset(icon / 2, 0f), line, StrokeCap.Round)
        val tip = base.y - icon * if (rising) 0.80f else 0.46f
        val wing = base.y - icon * 0.63f
        for (side in listOf(-1, 1)) {
            drawLine(theme.sun, Offset(base.x, tip), Offset(base.x + side * icon * 0.2f, wing), line, StrokeCap.Round)
        }
        drawText(label, topLeft = Offset(topLeft.x + icon + 10.dp.toPx(), topLeft.y + (height - label.size.height) / 2))
    }

    private fun DrawScope.nowLine(view: View) {
        val x = view.x(data.hour(data.now))
        val y = trackY(view)
        drawLine(
            Brush.verticalGradient(listOf(theme.sun.copy(alpha = 0f), theme.sun), view.top, view.top + (y - view.top) * 0.6f),
            Offset(x, view.top), Offset(x, y), 2.dp.toPx(),
        )
    }

    private fun DrawScope.nowDot(view: View) {
        val x = view.x(data.hour(data.now))
        val y = trackY(view)
        drawCircle(OnSky, 5.5.dp.toPx(), Offset(x, y))
        drawCircle(theme.sun, 4.dp.toPx(), Offset(x, y))
    }

    // Events

    private fun DrawScope.trackY(view: View) = view.ground + 3.dp.toPx()

    private fun DrawScope.events(view: View) {
        // The thick bars of long events lie below the others.
        val shown = items.filter { !it.ending && it.end >= view.firstHour && it.start <= view.lastHour }.sortedByDescending { it.end - it.start }
        val track = trackY(view)
        shown.forEach { item ->
            val color = barColor(item)
            val from = view.x(item.start)
            val to = maxOf(view.x(item.end), from + 5.dp.toPx())
            val height = barHeight(item)
            drawRoundRect(color, Offset(from, track - height / 2), Size(to - from, height), CornerRadius(height / 2))
        }
        val cards = items.mapNotNull { item -> cardRect(item, view.scroll, view.size, view.top)?.let { item to it } }
        cards.filter { !it.first.allDay && it.first.start >= 0 }.forEach { (item, rect) ->
            // A card that had to move aside tells its time in words only; long lines would cross other cards' lines.
            val x = view.x(item.start) + 1.dp.toPx()
            if (rect.left < x) {
                drawLine(CardColor.copy(alpha = cardAlpha(rect, view.top)), Offset(x, rect.bottom - 12.dp.toPx()), Offset(x, track), 2.dp.toPx())
            }
        }
        shown.filter { isLong(it) }.forEach { item ->
            val end = Offset(view.x(item.end), track)
            drawCircle(CardColor, 5.5.dp.toPx(), end)
            drawCircle(theme.color(item.entry), 3.5.dp.toPx(), end)
        }
        cards.forEach { (item, rect) -> card(item, rect, cardAlpha(rect, view.top)) }
    }

    private fun isLong(item: TimelineItem) = item.end - item.start > 24

    private fun DrawScope.barHeight(item: TimelineItem) = (if (isLong(item)) 8.dp else 5.dp).toPx()

    private fun barColor(item: TimelineItem) = lerp(theme.color(item.entry), Color.White, 0.35f)

    /** Cards fade out where a shrinking timeline has no room for them. */
    private fun cardAlpha(card: Rect, top: Float): Float = (1 - (top - card.top) / (20 * density.density)).coerceIn(0f, 1f)

    private fun cardRect(item: TimelineItem, scroll: Float, size: Size, contentTop: Float): Rect? = with(density) {
        val lane = item.lane ?: return null
        val width = labels(item.card).width
        val bottom = size.height - style.landHeight.toPx() - style.cardGap.toPx() - lane * LANE_HEIGHT.toPx()
        val top = bottom - CARD_HEIGHT.toPx()
        val left = item.left - scroll
        Rect(left, top, left + width, bottom).takeIf { cardAlpha(it, contentTop) > 0f && it.right > 0 && left < size.width }
    }

    private fun DrawScope.card(item: TimelineItem, rect: Rect, alpha: Float) {
        val corner = CornerRadius(13.dp.toPx())
        drawRoundRect(Color.Black.copy(alpha = 0.16f * alpha), rect.topLeft + Offset(0f, 2.dp.toPx()), rect.size, corner)
        drawRoundRect(CardColor.copy(alpha = alpha), rect.topLeft, rect.size, corner)
        val labels = labels(item.card)
        val color = theme.color(item.entry)
        val block = Path().apply {
            addRoundRect(RoundRect(Rect(rect.topLeft, Size(labels.leftWidth, rect.height)), topLeft = corner, bottomLeft = corner))
        }
        drawPath(block, (if (item.ending) lerp(color, CardColor, ENDING_TINT) else color).copy(alpha = alpha))
        val unitHeight = labels.unit?.size?.height ?: 0
        // The lines of the number and its unit overlap a little, to sit close together.
        val tuck = if (labels.unit == null) 0f else 3.dp.toPx()
        var y = rect.top + (rect.height - labels.left.size.height - unitHeight + tuck) / 2
        drawText(labels.left, topLeft = Offset(rect.left + (labels.leftWidth - labels.left.size.width) / 2, y), alpha = alpha)
        labels.unit?.let {
            y += labels.left.size.height - tuck
            drawText(it, topLeft = Offset(rect.left + (labels.leftWidth - it.size.width) / 2, y), alpha = alpha)
        }
        val x = rect.left + labels.leftWidth + 9.dp.toPx()
        val icon = CARD_ICON.toPx()
        y = rect.top + (rect.height - labels.title.size.height - labels.detail.size.height) / 2
        icon(entryIcon(item.entry), Rect(Offset(x, y + (labels.title.size.height - icon) / 2), Size(icon, icon)), color, alpha)
        drawText(labels.title, topLeft = Offset(x + icon + 4.dp.toPx(), y), alpha = alpha)
        drawText(labels.detail, topLeft = Offset(x, y + labels.title.size.height), alpha = alpha)
    }

    private fun measureCard(card: TimelineCard): CardLabels = with(density) {
        val entry = card.entry
        val onColor = if (card.ending) theme.color(entry) else Color.White
        val parts = text.timeLeft(if (card.ending) entry.atItsEnd() else entry, data.now, data.zone, style.live)
        val left = measure(parts.value, label(if (parts.unit == null) 14.sp else 19.sp, onColor, FontWeight.ExtraBold))
        val unit = parts.unit?.let { measure(it, label(11.sp, onColor, FontWeight.Bold)) }
        val leftWidth = maxOf(COUNTDOWN_MIN_WIDTH.toPx(), maxOf(left.size.width, unit?.size?.width ?: 0) + 14.dp.toPx())
        val around = leftWidth + 19.dp.toPx()
        val icon = CARD_ICON.toPx() + 4.dp.toPx()
        fun line(value: String, style: TextStyle, taken: Float) = measurer.measure(
            value, style, TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = (CARD_MAX_WIDTH.toPx() - around - taken).toInt()), density = this@TimelinePainter.density,
        )
        val title = line(text.title(entry), label(14.sp, CardText, FontWeight.Bold), icon)
        val detail = line(detail(card), label(11.sp, CardMuted, FontWeight.Medium), 0f)
        CardLabels(left, unit, leftWidth, title, detail, around + maxOf(title.size.width + icon, detail.size.width.toFloat()))
    }

    private fun detail(card: TimelineCard): String {
        val entry = card.entry
        val endTime = entry.endTime
        return when {
            card.ending -> text.ending(entry)
            // On the last day, the time says more than the date.
            entry.date < data.today && entry.endDate == data.today && endTime != null && entry.endsAtTime -> text.until(endTime)
            else -> text.whenText(entry) ?: text.source(entry)
        }
    }

    /** Counting down to the end instead of the start. */
    private fun CalendarEntry.atItsEnd() = copy(date = endDate, startTime = endTime.takeIf { endsAtTime })

    private fun DrawScope.icon(@DrawableRes id: Int, bounds: Rect, color: Color, alpha: Float) {
        val drawable = icons.getOrPut(id) { requireNotNull(context.getDrawable(id)).mutate() }
        drawable.setTint(color.toArgb())
        drawable.alpha = (alpha * 255).roundToInt()
        translate(bounds.left, bounds.top) {
            drawable.setBounds(0, 0, bounds.width.roundToInt(), bounds.height.roundToInt())
            drawIntoCanvas { drawable.draw(it.nativeCanvas) }
        }
    }

    // Helpers

    private fun forEachDay(view: View, margin: Float, block: (day: LocalDate, start: Float, end: Float) -> Unit) {
        var day = data.day(view.firstHour - margin)
        while (true) {
            val start = data.startOf(day)
            if (start > view.lastHour + margin) return
            val next = day.plus(1, DateTimeUnit.DAY)
            block(day, start, data.startOf(next))
            day = next
        }
    }

    private fun label(size: TextUnit, color: Color, weight: FontWeight = FontWeight.Medium) =
        TextStyle(color = color, fontSize = size, fontWeight = weight, fontFamily = font)

    private fun measure(value: String, style: TextStyle) = measurer.measure(value, style, maxLines = 1, softWrap = false, density = density)
}

/** A flat-bottomed cloud around [center]. */
private fun cloudShape(center: Offset, width: Float): Path {
    fun at(x: Float, y: Float) = center + Offset(x * width, y * width)
    val base = Path().apply {
        val topLeft = at(-0.5f, -0.06f)
        addRoundRect(RoundRect(Rect(topLeft, Size(width, width * 0.28f)), CornerRadius(width * 0.14f)))
    }
    val left = Path().apply { addOval(Rect(at(-0.17f, -0.05f), width * 0.19f)) }
    val right = Path().apply { addOval(Rect(at(0.13f, -0.09f), width * 0.25f)) }
    return Path.combine(PathOperation.Union, Path.combine(PathOperation.Union, base, left), right)
}
