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
import java.util.UUID

// Estado del orificio de salida del catéter (FRQ-0002)
enum class OrificeStatus(val label: String) {
    GOOD("Bien"),
    MEDIUM("Regular"),
    BAD("Mal")
}

// Estado del guardado en Firestore, común a los formularios del paciente
sealed class SaveState {
    object Idle : SaveState()
    object Saving : SaveState()
    data class Saved(val id: String) : SaveState()
    data class Error(val message: String) : SaveState()
}

// Mensaje genérico: no se muestran detalles técnicos ni datos clínicos
const val SAVE_ERROR_MESSAGE =
    "No se ha confirmado el guardado. Reintenta sin cambiar los datos para comprobar el envío."

// Mensajes de error por campo; null significa que el campo es correcto
data class VitalSignsErrors(
    val weight: String? = null,
    val systolic: String? = null,
    val diastolic: String? = null,
    val measurement: String? = null,
    val orifice: String? = null
) {
    val isValid: Boolean
        get() = measurement == null && weight == null && systolic == null && diastolic == null && orifice == null
}

// Datos ya validados del registro diario (IRQ-0002)
data class DailyRecordData(
    val weightKg: Double,
    val systolic: Int,
    val diastolic: Int,
    val orificeStatus: OrificeStatus,
    val notes: String?,
    val id: String = UUID.randomUUID().toString(),
    val recordedAtMillis: Long
)

// Convierte texto a número admitiendo la coma decimal española
fun parseDecimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

// Validación técnica del formato. No aplica límites clínicos: no hay requisitos validados para ellos
fun validateDecimalField(text: String, emptyMessage: String): String? {
    if (text.isBlank()) return emptyMessage
    val value = parseDecimal(text) ?: return "Introduce un número válido, por ejemplo 72,5"
    return if (value > 0) null else "El valor debe ser mayor que 0"
}

fun validateWholeNumberField(text: String, emptyMessage: String): String? {
    if (text.isBlank()) return emptyMessage
    val value = text.trim().toIntOrNull() ?: return "Introduce un número entero, por ejemplo 120"
    return if (value > 0) null else "El valor debe ser mayor que 0"
}

fun validateVitalSigns(
    weight: String,
    systolic: String,
    diastolic: String,
    orifice: OrificeStatus?
): VitalSignsErrors = VitalSignsErrors(
    weight = validateDecimalField(weight, "Introduce tu peso"),
    systolic = validateWholeNumberField(systolic, "Introduce la tensión sistólica"),
    diastolic = validateWholeNumberField(diastolic, "Introduce la tensión diastólica"),
    orifice = if (orifice == null) "Selecciona el estado del orificio" else null
)

class RecordVitalSignsViewModel internal constructor(
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val saveRecord: suspend (DailyRecordData) -> Unit
) : ViewModel(scope) {
    // En la app se guarda en Firestore; las pruebas sustituyen esta función por un doble
    constructor() : this(saveRecord = { record ->
        FirestoreRepo().saveDailyRecord(
            id = record.id,
            recordedAtMillis = record.recordedAtMillis,
            weightKg = record.weightKg,
            systolic = record.systolic,
            diastolic = record.diastolic,
            orificeStatus = record.orificeStatus.name,
            notes = record.notes
        )
    })

    private val _errors = MutableLiveData(VitalSignsErrors())
    val errors: LiveData<VitalSignsErrors> = _errors

    private val _saveState = MutableLiveData<SaveState>(SaveState.Idle)
    val saveState: LiveData<SaveState> = _saveState

    private var pending: DailyRecordData? = null

    fun save(weight: String, systolic: String, diastolic: String, orifice: OrificeStatus?,
             notes: String, recordedAtMillis: Long?) {
        // Evita envíos duplicados mientras hay un guardado en curso o ya terminado
        if (_saveState.value == SaveState.Saving || _saveState.value is SaveState.Saved) return

        val result = validateVitalSigns(weight, systolic, diastolic, orifice).copy(
            measurement = when {
                recordedAtMillis == null -> "Selecciona la fecha y la hora de la medición"
                recordedAtMillis > System.currentTimeMillis() -> "La medición no puede ser futura"
                else -> null
            }
        )
        _errors.value = result
        if (!result.isValid || recordedAtMillis == null || orifice == null) {
            _saveState.value = SaveState.Idle
            return
        }

        val record = pending ?: DailyRecordData(
            weightKg = parseDecimal(weight) ?: return,
            systolic = systolic.trim().toInt(),
            diastolic = diastolic.trim().toInt(),
            orificeStatus = orifice,
            recordedAtMillis = recordedAtMillis,
            notes = notes.trim().ifBlank { null }
        )

        pending = record
        _saveState.value = SaveState.Saving
        viewModelScope.launch {
            try {
                saveRecord(record)
                _saveState.value = SaveState.Saved(record.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _saveState.value = SaveState.Error(SAVE_ERROR_MESSAGE)
            }
        }
    }

    // Un guardado confirmado es definitivo para este formulario.
    fun onFormEdited() {
        if (_saveState.value is SaveState.Error) {
            pending = null
            _saveState.value = SaveState.Idle
        }
    }
}
