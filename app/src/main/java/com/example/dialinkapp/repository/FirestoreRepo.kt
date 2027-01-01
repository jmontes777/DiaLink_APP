package com.example.dialinkapp.repository

import android.content.pm.ApplicationInfo
import com.example.dialinkapp.data.Appointment
import com.example.dialinkapp.data.AppointmentAction
import com.example.dialinkapp.data.AppointmentDraft
import com.example.dialinkapp.data.AppointmentRequest
import com.example.dialinkapp.data.AppointmentStatus
import com.example.dialinkapp.data.AdmissionForm
import com.example.dialinkapp.data.AdmissionReceipt
import com.example.dialinkapp.data.NurseOption
import com.example.dialinkapp.data.PendingPatient
import com.example.dialinkapp.data.Prescription
import com.example.dialinkapp.data.PatientNotice
import com.example.dialinkapp.data.NoticeType
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.example.dialinkapp.data.PrescriptionForm
import com.example.dialinkapp.data.Publication
import com.example.dialinkapp.data.PublicationResult
import com.example.dialinkapp.data.admissionDate
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.DailyRecordOption
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.data.Incident
import com.example.dialinkapp.data.IncidentResolution
import com.example.dialinkapp.data.IncidentSource
import com.example.dialinkapp.data.MAX_NURSE_NOTES
import com.example.dialinkapp.data.NurseReview
import com.example.dialinkapp.data.ReferralTarget
import com.example.dialinkapp.data.ResolutionResult
import com.example.dialinkapp.data.ReviewResult
import com.example.dialinkapp.data.validIncidentReason
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.UUID

internal enum class AppointmentResult { SAVED, ALREADY_APPLIED, CONFLICT }

private val appointmentUuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

// La revisión de una cita forma parte de la clave, no del contenido del aviso.
internal fun parseNotice(
    id: String, type: String, source: String, createdAtMillis: Long, unread: Boolean
): PatientNotice {
    require(appointmentUuid.matches(source))
    val notice = PatientNotice(id, NoticeType.valueOf(type), source, createdAtMillis, unread)
    val revision = notice.revisionId
    if (revision == null) {
        require(id == "prescription_$source")
    } else {
        require(appointmentUuid.matches(revision) && id == "appointment_${source}_$revision")
    }
    return notice
}

// Llamar una sola vez al confirmar. El reintento conserva la petición completa.
internal fun prepareAppointment(
    patientId: String,
    action: AppointmentAction,
    details: AppointmentDraft,
    original: Appointment? = null
): AppointmentRequest {
    require((action == AppointmentAction.CREATE) == (original == null))
    require(original == null || original.patientId == patientId)
    val draft = if (action == AppointmentAction.CREATE || action == AppointmentAction.UPDATE) {
        details.copy(reason = details.reason.trim(), location = details.location.trim(), notes = details.notes.trim())
    } else details
    return AppointmentRequest(
        patientId, original?.appointmentId ?: UUID.randomUUID().toString(), action, draft,
        original?.revisionId, UUID.randomUUID().toString()
    )
}

internal fun List<Appointment>.orderedAppointments(now: Long): List<Appointment> {
    val (upcoming, history) = partition {
        it.status == AppointmentStatus.SCHEDULED && it.details.scheduledAtMillis >= now
    }
    return upcoming.sortedWith(compareBy({ it.details.scheduledAtMillis }, { it.appointmentId })) +
        history.sortedWith(compareByDescending<Appointment> { it.details.scheduledAtMillis }.thenBy { it.appointmentId })
}

private val AppointmentAction.status get() = when (this) {
    AppointmentAction.CREATE, AppointmentAction.UPDATE -> AppointmentStatus.SCHEDULED
    AppointmentAction.CANCEL -> AppointmentStatus.CANCELLED
    AppointmentAction.COMPLETE -> AppointmentStatus.COMPLETED
}

internal fun AppointmentRequest.validate() {
    require(patientId.isNotBlank() && '/' !in patientId)
    require(appointmentUuid.matches(appointmentId) && appointmentUuid.matches(revisionId))
    require((action == AppointmentAction.CREATE) == (expectedRevisionId == null))
    require(expectedRevisionId == null || (appointmentUuid.matches(expectedRevisionId) && expectedRevisionId != revisionId))
    val visible = Regex("""[^\s\p{Z}\p{C}]""")
    require(details.reason.length <= 200 && visible.containsMatchIn(details.reason))
    require(details.location.length <= 200 && visible.containsMatchIn(details.location))
    require(details.notes.length <= 1000)
}

// null indica que aún hay que escribir. Las reglas vuelven a validar con request.time.
internal fun AppointmentRequest.checkCurrent(current: Appointment?, uid: String, now: Long): AppointmentResult? {
    if (current != null && current.revisionId == revisionId) {
        val same = current.updatedBy == uid && current.details == details && current.status == action.status &&
            (action != AppointmentAction.CREATE ||
                (current.createdBy == uid && current.createdAtMillis == current.updatedAtMillis))
        return if (same) AppointmentResult.ALREADY_APPLIED else AppointmentResult.CONFLICT
    }
    if (current?.revisionId != expectedRevisionId || (current != null && current.status != AppointmentStatus.SCHEDULED)) {
        return AppointmentResult.CONFLICT
    }
    when (action) {
        AppointmentAction.CREATE -> require(details.scheduledAtMillis > now)
        AppointmentAction.UPDATE -> {
            val previous = requireNotNull(current).details
            require(previous != details && previous.scheduledAtMillis > now && details.scheduledAtMillis > now)
        }
        AppointmentAction.CANCEL -> require(current?.details == details)
        AppointmentAction.COMPLETE -> require(current?.details == details && details.scheduledAtMillis <= now)
    }
    return null
}

internal enum class ActivationStatus { WAITING, VERIFIED, COMPLETED }

internal class AdmissionError(val status: Int) : Exception()

internal class ExchangePrescriptionChanged : Exception()

internal class FirestoreRepo(private val doctorUid: String? = null) {

    // Solo el APK temporal usa este proyecto, esta clave ficticia y Firestore emulado.
    private fun requireLocalBackend() {
        val app = FirebaseApp.getInstance()
        if (!(app.options.projectId == "demo-dialink" && app.options.apiKey == "demo-dialink-only" &&
            app.applicationContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
            FirebaseFirestore.getInstance().firestoreSettings.host == "10.0.2.2:8080"
        )) throw AdmissionError(0)
    }

    suspend fun redeemCode(document: String, code: String, password: String) {
        val body = JSONObject().put("documentNumber", document).put("code", code).put("password", password)
        check(admissionRequest("redeemCode", body).get("next") == "SIGN_IN_TO_VERIFY_EMAIL")
    }

    suspend fun registerProfessional(email: String, code: String, password: String) {
        val body = JSONObject().put("email", email.trim().lowercase()).put("code", code).put("password", password)
        check(admissionRequest("registerProfessional", body).get("next") == "SIGN_IN_TO_VERIFY_EMAIL")
    }

    suspend fun activationStatus(uid: String, complete: Boolean): ActivationStatus {
        val operation = if (complete) "completeActivation" else "getActivationStatus"
        val response = admissionRequest(operation, expectedUid = uid)
        val verified = response.get("emailVerified") as Boolean
        return when (response.get("state")) {
            "AWAITING_EMAIL" -> {
                check(!complete)
                if (verified) ActivationStatus.VERIFIED else ActivationStatus.WAITING
            }
            "COMPLETED" -> {
                check(verified)
                ActivationStatus.COMPLETED
            }
            else -> error("Estado de activación inesperado")
        }
    }

    suspend fun sendVerification(uid: String) {
        requireLocalBackend()
        val user = checkNotNull(FirebaseAuth.getInstance().currentUser)
        check(user.uid == uid)
        user.sendEmailVerification().await()
    }

    private suspend fun admissionRequest(
        operation: String, body: JSONObject = JSONObject(), expectedUid: String? = doctorUid
    ): JSONObject {
        requireLocalBackend()
        val user = FirebaseAuth.getInstance().currentUser
        val token = if (operation == "redeemCode" || operation == "registerProfessional") {
            check(user == null)
            null
        } else {
            check(user != null && user.uid == expectedUid)
            val value = checkNotNull(user.getIdToken(false).await().token)
            check(authenticatedUid() == expectedUid)
            value
        }
        val result = withContext(Dispatchers.IO) {
            val url = URL("http://10.0.2.2:5001/demo-dialink/us-central1/$operation")
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 10000
                connection.readTimeout = 25000
                connection.requestMethod = "POST"
                connection.doOutput = true
                if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val status = connection.responseCode
                val creation = operation == "createPreAdmission" || operation == "regenerateCode"
                if (status != 200 && !(creation && status == 201)) throw AdmissionError(status)
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                if (status == 200 && creation) {
                    val flag = if (operation == "createPreAdmission") "alreadyCreated" else "alreadyRegenerated"
                    check(json.getBoolean(flag))
                    throw AdmissionError(200)
                }
                json
            } finally {
                connection.disconnect()
            }
        }
        check(FirebaseAuth.getInstance().currentUser?.uid == expectedUid)
        return result
    }

    suspend fun listNurses(): List<NurseOption> {
        val nurses = admissionRequest("listNurses").getJSONArray("nurses")
        return List(nurses.length()) {
            val item = nurses.getJSONObject(it)
            NurseOption(item.getString("id"), item.getString("name"))
        }
    }

    private fun JSONObject.expiry(): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
        format.timeZone = TimeZone.getTimeZone("UTC")
        val time = checkNotNull(format.parse(getString("expiresAt")))
        return admissionDate(time.time, "dd/MM/yyyy · HH:mm", "Europe/Madrid")
    }

    suspend fun listPendingPatients(): List<PendingPatient> {
        val patients = admissionRequest("listPendingPatients").getJSONArray("patients")
        return List(patients.length()) {
            val item = patients.getJSONObject(it)
            PendingPatient(item.getString("patientId"), item.getString("name") + " " + item.getString("surname"),
                item.getString("status"), item.getInt("version"),
                if (item.isNull("expiresAt")) null else item.expiry())
        }
    }

    suspend fun createPreAdmission(form: AdmissionForm, requestId: String): AdmissionReceipt {
        val body = JSONObject().put("requestId", requestId)
            .put("name", form.name).put("surname", form.surname).put("documentNumber", form.document)
            .put("birthDate", admissionDate(checkNotNull(form.birth), "yyyy-MM-dd"))
            .put("email", form.email).put("phone", form.phone).put("nurseId", checkNotNull(form.nurse).id)
        val result = admissionRequest("createPreAdmission", body)
        return AdmissionReceipt(result.getString("code"), result.expiry(), form.email.trim().lowercase())
    }

    suspend fun regenerateCode(patient: PendingPatient, requestId: String): AdmissionReceipt {
        val body = JSONObject().put("requestId", requestId)
            .put("patientId", patient.id).put("version", patient.version)
        val result = admissionRequest("regenerateCode", body)
        return AdmissionReceipt(result.getString("code"), result.expiry(), null)
    }

    suspend fun readServerProfile(uid: String): Map<String, Any>? {
        val profile = FirebaseFirestore.getInstance()
            .collection("users").document(uid)
            .get(Source.SERVER).await()

        check(!profile.metadata.isFromCache && !profile.metadata.hasPendingWrites())
        return if (profile.exists()) checkNotNull(profile.data) else null
    }

    private data class Owner(val uid: String, val patientId: String)

    private suspend fun verifiedOwner(): Owner {
        val uid = authenticatedUid()
        val profile = checkNotNull(readServerProfile(uid))
        return Owner(uid, verifyPatientLink(uid, profile))
    }

    suspend fun verifyPatientLink(uid: String, profile: Map<String, Any>): String {
        check(profile["active"] == true && profile["role"] == "PATIENT")
        val id = checkNotNull(profile["patientId"] as? String)
        check(id.isNotBlank() && '/' !in id)
        val patient = FirebaseFirestore.getInstance().collection("patients").document(id)
            .get(Source.SERVER).await()
        check(!patient.metadata.isFromCache && !patient.metadata.hasPendingWrites())
        check(patient.get("uid") == uid && patient.get("accountActivated") == true)
        check(authenticatedUid() == uid)
        return id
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

    // Historial del paciente (M-01): solo lectura de sus constantes, de la más reciente a la más antigua.
    suspend fun loadPatientDailyRecords(): List<DailyRecord> {
        val owner = verifiedOwner()
        return FirebaseFirestore.getInstance().collection("dailyRecords")
            .ownedBy(owner)
            .serverDocuments(owner.uid)
            .map { document ->
                DailyRecord(
                    id = document.id,
                    patientId = owner.patientId,
                    patientUid = owner.uid,
                    createdAtMillis = document.timeMillis("createdAt"),
                    recordedAtMillis = document.timeMillis("recordedAt"),
                    weightKg = checkNotNull(document.getDouble("weightKg")),
                    systolic = checkNotNull(document.getLong("systolic")),
                    diastolic = checkNotNull(document.getLong("diastolic")),
                    orificeStatus = checkNotNull(document.getString("orificeStatus")),
                    status = document.reviewStatus(),
                    notes = document.getString("notes"),
                    review = document.review()
                )
            }.sortedByDescending { it.recordedAtMillis }
    }

    // Historial del paciente (M-01): tomas propias vinculadas a un registro por dailyRecordId.
    suspend fun loadPatientExchanges(dailyRecordId: String): List<Exchange> {
        require(dailyRecordId.isNotBlank() && '/' !in dailyRecordId)
        val owner = verifiedOwner()
        return FirebaseFirestore.getInstance().collection("exchanges")
            .ownedBy(owner)
            .whereEqualTo("dailyRecordId", dailyRecordId)
            .serverDocuments(owner.uid)
            .map { document ->
                Exchange(
                    id = document.id,
                    patientId = owner.patientId,
                    patientUid = owner.uid,
                    dailyRecordId = dailyRecordId,
                    createdAtMillis = document.timeMillis("createdAt"),
                    startedAtMillis = document.timeMillis("startedAt"),
                    endedAtMillis = document.timeMillis("endedAt"),
                    exchangeNumber = checkNotNull(document.getLong("exchangeNumber")),
                    drainedVolumeMl = checkNotNull(document.getDouble("drainedVolumeMl")),
                    appearance = checkNotNull(document.getString("appearance")),
                    status = document.reviewStatus(),
                    review = document.review()
                )
            }.sortedBy { it.startedAtMillis }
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
        exchangeNumber: Long,
        drainedVolumeMl: Double,
        appearance: String,
        prescriptionVersionId: String? = null
    ) {
        val fields = mutableMapOf<String, Any>(
            "dailyRecordId" to dailyRecordId,
            "startedAt" to Timestamp(Date(startedAtMillis)),
            "endedAt" to Timestamp(Date(endedAtMillis)),
            "exchangeNumber" to exchangeNumber,
            "drainedVolumeMl" to drainedVolumeMl,
            "appearance" to appearance
        )
        if (prescriptionVersionId != null) fields["prescriptionVersionId"] = prescriptionVersionId
        saveOnce("exchanges", id, fields) { owner ->
            val patient = FirebaseFirestore.getInstance().collection("patients").document(owner.patientId)
            val current = currentPrescription(patient, owner.uid)
            if (current?.applicableAt(startedAtMillis)?.versionId != prescriptionVersionId) {
                throw ExchangePrescriptionChanged()
            }
        }
    }

    private suspend fun saveOnce(
        path: String, id: String, fields: Map<String, Any>,
        beforeCreate: suspend (Owner) -> Unit = {}
    ) {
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
            // Una revisión posterior no cambia los datos originales de un reintento del paciente.
            val original = existing.data?.minus(listOf("createdAt", "status", "reviewedBy", "reviewedAt", "nurseNotes"))
            check(existing.getTimestamp("createdAt") != null && original == data.minus("status"))
            return
        }

        // Un reintento ya confirmado conserva su versión aunque después cambie la pauta.
        beforeCreate(owner)
        check(authenticatedUid() == owner.uid)
        // Las reglas permiten crear, nunca sobrescribir el documento de otro intento.
        collection.document(id).set(data + ("createdAt" to FieldValue.serverTimestamp())).await()
    }

    private data class Professional(val uid: String, val assignmentField: String, val name: String?)

    private suspend fun verifiedProfessional(): Professional {
        val uid = authenticatedUid()
        if (doctorUid != null) check(uid == doctorUid)
        val profile = checkNotNull(readServerProfile(uid))
        check(profile["active"] == true && authenticatedUid() == uid)
        if (doctorUid != null) check(profile["role"] == "NEPHROLOGIST")
        val field = when (profile["role"]) {
            "NURSE" -> "nurseId"
            "NEPHROLOGIST" -> "nephrologistId"
            else -> error("Se requiere un perfil profesional")
        }
        val name = (profile["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        return Professional(uid, field, name)
    }

    // Las reglas comprueban la asignación vigente en cada consulta, incluso tras una reasignación.
    private suspend fun Query.serverDocuments(uid: String): List<DocumentSnapshot> {
        val result = get(Source.SERVER).await()
        check(!result.metadata.isFromCache && !result.metadata.hasPendingWrites())
        check(authenticatedUid() == uid)
        return result.documents
    }

    suspend fun loadAssignedPatients(): List<AssignedPatient> =
        loadAssignedPatients(verifiedProfessional())

    // Reutiliza el perfil verificado para el saludo sin hacer otra lectura de users.
    suspend fun loadNursePanel(uid: String): Pair<String?, List<AssignedPatient>> {
        check(authenticatedUid() == uid)
        val professional = verifiedProfessional()
        check(professional.uid == uid && professional.assignmentField == "nurseId")
        val name = professional.name ?: FirebaseAuth.getInstance().currentUser?.displayName?.trim()
        return name to loadAssignedPatients(professional)
    }

    suspend fun loadDoctorPanel(): Pair<String?, List<AssignedPatient>> {
        checkNotNull(doctorUid)
        val doctor = verifiedProfessional()
        val name = doctor.name ?: FirebaseAuth.getInstance().currentUser?.displayName?.trim()
        return name to loadAssignedPatients(doctor)
    }

    private suspend fun loadAssignedPatients(professional: Professional): List<AssignedPatient> {
        return FirebaseFirestore.getInstance().collection("patients")
            .whereEqualTo(professional.assignmentField, professional.uid)
            .whereEqualTo("accountActivated", true)
            .serverDocuments(professional.uid)
            .map { document ->
                AssignedPatient(
                    id = document.id,
                    uid = checkNotNull(document.getString("uid")),
                    name = checkNotNull(document.getString("name")),
                    surname = checkNotNull(document.getString("surname"))
                )
            }
    }

    private suspend fun prescriptionPatient(patientId: String): DocumentReference {
        checkNotNull(doctorUid)
        require(patientId.isNotBlank() && '/' !in patientId)
        verifiedProfessional()
        return FirebaseFirestore.getInstance().collection("patients").document(patientId)
    }

    private fun DocumentSnapshot.prescription(): Prescription {
        val fields = checkNotNull(data)
        check("previousVersionId" in fields)
        return Prescription(
            checkNotNull(getString("versionId")), getString("previousVersionId"),
            checkNotNull(getString("createdBy")), timeMillis("effectiveAt"),
            PrescriptionForm.fromFields(fields),
            hasSubMillisecondPrecision = checkNotNull(getTimestamp("effectiveAt")).nanoseconds % 1_000_000 != 0
        )
    }

    suspend fun loadPrescription(patientId: String): Prescription? {
        return currentPrescription(prescriptionPatient(patientId), checkNotNull(doctorUid))
    }

    private fun notifications(uid: String) = FirebaseFirestore.getInstance()
        .collection("users").document(uid).collection("notifications")

    private fun DocumentSnapshot.notice(): PatientNotice {
        check(contains("readAt"))
        return parseNotice(id, checkNotNull(getString("type")), checkNotNull(getString("sourceId")),
            timeMillis("createdAt"), getTimestamp("readAt") == null)
    }

    // Cancelar la tarea retira también la escucha aunque la validación aún esté en curso.
    suspend fun listenNotifications(
        uid: String, pending: Boolean, limit: Int, onResult: (List<PatientNotice>?) -> Unit
    ): Unit = coroutineScope {
        val owner = verifiedOwner()
        check(owner.uid == uid)
        var query = notifications(uid).whereEqualTo("patientId", owner.patientId)
        if (pending) query = query.whereEqualTo("readAt", null)
        if (limit > 1) query = query.orderBy("createdAt", Query.Direction.DESCENDING)
        var waiting: Job? = null
        var confirmed = false
        val listener = query.limit(limit.toLong()).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, _ ->
            if (!isActive) return@addSnapshotListener
            waiting?.cancel()
            if (snapshot == null || FirebaseAuth.getInstance().currentUser?.uid != uid) {
                onResult(null)
            } else if (snapshot.metadata.isFromCache) {
                // La primera captura suele ser local. Nunca confirma una bandeja vacía.
                if (confirmed) onResult(null)
                else waiting = launch { delay(5000); onResult(null) }
            } else if (!snapshot.metadata.hasPendingWrites()) {
                confirmed = true
                val notices = try {
                    snapshot.documents.map { it.notice() }
                } catch (_: Exception) {
                    null
                }
                onResult(notices)
            }
        }
        try {
            awaitCancellation()
        } finally {
            listener.remove()
        }
    }

    suspend fun markNotificationRead(uid: String, notice: PatientNotice) {
        check(authenticatedUid() == uid)
        val ref = notifications(uid).document(notice.noticeId)
        FirebaseFirestore.getInstance().runTransaction { transaction ->
            check(authenticatedUid() == uid)
            // Si otro dispositivo se adelantó, conservar su fecha.
            val stored = transaction.get(ref).notice()
            check(stored.type == notice.type && stored.sourceId == notice.sourceId)
            if (stored.unread) {
                transaction.update(ref, "readAt", FieldValue.serverTimestamp())
            }
        }.await()
    }

    // El paciente no elige ficha. En enfermería las reglas comprueban la asignación al leer.
    suspend fun readCurrentPrescription(uid: String, nursePatientId: String?): Prescription? {
        check(authenticatedUid() == uid)
        val id = if (nursePatientId == null) {
            verifiedOwner().patientId
        } else {
            require(nursePatientId.isNotBlank() && '/' !in nursePatientId)
            val nurse = verifiedProfessional()
            check(nurse.uid == uid && nurse.assignmentField == "nurseId")
            nursePatientId
        }
        val patient = FirebaseFirestore.getInstance().collection("patients").document(id)
        return currentPrescription(patient, uid)
    }

    private suspend fun currentPrescription(patient: DocumentReference, uid: String): Prescription? {
        val ref = patient.collection("prescriptions").document("current")
        val current = ref.get(Source.SERVER).await()
        check(authenticatedUid() == uid && !current.metadata.isFromCache && !current.metadata.hasPendingWrites())
        return if (current.exists()) current.prescription() else null
    }

    suspend fun loadPrescriptionHistory(patientId: String): List<Prescription> =
        prescriptionPatient(patientId).collection("prescriptionVersions")
            .orderBy("effectiveAt", Query.Direction.DESCENDING)
            .serverDocuments(checkNotNull(doctorUid))
            .map { doc -> doc.prescription().also { check(it.versionId == doc.id) } }

    suspend fun publishPrescription(patientId: String, request: Publication): PublicationResult {
        val patient = prescriptionPatient(patientId)
        val uid = checkNotNull(doctorUid)
        require(request.versionId.isNotBlank() && '/' !in request.versionId)
        val current = patient.collection("prescriptions").document("current")
        val version = patient.collection("prescriptionVersions").document(request.versionId)
        val fields = request.treatment.fields() + mapOf(
            "versionId" to request.versionId, "previousVersionId" to request.previousVersionId,
            "createdBy" to uid
        )
        val conflict = FirebaseFirestore.getInstance().runTransaction { transaction ->
            check(authenticatedUid() == uid)
            val file = transaction.get(patient)
            check(file.getBoolean("accountActivated") == true && file.getString("nephrologistId") == uid)
            val saved = transaction.get(version)
            if (saved.exists()) {
                // Una respuesta perdida puede llegar a comprobarse incluso tras otra publicación.
                check(saved.getTimestamp("effectiveAt") != null && saved.data?.minus("effectiveAt") == fields)
                return@runTransaction false
            }
            val latest = transaction.get(current)
            val previous = if (latest.exists()) latest.prescription().versionId else null
            if (previous != request.previousVersionId) return@runTransaction true
            val patientUid = checkNotNull(file.getString("uid"))
            val notice = patient.firestore.collection("users").document(patientUid)
                .collection("notifications").document(request.noticeId)
            val timestamp = FieldValue.serverTimestamp()
            val data = fields + ("effectiveAt" to timestamp)
            transaction.set(version, data)
            transaction.set(current, data)
            transaction.set(notice, request.noticeFields(patientId, timestamp))
            false
        }.await()
        // Nunca presentar el borrador local como vigente, ni siquiera si se confirmó la escritura.
        return PublicationResult(checkNotNull(loadPrescription(patientId)), conflict)
    }

    private fun checkAppointmentSession(uid: String) {
        if (FirebaseAuth.getInstance().currentUser?.uid != uid || (doctorUid != null && doctorUid != uid)) {
            throw SecurityException()
        }
    }

    private suspend fun appointmentCollection(uid: String, patientId: String?): CollectionReference {
        checkAppointmentSession(uid)
        val profile = readServerProfile(uid) ?: throw SecurityException()
        if (profile["active"] != true || (doctorUid != null && profile["role"] != "NEPHROLOGIST")) {
            throw SecurityException()
        }
        val id = when (profile["role"]) {
            "PATIENT" -> {
                if (patientId != null) throw SecurityException()
                profile["patientId"] as? String ?: throw SecurityException()
            }
            "NURSE", "NEPHROLOGIST" -> patientId ?: throw SecurityException()
            else -> throw SecurityException()
        }
        if (id.isBlank() || '/' in id) throw SecurityException()
        checkAppointmentSession(uid)
        // Cada lectura de citas exige en reglas la ficha activa, el vínculo recíproco y la asignación.
        return FirebaseFirestore.getInstance().collection("patients").document(id).collection("appointments")
    }

    private fun DocumentSnapshot.appointment(): Appointment {
        val revision = checkNotNull(getString("revisionId"))
        check(appointmentUuid.matches(id) && appointmentUuid.matches(revision))
        return Appointment(
            checkNotNull(reference.parent.parent).id, id,
            AppointmentDraft(timeMillis("scheduledAt"), checkNotNull(getString("reason")),
                checkNotNull(getString("location")), checkNotNull(getString("notes"))),
            AppointmentStatus.valueOf(checkNotNull(getString("status"))),
            checkNotNull(getString("createdBy")), timeMillis("createdAt"),
            checkNotNull(getString("updatedBy")), timeMillis("updatedAt"), revision
        )
    }

    suspend fun loadNextAppointment(uid: String, patientId: String? = null): Appointment? =
        appointmentCollection(uid, patientId)
            .whereEqualTo("status", AppointmentStatus.SCHEDULED.name)
            .whereGreaterThanOrEqualTo("scheduledAt", Timestamp.now())
            .orderBy("scheduledAt").limit(1)
            .serverDocuments(uid).singleOrNull()?.appointment()

    suspend fun loadAppointments(uid: String, patientId: String? = null): List<Appointment> =
        appointmentCollection(uid, patientId)
            .orderBy("scheduledAt", Query.Direction.DESCENDING)
            .serverDocuments(uid).map { it.appointment() }.orderedAppointments(System.currentTimeMillis())

    suspend fun loadAppointment(uid: String, appointmentId: String, patientId: String? = null): Appointment? {
        require(appointmentUuid.matches(appointmentId))
        val doc = appointmentCollection(uid, patientId).document(appointmentId).get(Source.SERVER).await()
        checkAppointmentSession(uid)
        check(!doc.metadata.isFromCache && !doc.metadata.hasPendingWrites())
        return if (doc.exists()) doc.appointment() else null
    }

    suspend fun saveAppointment(uid: String, request: AppointmentRequest): AppointmentResult {
        checkAppointmentSession(uid)
        request.validate()
        val db = FirebaseFirestore.getInstance()
        val patient = db.collection("patients").document(request.patientId)
        val ref = patient.collection("appointments").document(request.appointmentId)
        val result = db.runTransaction { transaction ->
            checkAppointmentSession(uid)
            val profile = transaction.get(db.collection("users").document(uid))
            val file = transaction.get(patient)
            if (profile.get("active") != true || profile.get("role") != "NEPHROLOGIST" ||
                file.get("accountActivated") != true || file.get("nephrologistId") != uid) {
                throw SecurityException()
            }
            val patientUid = file.getString("uid") ?: throw SecurityException()
            require(patientUid.isNotBlank() && '/' !in patientUid)
            val saved = transaction.get(ref)
            val current = if (saved.exists()) saved.appointment() else null
            checkAppointmentSession(uid)
            request.checkCurrent(current, uid, System.currentTimeMillis())?.let { return@runTransaction it }

            val timestamp = FieldValue.serverTimestamp()
            val fields = mutableMapOf<String, Any>(
                "status" to request.action.status.name, "revisionId" to request.revisionId,
                "updatedBy" to uid, "updatedAt" to timestamp
            )
            if (request.action == AppointmentAction.CREATE || request.action == AppointmentAction.UPDATE) {
                fields["scheduledAt"] = Timestamp(Date(request.details.scheduledAtMillis))
                fields["reason"] = request.details.reason
                fields["location"] = request.details.location
                fields["notes"] = request.details.notes
            }
            if (request.action == AppointmentAction.CREATE) {
                fields["createdBy"] = uid
                fields["createdAt"] = timestamp
                transaction.set(ref, fields)
            } else {
                transaction.update(ref, fields)
            }

            val type = when (request.action) {
                AppointmentAction.CREATE -> "APPOINTMENT_CREATED"
                AppointmentAction.UPDATE -> "APPOINTMENT_UPDATED"
                AppointmentAction.CANCEL -> "APPOINTMENT_CANCELLED"
                AppointmentAction.COMPLETE -> null
            }
            if (type != null) {
                val key = "appointment_${request.appointmentId}_${request.revisionId}"
                transaction.set(notifications(patientUid).document(key), mapOf(
                    "type" to type, "patientId" to request.patientId, "sourceId" to request.appointmentId,
                    "createdAt" to timestamp, "readAt" to null
                ))
            }
            AppointmentResult.SAVED
        }.await()
        checkAppointmentSession(uid)
        return result
    }

    private fun DocumentSnapshot.timeMillis(field: String): Long =
        checkNotNull(getTimestamp(field)).toDate().time

    private fun DocumentSnapshot.reviewStatus(): String {
        val status = if (contains("status")) getString("status") else "PENDING"
        if (status == "PENDING" && listOf("reviewedBy", "reviewedAt", "nurseNotes").none { contains(it) }) {
            return "PENDING"
        }
        return if (status == "VALIDATED") status else "UNKNOWN"
    }

    private fun DocumentSnapshot.review(): NurseReview? {
        if (getString("status") != "VALIDATED") return null
        return NurseReview(
            reviewedBy = checkNotNull(getString("reviewedBy")),
            reviewedAtMillis = timeMillis("reviewedAt"),
            nurseNotes = checkNotNull(getString("nurseNotes"))
        )
    }

    suspend fun loadAssignedDailyRecords(patient: AssignedPatient): List<DailyRecord> {
        val professional = verifiedProfessional()
        return FirebaseFirestore.getInstance().collection("dailyRecords")
            .ownedBy(Owner(patient.uid, patient.id))
            .serverDocuments(professional.uid)
            .map { document ->
                DailyRecord(
                    id = document.id,
                    patientId = patient.id,
                    patientUid = patient.uid,
                    createdAtMillis = document.timeMillis("createdAt"),
                    recordedAtMillis = document.timeMillis("recordedAt"),
                    weightKg = checkNotNull(document.getDouble("weightKg")),
                    systolic = checkNotNull(document.getLong("systolic")),
                    diastolic = checkNotNull(document.getLong("diastolic")),
                    orificeStatus = checkNotNull(document.getString("orificeStatus")),
                    status = document.reviewStatus(),
                    notes = document.getString("notes"),
                    review = document.review()
                )
            }.sortedByDescending { it.recordedAtMillis }
    }

    suspend fun loadAssignedExchanges(record: DailyRecord): List<Exchange> {
        val professional = verifiedProfessional()
        return FirebaseFirestore.getInstance().collection("exchanges")
            .ownedBy(Owner(record.patientUid, record.patientId))
            .whereEqualTo("dailyRecordId", record.id)
            .serverDocuments(professional.uid)
            .map { document ->
                Exchange(
                    id = document.id,
                    patientId = record.patientId,
                    patientUid = record.patientUid,
                    dailyRecordId = record.id,
                    createdAtMillis = document.timeMillis("createdAt"),
                    startedAtMillis = document.timeMillis("startedAt"),
                    endedAtMillis = document.timeMillis("endedAt"),
                    exchangeNumber = checkNotNull(document.getLong("exchangeNumber")),
                    drainedVolumeMl = checkNotNull(document.getDouble("drainedVolumeMl")),
                    appearance = checkNotNull(document.getString("appearance")),
                    status = document.reviewStatus(),
                    review = document.review()
                )
            }.sortedBy { it.startedAtMillis }
    }

    suspend fun validateRecord(record: DailyRecord, exchange: Exchange?, notes: String): ReviewResult {
        require(notes.length <= MAX_NURSE_NOTES)
        val nurse = verifiedProfessional()
        check(nurse.assignmentField == "nurseId")
        val db = FirebaseFirestore.getInstance()
        val target = if (exchange == null) db.collection("dailyRecords").document(record.id)
            else db.collection("exchanges").document(exchange.id)

        // Si hay otra escritura, Firestore vuelve a leer antes de decidir si aún se puede validar.
        val created = db.runTransaction { transaction ->
            val current = transaction.get(target)
            check(authenticatedUid() == nurse.uid)
            check(current.get("patientId") == record.patientId && current.get("patientUid") == record.patientUid)
            if (exchange != null) check(current.get("dailyRecordId") == record.id)
            if (current.reviewStatus() == "VALIDATED") return@runTransaction false
            check(current.reviewStatus() == "PENDING")
            transaction.update(target, mapOf(
                "status" to "VALIDATED",
                "reviewedBy" to nurse.uid,
                "reviewedAt" to FieldValue.serverTimestamp(),
                "nurseNotes" to notes
            ))
            true
        }.await()

        // Solo el servidor conoce la hora definitiva, también si se perdió una respuesta previa.
        val saved = target.get(Source.SERVER).await()
        check(authenticatedUid() == nurse.uid && !saved.metadata.isFromCache && !saved.metadata.hasPendingWrites())
        return ReviewResult(checkNotNull(saved.review()), created)
    }

    // Siempre se limita la consulta a una ficha del equipo vigente.
    private fun incidentsFor(patientId: String) = FirebaseFirestore.getInstance().collection("incidents")
        .whereEqualTo("patientId", patientId)

    private fun DocumentSnapshot.incidentStatus(): String {
        val fields = listOf("resolvedBy", "resolvedAt", "resolutionNotes")
        return when {
            get("status") == "OPEN" && fields.none { contains(it) } -> "OPEN"
            get("status") == "RESOLVED" && get("resolvedAt") is Timestamp &&
                !(get("resolvedBy") as? String).isNullOrBlank() &&
                validIncidentReason(get("resolutionNotes") as? String ?: "") -> "RESOLVED"
            else -> "UNKNOWN"
        }
    }

    private fun DocumentSnapshot.resolution(): IncidentResolution = IncidentResolution(
        resolvedBy = checkNotNull(getString("resolvedBy")),
        resolvedAtMillis = timeMillis("resolvedAt"),
        resolutionNotes = checkNotNull(getString("resolutionNotes"))
    )

    // La fecha de derivación no tiene por qué coincidir con la medición o el inicio de la toma.
    private suspend fun Incident.withSourceDetails(uid: String): Incident {
        val db = FirebaseFirestore.getInstance()
        val owner = Owner(patient.uid, patient.id)
        val source = when (sourceType) {
            "DAILY_RECORD" -> db.collection("dailyRecords").ownedBy(owner)
            "EXCHANGE" -> db.collection("exchanges").ownedBy(owner).whereEqualTo("dailyRecordId", dailyRecordId)
            else -> return this
        }.whereEqualTo(FieldPath.documentId(), sourceId).serverDocuments(uid).singleOrNull() ?: return this
        return if (sourceType == "EXCHANGE") {
            copy(sourceAtMillis = source.timeMillis("startedAt"), exchangeNumber = source.getLong("exchangeNumber"))
        } else {
            copy(sourceAtMillis = source.timeMillis("recordedAt"))
        }
    }

    suspend fun loadAssignedIncidents(): List<Incident> {
        val professional = verifiedProfessional()
        return loadAssignedPatients(professional).flatMap { patient ->
            incidentsFor(patient.id).serverDocuments(professional.uid).map { document ->
                val status = document.incidentStatus()
                Incident(
                    id = document.id,
                    patient = patient,
                    sourceType = checkNotNull(document.getString("sourceType")),
                    sourceId = checkNotNull(document.getString("sourceId")),
                    dailyRecordId = checkNotNull(document.getString("dailyRecordId")),
                    createdBy = checkNotNull(document.getString("createdBy")),
                    createdAtMillis = document.timeMillis("createdAt"),
                    reason = checkNotNull(document.getString("reason")),
                    status = status,
                    resolution = if (status == "RESOLVED") document.resolution() else null
                ).withSourceDetails(professional.uid)
            }
        }.sortedByDescending { it.createdAtMillis }
    }

    suspend fun resolveIncident(incident: Incident, notes: String): ResolutionResult {
        require(incident.status == "OPEN" && incident.resolution == null && validIncidentReason(notes))
        val doctor = verifiedProfessional()
        check(doctor.uid == doctorUid && doctor.assignmentField == "nephrologistId")
        val db = FirebaseFirestore.getInstance()
        val target = db.collection("incidents").document(incident.id)
        val file = db.collection("patients").document(incident.patient.id)
        val created = db.runTransaction { transaction ->
            val patient = transaction.get(file)
            val current = transaction.get(target)
            check(authenticatedUid() == doctor.uid && patient.get("nephrologistId") == doctor.uid)
            check(patient.get("uid") == incident.patient.uid && patient.get("accountActivated") == true)
            check(current.get("patientId") == incident.patient.id && current.get("sourceType") == incident.sourceType)
            check(current.get("sourceId") == incident.sourceId && current.get("dailyRecordId") == incident.dailyRecordId)
            // Un reintento puede encontrar una resolución ya confirmada. Nunca la sustituye.
            when (current.incidentStatus()) {
                "RESOLVED" -> return@runTransaction false
                "OPEN" -> transaction.update(target, mapOf(
                    "status" to "RESOLVED",
                    "resolvedBy" to doctor.uid,
                    "resolvedAt" to FieldValue.serverTimestamp(),
                    "resolutionNotes" to notes.trim()
                ))
                else -> error("Estado de incidencia no válido")
            }
            true
        }.await()
        val saved = target.get(Source.SERVER).await()
        check(authenticatedUid() == doctor.uid && !saved.metadata.isFromCache && !saved.metadata.hasPendingWrites())
        check(saved.incidentStatus() == "RESOLVED")
        return ResolutionResult(saved.resolution(), created)
    }

    // Como en saveOnce, el intervalo conserva el filtro de ficha incluso si el ID aún no existe.
    private suspend fun incidentExists(source: IncidentSource, uid: String): Boolean =
        incidentsFor(source.record.patientId).orderBy(FieldPath.documentId())
            .startAt(source.incidentId).endAt(source.incidentId).serverDocuments(uid).isNotEmpty()

    suspend fun loadReferralTarget(source: IncidentSource): ReferralTarget {
        val nurse = verifiedProfessional()
        check(nurse.assignmentField == "nurseId")
        val file = FirebaseFirestore.getInstance().collection("patients").document(source.record.patientId)
            .get(Source.SERVER).await()
        check(!file.metadata.isFromCache && !file.metadata.hasPendingWrites() && authenticatedUid() == nurse.uid)
        check(file.get("uid") == source.record.patientUid && file.get("nurseId") == nurse.uid)
        val doctor = file.getString("nephrologistId")?.takeIf { it.isNotBlank() && '/' !in it }
        return ReferralTarget(doctor, incidentExists(source, nurse.uid))
    }

    // Devuelve false si otra solicitud ya creó la incidencia. Nunca sustituye su motivo.
    suspend fun createIncident(source: IncidentSource, expectedNephrologistId: String, reason: String): Boolean {
        require(validIncidentReason(reason) && expectedNephrologistId.isNotBlank())
        val nurse = verifiedProfessional()
        check(nurse.assignmentField == "nurseId")
        val db = FirebaseFirestore.getInstance()
        val record = source.record
        val file = db.collection("patients").document(record.patientId)
        val incident = db.collection("incidents").document(source.incidentId)
        try {
            // Si la ficha cambia antes de confirmar, la transacción vuelve a comprobar al destinatario.
            db.runTransaction { transaction ->
                val patient = transaction.get(file)
                check(authenticatedUid() == nurse.uid && patient.get("nurseId") == nurse.uid)
                check(patient.get("uid") == record.patientUid && patient.get("nephrologistId") == expectedNephrologistId)
                transaction.set(incident, mapOf(
                    "patientId" to record.patientId,
                    "sourceType" to source.type,
                    "sourceId" to source.id,
                    "dailyRecordId" to record.id,
                    "createdBy" to nurse.uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "reason" to reason.trim(),
                    "status" to "OPEN"
                ))
                Unit
            }.await()
            check(authenticatedUid() == nurse.uid)
            return true
        } catch (e: FirebaseFirestoreException) {
            // Enfermería no puede sobrescribir una derivación existente.
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED && incidentExists(source, nurse.uid)) {
                return false
            }
            throw e
        }
    }

    // La identidad procede siempre de la sesión de Firebase Auth, nunca del formulario.
    private fun authenticatedUid(): String =
        FirebaseAuth.getInstance().currentUser?.uid
            ?: throw IllegalStateException("No hay una sesión iniciada")
}
