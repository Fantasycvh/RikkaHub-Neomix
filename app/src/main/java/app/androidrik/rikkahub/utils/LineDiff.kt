package app.androidrik.rikkahub.utils

/**
 * 行级 diff（MineChat 二轮交互 #8：工具审批卡片的覆盖写入预览）。
 *
 * 纯函数、无 Android 依赖，便于 JVM 单测。算法 = 公共前后缀剥离 + 中段 LCS DP
 * （复杂度只花在真正变化的区域）；中段过大（> [MAX_LCS_CELLS]）时退化为
 * 「整段移除 + 整段新增」不做对齐——审批预览只需要让人看出要改什么，不值得为
 * 超大中段付 O(n·m) 内存。
 *
 * 首尾的未变上下文只保留 [CONTEXT_LINES] 行（超出部分折叠为 [DiffRowType.SKIP]），
 * 避免「200 行没动的文件 + 2 行改动」把预览预算耗在 unchanged 区。
 */
enum class DiffRowType { EQUAL, ADDED, REMOVED, SKIP }

data class DiffRow(val type: DiffRowType, val text: String = "")

data class LineDiffResult(
    val rows: List<DiffRow>,
    /** 行数超 [maxRows] 被截断；展示方据此显示「完整内容见请求参数」兜底文案 */
    val truncated: Boolean,
)

/** LCS DP 的单元格预算：中段 old×new 超过它就放弃对齐（防御超大文件撑爆内存） */
private const val MAX_LCS_CELLS = 260_000L

/** 变化区两侧各保留多少行未变上下文 */
private const val CONTEXT_LINES = 3

fun computeLineDiff(
    oldText: String,
    newText: String,
    maxRows: Int = 120,
): LineDiffResult {
    // "" 是「无内容」（空文件），不是「一行空行」——split 会造出 [""] 假行
    val old = if (oldText.isEmpty()) emptyList() else oldText.split('\n')
    val new = if (newText.isEmpty()) emptyList() else newText.split('\n')

    // 剥公共前后缀：LCS 只对真正变化的中间段跑
    var start = 0
    while (start < old.size && start < new.size && old[start] == new[start]) start++
    var endOld = old.size
    var endNew = new.size
    while (endOld > start && endNew > start && old[endOld - 1] == new[endNew - 1]) {
        endOld--
        endNew--
    }
    val midOld = old.subList(start, endOld)
    val midNew = new.subList(start, endNew)

    val rows = mutableListOf<DiffRow>()

    // 首部上下文：保留最后 CONTEXT_LINES 行，更早的折叠成 SKIP
    val headSkip = start - CONTEXT_LINES
    if (headSkip > 0) rows += DiffRow(DiffRowType.SKIP)
    for (i in maxOf(0, headSkip) until start) rows += DiffRow(DiffRowType.EQUAL, old[i])

    // 中段
    val lcsFits = midOld.size.toLong() * midNew.size <= MAX_LCS_CELLS
    when {
        midOld.isEmpty() && midNew.isEmpty() -> Unit

        lcsFits -> {
            val m = midOld.size
            val n = midNew.size
            // dp[i*(n+1)+j] = midOld[i..] 与 midNew[j..] 的 LCS 长度
            val dp = IntArray((m + 1) * (n + 1))
            for (i in m - 1 downTo 0) {
                for (j in n - 1 downTo 0) {
                    dp[i * (n + 1) + j] = if (midOld[i] == midNew[j]) {
                        dp[(i + 1) * (n + 1) + j + 1] + 1
                    } else {
                        maxOf(dp[(i + 1) * (n + 1) + j], dp[i * (n + 1) + j + 1])
                    }
                }
            }
            var i = 0
            var j = 0
            while (i < m && j < n) {
                when {
                    midOld[i] == midNew[j] -> {
                        rows += DiffRow(DiffRowType.EQUAL, midOld[i]); i++; j++
                    }

                    dp[(i + 1) * (n + 1) + j] >= dp[i * (n + 1) + j + 1] -> {
                        rows += DiffRow(DiffRowType.REMOVED, midOld[i]); i++
                    }

                    else -> {
                        rows += DiffRow(DiffRowType.ADDED, midNew[j]); j++
                    }
                }
            }
            while (i < m) {
                rows += DiffRow(DiffRowType.REMOVED, midOld[i]); i++
            }
            while (j < n) {
                rows += DiffRow(DiffRowType.ADDED, midNew[j]); j++
            }
        }

        // 超大中段：不对齐，整段移除 + 整段新增（行数由 maxRows 截断兜底）
        else -> {
            midOld.forEach { rows += DiffRow(DiffRowType.REMOVED, it) }
            midNew.forEach { rows += DiffRow(DiffRowType.ADDED, it) }
        }
    }

    // 尾部上下文：保留前 CONTEXT_LINES 行
    val tailLines = old.size - endOld
    for (k in endOld until minOf(endOld + CONTEXT_LINES, old.size)) {
        rows += DiffRow(DiffRowType.EQUAL, old[k])
    }
    if (tailLines > CONTEXT_LINES) rows += DiffRow(DiffRowType.SKIP)

    val truncated = rows.size > maxRows
    return LineDiffResult(rows.take(maxRows), truncated)
}
