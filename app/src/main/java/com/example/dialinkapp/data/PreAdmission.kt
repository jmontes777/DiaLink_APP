package com.example.dialinkapp.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal data class NurseOption(val id: String, val name: String)

internal data class PendingPatient(
    val id: String, val name: String, val status: String, val version: Int, val expiry: String?
) {
    val canRegenerate get() = status == "VALID" || status == "EXPIRED"
}

// Solo en memoria. Un reintento ya confirmado no devuelve el secreto.
internal class AdmissionReceipt(val code: String, val expiry: String, val email: String?)

internal fun admissionDate(millis: Long, pattern: String, zone: String = "UTC"): String =
    SimpleDateFormat(pattern, Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone(zone)
    }.format(Date(millis))

internal data class AdmissionForm(
    val name: String = "", val surname: String = "", val document: String = "", val birth: Long? = null,
    val email: String = "", val phone: String = "", val nurse: NurseOption? = null
) {
    override fun toString() = "AdmissionForm"

    fun errors(): Map<String, String> = buildMap {
        fun validName(text: String) = text.trim().matches(Regex("[\\p{L}\\p{M} .’'-]{1,120}")) &&
            text.any { it.isLetter() }
        if (!validName(name)) put("name", "Revisa el nombre (hasta 120 caracteres).")
        if (!validName(surname)) put("surname", "Revisa los apellidos (hasta 120 caracteres).")
        if (!validDocument(document)) put("document", "Comprueba el número y la letra.")
        if (birth == null || admissionDate(birth, "yyyy-MM-dd") >
            admissionDate(System.currentTimeMillis(), "yyyy-MM-dd", "Europe/Madrid")
        ) put("birth", "Selecciona un día que no sea futuro.")
        if (!validEmail(email)) put("email", "Revisa el correo electrónico.")
        if (!phone.replace(Regex("[ -]"), "").matches(Regex("\\+?[0-9]{7,15}")))
            put("phone", "Introduce de 7 a 15 dígitos.")
        if (nurse == null) put("nurse", "Selecciona un profesional de enfermería.")
    }
}

internal fun validEmail(email: String): Boolean {
    val normalized = email.trim().lowercase()
    return normalized.length <= 254 && normalized.matches(
        Regex("[a-z0-9_%+'-]+(?:\\.[a-z0-9_%+'-]+)*@(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,}")
    )
}

internal fun validDocument(document: String): Boolean {
    val id = document.uppercase().replace(Regex("[ -]"), "")
    if (!id.matches(Regex("(?:[0-9]{8}|[XYZ][0-9]{7})[A-Z]"))) return false
    val prefix = "XYZ".indexOf(id.first())
    val number = if (prefix >= 0) prefix.toString() + id.drop(1) else id
    return "TRWAGMYFPDXBNJZSQVHLCKE"[number.take(8).toInt() % 23] == id.last()
}
