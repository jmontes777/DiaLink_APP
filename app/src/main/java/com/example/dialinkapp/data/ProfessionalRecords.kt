package com.example.dialinkapp.data

// Datos de lectura del panel. El ID de la ficha y el UID de acceso son distintos.
data class AssignedPatient(
    val id: String,
    val uid: String,
    val name: String,
    val surname: String
)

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
    val notes: String?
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
    val appearance: String
)
