package com.example.dialinkapp.screens.patient

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.PatientNotice
import com.example.dialinkapp.screens.appointments.AppointmentLoad
import com.example.dialinkapp.screens.appointments.AppointmentsState
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.*

internal const val NOTIFICATIONS_ROUTE = "Notifications"
internal const val PATIENT_APPOINTMENT_ROUTE = "appointment/{appointmentId}"
private const val PAGE_SIZE = 20

internal enum class Bell { LOADING, EMPTY, PENDING, ERROR }
internal data class Inbox(
    val pending: Boolean = false,
    val limit: Int = PAGE_SIZE,
    val notices: List<PatientNotice> = emptyList(),
    val loading: Boolean = true,
    val error: Boolean = false
) {
    val hasMore get() = notices.size == limit
}

internal data class OpenNotice(val notice: PatientNotice, val failed: Boolean = false)

internal class NotificationsViewModel(
    private val uid: String,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    repo: FirestoreRepo = FirestoreRepo(),
    private val listen: suspend (String, Boolean, Int, (List<PatientNotice>?) -> Unit) -> Unit =
        repo::listenNotifications,
    private val mark: suspend (String, PatientNotice) -> Unit = repo::markNotificationRead
) : ViewModel(scope) {
    private val _bell = MutableLiveData(Bell.LOADING)
    val bell: LiveData<Bell> = _bell
    private val _inbox = MutableLiveData(Inbox())
    val inbox: LiveData<Inbox> = _inbox
    private val screen get() = checkNotNull(_inbox.value)
    private val _opened = MutableLiveData<OpenNotice?>(null)
    val opened: LiveData<OpenNotice?> = _opened

    private var indicator: Job? = null
    private var list: Job? = null
    private var reading: Job? = null

    private fun watch(pending: Boolean, limit: Int, update: (List<PatientNotice>?) -> Unit) =
        viewModelScope.launch {
            try {
                listen(uid, pending, limit) { if (isActive) update(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isActive) update(null)
            }
        }

    fun start() {
        indicator?.cancel()
        _bell.value = Bell.LOADING
        indicator = watch(true, 1) {
            _bell.value = when {
                it == null -> Bell.ERROR
                it.isEmpty() -> Bell.EMPTY
                else -> Bell.PENDING
            }
        }
    }

    fun showInbox() {
        _opened.value = null
        if (_bell.value == Bell.ERROR) start()
        load(screen.pending, screen.limit)
    }

    fun filter(pending: Boolean) = load(pending, PAGE_SIZE)

    fun more() {
        if (screen.hasMore && !screen.loading) load(screen.pending, screen.limit + PAGE_SIZE)
    }

    private fun load(pending: Boolean, limit: Int) {
        list?.cancel()
        val initial = Inbox(pending, limit)
        // Al ampliar la consulta, mantener la posición hasta recibir la lista completa.
        _inbox.value = if (limit > screen.limit) initial.copy(notices = screen.notices) else initial
        list = watch(pending, limit) { result ->
            _inbox.value = initial.copy(notices = result.orEmpty(), loading = false, error = result == null)
        }
    }

    fun hideInbox() {
        list?.cancel()
        list = null
    }

    fun select(notice: PatientNotice): Boolean =
        notice.revisionId == null && selectNotice(notice)

    fun selectAppointment(notice: PatientNotice): String? {
        if (notice.revisionId == null || !selectNotice(notice)) return null
        return PATIENT_APPOINTMENT_ROUTE.replace("{appointmentId}", notice.sourceId)
    }

    private fun selectNotice(notice: PatientNotice): Boolean {
        if (notice !in screen.notices || indicator == null || list == null) return false
        reading?.cancel()
        _opened.value = OpenNotice(notice)
        return true
    }

    fun prescriptionLoaded(state: CurrentPrescriptionState) {
        val selected = _opened.value ?: return
        if (selected.notice.revisionId != null) return
        if ((state as? CurrentPrescriptionState.Loaded)?.prescription != null) markSelected(selected)
    }

    fun appointmentLoaded(state: AppointmentsState) {
        val selected = _opened.value ?: return
        if (selected.notice.revisionId == null || state.load != AppointmentLoad.READY ||
            state.detail?.appointmentId != selected.notice.sourceId) return
        markSelected(selected)
    }

    private fun markSelected(selected: OpenNotice) {
        if (!selected.notice.unread || reading?.isActive == true) return
        val current = selected.copy(failed = false)
        _opened.value = current
        reading = viewModelScope.launch {
            try {
                mark(uid, current.notice)
                if (isActive && _opened.value === current) {
                    _opened.value = OpenNotice(current.notice.copy(unread = false))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isActive && _opened.value === current) _opened.value = current.copy(failed = true)
            }
        }
    }

    fun stop() {
        hideInbox()
        indicator?.cancel()
        indicator = null
        reading?.cancel()
        _opened.value = null
        _inbox.value = Inbox()
        _bell.value = Bell.LOADING
    }
}
