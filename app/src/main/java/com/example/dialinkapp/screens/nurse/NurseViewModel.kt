package com.example.dialinkapp.screens.nurse

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.data.Incident
import com.example.dialinkapp.data.IncidentSource
import com.example.dialinkapp.data.MAX_NURSE_NOTES
import com.example.dialinkapp.data.ReferralTarget
import com.example.dialinkapp.data.ReviewResult
import com.example.dialinkapp.data.validIncidentReason
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

internal sealed class NurseState {
    object Loading : NurseState()
    object Error : NurseState()
    data class Loaded(
        val name: String?,
        val patients: List<AssignedPatient>,
        val query: String = ""
    ) : NurseState() {
        val matches = searchPatients(patients, query)
    }
}

// Ignora mayúsculas, tildes y diéresis, conservando la distinción entre n y ñ.
private fun searchText(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace("\u0301", "").replace("\u0308", "")

private fun searchPatients(patients: List<AssignedPatient>, query: String): List<AssignedPatient> {
    if (query.isBlank()) return patients
    val terms = searchText(query).trim().split(Regex("\\s+"))
    return patients.filter { patient ->
        val fullName = searchText("${patient.name} ${patient.surname}")
        terms.all { fullName.contains(it) }
    }
}

internal fun sortPatients(patients: List<AssignedPatient>): List<AssignedPatient> {
    val spanish = Collator.getInstance(Locale.forLanguageTag("es-ES")).apply { strength = Collator.PRIMARY }
    return patients.sortedWith(compareBy<AssignedPatient, String>(spanish) { it.surname }
        .thenBy(spanish) { it.name }.thenBy { it.id })
}

internal enum class ReviewStep { EDITING, SAVING, ERROR, SAVED, ALREADY_REVIEWED }

internal data class ReviewDialogState(
    val exchange: Exchange?,
    val notes: String = "",
    val step: ReviewStep = ReviewStep.EDITING
)

internal enum class ReferralStep { LOADING, EDITING, SAVING, ERROR, SENT, ALREADY_SENT }

internal data class ReferralState(
    val source: IncidentSource,
    val step: ReferralStep = ReferralStep.LOADING,
    val nephrologistId: String? = null,
    val reason: String = ""
)

internal data class IncidentState(
    val incidents: List<Incident> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false
)

internal data class ClinicalState(
    val patient: AssignedPatient,
    val records: List<DailyRecord> = emptyList(),
    val selected: DailyRecord? = null,
    val exchanges: List<Exchange> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false,
    val pendingExchanges: Map<String, Int>? = null,
    val dialog: ReviewDialogState? = null,
    val referral: ReferralState? = null,
    val referredIds: Set<String> = emptySet()
) {
    val visibleRecords: List<DailyRecord>
        get() = if (pendingExchanges == null) records else records.filter {
            it.status == "PENDING" || pendingExchanges.getOrDefault(it.id, 0) > 0
        }

    fun withExchanges(items: List<Exchange>): ClinicalState {
        val counts = pendingExchanges?.plus(checkNotNull(selected).id to items.count { it.status == "PENDING" })
        return copy(exchanges = items, pendingExchanges = counts)
    }
}

internal class NurseViewModel(
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val readRecords: suspend (AssignedPatient) -> List<DailyRecord> =
        FirestoreRepo()::loadAssignedDailyRecords,
    private val readExchanges: suspend (DailyRecord) -> List<Exchange> =
        FirestoreRepo()::loadAssignedExchanges,
    private val validate: suspend (DailyRecord, Exchange?, String) -> ReviewResult =
        FirestoreRepo()::validateRecord,
    private val readTarget: suspend (IncidentSource) -> ReferralTarget = FirestoreRepo()::loadReferralTarget,
    private val sendIncident: suspend (IncidentSource, String, String) -> Boolean = FirestoreRepo()::createIncident,
    private val readIncidents: suspend () -> List<Incident> = FirestoreRepo()::loadAssignedIncidents,
    private val loadPanel: suspend (String) -> Pair<String?, List<AssignedPatient>> =
        FirestoreRepo()::loadNursePanel
) : ViewModel(scope) {
    private val _state = MutableLiveData<NurseState>(NurseState.Loading)
    val state: LiveData<NurseState> = _state
    private var request: Job? = null
    private val _clinical = MutableLiveData<ClinicalState?>()
    val clinical: LiveData<ClinicalState?> = _clinical
    private var clinicalRequest: Job? = null
    private val _incidents = MutableLiveData(IncidentState(loading = true))
    val incidents: LiveData<IncidentState> = _incidents
    private var incidentRequest: Job? = null

    fun loadPatients(uid: String) {
        if (request?.isActive == true) return
        clearRecords()
        _state.value = NurseState.Loading
        request = viewModelScope.launch {
            try {
                val (name, patients) = loadPanel(uid)
                ensureActive()
                _state.value = NurseState.Loaded(name, sortPatients(patients))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _state.value = NurseState.Error
            }
        }
    }

    fun search(query: String) {
        val loaded = _state.value as? NurseState.Loaded ?: return
        _state.value = loaded.copy(query = query)
    }

    fun loadRecords(patientId: String?, pendingOnly: Boolean = false) {
        clearRecords()
        val panel = _state.value as? NurseState.Loaded ?: return
        val patient = panel.patients.find { it.id == patientId } ?: return
        val initial = ClinicalState(patient, pendingExchanges = if (pendingOnly) emptyMap() else null)
        _clinical.value = initial.copy(loading = true)
        clinicalRequest = viewModelScope.launch {
            try {
                val records = readRecords(patient)
                // Solo en «Revisar registros» y para la ficha elegida. También hay tomas
                // pendientes en registros cuyas constantes ya se validaron.
                val counts = if (pendingOnly) records.associate { record ->
                    record.id to readExchanges(record).count { it.status == "PENDING" }
                } else null
                ensureActive()
                _clinical.value = initial.copy(records = records, pendingExchanges = counts)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _clinical.value = initial.copy(error = true)
            }
        }
    }

    fun selectRecord(id: String) {
        val current = _clinical.value ?: return
        if (current.dialog != null || current.referral != null) return
        val record = current.visibleRecords.find { it.id == id } ?: return
        clinicalRequest?.cancel()
        val detail = current.copy(selected = record, exchanges = emptyList(), loading = false, error = false)
        _clinical.value = detail.copy(loading = true)
        clinicalRequest = viewModelScope.launch {
            try {
                val exchanges = readExchanges(record)
                ensureActive()
                _clinical.value = detail.withExchanges(exchanges)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _clinical.value = detail.copy(error = true)
            }
        }
    }

    fun openReview(exchangeId: String?) {
        val current = _clinical.value ?: return
        val record = current.selected ?: return
        if (current.loading || current.error || current.dialog != null || current.referral != null) return
        val exchange = if (exchangeId == null) null else current.exchanges.find {
            it.id == exchangeId && it.dailyRecordId == record.id
        } ?: return
        if ((exchange?.status ?: record.status) != "PENDING") return
        _clinical.value = current.copy(dialog = ReviewDialogState(exchange))
    }

    fun editNotes(notes: String) {
        val current = _clinical.value ?: return
        val dialog = current.dialog ?: return
        if (dialog.step != ReviewStep.EDITING && dialog.step != ReviewStep.ERROR) return
        _clinical.value = current.copy(dialog = dialog.copy(notes = notes, step = ReviewStep.EDITING))
    }

    fun dismissReview() {
        val current = _clinical.value ?: return
        if (current.dialog?.step != ReviewStep.SAVING) _clinical.value = current.copy(dialog = null)
    }

    fun confirmReview() {
        val current = _clinical.value ?: return
        val record = current.selected ?: return
        val dialog = current.dialog ?: return
        if (dialog.step != ReviewStep.EDITING && dialog.step != ReviewStep.ERROR) return
        if (dialog.notes.length > MAX_NURSE_NOTES) return
        _clinical.value = current.copy(dialog = dialog.copy(step = ReviewStep.SAVING))
        clinicalRequest = viewModelScope.launch {
            try {
                val result = validate(record, dialog.exchange, dialog.notes.trim())
                ensureActive()
                val updated = if (dialog.exchange == null) {
                    val saved = record.copy(status = "VALIDATED", review = result.review)
                    current.copy(selected = saved, records = current.records.map {
                        if (it.id == saved.id) saved else it
                    })
                } else {
                    current.withExchanges(current.exchanges.map {
                        if (it.id == dialog.exchange.id) it.copy(status = "VALIDATED", review = result.review)
                        else it
                    })
                }
                val step = if (result.created) ReviewStep.SAVED else ReviewStep.ALREADY_REVIEWED
                _clinical.value = updated.copy(dialog = dialog.copy(step = step))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _clinical.value = current.copy(dialog = dialog.copy(step = ReviewStep.ERROR))
            }
        }
    }

    fun openReferral(exchangeId: String?) {
        val current = _clinical.value ?: return
        val record = current.selected ?: return
        if (current.loading || current.error || current.dialog != null || current.referral != null) return
        val exchange = if (exchangeId == null) null else current.exchanges.find {
            it.id == exchangeId && it.dailyRecordId == record.id &&
                it.patientId == record.patientId && it.patientUid == record.patientUid
        } ?: return
        val source = IncidentSource(record, exchange)
        if (source.incidentId !in current.referredIds) loadTarget(current, ReferralState(source))
    }

    private fun loadTarget(current: ClinicalState, draft: ReferralState) {
        _clinical.value = current.copy(referral = draft.copy(step = ReferralStep.LOADING))
        clinicalRequest = viewModelScope.launch {
            try {
                val target = readTarget(draft.source)
                ensureActive()
                val step = if (target.alreadySent) ReferralStep.ALREADY_SENT else ReferralStep.EDITING
                _clinical.value = current.copy(referral = draft.copy(step = step, nephrologistId = target.nephrologistId))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _clinical.value = current.copy(referral = draft.copy(step = ReferralStep.ERROR))
            }
        }
    }

    fun editReason(reason: String) {
        val current = _clinical.value ?: return
        val draft = current.referral ?: return
        if (draft.step == ReferralStep.EDITING) _clinical.value = current.copy(referral = draft.copy(reason = reason))
    }

    fun confirmReferral() {
        val current = _clinical.value ?: return
        val draft = current.referral ?: return
        // Al reintentar se muestra de nuevo el destinatario, por si se reasignó la ficha.
        if (draft.step == ReferralStep.ERROR || (draft.step == ReferralStep.EDITING && draft.nephrologistId == null)) {
            return loadTarget(current, draft)
        }
        if (draft.step != ReferralStep.EDITING || !validIncidentReason(draft.reason)) return
        val doctor = draft.nephrologistId ?: return
        _clinical.value = current.copy(referral = draft.copy(step = ReferralStep.SAVING))
        clinicalRequest = viewModelScope.launch {
            try {
                val sent = sendIncident(draft.source, doctor, draft.reason)
                ensureActive()
                val step = if (sent) ReferralStep.SENT else ReferralStep.ALREADY_SENT
                _clinical.value = current.copy(referral = draft.copy(step = step))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _clinical.value = current.copy(referral = draft.copy(step = ReferralStep.ERROR))
            }
        }
    }

    fun dismissReferral() {
        val current = _clinical.value ?: return
        val draft = current.referral ?: return
        if (draft.step == ReferralStep.SAVING) return
        clinicalRequest?.cancel()
        val sent = draft.step == ReferralStep.SENT || draft.step == ReferralStep.ALREADY_SENT
        _clinical.value = current.copy(referral = null, referredIds =
            if (sent) current.referredIds + draft.source.incidentId else current.referredIds)
    }

    fun loadIncidents() {
        if (incidentRequest?.isActive == true) return
        _incidents.value = IncidentState(loading = true)
        incidentRequest = viewModelScope.launch {
            try {
                val items = readIncidents()
                ensureActive()
                _incidents.value = IncidentState(items)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _incidents.value = IncidentState(error = true)
            }
        }
    }

    fun clearIncidents() {
        incidentRequest?.cancel()
        incidentRequest = null
        _incidents.value = IncidentState(loading = true)
    }

    fun backToRecords() {
        val current = _clinical.value ?: return
        if (current.dialog != null) return dismissReview()
        if (current.referral != null) return dismissReferral()
        clinicalRequest?.cancel()
        _clinical.value = current.copy(selected = null, exchanges = emptyList(), loading = false, error = false)
    }

    fun clearRecords() {
        clinicalRequest?.cancel()
        _clinical.value = null
    }

    fun clearSession() {
        clearRecords()
        clearIncidents()
        request?.cancel()
        request = null
        _state.value = NurseState.Loading
    }
}
