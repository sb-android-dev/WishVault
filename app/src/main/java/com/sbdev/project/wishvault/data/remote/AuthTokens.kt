package com.sbdev.project.wishvault.data.remote

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.inject.Inject
import javax.inject.Singleton

/** Firebase ID tokens for the signed-in user. Blocking: called from OkHttp's threads. */
fun interface IdTokenSource {
    /**
     * The current user's ID token, or null when nobody is signed in. With [forceRefresh], always
     * fetches a new one from Firebase; otherwise reuses the cached token until it nearly expires.
     *
     * @throws IOException if the token couldn't be fetched (e.g. offline while it needed refreshing).
     */
    fun idToken(forceRefresh: Boolean): String?
}

@Singleton
class FirebaseIdTokenSource @Inject constructor(private val auth: FirebaseAuth) : IdTokenSource {
    override fun idToken(forceRefresh: Boolean): String? {
        val user = auth.currentUser ?: return null
        return try {
            Tasks.await(user.getIdToken(forceRefresh), TOKEN_TIMEOUT_SECONDS, TimeUnit.SECONDS).token
        } catch (e: ExecutionException) {
            throw IOException("Couldn't get a Firebase ID token", e.cause ?: e)
        } catch (e: TimeoutException) {
            throw IOException("Timed out getting a Firebase ID token", e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted while getting a Firebase ID token", e)
        }
    }

    private companion object {
        const val TOKEN_TIMEOUT_SECONDS = 30L
    }
}

/** Thrown (as an IOException, so OkHttp fails the call cleanly) when there's no user to call as. */
class NotSignedInException : IOException("Not signed in")

/** Sends the signed-in user's (cached) Firebase ID token as `Authorization: Bearer …`. */
class FirebaseAuthInterceptor @Inject constructor(private val tokens: IdTokenSource) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header(AUTHORIZATION) != null) return chain.proceed(request)
        val token = tokens.idToken(forceRefresh = false) ?: throw NotSignedInException()
        return chain.proceed(request.withBearer(token))
    }
}

/**
 * On `401`, fetches a fresh ID token and retries the request once. This covers a token that
 * expired or was revoked after Firebase's cache check. A second `401` is final and reaches the
 * caller as [ApiError.Unauthorized].
 */
class TokenRefreshAuthenticator @Inject constructor(private val tokens: IdTokenSource) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.priorResponse != null) return null // already retried with a fresh token
        if (response.request.header(AUTHORIZATION) == null) return null
        val fresh = tokens.idToken(forceRefresh = true) ?: return null
        return response.request.withBearer(fresh)
    }
}

private const val AUTHORIZATION = "Authorization"

private fun Request.withBearer(token: String): Request =
    newBuilder().header(AUTHORIZATION, "Bearer $token").build()
