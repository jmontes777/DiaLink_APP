package com.example.dialinkapp.screens.appointments

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.*
import com.example.dialinkapp.repository.AppointmentResult
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.repository.prepareAppointment
import kotlinx.coroutines.*

internal enum class AppointmentStep { EDIT, REVIEW, SAVING, RETRY, CONFLICT, SAVED, DENIED }

internal data class AppointmentEditorState(
    val step: AppointmentStep = AppointmentStep.EDIT,
    val original: Appointment? = null,
    val form: AppointmentForm = AppointmentForm(),
    val errors: AppointmentErrors = AppointmentErrors(),
    val action: AppointmentAction = AppointmentAction.CREATE,
    val request: AppointmentRequest? = null
)

internal class AppointmentEditorViewModel(
    private val uid: String,
    private val patientId: String,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val save: suspend (String, AppointmentRequest) -> AppointmentResult = FirestoreRepo(uid)::saveAppointment
) : ViewModel(scope) {
    private val _state = MutableLiveData(AppointmentEditorState())
    val state: LiveData<AppointmentEditorState> = _state
    private val current get() = _state.value!!

    fun edit(appointment: Appointment) {
        if (current.step != AppointmentStep.EDIT || appointment.patientId != patientId ||
            appointment.status != AppointmentStatus.SCHEDULED) return
        _state.value = AppointmentEditorState(original = appointment, form = appointment.details.toForm(),
            action = AppointmentAction.UPDATE)
    }

    fun change(form: AppointmentForm) {
        if (current.step != AppointmentStep.EDIT) return
        val errors = if (current.errors == AppointmentErrors()) current.errors
            else form.errors(System.currentTimeMillis(), current.original?.details)
        _state.value = current.copy(form = form, errors = errors)
    }

    fun review(now: Long = System.currentTimeMillis()) {
        if (current.step != AppointmentStep.EDIT) return
        val errors = current.form.errors(now, current.original?.details)
        _state.value = if (errors == AppointmentErrors()) current.copy(step = AppointmentStep.REVIEW)
            else current.copy(errors = errors)
    }

    fun closeAppointment(appointment: Appointment, action: AppointmentAction, now: Long = System.currentTimeMillis()) {
        if (current.step != AppointmentStep.EDIT || appointment.patientId != patientId ||
            appointment.status != AppointmentStatus.SCHEDULED) return
        if (action != AppointmentAction.CANCEL &&
            !(action == AppointmentAction.COMPLETE && appointment.details.scheduledAtMillis <= now)) return
        _state.value = AppointmentEditorState(AppointmentStep.REVIEW, original = appointment, action = action)
    }

    fun dismissReview() {
        if (current.step != AppointmentStep.REVIEW) return
        _state.value = if (current.action == AppointmentAction.CANCEL || current.action == AppointmentAction.COMPLETE)
            AppointmentEditorState() else current.copy(step = AppointmentStep.EDIT)
    }

    fun confirm(now: Long = System.currentTimeMillis()) {
        val state = current
        if (state.step != AppointmentStep.REVIEW) return
        val details = when (state.action) {
            AppointmentAction.CANCEL, AppointmentAction.COMPLETE -> checkNotNull(state.original).details
            else -> {
                val errors = state.form.errors(now, state.original?.details)
                if (errors != AppointmentErrors()) {
                    _state.value = state.copy(step = AppointmentStep.EDIT, errors = errors)
                    return
                }
                checkNotNull(state.form.draft())
            }
        }
        send(prepareAppointment(patientId, state.action, details, state.original))
    }

    fun retry() {
        if (current.step == AppointmentStep.RETRY) send(checkNotNull(current.request))
    }

    private fun send(request: AppointmentRequest) {
        _state.value = current.copy(step = AppointmentStep.SAVING, request = request)
        viewModelScope.launch {
            try {
                val result = save(uid, request)
                ensureActive()
                _state.value = current.copy(step = if (result == AppointmentResult.CONFLICT)
                    AppointmentStep.CONFLICT else AppointmentStep.SAVED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                _state.value = when {
                    e.accessDenied() -> AppointmentEditorState(AppointmentStep.DENIED)
                    e is IllegalArgumentException -> current.copy(step = AppointmentStep.EDIT, request = null,
                        errors = AppointmentErrors(general = "Revisa la fecha y la hora antes de continuar."))
                    else -> current.copy(step = AppointmentStep.RETRY)
                }
            }
        }
    }

    // Solo tras mostrar la revisión actual y recibir una decisión expresa.
    fun resumeDraft(latest: Appointment, now: Long = System.currentTimeMillis()) {
        if (current.step != AppointmentStep.CONFLICT || current.action != AppointmentAction.UPDATE ||
            latest.patientId != patientId || latest.appointmentId != current.original?.appointmentId ||
            latest.status != AppointmentStatus.SCHEDULED || latest.details.scheduledAtMillis <= now) return
        _state.value = current.copy(step = AppointmentStep.EDIT, original = latest, request = null)
    }

    fun denied() {
        _state.value = AppointmentEditorState(AppointmentStep.DENIED)
    }

    override fun onCleared() {
        _state.value = AppointmentEditorState()
    }
}
