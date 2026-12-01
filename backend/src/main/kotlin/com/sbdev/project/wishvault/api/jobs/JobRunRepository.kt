package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.db.JobRuns
import com.sbdev.project.wishvault.api.db.JobStatus
import com.sbdev.project.wishvault.api.db.query
import org.jetbrains.exposed.v1.core.IntegerColumnType
import org.jetbrains.exposed.v1.core.VarCharColumnType
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.time.Duration

/**
 * The `job_runs` idempotency gate: one row per run key (the trigger's `Idempotency-Key`).
 *
 * A key runs once. Asking again while it runs, or after it completed, does nothing. A run that
 * failed, or one still marked running after [abandonedAfter] (the server died mid-run), may run
 * again under the same key.
 */
class JobRunRepository(
    private val db: Database,
    private val abandonedAfter: Duration,
) {
    enum class Gate { STARTED, ALREADY_RUNNING, ALREADY_COMPLETED }

    suspend fun begin(key: String): Gate = db.query {
        // One statement, so two callers with the same key can't both start.
        val started = exec(
            """
            INSERT INTO job_runs (idempotency_key, status) VALUES (?, 'RUNNING')
            ON CONFLICT (idempotency_key) DO UPDATE
                SET status = 'RUNNING', started_at = CURRENT_TIMESTAMP, completed_at = NULL,
                    items_processed = 0, error = NULL
                WHERE job_runs.status = 'FAILED'
                   OR (job_runs.status = 'RUNNING'
                       AND job_runs.started_at < CURRENT_TIMESTAMP - make_interval(secs => ?))
            RETURNING idempotency_key
            """.trimIndent(),
            args = listOf(
                VarCharColumnType(128) to key,
                IntegerColumnType() to abandonedAfter.inWholeSeconds.toInt(),
            ),
            explicitStatementType = StatementType.SELECT,
        ) { it.next() } ?: false
        when {
            started -> Gate.STARTED
            statusOf(key) == JobStatus.COMPLETED -> Gate.ALREADY_COMPLETED
            else -> Gate.ALREADY_RUNNING
        }
    }

    suspend fun progress(key: String, itemsProcessed: Int) = db.query {
        JobRuns.update({ JobRuns.idempotencyKey eq key }) { it[JobRuns.itemsProcessed] = itemsProcessed }
    }

    suspend fun complete(key: String, itemsProcessed: Int) = finish(key, JobStatus.COMPLETED, itemsProcessed, null)

    suspend fun fail(key: String, itemsProcessed: Int, error: String?) =
        finish(key, JobStatus.FAILED, itemsProcessed, error?.take(MAX_ERROR_LENGTH))

    suspend fun status(key: String): JobStatus? = db.query { statusOf(key) }

    private suspend fun finish(key: String, status: JobStatus, itemsProcessed: Int, error: String?) = db.query {
        JobRuns.update({ JobRuns.idempotencyKey eq key }) {
            it[JobRuns.status] = status.name
            it[completedAt] = OffsetDateTime.now(ZoneOffset.UTC)
            it[JobRuns.itemsProcessed] = itemsProcessed
            it[JobRuns.error] = error
        }
    }

    private fun statusOf(key: String): JobStatus? =
        JobRuns.select(JobRuns.status).where { JobRuns.idempotencyKey eq key }
            .singleOrNull()?.get(JobRuns.status)?.let(JobStatus::valueOf)

    private companion object {
        const val MAX_ERROR_LENGTH = 2_000
    }
}
