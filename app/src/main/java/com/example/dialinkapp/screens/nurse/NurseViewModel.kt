package com.example.dialinkapp.screens.nurse

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.AssignedPatient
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

internal class NurseViewModel(
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val loadPanel: suspend (String) -> Pair<String?, List<AssignedPatient>> =
        FirestoreRepo()::loadNursePanel
) : ViewModel(scope) {
    private val _state = MutableLiveData<NurseState>(NurseState.Loading)
    val state: LiveData<NurseState> = _state
    private var request: Job? = null

    fun loadPatients(uid: String) {
        if (request?.isActive == true) return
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

    fun clearSession() {
        request?.cancel()
        request = null
        _state.value = NurseState.Loading
    }
}
