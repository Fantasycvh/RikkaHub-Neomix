package app.androidrik.rikkahub.ui.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import app.androidrik.plugin.api.RikkaPlugin
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.ChatFontFamily
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.TopBarChromeStyle
import app.androidrik.rikkahub.data.datastore.builtinSkinChatLink
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSkinPreset(
    val id: String,
    val name: String,
    val skin: AppSkin,
    @StringRes val nameRes: Int? = null,
) {
    @Composable
    fun localizedName(): String = nameRes?.let { stringResource(it) } ?: name
}

interface PluginAppSkinProvider : RikkaPlugin {
    val appSkins: List<AppSkinPreset> get() = emptyList()
}

/** Owner-scoped contributions are automatically released by the existing plugin lifecycle bridge. */
class AppSkinRegistry {
    private val contributions = linkedMapOf<String, List<AppSkinPreset>>()
    private var installed = emptyList<AppSkinPreset>()
    @Synchronized internal fun replaceInstalled(skins: List<AppSkinPreset>) { installed = skins; publish() }
    private val state = MutableStateFlow(builtInAppSkins)
    val skins = state.asStateFlow()

    @Synchronized fun register(owner: String, skins: List<AppSkinPreset>): AutoCloseable {
        require(owner.isNotBlank() && owner !in setOf("builtin", "package") && ':' !in owner)
        require(skins.all { it.id.isNotBlank() && ':' !in it.id && it.name.isNotBlank() })
        require(skins.map { it.id }.distinct().size == skins.size)
        val owned = skins.map { it.copy(id = "$owner:${it.id}", skin = it.skin.normalized()) }
        contributions[owner] = owned
        publish()
        return AutoCloseable { synchronized(this) {
            if (contributions[owner] === owned) { contributions.remove(owner); publish() }
        } }
    }

    private fun publish() { state.value = builtInAppSkins + installed + contributions.values.flatten() }
    companion object { val shared = AppSkinRegistry() }
}

data class ResolvedAppSkin(
    val skin: AppSkin = AppSkin(),
    val chat: ChatAppearance = ChatAppearance(),
    val componentStyle: UiComponentStyle = skin.resolveComponentStyle(),
)

/** One pure entry for global tokens and the legacy chat domain. Missing plugins retain user overrides. */
fun resolveAppSkin(
    display: DisplaySetting,
    skins: List<AppSkinPreset> = AppSkinRegistry.shared.skins.value,
    chatPresets: List<ChatAppearancePreset> = ChatAppearanceRegistry.shared.presets.value,
): ResolvedAppSkin {
    val base = skins.firstOrNull { it.id == display.appSkinId }?.skin ?: AppSkin()
    // 绑定态下皮肤推荐方案遮蔽 presetId（换肤即时跟随）；解绑态/无推荐回落 presetId ?: details。
    val linkedPresetId = if (display.chatAppearanceDetached) null else builtinSkinChatLink[display.appSkinId]
    val chat = chatPresets.firstOrNull { it.id == (linkedPresetId ?: display.chatAppearancePresetId) }?.appearance
        ?: display.toChatAppearance()
    val resolvedSkin = display.appSkinOverrides.applyTo(base)
    return ResolvedAppSkin(resolvedSkin, chat.normalized(), resolvedSkin.resolveComponentStyle())
}

/** 绑定/解绑状态下实际生效的聊天方案 id（= resolveAppSkin 的 chat 选择口），供设置页 UI 展示。 */
fun effectiveChatPresetId(display: DisplaySetting): String? =
    (if (display.chatAppearanceDetached) null else builtinSkinChatLink[display.appSkinId])
        ?: display.chatAppearancePresetId

val LocalAppSkin = compositionLocalOf { ResolvedAppSkin() }
val LocalComponentStyle = staticCompositionLocalOf { UiComponentStyle() }

@Composable
fun rememberAppSkin(display: DisplaySetting): ResolvedAppSkin {
    val skins by AppSkinRegistry.shared.skins.collectAsState()
    val chats by ChatAppearanceRegistry.shared.presets.collectAsState()
    val trial by SkinTrialController.shared.trial.collectAsState()
    // 试穿预览整份重解析：绑定态下聊天域方案随 target 皮肤联动预览（SkinSelection 只含皮肤字段，
    // 不触碰聊天域持久化字段，确认/撤销的 CAS 语义不受影响）
    return remember(display, skins, chats, trial) {
        trial?.let { resolveAppSkin(it.target.applyTo(display), skins, chats) }
            ?: resolveAppSkin(display, skins, chats)
    }
}

val builtInAppSkins = listOf(
    AppSkinPreset("builtin.default", "Default", AppSkin(), R.string.app_skin_builtin_default),
    AppSkinPreset("builtin.compact", "Compact", AppSkin(
        shapes = AppSkinShapes(cardGroupOuterDp = 12f, cardGroupInnerDp = 2f, buttonDp = 12f, inputDp = 8f),
        spacing = AppSkinSpacing(sectionDp = 10f, formHorizontalDp = 12f, formVerticalDp = 8f, formGapDp = 8f),
        motion = AppSkinMotion.STANDARD), R.string.app_skin_builtin_compact),
    AppSkinPreset("builtin.reading", "Spacious Reading", AppSkin(
        typography = AppSkinTypography(sizeRatio = 1.1f),
        shapes = AppSkinShapes(cardGroupOuterDp = 28f, cardGroupInnerDp = 8f, buttonDp = 24f, inputDp = 16f),
        spacing = AppSkinSpacing(pageDp = 12f, sectionDp = 20f, groupItemDp = 4f, formVerticalDp = 16f, formGapDp = 16f)), R.string.app_skin_builtin_reading),
    // 第三轮档位：气质档 = 完整 token 组合（palette + typography + shapes + spacing + motion）
    AppSkinPreset("builtin.squircle", "Modern Flagship", AppSkin(
        designLanguage = UiDesignLanguage.HYPER_OS,
        typography = AppSkinTypography(expressive = true),
        shapes = AppSkinShapes(extraSmallDp = 8f, smallDp = 12f, mediumDp = 18f, largeDp = 24f, extraLargeDp = 32f,
            cardGroupOuterDp = 28f, cardGroupInnerDp = 6f, buttonDp = 28f, inputDp = 18f, continuous = true),
        spacing = AppSkinSpacing(pageDp = 12f, sectionDp = 18f),
        motion = AppSkinMotion.EXPRESSIVE), R.string.app_skin_builtin_squircle),
    AppSkinPreset("builtin.paper", "Paper", AppSkin(
        designLanguage = UiDesignLanguage.MATERIAL_YOU,
        typography = AppSkinTypography(family = ChatFontFamily.SERIF, sizeRatio = 1.05f),
        shapes = AppSkinShapes(extraSmallDp = 4f, smallDp = 6f, mediumDp = 10f, largeDp = 14f, extraLargeDp = 20f,
            cardGroupOuterDp = 18f, cardGroupInnerDp = 4f, buttonDp = 12f, inputDp = 10f),
        spacing = AppSkinSpacing(pageDp = 12f, sectionDp = 20f, groupItemDp = 4f, formVerticalDp = 14f, formGapDp = 16f),
        motion = AppSkinMotion.STANDARD,
        palette = CustomTheme(id = "builtin.paper.palette", name = "Paper",
            primaryColorArgb = 0xFFA0522D, paletteStyle = ThemePaletteStyle.NEUTRAL)), R.string.app_skin_builtin_paper),
    // 第二批档位：分组容器形态 + 排版细项（工程感 = 冷灰线框；iOS 风 = inset 分组底卡）
    AppSkinPreset("builtin.engineering", "Engineering", AppSkin(
        designLanguage = UiDesignLanguage.ENGINEERING,
        typography = AppSkinTypography(sizeRatio = 0.98f, letterSpacingSp = 0.05f, tabularNumerals = true, monoLabels = true),
        shapes = AppSkinShapes(extraSmallDp = 2f, smallDp = 4f, mediumDp = 6f, largeDp = 8f, extraLargeDp = 12f,
            cardGroupOuterDp = 10f, cardGroupInnerDp = 0f, buttonDp = 6f, inputDp = 6f),
        spacing = AppSkinSpacing(pageDp = 10f, sectionDp = 14f, groupItemDp = 0f,
            formHorizontalDp = 14f, formVerticalDp = 10f, formGapDp = 10f),
        motion = AppSkinMotion.STANDARD,
        topBar = AppSkinTopBar(panel = AppSkinPanel(radiusDp = 0f, borderWidthDp = 1f)),
        drawer = AppSkinDrawer(panel = AppSkinPanel(radiusDp = 0f, borderWidthDp = 1f), item = AppSkinPanel(radiusDp = 6f)),
        groups = AppSkinGroups(style = AppSkinGroupStyle.OUTLINED, divider = AppSkinDividerStyle.FULL,
            dividerWidthDp = 1f, borderWidthDp = 1f),
        palette = CustomTheme(id = "builtin.engineering.palette", name = "Engineering",
            primaryColorArgb = 0xFF55606B, paletteStyle = ThemePaletteStyle.NEUTRAL)), R.string.app_skin_builtin_engineering),
    AppSkinPreset("builtin.ios", "iOS Style", AppSkin(
        designLanguage = UiDesignLanguage.IOS,
        typography = AppSkinTypography(letterSpacingSp = -0.05f),
        shapes = AppSkinShapes(extraSmallDp = 8f, smallDp = 10f, mediumDp = 12f, largeDp = 16f, extraLargeDp = 22f,
            cardGroupOuterDp = 16f, cardGroupInnerDp = 16f, buttonDp = null, inputDp = 12f, continuous = true),
        spacing = AppSkinSpacing(pageDp = 16f, sectionDp = 24f, groupItemDp = 0f,
            formHorizontalDp = 16f, formVerticalDp = 12f, formGapDp = 12f),
        motion = AppSkinMotion.STANDARD,
        topBar = AppSkinTopBar(panel = AppSkinPanel(radiusDp = 0f)),
        drawer = AppSkinDrawer(panel = AppSkinPanel(radiusDp = 0f), item = AppSkinPanel(radiusDp = 10f)),
        groups = AppSkinGroups(style = AppSkinGroupStyle.INSET, divider = AppSkinDividerStyle.INSET,
            dividerInsetDp = 56f, dividerWidthDp = 0.5f),
        palette = CustomTheme(id = "builtin.ios.palette", name = "iOS Style",
            primaryColorArgb = 0xFF0A84FF, paletteStyle = ThemePaletteStyle.FIDELITY)), R.string.app_skin_builtin_ios),
    AppSkinPreset("builtin.premium-dark", "Sky Blue", AppSkin(
        shapes = AppSkinShapes(
            extraSmallDp = 8f, smallDp = 12f, mediumDp = 16f, largeDp = 20f, extraLargeDp = 28f,
            cardGroupOuterDp = 22f, cardGroupInnerDp = 4f,
            buttonDp = 16f, inputDp = 16f, continuous = true, iconTile = AppSkinIconTile(),
        ),
        spacing = AppSkinSpacing(
            pageDp = 12f, sectionDp = 20f, groupItemDp = 10f,
            formHorizontalDp = 16f, formVerticalDp = 14f, formGapDp = 10f,
        ),
        motion = AppSkinMotion.STANDARD,
        topBar = AppSkinTopBar(
            mode = TopBarChromeStyle.CAPSULES,
            panel = AppSkinPanel(radiusDp = 24f, borderWidthDp = 0.5f,
                paddingHorizontalDp = 12f, paddingVerticalDp = 8f),
        ),
        drawer = AppSkinDrawer(item = AppSkinPanel(radiusDp = 12f)),
        cards = AppSkinCards(
            reasoning = AppSkinPanel(radiusDp = 16f, borderWidthDp = 0.5f),
            tool = AppSkinPanel(radiusDp = 16f, borderWidthDp = 0.5f),
        ),
        hero = AppSkinHero(
            visible = true,
            lightGradient = AppearanceGradient(listOf("#D6ECFF", "#C4E3F7", "#D9F0F5")),
            darkGradient = AppearanceGradient(listOf("#16344F", "#245979", "#356985")),
        ),
        palette = CustomTheme(
            id = "builtin.premium-dark.palette", name = "Sky Blue",
            primaryColorArgb = 0xFF22678E, secondaryColorArgb = 0xFF4B7086, tertiaryColorArgb = 0xFF4E899F,
            paletteStyle = ThemePaletteStyle.TONAL_SPOT, contrastLevel = 0.0,
        ),
    ), R.string.app_skin_builtin_premium_dark),
    // 多设计语言首批三套：Material You 经典 / MD3 Expressive / 极简（停用皮肤配色时继承全局主题）
    AppSkinPreset("builtin.material_you", "Material You Classic", AppSkin(
        designLanguage = UiDesignLanguage.MATERIAL_YOU,
        typography = AppSkinTypography(expressive = false),
        shapes = AppSkinShapes(
            extraSmallDp = 4f, smallDp = 8f, mediumDp = 12f, largeDp = 16f, extraLargeDp = 28f,
            cardGroupOuterDp = 16f, cardGroupInnerDp = 4f, buttonDp = null, inputDp = 12f, continuous = false,
        ),
        spacing = AppSkinSpacing(
            pageDp = 8f, sectionDp = 16f, groupItemDp = 2f,
            formHorizontalDp = 16f, formVerticalDp = 12f, formGapDp = 12f,
        ),
        motion = AppSkinMotion.STANDARD,
        topBar = AppSkinTopBar(mode = TopBarChromeStyle.FULL_BAR),
        groups = AppSkinGroups(style = AppSkinGroupStyle.FLAT),
        palette = CustomTheme(
            id = "builtin.material_you.palette", name = "Jade", primaryColorArgb = 0xFF086B62,
            paletteStyle = ThemePaletteStyle.FIDELITY,
        ),
    ), R.string.app_skin_builtin_material_you),
    AppSkinPreset("builtin.material_expressive", "MD3 Expressive", AppSkin(
        designLanguage = UiDesignLanguage.MATERIAL_EXPRESSIVE,
        typography = AppSkinTypography(expressive = true, weightDelta = 50),
        shapes = AppSkinShapes(
            extraSmallDp = 8f, smallDp = 12f, mediumDp = 16f, largeDp = 24f, extraLargeDp = 32f,
            cardGroupOuterDp = 28f, cardGroupInnerDp = 6f, buttonDp = null, inputDp = 16f, continuous = false,
        ),
        spacing = AppSkinSpacing(
            pageDp = 10f, sectionDp = 20f, groupItemDp = 3f,
            formHorizontalDp = 16f, formVerticalDp = 14f, formGapDp = 12f,
        ),
        motion = AppSkinMotion.EXPRESSIVE,
        topBar = AppSkinTopBar(
            mode = TopBarChromeStyle.CAPSULES,
            panel = AppSkinPanel(radiusDp = 24f, paddingHorizontalDp = 12f, paddingVerticalDp = 8f),
        ),
        groups = AppSkinGroups(style = AppSkinGroupStyle.FLAT),
        palette = CustomTheme(
            id = "builtin.material_expressive.palette", name = "Iris", primaryColorArgb = 0xFF6742D9,
            secondaryColorArgb = 0xFFAC5812, tertiaryColorArgb = 0xFF13745B,
            paletteStyle = ThemePaletteStyle.VIBRANT,
        ),
    ), R.string.app_skin_builtin_material_expressive),
    AppSkinPreset("builtin.minimal", "Minimal", AppSkin(
        designLanguage = UiDesignLanguage.MINIMAL,
        typography = AppSkinTypography(expressive = false, weightDelta = -50, letterSpacingSp = 0.05f),
        shapes = AppSkinShapes(
            extraSmallDp = 4f, smallDp = 6f, mediumDp = 8f, largeDp = 12f, extraLargeDp = 16f,
            cardGroupOuterDp = 12f, cardGroupInnerDp = 0f, buttonDp = 8f, inputDp = 8f, continuous = false,
        ),
        spacing = AppSkinSpacing(
            pageDp = 14f, sectionDp = 24f, groupItemDp = 0f,
            formHorizontalDp = 16f, formVerticalDp = 14f, formGapDp = 14f,
        ),
        motion = AppSkinMotion.TOKENS,
        motionTokens = AppSkinMotionTokens(
            pressMs = 60, quickMs = 100, standardMs = 150, collapseMs = 160,
            emphasizedMs = 180, sheetInMs = 200, sheetOutMs = 150, slowMs = 240,
            layoutSpringMs = 180, layoutBounce = 0f, flingSpringMs = 220, flingBounce = 0f,
        ),
        topBar = AppSkinTopBar(
            mode = TopBarChromeStyle.FULL_BAR,
            panel = AppSkinPanel(radiusDp = 0f),
        ),
        groups = AppSkinGroups(
            style = AppSkinGroupStyle.OUTLINED,
            divider = AppSkinDividerStyle.FULL,
            dividerWidthDp = 0.5f,
            borderWidthDp = 1f,
        ),
        palette = CustomTheme(
            id = "builtin.minimal.palette", name = "Graphite", primaryColorArgb = 0xFF232323,
            paletteStyle = ThemePaletteStyle.MONOCHROME,
        ),
    ), R.string.app_skin_builtin_minimal),
)
