package com.example.dialinkapp.screens.patient

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.Prescription
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal sealed class CurrentPrescriptionState {
    object Loading : CurrentPrescriptionState()
    object Error : CurrentPrescriptionState()
    data class Loaded(val prescription: Prescription?) : CurrentPrescriptionState()
}

internal class CurrentPrescriptionViewModel(
    private val uid: String,
    private val nursePatientId: String?
) : ViewModel() {
    private val repo = FirestoreRepo()
    private val _state = MutableLiveData<CurrentPrescriptionState>(CurrentPrescriptionState.Loading)
    val state: LiveData<CurrentPrescriptionState> = _state
    private var request: Job? = null

    fun load() {
        if (request?.isActive == true) return
        _state.value = CurrentPrescriptionState.Loading
        request = viewModelScope.launch {
            try {
                val current = repo.readCurrentPrescription(uid, nursePatientId)
                _state.value = CurrentPrescriptionState.Loaded(current)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.value = CurrentPrescriptionState.Error
            }
        }
    }

    fun clearSession() {
        request?.cancel()
        _state.value = CurrentPrescriptionState.Loading
    }
}
