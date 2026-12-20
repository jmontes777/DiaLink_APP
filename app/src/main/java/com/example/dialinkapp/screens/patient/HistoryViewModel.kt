package com.example.dialinkapp.screens.patient

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// Estado del listado del historial. Una lista vacía se muestra como historial vacío.
sealed class HistoryState {
    object Loading : HistoryState()
    object Error : HistoryState()
    data class Loaded(val records: List<DailyRecord>) : HistoryState()
}

// Estado del detalle de un registro de constantes con sus tomas.
sealed class HistoryDetailState {
    object Loading : HistoryDetailState()
    object Error : HistoryDetailState()
    object NotFound : HistoryDetailState()
    data class Loaded(val record: DailyRecord, val exchanges: List<Exchange>) : HistoryDetailState()
}

// Periodo de las gráficas de evolución. null en days significa todo el historial.
enum class EvolutionPeriod(val label: String, val days: Int?) {
    WEEK("Últimos 7 días", 7),
    MONTH("Últimos 30 días", 30),
    ALL("Todo el historial", null)
}

// El historial es solo de lectura: este ViewModel no recibe ninguna función de guardado.
class HistoryViewModel internal constructor(
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val loadRecords: suspend () -> List<DailyRecord>,
    private val loadExchanges: suspend (String) -> List<Exchange>
) : ViewModel(scope) {
    // En la app se lee de Firestore; las pruebas sustituyen estas funciones por dobles
    constructor() : this(
        loadRecords = { FirestoreRepo().loadPatientDailyRecords() },
        loadExchanges = { id -> FirestoreRepo().loadPatientExchanges(id) }
    )

    private val _history = MutableLiveData<HistoryState>(HistoryState.Loading)
    val history: LiveData<HistoryState> = _history

    private val _detail = MutableLiveData<HistoryDetailState>(HistoryDetailState.Loading)
    val detail: LiveData<HistoryDetailState> = _detail

    // Las gráficas usan los mismos registros del listado; solo cambia el periodo mostrado.
    private val _period = MutableLiveData(EvolutionPeriod.MONTH)
    val period: LiveData<EvolutionPeriod> = _period

    fun selectPeriod(period: EvolutionPeriod) {
        _period.value = period
    }

    // Evita que una respuesta antigua sustituya a la de una carga posterior.
    private var historyRequest = 0
    private var detailRequest = 0

    // Carga o actualiza el listado (botón «Actualizar» y «Reintentar»).
    fun loadHistory() {
        val request = ++historyRequest
        _history.value = HistoryState.Loading
        viewModelScope.launch {
            try {
                val records = loadRecords()
                if (request == historyRequest) _history.value = HistoryState.Loaded(records)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (request == historyRequest) _history.value = HistoryState.Error
            }
        }
    }

    // Carga un registro propio por su identificador y sus tomas vinculadas por dailyRecordId.
    fun loadDetail(dailyRecordId: String?) {
        val request = ++detailRequest
        if (dailyRecordId.isNullOrBlank()) {
            _detail.value = HistoryDetailState.NotFound
            return
        }
        _detail.value = HistoryDetailState.Loading
        viewModelScope.launch {
            try {
                // Se vuelve a leer del servidor para mostrar revisiones recientes.
                val record = loadRecords().find { it.id == dailyRecordId }
                val result = if (record == null) HistoryDetailState.NotFound
                    else HistoryDetailState.Loaded(record, loadExchanges(record.id))
                if (request == detailRequest) _detail.value = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (request == detailRequest) _detail.value = HistoryDetailState.Error
            }
        }
    }
}
