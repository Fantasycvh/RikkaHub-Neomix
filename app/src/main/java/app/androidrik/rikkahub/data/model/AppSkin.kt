package app.androidrik.rikkahub.data.model

import app.androidrik.rikkahub.data.datastore.ChatFontFamily
import kotlinx.serialization.Serializable

/** Application-wide tokens. ChatAppearance remains a separate domain in ResolvedAppSkin. */
@Serializable
data class AppSkin(
    val typography: AppSkinTypography = AppSkinTypography(),
    val shapes: AppSkinShapes = AppSkinShapes(),
    val spacing: AppSkinSpacing = AppSkinSpacing(),
    val motion: AppSkinMotion = AppSkinMotion.EXPRESSIVE,
    /** 仅 motion == TOKENS 时生效；null 回落 EXPRESSIVE。老皮肤 JSON 无此字段，零迁移。 */
    val motionTokens: AppSkinMotionTokens? = null,
    /** null retains the existing dynamic/preset/custom palette selection. */
    val palette: CustomTheme? = null,
    val topBar: AppSkinTopBar = AppSkinTopBar(),
    val drawer: AppSkinDrawer = AppSkinDrawer(),
    val cards: AppSkinCards = AppSkinCards(),
    val embedded: AppSkinEmbedded = AppSkinEmbedded(),
    val resources: AppSkinResources = AppSkinResources(),
    /** 分组容器形态（CardGroup）；默认 FLAT = 第一批逐行卡片现状。 */
    val groups: AppSkinGroups = AppSkinGroups(),
    val hero: AppSkinHero = AppSkinHero(),
    val designLanguage: UiDesignLanguage = UiDesignLanguage.LEGACY,
    val components: AppSkinComponentOverrides = AppSkinComponentOverrides(),
) {
    fun normalized() = copy(typography = typography.normalized(), shapes = shapes.normalized(), spacing = spacing.normalized(),
        motionTokens = motionTokens?.normalized(),
        topBar = topBar.normalized(), drawer = drawer.normalized(), cards = cards.normalized(), embedded = embedded.normalized(), resources = resources.normalized(),
        groups = groups.normalized(), hero = hero.normalized(), components = components.normalized())
}

@Serializable
data class AppSkinTypography(
    val family: ChatFontFamily = ChatFontFamily.DEFAULT,
    val customFontPath: String = "",
    val customFontName: String = "",
    val sizeRatio: Float = 1f,
    /** Expressive typography: emphasized styles switch to Google Sans Flex (Latin/digits only; CJK falls back to system font). */
    val expressive: Boolean = false,
    /** 全局字重微调（-200..200，落在 100..900）；默认 0 保持现状。 */
    val weightDelta: Int = 0,
    /** 全局字距微调（sp，-0.5..1.0）；默认 0。 */
    val letterSpacingSp: Float = 0f,
    /** 等宽数字（fontFeatureSettings = "tnum"）。 */
    val tabularNumerals: Boolean = false,
    /** label* 系列改等宽族（CJK 自动回落系统字体）。 */
    val monoLabels: Boolean = false,
) {
    fun normalized() = copy(sizeRatio = sizeRatio.bound(0.75f, 1.5f, 1f),
        customFontPath = customFontPath.takeIf { it.length <= 1024 }.orEmpty(),
        customFontName = customFontName.take(256),
        weightDelta = weightDelta.coerceIn(-200, 200),
        letterSpacingSp = letterSpacingSp.bound(-0.5f, 1f, 0f))
}

@Serializable
data class AppSkinShapes(
    val extraSmallDp: Float = 4f,
    val smallDp: Float = 8f,
    val mediumDp: Float = 12f,
    val largeDp: Float = 16f,
    val extraLargeDp: Float = 28f,
    val cardGroupOuterDp: Float = 20f,
    val cardGroupInnerDp: Float = 4f,
    /** null keeps Material's full capsule button. Explicit caller shapes still take precedence. */
    val buttonDp: Float? = null,
    val inputDp: Float = 4f,
    /** 连续曲率（squircle）：true 时 Shapes 用 SmoothCornerShape 代替圆弧圆角。列表项暂不消费。 */
    val continuous: Boolean = false,
    /** null preserves the original leading icon style. */
    val iconTile: AppSkinIconTile? = null,
) {
    /** Preserve host radii between the five Material reference sizes while following skin tokens. */
    fun scaledCornerRadius(defaultDp: Float): Float {
        if (!defaultDp.isFinite() || defaultDp <= 0f) return 0f
        fun between(start: Float, end: Float, fraction: Float) = start + (end - start) * fraction
        val xs = extraSmallDp.bound(0f, 48f, 4f)
        val sm = smallDp.bound(0f, 48f, 8f)
        val md = mediumDp.bound(0f, 48f, 12f)
        val lg = largeDp.bound(0f, 48f, 16f)
        val xl = extraLargeDp.bound(0f, 64f, 28f)
        return when {
            defaultDp <= 4f -> xs * defaultDp / 4f
            defaultDp <= 8f -> between(xs, sm, (defaultDp - 4f) / 4f)
            defaultDp <= 12f -> between(sm, md, (defaultDp - 8f) / 4f)
            defaultDp <= 16f -> between(md, lg, (defaultDp - 12f) / 4f)
            defaultDp <= 28f -> between(lg, xl, (defaultDp - 16f) / 12f)
            else -> (xl * defaultDp / 28f).coerceIn(0f, 64f)
        }
    }

    fun normalized() = copy(extraSmallDp = extraSmallDp.bound(0f, 48f, 4f), smallDp = smallDp.bound(0f, 48f, 8f),
        mediumDp = mediumDp.bound(0f, 48f, 12f), largeDp = largeDp.bound(0f, 48f, 16f),
        extraLargeDp = extraLargeDp.bound(0f, 64f, 28f), cardGroupOuterDp = cardGroupOuterDp.bound(0f, 48f, 20f),
        cardGroupInnerDp = cardGroupInnerDp.bound(0f, 24f, 4f), buttonDp = buttonDp?.bound(0f, 48f, 20f),
        inputDp = inputDp.bound(0f, 48f, 4f), iconTile = iconTile?.normalized())
}

@Serializable
data class AppSkinIconTile(
    val sizeDp: Float = 40f,
    val radiusDp: Float = 12f,
    val iconSizeDp: Float = 20f,
) {
    fun normalized(): AppSkinIconTile {
        val size = sizeDp.bound(32f, 56f, 40f)
        return copy(
            sizeDp = size,
            radiusDp = radiusDp.bound(0f, size / 2f, 12f),
            iconSizeDp = iconSizeDp.bound(16f, 28f, 20f),
        )
    }
}

@Serializable
data class AppSkinSpacing(
    val pageDp: Float = 8f,
    val sectionDp: Float = 16f,
    val groupItemDp: Float = 2f,
    val formHorizontalDp: Float = 16f,
    val formVerticalDp: Float = 12f,
    val formGapDp: Float = 12f,
) {
    fun normalized() = copy(pageDp = pageDp.bound(0f, 32f, 8f), sectionDp = sectionDp.bound(0f, 40f, 16f),
        groupItemDp = groupItemDp.bound(0f, 16f, 2f), formHorizontalDp = formHorizontalDp.bound(8f, 32f, 16f),
        formVerticalDp = formVerticalDp.bound(4f, 24f, 12f), formGapDp = formGapDp.bound(4f, 24f, 12f))
}

@Serializable
enum class AppSkinMotion { EXPRESSIVE, STANDARD, TOKENS, REDUCED }

/**
 * 数值动效档（对照 dsh-go AppMotion 表）：九档时长(ms) + 两组弹簧(时长 + bounce)。
 * 原则「安静、短、跟手」：反馈 ≤160ms、结构 240–340ms、环境 2.4s。
 * 弹簧只喂位移/缩放，透明度永不越界；消费口统一处理「系统移除动画 → 时长归 0」。
 */
@Serializable
data class AppSkinMotionTokens(
    val pressMs: Int = 90,
    val quickMs: Int = 160,
    val standardMs: Int = 240,
    val collapseMs: Int = 280,
    val emphasizedMs: Int = 340,
    val sheetInMs: Int = 380,
    val sheetOutMs: Int = 260,
    val slowMs: Int = 480,
    val breathMs: Int = 2400,
    /** 尺寸/位置落位弹簧：bounce 0 最通用。 */
    val layoutSpringMs: Int = 350,
    val layoutBounce: Float = 0f,
    /** 甩动收尾（抽屉、贴底滚动）：唯一带一点回弹的档。 */
    val flingSpringMs: Int = 500,
    val flingBounce: Float = 0.15f,
) {
    fun normalized() = copy(
        pressMs = pressMs.coerceIn(0, 500),
        quickMs = quickMs.coerceIn(0, 600),
        standardMs = standardMs.coerceIn(0, 800),
        collapseMs = collapseMs.coerceIn(0, 1000),
        emphasizedMs = emphasizedMs.coerceIn(0, 1200),
        sheetInMs = sheetInMs.coerceIn(0, 1500),
        sheetOutMs = sheetOutMs.coerceIn(0, 1500),
        slowMs = slowMs.coerceIn(0, 2000),
        breathMs = breathMs.coerceIn(0, 10000),
        layoutSpringMs = layoutSpringMs.coerceIn(0, 1500),
        layoutBounce = layoutBounce.bound(0f, 0.5f, 0f),
        flingSpringMs = flingSpringMs.coerceIn(0, 1500),
        flingBounce = flingBounce.bound(0f, 0.5f, 0.15f),
    )
}

/** Group-wise overrides. null inherits the selected skin; resetting a group resumes inheritance. */
@Serializable
data class AppSkinOverrides(
    val typography: AppSkinTypography? = null,
    val shapes: AppSkinShapes? = null,
    val spacing: AppSkinSpacing? = null,
    val motion: AppSkinMotion? = null,
    val motionTokens: AppSkinMotionTokens? = null,
    val palette: CustomTheme? = null,
    val topBar: AppSkinTopBar? = null,
    val drawer: AppSkinDrawer? = null,
    val cards: AppSkinCards? = null,
    val embedded: AppSkinEmbedded? = null,
    val resources: AppSkinResources? = null,
    val groups: AppSkinGroups? = null,
    val hero: AppSkinHero? = null,
    /** 用户在主题页一键停用皮肤自带色板时置 true；默认 false 保证旧 JSON 零迁移。 */
    val ignoreSkinPalette: Boolean = false,
    val designLanguage: UiDesignLanguage? = null,
    val components: AppSkinComponentOverrides? = null,
) {
    fun applyTo(base: AppSkin) = AppSkin(
        typography = typography ?: base.typography,
        shapes = shapes ?: base.shapes,
        spacing = spacing ?: base.spacing,
        motion = motion ?: base.motion,
        motionTokens = motionTokens ?: base.motionTokens,
        palette = if (ignoreSkinPalette) null else (palette ?: base.palette),
        topBar = topBar ?: base.topBar,
        drawer = drawer ?: base.drawer,
        cards = cards ?: base.cards,
        embedded = embedded ?: base.embedded,
        resources = resources ?: base.resources,
        groups = groups ?: base.groups,
        hero = hero ?: base.hero,
        designLanguage = designLanguage ?: base.designLanguage,
        components = components?.mergeOver(base.components) ?: base.components,
    ).normalized()

    /**
     * Preserve cross-style personalization choices (layout density, motion preference, and
     * built-in skin palette suppression) when switching design languages, while clearing
     * style-specific overrides so the newly chosen design language takes effect cleanly.
     */
    fun keepPersonalization(): AppSkinOverrides = AppSkinOverrides(
        spacing = spacing,
        motion = motion,
        motionTokens = motionTokens.takeIf { motion == AppSkinMotion.TOKENS },
        ignoreSkinPalette = ignoreSkinPalette,
    )

    /** Only edited groups become overrides; untouched groups continue following the selected skin. */
    fun withEdits(
        before: AppSkin,
        after: AppSkin,
        baseComponents: AppSkinComponentOverrides = AppSkinComponentOverrides(),
    ): AppSkinOverrides = after.normalized().let { value ->
        val nextIgnorePalette = when {
            value.palette != null -> false
            before.palette != null && value.palette == null -> true
            else -> ignoreSkinPalette
        }
        val nextPalette = when {
            nextIgnorePalette -> null
            before.palette != value.palette -> value.palette
            else -> palette
        }
        val nextComponents = (components ?: AppSkinComponentOverrides()).withEdits(
            before.components,
            value.components,
            value.copy(components = baseComponents).resolveComponentStyle(),
        )
        copy(
            typography = if (before.typography != value.typography) value.typography else typography,
            shapes = if (before.shapes != value.shapes) value.shapes else shapes,
            spacing = if (before.spacing != value.spacing) value.spacing else spacing,
            motion = if (before.motion != value.motion) value.motion else motion,
            motionTokens = if (before.motionTokens != value.motionTokens) value.motionTokens else motionTokens,
            palette = nextPalette,
            topBar = if (before.topBar != value.topBar) value.topBar else topBar,
            drawer = if (before.drawer != value.drawer) value.drawer else drawer,
            cards = if (before.cards != value.cards) value.cards else cards,
            embedded = if (before.embedded != value.embedded) value.embedded else embedded,
            resources = if (before.resources != value.resources) value.resources else resources,
            groups = if (before.groups != value.groups) value.groups else groups,
            hero = if (before.hero != value.hero) value.hero else hero,
            ignoreSkinPalette = nextIgnorePalette,
            designLanguage = if (before.designLanguage != value.designLanguage) value.designLanguage else designLanguage,
            components = nextComponents,
        )
    }

    companion object {
        fun from(skin: AppSkin) = AppSkinOverrides(
            typography = skin.typography,
            shapes = skin.shapes,
            spacing = skin.spacing,
            motion = skin.motion,
            motionTokens = skin.motionTokens,
            palette = skin.palette,
            topBar = skin.topBar,
            drawer = skin.drawer,
            cards = skin.cards,
            embedded = skin.embedded,
            resources = skin.resources,
            groups = skin.groups,
            hero = skin.hero,
            designLanguage = skin.designLanguage,
            components = skin.components.takeUnless { it.isEmpty() },
        )
    }
}

private fun Float.bound(min: Float, max: Float, fallback: Float) = if (isFinite()) coerceIn(min, max) else fallback
