package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.Role
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RegexJsonExportDeviceTest {
    @get:Rule
    val rule = createAndroidComposeRule<SketchTestHostActivity>()

    @Test
    fun collapsedCardKeepsLargeReplacementOutOfSavedStateAndAvailableForExport() {
        val replacement = "R".repeat(1_100_000)
        val regex = AssistantRegex(name = "Large imported script", findRegex = "(x)", replaceString = replacement)
        val registry = SaveableStateRegistry(null) { true }
        var draft: (() -> AssistantRegex)? = null
        mountCard(
            regexState = mutableStateOf(regex),
            onExportRegex = {},
            onRegisterExportDraft = { _, provider -> draft = provider },
            saveableStateRegistry = registry,
        )
        rule.runOnIdle {
            // This is the same registry snapshot Activity saved state collects on backgrounding.
            assertTrue("Large field was copied into the Bundle", registry.performSave().toString().length < 10_000)
            assertEquals(replacement, requireNotNull(draft).invoke().replaceString)
        }
    }

    @Test
    fun expandedCardExportsLatestTextDraftBeforePersistenceProjectionUpdates() {
        val initial = AssistantRegex(
            name = "Persisted name",
            findRegex = "/old/i",
            replaceString = "Persisted replacement",
        )
        val regexState = mutableStateOf(initial)
        val exported = mutableStateOf<AssistantRegex?>(null)
        var retainedDraftProvider: (() -> AssistantRegex)? = null

        mountCard(
            regexState = regexState,
            onExportRegex = { exported.value = it },
            onRegisterExportDraft = { _, provider ->
                if (provider != null) retainedDraftProvider = provider
            },
        )

        expandCard(initial.name)
        replaceField("Regex name", "Unsaved draft name")
        replaceField("Find regex", "/latest/i")
        replaceField("Replace string", "Latest replacement")

        rule.onNodeWithText("导出 JSON").performScrollTo().performClick()
        rule.runOnIdle {
            val result = requireNotNull(exported.value)
            assertEquals("Unsaved draft name", result.name)
            assertEquals("/latest/i", result.findRegex)
            assertEquals("Latest replacement", result.replaceString)
            assertEquals(false, result.replaceAll)
            assertEquals("Persisted name", regexState.value.name)
            assertEquals("/old/i", regexState.value.findRegex)
            assertEquals("Persisted replacement", regexState.value.replaceString)
        }
    }

    @Test
    fun registeredProviderExportsLatestDraftAfterCollapseAndReopen() {
        val initial = AssistantRegex(
            name = "Persisted name",
            findRegex = "/old/i",
            replaceString = "Persisted replacement",
        )
        val regexState = mutableStateOf(initial)
        val exported = mutableStateOf<AssistantRegex?>(null)
        var retainedDraftProvider: (() -> AssistantRegex)? = null

        mountCard(
            regexState = regexState,
            onExportRegex = { exported.value = it },
            onRegisterExportDraft = { _, provider ->
                if (provider != null) retainedDraftProvider = provider
            },
        )

        expandCard(initial.name)
        replaceField("Regex name", "Collapsed draft name")
        replaceField("Find regex", "/latest/gi")
        replaceField("Replace string", "Collapsed replacement")
        rule.waitForIdle()

        // The stable card keeps the same draft provider across collapse/reopen.
        collapseCard()
        rule.runOnIdle {
            val result = requireNotNull(retainedDraftProvider).invoke()
            assertEquals("Collapsed draft name", result.name)
            assertEquals("/latest/gi", result.findRegex)
            assertEquals("Collapsed replacement", result.replaceString)
            assertEquals(true, result.replaceAll)
            assertEquals("Persisted name", regexState.value.name)
            assertEquals("/old/i", regexState.value.findRegex)
            assertEquals("Persisted replacement", regexState.value.replaceString)
        }

        // The projection is intentionally stale, so the collapsed header still shows the persisted name.
        expandCard(initial.name)
        rule.onNodeWithText("导出 JSON").performScrollTo().performClick()
        rule.runOnIdle {
            val result = requireNotNull(exported.value)
            assertEquals("Collapsed draft name", result.name)
            assertEquals("/latest/gi", result.findRegex)
            assertEquals("Collapsed replacement", result.replaceString)
            assertEquals(true, result.replaceAll)
            assertEquals("Persisted name", regexState.value.name)
            assertEquals("/old/i", regexState.value.findRegex)
            assertEquals("Persisted replacement", regexState.value.replaceString)
        }
    }

    private fun mountCard(
        regexState: androidx.compose.runtime.MutableState<AssistantRegex>,
        onExportRegex: (AssistantRegex) -> Unit,
        onRegisterExportDraft: (kotlin.uuid.Uuid, (() -> AssistantRegex)?) -> Unit,
        saveableStateRegistry: SaveableStateRegistry = SaveableStateRegistry(null) { true },
    ) {
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalSettings provides Settings.dummy(),
                    LocalSaveableStateRegistry provides saveableStateRegistry,
                ) {
                    Column(
                        modifier = Modifier
                            .imePadding()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        AssistantRegexCard(
                            regex = regexState.value,
                            onDeleteRegex = {},
                            onExportRegex = onExportRegex,
                            exportEnabled = true,
                            onRegisterExportDraft = onRegisterExportDraft,
                            onRegexNameChange = { _, _ -> },
                            onRegexFindRegexChange = { _, _ -> },
                            onRegexReplaceStringChange = { _, _ -> },
                            onRegexTrimStringsChange = { _, _ -> },
                            onRegexMinDepthChange = { _, _ -> },
                            onRegexMaxDepthChange = { _, _ -> },
                            onRegexTransform = { _, transform ->
                                regexState.value = transform(regexState.value)
                            },
                        )
                    }
                }
            }
        }
    }

    private fun expandCard(header: String) {
        rule.onNodeWithText(header).assertExists()
        rule.onAllNodes(hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .onFirst()
            .performClick()
        rule.onNodeWithText("导出 JSON").assertExists()
    }

    private fun collapseCard() {
        rule.onAllNodes(hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .onFirst()
            .performScrollTo()
            .performClick()
        rule.onNodeWithText("导出 JSON").assertDoesNotExist()
    }

    private fun replaceField(label: String, value: String) {
        val resourceId = when (label) {
            "Regex name" -> R.string.assistant_page_regex_name
            "Find regex" -> R.string.assistant_page_regex_find_regex
            "Replace string" -> R.string.assistant_page_regex_replace_string
            else -> error("Unknown regex field: $label")
        }
        rule.onNode(hasSetTextAction() and hasText(rule.activity.getString(resourceId)))
            .performTextReplacement(value)
    }
}
