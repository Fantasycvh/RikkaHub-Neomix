package app.androidrik.rikkahub.ui.components.richtext

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteTextToolbarTest {
    private val labelsByRes = mapOf(
        android.R.string.copy to "Copy",
        android.R.string.paste to "Paste",
        android.R.string.cut to "Cut",
        android.R.string.selectAll to "Select all",
        android.R.string.autofill to "Autofill",
    )

    @Test
    fun `selectionMenuUpdate keeps stable order and skips identical updates`() {
        val initialLabels = mapOf(
            SelectionMenuAction.SELECT_ALL to "Select all",
            SelectionMenuAction.QUOTE to "Quote & ask",
            SelectionMenuAction.COPY to "Copy",
        )
        val first = selectionMenuUpdate(emptyList(), initialLabels)
        assertEquals(
            listOf(
                SelectionMenuItem(SelectionMenuAction.COPY, "Copy"),
                SelectionMenuItem(SelectionMenuAction.QUOTE, "Quote & ask"),
                SelectionMenuItem(SelectionMenuAction.SELECT_ALL, "Select all"),
            ),
            first,
        )
        assertNull(selectionMenuUpdate(first!!, initialLabels))

        val renamed = selectionMenuUpdate(first, initialLabels + (SelectionMenuAction.QUOTE to "引用并提问"))
        assertEquals("引用并提问", renamed!![1].label)
    }

    @Test
    fun `buildSelectionMenuLabels omits disabled quote and gates autofill by sdk version`() {
        val actions = mapOf<SelectionMenuAction, (() -> Unit)?>(
            SelectionMenuAction.COPY to {},
            SelectionMenuAction.QUOTE to null,
            SelectionMenuAction.SELECT_ALL to {},
            SelectionMenuAction.AUTOFILL to {},
        )
        val api26 = buildSelectionMenuLabels(
            actions = actions,
            quoteLabel = "Quote & ask",
            sdkInt = Build.VERSION_CODES.O,
            resolveLabel = { labelsByRes.getValue(it) },
        )
        assertFalse(SelectionMenuAction.QUOTE in api26)
        assertFalse(SelectionMenuAction.AUTOFILL in api26)
        assertEquals(setOf(SelectionMenuAction.COPY, SelectionMenuAction.SELECT_ALL), api26.keys)

        val api27 = buildSelectionMenuLabels(
            actions = actions + (SelectionMenuAction.QUOTE to {}),
            quoteLabel = "Quote & ask",
            sdkInt = Build.VERSION_CODES.O_MR1,
            resolveLabel = { labelsByRes.getValue(it) },
        )
        assertEquals("Quote & ask", api27[SelectionMenuAction.QUOTE])
        assertTrue(SelectionMenuAction.AUTOFILL in api27)
    }

    @Test
    fun `extractQuoteAndClearSelection normalizes and always clears selection`() {
        var cleared = 0
        val emitted = mutableListOf<String>()
        extractQuoteAndClearSelection(
            selectedText = "  hello world \n ",
            clearSelection = { cleared++ },
            onQuote = { emitted += it },
        )
        assertEquals(1, cleared)
        assertEquals(listOf("hello world"), emitted)

        extractQuoteAndClearSelection(
            selectedText = "   \n ",
            clearSelection = { cleared++ },
            onQuote = { emitted += it },
        )
        extractQuoteAndClearSelection(
            selectedText = null,
            clearSelection = { cleared++ },
            onQuote = { emitted += it },
        )
        assertEquals(3, cleared)
        assertEquals(listOf("hello world"), emitted)
    }
}
