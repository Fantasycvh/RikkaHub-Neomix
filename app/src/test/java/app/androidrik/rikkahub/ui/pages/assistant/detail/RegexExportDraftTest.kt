package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.model.AssistantRegex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegexExportDraftTest {
    @Test
    fun pendingDraftPreservesEditorTextTrimAndDepthWithoutMutation() {
        val original = AssistantRegex(
            name = "saved",
            findRegex = "/old/",
            replaceString = "saved",
            minDepth = 1,
            maxDepth = 3,
            replaceAll = false,
        )
        val draft = regexExportDraft(
            regex = original,
            name = "pending name",
            findRegex = " /new/g ",
            replaceString = "pending replacement",
            trimStrings = "first\nsecond\nthird\n",
            minDepth = " 7 ",
            maxDepth = "12",
        )

        assertEquals("pending name", draft.name)
        assertEquals("/new/g", draft.findRegex)
        assertEquals("pending replacement", draft.replaceString)
        assertEquals(listOf("first", "second", "third"), draft.trimStrings)
        assertEquals(7, draft.minDepth)
        assertEquals(12, draft.maxDepth)
        assertTrue(draft.replaceAll)
        assertNotEquals(original, draft)
        assertEquals("saved", original.name)
        assertEquals("/old/", original.findRegex)
        assertEquals("saved", original.replaceString)
        assertEquals(1, original.minDepth)
        assertEquals(3, original.maxDepth)
        assertFalse(original.replaceAll)
    }

    @Test
    fun untouchedBaselinePreservesRawPatternSpacesAndEmptyTrimList() {
        val baseline = AssistantRegex(findRegex = " a ", trimStrings = emptyList())
        val projected = baseline.copy(trimStrings = listOf(""))
        val draft = regexExportDraft(projected, "", " a ", "", encodeTrimStringsForEditor(baseline.trimStrings), "", "", baseline)
        assertEquals(" a ", draft.findRegex)
        assertEquals(listOf(""), draft.trimStrings)
    }

    @Test
    fun escapedNewlineEditorTrimDecodesToLiteralNewline() {
        val draft = regexExportDraft(AssistantRegex(), "", "", "", "\\n", "", "")
        assertEquals(listOf("\n"), draft.trimStrings)
    }

    @Test
    fun draftSyncsSlashGlobalFlagAndKeepsBarePatternFlag() {
        val original = AssistantRegex(replaceAll = true)

        val slashWithoutGlobal = regexExportDraft(original, "", "/x/i", "", "", "", "")
        val barePattern = regexExportDraft(original, "", "x", "", "", "", "")

        assertFalse(slashWithoutGlobal.replaceAll)
        assertTrue(barePattern.replaceAll)
    }
}
