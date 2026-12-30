package app.androidrik.rikkahub.data.files

import android.content.Context
import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.workspace.deleteRecursivelyNoFollow

class SkillManager(
    private val context: Context,
    private val settingsStore: SettingsStore,
) : SkillUpdateStore {
    companion object {
        private const val TAG = "SkillManager"
    }

    private val builtinLock = Any()

    @Volatile
    private var builtinExtracted = false

    fun getSkillsDir(): File {
        val dir = context.filesDir.resolve(FileFolders.SKILLS)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getBuiltinSkillsDir(): File {
        val dir = context.filesDir.resolve(FileFolders.BUILTIN_SKILLS)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * 确保内置技能已从 assets 解压到 [getBuiltinSkillsDir]，每个进程只检查一次。
     * （吸收上游 `3b346748`；解压失败仅记日志——内置技能缺失不该让应用不可用。）
     */
    fun ensureBuiltinSkillsExtracted() {
        if (builtinExtracted) return
        synchronized(builtinLock) {
            if (builtinExtracted) return
            runCatching {
                BuiltinSkills.extractIfNeeded(context, getBuiltinSkillsDir())
            }.onFailure {
                Log.w(TAG, "ensureBuiltinSkillsExtracted: Failed to extract builtin skills", it)
            }
            builtinExtracted = true
        }
    }

    /**
     * 列出所有可用技能：用户技能 + 内置技能，同名时用户技能覆盖内置技能
     * （覆盖项仍可编辑/删除——删掉用户副本后内置技能重新生效）。
     */
    fun listSkills(): List<SkillMetadata> = mergeWithBuiltinSkills(
        local = listSkillsIn(getSkillsDir(), builtin = false),
        builtin = listBuiltinSkills(),
    )

    fun findSkill(name: String): SkillMetadata? = listSkills().firstOrNull { it.name == name }

    /**
     * 列出用户技能目录下无法识别为技能的目录（空目录、缺 SKILL.md、frontmatter 不全、读盘失败）。
     *
     * 这类目录不会出现在 [listSkills] 里。用户在 App 外（工作区 / 文件管理器）直接往
     * `/skills/` 放东西时很容易留下它们，没有入口就永远清不掉，还会占着目录名。
     * 内置技能目录不参与——它由 APK 解压产生，缺少条目属于打包问题，不该让用户去删。
     */
    fun listInvalidSkillDirs(): List<InvalidSkillDir> = listInvalidSkillDirsIn(getSkillsDir())

    /**
     * 删除一个无效技能目录。
     *
     * 删除前再解析一次：列表展示期间用户可能已经把目录补全成有效技能，
     * 此时直接按旧列表删掉就会误删刚写好的内容。
     */
    suspend fun deleteInvalidSkillDir(dirName: String): Boolean = withContext(Dispatchers.IO) {
        // 与安装/保存共用事务锁，避免校验后安装提交的新目录被旧清理操作删除。
        synchronized(this@SkillManager) {
            val dir = SkillPaths.resolveSkillDir(getSkillsDir(), dirName) ?: return@synchronized false
            if (!dir.isDirectory) return@synchronized false
            if (parseSkillDir(dir, builtin = false).isSuccess) return@synchronized false
            dir.deleteRecursivelyNoFollow()
        }
    }

    private fun listBuiltinSkills(): List<SkillMetadata> {
        ensureBuiltinSkillsExtracted()
        return listSkillsIn(getBuiltinSkillsDir(), builtin = true)
    }

    private fun listSkillsIn(root: File, builtin: Boolean): List<SkillMetadata> {
        return skillDirsIn(root).mapNotNull { dir ->
            parseSkillDir(dir, builtin).getOrNull()
        }
    }

    fun readSkillBody(skillName: String): String? {
        val skillFile = findSkill(skillName)?.skillFile ?: return null
        return SkillFrontmatterParser.extractBody(skillFile.readText())
    }

    fun readSkillContent(skillName: String): String? {
        val skillFile = resolveSkillDir(skillName)?.resolve("SKILL.md") ?: return null
        if (!skillFile.exists()) return null
        return skillFile.readText()
    }

    @Synchronized
    fun saveSkill(name: String, content: String): SkillMetadata? {
        // 通过原子写入(staging + rename)落盘，避免直接 mkdirs 失败时
        // writeText 抛出 FileNotFoundException 导致崩溃
        val files = readSkillFilesBytes(name).orEmpty().toMutableMap()
        files["SKILL.md"] = content.toByteArray()
        if (!saveSkillFileBytesAtomically(name, files)) {
            return null
        }
        val skillDir = resolveSkillDir(name) ?: return null
        return parseSkillDir(skillDir).getOrNull()
    }

    /**
     * 删除技能。
     *
     * 按技能**实际所在的目录**删除，而不是拿 frontmatter 的 name 拼路径：在工作区里直接创建、
     * 复制或改过 name 的技能，目录名可能和 name 不一致，按 name 拼会找不到目录（表现为「删不掉」）。
     * 删除的是覆盖内置技能的同名用户技能时，内置技能会重新生效，保留启用状态。
     */
    suspend fun deleteSkill(skill: SkillMetadata): Boolean = withContext(Dispatchers.IO) {
        val name = skill.name
        val deleted = synchronized(this@SkillManager) { deleteSkillDir(getSkillsDir(), skill) }
        // 还有同名技能（被覆盖的内置技能或另一个同名用户技能）会继续生效，保留启用状态
        if (deleted && listSkills().none { it.name == name }) {
            settingsStore.update { settings ->
                settings.copy(
                    assistants = settings.assistants.map { assistant ->
                        if (assistant.enabledSkills.contains(name)) {
                            assistant.copy(enabledSkills = assistant.enabledSkills - name)
                        } else {
                            assistant
                        }
                    }
                )
            }
        }
        deleted
    }

    /**
     * 清理所有助手 enabledSkills 中已不存在于磁盘的技能名。
     *
     * 当用户在 App 外直接删除 /skills/ 目录下的技能时，不会走 [deleteSkill] 的清理逻辑，
     * 导致 enabledSkills 残留"幽灵"技能名，使扩展入口角标计数偏大。
     */
    suspend fun pruneOrphanedEnabledSkills(): List<SkillMetadata> = withContext(Dispatchers.IO) {
        val skills = listSkills()
        val existing = skills.mapTo(HashSet()) { it.name }
        settingsStore.update { settings ->
            var changed = false
            val newAssistants = settings.assistants.map { assistant ->
                val pruned = assistant.enabledSkills.filterTo(LinkedHashSet()) { it in existing }
                if (pruned.size != assistant.enabledSkills.size) {
                    changed = true
                    assistant.copy(enabledSkills = pruned)
                } else {
                    assistant
                }
            }
            if (changed) settings.copy(assistants = newAssistants) else settings
        }
        skills
    }

    fun getSkillDir(skillName: String): File? = resolveSkillDir(skillName)

    /**
     * 保存单个技能文件（技能详情页的编辑器走这里）。
     *
     * 上游 `9f02586d`：原实现直接 `target.writeText(content)`，**IO 失败（mkdtemp 不成、
     * 磁盘写满、路径异常）会抛异常**——调用方 `SkillDetailVM.saveFile` 在 IO 协程里没有
     * try/catch，异常直接冒到 viewModelScope ⇒ **保存失败 = 应用崩溃**；而且写到一半失败
     * 会留下半截文件（原内容已毁）。
     *
     * 改成「同目录临时文件 + rename」：写失败时原文件完好，异常转成返回 false 由 UI 提示。
     * **与上游的一处差异**：这里检查 `renameTo` 的返回值（上游忽略）——该调用本就是为了
     * 把「保存失败」如实报出去，忽略返回值会让失败静默成功。
     */
    @Synchronized
    fun saveSkillFile(skillName: String, relativePath: String, content: String): Boolean {
        if (relativePath == SKILL_SOURCE_FILE) return false
        val skillDir = resolveSkillDir(skillName) ?: return false
        val target = SkillPaths.resolveSkillFile(skillDir, relativePath) ?: return false
        return writeFileAtomically(target, content)
    }

    fun saveSkillFilesAtomically(skillName: String, files: Map<String, String>): Boolean {
        return saveSkillFileBytesAtomically(
            skillName = skillName,
            files = files.mapValues { it.value.toByteArray() },
        )
    }

    @Synchronized
    fun saveSkillFileBytesAtomically(skillName: String, files: Map<String, ByteArray>): Boolean {
        val skillMd = files["SKILL.md"] ?: return false
        // 目录名必须和 SKILL.md 的 name 一致，否则写完后按 name 找不到目录：
        // 技能会「消失」在列表外，只能当无效目录清理掉。所有整目录写入（安装/导入/AI 保存/更新）
        // 都会经过这里，是拦住目录名漂移的最后一道闸。
        if (SkillValidator.validate(skillMd.toString(Charsets.UTF_8)).getOrNull() != skillName) {
            Log.w(TAG, "saveSkillFileBytesAtomically: Invalid SKILL.md for $skillName")
            return false
        }
        val skillsDir = getSkillsDir()
        val targetDir = resolveSkillDir(skillName) ?: return false
        val stagingDir = createTempSkillDir(skillsDir, skillName, "staging") ?: return false
        var backupDir: File? = null

        try {
            for ((relativePath, content) in files) {
                val target = SkillPaths.resolveSkillFile(stagingDir, relativePath) ?: return false
                target.parentFile?.mkdirs()
                target.writeBytes(content)
            }

            if (!stagingDir.resolve("SKILL.md").exists()) return false

            if (targetDir.exists()) {
                backupDir = createTempSkillDir(skillsDir, skillName, "backup") ?: return false
                if (!targetDir.renameTo(backupDir)) return false
            }

            if (!stagingDir.renameTo(targetDir)) {
                if (backupDir != null && !targetDir.exists()) {
                    backupDir.renameTo(targetDir)
                }
                return false
            }

            backupDir?.deleteRecursivelyNoFollow()
            return true
        } catch (e: Exception) {
            Log.w(TAG, "saveSkillFilesAtomically: Failed to save $skillName", e)
            if (backupDir != null && !targetDir.exists()) {
                backupDir.renameTo(targetDir)
            }
            return false
        } finally {
            if (stagingDir.exists()) {
                stagingDir.deleteRecursivelyNoFollow()
            }
            if (backupDir?.exists() == true && targetDir.exists()) {
                backupDir.deleteRecursivelyNoFollow()
            }
        }
    }

    @Synchronized
    fun deleteSkillFile(skillName: String, relativePath: String): Boolean {
        if (relativePath == SKILL_SOURCE_FILE) return false
        val skillDir = resolveSkillDir(skillName) ?: return false
        val target = SkillPaths.resolveSkillFile(skillDir, relativePath) ?: return false
        return target.delete()
    }

    fun resolveSkillFile(skillName: String, relativePath: String): File? {
        val skillDir = resolveSkillDir(skillName) ?: return null
        return SkillPaths.resolveSkillFile(skillDir, relativePath)
    }

    override fun readForUpdate(name: String): Map<String, ByteArray>? = readSkillFilesBytes(name)

    @Synchronized
    override fun commitUpdate(
        name: String,
        expected: Map<String, String>?,
        files: Map<String, ByteArray>,
        backup: Boolean,
    ): SkillCommitResult {
        return commitSkillUpdate(name, readSkillFilesBytes(name), expected, files, backup,
            getSkillsDir().resolve(".update-backups")) { saveSkillFileBytesAtomically(name, it) }
    }

    private fun resolveSkillDir(skillName: String): File? {
        return SkillPaths.resolveSkillDir(getSkillsDir(), skillName)
    }

    private fun createTempSkillDir(skillsRoot: File, skillName: String, suffix: String): File? {
        repeat(100) { attempt ->
            val candidate = skillsRoot.resolve(".$skillName.$suffix.$attempt.tmp")
            if (!candidate.exists() && candidate.mkdirs()) {
                return candidate
            }
        }
        return null
    }

    /**
     * 读取技能目录下**全部文件**的原始字节（相对路径 → 内容），供「覆盖前保留既有内容」使用。
     *
     * 为什么需要：`saveSkillFilesAtomically` 是**整目录替换**——AI 用 `save_skill` 覆盖同名技能时，
     * 若只提交 `SKILL.md`，用户原有的附属文件（示例、脚本、模板）会被无声删掉。
     * 技能目录很小（通常 <1MB），全量读回内存的开销可忽略。
     *
     * @return 技能不存在时返回 null（与「存在但目录为空」区分）
     */
    @Synchronized
    fun readSkillFilesBytes(skillName: String): Map<String, ByteArray>? {
        val skillDir = resolveSkillDir(skillName) ?: return null
        if (!skillDir.isDirectory) return null
        val root = skillDir.toPath()
        val files = LinkedHashMap<String, ByteArray>()
        skillDir.walkTopDown()
            .filter { it.isFile }
            .forEach { file ->
                val relative = root.relativize(file.toPath()).toString().replace('\\', '/')
                files[relative] = file.readBytes()
            }
        return files
    }
}

data class SkillMetadata(
    val name: String,
    val description: String,
    val compatibility: String? = null,
    /** #1901 单分类：SKILL.md frontmatter 的可选手写字段；只在管理页做组织维度，不进 systemPrompt。 */
    val category: String? = null,
    val skillDir: File,
    /** 内置技能：随 APK 发布解压到 filesDir/builtin_skills，只读、不可删除/编辑 */
    val builtin: Boolean = false,
    val source: SkillSource? = null,
) {
    val skillFile: File get() = skillDir.resolve("SKILL.md")
}
