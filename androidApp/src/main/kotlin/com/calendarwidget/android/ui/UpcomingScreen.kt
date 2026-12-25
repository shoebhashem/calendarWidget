package com.calendarwidget.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calendarwidget.android.EntryText
import com.calendarwidget.android.R
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.model.EntryKind
import kotlinx.datetime.LocalDate

interface UpcomingActions {
    fun setFilter(filter: EntryFilter)
    fun select(id: String?)
    fun allowCalendar()
    fun addEvent()
    fun addBirthday()
    fun editBirthday(id: String)
    fun deleteBirthday(id: String)
    fun openInCalendar(entry: CalendarEntry)
}

@Composable
fun UpcomingScreen(state: UpcomingState, actions: UpcomingActions, bottomBar: @Composable () -> Unit) {
    val text = rememberEntryText()
    Scaffold(bottomBar = bottomBar, floatingActionButton = { AddButton(actions) }) { padding ->
        val shown = state.shown
        // The next date gets the big card, so the list starts with the one after it.
        val months = shown.drop(1).groupBy { maxOf(it.date, state.today).let { d -> LocalDate(d.year, d.month, 1) } }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
        ) {
            item { FilterRow(state.filter, actions::setFilter) }
            if (!state.calendarAccess) item { PermissionCard(actions::allowCalendar) }
            if (state.entries != null && shown.isEmpty()) {
                item { EmptyState(filtered = state.filter != EntryFilter.ALL) }
            }
            shown.firstOrNull()?.let { next ->
                item(key = "next") { NextCard(next, state.today, text) { actions.select(next.id) } }
            }
            months.forEach { (month, entries) ->
                item(key = "month-$month") {
                    Text(
                        text = text.monthYear(month),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp)
                            .semantics { heading() },
                    )
                }
                items(entries, key = { it.id }) { entry ->
                    EntryRow(entry, state.today, text) { actions.select(entry.id) }
                }
            }
        }
    }
    state.selected?.let { EntrySheet(it, state.today, text, actions) }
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
            )
        }
    }
}

@Composable
private fun NextCard(entry: CalendarEntry, today: LocalDate, text: EntryText, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = CalendarRed,
        contentColor = Color.White,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text(text.daysLeft(entry, today), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.date.day.toString(),
                    fontSize = 72.sp,
                    lineHeight = 80.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-2).sp,
                )
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(text.weekday(entry.date), style = MaterialTheme.typography.titleLarge)
                    Text(text.month(entry.date), style = MaterialTheme.typography.titleLarge)
                }
            }
            TitleWithCake(entry, text, large = true)
            Text(text.details(entry), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun TitleWithCake(entry: CalendarEntry, text: EntryText, large: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (entry.kind == EntryKind.BIRTHDAY) {
            Icon(
                painterResource(R.drawable.ic_cake),
                stringResource(R.string.birthday),
                Modifier.size(if (large) 26.dp else 18.dp),
                tint = if (large) Color.White else MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(if (large) 8.dp else 6.dp))
        }
        Text(
            text = text.title(entry),
            style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
            fontWeight = if (large) FontWeight.Bold else FontWeight.Medium,
            maxLines = if (large) 3 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EntryRow(entry: CalendarEntry, today: LocalDate, text: EntryText, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(entry.date.day.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                text = text.weekday(entry.date),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            TitleWithCake(entry, text, large = false)
            Text(
                text = text.details(entry),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = text.daysLeft(entry, today),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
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
private fun EntrySheet(entry: CalendarEntry, today: LocalDate, text: EntryText, actions: UpcomingActions) {
    var confirmDelete by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = { actions.select(null) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text(
                text = text.daysLeft(entry, today),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(text.title(entry), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text(text.fullDay(entry.date), style = MaterialTheme.typography.bodyLarge)
            text.whenText(entry)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            entry.location?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            text.source(entry).takeIf { it.isNotBlank() }?.let { BodyText(it, Modifier.padding(top = 8.dp)) }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
