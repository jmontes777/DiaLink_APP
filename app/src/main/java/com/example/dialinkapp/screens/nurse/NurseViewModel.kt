package com.example.dialinkapp.screens.nurse

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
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

private fun sortPatients(patients: List<AssignedPatient>): List<AssignedPatient> {
    val spanish = Collator.getInstance(Locale.forLanguageTag("es-ES")).apply { strength = Collator.PRIMARY }
    return patients.sortedWith(compareBy<AssignedPatient, String>(spanish) { it.surname }
        .thenBy(spanish) { it.name }.thenBy { it.id })
}

internal data class ClinicalState(
    val patient: AssignedPatient,
    val records: List<DailyRecord> = emptyList(),
    val selected: DailyRecord? = null,
    val exchanges: List<Exchange> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false
)

internal class NurseViewModel(
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val readRecords: suspend (AssignedPatient) -> List<DailyRecord> =
        FirestoreRepo()::loadAssignedDailyRecords,
    private val readExchanges: suspend (DailyRecord) -> List<Exchange> =
        FirestoreRepo()::loadAssignedExchanges,
    private val loadPanel: suspend (String) -> Pair<String?, List<AssignedPatient>> =
        FirestoreRepo()::loadNursePanel
) : ViewModel(scope) {
    private val _state = MutableLiveData<NurseState>(NurseState.Loading)
    val state: LiveData<NurseState> = _state
    private var request: Job? = null
    private val _clinical = MutableLiveData<ClinicalState?>()
    val clinical: LiveData<ClinicalState?> = _clinical
    private var clinicalRequest: Job? = null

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

    fun loadRecords(patientId: String?) {
        clearRecords()
        val panel = _state.value as? NurseState.Loaded ?: return
        val patient = panel.patients.find { it.id == patientId } ?: return
        val initial = ClinicalState(patient)
        _clinical.value = initial.copy(loading = true)
        clinicalRequest = viewModelScope.launch {
            try {
                val records = readRecords(patient)
                ensureActive()
                _clinical.value = initial.copy(records = records)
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
        val record = current.records.find { it.id == id } ?: return
        clinicalRequest?.cancel()
        val detail = ClinicalState(current.patient, current.records, selected = record)
        _clinical.value = detail.copy(loading = true)
        clinicalRequest = viewModelScope.launch {
            try {
                val exchanges = readExchanges(record)
                ensureActive()
                _clinical.value = detail.copy(exchanges = exchanges)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _clinical.value = detail.copy(error = true)
            }
        }
    }

    fun backToRecords() {
        clinicalRequest?.cancel()
        val current = _clinical.value ?: return
        _clinical.value = ClinicalState(current.patient, current.records)
    }

    fun clearRecords() {
        clinicalRequest?.cancel()
        _clinical.value = null
    }

    fun clearSession() {
        clearRecords()
        request?.cancel()
        request = null
        _state.value = NurseState.Loading
    }
}
