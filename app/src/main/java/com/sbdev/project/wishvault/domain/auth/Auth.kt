package com.sbdev.project.wishvault.domain.auth

import android.content.Context
import kotlinx.coroutines.flow.StateFlow

/** The signed-in WishVault account (a Firebase user). */
data class AuthUser(
    val uid: String,
    val email: String?,
    val displayName: String?,
    val photoUrl: String?,
)

interface AuthRepository {
    /** The signed-in user, or null. Known immediately at startup (Firebase keeps the session). */
    val currentUser: StateFlow<AuthUser?>

    /** Signs in to Firebase with a Google ID token from [GoogleIdTokenProvider]. */
    suspend fun signInWithGoogle(idToken: String): SignInResult

    suspend fun signOut()
}

sealed interface SignInResult {
    data object Success : SignInResult
    data object NetworkError : SignInResult
    data class Failed(val reason: String?) : SignInResult
}

/** Asks the user to pick a Google account and returns its ID token. */
fun interface GoogleIdTokenProvider {
    /** [activityContext] must be an Activity: the account picker is shown over it. */
    suspend fun getIdToken(activityContext: Context): GoogleIdTokenResult
}

sealed interface GoogleIdTokenResult {
    data class Success(val idToken: String) : GoogleIdTokenResult

    /** The user closed the account picker. Not an error. */
    data object Cancelled : GoogleIdTokenResult

    /** No Google account on the device (or none Google Play services can offer). */
    data object NoAccount : GoogleIdTokenResult
    data class Failed(val reason: String?) : GoogleIdTokenResult
}
