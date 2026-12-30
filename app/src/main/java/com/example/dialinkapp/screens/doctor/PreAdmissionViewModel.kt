package com.example.dialinkapp.screens.doctor

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.*
import com.example.dialinkapp.repository.AdmissionError
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

internal data class AdmissionState(
    val loading: Boolean = false,
    val form: AdmissionForm = AdmissionForm(),
    val nurses: List<NurseOption> = emptyList(),
    val patients: List<PendingPatient> = emptyList(),
    val error: String? = null,
    val receipt: AdmissionReceipt? = null,
    val alreadySaved: Boolean = false
)

// Cada entrada de navegación mantiene su propio formulario y se descarta al volver.
internal class PreAdmissionViewModel(uid: String, private val pending: Boolean) : ViewModel() {
    private val repo = FirestoreRepo(uid)
    private val current = MutableLiveData(AdmissionState())
    val state: LiveData<AdmissionState> = current
    private var requestId: String? = null
    private var target: PendingPatient? = null

    init { refresh() }

    fun edit(form: AdmissionForm) {
        val old = checkNotNull(current.value)
        if (old.loading || old.form == form) return
        requestId = null
        current.value = old.copy(form = form, error = null)
    }

    fun refresh() = runRequest { old ->
        if (pending) {
            old.copy(patients = repo.listPendingPatients())
        } else {
            val nurses = repo.listNurses()
            val selected = nurses.find { it.id == old.form.nurse?.id }
            if (selected == null) requestId = null
            old.copy(nurses = nurses, form = old.form.copy(nurse = selected))
        }
    }

    fun confirm(patient: PendingPatient?) = runRequest { old ->
        // El reintento conserva el UUID mientras no cambien los datos o la versión.
        if (target != patient || requestId == null) {
            target = patient
            requestId = UUID.randomUUID().toString()
        }
        val id = checkNotNull(requestId)
        val receipt = if (pending) {
            check(patient != null && patient in old.patients && patient.canRegenerate)
            repo.regenerateCode(patient, id)
        } else {
            check(old.form.errors().isEmpty() && old.form.nurse in old.nurses)
            repo.createPreAdmission(old.form, id)
        }
        AdmissionState(receipt = receipt)
    }

    private fun runRequest(action: suspend (AdmissionState) -> AdmissionState) {
        val old = checkNotNull(current.value).copy(error = null)
        if (old.loading || old.receipt != null || old.alreadySaved) return
        current.value = old.copy(loading = true)
        viewModelScope.launch {
            try {
                current.value = action(old)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = (e as? AdmissionError)?.status
                val message = when (status) {
                    0 -> "La prealta solo está disponible en el entorno local de pruebas."
                    400 -> "Revisa los datos y actualiza la lista de enfermería."
                    401, 403 -> "No tienes acceso. Comprueba tu sesión y la asignación."
                    409 -> if (pending) "La ficha ha cambiado. Actualiza el listado."
                        else "El documento o correo ya está registrado. Comprueba las fichas pendientes."
                    429 -> "Se alcanzaron las tres regeneraciones en una hora. Espera para volver a intentarlo."
                    else -> "No se pudo confirmar la operación. Comprueba la conexión y vuelve a intentarlo."
                }
                current.value = when {
                    status == 200 -> AdmissionState(alreadySaved = true)
                    pending && status in listOf(401, 403, 409) -> AdmissionState(error = message)
                    status == 401 || status == 403 -> old.copy(nurses = emptyList(), error = message)
                    else -> old.copy(error = message)
                }
            }
        }
    }
}
