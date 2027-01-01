package com.example.dialinkapp.data

internal enum class AppointmentStatus { SCHEDULED, COMPLETED, CANCELLED }

internal enum class AppointmentAction { CREATE, UPDATE, CANCEL, COMPLETE }

internal data class AppointmentDraft(
    val scheduledAtMillis: Long,
    val reason: String,
    val location: String,
    val notes: String = ""
)

internal data class Appointment(
    val patientId: String,
    val appointmentId: String,
    val details: AppointmentDraft,
    val status: AppointmentStatus,
    val createdBy: String,
    val createdAtMillis: Long,
    val updatedBy: String,
    val updatedAtMillis: Long,
    val revisionId: String
)

// Conservar la petición completa si se pierde la respuesta de la transacción.
internal data class AppointmentRequest(
    val patientId: String,
    val appointmentId: String,
    val action: AppointmentAction,
    val details: AppointmentDraft,
    val expectedRevisionId: String?,
    val revisionId: String
)
