package app.androidrik.rikkahub.data.ai.transformers

import android.content.Context
import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.regex.MapRegexMacroResolver
import app.androidrik.rikkahub.data.ai.regex.RegexMacroResolver
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.model.Assistant
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.Temporal
import java.util.Locale
import java.util.TimeZone

data class PlaceholderCtx(
    val context: Context,
    val settingsStore: SettingsStore,
    val model: Model,
    val assistant: Assistant,
)

interface PlaceholderProvider {
    val placeholders: Map<String, PlaceholderInfo>
}

data class PlaceholderInfo(
    val displayName: @Composable () -> Unit,
    val resolver: (PlaceholderCtx) -> String
)

class PlaceholderBuilder {
    private val placeholders = mutableMapOf<String, PlaceholderInfo>()

    fun placeholder(
        key: String,
        displayName: @Composable () -> Unit,
        resolver: (PlaceholderCtx) -> String
    ) {
        placeholders[key] = PlaceholderInfo(displayName, resolver)
    }

    fun build(): Map<String, PlaceholderInfo> = placeholders.toMap()
}

fun buildPlaceholders(block: PlaceholderBuilder.() -> Unit): Map<String, PlaceholderInfo> {
    return PlaceholderBuilder().apply(block).build()
}

object DefaultPlaceholderProvider : PlaceholderProvider {
    override val placeholders: Map<String, PlaceholderInfo> = buildPlaceholders {
        placeholder("cur_date", { Text(stringResource(R.string.placeholder_current_date)) }) {
            LocalDate.now().toDateString()
        }

        // `{{cur_datetime}}`：日期 + 时间。此前内置系统提示就写着它，但表里没有这个键，
        // 于是原样发给模型（"Time: {{cur_datetime}}"）。补上这个 key 让既有提示词真正生效。
        placeholder("cur_datetime", { Text(stringResource(R.string.placeholder_current_datetime)) }) {
            LocalDateTime.now().toDateTimeString()
        }

        placeholder("model_id", { Text(stringResource(R.string.placeholder_model_id)) }) {
            it.model.modelId
        }

        placeholder("model_name", { Text(stringResource(R.string.placeholder_model_name)) }) {
            it.model.displayName
        }

        placeholder("locale", { Text(stringResource(R.string.placeholder_locale)) }) {
            Locale.getDefault().displayName
        }

        placeholder("timezone", { Text(stringResource(R.string.placeholder_timezone)) }) {
            TimeZone.getDefault().displayName
        }

        placeholder("system_version", { Text(stringResource(R.string.placeholder_system_version)) }) {
            "Android SDK v${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})"
        }

        placeholder("device_info", { Text(stringResource(R.string.placeholder_device_info)) }) {
            "${Build.BRAND} ${Build.MODEL}"
        }

        placeholder("nickname", { Text(stringResource(R.string.placeholder_nickname)) }) {
            it.settingsStore.settingsFlow.value.displaySetting.userNickname.ifBlank { "user" }
        }

        placeholder("char", { Text(stringResource(R.string.placeholder_char)) }) {
            it.assistant.name.ifBlank { "assistant" }
        }

        placeholder("user", { Text(stringResource(R.string.placeholder_user)) }) {
            it.settingsStore.settingsFlow.value.displaySetting.userNickname.ifBlank { "user" }
        }
    }

    private fun Temporal.toDateString() = DateTimeFormatter
        .ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(Locale.getDefault())
        .format(this)

    private fun LocalDateTime.toDateTimeString() = DateTimeFormatter
        .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(Locale.getDefault())
        .format(this)
}

object PlaceholderTransformer : InputMessageTransformer, KoinComponent {
    private val defaultProvider = DefaultPlaceholderProvider

    override fun volatileSpans(
        ctx: TransformerContext,
        original: List<UIMessage>,
        transformed: List<UIMessage>,
    ): List<List<IntRange>> {
        val before = original.associateBy { it.id }
        return transformed.map { output ->
            val input = before[output.id] ?: return@map emptyList()
            if (input === output) emptyList() else
                changedOutputRange(input.countingBody(), output.countingBody())
        }
    }

    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        val settingsStore = get<SettingsStore>()
        return messages.map { message ->
            var changed = false
            val parts = message.parts.map { part ->
                if (part !is UIMessagePart.Text) {
                    part
                } else {
                    val replaced = replacePlaceholders(text = part.text, ctx = ctx, settingsStore = settingsStore)
                    if (replaced === part.text) {
                        part
                    } else {
                        changed = true
                        part.copy(text = replaced)
                    }
                }
            }
            // 长会话里绝大多数文本没有占位符:不复制消息,避免整段历史的无谓分配
            if (changed) message.copy(parts = parts) else message
        }
    }

    private fun replacePlaceholders(
        text: String,
        ctx: TransformerContext,
        settingsStore: SettingsStore
    ): String {
        // 所有占位符都含 '{'。先做一次廉价扫描:没有花括号就直接返回原串(含 1MB 级长文本的会话
        // 上这是本转换器的主要开销来源——每个 part 要扫 20 遍)。
        if (text.indexOf('{') < 0) return text
        var result = text

        val ctx = PlaceholderCtx(
            context = ctx.context,
            settingsStore = settingsStore,
            model = ctx.model,
            assistant = ctx.assistant
        )
        defaultProvider.placeholders.forEach { (key, placeholderInfo) ->
            // 只有文本真的含该 key 时才求值并替换:避免每个 part 都做 20 次全量扫描和字符串分配
            if (!result.contains(key, ignoreCase = true)) return@forEach
            val value = placeholderInfo.resolver(ctx)
            result = result
                .replace(oldValue = "{{$key}}", newValue = value, ignoreCase = true)
                .replace(oldValue = "{$key}", newValue = value, ignoreCase = true)
        }

        return result
    }
}

internal fun buildStaticRegexPlaceholders(
    assistant: Assistant?,
    userNickname: String,
    model: Model? = null,
): Map<String, () -> String> {
    val effectiveUser = userNickname.ifBlank { "user" }
    val effectiveChar = assistant?.name?.ifBlank { "assistant" } ?: "assistant"
    val map = linkedMapOf<String, () -> String>(
        "cur_date" to {
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                .withLocale(Locale.getDefault())
                .format(LocalDate.now())
        },
        "cur_datetime" to {
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withLocale(Locale.getDefault())
                .format(LocalDateTime.now())
        },
        "locale" to { Locale.getDefault().displayName },
        "timezone" to { TimeZone.getDefault().displayName },
        "system_version" to {
            runCatching { "Android SDK v${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})" }.getOrDefault("")
        },
        "device_info" to {
            runCatching { listOfNotNull(Build.BRAND, Build.MODEL).joinToString(" ").trim() }.getOrDefault("")
        },
        "nickname" to { effectiveUser },
        "user" to { effectiveUser },
        "char" to { effectiveChar },
    )
    if (model != null) {
        map["model_id"] = { model.modelId }
        map["model_name"] = { model.displayName }
    }
    return map
}

internal fun buildRequestRegexMacroResolver(ctx: TransformerContext): RegexMacroResolver =
    MapRegexMacroResolver(
        staticValues = buildStaticRegexPlaceholders(
            assistant = ctx.assistant,
            userNickname = ctx.settings.displaySetting.userNickname,
            model = ctx.model,
        ),
        dynamicVars = ctx.tavernMacroVars,
    )

internal fun buildDisplayRegexMacroResolver(
    assistant: Assistant?,
    userNickname: String,
    model: Model? = null,
): RegexMacroResolver = MapRegexMacroResolver(
    staticValues = buildStaticRegexPlaceholders(
        assistant = assistant,
        userNickname = userNickname,
        model = model,
    ),
    dynamicVars = null,
)

/**
 * 单次动作（发送入库、轮中引导消息入库、消息/思考编辑 runOnEdit、上下文预览注入收集）使用的宏解析器：
 * 同时具备静态占位符与独立的一次性动态宏变量表。
 */
internal fun buildActionRegexMacroResolver(
    assistant: Assistant?,
    userNickname: String,
    model: Model? = null,
): RegexMacroResolver = MapRegexMacroResolver(
    staticValues = buildStaticRegexPlaceholders(
        assistant = assistant,
        userNickname = userNickname,
        model = model,
    ),
    dynamicVars = mutableMapOf(),
)
