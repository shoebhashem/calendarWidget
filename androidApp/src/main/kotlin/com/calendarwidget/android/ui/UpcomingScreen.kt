package com.calendarwidget.android.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.calendarwidget.android.EntryText
import com.calendarwidget.android.R
import com.calendarwidget.android.entryIcon
import com.calendarwidget.android.timeline.Timeline
import com.calendarwidget.android.timeline.TimelineData
import com.calendarwidget.android.timeline.TimelineState
import com.calendarwidget.shared.calendar.nextUp
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

interface UpcomingActions {
    fun setFilter(filter: EntryFilter)
    fun select(id: String?)
    fun allowCalendar()
    fun usePhoneLocation()
    fun addEvent()
    fun addBirthday()
    fun editBirthday(id: String)
    fun deleteBirthday(id: String)
    fun openInCalendar(entry: CalendarEntry)
}

/** The timeline shrinks to the smaller height while the list below it is scrolled up. */
private val SKY_HEIGHT = 468.dp
private val SKY_MIN_HEIGHT = 328.dp

/** Height of the countdown on top of the sky. */
private val HEADER_HEIGHT = 150.dp

@Composable
fun UpcomingScreen(
    state: UpcomingState,
    actions: UpcomingActions,
    timeline: TimelineState = remember { TimelineState() },
    bottomBar: @Composable () -> Unit,
) {
    val text = rememberEntryText()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val range = with(density) { (SKY_HEIGHT - SKY_MIN_HEIGHT).toPx() }
    var shrunk by rememberSaveable { mutableFloatStateOf(0f) }
    val shrinkFirst = remember(range) {
        object : NestedScrollConnection {
            private fun shrink(by: Float): Offset {
                val before = shrunk
                shrunk = (before + by).coerceIn(0f, range)
                return Offset(0f, before - shrunk)
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                if (available.y < 0) shrink(-available.y) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                if (available.y > 0) shrink(-available.y) else Offset.Zero
        }
    }
    LightStatusBarIcons()

    Scaffold(
        bottomBar = bottomBar,
        floatingActionButton = { AddButton(actions) },
        contentWindowInsets = WindowInsets.navigationBars,
    ) { padding ->
        val shown = state.shown
        val next = shown.nextUp(state.now, state.zone)
        val months = shown.filter { it != next }
            .groupBy { maxOf(it.date, state.today).let { d -> LocalDate(d.year, d.month, 1) } }
        val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val height = SKY_HEIGHT + statusBar - with(density) { shrunk.toDp() }
        Column(Modifier.fillMaxSize().padding(padding).nestedScroll(shrinkFirst)) {
            Box(Modifier.fillMaxWidth().height(height)) {
                val data = remember(state.now, state.zone, shown, state.local.place, state.local.forecast) {
                    TimelineData(state.now, state.zone, shown, state.local.place, state.local.forecast)
                }
                Timeline(
                    data, timeline, contentTop = statusBar + HEADER_HEIGHT,
                    onSelect = { actions.select(it.id) }, modifier = Modifier.fillMaxSize(),
                )
                Column(Modifier.padding(top = statusBar).fillMaxWidth()) {
                    if (next != null) {
                        NextUp(next, state, text) { scope.launch { timeline.show(next) } }
                    } else if (state.entries != null) {
                        NothingNext()
                    }
                }
                SkyButtons(
                    needsPlace = state.loaded && state.local.place == null,
                    away = timeline.away,
                    onPlace = actions::usePhoneLocation,
                    onNow = { scope.launch { timeline.showNow() } },
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = statusBar + HEADER_HEIGHT - 4.dp, end = 12.dp),
                )
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp)) {
                item { FilterRow(state.filter, actions::setFilter) }
                if (!state.calendarAccess) item { PermissionCard(actions::allowCalendar) }
                if (state.entries != null && shown.isEmpty()) {
                    item { EmptyState(filtered = state.filter != EntryFilter.ALL) }
                }
                months.forEach { (month, entries) ->
                    item(key = "month-$month") {
                        Text(
                            text = text.monthYear(month),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp)
                                .semantics { heading() },
                        )
                    }
                    items(entries, key = { it.id }) { entry ->
                        EntryRow(entry, state, text) { actions.select(entry.id) }
                    }
                }
            }
        }
    }
    state.selected?.let { entry ->
        EntrySheet(entry, state, text, actions) {
            actions.select(null)
            shrunk = 0f
            scope.launch { timeline.show(entry) }
        }
    }
}

/** The sky is dark behind the status bar in every theme, also in light mode. */
@Composable
private fun LightStatusBarIcons() {
    val window = LocalActivity.current?.window ?: return
    val dark = isSystemInDarkTheme()
    DisposableEffect(window, dark) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = !dark }
    }
}

@Composable
private fun NextUp(entry: CalendarEntry, state: UpcomingState, text: EntryText, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.show_on_timeline), onClick = onClick)
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Text(
            text = text.countdown(entry, state.now, state.zone),
            color = Color.White,
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-1.2).sp,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 46.sp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(entryIcon(entry)), null, Modifier.size(24.dp), tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(
                text = text.title(entry),
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = listOf(text.shortDay(entry.date), text.details(entry)).filter { it.isNotBlank() }.joinToString(" · "),
            color = Color.White.copy(alpha = 0.9f),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NothingNext() {
    Text(
        text = stringResource(R.string.empty_title),
        color = Color.White,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
    )
}

@Composable
private fun SkyButtons(needsPlace: Boolean, away: Boolean, onPlace: () -> Unit, onNow: () -> Unit, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimatedVisibility(away, enter = fadeIn(), exit = fadeOut()) {
            SkyButton(R.drawable.ic_prev, stringResource(R.string.now), onNow)
        }
        if (needsPlace && !away) SkyButton(R.drawable.ic_place, stringResource(R.string.add_weather), onPlace)
    }
}

@Composable
private fun SkyButton(icon: Int, label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = Color.White, contentColor = Color(0xFF17181F)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FilterRow(selected: EntryFilter, onSelect: (EntryFilter) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EntryFilter.entries.forEach { filter ->
            FilterChip(
                selected = filter == selected,
                onClick = { onSelect(filter) },
                label = { Text(stringResource(filterLabel(filter))) },
                shape = CircleShape,
            )
        }
    }
}

@Composable
private fun EntryRow(entry: CalendarEntry, state: UpcomingState, text: EntryText, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(38.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(entry.date.day.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                text = text.weekday(entry.date),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        EntryTile(entry)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = text.title(entry),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = text.details(entry),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = text.countdown(entry, state.now, state.zone),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** The coloured icon that says what a date is about, and by its colour where it comes from. */
@Composable
private fun EntryTile(entry: CalendarEntry) {
    Box(
        Modifier.size(42.dp).background(LocalSkyTheme.current.color(entry), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(entryIcon(entry)), null, Modifier.size(24.dp), tint = Color.White)
    }
}

@Composable
private fun PermissionCard(onAllow: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(24.dp)) {
            Text(stringResource(R.string.permission_title), style = MaterialTheme.typography.titleLarge)
            BodyText(stringResource(R.string.permission_body), Modifier.padding(top = 8.dp, bottom = 16.dp))
            Button(onClick = onAllow) { Text(stringResource(R.string.permission_allow)) }
        }
    }
}

@Composable
private fun EmptyState(filtered: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 32.dp)) {
        if (filtered) {
            BodyText(stringResource(R.string.empty_filter))
        } else {
            Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleLarge)
            BodyText(stringResource(R.string.empty_body), Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun AddButton(actions: UpcomingActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        FloatingActionButton(
            onClick = { open = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add)) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.add_event)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_event), null) },
                onClick = { open = false; actions.addEvent() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.add_birthday)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_cake), null) },
                onClick = { open = false; actions.addBirthday() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntrySheet(
    entry: CalendarEntry,
    state: UpcomingState,
    text: EntryText,
    actions: UpcomingActions,
    onShowOnTimeline: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = { actions.select(null) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            EntryTile(entry)
            Text(
                text = text.countdown(entry, state.now, state.zone),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(text.title(entry), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text(text.fullDay(entry.date), style = MaterialTheme.typography.bodyLarge)
            text.whenText(entry)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            entry.location?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            text.source(entry).takeIf { it.isNotBlank() }?.let { BodyText(it, Modifier.padding(top = 8.dp)) }
            FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onShowOnTimeline) { Text(stringResource(R.string.show_on_timeline)) }
                if (entry.phoneEventId != null) {
                    Button(onClick = { actions.openInCalendar(entry) }) {
                        Text(stringResource(R.string.open_in_calendar))
                    }
                }
                entry.birthdayId?.let { id ->
                    Button(onClick = { actions.editBirthday(id) }) { Text(stringResource(R.string.edit)) }
                    TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.delete)) }
                }
            }
        }
    }
    val birthdayId = entry.birthdayId
    if (confirmDelete && birthdayId != null) {
        ConfirmDialog(
            title = stringResource(R.string.delete_birthday_question, entry.title),
            confirm = stringResource(R.string.delete),
            onConfirm = {
                actions.select(null)
                actions.deleteBirthday(birthdayId)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}
