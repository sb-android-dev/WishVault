package com.sbdev.project.wishvault.api.auth

import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The signed-in user an ID token belongs to. */
data class FirebaseUserPrincipal(
    val uid: String,
    val email: String?,
    val name: String?,
)

/** Checks a Firebase ID token and says whose it is. */
fun interface TokenVerifier {
    /**
     * @throws InvalidTokenException if the token is malformed, expired, or not for this project.
     * @throws TokenVerificationUnavailableException if the token couldn't be checked right now.
     */
    suspend fun verify(idToken: String): FirebaseUserPrincipal
}

class InvalidTokenException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Verification failed for a reason that isn't the token's fault, such as a network error. */
class TokenVerificationUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Verifies tokens with the Firebase Admin SDK: RS256 signature against Google's public keys,
 * audience and issuer for this project, and expiry. The keys are downloaded and cached by the SDK,
 * so the call can block on I/O; it runs on the IO dispatcher.
 *
 * Revocation isn't checked (that costs a call to Google per request); tokens expire within an hour.
 */
class FirebaseTokenVerifier(private val auth: FirebaseAuth) : TokenVerifier {
    override suspend fun verify(idToken: String): FirebaseUserPrincipal = withContext(Dispatchers.IO) {
        val token = try {
            auth.verifyIdToken(idToken)
        } catch (e: FirebaseAuthException) {
            if (e.authErrorCode == AuthErrorCode.CERTIFICATE_FETCH_FAILED) {
                throw TokenVerificationUnavailableException("Couldn't fetch Google's token signing keys", e)
            }
            throw InvalidTokenException(e.authErrorCode?.name ?: "INVALID_ID_TOKEN", e)
        } catch (e: IllegalArgumentException) {
            throw InvalidTokenException("INVALID_ID_TOKEN", e)
        }
        FirebaseUserPrincipal(uid = token.uid, email = token.email, name = token.name)
    }
}
