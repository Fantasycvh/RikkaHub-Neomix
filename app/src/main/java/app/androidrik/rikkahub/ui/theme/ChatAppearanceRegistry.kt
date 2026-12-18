package app.androidrik.rikkahub.ui.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.res.stringResource
import app.androidrik.plugin.api.RikkaPlugin
import app.androidrik.plugin.manager.PluginLifecycleObserver
import app.androidrik.plugin.manager.PluginManager
import app.androidrik.plugin.manager.PluginResources
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.builtinSkinChatLink
import app.androidrik.rikkahub.data.model.AppearanceGradient
import app.androidrik.rikkahub.data.model.BubbleMaterial
import app.androidrik.rikkahub.data.model.ChatAppearance
import app.androidrik.rikkahub.data.model.ChatBubble
import app.androidrik.rikkahub.data.model.ChatBubbleGeometry
import app.androidrik.rikkahub.data.model.ChatLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ChatAppearancePreset(
    val id: String,
    val name: String,
    val appearance: ChatAppearance,
    @StringRes val nameRes: Int? = null,
) {
    @Composable
    fun localizedName(): String = nameRes?.let { stringResource(it) } ?: name
}

/** Native plugin extension, deliberately in UI like PluginToolUIRendererProvider. */
interface PluginChatAppearanceProvider : RikkaPlugin {
    val chatAppearancePresets: List<ChatAppearancePreset> get() = emptyList()
    val chatLayouts: List<ChatLayoutRenderer> get() = emptyList()
}

/** Namespaced, observable contributions. Closing an old handle cannot remove its replacement. */
class ChatAppearanceRegistry {
    private val contributions = linkedMapOf<String, List<ChatAppearancePreset>>()
    private val state = MutableStateFlow<List<ChatAppearancePreset>>(emptyList())
    val presets = state.asStateFlow()

    @Synchronized
    fun register(owner: String, presets: List<ChatAppearancePreset>): AutoCloseable {
        require(owner.isNotBlank() && ':' !in owner)
        require(presets.all { it.id.isNotBlank() && ':' !in it.id && it.name.isNotBlank() })
        require(presets.map { it.id }.distinct().size == presets.size)
        val owned = presets.map { it.copy(id = "$owner:${it.id}", appearance = it.appearance.normalized()) }
        contributions[owner] = owned
        publish()
        return AutoCloseable {
            synchronized(this) {
                if (contributions[owner] === owned) {
                    contributions.remove(owner)
                    publish()
                }
            }
        }
    }

    private fun publish() { state.value = contributions.values.flatten() }

    companion object {
        val shared = ChatAppearanceRegistry()

        /** 启动时调用一次；owner "builtin.chat" 与插件 owner 命名空间隔离。 */
        fun installBuiltins(registry: ChatAppearanceRegistry = shared) {
            registry.register("builtin.chat", builtinChatAppearancePresets)
        }
    }
}

/** 内置聊天外观方案：与第三轮皮肤档位（[builtinSkinChatLink]）配套，应用皮肤时联动选择。 */
val builtinChatAppearancePresets = listOf(
    ChatAppearancePreset("glass", "Modern Flagship (Glass Bubbles)", ChatAppearance(
        userBubble = ChatBubble(material = BubbleMaterial.GLASS,
            geometry = ChatBubbleGeometry(radiusDp = 18f, tailCornerDp = 5f,
                paddingHorizontalDp = 12f, paddingVerticalDp = 9f)),
        assistantBubble = ChatBubble(
            geometry = ChatBubbleGeometry(radiusDp = 18f,
                paddingHorizontalDp = 12f, paddingVerticalDp = 9f)),
    ), R.string.chat_appearance_builtin_glass),
    ChatAppearancePreset("paper", "Paper (Flat Reading)", ChatAppearance(
        userBubble = ChatBubble(colorHex = "#EBDFC9",
            geometry = ChatBubbleGeometry(radiusDp = 14f, tailCornerDp = 5f,
                paddingHorizontalDp = 13f, paddingVerticalDp = 9f)),
        assistantBubble = ChatBubble(visible = false)),
        R.string.chat_appearance_builtin_paper,
    ),
    ChatAppearancePreset("engineering", "Engineering (Flat)", ChatAppearance(
        userBubble = ChatBubble(
            geometry = ChatBubbleGeometry(radiusDp = 8f, tailCornerDp = 3f,
                paddingHorizontalDp = 12f, paddingVerticalDp = 8f)),
        assistantBubble = ChatBubble(visible = false)),
        R.string.chat_appearance_builtin_engineering,
    ),
    ChatAppearancePreset("ios", "iOS Style (Flat)", ChatAppearance(
        userBubble = ChatBubble(
            geometry = ChatBubbleGeometry(radiusDp = 18f, tailCornerDp = 6f,
                paddingHorizontalDp = 12f, paddingVerticalDp = 8f)),
        assistantBubble = ChatBubble(visible = false)),
        R.string.chat_appearance_builtin_ios,
    ),
    ChatAppearancePreset("premium-dark", "Sky Blue (Gradient Bubbles)", ChatAppearance(
        userBubble = ChatBubble(
            material = BubbleMaterial.GRADIENT,
            gradient = AppearanceGradient(listOf("#2A6687", "#173D58")),
            geometry = ChatBubbleGeometry(
                radiusDp = 20f, tailCornerDp = 6f, maxWidthFraction = 0.92f,
                paddingHorizontalDp = 14f, paddingVerticalDp = 10f,
            ),
        ),
        assistantBubble = ChatBubble(visible = false),
    ), R.string.chat_appearance_builtin_premium_dark),
    ChatAppearancePreset("material_you", "Material You Classic", ChatAppearance(
        userBubble = ChatBubble(
            geometry = ChatBubbleGeometry(
                radiusDp = 16f, tailCornerDp = 6f,
                paddingHorizontalDp = 12f, paddingVerticalDp = 8f,
            ),
        ),
        assistantBubble = ChatBubble(visible = false),
    ), R.string.chat_appearance_builtin_material_you),
    ChatAppearancePreset("material_expressive", "MD3 Expressive", ChatAppearance(
        userBubble = ChatBubble(
            geometry = ChatBubbleGeometry(
                radiusDp = 22f, tailCornerDp = 6f,
                paddingHorizontalDp = 14f, paddingVerticalDp = 10f,
            ),
        ),
        assistantBubble = ChatBubble(
            visible = true,
            geometry = ChatBubbleGeometry(
                radiusDp = 20f,
                paddingHorizontalDp = 14f, paddingVerticalDp = 10f,
            ),
        ),
    ), R.string.chat_appearance_builtin_material_expressive),
    ChatAppearancePreset("minimal", "Minimal", ChatAppearance(
        layout = ChatLayout(listSpacingDp = 12f),
        userBubble = ChatBubble(
            geometry = ChatBubbleGeometry(
                radiusDp = 10f, tailCornerDp = null,
                paddingHorizontalDp = 12f, paddingVerticalDp = 8f,
            ),
        ),
        assistantBubble = ChatBubble(visible = false),
    ), R.string.chat_appearance_builtin_minimal),
)

fun resolveChatAppearance(
    display: DisplaySetting,
    presets: List<ChatAppearancePreset>,
): ChatAppearance = resolveAppSkin(display, chatPresets = presets).chat

private data class ProvidedAppearance(val display: DisplaySetting, val appearance: ChatAppearance)
private val LocalChatAppearance = compositionLocalOf<ProvidedAppearance?> { null }

@Composable
fun rememberChatAppearance(display: DisplaySetting): ChatAppearance {
    LocalChatAppearance.current?.takeIf { it.display == display }?.let { return it.appearance }
    return rememberAppSkin(display).chat
}

@Composable
fun ChatAppearanceProvider(display: DisplaySetting, content: @Composable () -> Unit) {
    val appearance = rememberChatAppearance(display)
    CompositionLocalProvider(LocalChatAppearance provides ProvidedAppearance(display, appearance), content = content)
}

fun installPluginChatAppearanceBridge(
    manager: PluginManager,
    registry: ChatAppearanceRegistry = ChatAppearanceRegistry.shared,
    layoutRegistry: ChatLayoutRegistry = ChatLayoutRegistry.shared,
    skinRegistry: AppSkinRegistry = AppSkinRegistry.shared,
) {
    manager.addObserver(object : PluginLifecycleObserver {
        override suspend fun onPluginEnabled(plugin: RikkaPlugin, resources: PluginResources) {
            if (plugin is PluginAppSkinProvider) {
                resources.register { skinRegistry.register(plugin.id, plugin.appSkins) }
            }
            if (plugin is PluginChatAppearanceProvider) {
                resources.register { registry.register(plugin.id, plugin.chatAppearancePresets) }
                resources.register { layoutRegistry.register(plugin.id, plugin.chatLayouts) }
            }
        }
    })
}
