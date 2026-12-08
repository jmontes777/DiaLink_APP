package com.example.dialinkapp

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dialinkapp.repository.FirestoreRepo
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
            _authState.value is AuthState.Authenticated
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
        val profile = try {
            session.readVerifiedProfile(uid)
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            null
        }
        if (request != requestId) return

        val role = UserRole.entries.firstOrNull { it.name == profile?.get("role") }
        if (session.uid == uid && profile?.get("active") == true && role != null) {
            _authState.value = AuthState.Authenticated(uid, role)
        } else {
            denyAccess(session, "No se ha podido verificar tu acceso. Inténtalo de nuevo o contacta con tu equipo asistencial.")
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
    fun signOut()
}

private class FirebaseSession(private val auth: FirebaseAuth) : AuthSession {
    private val repo = FirestoreRepo()

    override val uid: String?
        get() = auth.currentUser?.uid

    override suspend fun signIn(email: String, password: String): String? =
        auth.signInWithEmailAndPassword(email, password).await().user?.uid

    override suspend fun readVerifiedProfile(uid: String): Map<String, Any>? {
        val user = auth.currentUser ?: return null
        if (user.uid != uid) return null

        // Solicita un token nuevo, también al restaurar una sesión.
        val token = user.getIdToken(true).await().token
        if (token.isNullOrBlank() || this.uid != uid) return null
        return repo.readServerProfile(uid)
    }

    override fun signOut() = auth.signOut()
}

private fun openFirebaseSession(): AuthSession? = try {
    FirebaseSession(FirebaseAuth.getInstance())
} catch (_: Exception) {
    null
}

private const val SERVICE_UNAVAILABLE =
    "El servicio de acceso no está disponible. Inténtalo de nuevo más tarde."

enum class UserRole {
    PATIENT,
    NURSE,
    NEPHROLOGIST
}

sealed class AuthState {
    data class Authenticated(val uid: String, val role: UserRole) : AuthState()
    object Unauthenticated : AuthState()
    object Loading : AuthState()
    data class Error(val message: String) : AuthState()
}
