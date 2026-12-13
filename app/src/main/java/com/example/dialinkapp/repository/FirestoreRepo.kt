package com.example.dialinkapp.repository

import com.example.dialinkapp.data.DailyRecordOption
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import java.util.Date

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

    private data class Owner(val uid: String, val patientId: String)

    private suspend fun verifiedOwner(): Owner {
        val uid = authenticatedUid()
        val profile = checkNotNull(readServerProfile(uid))
        check(profile["active"] == true && profile["role"] == "PATIENT")
        val id = checkNotNull(profile["patientId"] as? String)
        check(id.isNotBlank() && '/' !in id)
        val patient = FirebaseFirestore.getInstance().collection("patients").document(id)
            .get(Source.SERVER).await()
        check(!patient.metadata.isFromCache && !patient.metadata.hasPendingWrites())
        check(patient.get("uid") == uid && patient.get("accountActivated") == true)
        check(authenticatedUid() == uid)
        return Owner(uid, id)
    }

    private fun CollectionReference.ownedBy(owner: Owner) =
        whereEqualTo("patientUid", owner.uid).whereEqualTo("patientId", owner.patientId)

    suspend fun loadDailyRecords(): List<DailyRecordOption> {
        val owner = verifiedOwner()
        val result = FirebaseFirestore.getInstance().collection("dailyRecords")
            .ownedBy(owner).get(Source.SERVER).await()
        check(!result.metadata.isFromCache && authenticatedUid() == owner.uid)
        return result.documents.mapNotNull { document ->
            if (document.metadata.hasPendingWrites()) return@mapNotNull null
            val date = document.getTimestamp("recordedAt") ?: return@mapNotNull null
            DailyRecordOption(document.id, date.toDate().time)
        }.sortedByDescending { it.recordedAtMillis }
    }

    suspend fun saveDailyRecord(
        id: String,
        recordedAtMillis: Long,
        weightKg: Double,
        systolic: Int,
        diastolic: Int,
        orificeStatus: String,
        notes: String?
    ) {
        val fields = mutableMapOf<String, Any>(
            "recordedAt" to Timestamp(Date(recordedAtMillis)),
            "weightKg" to weightKg,
            "systolic" to systolic.toLong(),
            "diastolic" to diastolic.toLong(),
            "orificeStatus" to orificeStatus,
            "status" to "PENDING"
        )
        if (!notes.isNullOrBlank()) fields["notes"] = notes
        saveOnce("dailyRecords", id, fields)
    }

    suspend fun saveExchange(
        id: String,
        dailyRecordId: String,
        startedAtMillis: Long,
        endedAtMillis: Long,
        exchangeNumber: Int,
        drainedVolumeMl: Double,
        appearance: String
    ) {
        saveOnce("exchanges", id, mapOf(
            "dailyRecordId" to dailyRecordId,
            "startedAt" to Timestamp(Date(startedAtMillis)),
            "endedAt" to Timestamp(Date(endedAtMillis)),
            "exchangeNumber" to exchangeNumber.toLong(),
            "drainedVolumeMl" to drainedVolumeMl,
            "appearance" to appearance
        ))
    }

    private suspend fun saveOnce(path: String, id: String, fields: Map<String, Any>) {
        val owner = verifiedOwner()
        val collection = FirebaseFirestore.getInstance().collection(path)
        val data = fields + mapOf("patientUid" to owner.uid, "patientId" to owner.patientId)

        // La consulta permite distinguir un ID ausente sin abrir lecturas de documentos ajenos.
        val result = collection.ownedBy(owner).orderBy(FieldPath.documentId())
            .startAt(id).endAt(id).get(Source.SERVER).await()
        check(!result.metadata.isFromCache && !result.metadata.hasPendingWrites())
        check(authenticatedUid() == owner.uid)
        val existing = result.documents.singleOrNull()
        if (existing != null) {
            check(existing.getTimestamp("createdAt") != null && existing.data?.minus("createdAt") == data)
            return
        }

        // Las reglas permiten crear, nunca sobrescribir el documento de otro intento.
        collection.document(id).set(data + ("createdAt" to FieldValue.serverTimestamp())).await()
    }

    // El paciente se identifica siempre con la sesión de Firebase Auth, nunca con el formulario
    private fun authenticatedUid(): String =
        FirebaseAuth.getInstance().currentUser?.uid
            ?: throw IllegalStateException("No hay una sesión iniciada")
}
