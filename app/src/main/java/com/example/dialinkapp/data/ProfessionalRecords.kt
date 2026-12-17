package com.example.dialinkapp.data

// Datos de lectura del panel. El ID de la ficha y el UID de acceso son distintos.
data class AssignedPatient(
    val id: String,
    val uid: String,
    val name: String,
    val surname: String
)

const val MAX_NURSE_NOTES = 1000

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
