package app.androidrik.rikkahub.data.files

import android.util.Log
import app.androidrik.workspace.deleteRecursivelyNoFollow
import java.io.File

private const val TAG = "SkillDirectoryScan"

/**
 * 技能目录的解析与体检。
 *
 * 从 [SkillManager] 里抽出来是为了两件事：
 * 1. **无效目录要能说清原因**——原来的 `parseSkillFile` 只返回 null，上层无从区分
 *    「没有 SKILL.md」「缺 name」「缺 description」「读不出来」；
 * 2. **扫描逻辑不依赖 Android Context**，可以直接用临时目录做单测。
 */

/** 用户技能目录下无法识别为技能的目录（为空目录、缺 SKILL.md、frontmatter 不全等） */
data class InvalidSkillDir(
    val dirName: String,
    val reason: InvalidSkillReason,
)

enum class InvalidSkillReason {
    MissingSkillMd,
    MissingName,
    MissingDescription,
    ReadFailed,
}

/** 解析失败的原因载体；[reason] 会原样交给 UI 显示 */
internal class InvalidSkillException(val reason: InvalidSkillReason) : Exception(reason.name)

/** 技能的**非隐藏**子目录（隐藏目录是原子写入的 staging/backup 残留，如 `.name.staging.0.tmp`） */
internal fun skillDirsIn(root: File): List<File> =
    root.listFiles()
        ?.filter { it.isDirectory && !it.name.startsWith(".") }
        .orEmpty()

/**
 * 解析单个技能目录；失败时异常为 [InvalidSkillException]。
 *
 * 保留本仓在 [SkillMetadata] 上扩展的 `category` / `source` 字段（上游版本没有），
 * 校验规则只关心 name/description——目录名与 frontmatter name 不一致仍算有效技能。
 */
internal fun parseSkillDir(dir: File, builtin: Boolean = false): Result<SkillMetadata> {
    val skillFile = dir.resolve("SKILL.md")
    if (!skillFile.isFile) {
        return Result.failure(InvalidSkillException(InvalidSkillReason.MissingSkillMd))
    }
    return try {
        val content = skillFile.readText()
        val frontmatter = SkillFrontmatterParser.parse(content)
        val name = frontmatter["name"]?.takeIf { it.isNotBlank() }
            ?: throw InvalidSkillException(InvalidSkillReason.MissingName)
        val description = frontmatter["description"]?.takeIf { it.isNotBlank() }
            ?: throw InvalidSkillException(InvalidSkillReason.MissingDescription)
        Result.success(
            SkillMetadata(
                name = name,
                description = description,
                compatibility = frontmatter["compatibility"],
                // #1901：分类是 SKILL.md 里的手写可选字段；纯标量故 `.get` 即可读到
                // （issue 正文给的块式 `tags:` 列表用 `.get` 会读到 null，故标签不在本次范围）
                category = frontmatter["category"]?.takeIf { it.isNotBlank() },
                skillDir = dir,
                builtin = builtin,
                source = if (builtin) null else runCatching {
                    val receipt = dir.resolve(SKILL_SOURCE_FILE)
                    if (receipt.isFile && receipt.length() <= 512 * 1024) {
                        SkillSource.decode(receipt.readBytes())
                    } else {
                        null
                    }
                }.getOrNull(),
            )
        )
    } catch (e: InvalidSkillException) {
        // 缺字段是正常的数据状态（用户在工作区里手写了一半），不打日志
        Result.failure(e)
    } catch (e: Exception) {
        // 严禁静默吞没：读盘异常（权限、路径异常、编码）若在这里无声返回，
        // 技能会表现为「列表里莫名消失」，必须留下可排查的日志
        Log.w(TAG, "parseSkillDir: Failed to parse ${dir.absolutePath}", e)
        Result.failure(InvalidSkillException(InvalidSkillReason.ReadFailed))
    }
}

/** 扫描 [root] 下无法识别为技能的目录，按目录名排序 */
internal fun listInvalidSkillDirsIn(root: File): List<InvalidSkillDir> =
    skillDirsIn(root)
        .mapNotNull { dir ->
            val reason = when (val error = parseSkillDir(dir, builtin = false).exceptionOrNull()) {
                null -> return@mapNotNull null
                is InvalidSkillException -> error.reason
                else -> InvalidSkillReason.ReadFailed
            }
            InvalidSkillDir(dirName = dir.name, reason = reason)
        }
        .sortedBy { it.dirName }

/**
 * 按技能的**实际目录**删除，而不是按 frontmatter 的 name 拼路径。
 *
 * 在工作区里直接创建、复制或改过 name 的技能，目录名可能和 name 不一致；按 name 拼会
 * 找不到目录（表现为「列表里有、删不掉」）。单独抽出来是为了能脱离 Android Context 单测。
 */
internal fun deleteSkillDir(root: File, skill: SkillMetadata): Boolean {
    // 内置技能随 APK 解压，只读
    if (skill.builtin) return false
    val dir = SkillPaths.resolveSkillDir(root, skill.skillDir.name) ?: return false
    // 目录不存在时 deleteRecursivelyNoFollow 也返回 true，需提前拦截，避免调用方误清启用状态
    if (!dir.isDirectory) return false
    return dir.deleteRecursivelyNoFollow()
}
