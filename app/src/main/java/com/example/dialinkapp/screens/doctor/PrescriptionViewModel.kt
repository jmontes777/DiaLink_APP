package com.example.dialinkapp.screens.doctor

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.Prescription
import com.example.dialinkapp.data.PrescriptionForm
import com.example.dialinkapp.data.Publication
import com.example.dialinkapp.data.PublicationResult
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.*
import java.util.UUID

internal enum class PrescriptionPage { CURRENT, FORM, SUMMARY, CONFLICT, HISTORY, DETAIL }

internal data class PrescriptionState(
    val page: PrescriptionPage = PrescriptionPage.CURRENT,
    val current: Prescription? = null,
    val history: List<Prescription> = emptyList(),
    val selected: Prescription? = null,
    val form: PrescriptionForm = PrescriptionForm(),
    val errors: Map<String, String> = emptyMap(),
    val request: Publication? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val notice: String? = null
)

// Una entrada de navegación corresponde a una única ficha y sesión.
internal class PrescriptionViewModel(
    uid: String,
    private val patientId: String,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    repo: FirestoreRepo = FirestoreRepo(uid),
    private val readCurrent: suspend (String) -> Prescription? = repo::loadPrescription,
    private val readHistory: suspend (String) -> List<Prescription> = repo::loadPrescriptionHistory,
    private val publish: suspend (String, Publication) -> PublicationResult = repo::publishPrescription
) : ViewModel(scope) {
    private val _state = MutableLiveData(PrescriptionState())
    val state: LiveData<PrescriptionState> = _state
    private val screen get() = checkNotNull(_state.value)

    init { refresh() }

    fun refresh() = load(PrescriptionPage.CURRENT)

    fun history() = load(PrescriptionPage.HISTORY)

    private fun load(page: PrescriptionPage) {
        if (screen.loading) return
        _state.value = PrescriptionState(page, loading = true)
        viewModelScope.launch {
            try {
                val result = if (page == PrescriptionPage.HISTORY)
                    PrescriptionState(page, history = readHistory(patientId))
                else PrescriptionState(current = readCurrent(patientId))
                ensureActive()
                _state.value = result
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _state.value = PrescriptionState(page, error = "No se pudo consultar la pauta. Comprueba la conexión y tus permisos.")
            }
        }
    }

    fun detail(version: Prescription) {
        if (screen.page == PrescriptionPage.HISTORY && version in screen.history)
            _state.value = screen.copy(page = PrescriptionPage.DETAIL, selected = version)
    }

    fun startForm() {
        if (screen.loading || screen.error != null || screen.page != PrescriptionPage.CURRENT) return
        _state.value = screen.copy(page = PrescriptionPage.FORM, notice = null,
            form = screen.current?.treatment ?: PrescriptionForm())
    }

    fun edit(form: PrescriptionForm) {
        if (screen.page != PrescriptionPage.FORM) return
        val errors = if (screen.errors.isEmpty()) emptyMap() else form.errors()
        _state.value = screen.copy(form = form, errors = errors, error = null)
    }

    fun review() {
        if (screen.page != PrescriptionPage.FORM) return
        val errors = screen.form.errors()
        if (errors.isNotEmpty()) {
            _state.value = screen.copy(errors = errors)
            return
        }
        val treatment = PrescriptionForm.fromFields(screen.form.fields())
        if (treatment == screen.current?.treatment) {
            _state.value = screen.copy(error = "La pauta no ha cambiado.")
            return
        }
        val request = screen.request?.takeIf { it.treatment == treatment }
            ?: Publication(UUID.randomUUID().toString(), screen.current?.versionId, treatment)
        _state.value = screen.copy(page = PrescriptionPage.SUMMARY, request = request, error = null)
    }

    fun confirm() {
        val old = screen
        if (old.loading || old.page != PrescriptionPage.SUMMARY) return
        val request = checkNotNull(old.request)
        _state.value = old.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                val result = publish(patientId, request)
                ensureActive()
                _state.value = when {
                    result.conflict -> old.copy(page = PrescriptionPage.CONFLICT,
                        current = result.current, request = null, error = null)
                    else -> PrescriptionState(current = result.current,
                        notice = if (result.current.versionId == request.versionId) "Pauta publicada."
                        else "La publicación se confirmó. Ya hay una pauta posterior.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _state.value = old.copy(error = "No se pudo confirmar la publicación. Comprueba la conexión y tus permisos. Al reintentar se verificará el mismo envío.")
            }
        }
    }

    fun back() {
        if (screen.loading) return
        when (screen.page) {
            PrescriptionPage.SUMMARY, PrescriptionPage.CONFLICT ->
                _state.value = screen.copy(page = PrescriptionPage.FORM, error = null)
            PrescriptionPage.DETAIL ->
                _state.value = screen.copy(page = PrescriptionPage.HISTORY, selected = null)
            PrescriptionPage.FORM, PrescriptionPage.HISTORY -> refresh()
            PrescriptionPage.CURRENT -> Unit
        }
    }

    fun clearSession() {
        viewModelScope.cancel()
        _state.value = PrescriptionState()
    }
}
