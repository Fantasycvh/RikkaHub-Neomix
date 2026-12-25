package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

/**
 * 会话级权限三档（Round 5 §1.3，合流 design-session-permission-modes.md）。
 *
 * 数值顺序 [rank] 用于判定升/降档：降档立即终止在跑生成轮次，升档需一次风险确认。
 */
@Serializable
enum class SessionPermissionMode(val storageValue: String, val rank: Int) {
    @SerialName("plan")
    PLAN("plan", 0),

    @SerialName("guarded")
    GUARDED("guarded", 1),

    @SerialName("full")
    FULL("full", 2);

    fun isDowngradeTo(target: SessionPermissionMode): Boolean = target.rank < rank

    fun isUpgradeTo(target: SessionPermissionMode): Boolean = target.rank > rank

    companion object {
        fun fromStorage(raw: String?): SessionPermissionMode = when (raw?.trim()?.lowercase()) {
            PLAN.storageValue -> PLAN
            GUARDED.storageValue -> GUARDED
            FULL.storageValue -> FULL
            else -> GUARDED
        }
    }
}

/**
 * 单聊会话级配置覆写（DB v91→92 单 JSON 列 `session_overrides`）。
 *
 * `null` 表示继承助手默认；[reasoningPresetCleared] 区分「本会话显式清除了助手预设」
 * 与「未覆写预设」（两者在 `reasoningPresetId == null` 时无法区分）。
 */
@Serializable
data class SessionOverrides(
    val enableWebSearch: Boolean? = null,
    val reasoningLevel: ReasoningLevel? = null,
    val reasoningPresetId: String? = null,
    val reasoningPresetCleared: Boolean = false,
    val localTools: List<LocalToolOption>? = null,
    val mcpServers: Set<Uuid>? = null,
    val enabledSkills: Set<String>? = null,
) {
    val isEmpty: Boolean
        get() = enableWebSearch == null &&
            reasoningLevel == null &&
            reasoningPresetId == null &&
            !reasoningPresetCleared &&
            localTools == null &&
            mcpServers == null &&
            enabledSkills == null

    fun normalized(): SessionOverrides? = takeUnless { it.isEmpty }

    /** 清除预设时保留当前档位或继承关系，避免把助手的当前档位固化进会话。 */
    fun withReasoning(level: ReasoningLevel?, presetId: String?): SessionOverrides = copy(
        reasoningLevel = level ?: reasoningLevel,
        reasoningPresetId = presetId,
        reasoningPresetCleared = presetId == null,
    )
}

enum class ConfigValueSource {
    INHERITED,
    OVERRIDE,
}

data class EffectiveSessionConfig(
    val effectiveAssistant: Assistant,
    val permissionMode: SessionPermissionMode,
    val webSearchSource: ConfigValueSource,
    val reasoningSource: ConfigValueSource,
    val localToolsSource: ConfigValueSource,
    val mcpServersSource: ConfigValueSource,
    val enabledSkillsSource: ConfigValueSource,
) {
    val overrideCount: Int
        get() = listOf(
            webSearchSource,
            reasoningSource,
            localToolsSource,
            mcpServersSource,
            enabledSkillsSource,
        ).count { it == ConfigValueSource.OVERRIDE }

    val hasAnyOverride: Boolean
        get() = overrideCount > 0
}

/**
 * 统一解析助手默认 + 会话级覆写 + 权限档位（全链路唯一真源）。
 *
 * - 群聊强制隔离：全部回落 [assistant] 原值、来源全 [ConfigValueSource.INHERITED]、
 *   权限档固定 [SessionPermissionMode.GUARDED]。
 * - 传入 `valid*` 集合时自动过滤已删除的 MCP/技能/预设引用，不报错不崩。
 */
fun resolveEffectiveSessionConfig(
    assistant: Assistant,
    conversation: Conversation,
    validMcpServerIds: Set<Uuid>? = null,
    validSkillNames: Set<String>? = null,
    validReasoningPresetIds: Set<String>? = null,
): EffectiveSessionConfig {
    if (conversation.groupChat != null) {
        return EffectiveSessionConfig(
            effectiveAssistant = assistant,
            permissionMode = SessionPermissionMode.GUARDED,
            webSearchSource = ConfigValueSource.INHERITED,
            reasoningSource = ConfigValueSource.INHERITED,
            localToolsSource = ConfigValueSource.INHERITED,
            mcpServersSource = ConfigValueSource.INHERITED,
            enabledSkillsSource = ConfigValueSource.INHERITED,
        )
    }

    val overrides = conversation.sessionOverrides?.normalized()

    val effectiveWebSearch = overrides?.enableWebSearch ?: assistant.enableWebSearch
    val webSearchSource = if (overrides?.enableWebSearch != null) {
        ConfigValueSource.OVERRIDE
    } else {
        ConfigValueSource.INHERITED
    }

    val effectiveReasoningLevel = overrides?.reasoningLevel ?: assistant.reasoningLevel
    val presetOverrideId = overrides?.reasoningPresetId
    val presetOverrideValid = presetOverrideId != null &&
        (validReasoningPresetIds == null || presetOverrideId in validReasoningPresetIds)
    val effectiveReasoningPresetId = when {
        overrides?.reasoningPresetCleared == true -> null
        presetOverrideValid -> presetOverrideId
        presetOverrideId != null -> assistant.reasoningPresetId
            ?.takeIf { id -> validReasoningPresetIds == null || id in validReasoningPresetIds }
        else -> assistant.reasoningPresetId
    }
    val hasEffectiveReasoningOverride = overrides != null && (
        overrides.reasoningLevel != null ||
            overrides.reasoningPresetCleared ||
            presetOverrideValid
        )
    val reasoningSource = if (hasEffectiveReasoningOverride) {
        ConfigValueSource.OVERRIDE
    } else {
        ConfigValueSource.INHERITED
    }

    val effectiveLocalTools = overrides?.localTools ?: assistant.localTools
    val localToolsSource = if (overrides?.localTools != null) {
        ConfigValueSource.OVERRIDE
    } else {
        ConfigValueSource.INHERITED
    }

    val effectiveMcpServers = if (overrides?.mcpServers != null) {
        validMcpServerIds?.let { valid ->
            overrides.mcpServers.filterTo(linkedSetOf()) { it in valid }
        } ?: overrides.mcpServers
    } else {
        assistant.mcpServers
    }
    val mcpServersSource = if (overrides?.mcpServers != null) {
        ConfigValueSource.OVERRIDE
    } else {
        ConfigValueSource.INHERITED
    }

    val effectiveSkills = if (overrides?.enabledSkills != null) {
        validSkillNames?.let { valid ->
            overrides.enabledSkills.filterTo(linkedSetOf()) { it in valid }
        } ?: overrides.enabledSkills
    } else {
        assistant.enabledSkills
    }
    val enabledSkillsSource = if (overrides?.enabledSkills != null) {
        ConfigValueSource.OVERRIDE
    } else {
        ConfigValueSource.INHERITED
    }

    val effectiveAssistant = assistant.copy(
        enableWebSearch = effectiveWebSearch,
        reasoningLevel = effectiveReasoningLevel,
        reasoningPresetId = effectiveReasoningPresetId,
        localTools = effectiveLocalTools,
        mcpServers = effectiveMcpServers,
        enabledSkills = effectiveSkills,
    )

    return EffectiveSessionConfig(
        effectiveAssistant = effectiveAssistant,
        permissionMode = conversation.permissionMode,
        webSearchSource = webSearchSource,
        reasoningSource = reasoningSource,
        localToolsSource = localToolsSource,
        mcpServersSource = mcpServersSource,
        enabledSkillsSource = enabledSkillsSource,
    )
}

fun applySessionOverridesToAssistant(
    assistant: Assistant,
    conversation: Conversation,
    validMcpServerIds: Set<Uuid>? = null,
    validSkillNames: Set<String>? = null,
    validReasoningPresetIds: Set<String>? = null,
): Assistant = resolveEffectiveSessionConfig(
    assistant = assistant,
    conversation = conversation,
    validMcpServerIds = validMcpServerIds,
    validSkillNames = validSkillNames,
    validReasoningPresetIds = validReasoningPresetIds,
).effectiveAssistant
