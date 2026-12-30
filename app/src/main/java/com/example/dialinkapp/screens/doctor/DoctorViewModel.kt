package com.example.dialinkapp.screens.doctor

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.data.Incident
import com.example.dialinkapp.data.ResolutionResult
import com.example.dialinkapp.data.validIncidentReason
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.screens.nurse.IncidentState
import com.example.dialinkapp.screens.nurse.NurseState
import com.example.dialinkapp.screens.nurse.sortPatients
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal enum class ResolutionStep { EDITING, CONFIRMING, SAVING, ERROR, SAVED, ALREADY_RESOLVED }

internal data class ResolutionDialogState(
    val notes: String = "",
    val step: ResolutionStep = ResolutionStep.EDITING
)

internal data class DoctorReport(
    val patient: AssignedPatient,
    val incident: Incident? = null,
    val records: List<DailyRecord> = emptyList(),
    val selected: DailyRecord? = null,
    val exchanges: List<Exchange> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false,
    val dialog: ResolutionDialogState? = null
)

internal class DoctorViewModel(
    uid: String,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    repo: FirestoreRepo = FirestoreRepo(uid),
    private val readPanel: suspend () -> Pair<String?, List<AssignedPatient>> = repo::loadDoctorPanel,
    private val readIncidents: suspend () -> List<Incident> = repo::loadAssignedIncidents,
    private val readRecords: suspend (AssignedPatient) -> List<DailyRecord> = repo::loadAssignedDailyRecords,
    private val readExchanges: suspend (DailyRecord) -> List<Exchange> = repo::loadAssignedExchanges,
    private val saveResolution: suspend (Incident, String) -> ResolutionResult = repo::resolveIncident
) : ViewModel(scope) {
    private val _panel = MutableLiveData<NurseState>(NurseState.Loading)
    val panel: LiveData<NurseState> = _panel
    private val _incidents = MutableLiveData(IncidentState(loading = true))
    val incidents: LiveData<IncidentState> = _incidents
    private val _report = MutableLiveData<DoctorReport?>()
    val report: LiveData<DoctorReport?> = _report
    private var panelJob: Job? = null
    private var incidentJob: Job? = null
    private var reportJob: Job? = null

    fun loadPanel() {
        if (panelJob?.isActive == true) return
        _panel.value = NurseState.Loading
        panelJob = viewModelScope.launch {
            try {
                val (name, patients) = readPanel()
                ensureActive()
                _panel.value = NurseState.Loaded(name, sortPatients(patients))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _panel.value = NurseState.Error
            }
        }
    }

    fun search(query: String) {
        val state = _panel.value as? NurseState.Loaded ?: return
        _panel.value = state.copy(query = query)
    }

    fun loadIncidents() {
        if (incidentJob?.isActive == true) return
        _incidents.value = IncidentState(loading = true)
        incidentJob = viewModelScope.launch {
            try {
                val items = readIncidents()
                ensureActive()
                // FirestoreRepo ya combina las fichas por fecha descendente.
                _incidents.value = IncidentState(items)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _incidents.value = IncidentState(error = true)
            }
        }
    }

    fun openPatient(id: String) {
        val patient = (_panel.value as? NurseState.Loaded)?.patients?.singleOrNull { it.id == id }
        loadReport(patient?.let { DoctorReport(it) })
    }

    fun openIncident(id: String) {
        val item = _incidents.value?.incidents?.singleOrNull { it.id == id }
        loadReport(item?.let { DoctorReport(it.patient, it) })
    }

    fun openResolution() {
        val report = _report.value ?: return
        if (report.loading || report.error || report.selected == null || report.dialog != null) return
        if (report.incident?.status != "OPEN" || report.incident.resolution != null) return
        _report.value = report.copy(dialog = ResolutionDialogState())
    }

    fun editResolution(notes: String) {
        val report = _report.value ?: return
        val draft = report.dialog ?: return
        if (draft.step == ResolutionStep.EDITING) _report.value = report.copy(dialog = draft.copy(notes = notes))
    }

    fun dismissResolution() {
        val report = _report.value ?: return
        val draft = report.dialog ?: return
        if (draft.step == ResolutionStep.SAVING) return
        val edit = draft.step == ResolutionStep.CONFIRMING || draft.step == ResolutionStep.ERROR
        _report.value = report.copy(dialog = if (edit) draft.copy(step = ResolutionStep.EDITING) else null)
    }

    fun confirmResolution() {
        val report = _report.value ?: return
        val incident = report.incident ?: return
        val draft = report.dialog ?: return
        if (incident.status != "OPEN" || !validIncidentReason(draft.notes)) return
        if (draft.step == ResolutionStep.EDITING) {
            _report.value = report.copy(dialog = draft.copy(step = ResolutionStep.CONFIRMING))
            return
        }
        if (draft.step != ResolutionStep.CONFIRMING && draft.step != ResolutionStep.ERROR) return
        _report.value = report.copy(dialog = draft.copy(step = ResolutionStep.SAVING))
        reportJob = viewModelScope.launch {
            try {
                val result = saveResolution(incident, draft.notes)
                ensureActive()
                val saved = incident.copy(status = "RESOLVED", resolution = result.resolution)
                val state = _incidents.value
                if (state != null) {
                    _incidents.value = state.copy(incidents = state.incidents.map { if (it.id == saved.id) saved else it })
                }
                val step = if (result.created) ResolutionStep.SAVED else ResolutionStep.ALREADY_RESOLVED
                _report.value = report.copy(incident = saved, dialog = ResolutionDialogState(step = step))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _report.value = report.copy(dialog = draft.copy(step = ResolutionStep.ERROR))
            }
        }
    }

    fun selectRecord(id: String) {
        val current = _report.value ?: return
        if (current.incident != null || current.loading) return
        val record = current.records.singleOrNull { it.id == id } ?: return
        loadReport(current.copy(selected = record, exchanges = emptyList()))
    }

    fun backToRecords() {
        val current = _report.value ?: return
        if (current.incident != null) return
        reportJob?.cancel()
        _report.value = DoctorReport(current.patient, records = current.records)
    }

    fun retry() = loadReport(_report.value)

    private fun loadReport(target: DoctorReport?) {
        reportJob?.cancel()
        _report.value = target?.copy(loading = true, error = false)
        if (target == null) return
        reportJob = viewModelScope.launch {
            try {
                val patient = target.patient
                val incident = target.incident
                val records = if (target.selected == null) readRecords(patient) else target.records
                check(records.all { it.patientId == patient.id && it.patientUid == patient.uid })
                val record = if (incident == null) target.selected else {
                    check(incident.id == "${incident.sourceType}_${incident.sourceId}")
                    check(incident.sourceType == "EXCHANGE" ||
                        (incident.sourceType == "DAILY_RECORD" && incident.sourceId == incident.dailyRecordId))
                    records.single { it.id == incident.dailyRecordId }
                }
                val exchanges = if (record == null || incident?.sourceType == "DAILY_RECORD") {
                    emptyList()
                } else {
                    ensureActive()
                    val items = readExchanges(record)
                    check(items.all {
                        it.dailyRecordId == record.id && it.patientId == patient.id && it.patientUid == patient.uid
                    })
                    if (incident == null) items else listOf(items.single { it.id == incident.sourceId })
                }
                ensureActive()
                _report.value = DoctorReport(patient, incident, if (incident == null) records else emptyList(),
                    record, exchanges)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _report.value = target.copy(loading = false, error = true)
            }
        }
    }

    fun clearSession() {
        panelJob?.cancel()
        incidentJob?.cancel()
        reportJob?.cancel()
        _panel.value = NurseState.Loading
        _incidents.value = IncidentState(loading = true)
        _report.value = null
    }
}
