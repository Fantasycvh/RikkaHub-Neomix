package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.files.SkillFrontmatterParser
import app.androidrik.rikkahub.data.files.SkillMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

internal const val STAGE_SKILL_TOOL = "workspace_stage_skill"
private const val MAX_STAGE_FILES = 32
private const val MAX_STAGE_BYTES = 8 * 1024 * 1024

/** A temporary /skill may use its references only while its installed instructions match this turn. */
internal fun availableSshSkills(
    installed: List<SkillMetadata>,
    enabled: Set<String>,
    invoked: List<UIMessageAnnotation.InvokedSkill>,
): List<SkillMetadata> = installed.filter { skill ->
    if (Files.isSymbolicLink(skill.skillDir.toPath()) ||
        !Files.isRegularFile(skill.skillFile.toPath(), LinkOption.NOFOLLOW_LINKS)
    ) return@filter false
    if (skill.name in enabled) return@filter true
    val selection = invoked.firstOrNull { it.name == skill.name } ?: return@filter false
    try {
        SkillFrontmatterParser.extractBody(skill.skillFile.readText()) == selection.instructions
    } catch (_: IOException) {
        false
    }
}

/** Upload only explicitly selected dependencies. Reading instructions never opens an SSH connection here. */
internal fun createStageSkillTool(
    available: List<SkillMetadata>,
    upload: suspend (Map<String, ByteArray>) -> String,
): Tool = Tool(
    name = STAGE_SKILL_TOOL,
    systemPrompt = { _, _ ->
        "If a skill needs files on the SSH host, use `$STAGE_SKILL_TOOL` for only those files. " +
            "Use its returned directory in place of the skill's local root. Run scripts separately with " +
            "the appropriate interpreter via `workspace_shell`. Copies persist on the remote host."
    },
    description = """
        Copy selected files of an available app skill to a fresh directory in this SSH workspace over SFTP.
        Only use this if remote execution requires scripts, templates or assets. Use use_skill for reading.
        Specify relative paths from the skill, up to $MAX_STAGE_FILES files and 8 MiB total.
        Use the returned directory as the skill root. No code is executed. Copies persist on the remote host.
    """.trimIndent(),
    parameters = {
        InputSchema.Obj(buildJsonObject {
            putJsonObject("name") {
                put("type", "string")
                put("description", "Name of the skill loaded with use_skill or selected for this turn")
            }
            putJsonObject("paths") {
                put("type", "array")
                putJsonObject("items") { put("type", "string") }
                put("minItems", 1)
                put("maxItems", MAX_STAGE_FILES)
            }
        }, required = listOf("name", "paths"))
    },
    needsApproval = { true },
    execute = { args ->
        val name = args.jsonObject.getValue("name").jsonPrimitive.content
        val skill = requireNotNull(available.findSkillByName(name)) { "Skill is not available" }
        val paths = args.jsonObject.getValue("paths").jsonArray
        require(paths.size in 1..MAX_STAGE_FILES) { "Select 1 to $MAX_STAGE_FILES skill files" }
        val files = withContext(Dispatchers.IO) {
            readSkillDependencies(skill, paths.map { it.jsonPrimitive.content.removePrefix("./") }.distinct())
        }
        val directory = upload(files)
        listOf(UIMessagePart.Text(buildJsonObject {
            put("directory", directory)
            put("files", JsonArray(files.keys.map { JsonPrimitive(it) }))
        }.toString()))
    },
)

private fun readSkillDependencies(skill: SkillMetadata, paths: List<String>): Map<String, ByteArray> {
    val root = skill.skillDir.toPath()
    require(!Files.isSymbolicLink(root) && Files.isRegularFile(root.resolve("SKILL.md"), LinkOption.NOFOLLOW_LINKS)) {
        "Skill no longer available"
    }
    var remaining = MAX_STAGE_BYTES
    return paths.associateWith { relative ->
        var target = root
        for (part in relative.split('/')) {
            require(part.isNotBlank() && part == part.trim() && !part.startsWith('.') &&
                part.none { it == '\\' || it == ':' || it.isISOControl() }) { "Expected a public relative skill path" }
            target = target.resolve(part)
            require(!Files.isSymbolicLink(target)) { "Skill links cannot be uploaded" }
        }
        require(Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) { "Skill file not found: $relative" }
        val size = Files.size(target)
        require(size in 0..remaining.toLong()) { "Skill upload exceeds 8 MiB" }
        remaining -= size.toInt()
        val bytes = ByteArray(size.toInt())
        Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS).use { input ->
            java.io.DataInputStream(input).readFully(bytes)
            require(input.read() == -1) { "Skill file changed during upload" }
        }
        bytes
    }
}
