package app.androidrik.rikkahub.data.datastore

import app.androidrik.rikkahub.data.model.AppSkinComponentOverrides
import app.androidrik.rikkahub.data.model.BubbleMaterial
import app.androidrik.rikkahub.data.model.ChatAppearance
import app.androidrik.rikkahub.data.model.ChatAppearanceDetails
import app.androidrik.rikkahub.data.model.ChatBubble
import app.androidrik.rikkahub.data.model.Avatar
import app.androidrik.rikkahub.data.model.ThemeRoleOverrides
import app.androidrik.rikkahub.data.model.toChatAppearance
import app.androidrik.rikkahub.data.model.withChatAppearance
import kotlin.math.roundToInt
import kotlin.uuid.Uuid
import kotlinx.serialization.SerialName
import app.androidrik.rikkahub.BuildConfig
import kotlinx.serialization.Serializable
import org.koin.core.component.get

const val MIN_ACTIVE_HTML_CARDS = 1
const val MAX_ACTIVE_HTML_CARDS = 4
const val DEFAULT_MAX_ACTIVE_HTML_CARDS = 2
const val DEFAULT_MODEL_CARD_SCALE = 0.81f

// —— UI/外观与配置类型群（批次 4 拆出）：@Serializable 形状逐字保留 ——

@Serializable
enum class ChatFontFamily {
    @SerialName("default")
    DEFAULT,
    @SerialName("serif")
    SERIF,
    @SerialName("monospace")
    MONOSPACE,

    @SerialName("custom")
    CUSTOM,
}

/**
 * 玻璃效果方案二选一（对照上游 BackgroundEffectType）：模糊 / 真玻璃（hazeGlass）。
 * 输入框 / 顶栏 / 聊天列表玻璃层各有独立一份（inputEffectType / topBarEffectType /
 * listGlassEffectType），各自的开关（enableBlurEffect / enableTopBarBlur /
 * enableGlassTheme）只管开不开，开什么方案由各自字段决定。
 * GLASS 依赖 RuntimeShader，<T(33) 或后台 gate 时各消费点自动退回 blur 路线。
 */
@Serializable
enum class BackgroundEffectType {
    @SerialName("blur")
    BLUR,
    @SerialName("glass")
    GLASS,
}

/**
 * 玻璃/磨砂表面上的文字可读性模式（对照 BiliPai LiquidGlassReadabilityMode）：
 * - AUTO：自动适配，效果自身按主题铺底，视觉最「透」；
 * - STABLE_CONTENT：稳定内容色，效果表面加厚铺底/着色，文字对比度不随背景图变化。
 */
@Serializable
enum class LiquidGlassReadabilityMode {
    @SerialName("auto")
    AUTO,
    @SerialName("stable_content")
    STABLE_CONTENT,
}

/**
 * 顶栏样式二选一（上游 b40d7a273 顶栏浮动胶囊，本仓两套共存）：
 * - FULL_BAR（默认）：整条 TopAppBar 挂穿底模糊（liquidGlassChromeEffect，现状）；
 * - CAPSULES：TopAppBar 本身永远透明，菜单键与右侧操作键分别装进浮动胶囊
 *   （ChatTopBarCapsule），胶囊背景效果与输入框同款（enableBlurEffect/inputEffectType），
 *   仅当消息滚到标题栏下方时淡入。旧配置缺字段时默认 FULL_BAR，行为不变。
 */
@Serializable
enum class TopBarChromeStyle {
    @SerialName("full_bar")
    FULL_BAR,
    @SerialName("capsules")
    CAPSULES,
}

/**
 * 聊天输入栏交互模式（第五轮 §2）：
 * - [STANDARD]（默认）：现行标准底部动作行，老用户零改动；
 * - [HUB_RING]：三段式中心圆环（左模型 Chip / 中上下文+工具环 / 右发送停止）。
 */
@Serializable
enum class ChatInputInteractionMode {
    @SerialName("standard")
    STANDARD,
    @SerialName("hub_ring")
    HUB_RING,
}

/**
 * 聊天页头像装饰框预设（轻量个性化，橘瓣灵感；见 design-light-personalization.md）。
 * 纯 Canvas 绘制、随主题取色，作用于聊天页用户/助手双侧头像。
 */
@Serializable
enum class AvatarFrameStyle {
    @SerialName("none") NONE,
    @SerialName("ring") RING,
    @SerialName("gradient") GRADIENT,
    @SerialName("double") DOUBLE,
    @SerialName("dashed") DASHED,
    @SerialName("glow") GLOW,
    /** 自定义图片框：用户导入的正方形透明中框素材（[DisplaySetting.avatarFrameImagePath]）。 */
    @SerialName("custom_image") CUSTOM_IMAGE,
    /** 自定义参数框：JSON 可导入导出的环参数（[DisplaySetting.avatarFrameParams]）。 */
    @SerialName("custom_params") CUSTOM_PARAMS,
}

/** 思维链容器视觉样式（轻量个性化）：卡片=现状，引用条=透明底+左缘主色竖线，极简=无框无线，自定义=JSON 样式。 */
@Serializable
enum class ChainOfThoughtStyle {
    @SerialName("card") CARD,
    @SerialName("quote") QUOTE,
    @SerialName("minimal") MINIMAL,
    @SerialName("custom") CUSTOM,
}

/**
 * 自定义参数框（头像框 CUSTOM_PARAMS 档）。kind 用 String 而非枚举：JSON 导入
 * 未知值按 ring 回退（lorebook 枚举大小写坑的规避），合法域 ring/gradient/double/dashed/glow。
 * hex 均为 `#RRGGBB`，非法值渲染端回退主题色。
 */
@Serializable
data class AvatarFrameParams(
    val kind: String = "ring",
    val colorHex: String = "#6750A4",
    /** 渐变第二色/双环内环色；null = 用 colorHex 的明暗变体。 */
    val secondaryColorHex: String? = null,
    val strokeWidthDp: Float = 2f,
    val dashDp: Float = 6f,
    val gapDp: Float = 4f,
)

/**
 * 思维链自定义样式（CUSTOM 档，JSON 可导入导出）。hex 非法/缺省回退主题派生色；
 * 与三档枚举并存——CUSTOM 档读这里，其余档忽略。
 */
@Serializable
data class ChainOfThoughtCustomStyle(
    /** 容器色；null = 主题 surfaceContainerLow/High（随折叠态）。 */
    val containerColorHex: String? = null,
    /** 强调色：时间线/引用条/收起控制条；null = 主题派生。 */
    val accentColorHex: String? = null,
    val cornerRadiusDp: Float = 16f,
    val timelineLineWidthDp: Float = 1f,
    val showTimeline: Boolean = true,
)

/** 头像框参数方案：命名预设，应用时写入 [DisplaySetting.avatarFrameParams] 并切到 CUSTOM_PARAMS 档。 */
@Serializable
data class AvatarFrameScheme(
    val id: String = Uuid.random().toString(),
    val name: String,
    val params: AvatarFrameParams = AvatarFrameParams(),
)

/** 思维链样式方案：命名预设，应用时写入 [DisplaySetting.chainOfThoughtCustomStyle] 并切到 CUSTOM 档。 */
@Serializable
data class ChainOfThoughtScheme(
    val id: String = Uuid.random().toString(),
    val name: String,
    val style: ChainOfThoughtCustomStyle = ChainOfThoughtCustomStyle(),
)

/**
 * 皮肤档位 → 推荐聊天域方案（设计稿 `docs/design/completed/design-skin-chat-binding.md`）。
 * 绑定态下解析层实时生效（换肤即整套观感切换）；解绑态由用户覆写槽接管。
 * 纯静态数据放在 data 层，供解析与迁移共用；插件皮肤无条目 = 无推荐方案。
 */
val builtinSkinChatLink: Map<String, String> = mapOf(
    "builtin.material_you" to "builtin.chat:material_you",
    "builtin.material_expressive" to "builtin.chat:material_expressive",
    "builtin.minimal" to "builtin.chat:minimal",
    "builtin.squircle" to "builtin.chat:glass",
    "builtin.paper" to "builtin.chat:paper",
    "builtin.engineering" to "builtin.chat:engineering",
    "builtin.ios" to "builtin.chat:ios",
    "builtin.premium-dark" to "builtin.chat:premium-dark",
)

/**
 * 联动迁移：判定存量 [DisplaySetting] 是否处于「独立设置」态（幂等，读路径每次调用）。
 * 规则（零感知迁移，老用户行为不变）：
 * - 当前皮肤无推荐方案 → 绑定无害（解析回落），不标解绑；
 * - presetId 与推荐方案不同 → 用户选过别的 preset，解绑；
 * - presetId 为空但 details 有自定义 → 微调过，解绑（withChatAppearance 编辑时置空 presetId）；
 * - 其余（含 presetId==link 的老联动写入）→ 干净态，保持绑定。
 */
fun DisplaySetting.migrateChatLink(linkMap: Map<String, String> = builtinSkinChatLink): DisplaySetting {
    if (chatAppearanceDetached) return this
    val link = linkMap[appSkinId]
    val detached = when {
        link == null -> false
        chatAppearancePresetId != null && chatAppearancePresetId != link -> true
        chatAppearancePresetId == null && chatAppearanceDetails != ChatAppearanceDetails() -> true
        else -> false
    }
    return if (detached) copy(chatAppearanceDetached = true) else this
}

/** These four existing presets gained a non-floating default. Preserve an old opt-in once. */
internal fun DisplaySetting.migrateFloatingInputPill(): DisplaySetting {
    if (!chatInputFloatingPill || appSkinId !in setOf(
            "builtin.squircle", "builtin.paper", "builtin.ios", "builtin.engineering"
        ) || appSkinOverrides.designLanguage != null || appSkinOverrides.components?.floatingInputPill != null
    ) return this
    val components = appSkinOverrides.components ?: AppSkinComponentOverrides()
    return copy(appSkinOverrides = appSkinOverrides.copy(components = components.copy(floatingInputPill = true)))
}

/**
 * Phone Use 操作目标（design-phoneuse-target-mode.md）：用户显式选择「操作哪块屏」。
 *
 * - [AUTO]：虚拟屏开启时在虚拟屏操作，否则操作实体手机（历史行为，默认值保持存量零感知）
 * - [DEVICE]：始终操作实体手机，忽略运行中的虚拟屏
 * - [VIRTUAL]：只操作虚拟屏；未启动时工具明确报错，禁止静默降级到实体手机
 */
@Serializable
enum class PhoneUseTargetMode {
    @SerialName("auto") AUTO,
    @SerialName("device") DEVICE,
    @SerialName("virtual") VIRTUAL,
}

/**
 * 流式回复的自动滚动模式（#2371 三态）：
 * - [BOTTOM]：跟随贴底（历史默认行为）
 * - [ANCHOR_START]：新回复开始时把回复首条滚到视口顶部后放手（ChatGPT/Gemini 式）
 * - [NONE]：完全不自动滚动
 */
@Serializable
enum class ChatListScrollMode {
    @SerialName("bottom") BOTTOM,
    @SerialName("anchor_start") ANCHOR_START,
    @SerialName("none") NONE,
}

/**
 * `enableAutoScroll`（boolean）→ [ChatListScrollMode] 的读时迁移：旧 false 映射 [NONE]，
 * 迁移过的旧字段冻结为 true 不再由 UI 写回。套用在所有 `decodeFromString<DisplaySetting>`
 * 处（PreferencesStore 读取 / 版本迁移 / 备份导入重写）。
 */
fun DisplaySetting.migrateScrollMode(): DisplaySetting = if (
    chatListScrollMode == ChatListScrollMode.BOTTOM && !enableAutoScroll
) copy(chatListScrollMode = ChatListScrollMode.NONE) else this

const val MIN_UI_SCALE = 0.85f
const val MAX_UI_SCALE = 1.25f

fun coerceUiScale(scale: Float): Float =
    if (scale.isFinite()) scale.coerceIn(MIN_UI_SCALE, MAX_UI_SCALE) else 1.0f

const val DEFAULT_CODE_FONT_SIZE_SP = 12f
const val MIN_CODE_FONT_SIZE_SP = 9f
const val MAX_CODE_FONT_SIZE_SP = 24f

const val DEFAULT_TERMINAL_FONT_SIZE_SP = 12f
const val MIN_TERMINAL_FONT_SIZE_SP = 8f
const val MAX_TERMINAL_FONT_SIZE_SP = 24f

fun coerceCodeFontSizeSp(sizeSp: Float): Float =
    if (sizeSp.isFinite()) sizeSp.coerceIn(MIN_CODE_FONT_SIZE_SP, MAX_CODE_FONT_SIZE_SP) else DEFAULT_CODE_FONT_SIZE_SP

fun coerceTerminalFontSizeSp(sizeSp: Float): Float =
    if (sizeSp.isFinite()) sizeSp.coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP) else DEFAULT_TERMINAL_FONT_SIZE_SP

fun codeLineHeightSp(fontSizeSp: Float): Float =
    coerceCodeFontSizeSp(fontSizeSp) * 4f / 3f

fun resolveTerminalFontSizeSp(overrideSp: Float?, skinFontSizeSp: Float): Float =
    overrideSp?.let(::coerceTerminalFontSizeSp) ?: coerceTerminalFontSizeSp(skinFontSizeSp)

fun resolveTerminalEffectiveFontSizeSp(
    overrideSp: Float?,
    skinFontSizeSp: Float,
    skinTypographyRatio: Float,
): Float = if (overrideSp != null) {
    coerceTerminalFontSizeSp(overrideSp)
} else {
    val ratio = if (skinTypographyRatio.isFinite() && skinTypographyRatio > 0f) skinTypographyRatio else 1f
    coerceTerminalFontSizeSp(skinFontSizeSp) * ratio
}

fun stepTerminalFontSizeSp(currentEffectiveSp: Float, deltaSp: Int): Float {
    val base = if (currentEffectiveSp.isFinite()) {
        currentEffectiveSp.coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP).roundToInt()
    } else {
        DEFAULT_TERMINAL_FONT_SIZE_SP.roundToInt()
    }
    return coerceTerminalFontSizeSp((base + deltaSp).toFloat())
}

@Serializable
enum class ChartBackendPreference {
    @SerialName("default") FOLLOW_DEFAULT,
    @SerialName("native") NATIVE,
    @SerialName("web") WEB;

    /** The build owns the default. A restored explicit choice survives upgrades and rollbacks. */
    fun prefersWeb(webByDefault: Boolean = BuildConfig.WEB_CHARTS_BY_DEFAULT): Boolean = when (this) {
        FOLLOW_DEFAULT -> webByDefault
        NATIVE -> false
        WEB -> true
    }
}

@Serializable
enum class CalloutStyle { SOFT_CARD, LEFT_BAR, COMPACT_INLINE, PLAIN }

@Serializable
enum class CalloutCollapsePolicy { FOLLOW_MARKDOWN, EXPAND_ALL, COLLAPSE_ALL }

@Serializable
enum class MarkdownVisualGuidanceMode { OFF, MODERATE, RICH }

@Serializable
data class VisualGuidanceGroups(
    val callouts: Boolean = true,
    val structured: Boolean = true,
    val dataMetrics: Boolean = true,
    val interactiveEdu: Boolean = true,
    val htmlSvgCards: Boolean = true,
)

@Serializable
data class CalloutAppearanceConfig(
    val cornerRadiusDp: Float? = null,
    val showBorder: Boolean = true,
    val backgroundIntensity: Float = 1f,
    val showHeaderIcon: Boolean = true,
    val collapsePolicy: CalloutCollapsePolicy = CalloutCollapsePolicy.FOLLOW_MARKDOWN,
)

@Serializable
data class DisplaySetting(
    val chatAppearanceDetails: ChatAppearanceDetails = ChatAppearanceDetails(),
    /** 解绑后的独立聊天方案槽；绑定态下被 [builtinSkinChatLink] 的皮肤推荐遮蔽。 */
    val chatAppearancePresetId: String? = null,
    /** false=跟随当前皮肤的推荐聊天方案；true=独立设置（覆写槽生效）。详见 design-skin-chat-binding.md。 */
    val chatAppearanceDetached: Boolean = false,
    val userAvatar: Avatar = Avatar.Dummy,
    val userNickname: String = "",
    val useAppIconStyleLoadingIndicator: Boolean = true,
    val showUserAvatar: Boolean = true,
    val showAssistantBubble: Boolean = false,
    /**
     * 助手气泡按空行拆成多个气泡显示（上游 `cfb7d9613`，#2330）。代码块/公式块内的空行
     * 不拆，列表项的缩进延续归同段；**只影响显示**，消息本身仍是一条。仅气泡模式下生效。
     */
    val splitAssistantBubbleByParagraph: Boolean = false,
    /**
     * 角色扮演模式全局默认开关。开启后：聊天背景图去掉泛白遮罩按原图显示、上下以图片边缘主色补齐，
     * 顶栏与底部输入框改用不透明实色背景；助手可通过 `Assistant.roleplayMode` 三档覆写。
     */
    val roleplayModeEnabled: Boolean = false,
    /**
     * 角色扮演叙事层子开关：开启时把思维链拆成「内心独白多泡」（更深底色 + 更小更淡字号），
     * 与正文按空行拆出的正文气泡仅靠颜色/字号深浅区分。仅在角色扮演舞台生效时起作用。
     */
    val roleplayReasoningBubbles: Boolean = true,
    val bubbleOpacity: Float = 1.0f,
    val showModelIcon: Boolean = true,
    val showModelName: Boolean = true,
    val showDateTimeInMessage: Boolean = false,
    val showTokenUsage: Boolean = true,
    /**
     * 消息末尾 NerdLine 显示「路由 · 模型」生成来源（#1805）。数据来自 UIMessage 的
     * modelNameSnapshot/providerNameSnapshot 双快照（存名不存 id，删模型/重建不悬空）；
     * 旧消息无快照时该条不显示。默认关（与头部 showModelName 信息量不同：这里是
     * 路由归因，供多中转核对与成本/质量定位）。
     */
    val showGenerationSource: Boolean = false,
    val showThinkingContent: Boolean = true,
    val autoCloseThinking: Boolean = true,
    /**
     * 整轮折叠（`docs/design/design-whole-turn-folding.md`）：把一条 assistant 回复的
     * **思考 + 工具调用 + 过程解说**收进一个可展开块，只留最后一次工具调用之后的文本作最终回答。
     *
     * 默认关 = 旧行为（解说文本仍作为正文、思考链按“只显示最后 2 步”折叠）。开启后由它
     * **接管** [autoCloseThinking]（设置页把后者置灰）。
     */
    val wholeTurnFolding: Boolean = false,
    val showMessageJumper: Boolean = true,
    val messageJumperOnLeft: Boolean = false,
    /**
     * 模型卡片连续缩放（见 docs/design/completed/design-model-card-scale.md）：默认 0.81（81%）。
     * 渲染端在卡片子树覆写 LocalDensity 实现 dp+sp 等比缩放，四处卡片独立取值。
     */
    val modelPickerCardScale: Float = DEFAULT_MODEL_CARD_SCALE,
    val modelManageCardScale: Float = DEFAULT_MODEL_CARD_SCALE,
    val modelAddCardScale: Float = DEFAULT_MODEL_CARD_SCALE,
    /** 提供商列表卡片缩放（0.75–1.5），作用于 ProviderItem 整卡，默认 0.81（81%）。 */
    val providerCardScale: Float = DEFAULT_MODEL_CARD_SCALE,
    /** 全局界面缩放（0.85–1.25），在根部覆写 LocalDensity 实现整应用 dp 密度等比缩放。 */
    val uiScale: Float = 1.0f,
    val fontSizeRatio: Float = 1.0f,
    /** Independent code block / source editor font size in sp (defaults to 12 sp). */
    val codeFontSizeSp: Float = DEFAULT_CODE_FONT_SIZE_SP,
    /** Independent terminal font size override in sp; null follows the active skin's default. */
    val terminalFontSizeSp: Float? = null,
    val enableMessageGenerationHapticEffect: Boolean = false,
    /**
     * 相册选图跳过裁剪。**局限**：只对「多张选图」和「拍照」生效——聊天输入的单张选图
     * 一律先进裁剪页（先裁剪后绘制，画板入口在裁剪页顶栏），不受本项控制，见
     * ChatFilesPickerSheet 的 imagePickerLauncher。
     */
    val skipCropImage: Boolean = true,
    val enableNotificationOnMessageGeneration: Boolean = false,
    val enableLiveUpdateNotification: Boolean = false,
    val enableFloatingChatWindow: Boolean = false,
    /**
     * Phone Use 用户附加黑名单（包名）。内置支付/银行表不可移除，这里只追加；
     * 由 `PhoneUseTool` 与内置表合并后用于读屏、打开应用与可见窗口检查。
     */
    val phoneUseBlockedPackages: Set<String> = emptySet(),
    /** Phone Use 操作目标；每轮生成开始时解析并冻结（见 [PhoneUseTargetMode]）。 */
    val phoneUseTargetMode: PhoneUseTargetMode = PhoneUseTargetMode.AUTO,
    /** 允许 Phone Use 调用白名单内的公开 Intent（#2410，默认关闭）。 */
    val phoneUseIntentEnabled: Boolean = false,
    val codeBlockAutoWrap: Boolean = false,
    val codeBlockAutoCollapse: Boolean = false,
    /** Default for closed HTML/SVG blocks; per-block choices and the automatic WebView cap still apply. */
    val codeBlockAutoPreview: Boolean = true,
    /** Master switch for chat HTML/SVG card rendering and interactive card sandboxes. */
    val enableHtmlCards: Boolean = true,
    val chartBackend: ChartBackendPreference = ChartBackendPreference.FOLLOW_DEFAULT,
    /** Allow cards to fetch public-DNS HTTPS static resources (image/font/css only, never scripts). */
    val allowHtmlCardExternalResources: Boolean = false,
    /** Maximum concurrently active card WebViews in the chat list pool (clamped 1..4). */
    val maxActiveHtmlCards: Int = DEFAULT_MAX_ACTIVE_HTML_CARDS,
    /**
     * 模型可视化引导（#2475，包 3）：为真时向 system 追加 `VISUAL_CARD_HINT`，
     * 引导模型以 HTML/SVG 卡片输出图表与交互控件，并抑制传统 TikZ 引导。
     *
     * **默认关闭**：老用户的请求前缀逐字节不变（保护 prompt 缓存），也让
     * `PromptAssemblyTest` 的既有断言零改动。
     */
    val enableVisualCardGuidance: Boolean = false,
    val visualGuidanceGroups: VisualGuidanceGroups = VisualGuidanceGroups(),
    val calloutStyle: CalloutStyle = CalloutStyle.SOFT_CARD,
    val calloutConfig: CalloutAppearanceConfig = CalloutAppearanceConfig(),
    val markdownVisualGuidanceMode: MarkdownVisualGuidanceMode = MarkdownVisualGuidanceMode.OFF,
    /**
     * 卡片双向交互桥（包 4 §7.2）：向卡片注入 `window.RikkaCard`，允许读取/写入卡片状态、
     * 弹 toast、展开、填入输入框与「请求发送」。副作用方法强制要求真实点击授权 + 发送确认框。
     *
     * **默认关闭**：交互桥会扩大沙箱暴露面，只应由明确需要交互卡片的用户开启。
     */
    val enableHtmlCardInteraction: Boolean = false,
    /**
     * 酒馆（Tavern）社区兼容子集（包 4 §7.3）：额外注入受控 `window.TavernHelper`。
     * 依赖 [enableHtmlCardInteraction]；**不提供** `generate` / `setChatMessages` / jQuery。
     */
    val enableHtmlCardCommunityCompat: Boolean = false,
    val showLineNumbers: Boolean = false,
    val ttsOnlyReadQuoted: Boolean = false,
    val ttsOnlyReadOutsideBrackets: Boolean = false,
    val autoPlayTTSAfterGeneration: Boolean = false,
    val pasteLongTextAsFile: Boolean = false,
    val pasteLongTextThreshold: Int = 1000,
    val sendOnEnter: Boolean = false,
    val enableAutoScroll: Boolean = true,
    /**
     * 流式回复滚动模式（#2371 三态，取代 `enableAutoScroll` 的 boolean 开关）。
     * 旧字段保留作迁移源：见 [migrateScrollMode]——旧 `enableAutoScroll=false` 读时
     * 迁移为 [ChatListScrollMode.NONE]，此后旧字段冻结不再写回用户改动。
     */
    val chatListScrollMode: ChatListScrollMode = ChatListScrollMode.BOTTOM,
    /** Pace streamed text, fade in new blocks and animate content height while generating. */
    val enableGenerationSizeAnimation: Boolean = true,
    /** Standard-layout long messages can put parser-safe units in the chat list, including streaming. */
    val enableLongMessageLazyRendering: Boolean = true,
    val enableLatexRendering: Boolean = true,
    /**
     * 传统 TikZ 离线渲染开关（T0 遗留）。
     *
     * **T1（包 5）起弃用**：原生 TeX 引擎与相关资产已物理移除，历史 TikZ 只保留
     * `TikzSvgCache` 只读回放与源码卡片兜底。此字段只为旧 JSON / 旧备份的反序列化兼容
     * 而保留，不再影响渲染或提示词装配，也不在设置页暴露。
     */
    @Deprecated("Native TikZ engine removed in T1; kept only for legacy settings/backup compatibility")
    val enableDiagramRendering: Boolean = true,
    val enableBlurEffect: Boolean = false,
    val inputEffectType: BackgroundEffectType = BackgroundEffectType.BLUR,
    val enableGlassTheme: Boolean = false,
    val listGlassEffectType: BackgroundEffectType = BackgroundEffectType.BLUR,
    val enableTopBarBlur: Boolean = false,
    val topBarEffectType: BackgroundEffectType = BackgroundEffectType.BLUR,
    /**
     * 聊天域之外的页面 chrome 玻璃（方向 C，design-ui-overhaul-research.md §5.C）：
     * 设置页等页面的 TopAppBar 穿底模糊/玻璃。与聊天域三个开关同级、互相独立；
     * AMOLED 纯黑主题下无意义，消费点会自动跳过（退回不透明顶栏）。
     */
    val enablePageGlassTheme: Boolean = false,
    val pageGlassEffectType: BackgroundEffectType = BackgroundEffectType.BLUR,
    /**
     * 输入栏浮动 pill 形态（方向 B，design-ui-overhaul-research.md §5.B）：胶囊容器 +
     * 键盘上方浮动间距。默认关=经典贴底形态（IME 时底角变直角），回退路径即关开关。
     */
    val chatInputFloatingPill: Boolean = false,
    /**
     * 低频图标组（模型/搜索/思考强度）淡入淡出（仅 pill 形态生效）：开 = 仅输入中淡入，
     * 非输入态淡出隐藏（占位不变，透明度 0 时屏蔽点击与语义）；关 = 恒显。
     */
    val chatInputIconFade: Boolean = true,
    /**
     * 会话配置盒模式（design-chat-config-consolidation.md）：
     * - 开（默认）：输入栏显示配置盒入口，配置类条目集中进盒（搜索/思考/记忆/工作区/MCP/扩展/压缩/预览/定时），
     *   「+」面板只留「产生附件」的按钮；
     * - 关：**盒与盒入口都不呈现**，各入口回到输入栏与「+」面板的经典形态
     *   （8 个本地工具开关届时只在助手设置页可改）。
     * 关态形状以薄盒上线前（ba5cd61a0a^）为准，不是「保留 3 件薄盒」——中间态不提供。
     */
    val chatInputConfigBox: Boolean = true,
    /**
     * 盒模式的一次性提示是否已弹过（design-chat-config-consolidation.md §十一）。
     *
     * 默认开对老用户是形状变化：升级后第一次进会话会弹一条 toast，说明配置去了哪、怎么关。
     * 只弹一次就落盘——否则每条会话进来都弹一遍，比不弹更烦。
     */
    val chatInputConfigBoxHintShown: Boolean = false,
    /** 顶栏 chrome 样式：整条穿底模糊（现状）或浮动胶囊（上游 b40d7a273，两套共存）。 */
    val topBarStyle: TopBarChromeStyle = TopBarChromeStyle.FULL_BAR,
    val liquidGlassReadabilityMode: LiquidGlassReadabilityMode = LiquidGlassReadabilityMode.AUTO,
    val chatFontFamily: ChatFontFamily = ChatFontFamily.DEFAULT,
    val chatCustomFontPath: String = "",
    val chatCustomFontName: String = "",
    val chatCjkFontPath: String = "",
    val chatLatinFontPath: String = "",
    val enableVolumeKeyScroll: Boolean = false,
    val volumeKeyScrollRatio: Float = 1.0f,
    /**
     * 应用内显示名：留空 = 用默认 R.string.app_name；非空时用于应用内展示与
     * 最近任务窗口标题（RouteActivity 的 TaskDescription）。桌面名称不归它管。
     */
    val customAppName: String = "",
    /**
     * 桌面「名称 + 图标」预置的 activity-alias id（见 [app.androidrik.rikkahub.utils.LauncherAlias]）。
     * 空串 = 默认别名；切换由 PackageManager.setComponentEnabledSetting 完成，这里只存选择结果。
     */
    val launcherAliasId: String = "",
    /**
     * 角色覆写（全局层，对照 BiliPai ThemeRoleOverrides；见 `data/model/ThemeRoleOverrides.kt`（渲染应用在 ui/theme））。
     * enabled=false（默认）零行为变化；开启后叠加在任意色源之上。存这里而非 Settings 顶层：
     * 复用 display_setting 单 JSON key 不加键，且天然可进主题外观快照（design-custom-theme.md §4.2）。
     */
    val themeRoleOverrides: ThemeRoleOverrides = ThemeRoleOverrides(),
    /** 聊天页头像装饰框（用户+助手双侧，见 design-light-personalization.md）。 */
    val avatarFrameStyle: AvatarFrameStyle = AvatarFrameStyle.NONE,
    /** 聊天输入栏背景图（file:// 或 http url；空=无）。生效时输入栏底色转透明并与模糊效果互斥。 */
    val chatInputBackgroundImage: String = "",
    val chatInputBackgroundOpacity: Float = 0.35f,
    /** 思维链容器视觉样式（见 design-light-personalization.md）。 */
    val chainOfThoughtStyle: ChainOfThoughtStyle = ChainOfThoughtStyle.CARD,
    /** 头像框 CUSTOM_IMAGE 档的素材路径（managed avatar-frames/）。 */
    val avatarFrameImagePath: String = "",
    /** 头像框 CUSTOM_PARAMS 档的环参数（JSON 可导入导出）。 */
    val avatarFrameParams: AvatarFrameParams? = null,
    /** 思维链 CUSTOM 档的样式（JSON 可导入导出）。 */
    val chainOfThoughtCustomStyle: ChainOfThoughtCustomStyle? = null,
    val appSkinId: String? = null,
    val appSkinOverrides: app.androidrik.rikkahub.data.model.AppSkinOverrides = app.androidrik.rikkahub.data.model.AppSkinOverrides(),
    val chatInputInteractionMode: ChatInputInteractionMode = ChatInputInteractionMode.STANDARD,
    val hubRingDoubleTapEnabled: Boolean = true,
    val hubRingFirstRunHintShown: Boolean = false,
)

@Serializable
data class WebDavConfig(
    val url: String = "",
    val username: String = "",
    val password: String = "",
    // 默认远端目录与应用名一致（fork 更名 Neomix 后不再沿用上游的 rikkahub_plus_backups）
    val path: String = "neomix_backups",
) {
}

@Serializable
data class BackupReminderConfig(
    val enabled: Boolean = false,
    val intervalDays: Int = 7,
    val lastBackupTime: Long = 0L,
)

@Serializable
data class LocalSnapshotConfig(
    val enabled: Boolean = false,
    val treeUri: String? = null,
    val intervalDays: Int = 1,
    val keepRecent: Int = 3,
    val capacityBytes: Long = 0,
    val encryptedPassword: String? = null,
)

/** 全局代理类型（两层代理设计 §一）。 */
@Serializable
enum class ProxyType { NONE, HTTP, SOCKS5 }

/**
 * 全局代理设置（两层代理设计的「全局兜底层」）。
 *
 * 覆盖面（已盘点，见 docs/design/design-proxy-two-layer.md §四）：
 * - AI chat：provider 未自配（`ProviderProxy.Inherit`）时走这里；
 * - **只有走 DI 共享 client 的链路才受益**——搜索（`SearchService.init` 注入共享 client）、
 *   ASR（`koinInject<OkHttpClient>`）在列；TTS / MCP 各自 `OkHttpClient.Builder()` 自建、
 *   S3/WebDAV 走独立 Ktor client，**均不受全局层影响**。
 */
@Serializable
data class GlobalProxySetting(
    val type: ProxyType = ProxyType.NONE,
    val host: String = "",
    val port: Int = 0,
    val username: String = "",
    val password: String = "",
) {
    /** 是否可用（已选择类型且地址端口填写有效）。 */
    val isConfigured: Boolean
        get() = type != ProxyType.NONE && host.isNotBlank() && port in 1..65535
}

/**
 * 角色扮演沉浸舞台的 UI 专用显示投影（仅内存使用，绝不写回全局 SettingsStore）：
 * - 舞台层：关闭毛玻璃与顶栏模糊，使输入框和顶栏胶囊回落到不透明实色背景；
 * - 叙事层：关闭整轮折叠与段落拆泡开关限制，强制助手气泡可见且实色（无遮罩立绘上保持可读），
 *   用户气泡同步实色不透明。withChatAppearance 在内存副本上解绑预设遮蔽，保证 toChatAppearance 生效。
 */
fun DisplaySetting.withRoleplayStage(
    enabled: Boolean,
    resolvedAppearance: ChatAppearance? = null,
): DisplaySetting {
    if (!enabled) return this
    val appearance = resolvedAppearance ?: toChatAppearance()
    fun ChatBubble.solid() = copy(visible = true, opacity = 1f, material = BubbleMaterial.SOLID, stack = null)
    return copy(
        enableGlassTheme = false,
        enableBlurEffect = false,
        enableTopBarBlur = false,
        wholeTurnFolding = false,
        splitAssistantBubbleByParagraph = true,
    ).withChatAppearance(
        appearance.copy(
            userBubble = appearance.userBubble.solid(),
            assistantBubble = appearance.assistantBubble.solid(),
        )
    )
}
