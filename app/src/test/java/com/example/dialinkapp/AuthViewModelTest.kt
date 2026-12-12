package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthViewModelTest {
    private val testScope = CoroutineScope(Dispatchers.Unconfined)

    @Before
    fun executeLiveDataSynchronously() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread() = true
        })
    }

    @After
    fun resetLiveDataExecutor() {
        testScope.cancel()
        ArchTaskExecutor.getInstance().setDelegate(null)
    }

    @Test
    fun noSessionRequiresLogin() {
        val session = FakeSession()
        val model = AuthViewModel(testScope) { session }

        assertEquals(AuthState.Unauthenticated, model.authState.value)
        assertNull(session.profileResult)
    }

    @Test
    fun unavailableFirebaseDeniesEntryOnStartupAndLogin() {
        val model = AuthViewModel(testScope) { null }
        assertTrue(model.authState.value is AuthState.Error)

        model.login(EMAIL, PASSWORD)
        assertTrue(model.authState.value is AuthState.Error)
    }

    @Test
    fun blankFieldsDoNotStartSignIn() {
        val session = FakeSession()
        val model = AuthViewModel(testScope) { session }

        model.login(" ", PASSWORD)

        assertTrue(model.authState.value is AuthState.Error)
        assertNull(session.signInResult)
    }

    @Test
    fun signInWithoutUidNeverReadsProfile() {
        val session = FakeSession()
        val model = AuthViewModel(testScope) { session }
        model.login(EMAIL, PASSWORD)

        session.finishSignIn(null)

        assertTrue(model.authState.value is AuthState.Error)
        assertNull(session.profileResult)
    }

    @Test
    fun missingOrUnverifiableProfileDeniesEntry() = assertProfileDenied(null)

    @Test
    fun inactiveOrMissingActiveFlagDeniesEntry() {
        assertProfileDenied(mapOf("role" to "PATIENT", "active" to false))
        assertProfileDenied(mapOf("role" to "PATIENT"))
        assertProfileDenied(mapOf("role" to "PATIENT", "active" to "true"))
    }

    @Test
    fun unknownOrMissingRoleDeniesEntry() {
        assertProfileDenied(mapOf("role" to "ADMIN", "active" to true))
        assertProfileDenied(mapOf("role" to "PACIENTE", "active" to true))
        assertProfileDenied(mapOf("rol" to "PATIENT", "activo" to true))
        assertProfileDenied(mapOf("active" to true))
    }

    @Test
    fun allThreeAuthorizedRolesRequireMatchingUidAndProfile() {
        for (role in UserRole.entries) {
            val session = FakeSession()
            val model = AuthViewModel(testScope) { session }

            model.login(EMAIL, PASSWORD)
            assertEquals(AuthState.Loading, model.authState.value)
            session.finishSignIn(USER_UID)
            assertEquals(AuthState.Loading, model.authState.value)
            session.profileResult!!(profile(role))

            assertEquals(AuthState.Authenticated(USER_UID, role), model.authState.value)
        }
    }

    @Test
    fun profileForChangedUidCannotAuthorizeTheNewIdentity() {
        val session = FakeSession(uid = USER_UID)
        val model = AuthViewModel(testScope) { session }
        session.uid = "otro-uid"

        session.profileResult!!(profile(UserRole.PATIENT))

        assertTrue(model.authState.value is AuthState.Error)
    }

    @Test
    fun signOutClearsAuthorizedSession() {
        val session = FakeSession(uid = USER_UID)
        val model = AuthViewModel(testScope) { session }
        session.profileResult!!(profile(UserRole.NEPHROLOGIST))

        model.signOut()

        assertNull(session.uid)
        assertEquals(AuthState.Unauthenticated, model.authState.value)
    }

    @Test
    fun lateProfileCannotAuthorizeAfterSignOut() {
        val session = FakeSession(uid = USER_UID)
        val model = AuthViewModel(testScope) { session }

        model.signOut()
        session.profileResult!!(profile(UserRole.PATIENT))

        assertEquals(AuthState.Unauthenticated, model.authState.value)
    }

    @Test
    fun lateFirebaseSignInIsClearedAfterSignOut() {
        val session = FakeSession()
        val model = AuthViewModel(testScope) { session }
        model.login(EMAIL, PASSWORD)

        model.signOut()
        session.finishSignIn(USER_UID)

        assertNull(session.uid)
        assertNull(session.profileResult)
        assertEquals(AuthState.Unauthenticated, model.authState.value)
    }

    private fun assertProfileDenied(profile: Map<String, Any>?) {
        val session = FakeSession(uid = USER_UID)
        val model = AuthViewModel(testScope) { session }

        session.profileResult!!(profile)

        assertTrue(model.authState.value is AuthState.Error)
        assertNull(session.uid)
    }

    private fun profile(role: UserRole) = mapOf("role" to role.name, "active" to true)

    private class FakeSession(override var uid: String? = null) : AuthSession {
        var signInResult: ((String?) -> Unit)? = null
        var profileResult: ((Map<String, Any>?) -> Unit)? = null

        override suspend fun signIn(email: String, password: String): String? =
            suspendCoroutine { continuation -> signInResult = continuation::resume }

        fun finishSignIn(uid: String?) {
            this.uid = uid
            signInResult!!(uid)
        }

        override suspend fun readVerifiedProfile(uid: String): Map<String, Any>? =
            suspendCoroutine { continuation -> profileResult = continuation::resume }

        override fun signOut() {
            uid = null
        }
    }

    private companion object {
        const val USER_UID = "uid-de-prueba"
        const val EMAIL = "paciente@example.invalid"
        const val PASSWORD = "clave-de-prueba"
    }
}
