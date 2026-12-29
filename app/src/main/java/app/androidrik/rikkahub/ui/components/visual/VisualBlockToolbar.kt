package app.androidrik.rikkahub.ui.components.visual

import android.content.ClipData
import android.webkit.WebView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.View

@Composable
internal fun VisualMenu(tag: String = "visual-menu", items: @Composable (() -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton({ expanded = true }, Modifier.size(40.dp).testTag(tag)) {
            Icon(HugeIcons.MoreVertical, stringResource(R.string.more_options), Modifier.size(20.dp))
        }
        DropdownMenu(expanded, { expanded = false }) { items { expanded = false } }
    }
}

@Composable
internal fun VisualAction(label: Int, close: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { close(); action() })
}

@Composable
internal fun CopySource(source: String, close: () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    VisualAction(R.string.visual_copy, close) {
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("source", source))) }
    }
}

@Composable
internal fun VisualBlockToolbar(
    language: String, code: String, view: WebView?, preview: Boolean,
    toggle: () -> Unit, readCode: () -> Unit, saveSource: (() -> Unit)?,
) {
    if (LocalExportContext.current) return
    val read = rememberVisualReader(code, language, code) { captureVisualFrame(checkNotNull(view), true) }
    Row(Modifier.fillMaxWidth().testTag("visual-toolbar"), verticalAlignment = Alignment.CenterVertically) {
        Text(language, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        IconButton(toggle, Modifier.size(40.dp).testTag("visual-toggle")) {
            Icon(if (preview) HugeIcons.Code else HugeIcons.View, stringResource(
                if (preview) R.string.card_action_view_source else R.string.card_action_view_preview
            ), Modifier.size(20.dp))
        }
        IconButton(if (preview) read else readCode, Modifier.size(40.dp).testTag("visual-open"),
            enabled = !preview || view != null) {
            Icon(Lucide.Maximize2, stringResource(R.string.card_action_fullscreen), Modifier.size(20.dp))
        }
        VisualMenu { close ->
            CopySource(code, close)
            if (saveSource != null) VisualAction(R.string.visual_file, close, saveSource)
            if (preview && view != null) {
                VisualAction(R.string.visual_reader, close, read)
                if (language == "mermaid") VisualAction(R.string.mermaid_export, close) {
                    view.evaluateJavascript("exportSvgToPng();", null)
                }
            }
        }
    }
}

@Composable
internal fun VisualCardActions(view: WebView, vector: Boolean, read: () -> Unit, close: () -> Unit) {
    VisualAction(R.string.visual_reader, close, read)
    if (!vector) VisualAction(R.string.visual_compact, close) {
        // Apply only to this document. Removing the style restores author CSS exactly.
        view.evaluateJavascript("""
            (() => {
              const old = document.querySelector('head > style[data-rikka-compact]')
              if (old) { old.remove(); return }
              const style = document.createElement('style')
              style.dataset.rikkaCompact = 'true'
              style.textContent = 'body { padding: 2px !important }'
              document.head.appendChild(style)
            })()
        """.trimIndent(), null)
    }
}
