package com.sbdev.project.wishvault.api.repository

import com.sbdev.project.wishvault.api.db.FcmTokens
import com.sbdev.project.wishvault.api.db.query
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.notInList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.upsert
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** FCM registration tokens: one per signed-in device. */
class DeviceRepository(
    private val db: Database,
    private val maxTokensPerUser: Int = MAX_TOKENS_PER_USER,
) {
    /**
     * Links [token] to [uid]. A token already registered to another account moves to this one, so
     * a phone that switches accounts stops getting the previous account's alerts. Only the newest
     * [maxTokensPerUser] tokens are kept; stale ones from reinstalls would otherwise pile up.
     */
    suspend fun register(uid: String, token: String, deviceModel: String?) = db.query {
        FcmTokens.upsert(FcmTokens.token) {
            it[FcmTokens.token] = token
            it[userId] = uid
            it[FcmTokens.deviceModel] = deviceModel
            it[updatedAt] = OffsetDateTime.now(ZoneOffset.UTC)
        }
        val keep = FcmTokens.select(FcmTokens.token)
            .where { FcmTokens.userId eq uid }
            .orderBy(FcmTokens.updatedAt to SortOrder.DESC)
            .limit(maxTokensPerUser)
            .map { it[FcmTokens.token] }
        FcmTokens.deleteWhere { (userId eq uid) and (FcmTokens.token notInList keep) }
    }

    /** Removes the caller's own token (on sign-out). Someone else's token is left alone. */
    suspend fun unregister(uid: String, token: String) = db.query {
        FcmTokens.deleteWhere { (FcmTokens.token eq token) and (userId eq uid) }
    }

    /** Forgets tokens FCM reported as gone, whoever they belong to. */
    suspend fun removeTokens(tokens: Collection<String>) = db.query {
        if (tokens.isNotEmpty()) FcmTokens.deleteWhere { FcmTokens.token inList tokens }
    }

    suspend fun tokensOf(uid: String): List<String> = db.query {
        FcmTokens.select(FcmTokens.token).where { FcmTokens.userId eq uid }.map { it[FcmTokens.token] }
    }

    companion object {
        const val MAX_TOKENS_PER_USER = 10
    }
}
