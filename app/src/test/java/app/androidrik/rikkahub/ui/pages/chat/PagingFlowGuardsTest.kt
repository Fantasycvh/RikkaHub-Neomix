package app.androidrik.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 会话抽屉分页流的**形态护栏**，对应 2026-10-04 的一台真机崩溃：
 *
 * ```
 * java.lang.IllegalStateException: Attempt to collect twice from pageEventFlow,
 * which is an illegal operation. Did you forget to call Flow<PagingData<*>>.cachedIn(coroutineScope)?
 * ```
 *
 * 起因不是漏了 `cachedIn`（它一直在末尾），而是 `combine` 用**同一个** PagingData 重新包了一层：
 *
 * ```kotlin
 * .flatMapLatest { ... Pager ... }
 * .combine(customOrderActive) { pagingData, customOrder -> pagingData to customOrder }
 * .map { (pagingData, customOrder) -> pagingData.map {}.insertSeparators { ... } }   // ← 二次收集
 * .cachedIn(viewModelScope)
 * ```
 *
 * `PagingData` 承载的是**单次可收集**的 `PageFetcherSnapshot.pageEventFlow`，对它再套一层
 * `map`/`insertSeparators` 不会产生新快照；标志一变就拿着旧快照再收集一次 ⇒ 崩溃。
 * 而那条路径（某档首次落值，标志 false→true）是**每个自定义顺序用户都会走**的一步。
 *
 * 约束：**包装 PagingData 的运算符只能出现在创建 Pager 的那个 `flatMapLatest` 内**，
 * 非分页标志要作为 `flatMapLatest` 的 key（变化时新建 Pager ⇒ 新快照）。
 *
 * map 和 insertSeparators 已抽到与 IM 首页共用的 withConversationHeaders。
 * 文本扫描只约束抽屉调用它的位置和参数，分组规则由 ConversationHeadersTest 验证。
 */
class PagingFlowGuardsTest {

    private fun source(path: String): String {
        val candidates = listOf("src/main/java/$path", "app/src/main/java/$path")
        val file = candidates.map(::File).firstOrNull { it.exists() }
            ?: error("找不到 $path（测试工作目录=${File(".").absolutePath}）")
        return file.readText()
    }

    private fun vmSource(): String = codeLines(source("app/androidrik/rikkahub/ui/pages/chat/ChatDrawerVM.kt"))
        .joinToString("\n")

    private val headerCall = Regex("""\.\s*withConversationHeaders\s*\(""")

    /** 匹配调用的左括号，避免从 flatMapLatest 的 import 开始误取整个类。 */
    private fun flatMapLatestBlocks(src: String): List<String> =
        Regex("""\.flatMapLatest\s*\{""").findAll(src).map { call ->
            val open = call.range.last
            var depth = 0
            for (cursor in open until src.length) {
                when (src[cursor]) {
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return@map src.substring(open, cursor + 1)
                    }
                }
            }
            error("flatMapLatest 块未闭合，位置 $open")
        }.toList()

    /** 只保留真实代码行（丢掉注释行），避免注释里的示例被当成违规。 */
    private fun codeLines(src: String): List<String> = src.lines()
        .filterNot { line ->
            val t = line.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }

    /** 唯一的「创建会话分页 Pager」的 flatMapLatest 块。 */
    private fun pagerBlock(): String {
        val blocks = flatMapLatestBlocks(vmSource()).filter {
            it.contains("ConversationsOfAssistantPaging(") || it.contains("ConversationsOfFolderPaging(")
        }
        assertEquals("ChatDrawerVM 里应当只有一处创建会话分页 Pager 的 flatMapLatest", 1, blocks.size)
        return blocks.single()
    }

    @Test
    fun `flatMapLatest 的导入不能让块外包装混入分页块`() {
        val sample = """
            import kotlinx.coroutines.flow.flatMapLatest
            class Drawer {
                val rows = keys.flatMapLatest { key -> pager(key) }
                    .map { it.withConversationHeaders() }
            }
        """.trimIndent()
        assertEquals(listOf("{ key -> pager(key) }"), flatMapLatestBlocks(sample))
    }

    @Test
    fun `PagingData 的包装必须发生在创建 Pager 的 flatMapLatest 内`() {
        val block = pagerBlock()
        assertEquals(
            "每个新 Pager 的分页数据都应在 flatMapLatest 内包装一次",
            1,
            headerCall.findAll(block).count(),
        )
        assertEquals(
            "抽屉不得在 Pager 块外再次包装同一份 PagingData",
            1,
            headerCall.findAll(vmSource()).count(),
        )
        assertFalse(
            "抽屉应通过共享的 withConversationHeaders 插入分组头",
            Regex("""\.\s*insertSeparators\b""").containsMatchIn(vmSource()),
        )
    }

    @Test
    fun `禁止把 PagingData 交给 combine 换标志`() {
        val offenders = vmSource().lines().filter { it.contains("combine(") && it.contains("pagingData") }
        assertTrue("分页流上不得用 combine 换非分页标志：$offenders", offenders.isEmpty())
        assertFalse(
            "旧形状（combine 出 pagingData to customOrder）会二次收集 pageEventFlow",
            vmSource().contains(".combine(customOrderActive) { pagingData"),
        )
    }

    @Test
    fun `自定义顺序标志是分页 flatMapLatest 的 key`() {
        assertTrue(
            "分页流应由 (助手, 文件夹, 自定义顺序) 三者共同驱动",
            Regex(
                """combine\(assistantIdFlow, _selectedFolderId, customOrderActive\) \{[\s\S]{0,120}?Triple\("""
            ).containsMatchIn(vmSource()),
        )
        assertTrue(
            "标志必须出现在 flatMapLatest 的入参里（变化 ⇒ 新建 Pager）",
            Regex("""^\{\s*\(assistantId, folderId, customOrder\)\s*->""").containsMatchIn(pagerBlock()),
        )
        assertTrue(
            "日期分组头开关必须取自该 key，而不是流外变量",
            Regex("""\.withConversationHeaders\s*\(\s*wantDateHeader\s*=\s*!\s*customOrder\s*,?\s*\)""")
                .containsMatchIn(pagerBlock()),
        )
    }
}
