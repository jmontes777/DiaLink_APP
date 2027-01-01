package com.example.dialinkapp.data

internal enum class NoticeType {
    PRESCRIPTION_CREATED, PRESCRIPTION_UPDATED,
    APPOINTMENT_CREATED, APPOINTMENT_UPDATED, APPOINTMENT_CANCELLED
}

internal data class PatientNotice(
    val noticeId: String,
    val type: NoticeType,
    val sourceId: String,
    val createdAtMillis: Long,
    val unread: Boolean
) {
    val revisionId: String? get() = when (type) {
        NoticeType.PRESCRIPTION_CREATED, NoticeType.PRESCRIPTION_UPDATED -> null
        else -> noticeId.substringAfterLast('_')
    }
}
