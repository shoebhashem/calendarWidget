package com.calendarwidget.shared.timeline

import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.category
import com.calendarwidget.shared.sky.WeatherKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/** Sizes in dp that differ between the app and the widget's different heights. */
data class TimelineStyle(
    val hourWidth: Float,
    /** The dark ground at the bottom, which carries the weather, the hours and the days. */
    val landHeight: Float,
    /** One row for both hours and days, for low widgets. */
    val compact: Boolean = false,
    val lanes: Int = 3,
    /** Room between the ground and the lowest card, where sunrise and sunset are written. */
    val cardGap: Float = 28f,
    /** Whether the drawing is renewed every minute, so minutes left can be shown. */
    val live: Boolean = true,
) {
    /** Only as many rows of cards as fit; the day's name then says how many more events there are. */
    fun fitting(height: Float, contentTop: Float): TimelineStyle {
        val room = height - contentTop - landHeight - cardGap + (LANE_HEIGHT - CARD_HEIGHT)
        return copy(lanes = (room / LANE_HEIGHT).toInt().coerceIn(0, lanes))
    }

    companion object {
        val App = TimelineStyle(hourWidth = 16f, landHeight = 104f, lanes = 2)
        val Widget = TimelineStyle(hourWidth = 11f, landHeight = 80f, lanes = 3, cardGap = 24f, live = false)
        val LowWidget = TimelineStyle(hourWidth = 11f, landHeight = 46f, compact = true, lanes = 2, cardGap = 10f, live = false)

        /** For the iPhone's widgets, which can be lower than Android's. */
        val SmallWidget = TimelineStyle(hourWidth = 11f, landHeight = 42f, compact = true, lanes = 1, cardGap = 6f, live = false)
    }
}

private const val MEDIUM = 500
private const val SEMI_BOLD = 600
private const val BOLD = 700
private const val EXTRA_BOLD = 800

// Sizes are in dp.
private const val CARD_HEIGHT = 44f
/** A card and the space above it. */
private const val LANE_HEIGHT = 50f
/** Long titles are cut short to keep the timeline tidy; tapping the card shows all of it. */
private const val CARD_MAX_WIDTH = 188f

/** The coloured start of a card, with the time left. */
private const val COUNTDOWN_MIN_WIDTH = 46f

private val CardColor = rgb(0xFDFDFF)
private val CardText = rgb(0x17181F)
private val CardMuted = rgb(0x5A5C68)
private val OnSky = Rgba.White
private val Rain = rgb(0x8EC9FF)

/** The card for an event's end has a paler start, to tell it from an event that begins. */
private const val ENDING_TINT = 0.82f

private const val CARD_ICON = 15f

/** Days at the start of the strip that are shown even when nothing happens on them. */
private const val NEAR_DAYS = 3

/** Every day of an event is on the strip when it takes no more days than this. */
private const val SHORT_TRIP_DAYS = 5

/** The list has the dates after them. */
private const val MAX_STRIP_DAYS = 60

/** Hours before the current time that are still on the strip. */
private const val HOURS_BEFORE = 2.5f

private const val GAP_WIDTH = 78f

private const val SUN_ICON = 13f

private const val NAME_DISTANCE = 290f

/** Hours of dawn and dusk that are blended on either side. */
private const val DAWN_SPREAD = 2.4f

/** How far a cloud reaches above its centre, as a share of its width. */
private const val CLOUD_RISE = 0.35f

/**
 * Draws the timeline: sky, moon, weather, events and hours. The app and
 * the widget share it. Drawing only covers the visible hours, so the timeline
 * can be as long as needed.
 *
 * [density] is the number of pixels in a dp, or 1 where the canvas counts in points.
 */
class TimelinePainter(
    val data: TimelineData,
    private val theme: SkyTheme,
    private val style: TimelineStyle,
    private val density: Float,
    private val ruler: TextRuler,
    private val text: EntryText,
) {
    private val hourPx = style.hourWidth.dp

    private class CardLabels(
        val left: Label,
        val unit: Label?,
        /** Width of the coloured part. */
        val leftWidth: Float,
        val title: Label,
        val detail: Label,
        val width: Float,
    )

    private val labels = HashMap<TimelineCard, CardLabels>()
    private fun labels(card: TimelineCard) = labels.getOrPut(card) { measureCard(card) }
    private val layout = run {
        val sizes = CardSizes({ labels(it).width }, style.lanes, gap = 8.dp, smallShift = 20.dp)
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
        val gapWidth = GAP_WIDTH.dp
        val days = items.map { maxOf(data.day(it.start), data.today) }.toMutableSet()
        for (item in items.filter { it.ending }) {
            val first = maxOf(item.entry.date, data.today)
            val length = first.daysUntil(item.entry.endDate)
            if (length < SHORT_TRIP_DAYS) for (i in 1 until length) days.add(first.plus(i, DateTimeUnit.DAY))
        }
        for (i in 0 until NEAR_DAYS) days.add(data.today.plus(i, DateTimeUnit.DAY))
        val parts = mutableListOf<StripPart>()
        var travel = 0f
        val shown = days.sorted().take(MAX_STRIP_DAYS)
        shown.forEachIndexed { index, day ->
            val end = data.startOf(day.plus(1, DateTimeUnit.DAY))
            val next = shown.getOrNull(index + 1)
            val skipped = next?.let { day.daysUntil(it) - 1 } ?: 0
            val alone = next == null || skipped > 0
            // Late in the evening it starts earlier, to leave room for the day's name.
            val from = if (index == 0) minOf(data.hour(data.now) - HOURS_BEFORE, end - 9) else data.startOf(day)
            // Cards of the evening may reach past midnight.
            val lastCard = items.filter { it.lane != null && it.left >= layout.x(from) && it.left < layout.x(end) }
                .maxOfOrNull { it.left + labels(it.card).width + 8.dp }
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
    fun SkyCanvas.paintPart(part: StripPart, contentTop: Float) {
        if (part.skipped == 0) {
            paint(View(part.scroll, contentTop, size.height - style.landHeight.dp, size, part))
            return
        }
        val view = View(0f, contentTop, size.height - style.landHeight.dp, size, part)
        sky(view)
        val random = Random(part.skipped * 7919 + part.from.toInt())
        repeat(26) {
            val at = Offset(random.nextFloat() * size.width, random.nextFloat() * (view.ground - 30.dp))
            circle(OnSky.alpha(0.25f + 0.5f * random.nextFloat()), (0.5f + random.nextFloat()).dp, at)
        }
        ground(view)
        val track = trackY(view)
        items.filter { !it.ending && it.start < part.from && it.end > part.dayEnd + 1 }.forEach { item ->
            val share = ((item.end - part.dayEnd) / (part.to - part.dayEnd)).coerceIn(0f, 1f)
            val height = barHeight(item)
            fill(Shape.Box(Rect(Offset(0f, track - height / 2), Size(size.width * share, height))), barColor(item))
        }
        val step = 9.dp
        var x = step / 2 + (size.width % step) / 2
        while (x < size.width) {
            circle(OnSky.alpha(0.55f), 1.5.dp, Offset(x, track))
            x += step
        }
        val ahead = part.skipped + 1
        val days = measure(text.days(ahead), label(14, OnSky, BOLD))
        val later = measure(text.later, label(12, OnSky.alpha(0.8f)))
        val top = view.ground + 8.dp + (style.landHeight.dp - 8.dp - days.height - later.height) / 2
        text(days, at = Offset((size.width - days.width) / 2, top))
        text(later, at = Offset((size.width - later.width) / 2, top + days.height))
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
    fun SkyCanvas.paint(scroll: Float, contentTop: Float) {
        paint(View(scroll, contentTop, size.height - style.landHeight.dp, size, part = null))
    }

    /** Like [paint], for a canvas that shows a fixed piece of the timeline and is scrolled with it. Neighbouring pieces fit together. */
    fun SkyCanvas.paintPiece(scroll: Float, contentTop: Float) {
        paint(View(scroll, contentTop, size.height - style.landHeight.dp, size, part = null, still = true))
    }

    private fun SkyCanvas.paint(view: View) {
        sky(view)
        stars(view)
        // A low widget has no sky left below its text.
        val roomy = view.ground - view.top > 40.dp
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

    private fun SkyCanvas.ground(view: View) {
        farHills(view)
        land(view)
    }

    private fun SkyCanvas.farHills(view: View) =
        // Pieces of a strip only fit together when everything moves at the same speed.
        hills(view, view.ground - 14.dp, 11.dp, 210.dp, if (view.still) 1f else 0.45f, land = false)

    private fun SkyCanvas.land(view: View) =
        hills(view, view.ground, 4.dp, 260.dp, 1f, land = true)

    private inner class View(
        val scroll: Float, val top: Float, val ground: Float, val size: Size, val part: StripPart?,
        /** Whether it is moved as a picture, so nothing in it can move by itself. */
        val still: Boolean = part != null,
    ) {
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

    private fun SkyCanvas.sky(view: View) {
        val steps = (size.width / 20.dp).toInt().coerceAtLeast(8)
        val tops = mutableListOf<Rgba>()
        val horizons = mutableListOf<Rgba>()
        for (i in 0..steps) {
            val hour = view.hour(size.width * i / steps)
            val colors = softSky(hour)
            val gray = cloudiness(hour)
            tops += mix(colors.top, mix(colors.top, theme.overcast, 0.5f), gray)
            horizons += mix(colors.horizon, theme.overcast, gray * 0.45f)
        }
        fill(Shape.Box(Rect(Offset(0f, 0f), size)), Paint.Across(tops))
        fillFadingIn(horizons, view.top * 0.85f, view.ground)
    }

    /** Averaged over some hours around it. In winter, dawn is over so soon that it would look like a stripe. */
    private fun softSky(hour: Float): SkyColors {
        val skies = List(7) { theme.at(data.altitude(hour + DAWN_SPREAD * (it / 3f - 1))) }
        fun mean(color: (SkyColors) -> Rgba): Rgba {
            var red = 0f
            var green = 0f
            var blue = 0f
            for (sky in skies) {
                val part = color(sky)
                red += part.red
                green += part.green
                blue += part.blue
            }
            return Rgba(red / skies.size, green / skies.size, blue / skies.size)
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

    private fun SkyCanvas.stars(view: View) {
        for (hour in floor(view.firstHour).toInt()..ceil(view.lastHour).toInt()) {
            val dark = ((-data.altitude(hour + 0.5f) - 5) / 7).coerceIn(0.0, 1.0).toFloat()
            val visible = dark * (1 - 0.85f * cloudiness(hour + 0.5f))
            if (visible <= 0.02f) continue
            val random = Random(hour * 7919)
            repeat(4) {
                val x = view.x(hour + random.nextFloat())
                val y = random.nextFloat() * (view.ground - 30.dp)
                val radius = (0.5f + random.nextFloat() * random.nextFloat() * 1.3f).dp
                circle(OnSky.alpha(visible * (0.35f + 0.6f * random.nextFloat())), radius, Offset(x, y))
            }
        }
    }

    /** There is no sun in the sky: next to rain or clouds it looked like part of the forecast. */
    private fun SkyCanvas.moons(view: View) {
        forEachDay(view, margin = 4f) { _, start, end ->
            val midnight = highest(start, end) + 12
            if (data.altitude(midnight) < -4 && !view.cut(view.x(midnight), 36.dp)) {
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

    private fun SkyCanvas.moon(center: Offset, at: Instant, strength: Float, hour: Float) {
        val radius = 12.dp
        val sky = theme.at(data.altitude(hour)).top
        val light = mix(sky, rgb(0xF6F1DE), 0.35f + 0.65f * strength)
        fill(Shape.Oval(Rect(center, radius * 3.4f)), Paint.Glow(light.alpha(0.32f * strength), center, radius * 3.4f))
        val disc = Rect(center, radius)
        fill(Shape.Oval(disc), mix(sky, light, 0.16f))
        // Days since a known new moon, as a share of the moon's cycle.
        val phase = ((at.epochSeconds - 947_182_440) / 86_400.0 / 29.530588).let { it - floor(it) }
        val edge = cos(2 * PI * phase).toFloat()
        val growing = phase < 0.5
        val half = Shape.HalfOval(disc, if (growing) -90f else 90f)
        val middle = Shape.Oval(Rect(center.x - radius * abs(edge), disc.top, center.x + radius * abs(edge), disc.bottom))
        fill(if (edge > 0) Shape.Difference(half, middle) else Shape.Union(half, middle), light)
    }

    private fun SkyCanvas.hills(view: View, base: Float, swing: Float, wave: Float, speed: Float, land: Boolean) {
        val outline = mutableListOf(Offset(0f, size.height))
        var x = 0f
        val step = 6.dp
        while (x <= size.width + step) {
            val at = ((x + view.travel * speed) / wave * 2 * PI)
            val height = sin(at) + 0.5 * sin(at * 2.3 + 1) + 0.25 * sin(at * 5.1 + 2)
            outline += Offset(x, base - swing * (height.toFloat() + 0.4f))
            x += step
        }
        outline += Offset(size.width, size.height)
        val steps = 12
        val colors = List(steps + 1) {
            val sky = softSky(view.hour(size.width * it / steps))
            if (land) sky.land else sky.farHills
        }
        fill(Shape.Polygon(outline), Paint.Across(colors))
    }

    // Weather

    private fun SkyCanvas.clouds(view: View) {
        val block = 3
        val first = floor(view.firstHour / block).toInt() - 2
        for (i in first..ceil(view.lastHour / block).toInt() + 1) {
            val hour = i * block + 1.5f
            val kind = data.weather(hour)?.kind ?: continue
            if (kind == WeatherKind.CLEAR) continue
            val night = data.altitude(hour) < -3
            val random = Random(i * 104_729)
            val space = view.ground - view.top
            val tint = mix(Rgba.White, theme.at(data.altitude(hour)).top, if (night) 0.72f else 0.12f)
            val largest = if (kind == WeatherKind.PARTLY_CLOUDY) 72 else 112
            val width = minOf((largest - random.nextInt(30)).dp, space * 0.9f)
            // Its top stays below the text on the sky, which is white too.
            val center = Offset(
                view.x(hour + (random.nextFloat() - 0.5f) * block * 0.7f),
                view.top + width * CLOUD_RISE + (space * 0.5f - width * CLOUD_RISE).coerceAtLeast(0f) * random.nextFloat(),
            )
            if (view.cut(center.x, width * 0.6f)) continue
            if (kind == WeatherKind.RAIN || kind == WeatherKind.THUNDER || kind == WeatherKind.SNOW) {
                falling(center, width, view.ground - 20.dp, kind == WeatherKind.SNOW, random)
            }
            cloud(center, width, tint, if (night) 0.75f else 0.88f)
            if (kind == WeatherKind.THUNDER) bolt(center + Offset(0f, width * 0.2f), width * 0.32f)
            if (kind == WeatherKind.FOG) {
                repeat(3) { row ->
                    val y = view.ground - (14 + row * 11).dp
                    val x = view.x(hour + random.nextFloat() - 0.5f)
                    line(
                        OnSky.alpha(0.28f), Offset(x - 34.dp, y), Offset(x + 34.dp, y),
                        5.dp, round = true,
                    )
                }
            }
        }
    }

    private fun SkyCanvas.cloud(center: Offset, width: Float, color: Rgba, alpha: Float) {
        fill(
            cloudShape(center, width),
            Paint.Down(color.alpha(alpha), color.alpha(alpha * 0.45f), center.y - width * CLOUD_TOP, center.y + width * CLOUD_BOTTOM),
        )
    }

    private fun SkyCanvas.falling(cloud: Offset, width: Float, bottom: Float, snow: Boolean, random: Random) {
        val depth = (bottom - cloud.y).coerceAtMost(90.dp)
        repeat(if (snow) 16 else 14) {
            val y = random.nextFloat()
            val x = cloud.x + (random.nextFloat() - 0.5f) * width * 0.95f - y * 8.dp
            val top = cloud.y + width * 0.12f + y * depth
            val alpha = 0.85f * (1 - y * 0.7f)
            if (snow) {
                circle(OnSky.alpha(alpha), (1.1f + random.nextFloat() * 1.1f).dp, Offset(x, top))
            } else {
                line(
                    Rain.alpha(alpha), Offset(x, top), Offset(x - 2.5.dp, top + 8.dp),
                    1.4.dp, round = true,
                )
            }
        }
    }

    private fun SkyCanvas.bolt(at: Offset, height: Float) {
        val shape = listOf(
            Offset(at.x + height * 0.12f, at.y - height * 0.1f),
            Offset(at.x - height * 0.28f, at.y + height * 0.55f),
            Offset(at.x - height * 0.02f, at.y + height * 0.55f),
            Offset(at.x - height * 0.14f, at.y + height),
            Offset(at.x + height * 0.30f, at.y + height * 0.36f),
            Offset(at.x + height * 0.04f, at.y + height * 0.36f),
        )
        fill(Shape.Polygon(shape), theme.sun)
    }

    /** The small weather picture on the ground, [size] wide. */
    private fun SkyCanvas.weatherIcon(kind: WeatherKind, night: Boolean, center: Offset, size: Float) {
        val alone = kind == WeatherKind.CLEAR
        if (alone || kind == WeatherKind.PARTLY_CLOUDY) {
            val at = if (alone) center else center + Offset(size * 0.16f, -size * 0.14f)
            val radius = size * if (alone) 0.27f else 0.22f
            if (night) {
                val disc = Shape.Oval(Rect(at, radius * 1.25f))
                val bite = Shape.Oval(Rect(at + Offset(radius * 0.75f, -radius * 0.4f), radius * 1.1f))
                fill(Shape.Difference(disc, bite), rgb(0xF3EBCB))
            } else {
                circle(theme.sun, radius, at)
                repeat(8) {
                    val angle = it * PI / 4
                    val out = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                    line(theme.sun, at + out * (radius * 1.42f), at + out * (radius * 1.78f), size * 0.075f, round = true)
                }
            }
        }
        if (alone) return
        val drops = kind == WeatherKind.RAIN || kind == WeatherKind.SNOW || kind == WeatherKind.THUNDER
        val cloudAt = center + Offset(-size * 0.02f, if (drops) -size * 0.08f else size * 0.08f)
        fill(cloudShape(cloudAt, size * 0.86f), rgb(0xE6EAF3))
        val y = cloudAt.y + size * 0.26f
        when (kind) {
            WeatherKind.RAIN -> for (i in -1..1) {
                val x = cloudAt.x + i * size * 0.2f
                line(Rain, Offset(x, y), Offset(x - size * 0.06f, y + size * 0.17f), size * 0.085f, round = true)
            }
            WeatherKind.SNOW -> for (i in -1..1) {
                circle(Rgba.White, size * 0.06f, Offset(cloudAt.x + i * size * 0.21f, y + size * if (i == 0) 0.17f else 0.07f))
            }
            WeatherKind.THUNDER -> bolt(Offset(cloudAt.x, y - size * 0.1f), size * 0.42f)
            WeatherKind.FOG -> for (i in 0..1) {
                val line = y + size * (0.03f + i * 0.13f)
                line(rgb(0xB9C1D0), Offset(cloudAt.x - size * 0.3f, line), Offset(cloudAt.x + size * 0.3f, line), size * 0.07f, round = true)
            }
            else -> Unit
        }
    }

    // Ground: days, hours and weather

    private fun SkyCanvas.days(view: View) {
        val hourStyle = label(11, OnSky.alpha(0.72f))
        val dayStyle = label(if (style.compact) 11 else 14, OnSky, BOLD)
        forEachDay(view, margin = 0f) { day, start, end ->
            // The rest of a card may reach into a day that isn't shown.
            if (view.part?.beforeGap == true && start >= view.part.dayEnd) return@forEachDay
            val left = view.x(start)
            val right = view.x(end)
            if (start > 0) {
                line(
                    Paint.Down(OnSky.alpha(0f), OnSky.alpha(0.28f), view.top, view.ground),
                    Offset(left, view.top), Offset(left, size.height), 1.dp,
                )
            }
            val hidden = items.count { it.lane == null && !it.ending && it.start >= start && it.start < end }
            val more = if (hidden > 0) "  +$hidden" else ""
            val name = measure(text.shortDay(day) + more, dayStyle)
            val pad = 10.dp
            val nameX = when {
                view.still && view.part == null -> left + pad
                else -> maxOf(left + pad, minOf(maxOf(left + pad, pad * 1.4f), right - name.width - pad))
            }
            val nameY = if (style.compact) size.height - 18.dp else size.height - 27.dp
            // Fades in at the right edge instead of being cut off.
            val cut = if (view.still && view.part == null) 0f else (nameX + name.width + 4.dp - size.width) / (name.width * 0.4f)
            if (cut < 1) text(name, at = Offset(nameX, nameY), alpha = 1 - cut.coerceAtLeast(0f))
            // In the app the name stays in view by itself. Pictures can't do that, so a wide day repeats it.
            val repeats = if (!view.still) emptyList() else {
                generateSequence(nameX + NAME_DISTANCE.dp) { it + NAME_DISTANCE.dp }.takeWhile { it + name.width * 2 < right }.toList()
            }
            repeats.forEach { text(name, at = Offset(it, nameY)) }
            val names = repeats + nameX

            var hour = start
            while (hour < end - 0.5f) {
                val time = data.instant(hour).toLocalDateTime(data.zone).time
                if (time.minute == 0 && time.hour % hourStep(hour) == 0) {
                    val center = view.x(hour + if (style.compact) 1.5f else 0f)
                    if (!view.cut(view.x(hour), 8.dp) && center > -hourPx * 3 && center < size.width + hourPx * 3) {
                        val label = measure(text.hour(time), hourStyle)
                        val at = view.x(hour) - label.width / 2
                        when {
                            !style.compact -> text(label, at = Offset(at, view.ground + 54.dp * landScale))
                            names.none { at <= it + name.width + 6.dp && at + label.width >= it - 6.dp } ->
                                text(label, at = Offset(at, nameY))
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
        val width = (layout.x(hour + 0.5f) - layout.x(hour)) * 2 / density
        return listOf(1, 3).firstOrNull { it * width >= 40 } ?: 6
    }

    /** The ground's rows are laid out for the app's height and move closer in the widget. */
    private val landScale = (style.landHeight / TimelineStyle.App.landHeight).coerceAtMost(1f)

    private fun SkyCanvas.weatherAt(view: View, hour: Float) {
        val weather = data.weather(hour) ?: return
        val night = data.altitude(hour) < -0.8
        val degrees = "${weather.temperature.roundToInt()}°"
        val x = view.x(hour)
        if (style.compact) {
            val label = measure(degrees, label(11, OnSky, SEMI_BOLD))
            val icon = 17.dp
            val left = x - (icon + label.width) / 2
            val y = view.ground + 15.dp
            weatherIcon(weather.kind, night, Offset(left + icon / 2, y), icon)
            text(label, at = Offset(left + icon + 2.5.dp, y - label.height / 2))
        } else {
            val label = measure(degrees, label(13, OnSky, SEMI_BOLD))
            weatherIcon(weather.kind, night, Offset(x, view.ground + 24.dp * landScale), 24.dp)
            text(label, at = Offset(x - label.width / 2 + 2.dp, view.ground + 37.dp * landScale))
        }
    }

    private fun SkyCanvas.sunMarkers(view: View) {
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
                ((left.width + right.width) / 2 + 4.dp - (right.x - left.x)).coerceAtLeast(0f)
            }
        markers.sortBy { it.x }
        markers.forEachIndexed { i, marker ->
            val aside = (overlap(markers.getOrNull(i - 1), marker) - overlap(marker, markers.getOrNull(i + 1))) / 2
            draw(marker, marker.x + aside, view)
        }
    }

    private class SunMarker(val x: Float, val rising: Boolean, val label: Label, val width: Float)

    private fun SkyCanvas.sunMarker(at: Instant, rising: Boolean): SunMarker {
        val label = measure(text.time(at.toLocalDateTime(data.zone).time), label(11, OnSky, SEMI_BOLD))
        return SunMarker(layout.x(data.hour(at)), rising, label, SUN_ICON.dp + label.width + 17.dp)
    }

    /** [x] is its middle, on the whole timeline. */
    private fun SkyCanvas.draw(marker: SunMarker, x: Float, view: View) {
        val label = marker.label
        val rising = marker.rising
        val width = marker.width
        val icon = SUN_ICON.dp
        val height = 19.dp
        val topLeft = Offset(x - view.scroll - width / 2, view.ground - 23.dp)
        fill(Shape.Box(Rect(topLeft, Size(width, height)), corner = height / 2), rgb(0x10132A).alpha(0.55f))
        // A half sun on a line, with an arrow for up or down.
        val base = Offset(topLeft.x + 6.dp + icon / 2, topLeft.y + height * 0.72f)
        val radius = icon * 0.30f
        fill(Shape.HalfOval(Rect(base, radius), startAngle = 180f), theme.sun)
        val line = 1.3.dp
        line(theme.sun, base - Offset(icon / 2, 0f), base + Offset(icon / 2, 0f), line, round = true)
        val tip = base.y - icon * if (rising) 0.80f else 0.46f
        val wing = base.y - icon * 0.63f
        for (side in listOf(-1, 1)) {
            line(theme.sun, Offset(base.x, tip), Offset(base.x + side * icon * 0.2f, wing), line, round = true)
        }
        text(label, at = Offset(topLeft.x + icon + 10.dp, topLeft.y + (height - label.height) / 2))
    }

    private fun SkyCanvas.nowLine(view: View) {
        val x = view.x(data.hour(data.now))
        val y = trackY(view)
        line(
            Paint.Down(theme.sun.alpha(0f), theme.sun, view.top, view.top + (y - view.top) * 0.6f),
            Offset(x, view.top), Offset(x, y), 2.dp,
        )
    }

    private fun SkyCanvas.nowDot(view: View) {
        val x = view.x(data.hour(data.now))
        val y = trackY(view)
        circle(OnSky, 5.5.dp, Offset(x, y))
        circle(theme.sun, 4.dp, Offset(x, y))
    }

    // Events

    private fun SkyCanvas.trackY(view: View) = view.ground + 3.dp

    private fun SkyCanvas.events(view: View) {
        // The thick bars of long events lie below the others.
        val shown = items.filter { !it.ending && it.end >= view.firstHour && it.start <= view.lastHour }.sortedByDescending { it.end - it.start }
        val track = trackY(view)
        shown.forEach { item ->
            val color = barColor(item)
            val from = view.x(item.start)
            val to = maxOf(view.x(item.end), from + 5.dp)
            val height = barHeight(item)
            fill(Shape.Box(Rect(Offset(from, track - height / 2), Size(to - from, height)), corner = height / 2), color)
        }
        val cards = items.mapNotNull { item -> cardRect(item, view.scroll, view.size, view.top)?.let { item to it } }
        cards.filter { !it.first.allDay && it.first.start >= 0 }.forEach { (item, rect) ->
            // A card that had to move aside tells its time in words only; long lines would cross other cards' lines.
            val x = view.x(item.start) + 1.dp
            if (rect.left < x) {
                line(CardColor.alpha(cardAlpha(rect, view.top)), Offset(x, rect.bottom - 12.dp), Offset(x, track), 2.dp)
            }
        }
        shown.filter { isLong(it) }.forEach { item ->
            val end = Offset(view.x(item.end), track)
            circle(CardColor, 5.5.dp, end)
            circle(theme.color(item.entry), 3.5.dp, end)
        }
        cards.forEach { (item, rect) -> card(item, rect, cardAlpha(rect, view.top)) }
    }

    private fun isLong(item: TimelineItem) = item.end - item.start > 24

    private fun SkyCanvas.barHeight(item: TimelineItem) = if (isLong(item)) 8.dp else 5.dp

    private fun barColor(item: TimelineItem) = mix(theme.color(item.entry), Rgba.White, 0.35f)

    /** Cards fade out where a shrinking timeline has no room for them. */
    private fun cardAlpha(card: Rect, top: Float): Float = (1 - (top - card.top) / (20.dp)).coerceIn(0f, 1f)

    private fun cardRect(item: TimelineItem, scroll: Float, size: Size, contentTop: Float): Rect? {
        val lane = item.lane ?: return null
        val width = labels(item.card).width
        val bottom = size.height - style.landHeight.dp - style.cardGap.dp - lane * LANE_HEIGHT.dp
        val top = bottom - CARD_HEIGHT.dp
        val left = item.left - scroll
        return Rect(left, top, left + width, bottom).takeIf { cardAlpha(it, contentTop) > 0f && it.right > 0 && left < size.width }
    }

    private fun SkyCanvas.card(item: TimelineItem, rect: Rect, alpha: Float) {
        val corner = 13.dp
        fill(Shape.Box(rect.copy(top = rect.top + 2.dp, bottom = rect.bottom + 2.dp), corner), Rgba.Black.alpha(0.16f * alpha))
        fill(Shape.Box(rect, corner), CardColor.alpha(alpha))
        val labels = labels(item.card)
        val color = theme.color(item.entry)
        val block = Shape.Box(rect.copy(right = rect.left + labels.leftWidth), corner, roundRight = false)
        fill(block, (if (item.ending) mix(color, CardColor, ENDING_TINT) else color).alpha(alpha))
        val unitHeight = labels.unit?.height ?: 0f
        // The lines of the number and its unit overlap a little, to sit close together.
        val tuck = if (labels.unit == null) 0f else 3.dp
        var y = rect.top + (rect.height - labels.left.height - unitHeight + tuck) / 2
        text(labels.left, at = Offset(rect.left + (labels.leftWidth - labels.left.width) / 2, y), alpha = alpha)
        labels.unit?.let {
            y += labels.left.height - tuck
            text(it, at = Offset(rect.left + (labels.leftWidth - it.width) / 2, y), alpha = alpha)
        }
        val x = rect.left + labels.leftWidth + 9.dp
        val icon = CARD_ICON.dp
        y = rect.top + (rect.height - labels.title.height - labels.detail.height) / 2
        icon(item.entry.category, Rect(Offset(x, y + (labels.title.height - icon) / 2), Size(icon, icon)), color.alpha(alpha))
        text(labels.title, at = Offset(x + icon + 4.dp, y), alpha = alpha)
        text(labels.detail, at = Offset(x, y + labels.title.height), alpha = alpha)
    }

    private fun measureCard(card: TimelineCard): CardLabels {
        val entry = card.entry
        val onColor = if (card.ending) theme.color(entry) else Rgba.White
        val parts = text.timeLeft(if (card.ending) entry.atItsEnd() else entry, data.now, data.zone, style.live)
        val left = measure(parts.value, label(if (parts.unit == null) 14 else 19, onColor, EXTRA_BOLD))
        val unit = parts.unit?.let { measure(it, label(11, onColor, BOLD)) }
        val leftWidth = maxOf(COUNTDOWN_MIN_WIDTH.dp, maxOf(left.width, unit?.width ?: 0f) + 14.dp)
        val around = leftWidth + 19.dp
        val icon = CARD_ICON.dp + 4.dp
        fun line(value: String, style: TextStyle, taken: Float) = measure(value, style, CARD_MAX_WIDTH.dp - around - taken)
        val title = line(text.title(entry), label(14, CardText, BOLD), icon)
        val detail = line(detail(card), label(11, CardMuted, MEDIUM), 0f)
        return CardLabels(left, unit, leftWidth, title, detail, around + maxOf(title.width + icon, detail.width))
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

    private class TextStyle(val size: Int, val color: Rgba, val weight: Int)

    private fun label(size: Int, color: Rgba, weight: Int = MEDIUM) = TextStyle(size, color, weight)

    private fun measure(value: String, style: TextStyle, maxWidth: Float? = null) =
        ruler.measure(value, style.size, style.weight, style.color, maxWidth)

    private val Int.dp: Float get() = this * density
    private val Float.dp: Float get() = this * density
    private val Double.dp: Float get() = toFloat() * density
}

/** How far a cloud reaches above and below its centre, as a share of its width. */
private const val CLOUD_TOP = 0.34f
private const val CLOUD_BOTTOM = 0.22f

/** A flat-bottomed cloud around [center]. */
private fun cloudShape(center: Offset, width: Float): Shape {
    fun at(x: Float, y: Float) = center + Offset(x * width, y * width)
    val base = Shape.Box(Rect(at(-0.5f, -0.06f), Size(width, width * 0.28f)), corner = width * 0.14f)
    val left = Shape.Oval(Rect(at(-0.17f, -0.05f), width * 0.19f))
    val right = Shape.Oval(Rect(at(0.13f, -0.09f), width * 0.25f))
    return Shape.Union(Shape.Union(base, left), right)
}
