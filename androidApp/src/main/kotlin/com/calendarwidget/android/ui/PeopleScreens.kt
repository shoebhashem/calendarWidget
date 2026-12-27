package com.calendarwidget.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.calendarwidget.android.R
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.levelFor
import com.calendarwidget.shared.sharing.Connection
import com.calendarwidget.shared.sharing.ConnectionStatus
import com.calendarwidget.shared.sharing.ShareKind
import com.calendarwidget.shared.sharing.ShareLevel

interface PeopleActions {
    fun signInWithGoogle()
    fun signInWithApple()
    fun openLink(url: String)
    fun refresh()
    fun requestConnection(email: String)
    fun accept(connection: Connection)
    fun remove(connection: Connection)
    fun open(connection: Connection)
    fun setShareLevel(connection: Connection, kind: ShareKind, calendarKey: String?, level: ShareLevel)
}

@Composable
fun PeopleScreen(
    state: PeopleState,
    connections: List<Connection>,
    sentRequests: List<String>,
    actions: PeopleActions,
    bottomBar: @Composable () -> Unit,
) {
    Scaffold(bottomBar = bottomBar) { padding ->
        ScrollingColumn(padding) {
            Status(state, actions::refresh)
            if (state.account == null) {
                SignIn(actions)
                return@ScrollingColumn
            }
            val (pending, accepted) = connections.partition { it.status == ConnectionStatus.PENDING }
            if (pending.isNotEmpty()) {
                SectionTitle(stringResource(R.string.requests))
                pending.forEach { RequestRow(it, actions) }
            }
            SectionTitle(stringResource(R.string.connections))
            if (accepted.isEmpty()) BodyText(stringResource(R.string.no_connections))
            accepted.forEach { connection ->
                val sharesSomething = state.shares.any { it.viewerId == connection.userId }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { actions.open(connection) }
                        .padding(vertical = 12.dp),
                ) {
                    Text(connection.name, style = MaterialTheme.typography.titleMedium)
                    BodyText(
                        stringResource(if (sharesSomething) R.string.sharing_something else R.string.sharing_nothing),
                    )
                }
                HorizontalDivider()
            }
            ConnectForm(state.account.email, actions::requestConnection)
            if (sentRequests.isNotEmpty()) {
                SectionTitle(stringResource(R.string.sent_requests))
                sentRequests.forEach { Text(it, Modifier.padding(vertical = 4.dp)) }
                BodyText(stringResource(R.string.sent_request_body))
            }
        }
    }
}

@Composable
private fun Status(state: PeopleState, onRetry: () -> Unit) {
    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.failed) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.error_network), Modifier.weight(1f))
                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}

@Composable
private fun SignIn(actions: PeopleActions) {
    AppLogo(Modifier.padding(top = 24.dp))
    Text(
        text = stringResource(R.string.people_intro_title),
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.padding(top = 24.dp),
    )
    BodyText(stringResource(R.string.people_intro_body), Modifier.padding(top = 8.dp, bottom = 24.dp))
    Button(onClick = actions::signInWithGoogle, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.sign_in_google))
    }
    OutlinedButton(onClick = actions::signInWithApple, Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(stringResource(R.string.sign_in_apple))
    }
    BodyText(stringResource(R.string.sign_in_optional), Modifier.padding(top = 16.dp))
    PrivacyPolicyLink(actions::openLink)
}

@Composable
private fun RequestRow(connection: Connection, actions: PeopleActions) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text(connection.name, style = MaterialTheme.typography.titleMedium)
        connection.email?.takeIf { it != connection.name }?.let { BodyText(it) }
        BodyText(stringResource(R.string.wants_to_connect))
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { actions.accept(connection) }) { Text(stringResource(R.string.accept)) }
            TextButton(onClick = { actions.remove(connection) }) { Text(stringResource(R.string.decline)) }
        }
    }
}

@Composable
private fun ConnectForm(ownEmail: String, onRequest: (String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    val valid = email.trim().let { it.indexOf('@') in 1..<it.lastIndex && ' ' !in it }
    SectionTitle(stringResource(R.string.connect_title))
    BodyText(stringResource(R.string.connect_body))
    OutlinedTextField(
        value = email,
        onValueChange = { email = it },
        label = { Text(stringResource(R.string.field_email)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    Button(
        enabled = valid,
        onClick = {
            onRequest(email)
            email = ""
        },
        modifier = Modifier.padding(top = 12.dp),
    ) { Text(stringResource(R.string.send_request)) }
    if (ownEmail.isNotBlank()) {
        BodyText(stringResource(R.string.your_address, ownEmail), Modifier.padding(top = 12.dp))
    }
}

@Composable
fun ConnectionScreen(
    connection: Connection,
    state: PeopleState,
    calendars: List<PhoneCalendar>,
    actions: PeopleActions,
    onBack: () -> Unit,
) {
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    SubScreen(title = stringResource(R.string.share_with, connection.name), onBack = onBack) {
        Status(state, actions::refresh)
        BodyText(stringResource(R.string.share_intro))
        val birthdays = state.shares.levelFor(connection.userId, ShareKind.BIRTHDAYS, null)
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.share_birthdays), style = MaterialTheme.typography.titleMedium)
                BodyText(stringResource(R.string.share_birthdays_body))
            }
            Switch(
                checked = birthdays != ShareLevel.NONE,
                enabled = !state.loading,
                onCheckedChange = { on ->
                    actions.setShareLevel(
                        connection, ShareKind.BIRTHDAYS, null, if (on) ShareLevel.FULL else ShareLevel.NONE,
                    )
                },
            )
        }
        SectionTitle(stringResource(R.string.share_calendars))
        if (calendars.isEmpty()) BodyText(stringResource(R.string.share_no_calendars))
        calendars.forEach { calendar ->
            Text(
                text = calendar.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp),
            )
            LevelPicker(
                level = state.shares.levelFor(connection.userId, ShareKind.EVENTS, calendar.key),
                enabled = !state.loading,
            ) { actions.setShareLevel(connection, ShareKind.EVENTS, calendar.key, it) }
        }
        OutlinedButton(onClick = { confirmRemove = true }, Modifier.padding(top = 40.dp)) {
            Text(stringResource(R.string.remove_connection))
        }
    }
    if (confirmRemove) {
        ConfirmDialog(
            title = stringResource(R.string.remove_connection_question, connection.name),
            body = stringResource(R.string.remove_connection_body),
            confirm = stringResource(R.string.remove),
            onConfirm = {
                actions.remove(connection)
                onBack()
            },
            onDismiss = { confirmRemove = false },
        )
    }
}

@Composable
private fun LevelPicker(level: ShareLevel, enabled: Boolean, onSelect: (ShareLevel) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        ShareLevel.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == level,
                enabled = enabled,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, ShareLevel.entries.size),
                icon = {},
            ) {
                Text(
                    stringResource(
                        when (option) {
                            ShareLevel.NONE -> R.string.share_none
                            ShareLevel.BUSY_FREE -> R.string.share_busy
                            ShareLevel.FULL -> R.string.share_full
                        },
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}
