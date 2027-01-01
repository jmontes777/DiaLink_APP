package com.example.dialinkapp.screens.appointments

import com.example.dialinkapp.data.AppointmentDraft
import com.example.dialinkapp.screens.patient.pickerDay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val madrid = TimeZone.getTimeZone("Europe/Madrid")

internal fun appointmentTime(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ROOT).apply { timeZone = madrid }.format(Date(millis))

internal fun offsetLabel(millis: Long): String =
    SimpleDateFormat("'UTC'XXX", Locale.ROOT).apply { timeZone = madrid }.format(Date(millis))

internal data class AppointmentForm(
    val day: Long? = null,
    val minutes: Int? = null,
    val occurrence: Long? = null,
    val reason: String = "",
    val location: String = "",
    val notes: String = ""
) {
    // El día del selector es medianoche UTC. Probar ambos desfases sin normalizar horas inexistentes.
    fun times(): List<Long> {
        if (day == null || minutes == null || minutes !in 0..1439) return emptyList()
        val local = day + minutes * 60_000L
        return listOf(madrid.getOffset(local - 86_400_000), madrid.getOffset(local + 86_400_000))
            .distinct().map { local - it }.filter { it + madrid.getOffset(it) == local }.sorted()
    }

    fun draft(): AppointmentDraft? {
        val options = times()
        val time = options.singleOrNull() ?: occurrence?.takeIf { it in options } ?: return null
        return AppointmentDraft(time, reason.trim(), location.trim(), notes.trim())
    }

    fun errors(now: Long, original: AppointmentDraft?): AppointmentErrors {
        val visible = Regex("""[^\s\p{Z}\p{C}]""")
        fun required(text: String) = when {
            !visible.containsMatchIn(text) -> "Introduce texto visible."
            text.trim().length > 200 -> "Máximo de 200 caracteres."
            else -> null
        }
        val value = draft()
        return AppointmentErrors(
            time = when {
                day == null || minutes == null -> "Selecciona la fecha y la hora."
                times().isEmpty() -> "Elige otra hora."
                value == null -> "Selecciona una de las dos horas de Madrid."
                value.scheduledAtMillis <= now -> "Elige una fecha y hora futuras."
                else -> null
            },
            reason = required(reason), location = required(location),
            notes = if (notes.trim().length > 1000) "Máximo de 1000 caracteres." else null,
            general = when {
                original == null -> null
                original.scheduledAtMillis <= now -> "Ya pasó la hora de la cita. Vuelve al detalle."
                value == original -> "Modifica algún dato antes de continuar."
                else -> null
            }
        )
    }
}

internal data class AppointmentErrors(
    val time: String? = null, val reason: String? = null, val location: String? = null,
    val notes: String? = null, val general: String? = null
)

internal fun AppointmentDraft.toForm(): AppointmentForm {
    val day = pickerDay(scheduledAtMillis)
    val minutes = ((scheduledAtMillis + madrid.getOffset(scheduledAtMillis) - day) / 60_000).toInt()
    return AppointmentForm(day, minutes, scheduledAtMillis, reason, location, notes)
}
