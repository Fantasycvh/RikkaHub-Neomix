package app.androidrik.rikkahub.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Application-wide UI design language contract.
 * Legacy skins default to [LEGACY] to preserve existing behavior without JSON migration.
 */
@Serializable
enum class UiDesignLanguage {
    @SerialName("legacy") LEGACY,
    @SerialName("material_you") MATERIAL_YOU,
    @SerialName("material_expressive") MATERIAL_EXPRESSIVE,
    @SerialName("hyper_os") HYPER_OS,
    @SerialName("ios") IOS,
    @SerialName("minimal") MINIMAL,
    @SerialName("engineering") ENGINEERING,
}

@Serializable
enum class ButtonStyle {
    @SerialName("standard") STANDARD,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("minimal") MINIMAL,
}

@Serializable
enum class SegmentedStyle {
    @SerialName("classic") CLASSIC,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("hyper_os") HYPER_OS,
    @SerialName("ios") IOS,
    @SerialName("minimal") MINIMAL,
    @SerialName("engineering") ENGINEERING,
}

@Serializable
enum class ProgressStyle {
    @SerialName("classic") CLASSIC,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("minimal") MINIMAL,
    @SerialName("engineering") ENGINEERING,
}

@Serializable
enum class LoadingStyle {
    @SerialName("classic") CLASSIC,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("minimal") MINIMAL,
}

@Serializable
enum class MenuStyle {
    @SerialName("classic") CLASSIC,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("hyper_os") HYPER_OS,
    @SerialName("ios") IOS,
    @SerialName("minimal") MINIMAL,
}

@Serializable
enum class ToolbarStyle {
    @SerialName("classic") CLASSIC,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("minimal") MINIMAL,
}

@Serializable
enum class SwitchStyle {
    @SerialName("classic") CLASSIC,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("hyper_os") HYPER_OS,
    @SerialName("ios") IOS,
    @SerialName("minimal") MINIMAL,
}

@Serializable
enum class SliderStyle {
    @SerialName("classic") CLASSIC,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("hyper_os") HYPER_OS,
    @SerialName("ios") IOS,
    @SerialName("minimal") MINIMAL,
    @SerialName("engineering") ENGINEERING,
}

@Serializable
enum class IconBadgeStyle {
    @SerialName("none") NONE,
    @SerialName("tonal_tile") TONAL_TILE,
    @SerialName("expressive_shape") EXPRESSIVE_SHAPE,
}

@Serializable
enum class ShapeMorphStyle {
    @SerialName("classic") CLASSIC,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("minimal") MINIMAL,
}

@Serializable
enum class ChromeStyle {
    @SerialName("classic") CLASSIC,
    @SerialName("expressive") EXPRESSIVE,
    @SerialName("hyper_os") HYPER_OS,
    @SerialName("ios") IOS,
    @SerialName("minimal") MINIMAL,
    @SerialName("engineering") ENGINEERING,
}

/**
 * Per-component overrides layered over [UiDesignLanguage.defaultComponentStyle].
 * Any null field inherits the selected design language default.
 */
@Serializable
data class AppSkinComponentOverrides(
    val button: ButtonStyle? = null,
    val segmented: SegmentedStyle? = null,
    val progress: ProgressStyle? = null,
    val loading: LoadingStyle? = null,
    val menu: MenuStyle? = null,
    val toolbar: ToolbarStyle? = null,
    val switch: SwitchStyle? = null,
    val slider: SliderStyle? = null,
    val iconBadge: IconBadgeStyle? = null,
    val shapeMorph: ShapeMorphStyle? = null,
    val chrome: ChromeStyle? = null,
    val floatingInputPill: Boolean? = null,
) {
    fun isEmpty(): Boolean =
        button == null && segmented == null && progress == null && loading == null &&
            menu == null && toolbar == null && switch == null && slider == null &&
            iconBadge == null && shapeMorph == null && chrome == null &&
            floatingInputPill == null

    /** Field-level merge so user overrides of one slot preserve a skin's other component defaults. */
    fun mergeOver(base: AppSkinComponentOverrides): AppSkinComponentOverrides = AppSkinComponentOverrides(
        button = button ?: base.button,
        segmented = segmented ?: base.segmented,
        progress = progress ?: base.progress,
        loading = loading ?: base.loading,
        menu = menu ?: base.menu,
        toolbar = toolbar ?: base.toolbar,
        switch = switch ?: base.switch,
        slider = slider ?: base.slider,
        iconBadge = iconBadge ?: base.iconBadge,
        shapeMorph = shapeMorph ?: base.shapeMorph,
        chrome = chrome ?: base.chrome,
        floatingInputPill = floatingInputPill ?: base.floatingInputPill,
    )

    /** The editor sees merged slots. Only persist edits that differ from the underlying skin. */
    internal fun withEdits(
        before: AppSkinComponentOverrides,
        after: AppSkinComponentOverrides,
        inherited: UiComponentStyle,
    ): AppSkinComponentOverrides? {
        fun <T> edited(stored: T?, old: T?, new: T?, default: T?): T? =
            if (old == new) stored else new.takeUnless { it == default }

        return AppSkinComponentOverrides(
            button = edited(button, before.button, after.button, inherited.button),
            segmented = edited(segmented, before.segmented, after.segmented, inherited.segmented),
            progress = edited(progress, before.progress, after.progress, inherited.progress),
            loading = edited(loading, before.loading, after.loading, inherited.loading),
            menu = edited(menu, before.menu, after.menu, inherited.menu),
            toolbar = edited(toolbar, before.toolbar, after.toolbar, inherited.toolbar),
            switch = edited(switch, before.switch, after.switch, inherited.switch),
            slider = edited(slider, before.slider, after.slider, inherited.slider),
            iconBadge = edited(iconBadge, before.iconBadge, after.iconBadge, inherited.iconBadge),
            shapeMorph = edited(shapeMorph, before.shapeMorph, after.shapeMorph, inherited.shapeMorph),
            chrome = edited(chrome, before.chrome, after.chrome, inherited.chrome),
            floatingInputPill = edited(floatingInputPill, before.floatingInputPill, after.floatingInputPill, inherited.floatingInputPill),
        ).takeUnless { it.isEmpty() }
    }

    fun normalized(): AppSkinComponentOverrides = this
}

/** Fully resolved component rendering contract provided at the theme root via CompositionLocal. */
data class UiComponentStyle(
    val designLanguage: UiDesignLanguage = UiDesignLanguage.LEGACY,
    val button: ButtonStyle = ButtonStyle.STANDARD,
    val segmented: SegmentedStyle = SegmentedStyle.EXPRESSIVE,
    val progress: ProgressStyle = ProgressStyle.EXPRESSIVE,
    val loading: LoadingStyle = LoadingStyle.EXPRESSIVE,
    val menu: MenuStyle = MenuStyle.EXPRESSIVE,
    val toolbar: ToolbarStyle = ToolbarStyle.EXPRESSIVE,
    val switch: SwitchStyle = SwitchStyle.CLASSIC,
    val slider: SliderStyle = SliderStyle.EXPRESSIVE,
    val iconBadge: IconBadgeStyle = IconBadgeStyle.NONE,
    val shapeMorph: ShapeMorphStyle = ShapeMorphStyle.EXPRESSIVE,
    val chrome: ChromeStyle = ChromeStyle.EXPRESSIVE,
    val floatingInputPill: Boolean? = null,
)

fun UiDesignLanguage.defaultComponentStyle(): UiComponentStyle = when (this) {
    UiDesignLanguage.LEGACY -> UiComponentStyle(
        designLanguage = UiDesignLanguage.LEGACY,
        button = ButtonStyle.STANDARD,
        segmented = SegmentedStyle.EXPRESSIVE,
        progress = ProgressStyle.EXPRESSIVE,
        loading = LoadingStyle.EXPRESSIVE,
        menu = MenuStyle.EXPRESSIVE,
        toolbar = ToolbarStyle.EXPRESSIVE,
        switch = SwitchStyle.CLASSIC,
        slider = SliderStyle.EXPRESSIVE,
        iconBadge = IconBadgeStyle.NONE,
        shapeMorph = ShapeMorphStyle.EXPRESSIVE,
        chrome = ChromeStyle.EXPRESSIVE,
        floatingInputPill = null,
    )
    UiDesignLanguage.MATERIAL_YOU -> UiComponentStyle(
        designLanguage = UiDesignLanguage.MATERIAL_YOU,
        button = ButtonStyle.STANDARD,
        segmented = SegmentedStyle.CLASSIC,
        progress = ProgressStyle.CLASSIC,
        loading = LoadingStyle.CLASSIC,
        menu = MenuStyle.CLASSIC,
        toolbar = ToolbarStyle.CLASSIC,
        switch = SwitchStyle.CLASSIC,
        slider = SliderStyle.CLASSIC,
        iconBadge = IconBadgeStyle.NONE,
        shapeMorph = ShapeMorphStyle.CLASSIC,
        chrome = ChromeStyle.CLASSIC,
        floatingInputPill = false,
    )
    UiDesignLanguage.MATERIAL_EXPRESSIVE -> UiComponentStyle(
        designLanguage = UiDesignLanguage.MATERIAL_EXPRESSIVE,
        button = ButtonStyle.EXPRESSIVE,
        segmented = SegmentedStyle.EXPRESSIVE,
        progress = ProgressStyle.EXPRESSIVE,
        loading = LoadingStyle.EXPRESSIVE,
        menu = MenuStyle.EXPRESSIVE,
        toolbar = ToolbarStyle.EXPRESSIVE,
        switch = SwitchStyle.EXPRESSIVE,
        slider = SliderStyle.EXPRESSIVE,
        iconBadge = IconBadgeStyle.EXPRESSIVE_SHAPE,
        shapeMorph = ShapeMorphStyle.EXPRESSIVE,
        chrome = ChromeStyle.EXPRESSIVE,
        floatingInputPill = true,
    )
    UiDesignLanguage.MINIMAL -> UiComponentStyle(
        designLanguage = UiDesignLanguage.MINIMAL,
        button = ButtonStyle.MINIMAL,
        segmented = SegmentedStyle.MINIMAL,
        progress = ProgressStyle.MINIMAL,
        loading = LoadingStyle.MINIMAL,
        menu = MenuStyle.MINIMAL,
        toolbar = ToolbarStyle.MINIMAL,
        switch = SwitchStyle.MINIMAL,
        slider = SliderStyle.MINIMAL,
        iconBadge = IconBadgeStyle.NONE,
        shapeMorph = ShapeMorphStyle.MINIMAL,
        chrome = ChromeStyle.MINIMAL,
        floatingInputPill = false,
    )
    UiDesignLanguage.HYPER_OS -> UiComponentStyle(
        designLanguage = UiDesignLanguage.HYPER_OS,
        button = ButtonStyle.EXPRESSIVE,
        segmented = SegmentedStyle.HYPER_OS,
        progress = ProgressStyle.CLASSIC,
        loading = LoadingStyle.CLASSIC,
        menu = MenuStyle.HYPER_OS,
        toolbar = ToolbarStyle.EXPRESSIVE,
        switch = SwitchStyle.HYPER_OS,
        slider = SliderStyle.HYPER_OS,
        iconBadge = IconBadgeStyle.TONAL_TILE,
        shapeMorph = ShapeMorphStyle.CLASSIC,
        chrome = ChromeStyle.HYPER_OS,
        floatingInputPill = false,
    )
    UiDesignLanguage.IOS -> UiComponentStyle(
        designLanguage = UiDesignLanguage.IOS,
        button = ButtonStyle.STANDARD,
        segmented = SegmentedStyle.IOS,
        progress = ProgressStyle.CLASSIC,
        loading = LoadingStyle.CLASSIC,
        menu = MenuStyle.IOS,
        toolbar = ToolbarStyle.CLASSIC,
        switch = SwitchStyle.IOS,
        slider = SliderStyle.IOS,
        iconBadge = IconBadgeStyle.NONE,
        shapeMorph = ShapeMorphStyle.MINIMAL,
        chrome = ChromeStyle.IOS,
        floatingInputPill = false,
    )
    UiDesignLanguage.ENGINEERING -> UiComponentStyle(
        designLanguage = UiDesignLanguage.ENGINEERING,
        button = ButtonStyle.MINIMAL,
        segmented = SegmentedStyle.ENGINEERING,
        progress = ProgressStyle.ENGINEERING,
        loading = LoadingStyle.MINIMAL,
        menu = MenuStyle.MINIMAL,
        toolbar = ToolbarStyle.MINIMAL,
        switch = SwitchStyle.MINIMAL,
        slider = SliderStyle.ENGINEERING,
        iconBadge = IconBadgeStyle.NONE,
        shapeMorph = ShapeMorphStyle.MINIMAL,
        chrome = ChromeStyle.ENGINEERING,
        floatingInputPill = false,
    )
}

fun AppSkin.resolveComponentStyle(): UiComponentStyle {
    val base = designLanguage.defaultComponentStyle()
    val overrides = components
    val resolvedIconBadge = overrides.iconBadge ?: when {
        shapes.iconTile != null && base.iconBadge == IconBadgeStyle.NONE -> IconBadgeStyle.TONAL_TILE
        else -> base.iconBadge
    }
    return UiComponentStyle(
        designLanguage = designLanguage,
        button = overrides.button ?: base.button,
        segmented = overrides.segmented ?: base.segmented,
        progress = overrides.progress ?: base.progress,
        loading = overrides.loading ?: base.loading,
        menu = overrides.menu ?: base.menu,
        toolbar = overrides.toolbar ?: base.toolbar,
        switch = overrides.switch ?: base.switch,
        slider = overrides.slider ?: base.slider,
        iconBadge = resolvedIconBadge,
        shapeMorph = overrides.shapeMorph ?: base.shapeMorph,
        chrome = overrides.chrome ?: base.chrome,
        floatingInputPill = overrides.floatingInputPill ?: base.floatingInputPill,
    )
}
