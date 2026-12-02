package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.KnowledgeBaseEntity
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField

@Composable
fun KnowledgeBaseIndexingSheet(kb: KnowledgeBaseEntity, onDismiss: () -> Unit, onApply: (KnowledgeBaseEntity) -> Unit) {
    val size = rememberTextFieldState(kb.chunkSize.toString())
    val overlap = rememberTextFieldState(kb.chunkOverlap.toString())
    val maxChars = rememberTextFieldState(kb.importMaxChars.toString())
    val batch = rememberTextFieldState(kb.embeddingBatchSize.toString())
    val parsedSize = size.text.toString().toIntOrNull()
    val parsedOverlap = overlap.text.toString().toIntOrNull()
    val parsedMax = maxChars.text.toString().toIntOrNull()
    val parsedBatch = batch.text.toString().toIntOrNull()
    val valid = parsedSize != null && parsedSize in 64..8192 && parsedOverlap != null &&
        parsedOverlap in 0..(parsedSize / 2) && parsedMax != null && parsedMax in 1000..5000000 &&
        parsedBatch != null && parsedBatch in 1..100
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.setting_kb_indexing_title))
            Text(stringResource(R.string.setting_kb_indexing_desc))
            IndexNumber(stringResource(R.string.setting_kb_indexing_chunk_size), size, 64..8192)
            IndexNumber(stringResource(R.string.setting_kb_indexing_chunk_overlap), overlap, 0..((parsedSize ?: 64).coerceIn(64, 8192) / 2))
            IndexNumber(stringResource(R.string.setting_kb_indexing_import_max_chars), maxChars, 1000..5000000)
            Text(stringResource(R.string.setting_kb_indexing_import_max_chars_desc))
            IndexNumber(stringResource(R.string.setting_kb_indexing_batch_size), batch, 1..100)
            AppButton(enabled = valid, onClick = {
                onApply(kb.copy(chunkSize = requireNotNull(parsedSize), chunkOverlap = requireNotNull(parsedOverlap),
                    importMaxChars = requireNotNull(parsedMax), embeddingBatchSize = requireNotNull(parsedBatch)))
            }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.setting_kb_indexing_save)) }
        }
    }
}

@Composable
private fun IndexNumber(label: String, state: TextFieldState, range: IntRange) {
    val valid = state.text.toString().toIntOrNull()?.let { it in range } == true
    AppOutlinedTextField(state = state, label = { Text(label) }, isError = !valid,
        supportingText = { Text("${range.first}～${range.last}") },
        inputTransformation = InputTransformation {
            if (length > 10 || !asCharSequence().all(Char::isDigit)) revertAllChanges()
        }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        lineLimits = TextFieldLineLimits.SingleLine, modifier = Modifier.fillMaxWidth())
}
