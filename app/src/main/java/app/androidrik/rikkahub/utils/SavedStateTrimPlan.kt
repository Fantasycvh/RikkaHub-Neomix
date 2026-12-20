package app.androidrik.rikkahub.utils

/**
 * saved state 里的一条叶子值。
 *
 * [path] 是「从根 Bundle 一路到这一条」的键路径，只用来落日志和定位，不参与恢复。
 * [bytes] 是这一条单独装进 Parcel 之后大概占多少字节。
 * [isFrameworkOwned] 标记 `android:*` 那几条——它们是框架自己的账本
 * （activity-result 之类），摘了会坏事，只能从旁边摘。
 */
internal data class SavedStateLeaf(
    val path: String,
    val bytes: Int,
    val isFrameworkOwned: Boolean = false,
)

/**
 * 纯决策：超预算该摘哪几条。
 *
 * 大的先摘，摘到落地为止；框架自己的键一律不碰。返回空表示整包还在预算内。
 *
 * 独立成函数是有意的——[SavedStateBudget] 那层要摸 Bundle 和 Parcel，
 * 决策这一层不摸，单测能直接喂数字，不必起 Robolectric。
 */
internal fun planSavedStateTrim(
    leaves: List<SavedStateLeaf>,
    limitBytes: Int,
): List<SavedStateLeaf> {
    val budget = limitBytes.toLong()
    var total = leaves.sumOf { it.bytes.toLong() }
    if (total <= budget) return emptyList()

    val droppable = leaves.filterNot { it.isFrameworkOwned }.sortedByDescending { it.bytes }
    // 框架自己的账本不能摘：它单独就超预算时，摘普通状态也落不回预算，索性一条都不摘
    val frameworkBytes = total - droppable.sumOf { it.bytes.toLong() }
    if (frameworkBytes >= budget) return emptyList()

    val dropped = mutableListOf<SavedStateLeaf>()
    for (leaf in droppable) {
        if (total <= budget) break
        dropped += leaf
        total -= leaf.bytes
    }
    return dropped
}
