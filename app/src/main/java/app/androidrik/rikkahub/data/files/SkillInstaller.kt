package app.androidrik.rikkahub.data.files

import java.net.URI
import java.net.URLDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Skill 安装/保存共享逻辑：供管理页（SkillsVM）与 AI 工具（install_skill / save_skill）共用。
 *
 * - GitHub 拉取：从 SkillsVM 抽取（Contents API 递归列文件 + 限量下载 + 原子落盘）
 * - 保存：校验 frontmatter 后原子写入 SKILL.md
 */
/** Skill 安装/保存抽象：AI 工具与 UI 共用，便于测试替身 */
interface SkillSaver {
    suspend fun installFromGitHub(repoUrl: String): Result<SkillMetadata>
    suspend fun saveFromContent(name: String, description: String, content: String): Result<SkillMetadata>
}

class SkillInstaller(
    private val skillManager: SkillManager,
) : SkillSaver {

    // ---- GitHub URL 解析（纯逻辑，可单测） ----

    data class GitHubRepoInfo(
        val owner: String,
        val repo: String,
        val branch: String,
        val path: String,
    )

    companion object {
        fun parseGitHubUrl(url: String): GitHubRepoInfo? {
            return runCatching {
                val uri = URI(url.trim())
                require(uri.scheme == "https" && uri.host == "github.com" && uri.port == -1 && uri.userInfo == null)
                val raw = uri.rawPath.trimEnd('/').removePrefix("/").split('/')
                require(raw.size == 2 || (raw.size >= 4 && raw[2] == "tree"))
                val parts = raw.map { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
                require(parts[0].matches(Regex("[A-Za-z0-9_.-]+")) && parts[1].matches(Regex("[A-Za-z0-9_.-]+")))
                require(parts.all { it.isNotBlank() && it != "." && it != ".." && !it.contains('\\') && it.none { c -> c.isISOControl() } })
                require(parts.drop(4).none { it.contains('/') })
                require(parts[1].removeSuffix(".git").isNotBlank())
                GitHubRepoInfo(parts[0], parts[1].removeSuffix(".git"), parts.getOrNull(3) ?: "HEAD", parts.drop(4).joinToString("/"))
            }.getOrNull()
        }

        // ---- 内容校验（纯逻辑，可单测） ----

        /**
         * 校验 skill 名称/内容合法性；合法返回 null，否则返回错误信息。
         *
         * 规则与 [SkillValidator] 共用（同一套分级），这里只额外拦「正文为空」——
         * 空正文的技能装进去没有任何价值。名称先 trim：这条链路本来就会用 trim 后的名字建目录。
         */
        fun validateSkillContent(name: String, description: String, content: String): String? {
            if (content.isBlank()) return "技能内容为空"
            return SkillValidator.validateFields(name.trim(), description)?.toDeveloperMessage()
        }

        /** 面向模型/日志的可读错误（UI 走 SkillValidationError.messageRes 的本地化文案） */
        private fun SkillValidationError.toDeveloperMessage(): String = when (this) {
            SkillValidationError.MissingName -> "缺少 name 字段"
            SkillValidationError.NameHasSurroundingWhitespace -> "技能名不能以空白字符开头或结尾"
            SkillValidationError.NameTooLong -> "技能名过长（最多 ${SkillValidator.MAX_NAME_LENGTH} 个字符）"
            SkillValidationError.NameStartsWithDot -> "技能名不能以点开头"
            SkillValidationError.NameHasInvalidChars -> "技能名不能包含路径分隔符或控制字符"
            SkillValidationError.MissingDescription -> "缺少 description 字段"
        }

        /**
         * 由 name/description/body 生成完整 SKILL.md（frontmatter + body）。
         *
         * [preservedFrontmatterLines] 是**覆盖已有技能时**要原样保留的 frontmatter 行
         * （不含 name/description，由本函数生成）。见 [saveFromContent] 的说明。
         */
        fun buildSkillMarkdown(
            name: String,
            description: String,
            content: String,
            preservedFrontmatterLines: List<String> = emptyList(),
        ): String {
            val body = content.trim()
            return buildString {
                append("---\n")
                append("name: $name\n")
                append("description: $description\n")
                preservedFrontmatterLines.forEach { append("$it\n") }
                append("---\n\n")
                append(body)
                if (!body.endsWith("\n")) append('\n')
            }
        }

    }

    // ---- 安装 / 保存 ----

    /** 从 GitHub 安装技能：拉取 SKILL.md + 附属文件 → 原子落盘。成功返回 SkillMetadata。 */
    override suspend fun installFromGitHub(repoUrl: String): Result<SkillMetadata> = withContext(Dispatchers.IO) {
        SkillUpdateService(skillManager).install(repoUrl).mapCatching { name ->
            requireNotNull(skillManager.findSkill(name)) { "保存后未找到技能：$name" }
        }
    }

    /**
     * 由 name/description/content 保存单个 SKILL.md。成功返回 SkillMetadata。
     *
     * **覆盖已有同名技能时会保留用户手写内容**（#1901 修复的两处数据丢失）：
     * 1. `name`/`description` 之外的 frontmatter 键（`category`、`tags`、`compatibility`…）
     *    ——原实现用模板拼串只写两行，用户手写的分类会被整段抹掉；
     * 2. 目录里的既有附属文件——`saveSkillFilesAtomically` 是**整目录替换**，只提交
     *    SKILL.md 会把示例/脚本一并删掉。
     *
     * 保留策略是**保守**的：只替换本函数能正确生成的两样（SKILL.md 的 body 与 name/description），
     * 其余一律原样带回，避免「AI 保存一次经验，用户的技能目录被清空」。
     */
    override suspend fun saveFromContent(name: String, description: String, content: String): Result<SkillMetadata> =
        withContext(Dispatchers.IO) {
            synchronized(skillManager) {
                try {
                    val trimmedName = name.trim()
                    val error = validateSkillContent(trimmedName, description, content)
                    if (error != null) return@withContext Result.failure(IllegalArgumentException(error))
                    // 同名技能已存在时，取回其 frontmatter 其它键与全部附属文件
                    val existingContent = skillManager.readSkillContent(trimmedName)
                    val preservedFrontmatter = existingContent?.let {
                        otherFrontmatterEntryLines(it, excludeKeys = setOf("name", "description"))
                    }.orEmpty()
                    val md = buildSkillMarkdown(trimmedName, description, content, preservedFrontmatter)
                    val files = skillManager.readSkillFilesBytes(trimmedName)?.toMutableMap() ?: mutableMapOf()
                    files["SKILL.md"] = md.toByteArray()
                    if (!skillManager.saveSkillFileBytesAtomically(trimmedName, files)) {
                        return@withContext Result.failure(IllegalStateException("保存失败"))
                    }
                    val saved = skillManager.listSkills().find { it.name == trimmedName }
                        ?: return@withContext Result.failure(IllegalStateException("保存后未找到技能：$trimmedName"))
                    Result.success(saved)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

}
