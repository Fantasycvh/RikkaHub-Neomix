package app.androidrik.rikkahub.utils

import android.os.Bundle
import android.os.Parcel
import android.util.Log

/**
 * saved state 的体积闸门（L3Hub `661a3bc07` 移植）。
 *
 * 切后台、转屏、多开面板的时候，整包 saved state 会跟着 `activityStopped` 走 Binder
 * 递给系统，单笔事务上限约 1MB。超了就是
 * `TransactionTooLargeException: data parcel size ...`——整包作废之外，
 * 还常常连累进程被系统收拾：切回来是冷启动，草稿、滚动位置、展开状态全丢。
 *
 * 逐处把「用户正文写进 rememberSaveable」改掉是治根（长文本改用 [rememberSaveableText]），
 * 但页面很多、很容易漏；这里再放一道总闸：**宁可让某一页的状态不恢复，也不让整包超限。**
 * 摘的都是叶子（具体某个值），容器结构原封不动，`consumeRestored` 拿不到那一条
 * 就当没有、走默认值——这本来就是 Compose saveable 允许的情形。
 */
object SavedStateBudget {
    /** Binder 每进程 1MB 共享缓冲，单笔事务还要扣掉头部 */
    const val BINDER_LIMIT_BYTES = 1024 * 1024

    /** 留 300KB 给框架自己：activity-result、ViewModel、view hierarchy */
    const val DEFAULT_LIMIT_BYTES = 700 * 1024

    /**
     * 估算到这个水位才真去 parcel 一遍量体积。
     * 正常一次保存才十几 KB，不该为了它多写一趟 IPC 缓冲。
     */
    private const val MEASURE_TRIGGER_RATIO = 0.9f

    private const val MAX_DEPTH = 8

    /** 摘完一轮可能还差一点（容器头、对齐），多来几轮；四轮足够落地 */
    private const val MAX_TRIM_ROUNDS = 4

    private const val TAG = "SavedStateBudget"

    /**
     * 把 [outState] 压回预算内，返回被摘掉的键路径。
     *
     * [measure] 与 [onTrim] 可注入，单测就不必依赖 Parcel 的体积精度。
     */
    fun trim(
        outState: Bundle,
        limitBytes: Int = DEFAULT_LIMIT_BYTES,
        // 量体积失败就退回估算：保存路径上宁可少摘一点也不该抛
        measure: (Bundle) -> Int = { bundle ->
            runCatching { parcelSizeOf(bundle) }.getOrDefault(estimateSize(bundle))
        },
        onTrim: (path: String, bytes: Int) -> Unit = { path, bytes ->
            Log.w(TAG, "saved state 超预算，摘掉 $path（$bytes 字节）")
        },
    ): List<String> {
        // 先走便宜的算术估算；小包直接放行，一个 Parcel 都不开
        if (estimateSize(outState) <= (limitBytes * MEASURE_TRIGGER_RATIO).toInt()) return emptyList()
        if (measure(outState) <= limitBytes) return emptyList()

        val dropped = mutableListOf<String>()
        var round = 0
        while (round++ < MAX_TRIM_ROUNDS && measure(outState) > limitBytes) {
            val leaves = collectLeaves(outState)
            val plan = planSavedStateTrim(leaves.map { it.first }, limitBytes)
            if (plan.isEmpty()) break

            plan.forEach { leaf ->
                val (owner, key) = leaves.first { it.first.path == leaf.path }.second
                owner.remove(key)
                dropped += leaf.path
                onTrim(leaf.path, leaf.bytes)
            }
        }
        return dropped
    }

    /** 叶子估算之和。便宜、不碰 Parcel，平时只用这一个。 */
    internal fun estimateSize(bundle: Bundle): Int = estimateBundle(bundle, 0)

    private fun estimateBundle(bundle: Bundle, depth: Int): Int {
        if (depth > MAX_DEPTH) return 0
        var total = 0
        for (key in bundle.keySet()) {
            val value = bundle.get(key) ?: continue
            total += if (value is Bundle) {
                estimateBundle(value, depth + 1)
            } else {
                estimateValue(value)
            }
            total += key.length * 2 + 8
        }
        return total
    }

    private fun estimateValue(value: Any?): Int = when (value) {
        null -> 0
        is String -> 4 + value.length * 2
        is ByteArray -> value.size + 8
        is IntArray -> value.size * 4 + 8
        is LongArray -> value.size * 8 + 8
        is FloatArray -> value.size * 4 + 8
        is DoubleArray -> value.size * 8 + 8
        is BooleanArray -> value.size + 8
        is CharArray -> value.size * 2 + 8
        is Int, is Long, is Float, is Double, is Boolean, is Short, is Byte -> 16
        else -> runCatching { parcelSizeOfValue(value) }.getOrDefault(1024)
    }

    /**
     * 摊平成一串叶子。Bundle 与 Bundle[] 都是容器，只往里走，不整块摘——
     * 整块摘掉会让上层恢复时看不懂结构。
     */
    private fun collectLeaves(root: Bundle): List<Pair<SavedStateLeaf, Pair<Bundle, String>>> {
        val out = mutableListOf<Pair<SavedStateLeaf, Pair<Bundle, String>>>()
        fun visit(bundle: Bundle, prefix: String, depth: Int) {
            if (depth > MAX_DEPTH) return
            for (key in bundle.keySet().toList()) {
                val value = bundle.get(key) ?: continue
                val path = if (prefix.isEmpty()) key else "$prefix/$key"
                when {
                    value is Bundle -> visit(value, path, depth + 1)
                    value is Array<*> && value.all { it is Bundle } -> {
                        value.forEachIndexed { index, item ->
                            visit(item as Bundle, "$path[$index]", depth + 1)
                        }
                    }
                    else -> out += SavedStateLeaf(
                        path = path,
                        bytes = estimateValue(value),
                        isFrameworkOwned = path.split('/').any { it.startsWith("android:") },
                    ) to (bundle to key)
                }
            }
        }
        visit(root, "", 0)
        return out
    }
}

private fun parcelSizeOf(bundle: Bundle): Int {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(bundle)
        parcel.dataSize()
    } finally {
        parcel.recycle()
    }
}

private fun parcelSizeOfValue(value: Any?): Int {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeValue(value)
        parcel.dataSize()
    } finally {
        parcel.recycle()
    }
}
