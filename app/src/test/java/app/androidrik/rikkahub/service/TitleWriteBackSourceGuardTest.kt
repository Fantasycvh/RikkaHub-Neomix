package app.androidrik.rikkahub.service

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ③ 的**源码级守卫**：自动标题 / 聊天建议的回写必须走「单列写原语」，不得整对象写回。
 *
 * 2026-12-13 P9 拆分后，`generateTitle` / `generateSuggestion` 核心逻辑迁至 [ChatAuxiliaryGenerator]；
 * 第五轮 Koin 收口后，`AuxMetadataStore` 由具名类 [ChatAuxMetadataStore] 落地经 `ChatSessionStore.updateMetadata`
 * 连到 [ChatService.updateConversationMetadata]。本守卫同步校验整条 4 跳回写链。
 */
class TitleWriteBackSourceGuardTest {

    private fun mainSource(relative: String): String {
        val file = listOf(
            "src/main/java/$relative",
            "app/src/main/java/$relative",
        ).map(::File).firstOrNull { it.exists() }
            ?: error("找不到 $relative（工作目录=${File(".").absolutePath}）")
        return file.readText().replace("\r\n", "\n")
    }

    private fun serviceSource(fileName: String): String =
        mainSource("app/androidrik/rikkahub/service/$fileName")

    /** 截出类成员 `suspend fun <name>(` 到下一个同级 `suspend fun` / 文件尾之间的源码。 */
    private fun functionBody(source: String, name: String): String {
        val marker = "\n    suspend fun $name("
        val start = source.indexOf(marker)
        check(start >= 0) { "源码里找不到 suspend fun $name" }
        val next = source.indexOf("\n    suspend fun ", start + marker.length)
            .let { if (it < 0) source.length else it }
        return source.substring(start + 1, next)
    }

    /** 截出 [ChatAuxMetadataStore] 内 `override suspend fun <name>(` 到下一个同级 `override suspend fun` / 类尾的源码。 */
    private fun adapterFunctionBody(adapterBlock: String, name: String): String {
        val marker = "\n    override suspend fun $name("
        val start = adapterBlock.indexOf(marker)
        check(start >= 0) { "ChatAuxMetadataStore 里找不到 override suspend fun $name" }
        val next = adapterBlock.indexOf("\n    override suspend fun ", start + marker.length)
            .let { if (it < 0) adapterBlock.length else it }
        return adapterBlock.substring(start + 1, next)
    }

    private fun auxMetadataStoreBlock(adaptersSource: String): String {
        val marker = "internal class ChatAuxMetadataStore("
        val start = adaptersSource.indexOf(marker)
        check(start >= 0) { "ChatServiceKoinAdapters.kt 里找不到 $marker" }
        val end = adaptersSource.indexOf("\n}\n", start)
        check(end > start) { "ChatServiceKoinAdapters.kt 里找不到 ChatAuxMetadataStore 结束边界" }
        return adaptersSource.substring(start, end)
    }

    @Test
    fun `generateTitle writes the title column only`() {
        val generatorSource = serviceSource("ChatAuxiliaryGenerator.kt")
        val body = functionBody(generatorSource, "generateTitle")
        assertTrue(
            "ChatAuxiliaryGenerator.generateTitle 必须走 metadataStore.updateTitle(：$body",
            "metadataStore.updateTitle(" in body,
        )
        assertFalse(
            "自动标题不得重新读 DB 整对象当基线（会把生成中的在途正文盖掉）：$body",
            "getConversationById(" in body,
        )
        assertFalse(
            "自动标题不得整对象写回（saveConversation）：$body",
            "saveConversation(" in body,
        )

        val chatService = serviceSource("ChatService.kt")
        val delegate = functionBody(chatService, "generateTitle")
        assertTrue("ChatService.generateTitle 必须委托给 auxiliaryGenerator", "auxiliaryGenerator.generateTitle(" in delegate)
        val adapter = adapterFunctionBody(auxMetadataStoreBlock(serviceSource("ChatServiceKoinAdapters.kt")), "updateTitle")
        assertFalse("updateTitle 切片不能越界串到 updateSuggestions：$adapter", "override suspend fun updateSuggestions(" in adapter)
        assertTrue("自动标题必须走单列写原语 conversationRepo.updateTitle(：$adapter", "conversationRepo.updateTitle(" in adapter)
        assertFalse("不得读 DB 整对象：$adapter", "getConversationById(" in adapter)
        assertFalse("不得整对象写回：$adapter", "saveConversation(" in adapter)
    }

    @Test
    fun `generateSuggestion writes the suggestions column only`() {
        val generatorSource = serviceSource("ChatAuxiliaryGenerator.kt")
        val body = functionBody(generatorSource, "generateSuggestion")
        assertTrue(
            "ChatAuxiliaryGenerator.generateSuggestion 必须走 metadataStore.updateSuggestions(：$body",
            "metadataStore.updateSuggestions(" in body,
        )
        assertFalse(
            "聊天建议不得重新读 DB 整对象当基线：$body",
            "getConversationById(" in body,
        )
        assertFalse(
            "聊天建议不得整对象写回（saveConversation）：$body",
            "saveConversation(" in body,
        )

        val chatService = serviceSource("ChatService.kt")
        val delegate = functionBody(chatService, "generateSuggestion")
        assertTrue("ChatService.generateSuggestion 必须委托给 auxiliaryGenerator", "auxiliaryGenerator.generateSuggestion(" in delegate)
        val adapter = adapterFunctionBody(auxMetadataStoreBlock(serviceSource("ChatServiceKoinAdapters.kt")), "updateSuggestions")
        assertTrue("聊天建议必须走单列写原语 conversationRepo.updateChatSuggestions(：$adapter", "conversationRepo.updateChatSuggestions(" in adapter)
        assertFalse("不得读 DB 整对象：$adapter", "getConversationById(" in adapter)
        assertFalse("不得整对象写回：$adapter", "saveConversation(" in adapter)
    }

    @Test
    fun `both write-backs go through the shared metadata entry point`() {
        val adapterBlock = auxMetadataStoreBlock(serviceSource("ChatServiceKoinAdapters.kt"))
        listOf("updateTitle", "updateSuggestions").forEach { name ->
            val body = adapterFunctionBody(adapterBlock, name)
            assertTrue(
                "$name 必须走 sessions.updateMetadata（基线 = 当前内存值）：$body",
                "sessions.updateMetadata(" in body,
            )
        }
        val chatService = serviceSource("ChatService.kt")
        val sessionStoreBlock = chatService.substringAfter("internal val sessionStore: ChatSessionStore")
            .substringBefore("\n    }")
        assertTrue(
            "ChatService.sessionStore.updateMetadata 必须委托给 updateConversationMetadata",
            "override suspend fun updateMetadata(" in sessionStoreBlock &&
                "updateConversationMetadata(conversationId, update, persist)" in sessionStoreBlock,
        )
        val moduleSource = mainSource("app/androidrik/rikkahub/di/ChatServiceModule.kt")
        assertTrue(
            "ChatServiceModule 必须将 ChatAuxMetadataStore 绑定为 AuxMetadataStore",
            "single<AuxMetadataStore>" in moduleSource && "ChatAuxMetadataStore(" in moduleSource,
        )
    }
}
