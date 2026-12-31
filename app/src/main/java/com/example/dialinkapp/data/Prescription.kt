package com.example.dialinkapp.data

import java.math.BigDecimal

internal data class Prescription(
    val versionId: String,
    val previousVersionId: String?,
    val createdBy: String,
    val effectiveAtMillis: Long,
    val treatment: PrescriptionForm,
    val hasSubMillisecondPrecision: Boolean = false
) {
    // Un inicio expresado en milisegundos no debe adelantar la vigencia del servidor.
    fun applicableAt(start: Long?, now: Long = System.currentTimeMillis()): Prescription? =
        takeIf {
            start != null && start <= now &&
                (start > effectiveAtMillis || start == effectiveAtMillis && !hasSubMillisecondPrecision)
        }
}

internal data class PrescriptionNotice(
    val sourceId: String,
    val createdAtMillis: Long,
    val isNewPrescription: Boolean,
    val unread: Boolean
)

internal data class Publication(
    val versionId: String,
    val previousVersionId: String?,
    val treatment: PrescriptionForm
) {
    val noticeId get() = "prescription_$versionId"

    fun noticeFields(patientId: String, createdAt: Any) = mapOf(
        "type" to if (previousVersionId == null) "PRESCRIPTION_CREATED" else "PRESCRIPTION_UPDATED",
        "patientId" to patientId,
        "sourceId" to versionId,
        "createdAt" to createdAt,
        "readAt" to null
    )
}

internal data class PublicationResult(val current: Prescription, val conflict: Boolean)

private val decimalFormat = Regex("""(?:[0-9]+(?:[.,][0-9]+)?|[.,][0-9]+)""")
private val visibleText = Regex("""[^\s\p{Z}\p{C}]""")

// Conservar los enteros de Firestore sin redondearlos al pasar por Double.
private fun String.positiveNumber(): Number? {
    val text = trim().replace(',', '.')
    if (!decimalFormat.matches(text)) return null
    text.toLongOrNull()?.let { return it.takeIf { it > 0 } }
    return text.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
}

private fun Number.displayNumber(): String = when (this) {
    is Long -> toString()
    is Double -> BigDecimal.valueOf(this).stripTrailingZeros().toPlainString().replace('.', ',')
    else -> error("Tipo numérico inesperado")
}

internal data class PrescriptionForm(
    val exchangesPerDay: String = "",
    val infusionVolumeMl: String = "",
    val solutionType: String = "",
    val dwellHours: String = "",
    val catheterCare: String = "",
    val diet: String = "",
    val physicalActivity: String = ""
) {
    fun errors() = buildMap {
        if ((exchangesPerDay.trim().toLongOrNull() ?: 0L) <= 0)
            put("exchangesPerDay", "Indica un número entero mayor que cero.")
        if (infusionVolumeMl.positiveNumber() == null)
            put("infusionVolumeMl", "Indica un volumen en mL mayor que cero.")
        if (!visibleText.containsMatchIn(solutionType))
            put("solutionType", "Escribe el tipo de solución.")
        if (dwellHours.positiveNumber() == null)
            put("dwellHours", "Indica una duración en horas mayor que cero.")
    }

    fun fields(): Map<String, Any> {
        require(errors().isEmpty())
        return buildMap {
            put("exchangesPerDay", exchangesPerDay.trim().toLong())
            put("infusionVolumeMl", checkNotNull(infusionVolumeMl.positiveNumber()))
            put("solutionType", solutionType.trim())
            put("dwellHours", checkNotNull(dwellHours.positiveNumber()))
            if (catheterCare.isNotBlank()) put("catheterCare", catheterCare.trim())
            if (diet.isNotBlank()) put("diet", diet.trim())
            if (physicalActivity.isNotBlank()) put("physicalActivity", physicalActivity.trim())
        }
    }

    companion object {
        // El resumen y la lectura del servidor usan las mismas unidades y formato.
        fun fromFields(data: Map<String, Any>): PrescriptionForm {
            fun optional(key: String) = if (key in data) data[key] as String else ""
            return PrescriptionForm(
                (data["exchangesPerDay"] as Long).toString(),
                (data["infusionVolumeMl"] as Number).displayNumber(),
                data["solutionType"] as String,
                (data["dwellHours"] as Number).displayNumber(),
                optional("catheterCare"), optional("diet"), optional("physicalActivity")
            ).also { check(it.errors().isEmpty()) }
        }
    }
}
