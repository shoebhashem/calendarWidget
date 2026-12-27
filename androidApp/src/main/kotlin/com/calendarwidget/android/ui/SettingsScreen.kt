package com.calendarwidget.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.calendarwidget.android.R
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.timeline.SkyTheme
import java.net.URLEncoder

interface SettingsActions {
    fun addWidget()
    fun setCalendarEnabled(key: String, enabled: Boolean)
    fun allowCalendar()
    fun setTheme(theme: SkyTheme)
    fun usePhoneLocation()
    fun setPlace(place: Place)
    suspend fun searchPlaces(name: String): List<Place>
    fun openLink(url: String)
    fun setDisplayName(name: String)
    fun signOut()
    fun deleteAccount()
}

@Composable
fun SettingsScreen(
    upcoming: UpcomingState,
    people: PeopleState,
    canAddWidget: Boolean,
    actions: SettingsActions,
    bottomBar: @Composable () -> Unit,
) {
    Scaffold(bottomBar = bottomBar) { padding ->
        ScrollingColumn(padding) {
            AppLogo(Modifier.padding(top = 24.dp))
            SectionTitle(stringResource(R.string.settings_theme))
            ThemePicker(upcoming.theme, actions::setTheme)
            PlaceSection(upcoming, actions)

            SectionTitle(stringResource(R.string.settings_widget))
            BodyText(stringResource(R.string.settings_widget_body))
            if (canAddWidget) {
                Button(onClick = actions::addWidget, Modifier.padding(top = 12.dp)) {
                    Text(stringResource(R.string.settings_add_widget))
                }
            } else {
                BodyText(stringResource(R.string.settings_widget_manual), Modifier.padding(top = 8.dp))
            }

            SectionTitle(stringResource(R.string.settings_calendars))
            if (upcoming.calendarAccess) {
                BodyText(stringResource(R.string.settings_calendars_body))
                upcoming.calendars.forEach { calendar ->
                    CalendarRow(
                        name = calendar.name,
                        account = calendar.accountName,
                        color = Color(calendar.color).copy(alpha = 1f),
                        enabled = upcoming.local.isEnabled(calendar),
                    ) { actions.setCalendarEnabled(calendar.key, it) }
                }
            } else {
                BodyText(stringResource(R.string.permission_body))
                Button(onClick = actions::allowCalendar, Modifier.padding(top = 12.dp)) {
                    Text(stringResource(R.string.permission_allow))
                }
            }

            ExternalCalendar(actions::openLink)
            AccountSection(people, actions)
            PrivacyPolicyLink(actions::openLink)
        }
    }
}

@Composable
private fun CalendarRow(
    name: String,
    account: String,
    color: Color,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).background(color, CircleShape))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (account != name) BodyText(account)
        }
        Switch(enabled, onCheckedChange = null)
    }
}

@Composable
private fun ExternalCalendar(onOpen: (String) -> Unit) {
    var link by rememberSaveable { mutableStateOf("") }
    val target = googleCalendarLink(link)
    SectionTitle(stringResource(R.string.settings_external))
    BodyText(stringResource(R.string.settings_external_body))
    OutlinedTextField(
        value = link,
        onValueChange = { link = it },
        label = { Text(stringResource(R.string.field_link)) },
        isError = link.isNotBlank() && target == null,
        supportingText = if (link.isNotBlank() && target == null) {
            { Text(stringResource(R.string.error_link)) }
        } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    Button(enabled = target != null, onClick = { target?.let(onOpen) }, modifier = Modifier.padding(vertical = 12.dp)) {
        Text(stringResource(R.string.open_google_calendar))
    }
    BodyText(stringResource(R.string.external_hint))
}

/** Google Calendar's "add this calendar" page for an iCal link, or null when it isn't a link. */
internal fun googleCalendarLink(input: String): String? {
    val link = input.trim()
    val address = listOf("webcal://", "https://", "http://")
        .firstOrNull { link.startsWith(it, ignoreCase = true) }
        ?.let { link.drop(it.length) }
        ?.takeIf { it.isNotEmpty() && ' ' !in it }
        ?: return null
    return "https://calendar.google.com/calendar/r?cid=" + URLEncoder.encode("webcal://$address", "UTF-8")
}

@Composable
private fun AccountSection(people: PeopleState, actions: SettingsActions) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    SectionTitle(stringResource(R.string.settings_account))
    val account = people.account
    if (account == null) {
        BodyText(stringResource(R.string.settings_signed_out))
        BodyText(stringResource(R.string.sign_in_optional))
        return
    }
    if (people.failed) {
        Text(stringResource(R.string.error_network), color = MaterialTheme.colorScheme.error)
    }
    BodyText(account.email)
    var name by rememberSaveable(account.displayName) { mutableStateOf(account.displayName) }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(80) },
            label = { Text(stringResource(R.string.field_display_name)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            enabled = name.isNotBlank() && name.trim() != account.displayName && !people.loading,
            onClick = { actions.setDisplayName(name) },
        ) { Text(stringResource(R.string.save)) }
    }
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = actions::signOut) { Text(stringResource(R.string.sign_out)) }
        TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.delete_account)) }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.delete_account_question),
            body = stringResource(R.string.delete_account_body),
            confirm = stringResource(R.string.delete_account),
            onConfirm = actions::deleteAccount,
            onDismiss = { confirmDelete = false },
        )
    }
}
