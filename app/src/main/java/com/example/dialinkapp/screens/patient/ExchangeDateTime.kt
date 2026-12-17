package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import com.example.dialinkapp.ui.theme.Dimensions
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val madrid = TimeZone.getTimeZone("Europe/Madrid")
private val utc = TimeZone.getTimeZone("UTC")

internal fun recordLabel(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy · HH:mm:ss", Locale.ROOT).apply { timeZone = madrid }.format(Date(millis))

// DatePicker usa medianoche UTC para identificar el día, aunque la jornada sea de Madrid.
internal fun pickerDay(millis: Long): Long {
    val local = Calendar.getInstance(madrid).apply { timeInMillis = millis }
    return Calendar.getInstance(utc).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

internal fun madridTime(day: Long, minutes: Int?): Long? {
    if (minutes == null || minutes !in 0 until 24 * 60) return null
    val date = Calendar.getInstance(utc).apply { timeInMillis = day }
    val local = Calendar.getInstance(madrid).apply {
        clear()
        isLenient = false
        set(date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH),
            minutes / 60, minutes % 60)
    }
    return try {
        local.timeInMillis
    } catch (_: IllegalArgumentException) {
        // En el cambio al horario de verano hay horas locales que no existen.
        null
    }
}

@Composable
internal fun FormAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
    ) { Text(label, style = MaterialTheme.typography.titleMedium) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExchangeDateTime(
    label: String,
    day: Long,
    minutes: Int?,
    enabled: Boolean,
    onDay: (Long) -> Unit,
    onTime: (Int) -> Unit
) {
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    val date = SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).apply { timeZone = utc }.format(Date(day))
    val time = minutes?.let { String.format(Locale.ROOT, "%02d:%02d", it / 60, it % 60) }
        ?: "Seleccionar hora"
    FormAction("Fecha de $label · $date", enabled) { showDate = true }
    FormAction("Hora de $label · $time", enabled) { showTime = true }
    if (minutes != null && madridTime(day, minutes) == null) {
        FormErrorText("Esa hora no existe en Madrid en la fecha elegida.")
    }

    if (showDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day)
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(enabled = state.selectedDateMillis != null, onClick = {
                    state.selectedDateMillis?.let(onDay)
                    showDate = false
                }) { Text("Aceptar") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancelar") } }
        ) {
            DatePicker(state, modifier = Modifier.verticalScroll(rememberScrollState()))
        }
    }

    if (showTime) {
        val now = Calendar.getInstance(madrid)
        val state = rememberTimePickerState(
            initialHour = minutes?.div(60) ?: now.get(Calendar.HOUR_OF_DAY),
            initialMinute = minutes?.rem(60) ?: now.get(Calendar.MINUTE),
            is24Hour = true
        )
        var keyboard by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showTime = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            title = { Text("Hora de $label") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TextButton(onClick = { keyboard = !keyboard }) {
                        Text(if (keyboard) "Usar reloj" else "Usar teclado")
                    }
                    if (keyboard) TimeInput(state) else TimePicker(state)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onTime(state.hour * 60 + state.minute)
                    showTime = false
                }) { Text("Aceptar") }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text("Cancelar") } }
        )
    }
}
