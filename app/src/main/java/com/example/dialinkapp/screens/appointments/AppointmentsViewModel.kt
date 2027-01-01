package com.example.dialinkapp.screens.appointments

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.Appointment
import com.example.dialinkapp.data.AppointmentStatus
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.repository.orderedAppointments
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.*

internal fun Exception.accessDenied() = this is SecurityException ||
    (this is FirebaseFirestoreException && (code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
        code == FirebaseFirestoreException.Code.UNAUTHENTICATED))

internal enum class AppointmentLoad { LOADING, READY, ERROR, DENIED }

internal data class AppointmentsState(
    val load: AppointmentLoad = AppointmentLoad.LOADING,
    val history: Boolean = false,
    val appointments: List<Appointment> = emptyList(),
    val detail: Appointment? = null
) {
    fun visible(now: Long) = appointments.orderedAppointments(now).filter {
        val upcoming = it.status == AppointmentStatus.SCHEDULED && it.details.scheduledAtMillis >= now
        upcoming != history
    }
}

internal class AppointmentsViewModel(
    private val uid: String,
    private val patientId: String?,
    repo: FirestoreRepo,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val list: suspend (String, String?) -> List<Appointment> = repo::loadAppointments,
    private val read: suspend (String, String, String?) -> Appointment? = repo::loadAppointment,
    private val next: suspend (String, String?) -> Appointment? = repo::loadNextAppointment
) : ViewModel(scope) {
    private val _state = MutableLiveData(AppointmentsState())
    val state: LiveData<AppointmentsState> = _state
    private var job: Job? = null

    fun selectFilter(history: Boolean) {
        _state.value = _state.value!!.copy(history = history)
    }

    fun refresh() = load()
    fun openAppointment(id: String) = load(id = id)

    // Inicio del paciente: la próxima cita queda en detail y su ausencia se indica con READY y null.
    fun loadNext() = load(onlyNext = true)

    private fun load(id: String? = null, onlyNext: Boolean = false) {
        clear()
        job = viewModelScope.launch {
            try {
                val rows = if (id == null && !onlyNext) list(uid, patientId) else emptyList()
                val detail = if (onlyNext) next(uid, patientId) else id?.let { read(uid, it, patientId) }
                ensureActive()
                _state.value = _state.value!!.copy(load = AppointmentLoad.READY, appointments = rows, detail = detail)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                _state.value = AppointmentsState(if (e.accessDenied()) AppointmentLoad.DENIED else AppointmentLoad.ERROR,
                    history = _state.value!!.history)
            }
        }
    }

    fun clear() {
        job?.cancel()
        _state.value = AppointmentsState(history = _state.value!!.history)
    }
}
