package com.sbdev.project.wishvault.api.auth

import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.sbdev.project.wishvault.api.repository.UserRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/** The sign-in side of an account (Firebase Authentication). */
fun interface IdentityProvider {
    /** Deletes the sign-in account; succeeds if it is already gone. */
    suspend fun deleteUser(uid: String)
}

class FirebaseIdentityProvider(private val auth: FirebaseAuth) : IdentityProvider {
    override suspend fun deleteUser(uid: String) = withContext(Dispatchers.IO) {
        try {
            auth.deleteUser(uid)
        } catch (e: FirebaseAuthException) {
            if (e.authErrorCode != AuthErrorCode.USER_NOT_FOUND) throw e
        }
    }
}

/**
 * Deletes an account completely, as Google Play requires for apps with sign-in: all of the user's
 * data, then their Firebase sign-in account.
 *
 * Data goes first. If the Firebase step then fails, the caller's token still works and a retry
 * finishes the job (the empty account is re-provisioned and deleted again). The other order could
 * strand data: signing in after the Firebase account is deleted creates a new uid.
 */
class AccountDeletion(
    private val users: UserRepository,
    private val identity: IdentityProvider,
    private val provisioner: UserProvisioner,
) {
    private val log = LoggerFactory.getLogger(AccountDeletion::class.java)

    suspend fun delete(uid: String) {
        users.delete(uid)
        provisioner.forget(uid)
        identity.deleteUser(uid)
        // Last, so a retry after a failed Firebase step can still get in (and finish the job).
        users.markDeleted(uid)
        log.info("Deleted account {}", uid)
    }
}
