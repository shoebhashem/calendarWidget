package com.calendarwidget.android.timeline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import com.calendarwidget.android.R
import com.calendarwidget.android.ui.LocalSkyTheme
import com.calendarwidget.android.ui.rememberEntryText
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.timeline.Offset
import com.calendarwidget.shared.timeline.Size
import com.calendarwidget.shared.timeline.TimelineData
import com.calendarwidget.shared.timeline.TimelinePainter
import com.calendarwidget.shared.timeline.TimelineStyle
import kotlin.math.abs
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** Where the current time stands when the timeline is at rest, as a share of its width. */
private const val REST = 0.2f

/** The hours stand close together, so larger text would overlap. The list below follows the phone's text size fully. */
const val MAX_FONT_SCALE = 1.15f

/** Holds how far the timeline is scrolled, and moves it. */
@Stable
class TimelineState {
    /** Pixels between midnight today and the left edge. Null until the timeline is first laid out. */
    private var scrolled by mutableStateOf<Float?>(null)
    private var width by mutableIntStateOf(0)
    private var total by mutableFloatStateOf(0f)
    private var now by mutableFloatStateOf(0f)
    private var firstDay: LocalDate? = null
    internal lateinit var painter: TimelinePainter

    val scroll: Float get() = scrolled ?: (now - width * REST)

    /** True once the current time is out of view. */
    val away: Boolean by derivedStateOf { abs(scroll - (now - width * REST)) > width * 0.75f }

    val scrollable = ScrollableState { delta ->
        val before = scroll
        // Dragging left moves forward in time.
        scrolled = (before - delta).coerceIn(now - width * REST, maxOf(now, total - width))
        before - scroll
    }

    internal fun update(painter: TimelinePainter, width: Int) {
        // Positions count from today's midnight, so they shift when the day changes.
        val before = firstDay
        if (before != null && before != painter.data.today) scrolled = scrolled?.let { it - painter.startOf(painter.data.today) + painter.startOf(before) }
        firstDay = painter.data.today
        this.painter = painter
        this.width = width
        total = painter.totalWidth
        now = painter.position(painter.data.now)
    }

    suspend fun showNow() {
        scrollTo(now - width * REST)
        scrolled = null
    }

    suspend fun show(entry: CalendarEntry) = scrollTo(painter.position(entry) - width * 0.3f)

    internal suspend fun moveDays(days: Int) {
        val day = painter.dayAt(scroll + width * REST).plus(days, DateTimeUnit.DAY)
        scrollTo(painter.startOf(day) + painter.startOf(painter.data.today.plus(1, DateTimeUnit.DAY)) / 4)
    }

    private suspend fun scrollTo(target: Float) {
        scrollable.animateScrollBy(scroll - target)
    }
}

/** The scrolling sky. Nothing but the sky is drawn above [contentTop], so text fits there. */
@Composable
fun Timeline(
    data: TimelineData,
    state: TimelineState,
    contentTop: Dp,
    onSelect: (CalendarEntry) -> Unit,
    modifier: Modifier = Modifier,
    style: TimelineStyle = TimelineStyle.App,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.let { Density(it.density, minOf(it.fontScale, MAX_FONT_SCALE)) }
    val theme = LocalSkyTheme.current
    val text = rememberEntryText()
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val icons = remember(context) { EntryIcons(context) }
    val painter = remember(data, theme, density, text, style) {
        TimelinePainter(data, theme, style, density.density, ComposeRuler(measurer, density), text)
    }
    var width by remember { mutableIntStateOf(0) }
    state.update(painter, width)
    val select by rememberUpdatedState(onSelect)
    val top = with(density) { contentTop.toPx() }
    val scope = rememberCoroutineScope()
    val description = stringResource(R.string.timeline_description)
    val forward = stringResource(R.string.timeline_forward)
    val back = stringResource(R.string.timeline_back)
    Canvas(
        modifier
            .onSizeChanged { width = it.width }
            .semantics {
                contentDescription = description
                customActions = listOf(
                    CustomAccessibilityAction(forward) { scope.launch { state.moveDays(1) }; true },
                    CustomAccessibilityAction(back) { scope.launch { state.moveDays(-1) }; true },
                )
            }
            .scrollable(state.scrollable, Orientation.Horizontal)
            .pointerInput(top) {
                detectTapGestures { tap ->
                    state.painter.entryAt(Offset(tap.x, tap.y), state.scroll, Size(size.width.toFloat(), size.height.toFloat()), top)
                        ?.let(select)
                }
            },
    ) {
        with(painter) { AndroidSkyCanvas(this@Canvas, icons, Size(size.width, size.height)).paint(state.scroll, top) }
    }
}
