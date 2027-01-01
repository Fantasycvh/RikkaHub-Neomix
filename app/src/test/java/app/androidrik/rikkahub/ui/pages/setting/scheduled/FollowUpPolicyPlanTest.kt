package app.androidrik.rikkahub.ui.pages.setting.scheduled

import app.androidrik.rikkahub.data.scheduled.FollowUpPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FollowUpPolicyPlanTest {
    private val firstAt = 1_800_000_000_000L

    @Test fun oneQuestionHasNoImplicitPolicyOrCustomDeadline() {
        val plan = FollowUpPolicyPlan()
        assertNull(plan.expectedTask)
        assertNull(plan.policy)
        assertNull(plan.expiresAt)
    }

    @Test fun bothEndsOfTheRangeProduceFreshValidGrants() {
        for ((count, hours, days) in listOf(Triple(2, 6, 1), Triple(10, 720, 90))) {
            val plan = checkNotNull(FollowUpPolicyPlan.recurring(null, firstAt, count, hours, days))
            assertEquals(FollowUpPolicy(count, hours), plan.policy)
            val expiresAt = checkNotNull(plan.expiresAt)
            assertEquals(firstAt + days * 86_400_000L, expiresAt)
            checkNotNull(plan.policy).validateNew(firstAt, expiresAt)
        }
    }

    @Test fun emptyOutOfBoundsOrImpossibleIntervalsNeverFallBackToOneShot() {
        for (count in listOf(null, 1, 11)) assertNull(FollowUpPolicyPlan.recurring(null, firstAt, count, 6, 1))
        for (hours in listOf(null, 5, 721)) assertNull(FollowUpPolicyPlan.recurring(null, firstAt, 2, hours, 90))
        for (days in listOf(null, 0, 91)) assertNull(FollowUpPolicyPlan.recurring(null, firstAt, 2, 6, days))
        assertNull(FollowUpPolicyPlan.recurring(null, firstAt, 3, 24, 1))
        assertNull(FollowUpPolicyPlan.recurring(null, firstAt, 3, 25, 1))
        assertNull(FollowUpPolicyPlan.recurring(null, Long.MAX_VALUE, 3, 6, 7))
    }
}
