package com.sbdev.project.wishvault.api.plugins

import com.sbdev.project.wishvault.api.auth.AccountDeletedException
import com.sbdev.project.wishvault.api.auth.FirebaseUserPrincipal
import com.sbdev.project.wishvault.api.auth.InvalidTokenException
import com.sbdev.project.wishvault.api.auth.TokenVerificationUnavailableException
import com.sbdev.project.wishvault.api.auth.TokenVerifier
import com.sbdev.project.wishvault.api.auth.UserProvisioner
import com.sbdev.project.wishvault.api.model.ApiException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.AuthenticationConfig
import io.ktor.server.auth.AuthenticationContext
import io.ktor.server.auth.AuthenticationFailedCause
import io.ktor.server.auth.AuthenticationProvider
import io.ktor.server.auth.principal
import io.ktor.server.response.header

const val FIREBASE_AUTH = "firebase"

private const val REALM = "wishvault"
private const val CHALLENGE_KEY = "FirebaseAuth"

/**
 * Authenticates requests carrying `Authorization: Bearer <Firebase ID token>`.
 *
 * - No or non-Bearer credentials: `401` with `WWW-Authenticate: Bearer`.
 * - Invalid, expired, or wrong-project token: `401` with `error="invalid_token"`, which tells the
 *   app to refresh its token and retry.
 * - Token couldn't be checked (Google's keys unreachable): `503`, so a temporary outage never looks
 *   like a bad sign-in.
 *
 * Every authenticated user is provisioned in the database before the route runs.
 */
class FirebaseAuthenticationProvider internal constructor(config: Config) : AuthenticationProvider(config) {

    class Config internal constructor(name: String?) : AuthenticationProvider.Config(name) {
        lateinit var verifier: TokenVerifier
        lateinit var provisioner: UserProvisioner
    }

    private val verifier = config.verifier
    private val provisioner = config.provisioner

    override suspend fun onAuthenticate(context: AuthenticationContext) {
        val call = context.call
        val token = call.request.headers[HttpHeaders.Authorization]?.let(::bearerToken)

        if (token == null) {
            context.challenge(CHALLENGE_KEY, AuthenticationFailedCause.NoCredentials) { challenge, c ->
                c.respondUnauthorized("""Bearer realm="$REALM"""", "Sign in to use this endpoint")
                challenge.complete()
            }
            return
        }

        val principal = try {
            verifier.verify(token)
        } catch (e: InvalidTokenException) {
            call.application.log.info("Rejected ID token: {}", e.message)
            context.challenge(CHALLENGE_KEY, AuthenticationFailedCause.InvalidCredentials) { challenge, c ->
                c.respondUnauthorized(
                    """Bearer realm="$REALM", error="invalid_token"""",
                    "The sign-in token is invalid or expired",
                )
                challenge.complete()
            }
            return
        } catch (e: TokenVerificationUnavailableException) {
            call.application.log.warn("Couldn't verify ID token", e)
            throw ApiException(HttpStatusCode.ServiceUnavailable, "Sign-in can't be checked right now; try again shortly")
        }

        try {
            provisioner.ensure(principal)
        } catch (e: AccountDeletedException) {
            // Another phone deleted the account; this one should sign out and clear its copy.
            throw ApiException(HttpStatusCode.Gone, "This account was deleted")
        }
        context.principal(principal)
    }

    private suspend fun ApplicationCall.respondUnauthorized(challenge: String, detail: String) {
        response.header(HttpHeaders.WWWAuthenticate, challenge)
        respondProblem(HttpStatusCode.Unauthorized, detail)
    }
}

/** The token from `Bearer <token>` (scheme case-insensitive), or null for any other header. */
internal fun bearerToken(authorization: String): String? {
    val parts = authorization.trim().split(Regex("""\s+"""), limit = 2)
    if (parts.size != 2 || !parts[0].equals("Bearer", ignoreCase = true)) return null
    return parts[1].trim().takeIf { it.isNotEmpty() }
}

fun AuthenticationConfig.firebase(name: String = FIREBASE_AUTH, configure: FirebaseAuthenticationProvider.Config.() -> Unit) {
    register(FirebaseAuthenticationProvider(FirebaseAuthenticationProvider.Config(name).apply(configure)))
}

fun Application.configureAuthentication(verifier: TokenVerifier, provisioner: UserProvisioner) {
    install(Authentication) {
        firebase {
            this.verifier = verifier
            this.provisioner = provisioner
        }
    }
}

/** The signed-in caller; only valid inside `authenticate(FIREBASE_AUTH) { … }`. */
val ApplicationCall.user: FirebaseUserPrincipal
    get() = principal<FirebaseUserPrincipal>() ?: error("Route is not behind authenticate($FIREBASE_AUTH)")
