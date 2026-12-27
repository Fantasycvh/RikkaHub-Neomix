package app.androidrik.rikkahub.data.ai.transformers

import app.androidrik.rikkahub.data.ai.OVERFLOW_EVICTED_MARKER
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceOutputLabelTest {
    @Test fun `offloaded results identify the local host without changing ordinary outputs`() {
        val path = "Full output saved to: /tool_outputs/one.txt"
        val label = "dev#12345678"
        listOf("[Tool output truncated: 123 characters total]", "[Context guard: output offloaded]", OVERFLOW_EVICTED_MARKER)
            .forEach { header ->
                val raw = "$header\n$path\nRead only the needed range."
                val annotated = raw.replace(path, "$path in workspace \"$label\"")
                assertEquals(annotated, labelSavedOutput(raw, label))
                assertEquals(annotated, labelSavedOutput(annotated, label))
            }
        assertEquals(path, labelSavedOutput(path, label))
    }
}
