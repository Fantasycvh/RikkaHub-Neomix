package app.androidrik.rikkahub.ui.pages.setting.scheduled

import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.scheduled.FollowUpPolicy
import app.androidrik.rikkahub.data.scheduled.FollowUpStatus
import app.androidrik.rikkahub.data.scheduled.ScheduledTaskRepository
import app.androidrik.rikkahub.data.scheduled.followUpStatus

/** A null policy is the original single question, including its original expiry rule. */
internal data class FollowUpPolicyPlan(
    val expectedTask: ScheduledTaskEntity? = null,
    val policy: FollowUpPolicy? = null,
    val expiresAt: Long? = null,
) {
    companion object {
        val counts = 2..10
        val hours = 6..720
        val days = 1..90

        fun recurring(
            expectedTask: ScheduledTaskEntity?,
            firstAt: Long,
            count: Int?,
            intervalHours: Int?,
            validDays: Int?,
        ): FollowUpPolicyPlan? {
            if (count == null || count !in counts || intervalHours == null || intervalHours !in hours ||
                validDays == null || validDays !in days || validDays * 24 <= intervalHours) return null
            val duration = validDays * 86_400_000L
            if (firstAt <= 0 || firstAt > Long.MAX_VALUE - duration) return null
            return FollowUpPolicyPlan(expectedTask, FollowUpPolicy(count, intervalHours), firstAt + duration)
        }
    }
}

internal enum class FollowUpAction { PAUSE, RESUME, STOP }

internal suspend fun ScheduledTaskRepository.applyFollowUpAction(task: ScheduledTaskEntity, action: FollowUpAction) {
    val status = followUpStatus(task)
    check(status == FollowUpStatus.PENDING || status == FollowUpStatus.PAUSED) { "当前状态不允许操作" }
    when (action) {
        FollowUpAction.STOP -> check(stopFollowUp(task.id, task)) { "无法终止，请重新查看安排" }
        FollowUpAction.PAUSE -> setEnabled(task.id, false, task)
        FollowUpAction.RESUME -> setEnabled(task.id, true, task)
    }
}
