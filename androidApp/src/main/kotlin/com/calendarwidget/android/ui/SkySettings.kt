package com.calendarwidget.android.ui

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.calendarwidget.android.R
import com.calendarwidget.android.timeline.color
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.timeline.SkyTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Each theme shown as its own day, from night to noon and back. */
@Composable
fun ThemePicker(selected: SkyTheme, onSelect: (SkyTheme) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SkyTheme.entries.forEach { theme ->
            val chosen = theme == selected
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier.weight(1f).clip(shape).selectable(chosen, role = Role.RadioButton) { onSelect(theme) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(76.dp)
                        .clip(shape)
                        .background(Brush.verticalGradient(listOf(theme.twilight.top, theme.twilight.horizon, theme.golden.horizon).map { it.color }))
                        .then(if (chosen) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
                ) {
                    Box(Modifier.align(Alignment.Center).padding(top = 14.dp).size(24.dp).background(theme.sun.color, CircleShape))
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(22.dp).background(theme.day.land.color))
                }
                Text(
                    text = stringResource(theme.label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
        }
    }
}

private val SkyTheme.label: Int
    get() = when (this) {
        SkyTheme.DAWN -> R.string.theme_dawn
        SkyTheme.AURORA -> R.string.theme_aurora
        SkyTheme.EMBER -> R.string.theme_ember
        SkyTheme.PAPER -> R.string.theme_paper
    }

/** Where the timeline's sun and weather are for. */
@Composable
fun PlaceSection(state: UpcomingState, actions: SettingsActions) {
    val place = state.local.place
    SectionTitle(stringResource(R.string.settings_place))
    BodyText(
        when {
            state.locating -> stringResource(R.string.place_locating)
            state.locationFailed -> stringResource(R.string.place_failed)
            place == null -> stringResource(R.string.place_none)
            place.isPhoneLocation -> stringResource(R.string.place_phone)
            else -> place.name
        },
    )
    if (place?.isPhoneLocation != true) {
        Button(onClick = actions::usePhoneLocation, Modifier.padding(top = 12.dp)) {
            Text(stringResource(R.string.place_use_phone))
        }
    }
    PlaceSearch(actions)
    TextButton(onClick = { actions.openLink("https://open-meteo.com/") }) { Text(stringResource(R.string.weather_source)) }
}

@Composable
private fun PlaceSearch(actions: SettingsActions) {
    var name by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val search: () -> Unit = {
        if (name.isNotBlank()) {
            scope.launch {
                failed = false
                found = try {
                    actions.searchPlaces(name.trim())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("PlaceSearch", "Search failed", e)
                    failed = true
                    null
                }
            }
        }
    }
    OutlinedTextField(
        value = name,
        onValueChange = { name = it; found = null; failed = false },
        label = { Text(stringResource(R.string.field_town)) },
        singleLine = true,
        isError = failed,
        supportingText = when {
            failed -> { { Text(stringResource(R.string.error_network)) } }
            found?.isEmpty() == true -> { { Text(stringResource(R.string.place_not_found)) } }
            else -> null
        },
        trailingIcon = {
            IconButton(onClick = search) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search)) }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search() }),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    found?.forEach { place ->
        Text(
            text = place.name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    actions.setPlace(place)
                    name = ""
                    found = null
                }
                .padding(vertical = 12.dp),
        )
    }
}
