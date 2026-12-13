package com.example.dialinkapp.screens.patient

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// Aspecto del efluente según FRQ-0003 e IRQ-0003
enum class LiquidAppearance(val label: String) {
    CLEAR("Claro"),
    CLOUDY("Turbio"),
    HEMATIC("Hemático")
}

// Número de toma según IRQ-0003 (1, 2, 3); ampliar si el equipo lo confirma
val EXCHANGE_NUMBERS = listOf(1, 2, 3)

// Mensajes de error por campo; null significa que el campo es correcto
data class LiquidErrors(
    val exchangeNumber: String? = null,
    val amount: String? = null,
    val appearance: String? = null
) {
    val isValid: Boolean
        get() = exchangeNumber == null && amount == null && appearance == null
}

// Datos ya validados de un intercambio (IRQ-0003)
data class ExchangeData(
    val exchangeNumber: Int,
    val drainedVolumeMl: Double,
    val appearance: LiquidAppearance
)

// Solo validación de formato: no se aplican umbrales clínicos sin requisitos validados
fun validateLiquid(
    exchangeNumber: Int?,
    amount: String,
    appearance: LiquidAppearance?
): LiquidErrors = LiquidErrors(
    exchangeNumber = if (exchangeNumber == null) "Selecciona el número de toma" else null,
    amount = validateDecimalField(amount, "Introduce el volumen drenado"),
    appearance = if (appearance == null) "Selecciona el aspecto del líquido" else null
)

class RecordLiquidViewModel internal constructor(
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val saveExchange: suspend (ExchangeData) -> Unit
) : ViewModel(scope) {
    // En la app se guarda en Firestore; las pruebas sustituyen esta función por un doble
    constructor() : this(saveExchange = { exchange ->
        FirestoreRepo().saveExchange(
            exchangeNumber = exchange.exchangeNumber,
            drainedVolumeMl = exchange.drainedVolumeMl,
            appearance = exchange.appearance.name
        )
    })

    private val _errors = MutableLiveData(LiquidErrors())
    val errors: LiveData<LiquidErrors> = _errors

    private val _saveState = MutableLiveData<SaveState>(SaveState.Idle)
    val saveState: LiveData<SaveState> = _saveState

    fun save(exchangeNumber: Int?, amount: String, appearance: LiquidAppearance?) {
        // Evita envíos duplicados mientras hay un guardado en curso o ya terminado
        if (_saveState.value == SaveState.Saving || _saveState.value == SaveState.Saved) return

        val result = validateLiquid(exchangeNumber, amount, appearance)
        _errors.value = result
        if (!result.isValid || exchangeNumber == null || appearance == null) {
            _saveState.value = SaveState.Idle
            return
        }

        val exchange = ExchangeData(
            exchangeNumber = exchangeNumber,
            drainedVolumeMl = parseDecimal(amount) ?: return,
            appearance = appearance
        )

        _saveState.value = SaveState.Saving
        viewModelScope.launch {
            try {
                saveExchange(exchange)
                _saveState.value = SaveState.Saved
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _saveState.value = SaveState.Error(SAVE_ERROR_MESSAGE)
            }
        }
    }

    // Al editar un campo se permite un nuevo envío, salvo si hay uno en curso
    fun onFormEdited() {
        if (_saveState.value != SaveState.Saving) {
            _saveState.value = SaveState.Idle
        }
    }
}
