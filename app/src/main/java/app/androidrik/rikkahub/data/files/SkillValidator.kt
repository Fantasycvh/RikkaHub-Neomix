package app.androidrik.rikkahub.data.files

/**
 * 校验 SKILL.md 能否被识别为一个技能。
 *
 * 技能目录名直接取 frontmatter 的 name，之后读取、编辑、删除都靠两者一致来定位目录，
 * 所以 name 必须能原样当作目录名，并且 [SkillManager] 能把这个技能列出来。
 *
 * 导入（GitHub / zip / 文件）、AI 的 `save_skill` 与管理页手动新增共用这一套规则：
 * 校验失败按 [SkillValidationError] 分级，界面再按等级显示不同文案，避免「装进去了但列表里看不到」。
 */
object SkillValidator {
    /** 目录名单段长度上限：常见文件系统/备份链路的单段名称都能容纳，同时拦住明显病态的名字 */
    const val MAX_NAME_LENGTH = 64

    /** 通过时返回技能名（即目录名），失败时为 [SkillValidationException] */
    fun validate(content: String): Result<String> = runCatching {
        val frontmatter = SkillFrontmatterParser.parse(content)
        val name = frontmatter["name"]?.takeIf { it.isNotBlank() }
            ?: throw SkillValidationException(SkillValidationError.MissingName)
        checkName(name)?.let { throw SkillValidationException(it) }
        if (frontmatter["description"].isNullOrBlank()) {
            throw SkillValidationException(SkillValidationError.MissingDescription)
        }
        name
    }

    /**
     * 只校验 name / description 两个字段。
     *
     * AI 的 `save_skill` 直接给字段、由 [SkillInstaller] 拼 SKILL.md，走不到 [validate]；
     * 两者必须用同一套规则，否则会出现「AI 能存、手动新增不能存」的割裂。
     */
    internal fun validateFields(name: String, description: String): SkillValidationError? {
        if (name.isBlank()) return SkillValidationError.MissingName
        checkName(name)?.let { return it }
        if (description.isBlank()) return SkillValidationError.MissingDescription
        return null
    }

    private fun checkName(name: String): SkillValidationError? {
        // 安装时若 trim 后作为目录名，读回来的 name 仍带空白，两者就对不上了
        if (name != name.trim()) return SkillValidationError.NameHasSurroundingWhitespace
        if (name.length > MAX_NAME_LENGTH) return SkillValidationError.NameTooLong
        // 以 . 开头的目录会被当作隐藏目录跳过，装上也看不到
        if (name.startsWith('.')) return SkillValidationError.NameStartsWithDot
        if (name.any { it == '/' || it == '\\' || it.isISOControl() }) {
            return SkillValidationError.NameHasInvalidChars
        }
        return null
    }
}

enum class SkillValidationError {
    MissingName,
    NameHasSurroundingWhitespace,
    NameTooLong,
    NameStartsWithDot,
    NameHasInvalidChars,
    MissingDescription,
}

/** 界面按 [error] 显示本地化文案 */
class SkillValidationException(val error: SkillValidationError) : IllegalArgumentException(error.name)
