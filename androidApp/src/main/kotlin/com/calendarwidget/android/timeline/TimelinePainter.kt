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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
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
) {
    /** Only as many rows of cards as fit; the day's name then says how many more events there are. */
    fun fitting(height: Dp, contentTop: Dp): TimelineStyle {
        val room = height - contentTop - landHeight - cardGap + (LANE_HEIGHT - CARD_HEIGHT)
        return copy(lanes = (room / LANE_HEIGHT).toInt().coerceIn(0, lanes))
    }

    companion object {
        val App = TimelineStyle(hourWidth = 16.dp, landHeight = 104.dp)
        val Widget = TimelineStyle(hourWidth = 14.dp, landHeight = 80.dp, lanes = 2, cardGap = 25.dp)
        val LowWidget = TimelineStyle(hourWidth = 14.dp, landHeight = 46.dp, compact = true, lanes = 1, cardGap = 10.dp)
    }
}

private val CARD_HEIGHT = 44.dp
/** A card and the space above it. */
private val LANE_HEIGHT = 50.dp
private val CARD_MAX_WIDTH = 200.dp

private val CardColor = Color(0xFFFDFDFF)
private val CardText = Color(0xFF17181F)
private val CardMuted = Color(0xFF5A5C68)
private val OnSky = Color.White
private val Rain = Color(0xFF8EC9FF)

private val SUN_RADIUS = 15.dp

/** Hours of dawn and dusk that are blended on either side. */
private const val DAWN_SPREAD = 2.4f

/** How far a cloud reaches above its centre, as a share of its width. */
private const val CLOUD_RISE = 0.35f

/** Highest sun shown at full height; the root in [sunHeight] keeps low winter suns visible. */
private const val HIGH_SUN = 62.0

/**
 * Draws the timeline: sky, sun, moon, weather, events and hours. The app and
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

    private class CardLabels(val title: TextLayoutResult, val detail: TextLayoutResult, val width: Float)

    private val labels: Map<String, CardLabels> = data.entries.associate { it.id to measureCard(it) }
    val items: List<TimelineItem> =
        placeItems(data, style.lanes) { ((labels.getValue(it.id).width + 6 * density.density) / hourPx) }

    /** Width of the whole timeline, starting at midnight today. */
    val totalWidth: Float = TIMELINE_DAYS * 24 * hourPx

    fun position(at: Instant): Float = data.hour(at) * hourPx

    fun position(entry: CalendarEntry): Float = data.span(entry).start * hourPx

    fun dayAt(position: Float): LocalDate = data.day(position / hourPx)

    fun startOf(day: LocalDate): Float = data.startOf(day) * hourPx

    /** The entry whose card is under a tap. */
    fun entryAt(tap: Offset, scroll: Float, size: Size, contentTop: Float): CalendarEntry? =
        items.firstOrNull { cardRect(it, scroll, size, contentTop)?.contains(tap) == true }?.entry

    /**
     * [scroll] is how many pixels the left edge lies after midnight today.
     * Sun and cards stay below [contentTop], which is left for text on top.
     */
    fun DrawScope.paint(scroll: Float, contentTop: Float) {
        val view = View(scroll, contentTop, size.height - style.landHeight.toPx(), size)
        sky(view)
        stars(view)
        // A low widget has no sky left below its text.
        val roomy = view.ground - view.top > 40.dp.toPx()
        if (roomy) sunAndMoon(view)
        hills(view, base = view.ground - 14.dp.toPx(), swing = 11.dp.toPx(), wave = 210.dp.toPx(), speed = 0.45f, land = false)
        if (roomy) clouds(view)
        hills(view, base = view.ground, swing = 4.dp.toPx(), wave = 260.dp.toPx(), speed = 1f, land = true)
        days(view)
        events(view)
        nowLine(view)
        sunMarkers(view)
        nowDot(view)
    }

    private inner class View(val scroll: Float, val top: Float, val ground: Float, val size: Size) {
        val firstHour = scroll / hourPx
        val lastHour = (scroll + size.width) / hourPx
        fun x(hour: Float) = hour * hourPx - scroll
        fun hour(x: Float) = (x + scroll) / hourPx
        fun sunY(altitude: Double) = ground - (ground - top - SUN_RADIUS.value * density.density * 1.2f) * sunHeight(altitude)
    }

    // Sky

    private fun DrawScope.sky(view: View) {
        val steps = (size.width / 20.dp.toPx()).toInt().coerceAtLeast(8)
        val tops = IntArray(steps + 1)
        val horizons = IntArray(steps + 1)
        val hourStep = (view.lastHour - view.firstHour) / steps
        for (i in 0..steps) {
            val hour = view.firstHour + i * hourStep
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
        var sum = theme.at(data.altitude(hour - DAWN_SPREAD))
        for (i in 1..6) {
            val next = theme.at(data.altitude(hour + DAWN_SPREAD * (i / 3f - 1)))
            sum = sum.mix(next, 1f / (i + 1))
        }
        return sum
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

    private fun DrawScope.sunAndMoon(view: View) {
        val arc = Path()
        var drawing = false
        var x = 0f
        while (x <= size.width) {
            val altitude = data.altitude(view.hour(x))
            if (altitude > 0) {
                if (drawing) arc.lineTo(x, view.sunY(altitude)) else arc.moveTo(x, view.sunY(altitude))
                drawing = true
            } else {
                drawing = false
            }
            x += 4.dp.toPx()
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 6.dp.toPx()))
        drawPath(arc, OnSky.copy(alpha = 0.55f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash))

        forEachDay(view, margin = 4f) { _, start, end ->
            val noon = highest(start, end)
            val altitude = data.altitude(noon)
            if (altitude > 0) sun(Offset(view.x(noon), view.sunY(altitude)), 1 - 0.55f * cloudiness(noon))
            val midnight = noon + 12
            if (data.altitude(midnight) < -4) {
                val height = view.top + (view.ground - view.top) * 0.24f
                moon(Offset(view.x(midnight), height), data.instant(midnight), 1 - 0.6f * cloudiness(midnight), midnight)
            }
        }
    }

    private fun highest(start: Float, end: Float): Float {
        var best = start
        var hour = start
        while (hour < end) {
            if (data.altitude(hour) > data.altitude(best)) best = hour
            hour += 0.25f
        }
        return best
    }

    private fun DrawScope.sun(center: Offset, strength: Float) {
        val radius = SUN_RADIUS.toPx()
        val glow = radius * 4.2f
        drawCircle(
            Brush.radialGradient(
                0f to theme.sun.copy(alpha = 0.75f * strength),
                0.35f to theme.sun.copy(alpha = 0.28f * strength),
                1f to theme.sun.copy(alpha = 0f),
                center = center, radius = glow,
            ),
            glow, center,
        )
        drawCircle(
            Brush.verticalGradient(
                listOf(lerp(theme.sun, Color.White, 0.55f), theme.sun), center.y - radius, center.y + radius,
            ),
            radius, center,
        )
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
            val at = ((x + view.scroll * speed) / wave * 2 * PI)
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
            val left = view.x(start)
            val right = view.x(end)
            if (start > 0) {
                drawLine(
                    Brush.verticalGradient(listOf(OnSky.copy(alpha = 0f), OnSky.copy(alpha = 0.28f)), view.top, view.ground),
                    Offset(left, view.top), Offset(left, size.height), 1.dp.toPx(),
                )
            }
            val hidden = items.count { it.lane == null && it.start >= start && it.start < end }
            val more = if (hidden > 0) "  +$hidden" else ""
            val name = measure(text.shortDay(day) + more, dayStyle)
            val pad = 10.dp.toPx()
            val nameX = maxOf(left + pad, minOf(maxOf(left + pad, pad * 1.4f), right - name.size.width - pad))
            val nameY = if (style.compact) size.height - 18.dp.toPx() else size.height - 27.dp.toPx()
            // Fades in at the right edge instead of being cut off.
            val cut = (nameX + name.size.width + 4.dp.toPx() - size.width) / (name.size.width * 0.4f)
            if (cut < 1) drawText(name, topLeft = Offset(nameX, nameY), alpha = 1 - cut.coerceAtLeast(0f))

            var hour = start
            while (hour < end - 0.5f) {
                val time = data.instant(hour).toLocalDateTime(data.zone).time
                if (time.minute == 0 && time.hour % 3 == 0) {
                    val center = view.x(hour + if (style.compact) 1.5f else 0f)
                    if (center > -hourPx * 3 && center < size.width + hourPx * 3) {
                        val label = measure(text.hour(time), hourStyle)
                        val at = view.x(hour) - label.size.width / 2
                        when {
                            !style.compact -> drawText(label, topLeft = Offset(at, view.ground + 54.dp.toPx() * landScale))
                            at > nameX + name.size.width + 6.dp.toPx() || at + label.size.width < nameX - 6.dp.toPx() ->
                                drawText(label, topLeft = Offset(at, nameY))
                        }
                        weatherAt(view, hour)
                    }
                }
                hour += 1
            }
        }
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
        forEachDay(view, margin = 3f) { day, _, _ ->
            val sun = data.sun(day)
            sun?.sunrise?.let { sunMarker(view, it, rising = true) }
            sun?.sunset?.let { sunMarker(view, it, rising = false) }
        }
    }

    private fun DrawScope.sunMarker(view: View, at: Instant, rising: Boolean) {
        val label = measure(text.time(at.toLocalDateTime(data.zone).time), label(11.sp, OnSky, FontWeight.SemiBold))
        val icon = 13.dp.toPx()
        val width = icon + label.size.width + 17.dp.toPx()
        val height = 19.dp.toPx()
        val topLeft = Offset(view.x(data.hour(at)) - width / 2, view.ground - 23.dp.toPx())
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
        val margin = CARD_MAX_WIDTH.toPx() / hourPx
        val shown = items.filter { it.end >= view.firstHour - margin && it.start <= view.lastHour + 1 }
        val track = trackY(view)
        shown.forEach { item ->
            val color = lerp(theme.color(item.entry), Color.White, 0.35f)
            val from = view.x(item.start)
            val to = maxOf(view.x(item.end), from + 5.dp.toPx())
            drawRoundRect(color, Offset(from, track - 2.5.dp.toPx()), Size(to - from, 5.dp.toPx()), CornerRadius(3.dp.toPx()))
        }
        val cards = shown.mapNotNull { item -> cardRect(item, view.scroll, view.size, view.top)?.let { item to it } }
        cards.filter { !it.first.allDay }.forEach { (item, rect) ->
            val x = view.x(item.start) + 1.dp.toPx()
            drawLine(CardColor.copy(alpha = cardAlpha(rect, view.top)), Offset(x, rect.bottom - 12.dp.toPx()), Offset(x, track), 2.dp.toPx())
        }
        cards.forEach { (item, rect) -> card(item, rect, cardAlpha(rect, view.top)) }
    }

    /** Cards fade out where a shrinking timeline has no room for them. */
    private fun cardAlpha(card: Rect, top: Float): Float = (1 - (top - card.top) / (20 * density.density)).coerceIn(0f, 1f)

    private fun cardRect(item: TimelineItem, scroll: Float, size: Size, contentTop: Float): Rect? = with(density) {
        val lane = item.lane ?: return null
        val width = labels.getValue(item.entry.id).width
        val start = item.start * hourPx - scroll
        val bottom = size.height - style.landHeight.toPx() - style.cardGap.toPx() - lane * LANE_HEIGHT.toPx()
        val top = bottom - CARD_HEIGHT.toPx()
        val left = if (item.allDay) {
            val edge = 6.dp.toPx()
            maxOf(start + edge, minOf(maxOf(start + edge, 14.dp.toPx()), item.end * hourPx - scroll - width - edge))
        } else {
            start
        }
        Rect(left, top, left + width, bottom).takeIf { cardAlpha(it, contentTop) > 0f && it.right > 0 && left < size.width }
    }

    private fun DrawScope.card(item: TimelineItem, rect: Rect, alpha: Float) {
        val corner = CornerRadius(13.dp.toPx())
        drawRoundRect(Color.Black.copy(alpha = 0.16f * alpha), rect.topLeft + Offset(0f, 2.dp.toPx()), rect.size, corner)
        drawRoundRect(CardColor.copy(alpha = alpha), rect.topLeft, rect.size, corner)
        val pad = 5.dp.toPx()
        val tile = rect.height - 2 * pad
        val color = theme.color(item.entry)
        drawRoundRect(color.copy(alpha = alpha), rect.topLeft + Offset(pad, pad), Size(tile, tile), CornerRadius(9.dp.toPx()))
        icon(entryIcon(item.entry), Rect(rect.topLeft + Offset(pad, pad), Size(tile, tile)).deflate(tile * 0.21f), Color.White, alpha)
        val labels = labels.getValue(item.entry.id)
        val x = rect.left + tile + pad + 8.dp.toPx()
        val height = labels.title.size.height + labels.detail.size.height
        val y = rect.top + (rect.height - height) / 2
        drawText(labels.title, topLeft = Offset(x, y), alpha = alpha)
        drawText(labels.detail, topLeft = Offset(x, y + labels.title.size.height), alpha = alpha)
    }

    private fun measureCard(entry: CalendarEntry): CardLabels = with(density) {
        val around = CARD_HEIGHT.toPx() + 14.dp.toPx()
        val room = Constraints(maxWidth = (CARD_MAX_WIDTH.toPx() - around).toInt())
        fun line(value: String, style: TextStyle) =
            measurer.measure(value, style, TextOverflow.Ellipsis, maxLines = 1, constraints = room, density = this@TimelinePainter.density)
        val title = line(text.title(entry), label(13.sp, CardText, FontWeight.Bold))
        val detail = line(text.whenText(entry) ?: text.source(entry), label(11.sp, CardMuted, FontWeight.Medium))
        CardLabels(title, detail, around + maxOf(title.size.width, detail.size.width))
    }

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

private fun sunHeight(altitude: Double): Float = sqrt((altitude / HIGH_SUN).coerceIn(0.0, 1.0)).toFloat()

/** A flat-bottomed cloud around [center]. */
private fun cloudShape(center: Offset, width: Float): Path {
    fun at(x: Float, y: Float) = center + Offset(x * width, y * width)
    val base = Path().apply {
        val topLeft = at(-0.5f, -0.06f)
        addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(topLeft, Size(width, width * 0.28f)), CornerRadius(width * 0.14f)))
    }
    val left = Path().apply { addOval(Rect(at(-0.17f, -0.05f), width * 0.19f)) }
    val right = Path().apply { addOval(Rect(at(0.13f, -0.09f), width * 0.25f)) }
    return Path.combine(PathOperation.Union, Path.combine(PathOperation.Union, base, left), right)
}
