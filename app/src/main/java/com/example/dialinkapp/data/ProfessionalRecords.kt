package com.example.dialinkapp.data

// Datos de lectura del panel. El ID de la ficha y el UID de acceso son distintos.
data class AssignedPatient(
    val id: String,
    val uid: String,
    val name: String,
    val surname: String
)

const val MAX_NURSE_NOTES = 1000
const val MAX_INCIDENT_REASON = 1000

// Exigir contenido visible, también al pegar saltos de línea o espacios especiales.
private val visibleCharacter = Regex("[^\\s\\p{Z}\\p{C}]")

fun validIncidentReason(reason: String) =
    reason.length <= MAX_INCIDENT_REASON && visibleCharacter.containsMatchIn(reason)

data class IncidentSource(val record: DailyRecord, val exchange: Exchange?) {
    val type = if (exchange == null) "DAILY_RECORD" else "EXCHANGE"
    val id = exchange?.id ?: record.id
    val incidentId = "${type}_$id"
}

data class ReferralTarget(val nephrologistId: String?, val alreadySent: Boolean)

data class IncidentResolution(
    val resolvedBy: String,
    val resolvedAtMillis: Long,
    val resolutionNotes: String
)

data class ResolutionResult(val resolution: IncidentResolution, val created: Boolean)

// La ficha se obtiene al consultar las asignaciones, no se copia en la incidencia.
data class Incident(
    val id: String,
    val patient: AssignedPatient,
    val sourceType: String,
    val sourceId: String,
    val dailyRecordId: String,
    val createdBy: String,
    val createdAtMillis: Long,
    val reason: String,
    val status: String,
    val resolution: IncidentResolution? = null,
    // Datos de presentación del origen. No se escriben en la incidencia.
    val sourceAtMillis: Long? = null,
    val exchangeNumber: Long? = null
)

data class NurseReview(
    val reviewedBy: String,
    val reviewedAtMillis: Long,
    val nurseNotes: String
)

data class ReviewResult(val review: NurseReview, val created: Boolean)

data class DailyRecord(
    val id: String,
    val patientId: String,
    val patientUid: String,
    val createdAtMillis: Long,
    val recordedAtMillis: Long,
    val weightKg: Double,
    val systolic: Long,
    val diastolic: Long,
    val orificeStatus: String,
    val status: String,
    val notes: String?,
    val review: NurseReview? = null
)

data class Exchange(
    val id: String,
    val patientId: String,
    val patientUid: String,
    val dailyRecordId: String,
    val createdAtMillis: Long,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val exchangeNumber: Long,
    val drainedVolumeMl: Double,
    val appearance: String,
    val status: String = "PENDING",
    val review: NurseReview? = null
)
