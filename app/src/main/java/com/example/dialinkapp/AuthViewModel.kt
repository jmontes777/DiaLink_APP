package com.example.dialinkapp

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.repository.ActivationStatus
import com.example.dialinkapp.repository.AdmissionError
import com.example.dialinkapp.repository.FirestoreRepo
import kotlinx.coroutines.delay
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class AuthViewModel internal constructor(
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val openSession: () -> AuthSession?
) : ViewModel(scope) {
    constructor() : this(openSession = ::openFirebaseSession)

    private val _authState = MutableLiveData<AuthState>(AuthState.Loading)
    val authState: LiveData<AuthState> = _authState

    private var requestId = 0L
    private var resendBlocked = false
    private var signInPending = false

    init {
        checkSession()
    }

    private fun checkSession() {
        val session = openSession()
        val uid = session?.uid
        when {
            session == null -> _authState.value = AuthState.Error(SERVICE_UNAVAILABLE)
            uid.isNullOrBlank() -> _authState.value = AuthState.Unauthenticated
            else -> {
                val request = ++requestId
                viewModelScope.launch { verifyProfile(session, uid, request) }
            }
        }
    }

    fun login(email: String, password: String) {
        if (signInPending || _authState.value == AuthState.Loading ||
            _authState.value is AuthState.Authenticated || _authState.value is AuthState.PendingVerification
        ) return

        if (email.isBlank() || password.isBlank()) {
            _authState.value = AuthState.Error("Introduce tu correo electrónico y contraseña.")
            return
        }

        val session = openSession()
        if (session == null) {
            _authState.value = AuthState.Error(SERVICE_UNAVAILABLE)
            return
        }

        val request = ++requestId
        signInPending = true
        _authState.value = AuthState.Loading
        viewModelScope.launch {
            val uid = signIn(session, email.trim(), password, request)
            if (request != requestId) return@launch

            if (uid.isNullOrBlank() || session.uid != uid) {
                denyAccess(session, "No se ha podido iniciar sesión. Revisa tus datos e inténtalo de nuevo.")
            } else {
                verifyProfile(session, uid, request)
            }
        }
    }

    private suspend fun signIn(
        session: AuthSession, email: String, password: String, request: Long
    ): String? = withContext(NonCancellable) {
        // Firebase puede completar el acceso aunque se cancele la corrutina que lo inició.
        try {
            session.signIn(email, password)
        } catch (_: Exception) {
            null
        } finally {
            if (request != requestId) closeSession(session)
            signInPending = false
        }
    }

    private suspend fun verifyProfile(session: AuthSession, uid: String, request: Long) {
        try {
            val profile = session.readVerifiedProfile(uid)
            if (request != requestId) return
            check(session.uid == uid)
            if (profile != null) {
                authorize(uid, profile)
                return
            }
            // Solo la ausencia confirmada por el servidor permite consultar la activación.
            val status = session.activationStatus(uid)
            if (request != requestId) return
            check(session.uid == uid)
            if (status == ActivationStatus.COMPLETED) {
                confirmActivation(session, uid, request)
            } else {
                _authState.value = AuthState.PendingVerification(
                    uid, verified = status == ActivationStatus.VERIFIED, blocked = resendBlocked
                )
            }
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            if (request == requestId) denyAccess(session, ACCESS_DENIED)
        }
    }

    private fun authorize(uid: String, profile: Map<String, Any>) {
        check(profile["active"] == true)
        val role = UserRole.entries.first { it.name == profile["role"] }
        _authState.value = AuthState.Authenticated(uid, role)
    }

    private suspend fun confirmActivation(session: AuthSession, uid: String, request: Long) {
        val profile = session.readVerifiedProfile(uid)
        if (request != requestId) return
        check(session.uid == uid && profile != null)
        authorize(uid, profile)
    }

    fun sendVerification() = verifyEmail(send = true)

    fun checkVerification() = verifyEmail(send = false)

    private fun verifyEmail(send: Boolean) {
        val pending = _authState.value as? AuthState.PendingVerification ?: return
        if (pending.busy || (send && (resendBlocked || pending.verified))) return
        val session = openSession()
        if (session == null || session.uid != pending.uid) {
            signOut()
            return
        }
        val uid = pending.uid
        val request = ++requestId
        _authState.value = pending.copy(busy = true, message = null, error = false)
        viewModelScope.launch {
            try {
                if (send) {
                    session.sendVerification(uid)
                    if (request != requestId) return@launch
                    check(session.uid == uid)
                    limitResend()
                    _authState.value = pending.copy(error = false, sent = true, blocked = true,
                        message = "Correo enviado. Abre el enlace y vuelve aquí.")
                    return@launch
                }

                session.refresh(uid)
                if (request != requestId) return@launch
                check(session.uid == uid)
                val status = session.activationStatus(uid)
                if (request != requestId) return@launch
                check(session.uid == uid)
                if (status == ActivationStatus.WAITING) {
                    _authState.value = pending.copy(error = false, verified = false, blocked = resendBlocked,
                        message = "El correo sigue sin verificar. Abre el enlace y vuelve a comprobarlo.")
                    return@launch
                }
                // Si se perdió la respuesta anterior, el servidor puede haber terminado ya.
                if (status == ActivationStatus.VERIFIED) {
                    check(session.activationStatus(uid, complete = true) == ActivationStatus.COMPLETED)
                    if (request != requestId) return@launch
                    check(session.uid == uid)
                }
                confirmActivation(session, uid, request)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (request != requestId) return@launch
                if (session.uid != uid || e is AdmissionError && e.status in 400..403 ||
                    e is IllegalStateException || e is com.google.firebase.auth.FirebaseAuthInvalidUserException
                ) {
                    denyAccess(session, ACCESS_DENIED)
                } else {
                    _authState.value = pending.copy(blocked = resendBlocked, error = true,
                        message = if (send) "No se pudo enviar el correo. Inténtalo de nuevo."
                        else "No se pudo confirmar la activación. Vuelve a comprobarla.")
                }
            }
        }
    }

    private fun limitResend() {
        resendBlocked = true
        viewModelScope.launch {
            delay(60_000)
            resendBlocked = false
            val pending = _authState.value as? AuthState.PendingVerification ?: return@launch
            _authState.value = pending.copy(blocked = false)
        }
    }

    fun signOut() {
        // Las operaciones anteriores ya no pueden publicar un estado autenticado.
        requestId++
        _authState.value = if (closeSession(openSession())) {
            AuthState.Unauthenticated
        } else {
            AuthState.Error("No se ha podido cerrar la sesión de Firebase.")
        }
    }

    private fun denyAccess(session: AuthSession, message: String) {
        closeSession(session)
        _authState.value = AuthState.Error(message)
    }

    private fun closeSession(session: AuthSession?): Boolean = try {
        session?.signOut()
        true
    } catch (_: Exception) {
        false
    }
}

// Este contrato permite probar el ViewModel sin conectarlo a Firebase.
internal interface AuthSession {
    val uid: String?
    suspend fun signIn(email: String, password: String): String?
    suspend fun readVerifiedProfile(uid: String): Map<String, Any>?
    suspend fun activationStatus(uid: String, complete: Boolean = false): ActivationStatus
    suspend fun refresh(uid: String)
    suspend fun sendVerification(uid: String)
    fun signOut()
}

private class FirebaseSession(private val auth: FirebaseAuth) : AuthSession {
    private val repo = FirestoreRepo()

    override val uid: String?
        get() = auth.currentUser?.uid

    override suspend fun signIn(email: String, password: String): String? =
        auth.signInWithEmailAndPassword(email, password).await().user?.uid

    override suspend fun readVerifiedProfile(uid: String): Map<String, Any>? {
        val user = checkNotNull(auth.currentUser)
        check(user.uid == uid)
        val token = user.getIdToken(true).await().token
        check(!token.isNullOrBlank() && this.uid == uid)
        val profile = repo.readServerProfile(uid) ?: return null
        if (profile["role"] == "PATIENT") repo.verifyPatientLink(uid, profile)
        return profile
    }

    override suspend fun activationStatus(uid: String, complete: Boolean) =
        repo.activationStatus(uid, complete)

    override suspend fun sendVerification(uid: String) = repo.sendVerification(uid)

    override suspend fun refresh(uid: String) {
        val user = checkNotNull(auth.currentUser)
        check(user.uid == uid)
        user.reload().await()
        check(this.uid == uid)
        check(!user.getIdToken(true).await().token.isNullOrBlank() && this.uid == uid)
    }

    override fun signOut() = auth.signOut()
}

private fun openFirebaseSession(): AuthSession? = try {
    FirebaseSession(FirebaseAuth.getInstance())
} catch (_: Exception) {
    null
}

private const val ACCESS_DENIED =
    "No se ha podido verificar tu acceso. Inténtalo de nuevo o contacta con tu equipo asistencial."

private const val SERVICE_UNAVAILABLE =
    "El servicio de acceso no está disponible. Inténtalo de nuevo más tarde."

enum class UserRole {
    PATIENT,
    NURSE,
    NEPHROLOGIST
}

sealed class AuthState {
    data class Authenticated(val uid: String, val role: UserRole) : AuthState()
    data class PendingVerification(
        val uid: String, val verified: Boolean, val blocked: Boolean = false,
        val sent: Boolean = false, val busy: Boolean = false,
        val message: String? = null, val error: Boolean = false
    ) : AuthState()
    object Unauthenticated : AuthState()
    object Loading : AuthState()
    data class Error(val message: String) : AuthState()
}
