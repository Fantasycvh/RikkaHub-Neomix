package app.androidrik.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 决策层不摸 Bundle，直接喂数字——不用 Robolectric 也能把规则钉死。
 */
class SavedStateTrimPlanTest {

    private fun leaf(path: String, bytes: Int, framework: Boolean = false) =
        SavedStateLeaf(path = path, bytes = bytes, isFrameworkOwned = framework)

    @Test
    fun `under budget keeps everything`() {
        val leaves = listOf(leaf("a", 100), leaf("b", 200))

        assertTrue(planSavedStateTrim(leaves, limitBytes = 1_000).isEmpty())
    }

    @Test
    fun `oversized leaf is dropped alone and first`() {
        // 复刻 L3Hub 崩溃现场：一条 1.27MB 的 DisposableSaveableStateRegistry，旁边两条几百字节
        val leaves = listOf(
            leaf("registry/SaveableStateRegistry#0", 1_272_296),
            leaf("registry/SaveableStateRegistry#7", 2_048),
            leaf("registry/SaveableStateRegistry#9", 512),
        )

        val dropped = planSavedStateTrim(leaves, limitBytes = 700 * 1024)

        assertEquals(listOf("registry/SaveableStateRegistry#0"), dropped.map { it.path })
    }

    @Test
    fun `drops from largest down until it fits instead of emptying everything`() {
        val leaves = listOf(
            leaf("a", 400_000),
            leaf("b", 400_000),
            leaf("c", 400_000),
            leaf("d", 10),
        )

        val dropped = planSavedStateTrim(leaves, limitBytes = 700 * 1024).map { it.path }

        // 1.2MB 超预算：摘 a 还差，摘 b 才落地，c 与 d 留着
        assertEquals(listOf("a", "b"), dropped)
    }

    @Test
    fun `framework owned leaves are never dropped`() {
        val leaves = listOf(
            leaf("android:support:activity-result/k", 900_000, framework = true),
            leaf("x", 10),
        )

        assertTrue(planSavedStateTrim(leaves, limitBytes = 64 * 1024).isEmpty())
    }
}
