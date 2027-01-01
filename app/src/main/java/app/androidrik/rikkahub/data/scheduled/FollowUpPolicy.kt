package app.androidrik.rikkahub.data.scheduled

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import kotlinx.serialization.Serializable
import java.time.ZoneId

/** Optional, explicit authorization. The initial question counts against the limit. */
@Serializable
data class FollowUpPolicy(
    val maxAttempts: Int,
    val intervalHours: Int,
    val attempts: Int = 0,
    val unanswered: Int = 0,
    val lastRunId: String? = null,
) {
    init {
        require(maxAttempts in 2..10 && intervalHours in 6..720)
        require(attempts in 0..maxAttempts && unanswered in 0..attempts)
        require(if (attempts == 0) lastRunId == null else !lastRunId.isNullOrBlank())
    }

    fun validateNew(first: Long, expiresAt: Long) {
        require(attempts == 0) { "新授权必须从第一轮开始" }
        require(expiresAt > first && expiresAt - first <= 90 * DAY) { "有效期须在首次跟进后的 90 天内" }
        require(expiresAt - first > intervalHours * HOUR) { "有效期内至少应能安排两次跟进" }
    }

    internal fun repliedSinceLastQuestion(messages: List<UIMessage>): Boolean {
        if (lastRunId == null) return false
        val marker = messages.indexOfLast { message ->
            message.annotations.any { it is UIMessageAnnotation.ScheduledTrigger && it.proactive && it.runId == lastRunId }
        }
        // Missing or compressed history is not evidence of a reply.
        return marker >= 0 && messages.subList(marker + 1, messages.size).any { message ->
            message.role == MessageRole.USER && !message.isSynthetic && !message.isExternalNotice &&
                !message.isContextCheckpoint && message.annotations.none { it is UIMessageAnnotation.ScheduledTrigger }
        }
    }

    internal fun afterSuccess(runId: String, replied: Boolean): FollowUpPolicy {
        check(attempts < maxAttempts && runId != lastRunId)
        val misses = if (attempts == 0 || replied) 0 else unanswered + 1
        return copy(attempts = attempts + 1, unanswered = misses, lastRunId = runId)
    }

    internal val delayMillis: Long get() = intervalHours * HOUR * (1 shl unanswered.coerceAtMost(2))

    private companion object {
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
    }
}

/** Keep a single ONCE slot. No catch-up burst: compute the next slot from actual completion time. */
internal fun ScheduledTaskEntity.afterPolicySuccess(
    runId: String,
    replied: Boolean,
    finishedAt: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): ScheduledTaskEntity {
    val payload = SchedulePayload.decode(schedulePayload)
    val grant = requireNotNull(payload.memoryFollowUp)
    val updated = requireNotNull(grant.policy).afterSuccess(runId, replied)
    val earliest = Math.addExact(finishedAt, updated.delayMillis)
    val next = if (updated.attempts < updated.maxAttempts && earliest < grant.expiresAt) {
        grant.nextAllowedTime(earliest, zone).takeIf { it < grant.expiresAt }
    } else null
    return copy(
        enabled = next != null, lastStatus = TaskRunStatus.OK, nextRunAt = next ?: nextRunAt,
        schedulePayload = payload.copy(
            runAt = next ?: payload.runAt, memoryFollowUp = grant.copy(policy = updated),
        ).encode(),
    )
}
