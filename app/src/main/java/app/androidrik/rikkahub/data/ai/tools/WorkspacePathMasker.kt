package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.workspace.WorkspaceLayout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * 工作区双向路径掩盖（`~/`）：
 * - **入站展开（[expandPath]）**：将模型传入的 `~` / `~/...` 展开为当前工作区的真实主目录
 *   （SSH 远端 `$HOME` 或本地 PRoot `/root`），不触碰 `~other/...` 他人主目录语法；
 * - **出站掩盖（[maskPath] / [maskText] / [maskJsonElement]）**：将发给模型的路径、命令输出、
 *   提示词与错误信息中的宿主机私有绝对路径与 `$HOME` 折叠为 `/workspace` 或 `~/`，按路径边界匹配，
 *   避免 `/home/alice2` 被误替换为 `~2`。
 */
internal data class WorkspacePathMasker(
    val homeDir: String? = null,
    val hostPrefixes: List<Pair<String, String>> = emptyList(),
) {
    private val normalizedHome: String? = homeDir
        ?.replace('\\', '/')
        ?.trim()
        ?.trimEnd('/')
        ?.takeIf { it.length >= 2 && it.startsWith('/') }

    private val orderedRules: List<Pair<String, String>> = buildList {
        hostPrefixes.forEach { (prefix, replacement) ->
            val clean = prefix.replace('\\', '/').trim().trimEnd('/')
            if (clean.length >= 2 && (clean.startsWith('/') || (clean.length >= 3 && clean[1] == ':' && clean[2] == '/'))) {
                add(clean to replacement.trimEnd('/'))
            }
        }
        normalizedHome?.let { add(it to "~") }
    }
        .distinctBy { it.first }
        .sortedByDescending { it.first.length }

    private val compiledTextRules: List<Pair<Regex, String>> = orderedRules.map { (prefix, replacement) ->
        val quoted = Regex.escape(prefix)
        // 仅在路径边界处替换：前缀之前必须是行首或分隔符，之后必须是行尾、'/' 或分隔符
        val regex = Regex("""(?<=^|[\s"'`=:\(\[\{,;<|])$quoted(?=$|/|\s|["'`:)\]\},;>|])""")
        regex to replacement
    }

    val isActive: Boolean get() = orderedRules.isNotEmpty()

    /** 入站展开：把 `~` 或 `~/sub` 展开为真实绝对路径；未配置主目录或非当前用户 `~` 原样返回。 */
    fun expandPath(path: String): String {
        val cleaned = path.replace('\\', '/').trim()
        val home = normalizedHome ?: return cleaned
        return when {
            cleaned == "~" -> home
            cleaned.startsWith("~/") -> "$home/${cleaned.removePrefix("~/").trimStart('/')}"
            else -> cleaned
        }
    }

    /** 出站路径折叠：按最长前缀规则把完整路径映射为脱敏表示。 */
    fun maskPath(path: String): String {
        val cleaned = path.replace('\\', '/')
        for ((prefix, replacement) in orderedRules) {
            when {
                cleaned == prefix -> return replacement.ifEmpty { "/" }
                cleaned.startsWith("$prefix/") -> {
                    val rest = cleaned.removePrefix("$prefix/")
                    return if (replacement.isEmpty()) "/$rest" else "$replacement/$rest"
                }
            }
        }
        return cleaned
    }

    /** 出站自由文本脱敏（stdout/stderr/错误信息/提示词）。 */
    fun maskText(text: String): String {
        if (text.isEmpty() || compiledTextRules.isEmpty()) return text
        var current = text
        for ((regex, replacement) in compiledTextRules) {
            if (!current.contains('/')) break
            current = regex.replace(current) { match ->
                // 如果 replacement 为空且紧跟 '/'（如 rootfs 前缀 /.../rootfs/etc → /etc），保留后面的 '/'；
                // 若紧跟非 '/' 且 replacement 为空则输出 '/'
                if (replacement.isEmpty()) {
                    val endIdx = match.range.last + 1
                    if (endIdx < current.length && current[endIdx] == '/') "" else "/"
                } else {
                    replacement
                }
            }
        }
        return current
    }

    /** 递归脱敏 JSON 中的所有字符串值，不改动数字/布尔/键名，保证输出恒为合法 JSON。 */
    fun maskJsonElement(element: JsonElement): JsonElement {
        if (!isActive) return element
        return when (element) {
            is JsonPrimitive -> if (element.isString) JsonPrimitive(maskText(element.content)) else element
            is JsonObject -> JsonObject(element.mapValues { (_, v) -> maskJsonElement(v) })
            is JsonArray -> JsonArray(element.map { maskJsonElement(it) })
        }
    }

    /** Source text must round-trip through edit/write unchanged. Mask metadata only. */
    fun maskToolResult(toolName: String, result: JsonObject): JsonObject {
        val masked = maskJsonElement(result) as JsonObject
        return when (toolName) {
            "workspace_present_file" -> {
                // The card expands this path for a later download. Only its leading home may fold.
                val path = result["path"] as? JsonPrimitive ?: return masked
                if (!path.isString) return masked
                JsonObject(masked + ("path" to JsonPrimitive(maskPath(path.content))))
            }
            "workspace_read_file" -> JsonObject(masked + result.filterKeys { it == "text" })
            "workspace_grep" -> {
                val matches = result["matches"] as? JsonArray ?: return masked
                JsonObject(masked + ("matches" to JsonArray(matches.map { match ->
                    val obj = match as? JsonObject ?: return@map maskJsonElement(match)
                    JsonObject((maskJsonElement(obj) as JsonObject) + obj.filterKeys { it == "text" })
                })))
            }
            else -> masked
        }
    }
}

private val UNIX_HOME_REGEX = Regex("^(/home/[^/]+|/Users/[^/]+)(/.*)?$")

/**
 * 为指定工作区构造 [WorkspacePathMasker]：
 * - SSH 工作区：优先使用已知远端 `$HOME`，否则从 `layout.workspaceDir` 推断 `/home/<user>`、`/Users/<user>` 或 `/root`；
 * - 本地 PRoot 工作区：主目录固定 `/root`，同时掩盖宿主机 `files`、`rootfs` 与 app 私有数据根目录。
 */
internal fun buildWorkspacePathMasker(
    workspace: WorkspaceEntity,
    layout: WorkspaceLayout,
    hostWorkspacePath: String? = null,
    appDataPath: String? = null,
    resolvedRemoteHome: String? = null,
): WorkspacePathMasker {
    if (workspace.isSandbox()) return WorkspacePathMasker()
    if (workspace.isSsh()) {
        val inferredHome = resolvedRemoteHome
            ?.trim()
            ?.trimEnd('/')
            ?.takeIf { it.length >= 2 && it.startsWith('/') }
            ?: inferHomeDirFromPath(layout.workspaceDir)
        return WorkspacePathMasker(homeDir = inferredHome)
    }

    val hostPrefixes = buildList {
        val cleanWs = hostWorkspacePath?.replace('\\', '/')?.trim()?.trimEnd('/')
        if (!cleanWs.isNullOrEmpty()) {
            add("$cleanWs/files" to layout.workspaceDir)
            add("$cleanWs/rootfs" to "")
            add(cleanWs to layout.workspaceDir)
        }
        val cleanApp = appDataPath?.replace('\\', '/')?.trim()?.trimEnd('/')
        if (!cleanApp.isNullOrEmpty()) {
            add(cleanApp to "~")
            val parent = cleanApp.substringBeforeLast('/', "")
            if (parent.length >= 2) {
                add(parent to "~")
            }
        }
    }
    return WorkspacePathMasker(
        homeDir = "/root",
        hostPrefixes = hostPrefixes,
    )
}

internal fun buildWorkspacePathMasker(
    workspace: WorkspaceEntity,
    layout: WorkspaceLayout,
    hostWorkspaceDir: File?,
    appDataDir: File?,
    resolvedRemoteHome: String? = null,
): WorkspacePathMasker = buildWorkspacePathMasker(
    workspace = workspace,
    layout = layout,
    hostWorkspacePath = hostWorkspaceDir?.absolutePath,
    appDataPath = appDataDir?.absolutePath,
    resolvedRemoteHome = resolvedRemoteHome,
)

internal fun inferHomeDirFromPath(workspaceDir: String): String? {
    val clean = workspaceDir.replace('\\', '/').trim().trimEnd('/')
    UNIX_HOME_REGEX.matchEntire(clean)?.let { return it.groupValues[1] }
    if (clean == "/root" || clean.startsWith("/root/")) return "/root"
    return null
}
