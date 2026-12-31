package com.example.dialinkapp.screens.patient

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.DailyRecordOption
import com.example.dialinkapp.data.Prescription
import com.example.dialinkapp.repository.ExchangePrescriptionChanged
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

// Aspecto del efluente según FRQ-0003 e IRQ-0003
enum class LiquidAppearance(val label: String) {
    CLEAR("Claro"),
    CLOUDY("Turbio"),
    HEMATIC("Hemático")
}

// Mensajes de error por campo; null significa que el campo es correcto
data class LiquidErrors(
    val exchangeNumber: String? = null,
    val amount: String? = null,
    val appearance: String? = null,
    val dailyRecord: String? = null,
    val interval: String? = null
) {
    val isValid: Boolean
        get() = exchangeNumber == null && amount == null && appearance == null &&
            dailyRecord == null && interval == null
}

// Datos ya validados de un intercambio (IRQ-0003)
data class ExchangeData(
    val exchangeNumber: Long,
    val drainedVolumeMl: Double,
    val appearance: LiquidAppearance,
    val dailyRecordId: String,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val id: String = UUID.randomUUID().toString(),
    val prescriptionVersionId: String? = null
)

sealed class RecordListState {
    object Loading : RecordListState()
    object Error : RecordListState()
    data class Loaded(val records: List<DailyRecordOption>) : RecordListState()
}

// Solo validación de formato: no se aplican umbrales clínicos sin requisitos validados
fun validateLiquid(
    exchangeNumber: Long?,
    amount: String,
    appearance: LiquidAppearance?,
    exchangesPerDay: Long? = null
): LiquidErrors = LiquidErrors(
    exchangeNumber = when {
        exchangeNumber == null || exchangeNumber <= 0 -> "Indica un número de toma entero mayor que cero."
        exchangesPerDay != null && exchangeNumber > exchangesPerDay -> "Elige una toma del 1 al $exchangesPerDay."
        else -> null
    },
    amount = validateDecimalField(amount, "Introduce el volumen drenado"),
    appearance = if (appearance == null) "Selecciona el aspecto del líquido" else null
)

class RecordLiquidViewModel internal constructor(
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val loadRecords: suspend () -> List<DailyRecordOption>,
    private val saveExchange: suspend (ExchangeData) -> Unit
) : ViewModel(scope) {
    // En la app se guarda en Firestore; las pruebas sustituyen esta función por un doble
    constructor() : this(loadRecords = FirestoreRepo()::loadDailyRecords, saveExchange = { exchange ->
        FirestoreRepo().saveExchange(
            id = exchange.id,
            dailyRecordId = exchange.dailyRecordId,
            startedAtMillis = exchange.startedAtMillis,
            endedAtMillis = exchange.endedAtMillis,
            exchangeNumber = exchange.exchangeNumber,
            drainedVolumeMl = exchange.drainedVolumeMl,
            appearance = exchange.appearance.name,
            prescriptionVersionId = exchange.prescriptionVersionId
        )
    })

    private val _errors = MutableLiveData(LiquidErrors())
    val errors: LiveData<LiquidErrors> = _errors

    private val _saveState = MutableLiveData<SaveState>(SaveState.Idle)
    val saveState: LiveData<SaveState> = _saveState

    private val _records = MutableLiveData<RecordListState>()
    val records: LiveData<RecordListState> = _records
    private var pending: ExchangeData? = null

    init {
        reload()
    }

    fun reload() {
        if (_records.value == RecordListState.Loading || _saveState.value == SaveState.Saving) return
        _records.value = RecordListState.Loading
        viewModelScope.launch {
            try {
                _records.value = RecordListState.Loaded(loadRecords())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _records.value = RecordListState.Error
            }
        }
    }

    internal fun save(
        exchangeNumber: Long?, amount: String, appearance: LiquidAppearance?,
        dailyRecordId: String?, startedAtMillis: Long?, endedAtMillis: Long?,
        current: Prescription? = null
    ) {
        // Evita envíos duplicados mientras hay un guardado en curso o ya terminado
        if (_saveState.value == SaveState.Saving || _saveState.value is SaveState.Saved) return

        val options = (_records.value as? RecordListState.Loaded)?.records.orEmpty()
        val record = options.find { it.id == dailyRecordId }
        val applicable = current?.applicableAt(startedAtMillis)
        val limit = applicable?.treatment?.exchangesPerDay?.toLong()
        val result = validateLiquid(exchangeNumber, amount, appearance, limit).copy(
            dailyRecord = if (record == null) "Selecciona un registro de constantes" else null,
            interval = when {
                startedAtMillis == null || endedAtMillis == null -> "Selecciona fechas y horas de inicio y fin válidas"
                endedAtMillis < startedAtMillis -> "El fin no puede ser anterior al inicio. Revisa las fechas."
                else -> null
            }
        )
        _errors.value = result
        if (!result.isValid || exchangeNumber == null || appearance == null ||
            record == null || startedAtMillis == null || endedAtMillis == null
        ) {
            _saveState.value = SaveState.Idle
            return
        }

        val exchange = pending ?: ExchangeData(
            dailyRecordId = record.id,
            startedAtMillis = startedAtMillis,
            endedAtMillis = endedAtMillis,
            exchangeNumber = exchangeNumber,
            drainedVolumeMl = parseDecimal(amount) ?: return,
            appearance = appearance,
            prescriptionVersionId = applicable?.versionId
        )

        pending = exchange
        _saveState.value = SaveState.Saving
        viewModelScope.launch {
            try {
                saveExchange(exchange)
                _saveState.value = SaveState.Saved(exchange.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ExchangePrescriptionChanged) {
                pending = null
                _saveState.value = SaveState.Error(
                    "Ha cambiado la pauta aplicable. Revisa el número de toma antes de reintentar."
                )
            } catch (e: Exception) {
                _saveState.value = SaveState.Error(SAVE_ERROR_MESSAGE)
            }
        }
    }

    // Un guardado confirmado es definitivo para este formulario.
    fun onFormEdited() {
        _errors.value = LiquidErrors()
        if (_saveState.value is SaveState.Error) {
            pending = null
            _saveState.value = SaveState.Idle
        }
    }
}
