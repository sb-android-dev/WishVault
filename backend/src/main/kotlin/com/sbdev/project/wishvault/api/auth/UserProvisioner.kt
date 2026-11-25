package com.sbdev.project.wishvault.api.auth

import com.sbdev.project.wishvault.api.repository.UserRepository
import java.util.concurrent.ConcurrentHashMap

/**
 * Makes sure every authenticated caller has a `users` row, without a database round trip on
 * every request: a user provisioned recently with the same email and name is skipped.
 */
class UserProvisioner(
    private val users: UserRepository,
    private val ttlMillis: Long = 10 * 60_000L,
    private val maxEntries: Int = 10_000,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private data class Seen(val user: FirebaseUserPrincipal, val atMillis: Long)

    private val recent = ConcurrentHashMap<String, Seen>()

    suspend fun ensure(user: FirebaseUserPrincipal) {
        val seen = recent[user.uid]
        if (seen != null && seen.user == user && now() - seen.atMillis < ttlMillis) return
        users.provision(user)
        if (recent.size >= maxEntries) recent.clear() // crude bound; the cache is only an optimisation
        recent[user.uid] = Seen(user, now())
    }

    /** Call after deleting an account, so the next request provisions it again. */
    fun forget(uid: String) {
        recent.remove(uid)
    }
}
