package com.example.dialinkapp.repository

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await

internal class FirestoreRepo {
    suspend fun readServerProfile(uid: String): Map<String, Any>? {
        val profile = FirebaseFirestore.getInstance()
            .collection("users").document(uid)
            .get(Source.SERVER).await()

        if (!profile.exists() || profile.metadata.isFromCache || profile.metadata.hasPendingWrites()) {
            return null
        }
        return profile.data
    }

    // Guarda el registro diario de constantes (IRQ-0002) pendiente de revisión por enfermería
    suspend fun saveDailyRecord(
        weightKg: Double,
        systolic: Int,
        diastolic: Int,
        orificeStatus: String,
        notes: String?
    ) {
        val record = hashMapOf<String, Any>(
            "patientUid" to authenticatedUid(),
            "createdAt" to FieldValue.serverTimestamp(),
            "weightKg" to weightKg,
            "systolic" to systolic,
            "diastolic" to diastolic,
            "orificeStatus" to orificeStatus,
            "status" to "PENDING"
        )
        if (!notes.isNullOrBlank()) {
            record["notes"] = notes
        }
        FirebaseFirestore.getInstance().collection("dailyRecords").add(record).await()
    }

    // Guarda un intercambio de líquido peritoneal (IRQ-0003)
    suspend fun saveExchange(exchangeNumber: Int, drainedVolumeMl: Double, appearance: String) {
        val exchange = hashMapOf<String, Any>(
            "patientUid" to authenticatedUid(),
            "createdAt" to FieldValue.serverTimestamp(),
            "exchangeNumber" to exchangeNumber,
            "drainedVolumeMl" to drainedVolumeMl,
            "appearance" to appearance
        )
        FirebaseFirestore.getInstance().collection("exchanges").add(exchange).await()
    }

    // El paciente se identifica siempre con la sesión de Firebase Auth, nunca con el formulario
    private fun authenticatedUid(): String =
        FirebaseAuth.getInstance().currentUser?.uid
            ?: throw IllegalStateException("No hay una sesión iniciada")
}
