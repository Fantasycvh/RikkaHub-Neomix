package app.androidrik.rikkahub.ui.components.richtext

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import app.androidrik.rikkahub.ui.modifier.onClick
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.File
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.ListTree
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Shrink
import kotlinx.coroutines.launch
import me.rerere.bettertext.text.BetterText
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Code

internal data class FileTreeNode(
    val id: String,
    val name: String,
    val comment: String? = null,
    val isDirectory: Boolean,
    val children: List<FileTreeNode> = emptyList(),
)

private val CONNECTOR_REGEX = Regex("""^(.*?)(?:├──|└──|├─|└─|\|--|\+--|--)[ \t]*(.+)$""")
private val COMMENT_REGEX = Regex("""^(.*?)\s+(?:#|//|←)\s*(.+)$""")
private val CODE_PROSE_GUARD = Regex("""(?:^|[ \t])(?:fun |class |import |package |return |if\s*\(|=>|\{|\})""")
private const val MAX_TREE_NODES = 500

internal fun parseFileTree(code: String): List<FileTreeNode>? {
    val rawLines = code.lines()
    val nonBlank = rawLines.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
    if (nonBlank.isEmpty() || nonBlank.size > MAX_TREE_NODES) return null

    data class RawEntry(
        val depth: Int,
        val hasConnector: Boolean,
        val name: String,
        val comment: String?,
        val trailingSlash: Boolean,
    )

    val prelim = ArrayList<RawEntry>(nonBlank.size)
    var sawConnector = false
    val indentStack = ArrayList<Int>()

    for (rawLine in nonBlank) {
        val line = rawLine.replace("\t", "    ").trimEnd()
        if (line.isBlank()) continue
        if (line.trimStart().startsWith("#")) continue
        val connectorMatch = CONNECTOR_REGEX.matchEntire(line)
        if (connectorMatch != null) {
            sawConnector = true
            val prefixDepth = countPrefixUnits(connectorMatch.groupValues[1]) ?: return null
            val (namePart, comment) = splitTreeComment(connectorMatch.groupValues[2].trim())
            if (namePart.isBlank()) return null
            val trailingSlash = namePart.endsWith('/') || namePart.endsWith('\\')
            val cleanName = namePart.trimEnd('/', '\\').ifBlank { namePart }
            prelim += RawEntry(prefixDepth, true, cleanName, comment, trailingSlash)
        } else {
            if (!sawConnector && prelim.isNotEmpty() && CODE_PROSE_GUARD.containsMatchIn(line)) return null
            val leading = line.takeWhile { it == ' ' }.length
            val trimmed = line.substring(leading).trim()
            if (trimmed.isEmpty()) continue
            val (namePart, comment) = splitTreeComment(trimmed)
            if (namePart.isBlank()) return null
            val trailingSlash = namePart.endsWith('/') || namePart.endsWith('\\')
            val cleanName = namePart.trimEnd('/', '\\').ifBlank { namePart }
            val depth = if (indentStack.isEmpty()) {
                indentStack += leading
                0
            } else {
                while (indentStack.size > 1 && leading < indentStack.last()) {
                    indentStack.removeAt(indentStack.lastIndex)
                }
                if (leading > indentStack.last()) {
                    indentStack += leading
                }
                indentStack.lastIndex
            }
            prelim += RawEntry(depth, false, cleanName, comment, trailingSlash)
        }
    }

    if (prelim.isEmpty()) return null
    val hasHeaderRoot = prelim.size >= 2 && !prelim.first().hasConnector &&
        prelim.drop(1).any { it.hasConnector && it.depth == 0 }
    if (!sawConnector && prelim.size == 1 && !prelim[0].trailingSlash) return null

    class MutableNode(
        val id: String,
        val name: String,
        val comment: String?,
        var isDirectory: Boolean,
        val depth: Int,
        val children: MutableList<MutableNode> = mutableListOf(),
    )

    val roots = mutableListOf<MutableNode>()
    val stack = mutableListOf<MutableNode>()
    prelim.forEachIndexed { index, entry ->
        val normalizedDepth = if (hasHeaderRoot && entry.hasConnector) entry.depth + 1 else entry.depth
        while (stack.isNotEmpty() && stack.last().depth >= normalizedDepth) {
            stack.removeAt(stack.lastIndex)
        }
        val parent = stack.lastOrNull()
        val id = if (parent != null) "${parent.id}/${entry.name}#$index" else "${entry.name}#$index"
        val node = MutableNode(
            id = id,
            name = entry.name,
            comment = entry.comment,
            isDirectory = entry.trailingSlash,
            depth = normalizedDepth,
        )
        if (parent != null) {
            parent.isDirectory = true
            parent.children += node
        } else {
            roots += node
        }
        stack += node
    }

    fun freeze(nodes: List<MutableNode>): List<FileTreeNode> = nodes.map { n ->
        FileTreeNode(
            id = n.id,
            name = n.name,
            comment = n.comment,
            isDirectory = n.isDirectory || n.children.isNotEmpty(),
            children = freeze(n.children),
        )
    }

    return freeze(roots).takeIf { it.isNotEmpty() }
}

private fun countPrefixUnits(prefix: String): Int? {
    var p = 0
    var units = 0
    while (p < prefix.length) {
        when (prefix[p]) {
            '│', '|' -> {
                units++
                p++
                var sp = 0
                while (p < prefix.length && prefix[p] == ' ' && sp < 3) {
                    p++
                    sp++
                }
            }
            ' ' -> {
                var sp = 0
                while (p < prefix.length && prefix[p] == ' ' && sp < 4) {
                    p++
                    sp++
                }
                units++
            }
            else -> return null
        }
    }
    return units
}

private fun splitTreeComment(text: String): Pair<String, String?> {
    val match = COMMENT_REGEX.matchEntire(text) ?: return text to null
    return match.groupValues[1].trim() to match.groupValues[2].trim().takeIf { it.isNotEmpty() }
}

private fun collectDirectoryIds(nodes: List<FileTreeNode>, into: MutableSet<String>) {
    for (node in nodes) {
        if (node.isDirectory && node.children.isNotEmpty()) {
            into += node.id
            collectDirectoryIds(node.children, into)
        }
    }
}

@Composable
internal fun FileTreeBlock(
    code: String,
    language: String,
    completeCodeBlock: Boolean,
    modifier: Modifier = Modifier,
) {
    val nodes = remember(code) { parseFileTree(code) }
    if (nodes == null) {
        HighlightCodeBlock(
            code = code,
            language = language,
            modifier = modifier,
            completeCodeBlock = completeCodeBlock,
        )
        return
    }
    val isExport = LocalExportContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val allDirIds = remember(nodes) { buildSet { collectDirectoryIds(nodes, this) } }
    var collapsedIds by remember(code) { mutableStateOf(emptySet<String>()) }
    var showSource by remember(code) { mutableStateOf(false) }

    if (showSource && !isExport) {
        Column(modifier = modifier.fillMaxWidth()) {
            HighlightCodeBlock(
                code = code,
                language = language,
                modifier = Modifier.fillMaxWidth(),
                completeCodeBlock = completeCodeBlock,
            )
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clip(appSkinRoundedShape(8f))
                    .clickable(role = Role.Button) { showSource = false }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.markdown_file_tree_view_tree),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        return
    }

    val shape = appSkinRoundedShape(14f)
    val iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("file-tree-card")
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Lucide.ListTree,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = iconTint,
                )
                Text(
                    text = stringResource(R.string.markdown_file_tree_title),
                    fontSize = appSkinTextSize(12.sp),
                    fontFamily = JetbrainsMono,
                    color = iconTint,
                )
            }
            Spacer(Modifier.weight(1f))
            if (!isExport) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (allDirIds.isNotEmpty()) {
                        val allCollapsed = collapsedIds.containsAll(allDirIds)
                        Icon(
                            imageVector = if (allCollapsed) Lucide.Maximize2 else Lucide.Shrink,
                            contentDescription = stringResource(
                                if (allCollapsed) R.string.markdown_file_tree_expand_all
                                else R.string.markdown_file_tree_collapse_all,
                            ),
                            modifier = Modifier
                                .size(15.dp)
                                .testTag("file-tree-expand-collapse-all")
                                .onClick {
                                    collapsedIds = if (allCollapsed) emptySet() else allDirIds
                                },
                            tint = iconTint,
                        )
                    }
                    Icon(
                        imageVector = HugeIcons.Code,
                        contentDescription = stringResource(R.string.markdown_file_tree_view_source),
                        modifier = Modifier
                            .size(15.dp)
                            .testTag("file-tree-toggle-source")
                            .onClick { showSource = true },
                        tint = iconTint,
                    )
                    Icon(
                        imageVector = Lucide.Copy,
                        contentDescription = null,
                        modifier = Modifier
                            .size(15.dp)
                            .onClick {
                                scope.launch {
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("tree", code)))
                                }
                            },
                        tint = iconTint,
                    )
                }
            }
        }
        Row(
            modifier = if (isExport) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                nodes.forEach { root ->
                    FileTreeNodeRows(
                        node = root,
                        depth = 0,
                        collapsedIds = if (isExport) emptySet() else collapsedIds,
                        interactive = !isExport,
                        onToggle = { id ->
                            collapsedIds = if (id in collapsedIds) collapsedIds - id else collapsedIds + id
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FileTreeNodeRows(
    node: FileTreeNode,
    depth: Int,
    collapsedIds: Set<String>,
    interactive: Boolean,
    onToggle: (String) -> Unit,
) {
    val expanded = node.id !in collapsedIds
    val hasChildren = node.isDirectory && node.children.isNotEmpty()
    val guideColor = MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier = Modifier
            .then(
                if (hasChildren && interactive) {
                    Modifier
                        .testTag("file-tree-dir-${node.name}")
                        .clip(appSkinRoundedShape(6f))
                        .clickable(role = Role.Button) { onToggle(node.id) }
                } else {
                    Modifier
                },
            )
            .padding(vertical = 2.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (depth > 0) {
            Spacer(
                modifier = Modifier
                    .width((depth * 18).dp)
                    .height(20.dp)
                    .drawBehind {
                        val step = 18.dp.toPx()
                        for (level in 0 until depth) {
                            val x = level * step + step / 2f
                            drawLine(
                                color = guideColor,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                    },
            )
        }
        if (hasChildren) {
            Icon(
                imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Spacer(Modifier.width(14.dp))
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = when {
                node.isDirectory && expanded -> Lucide.FolderOpen
                node.isDirectory -> Lucide.Folder
                node.name.substringAfterLast('.', "").lowercase() in TEXT_LIKE_EXTS -> Lucide.FileText
                else -> Lucide.File
            },
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = if (node.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        BetterText(
            text = AnnotatedString(node.name + if (node.isDirectory) "/" else ""),
            style = TextStyle(
                fontFamily = JetbrainsMono,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = if (node.isDirectory) FontWeight.Medium else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
            ),
        )
        if (!node.comment.isNullOrBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = node.comment,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = false,
            )
        }
    }
    if (hasChildren && expanded) {
        node.children.forEach { child ->
            FileTreeNodeRows(
                node = child,
                depth = depth + 1,
                collapsedIds = collapsedIds,
                interactive = interactive,
                onToggle = onToggle,
            )
        }
    }
}

private val TEXT_LIKE_EXTS = setOf("md", "txt", "json", "yaml", "yml", "xml", "toml", "kt", "kts", "java", "ts", "js", "py", "rs")
