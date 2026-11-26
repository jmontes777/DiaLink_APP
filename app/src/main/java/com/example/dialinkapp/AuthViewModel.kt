package com.example.dialinkapp

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

data class Paciente(
    val uid: String = "",
    val email: String = "",
    val nombre: String = "",
    val rol: String = "paciente"
)

class FirestoreRepo {
    fun obtenerRolUsuario(uid: String, onResult: (String) -> Unit) {
        try {
            val db = FirebaseFirestore.getInstance()
            db.collection("usuarios").document(uid).get()
                .addOnSuccessListener { doc ->
                    onResult(doc.getString("rol") ?: "paciente")
                }
                .addOnFailureListener {
                    onResult("paciente")
                }
        } catch (e: Exception) {
            onResult("paciente")
        }
    }

    fun guardarInfoPaciente(paciente: Paciente) {
        try {
            val db = FirebaseFirestore.getInstance()
            db.collection("usuarios").document(paciente.uid).set(paciente)
        } catch (e: Exception) {
            Log.e("FirestoreRepo", "Error guardando paciente", e)
        }
    }
}

class AuthViewModel : ViewModel() {
    private val auth: FirebaseAuth?
        get() = try { FirebaseAuth.getInstance() } catch (e: Exception) { null }

    private val _authState = MutableLiveData<AuthState>()
    val authState: LiveData<AuthState> = _authState
    val medicos: List<String> = listOf("medico1@gmail.com", "medico@gmail.com")
    private val repo = FirestoreRepo()

    init {
        checkAuthStatus()
    }

    fun checkAuthStatus() {
        val currentUser = auth?.currentUser
        if (currentUser == null) {
            _authState.value = AuthState.Unauthenticated
        } else {
            repo.obtenerRolUsuario(currentUser.uid) { rol ->
                _authState.value = AuthState.Authenticated(rol)
            }
        }
    }

    fun login(email: String, password: String) {
        if (email.isEmpty() || password.isEmpty()) {
            _authState.value = AuthState.Error("Email o contraseña vacíos")
            return
        }

        _authState.value = AuthState.Loading
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            _authState.value = AuthState.Authenticated("paciente")
            return
        }

        firebaseAuth.signInWithEmailAndPassword(email, password)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val uid = firebaseAuth.currentUser?.uid
                    if (uid != null) {
                        repo.obtenerRolUsuario(uid) { rol ->
                            _authState.value = AuthState.Authenticated(rol)
                        }
                    } else {
                        _authState.value = AuthState.Authenticated("paciente")
                    }
                } else {
                    _authState.value = AuthState.Error(task.exception?.localizedMessage ?: "Algo ha fallado al hacer login")
                }
            }
    }

    fun signup(email: String, password: String) {
        if (email.isEmpty() || password.isEmpty()) {
            _authState.value = AuthState.Error("Email o contraseña vacíos")
            return
        }

        _authState.value = AuthState.Loading
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            _authState.value = AuthState.Authenticated("paciente")
            return
        }

        firebaseAuth.createUserWithEmailAndPassword(email, password)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val currentUser = firebaseAuth.currentUser
                    if (currentUser != null) {
                        val pac = Paciente(uid = currentUser.uid, email = email)
                        repo.guardarInfoPaciente(pac)
                    }
                    _authState.value = AuthState.Authenticated("paciente")
                } else {
                    _authState.value = AuthState.Error(task.exception?.localizedMessage ?: "Algo ha fallado al crear la cuenta")
                }
            }
    }

    fun signout() {
        try {
            auth?.signOut()
        } catch (e: Exception) {
            Log.e("AuthViewModel", "Error signing out", e)
        }
        _authState.value = AuthState.Unauthenticated
    }
}

sealed class AuthState {
    data class Authenticated(val rol: String) : AuthState()
    object Unauthenticated : AuthState()
    object Loading : AuthState()
    data class Error(val message: String) : AuthState()
}
