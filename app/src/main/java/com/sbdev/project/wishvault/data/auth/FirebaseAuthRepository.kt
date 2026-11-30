package com.sbdev.project.wishvault.data.auth

import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.sbdev.project.wishvault.di.ApplicationScope
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.auth.AuthUser
import com.sbdev.project.wishvault.domain.auth.SignInResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

@Singleton
class FirebaseAuthRepository @Inject constructor(
    private val auth: FirebaseAuth,
    private val credentialManager: CredentialManager,
    @ApplicationScope scope: CoroutineScope,
) : AuthRepository {

    override val currentUser: StateFlow<AuthUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.toAuthUser()) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.stateIn(scope, SharingStarted.Eagerly, auth.currentUser?.toAuthUser())

    override suspend fun signInWithGoogle(idToken: String): SignInResult = try {
        auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
        SignInResult.Success
    } catch (e: CancellationException) {
        throw e
    } catch (_: FirebaseNetworkException) {
        SignInResult.NetworkError
    } catch (e: Exception) {
        Log.w(TAG, "Firebase sign-in failed", e)
        SignInResult.Failed(e.message)
    }

    override suspend fun signOut() {
        auth.signOut()
        // Forget the chosen account too, so the next sign-in shows the account picker again.
        try {
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't clear the credential state", e)
        }
    }

    private fun FirebaseUser.toAuthUser() = AuthUser(
        uid = uid,
        email = email,
        displayName = displayName,
        photoUrl = photoUrl?.toString(),
    )

    private companion object {
        const val TAG = "WishVault/Auth"
    }
}
