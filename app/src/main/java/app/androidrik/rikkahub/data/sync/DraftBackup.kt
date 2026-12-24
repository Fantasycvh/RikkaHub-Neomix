package app.androidrik.rikkahub.data.sync

import app.androidrik.rikkahub.data.draft.CHAT_DRAFTS_FILE_NAME
import app.androidrik.rikkahub.data.draft.MAX_DRAFT_ENTRIES
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.uuid.Uuid

/**
 * 聊天草稿进备份（D596 ⑥，适配本仓）。
 *
 * 界面说法是「输入框里还没发出去的文字」：备份只带各草稿的 `text`，不带附件/待发引用等
 * （草稿里的附件仍在 `upload/` 等文件目录里，跟随 FILES 备份；`drafts.json` 只是文字清单）。
 * 只要 FILES 且 MISC 文件分组在范围内就写入一份 `drafts.json`（没有草稿也写空清单，覆盖恢复
 * 才能据此清空本机旧草稿文字）。
 *
 * 正常运行时通过 ChatDraftStore 读写，只有未启动仓库的离线恢复直接操作文件。
 * - OVERWRITE：备份里没有的草稿文字清空（附件等字段保留），有文字的新建；
 * - MERGE：备份里的文字覆盖/补齐，备份外的本机草稿原样保留。
 * 读写均不依赖 Android API，可在 JVM 单测。
 */
internal object DraftBackup {
    /** zip 内的草稿清单条目名。 */
    const val ZIP_ENTRY = "drafts.json"
    const val MAX_BYTES = 32L * 1024 * 1024

    private const val FORMAT = 1

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** 离线备份不得把读取失败当成空清单，否则覆盖恢复会误清草稿。 */
    fun exportTexts(filesDir: File): Map<String, String> {
        val file = File(filesDir, CHAT_DRAFTS_FILE_NAME)
        if (!file.isFile) return emptyMap()
        val root = json.parseToJsonElement(file.readText()).jsonObject
        val drafts = root.getValue("drafts").jsonObject
        return drafts.mapNotNull { (id, element) ->
            val text = ((element as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
            text?.takeIf { it.isNotBlank() }?.let { id to it }
        }.toMap()
    }

    /** 编码备份条目内容 `{"format":1,"drafts":{"<uuid>":"text"}}`。 */
    fun encode(texts: Map<String, String>): String = buildJsonObject {
        put("format", FORMAT)
        put("drafts", buildJsonObject {
            texts.toSortedMap().forEach { (id, text) ->
                if (text.isNotBlank()) put(id, JsonPrimitive(text))
            }
        })
    }.toString().also { check(it.toByteArray().size <= MAX_BYTES) { "Draft backup exceeds size limit" } }

    /** 空清单有清空语义，任何不认识的条目都要在写入前拒绝，不能静默跳过。 */
    fun decode(payload: ByteArray): Map<String, String> {
        val root = json.parseToJsonElement(payload.decodeToString(throwOnInvalidSequence = true)).jsonObject
        check(root["format"] == JsonPrimitive(FORMAT)) { "Unsupported drafts backup format" }
        val drafts = root["drafts"] as? JsonObject ?: error("Missing drafts object")
        check(drafts.size <= MAX_DRAFT_ENTRIES) { "Too many drafts" }
        return drafts.mapValues { (id, value) ->
            check(Uuid.parse(id).toString() == id) { "Invalid draft ID" }
            check(value is JsonPrimitive && value.isString && value.content.isNotBlank()) { "Invalid draft text" }
            value.content
        }
    }

    /**
     * 把备份条目写回 `chat_drafts.json`。返回应用到的草稿条数（备份清单里的非空文字数）。
     * 备份条目结构非法时抛错（由恢复流程整体失败，不静默丢数据）。
     */
    fun importBytes(filesDir: File, payload: ByteArray, mode: RestoreMode): Int {
        val incoming = decode(payload)

        val file = File(filesDir, CHAT_DRAFTS_FILE_NAME)
        val existingRoot = if (file.isFile) {
            json.parseToJsonElement(file.readText()).jsonObject.also {
                check(it["drafts"] is JsonObject) { "Invalid local draft file" }
            }
        } else null
        val existingVersion = existingRoot?.get("version")?.jsonPrimitive?.intOrNull ?: 1
        val existingDrafts = existingRoot?.get("drafts") as? JsonObject ?: JsonObject(emptyMap())

        val merged = LinkedHashMap<String, JsonElement>()
        existingDrafts.forEach { (id, element) ->
            val obj = element as? JsonObject ?: run {
                merged[id] = element
                return@forEach
            }
            val text = incoming[id]
            val updated: JsonObject = when (mode) {
                RestoreMode.OVERWRITE -> JsonObject(obj + ("text" to JsonPrimitive(text ?: "")))
                RestoreMode.MERGE -> if (text != null) JsonObject(obj + ("text" to JsonPrimitive(text))) else obj
            }
            if (mode == RestoreMode.OVERWRITE && text == null && isBlankDraftObject(updated)) {
                return@forEach
            }
            merged[id] = updated
        }
        incoming.forEach { (id, text) ->
            if (id !in existingDrafts) {
                merged[id] = buildJsonObject { put("text", JsonPrimitive(text)) }
            }
        }

        check(merged.size <= MAX_DRAFT_ENTRIES) { "Too many drafts to restore without losing local drafts" }
        val encoded = buildJsonObject {
            put("version", existingVersion)
            put("drafts", JsonObject(merged))
        }.toString()
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile ?: File("."), "${file.name}.tmp")
        tmp.writeText(encoded)
        try {
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        return incoming.size
    }

    /**
     * 覆盖模式用于判断「文字已清空且没有其它内容」的草稿对象能否整条删掉。
     * 附件（attachments）、待发引用（pendingQuote）、待加载技能（pendingSkills）、编辑态
     * （editing）任一非空就保留，与 [app.androidrik.rikkahub.data.draft.ChatDraft.isEmpty] 同口径。
     */
    private fun isBlankDraftObject(obj: JsonObject): Boolean {
        val text = (obj["text"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (text.isNotBlank()) return false
        val hasAttachments = (obj["attachments"] as? JsonArray)?.isNotEmpty() == true
        val hasQuote = (obj["pendingQuote"] as? JsonObject)?.isNotEmpty() == true
        val hasSkills = (obj["pendingSkills"] as? JsonArray)?.isNotEmpty() == true
        val hasEditing = (obj["editing"] as? JsonObject)?.isNotEmpty() == true
        return !hasAttachments && !hasQuote && !hasSkills && !hasEditing
    }
}
