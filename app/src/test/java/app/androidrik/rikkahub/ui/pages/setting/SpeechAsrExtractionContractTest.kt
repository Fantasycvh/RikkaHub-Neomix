package app.androidrik.rikkahub.ui.pages.setting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC IA-RoundA §9.1 长文件棘轮 + `longfile_decisions.json` `SettingSpeechPage.kt` 拆分裁决的表征契约测试。
 * 钉住 ASR 提供商列表/新增按钮/提供商卡片在纯抽取前后行为契约不变：Tab 宿主与 innerTabState、稳定 key、
 * 拖动落盘顺序、停用当前选中项自动切到首个启用项、删除选中项回落、新增头插且补默认选中、锚点 id 保留。
 */
class SpeechAsrExtractionContractTest {

    private fun readMainIfExists(relativePath: String): String? {
        val candidates = listOf(
            File("src/main/java/$relativePath"),
            File("app/src/main/java/$relativePath"),
        )
        return candidates.firstOrNull { it.isFile }?.readText()?.replace("\r\n", "\n")
    }

    private fun readMain(relativePath: String): String =
        readMainIfExists(relativePath) ?: error("Missing source $relativePath")

    private fun assertOrder(source: String, tokens: List<String>) {
        var cursor = -1
        for (token in tokens) {
            val idx = source.indexOf(token, startIndex = cursor + 1)
            assertTrue("Expected '$token' after offset $cursor", idx > cursor)
            cursor = idx
        }
    }

    private fun functionBlock(source: String, header: String): String {
        val start = source.indexOf(header)
        assertTrue("Missing function header: $header", start >= 0)
        val nextComposable = source.indexOf("\n@Composable\n", start + header.length)
        return if (nextComposable >= 0) source.substring(start, nextComposable) else source.substring(start)
    }

    @Test
    fun `SPEC IA-RoundA 9-1 speech host keeps innerTabState add-provider head insert and ASR wiring`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingSpeechPage.kt")
        assertTrue(host.contains("fun SettingSpeechPage(vm: SettingVM = koinViewModel(), innerTabState: MutableIntState? = null)"))
        assertTrue(host.contains("val fallbackInnerTab = rememberSaveable { mutableIntStateOf(0) }"))
        assertTrue(host.contains("var selectedPage by (innerTabState ?: fallbackInnerTab)"))
        val mediaHost = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingMediaPage.kt")
        assertTrue(mediaHost.contains("rememberSettingRevealHost("))
        assertTrue(mediaHost.contains("innerTabState = speechInnerTab"))

        // 顶栏新增按钮按当前 Tab 分发，ASR 新增仍为头插且仅在未选默认 ASR 时补 selectedASRProviderId
        val addLambda = host.substring(
            host.indexOf("val addProvider: @Composable () -> Unit = {"),
            host.indexOf("val speechContent:"),
        )
        assertOrder(
            addLambda,
            listOf(
                "if (selectedPage == 0)",
                "AddTTSProviderButton",
                "} else {",
                "AddASRProviderButton",
                "asrProviders = listOf(it) + settings.asrProviders",
                "selectedASRProviderId = settings.selectedASRProviderId ?: it.id",
            ),
        )
        assertFalse(addLambda.contains("selectedPage = "))

        // 主内容按 0=TTS 1=ASR 分支，回调通道不变
        val content = host.substring(
            host.indexOf("val speechContent: @Composable (Modifier) -> Unit = {"),
            host.indexOf("// Edit TTS Provider Bottom Sheet"),
        )
        assertOrder(content, listOf("0 -> TTSProviderList(", "onUpdateSettings = vm::updateSettings", "1 -> ASRProviderList(", "onUpdateSettings = vm::updateSettings"))
        assertTrue(host.contains("speech_tab_tts"))
        assertTrue(host.contains("speech_tab_asr"))
        assertTrue(host.contains("editingASRProvider?.let { provider ->"))
        assertTrue(host.contains("ASRProviderConfigure("))
        assertTrue(host.contains("if (it.id == provider.id) currentProvider else it"))
    }

    @Test
    fun `SPEC IA-RoundA 9-1 ASR list item and add button behavior is declared exactly once with anchors`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingSpeechPage.kt")
        val asrFile = readMainIfExists("app/androidrik/rikkahub/ui/pages/setting/SpeechAsrProviders.kt").orEmpty()
        val combined = host + "\n" + asrFile

        assertEquals(1, Regex("(?m)^(?:private |internal )?fun ASRProviderList\\(").findAll(combined).count())
        assertEquals(1, Regex("(?m)^(?:private |internal )?fun AddASRProviderButton\\(").findAll(combined).count())
        assertEquals(1, Regex("(?m)^(?:private |internal )?fun ASRProviderItem\\(").findAll(combined).count())

        val listBlock = functionBlock(combined, "fun ASRProviderList(")
        assertOrder(
            listBlock,
            listOf(
                "rememberLazyListState()",
                "remember { DragOrderState<ASRProviderSetting>() }",
                "rememberReorderableLazyListState(lazyListState)",
                "asrDragOrder.onMove(settings.asrProviders)",
                "LaunchedEffect(settings.asrProviders)",
                "asrDragOrder.syncFromSource(settings.asrProviders)",
                "key = { it.id }",
                "key = provider.id",
                "onDragStopped = {",
                "asrDragOrder.onDragStopped { order ->",
                "asrProviders = order",
                "isSelected = settings.selectedASRProviderId == provider.id",
                "onSelect = {",
                "selectedASRProviderId = provider.id",
                "onToggleEnabled = { enabled ->",
                "it.withEnabled(enabled)",
                "newProviders.firstOrNull { it.enabled }?.id ?: settings.selectedASRProviderId",
                "onEdit = {",
                "onEdit(provider)",
                "onDelete = {",
                "val newProviders = settings.asrProviders - provider",
                "newProviders.firstOrNull()?.id",
                "asrProviders = newProviders,",
                "selectedASRProviderId = newSelectedId",
            ),
        )
        assertTrue(listBlock.contains(".imePadding()"))
        assertFalse("Lazy item key must never use content hash", listBlock.contains("hashCode()"))

        val addBlock = functionBlock(combined, "fun AddASRProviderButton(")
        assertTrue(addBlock.contains("Modifier.settingAnchor(\"media.asr_add_provider\")"))
        assertOrder(
            addBlock,
            listOf(
                "var showBottomSheet by remember { mutableStateOf(false) }",
                "var showTypeMenu by remember { mutableStateOf(false) }",
                "ASRProviderSetting.OpenAIRealtime()",
                "ASRProviderSetting.DashScope()",
                "ASRProviderSetting.Volcengine()",
                "ASRProviderSetting.MiMo()",
                "ASRProviderSetting.Step()",
                "ASRProviderSetting.DeepSeek()",
                "ModalBottomSheet(",
                "ASRProviderConfigure(",
                "onAdd(currentProvider)",
                "showBottomSheet = false",
            ),
        )

        val itemBlock = functionBlock(combined, "fun ASRProviderItem(")
        assertOrder(
            itemBlock,
            listOf(
                "provider.name.ifEmpty { stringResource(R.string.setting_asr_page_default_name) }",
                "is ASRProviderSetting.OpenAIRealtime -> \"OpenAI Realtime\"",
                "is ASRProviderSetting.DeepSeek -> \"DeepSeek\"",
                "RadioButton(",
                "dragHandle()",
                "Tag(type = TagType.SUCCESS)",
                "Tag(type = TagType.DEFAULT)",
                "checked = provider.enabled",
                "onCheckedChange = onToggleEnabled",
                "onEdit()",
                "onDelete()",
            ),
        )

        if (asrFile.isNotEmpty()) {
            assertTrue("SettingSpeechPage.kt must be below 800 after extraction, got ${host.lines().size}", host.lines().size < 800)
            assertTrue("SpeechAsrProviders.kt must be below 800, got ${asrFile.lines().size}", asrFile.lines().size < 800)
            assertFalse(host.contains("fun ASRProviderList("))
            assertFalse(host.contains("fun ASRProviderItem("))
            assertFalse(host.contains("fun AddASRProviderButton("))
        }
    }
}
