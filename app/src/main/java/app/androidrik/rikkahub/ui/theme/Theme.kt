package app.androidrik.rikkahub.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import app.androidrik.rikkahub.data.datastore.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.androidrik.rikkahub.data.model.CustomTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.serialization.Serializable
import app.androidrik.rikkahub.ui.hooks.rememberAmoledDarkMode
import app.androidrik.rikkahub.ui.hooks.rememberCurrentColorMode
import app.androidrik.rikkahub.ui.hooks.rememberUserSettingsState

private val ExtendLightColors = lightExtendColors()
private val ExtendDarkColors = darkExtendColors()
val LocalExtendColors = compositionLocalOf { ExtendLightColors }

val LocalDarkMode = compositionLocalOf { false }

/**
 * 用户气泡覆写色（角色覆写的 fork 特有槽位，见 `ThemeRoleOverride.kt`）。
 * null = 跟随主题（`primaryContainer`）；覆写是全局层，预设主题/动态取色下同样生效。
 */
val LocalUserBubbleColor = compositionLocalOf<Color?> { null }

private val AMOLED_DARK_BACKGROUND = Color(0xFF000000)

// AMOLED 下让容器也贴近纯黑，否则设置页卡片仍是深灰，开关看上去没反应（华灯 2026-10-29 同款修复）
private val AMOLED_DARK_CONTAINER_LOW = Color(0xFF000000)
private val AMOLED_DARK_CONTAINER = Color(0xFF000000)
private val AMOLED_DARK_CONTAINER_HIGH = Color(0xFF101010)
private val AMOLED_DARK_CONTAINER_HIGHEST = Color(0xFF161616)

@Serializable
enum class ColorMode {
    SYSTEM,
    LIGHT,
    DARK
}

@Composable
fun RikkahubTheme(
    colorMode: ColorMode = rememberCurrentColorMode(),
    content: @Composable () -> Unit
) {
    val settings by rememberUserSettingsState()
    val skin = rememberAppSkin(settings.displaySetting)

    val darkTheme = when (colorMode) {
        ColorMode.SYSTEM -> isSystemInDarkTheme()
        ColorMode.LIGHT -> false
        ColorMode.DARK -> true
    }
    val amoledDarkMode by rememberAmoledDarkMode()

    val colorSchemeOverridden = rememberSkinColorScheme(
        palette = skin.skin.palette,
        settings = settings,
        darkTheme = darkTheme,
    )
    val userBubbleColor = if (settings.displaySetting.themeRoleOverrides.enabled) {
        val roleOverrides = settings.displaySetting.themeRoleOverrides
        remember(roleOverrides, darkTheme) {
            roleOverrides.forMode(darkTheme).userBubbleHex.toComposeColorOrNull()
        }
    } else {
        null
    }
    val colorSchemeConverted = remember(darkTheme, amoledDarkMode, colorSchemeOverridden) {
        applyAmoledColorScheme(colorSchemeOverridden, darkTheme, amoledDarkMode)
    }
    val extendColors = if (darkTheme) ExtendDarkColors else ExtendLightColors
    // 当皮肤自带色板或系统动态取色生效时，基于 AMOLED 覆写前的 surface/onSurface 派生中性灰阶；
    // 语义色（red/orange/green/blue）保持固定色相，默认皮肤关动态色逐像素不变。
    val shouldDeriveGray = skin.skin.palette != null ||
        (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
    val extendColorsAdjusted = remember(
        extendColors,
        colorSchemeOverridden.surface,
        colorSchemeOverridden.onSurface,
        shouldDeriveGray,
    ) {
        if (shouldDeriveGray) {
            deriveExtendGrayScale(
                base = extendColors,
                surface = colorSchemeOverridden.surface,
                onSurface = colorSchemeOverridden.onSurface,
            )
        } else {
            extendColors
        }
    }
    // 更新状态栏图标颜色
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view, darkTheme) {
            // 宿主不一定是 Activity：TTS 朗读浮窗（Service 里的 ComposeView）就没有 window 可改。
            // 这里曾经是硬强转 `as Activity`，浮窗一 attach 就 ClassCastException 崩进程（真机实测）。
            // 没有 Activity 时跳过系统栏调整即可。
            val activity = view.context as? Activity
            if (activity == null) {
                onDispose { }
            } else {
                val window = activity.window
                val controller = WindowCompat.getInsetsController(window, view)
                val previousLightStatusBars = controller.isAppearanceLightStatusBars
                val previousLightNavigationBars = controller.isAppearanceLightNavigationBars
                controller.apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
                onDispose {
                    // 嵌套主题（如终端的深色主题）退出时恢复原有系统栏图标颜色（对齐上游 a7ee362f）
                    controller.isAppearanceLightStatusBars = previousLightStatusBars
                    controller.isAppearanceLightNavigationBars = previousLightNavigationBars
                }
            }
        }
    }

    val baseResources = androidx.compose.ui.platform.LocalResources.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val langPackSnapshot by app.androidrik.rikkahub.data.i18n.LanguagePackRuntime.activeSnapshot.collectAsState()
    val localizedResources = remember(baseResources, langPackSnapshot.revision, configuration) {
        app.androidrik.rikkahub.data.i18n.LanguagePackRuntime.wrapResources(baseResources)
    }

    CompositionLocalProvider(
        androidx.compose.ui.platform.LocalResources provides localizedResources,
        LocalDarkMode provides darkTheme,
        LocalExtendColors provides extendColorsAdjusted,
        LocalUserBubbleColor provides userBubbleColor,
        LocalOverscrollFactory provides null
    ) {
        AppSkinTheme(
            resolved = skin,
            colorScheme = colorSchemeConverted,
            content = { SkinTrialHost(content) },
        )
    }
}

val MaterialTheme.extendColors
    @Composable
    @ReadOnlyComposable
    get() = LocalExtendColors.current

/**
 * Resolve a preview/host [ColorScheme] for a candidate skin [palette] combined with the user's
 * global theme settings (dynamic color, custom seed, preset/custom theme, and role overrides).
 */
@Composable
internal fun rememberSkinColorScheme(
    palette: CustomTheme?,
    settings: Settings,
    darkTheme: Boolean,
): ColorScheme {
    val colorScheme = when {
        palette != null -> remember(palette, darkTheme) {
            palette.generateColorScheme(darkTheme)
        }
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            val seed = settings.dynamicColorSeedColor
            if (seed == null) {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                // 种子色覆盖：壁纸取色换成用户指定种子（复用 CustomTheme 的 material-color-utilities
                // 方案生成路径，TONAL_SPOT + 默认对比度，与系统 monet 观感一致）。palette 生成
                // 有成本，remember 按种子与深浅色缓存。
                remember(seed, darkTheme) {
                    CustomTheme(primaryColorArgb = seed).generateColorScheme(dark = darkTheme)
                }
            }
        }
        else -> {
            val theme = findThemeById(settings.themeId, settings.customThemes)
                ?: findPresetTheme(settings.themeId)
            theme.getColorScheme(dark = darkTheme)
        }
    }
    // 角色覆写（全局层）：作用于任意色源分支（动态取色/预设/自定义）之后、AMOLED 纯黑之前。
    val roleOverrides = settings.displaySetting.themeRoleOverrides
    return if (roleOverrides.enabled) {
        remember(colorScheme, roleOverrides, darkTheme) {
            colorScheme.withRoleOverrides(roleOverrides.forMode(darkTheme), darkTheme)
        }
    } else {
        colorScheme
    }
}

internal fun applyAmoledColorScheme(
    scheme: ColorScheme,
    darkTheme: Boolean,
    amoledDarkMode: Boolean,
): ColorScheme = if (darkTheme && amoledDarkMode) {
    scheme.copy(
        background = AMOLED_DARK_BACKGROUND,
        surface = AMOLED_DARK_BACKGROUND,
        surfaceDim = AMOLED_DARK_BACKGROUND,
        surfaceContainerLowest = AMOLED_DARK_BACKGROUND,
        surfaceContainerLow = AMOLED_DARK_CONTAINER_LOW,
        surfaceContainer = AMOLED_DARK_CONTAINER,
        surfaceContainerHigh = AMOLED_DARK_CONTAINER_HIGH,
        surfaceContainerHighest = AMOLED_DARK_CONTAINER_HIGHEST,
        surfaceBright = AMOLED_DARK_CONTAINER_HIGHEST,
        surfaceVariant = AMOLED_DARK_CONTAINER_HIGH,
    )
} else {
    scheme
}

@Composable
internal fun rememberPreviewColorScheme(
    palette: CustomTheme?,
    settings: Settings,
    darkTheme: Boolean = LocalDarkMode.current,
): ColorScheme {
    val amoledDarkMode by rememberAmoledDarkMode()
    val overridden = rememberSkinColorScheme(palette, settings, darkTheme)
    return remember(darkTheme, amoledDarkMode, overridden) {
        applyAmoledColorScheme(overridden, darkTheme, amoledDarkMode)
    }
}

/**
 * 在 [from]（亮端，如 surface）与 [to]（暗端，如 onSurface）之间取第 [step] 档（0..9）
 * 的中间色：HCT 色调空间线性插值——色调/色度也插值，动态方案的中性色带轻微取色色调，
 * 插值结果随之协调（固定 gray 阶是带一点冷蓝的中性，端点本身决定最终观感）。
 */
internal fun deriveExtendGrayScale(
    base: ExtendColors,
    surface: Color,
    onSurface: Color,
): ExtendColors = base.copy(
    gray1 = deriveTone(surface, onSurface, 0),
    gray2 = deriveTone(surface, onSurface, 1),
    gray3 = deriveTone(surface, onSurface, 2),
    gray4 = deriveTone(surface, onSurface, 3),
    gray5 = deriveTone(surface, onSurface, 4),
    gray6 = deriveTone(surface, onSurface, 5),
    gray7 = deriveTone(surface, onSurface, 6),
    gray8 = deriveTone(surface, onSurface, 7),
    gray9 = deriveTone(surface, onSurface, 8),
    gray10 = deriveTone(surface, onSurface, 9),
)

private fun deriveTone(from: Color, to: Color, step: Int): Color {
    val hctFrom = hct.Hct.fromInt(from.toArgb())
    val hctTo = hct.Hct.fromInt(to.toArgb())
    val t = step / 9.0
    // 色相走最短弧
    var hueDelta = hctTo.hue - hctFrom.hue
    if (hueDelta > 180) hueDelta -= 360
    if (hueDelta < -180) hueDelta += 360
    val hue = (hctFrom.hue + hueDelta * t + 360) % 360
    val chroma = hctFrom.chroma + (hctTo.chroma - hctFrom.chroma) * t
    val tone = hctFrom.tone + (hctTo.tone - hctFrom.tone) * t
    return Color(hct.Hct.from(hue, chroma, tone).toInt())
}


