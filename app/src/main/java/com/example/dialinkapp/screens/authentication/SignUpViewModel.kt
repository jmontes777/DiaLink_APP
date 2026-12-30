package com.example.dialinkapp.screens.authentication

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.data.validDocument
import com.example.dialinkapp.data.validEmail
import com.example.dialinkapp.repository.AdmissionError
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal data class SignUpState(
    val loading: Boolean = false,
    val created: Boolean = false,
    val errors: Map<String, String> = emptyMap(),
    val message: String? = null,
    val uncertain: Boolean = false
)

internal class SignUpViewModel : ViewModel() {
    private val _state = MutableLiveData(SignUpState())
    val state: LiveData<SignUpState> = _state
    private val repo = FirestoreRepo()

    fun edit(field: String) {
        val current = checkNotNull(_state.value)
        if (!current.loading && !current.created && !current.uncertain) {
            _state.value = current.copy(errors = current.errors - field, message = null)
        }
    }

    fun activate(identity: String, code: String, password: String, confirmation: String, professional: Boolean = false) {
        val current = checkNotNull(_state.value)
        if (current.loading || current.created || current.uncertain) return
        val errors = activationErrors(identity, code, password, confirmation, professional)
        if (errors.isNotEmpty()) {
            _state.value = SignUpState(errors = errors, message = "Revisa los campos indicados.")
            return
        }
        _state.value = SignUpState(loading = true)
        viewModelScope.launch {
            _state.value = try {
                if (professional) {
                    repo.registerProfessional(identity, code, password)
                } else {
                    repo.redeemCode(identity, code, password)
                }
                SignUpState(created = true)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                when {
                    e is AdmissionError && e.status == 400 -> SignUpState(
                        message = "No se pudo canjear el código. Revisa los datos o inténtalo más tarde."
                    )
                    e is AdmissionError && e.status == 0 -> SignUpState(
                        message = "La activación solo está disponible en el entorno local de pruebas."
                    )
                    else -> SignUpState(uncertain = true, message =
                        "No pudimos confirmar el resultado. Prueba a iniciar sesión con tu correo. " +
                            "Si no puedes entrar, contacta con el hospital antes de repetir el canje.")
                }
            }
        }
    }
}

internal fun activationErrors(
    identity: String, code: String, password: String, confirmation: String, professional: Boolean = false
): Map<String, String> = buildMap {
    if (professional) {
        if (!validEmail(identity)) put("email", "Revisa el correo electrónico.")
    } else if (!validDocument(identity)) {
        put("document", "Comprueba el número y la letra.")
    }
    val normalized = code.replace(Regex("[ -]"), "").uppercase()
    if (!normalized.matches(Regex("[0-9A-HJKMNP-TV-Z]{26}"))) {
        put("code", "Introduce los 26 símbolos del código.")
    }
    if (password.isBlank() || password.codePointCount(0, password.length) !in 12..128) {
        put("password", "Usa de 12 a 128 caracteres, no solo espacios.")
    }
    if (confirmation.isEmpty() || password != confirmation) {
        put("confirmation", "Las contraseñas deben coincidir.")
    }
}
