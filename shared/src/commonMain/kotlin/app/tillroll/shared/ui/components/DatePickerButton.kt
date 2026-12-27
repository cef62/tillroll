package app.tillroll.shared.ui.components

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tillroll.shared.ui.Strings
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The calendar button at the end of a typed date field: opens Material's date picker on [date], or on this month when
 * the field is empty or not a date. [onPick] gets the chosen date in the fields' own `YYYY-MM-DD` form. [label] is the
 * field's, so TalkBack can tell several buttons apart.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerButton(
    label: String,
    date: LocalDate?,
    onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(TillrollIcons.Calendar, Strings.pickDate(label)) }
    if (!open) return
    // The fields accept years the picker does not have, and it refuses to start on one.
    val start = date?.takeIf { it.year in DatePickerDefaults.YearRange }
    val state = rememberDatePickerState(initialSelectedDateMillis = start?.toPickerMillis())
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton(onClick = {
                open = false
                state.selectedDateMillis?.let { onPick(pickerDate(it).toString()) }
            }) { Text(Strings.OK) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(Strings.CANCEL) } },
    ) { DatePicker(state) }
}

// The picker's dates are midnights in UTC, whatever the phone's zone.
internal fun LocalDate.toPickerMillis() = atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()

internal fun pickerDate(millis: Long) = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date
