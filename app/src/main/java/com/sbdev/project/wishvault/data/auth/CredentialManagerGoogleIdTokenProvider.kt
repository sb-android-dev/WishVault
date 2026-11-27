package com.sbdev.project.wishvault.data.auth

import android.content.Context
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.domain.auth.GoogleIdTokenProvider
import com.sbdev.project.wishvault.domain.auth.GoogleIdTokenResult
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * "Sign in with Google" through Credential Manager. Uses [GetSignInWithGoogleOption], the option
 * meant for an explicit sign-in button: it always shows the account picker, including accounts
 * that never signed in to this app.
 *
 * The server client ID is the project's Web client ID, which the Google Services plugin generates
 * from google-services.json as `R.string.default_web_client_id`; Firebase verifies tokens issued
 * for it.
 */
class CredentialManagerGoogleIdTokenProvider @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val credentialManager: CredentialManager,
) : GoogleIdTokenProvider {

    override suspend fun getIdToken(activityContext: Context): GoogleIdTokenResult {
        val option = GetSignInWithGoogleOption.Builder(
            serverClientId = appContext.getString(R.string.default_web_client_id),
        ).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()

        return try {
            val credential = credentialManager.getCredential(activityContext, request).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleIdTokenResult.Success(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else {
                GoogleIdTokenResult.Failed("Unexpected credential type ${credential.type}")
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleIdTokenResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleIdTokenResult.NoAccount
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Google sign-in failed: ${e.type}", e)
            GoogleIdTokenResult.Failed(e.type)
        } catch (e: GoogleIdTokenParsingException) {
            Log.w(TAG, "Unreadable Google ID token", e)
            GoogleIdTokenResult.Failed(e.message)
        }
    }

    private companion object {
        const val TAG = "WishVault/Auth"
    }
}
