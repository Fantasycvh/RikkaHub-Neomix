package app.androidrik.rikkahub.ui.theme

import android.graphics.Bitmap
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.*
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.ui.context.*
import app.androidrik.rikkahub.ui.hooks.*
import app.androidrik.rikkahub.ui.pages.setting.components.FEATURED_DESIGN_LANGUAGE_IDS
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.io.File
import kotlin.uuid.Uuid

/** Opt-in nativeIsolatedTests only. Real routes, settings, paged drawer and IME, no model requests. */
@OptIn(ExperimentalSharedTransitionApi::class)
class DesignLanguagePageTest {
    @get:Rule val compose = createAndroidComposeRule<SketchTestHostActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val decor get() = compose.activity.window.decorView
    private val output get() = File(context.filesDir, "style-pages").apply { mkdirs() }
    private val stack = mutableStateListOf<NavKey>()
    @Volatile private var rendered = ""
    private lateinit var store: SettingsStore

    @Test fun lightPages() = exercise(dark = false, scale = 1f)
    @Test fun darkPages() = exercise(dark = true, scale = 1f)
    @Test fun largeLightPages() = exercise(dark = false, scale = 1.6f)
    @Test fun largeDarkPages() = exercise(dark = true, scale = 1.6f)

    private fun exercise(dark: Boolean, scale: Float) = runBlocking {
        assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        val graph = GlobalContext.get()
        store = graph.get()
        store.awaitLoaded()
        val before = store.settingsFlow.value
        val repo = graph.get<ConversationRepository>()
        val model = Model(modelId = "offline", displayName = "Local model")
        val provider = ProviderSetting.OpenAI(name = "Offline", models = listOf(model), baseUrl = "https://invalid.example")
        val assistant = Assistant(name = "Studio", chatModelId = model.id)
        val history = (1..20).flatMap { n ->
            listOf(UIMessage.user("版本 $n 的界面有哪些变化？").toMessageNode(),
                UIMessage.assistant("第 $n 版\n\n会话列表保留阅读位置，输入时也能切换主题。").toMessageNode())
        }
        val chat = Conversation.ofId(Uuid.random(), assistant.id, history).copy(title = "界面设计笔记")
        val conversations = (1..32).map {
            Conversation.ofId(Uuid.random(), assistant.id, listOf(UIMessage.user("Memo $it").toMessageNode()))
                .copy(title = "Memo $it")
        } + chat
        val mode = (if (dark) "dark" else "light") + (if (scale > 1f) "-large" else "")
        try {
            store.update { it.copy(assistants = listOf(assistant), assistantId = assistant.id,
                providers = listOf(provider), chatModelId = model.id, fastModelId = model.id,
                enableAutoTitle = false, enableSuggestion = false, dynamicColor = false,
                displaySetting = DisplaySetting(appSkinId = "builtin.engineering")) }
            withTimeout(10_000) { store.settingsFlow.first { it.assistantId == assistant.id } }
            conversations.forEach { repo.insertConversation(it) }
            stack.add(Screen.Chat(chat.id.toString()))
            compose.runOnUiThread {
                compose.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
            compose.setContent {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    RikkahubTheme(if (dark) ColorMode.DARK else ColorMode.LIGHT) {
                        val settings by rememberUserSettingsState()
                        val skin = LocalAppSkin.current
                        val night = LocalDarkMode.current
                        val font = LocalDensity.current.fontScale
                        SideEffect {
                            check(night == dark && font == scale)
                            rendered = builtInAppSkins.firstOrNull { it.skin.normalized() == skin.skin }?.id.orEmpty()
                        }
                        val tts = rememberCustomTtsState()
                        val asr = rememberCustomAsrState()
                        SharedTransitionLayout {
                            CompositionLocalProvider(LocalSettings provides settings,
                                LocalNavController provides Navigator(stack), LocalSharedTransitionScope provides this,
                                LocalToaster provides rememberToasterState(), LocalTTSState provides tts, LocalASRState provides asr) {
                                Surface(Modifier.fillMaxSize()) {
                                    NavDisplay(stack, entryDecorators = listOf(
                                        rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
                                        onBack = {}, entryProvider = appEntryProvider())
                                }
                            }
                        }
                    }
                }
            }
            val input = compose.onNodeWithTag("chat_input")
            compose.waitUntil(30_000) { rendered == "builtin.engineering" &&
                compose.onAllNodesWithTag("chat_input").fetchSemanticsNodes().isNotEmpty() }
            val list = compose.onNodeWithTag("chat_list")
            compose.waitUntil(15_000) {
                compose.onAllNodes(hasTestTag("chat_row:${history.last().id}"), true).fetchSemanticsNodes().isNotEmpty()
            }
            list.performScrollToIndex(12)
            val chatRows: (SemanticsNode) -> String? = {
                it.config.getOrNull(SemanticsProperties.TestTag)?.takeIf { tag -> tag.startsWith("chat_row:") }
            }
            cycle(mode, "chat", chatRows) {
                val results = mutableListOf<TextLayoutResult>()
                compose.onNode(hasText("/", substring = true), useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                val layout = results.single()
                val full = layout.layoutInput.text.text
                val end = layout.getLineEnd(0, visibleEnd = true)
                val right = layout.getLineRight(0)
                val bottom = layout.getLineBottom(0)
                val detail = "$rendered $full end=$end bounds=$right,$bottom size=${layout.size} ellipsis=${layout.isLineEllipsized(0)}"
                assertTrue("Token counts clipped: $detail", !layout.isLineEllipsized(0) &&
                    end == full.length && right <= layout.size.width + 1f && bottom <= layout.size.height + 1f)
            }
            input.performTouchInput { click() }.performTextInput("保留 draft 42")
            compose.waitUntil(10_000) { imeVisible() }
            cycle(mode, "ime", chatRows) {
                input.assertIsFocused().assertTextContains("保留 draft 42")
                assertTrue("Keyboard dismissed", imeVisible())
            }
            input.performTextInput("!")
            input.assertTextContains("保留 draft 42!")
            input.performTextClearance()
            compose.runOnUiThread {
                ViewCompat.getWindowInsetsController(decor)?.hide(WindowInsetsCompat.Type.ime())
            }
            compose.waitUntil(10_000) { !imeVisible() }
            compose.onNodeWithContentDescription("Messages").performClick()
            val memo = hasText("Memo ", substring = true)
            compose.waitUntil(15_000) { compose.onAllNodes(memo).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(memo)).performScrollToIndex(12)
            cycle(mode, "drawer", { node -> label(node)?.takeIf { it.startsWith("Memo ") } })
            compose.runOnIdle { stack.add(Screen.Setting) }
            val heading = context.getString(R.string.setting_page_general_settings)
            compose.onNodeWithText(heading).performScrollTo().assertIsDisplayed()
            cycle(mode, "settings", { node -> label(node)?.takeIf { it == heading } }) {
                val system = context.getString(R.string.setting_page_color_mode_system)
                compose.onNode(hasText(system) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).assertIsDisplayed()
                    .assertHeightIsAtLeast(48.dp)
            }
        } finally {
            compose.activityRule.scenario.close()
            store.update { it.copy(
                assistants = before.assistants, assistantId = before.assistantId,
                providers = before.providers, chatModelId = before.chatModelId, fastModelId = before.fastModelId,
                enableAutoTitle = before.enableAutoTitle, enableSuggestion = before.enableSuggestion,
                dynamicColor = before.dynamicColor, displaySetting = before.displaySetting,
            ) }
            conversations.forEach { item -> repo.getConversationById(item.id)?.let { repo.deleteConversation(it) } }
        }
    }

    private fun label(node: SemanticsNode) =
        node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text

    private fun imeVisible() =
        ViewCompat.getRootWindowInsets(decor)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    // Observe the layout actually drawn, including transient frames before Compose reports idle.
    private suspend fun cycle(
        mode: String,
        page: String,
        key: (SemanticsNode) -> String?,
        verify: () -> Unit = {},
    ) {
        val root = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val view = decor
        val trace = File(output, "$mode-$page.csv")
        trace.writeText("target,rendered,first,top,ime\n")
        fun firstVisible(): Pair<String, Int>? {
            var first: Pair<String, Int>? = null
            fun visit(node: SemanticsNode) {
                val id = key(node)
                if (id != null && !node.boundsInRoot.isEmpty) {
                    val y = node.positionInRoot.y.toInt()
                    if (first == null || y < first!!.second) first = id to y
                }
                node.children.forEach(::visit)
            }
            visit(root)
            return first
        }
        for (id in FEATURED_DESIGN_LANGUAGE_IDS) {
            val preset = builtInAppSkins.single { it.id == id }
            val frames = mutableListOf<String>()
            val anchors = mutableListOf<Pair<String, Int>?>()
            val listener = ViewTreeObserver.OnDrawListener {
                val row = firstVisible()
                anchors += row
                frames += "$id,$rendered,${row?.first},${row?.second},${imeVisible()}"
            }
            val before = compose.runOnIdle {
                val anchor = requireNotNull(firstVisible()) { "$page has no visible row" }
                view.viewTreeObserver.addOnDrawListener(listener)
                anchor
            }
            try {
                store.update { settings ->
                    val display = settings.displaySetting
                    settings.copy(displaySetting = display.skinTarget(preset).applyTo(display))
                }
                compose.waitUntil(10_000) { rendered == id }
                compose.waitForIdle()
                verify()
                val image = compose.onRoot().captureToImage().asAndroidBitmap()
                // Compose capture excludes the system keyboard. Omit the part of the app behind it.
                val bottom = compose.runOnUiThread {
                    ViewCompat.getRootWindowInsets(view)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
                }
                val visible = if (bottom in 1 until image.height) {
                    Bitmap.createBitmap(image, 0, 0, image.width, image.height - bottom)
                } else image
                File(output, "$mode-$page-${id.removePrefix("builtin.")}.png").outputStream().use {
                    check(visible.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally {
                compose.runOnUiThread { view.viewTreeObserver.removeOnDrawListener(listener) }
                trace.appendText(frames.joinToString("\n", postfix = "\n"))
            }
            assertTrue("$page $id did not draw", frames.any { it.startsWith("$id,$id,") })
            assertTrue("$page $id lost anchor $before: $anchors", anchors.all { it?.first == before.first })
            // Padding and line heights can move the row. It must never jump out and back.
            val tops = listOf(before.second) + anchors.map { requireNotNull(it).second }
            val travel = tops.zipWithNext().sumOf { (a, b) -> kotlin.math.abs(a - b) }
            val direct = kotlin.math.abs(tops.first() - tops.last())
            assertTrue("$page $id bounced: $tops", travel <= direct + 4)
            if (page == "ime") assertTrue("$id lost IME", frames.all { it.endsWith(",true") })
        }
    }
}
