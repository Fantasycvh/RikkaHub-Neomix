package app.androidrik.rikkahub.ui.components.haze

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.material3.Material3
import dev.chrisbanes.haze.glass.ChromaticAberrationMode
import dev.chrisbanes.haze.glass.GlassDefaults
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.GlassStyleScope
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.SurfaceProfile
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.glass.material3.Material3
import app.androidrik.rikkahub.data.datastore.BackgroundEffectType
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.LiquidGlassReadabilityMode
import app.androidrik.rikkahub.ui.theme.LocalDarkMode

/**
 * 玻璃/磨砂表面的通用样式（ChatList 兄弟层与顶栏共用），经 [GlassStyleCache] 跨组件复用。
 *
 * 可读性模式（对照 BiliPai LiquidGlassReadabilityMode）：
 * - AUTO：Material3 默认铺底，视觉最「透」；
 * - STABLE_CONTENT：厚铺底（surfaceContainerHigh），玻璃上的文字对比度不随背景图变化。
 */
@Composable
fun liquidGlassBlurStyle(mode: LiquidGlassReadabilityMode): HazeBlurStyle {
    val containerColor = when (mode) {
        LiquidGlassReadabilityMode.AUTO -> MaterialTheme.colorScheme.surface
        LiquidGlassReadabilityMode.STABLE_CONTENT -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    return cachedBlurStyle(containerColor = containerColor, blurRadiusDp = 16f)
}

@Composable
private fun cachedBlurStyle(
    containerColor: Color,
    blurRadiusDp: Float,
): HazeBlurStyle {
    val key = BlurStyleCacheKey.of(
        containerColor = containerColor,
        blurRadiusDp = blurRadiusDp,
        darkMode = LocalDarkMode.current,
    )
    GlassStyleCache.blurStyles.get(key)?.let { return it }
    val created = HazeBlurStyle.Material3(containerColor = containerColor) {
        blurRadius(blurRadiusDp.dp)
    }
    return GlassStyleCache.blurStyles.put(key, created)
}

/** 玻璃着色浓度：AUTO 视觉最透，STABLE_CONTENT 加厚着色保文字对比度（ blur 样式同款语义）。 */
private fun liquidGlassTintAlpha(mode: LiquidGlassReadabilityMode): Float = when (mode) {
    LiquidGlassReadabilityMode.AUTO -> 0.3f
    // 稳定内容色：加厚着色，玻璃上文字对比度不随背景图变化
    LiquidGlassReadabilityMode.STABLE_CONTENT -> 0.55f
}

/** Bubble-local glass: the wallpaper is the sole source, and shape/tint follow the bubble contract. */
@Composable
fun Modifier.bubbleGlassEffect(
    state: HazeState,
    color: Color,
    opacity: Float,
    shape: RoundedCornerShape,
): Modifier {
    val thermalTier = LocalGlassThermalTier.current.value
    val scrollActive = LocalGlassScrollActive.current.value
    return when (bubbleGlassBackend(Build.VERSION.SDK_INT, recoverableBlurEnabled(state), thermalTier)) {
        BubbleGlassBackend.GLASS -> {
            @OptIn(ExperimentalHazeApi::class)
            hazeGlass(
                input = HazeInput.Sources(state),
                style = liquidGlassStyle(color, opacity * 0.3f, LocalDarkMode.current, shape, scrollActive),
            )
        }
        BubbleGlassBackend.BLUR -> recoverableHazeBlur(
            state = state,
            style = cachedBlurStyle(
                containerColor = color.copy(alpha = opacity * 0.3f),
                blurRadiusDp = if (scrollActive || shouldDowngradeGlassToBlur(thermalTier)) 10f else 16f,
            ),
        )
        BubbleGlassBackend.STATIC -> this
    }
}

/** 输入框/悬浮层的共用玻璃样式（`GlassStyle.Material3` + 明暗预设 + 光学参数），经 [GlassStyleCache] 复用。 */
@Composable
private fun liquidGlassStyle(
    containerColor: Color,
    tintAlpha: Float,
    darkMode: Boolean,
    cornerShape: RoundedCornerShape?,
    scrollActive: Boolean = false,
): GlassStyle {
    val key = GlassStyleCacheKey.of(
        preset = GlassStylePreset.STANDARD,
        containerColor = containerColor,
        tintAlpha = tintAlpha,
        darkMode = darkMode,
        readabilityMode = LiquidGlassReadabilityMode.AUTO,
        cornerShape = cornerShape,
        scrollActive = scrollActive,
    )
    GlassStyleCache.glassStyles.get(key)?.let { return it }
    val created = GlassStyle.Material3(
        containerColor = containerColor,
        tint = containerColor.copy(alpha = tintAlpha),
    ) {
        appearanceResponse(dark = darkMode)
        // 与背景文字拉开层次，避免玻璃后的内容与玻璃上的文字互相干扰
        optics(
            GlassDefaults.optics.copy(
                blurRadius = OpticalSizeValue.Fixed(if (scrollActive) 10.dp else 16.dp),
                depth = OpticalSizeValue.Fixed(0.5f),
            )
        )
        // GlassStyleScope.shape 只收 RoundedCornerShape；全屏 chrome 无需写 shape
        if (cornerShape != null) shape(cornerShape)
    }
    return GlassStyleCache.glassStyles.put(key, created)
}

/**
 * 输入框容器的背景效果（对照上游 ChatInputHaze）：模糊 / 真玻璃二选一，未开启时原样返回。
 *
 * 开启后容器本身需保持透明，[containerColor] 由效果负责铺底和着色；
 * GLASS 路线依赖 RuntimeShader，<T(33) 时按 SDK 分级退回 blur 路线而非闪退。
 */
@Composable
fun Modifier.chatInputBackgroundEffect(
    hazeState: HazeState,
    displaySetting: DisplaySetting,
    containerColor: Color,
    shape: Shape,
): Modifier {
    if (!displaySetting.enableBlurEffect) return this
    val thermalTier = LocalGlassThermalTier.current.value
    val scrollActive = LocalGlassScrollActive.current.value
    return when (displaySetting.inputEffectType) {
        BackgroundEffectType.BLUR -> recoverableHazeBlur(
            state = hazeState,
            style = cachedBlurStyle(
                containerColor = MaterialTheme.colorScheme.surface,
                blurRadiusDp = if (scrollActive || shouldDowngradeGlassToBlur(thermalTier)) 10f else 12f,
            ),
        )

        BackgroundEffectType.GLASS -> {
            // 前后台/覆盖页/温控 gate：进后台、被覆盖或温热/省电态退回轻量磨砂
            if (!shouldAllowRuntimeShaderBackedGlassEffect(Build.VERSION.SDK_INT) ||
                !recoverableBlurEnabled(hazeState) ||
                shouldDowngradeGlassToBlur(thermalTier)
            ) {
                recoverableHazeBlur(
                    state = hazeState,
                    style = cachedBlurStyle(
                        containerColor = MaterialTheme.colorScheme.surface,
                        blurRadiusDp = 10f,
                    ),
                )
            } else {
                val darkMode = LocalDarkMode.current
                @OptIn(ExperimentalHazeApi::class)
                hazeGlass(
                    input = HazeInput.Sources(hazeState),
                    style = liquidGlassStyle(
                        containerColor = containerColor,
                        tintAlpha = liquidGlassTintAlpha(displaySetting.liquidGlassReadabilityMode),
                        darkMode = darkMode,
                        // GlassStyleScope.shape 只收 RoundedCornerShape；非圆角输入不写 shape
                        cornerShape = shape as? RoundedCornerShape,
                        scrollActive = scrollActive,
                    ),
                )
            }
        }
    }
}

/**
 * 顶栏液态胶囊的光学参数规格（纯数据模型，供单测直接校验两档可读性与明暗参数边界）。
 *
 * - AUTO：晶莹液态感（低模糊 + 深透镜折射 + 克制边缘色散 + Squircle 连续曲面 + 柔和菲涅尔高光）；
 * - STABLE_CONTENT：高可读厚底（强磨砂 + 低折射 + 零色散 + 加厚着色，确保标题文字对比度稳定）。
 */
internal data class LiquidCapsuleOpticsSpec(
    val blurRadiusDp: Float,
    val depth: Float,
    val tintAlpha: Float,
    val refractionStrength: Float,
    val refractionHeightFraction: Float,
    val chromaticAberrationStrength: Float,
    val specularIntensity: Float,
    val fresnelExponent: Float,
    val useSquircleProfile: Boolean,
)

internal fun resolveLiquidCapsuleOptics(
    mode: LiquidGlassReadabilityMode,
    darkMode: Boolean,
    scrollActive: Boolean = false,
): LiquidCapsuleOpticsSpec = when (mode) {
    LiquidGlassReadabilityMode.AUTO -> LiquidCapsuleOpticsSpec(
        blurRadiusDp = if (scrollActive) 6f else 9f,
        depth = 0.82f,
        tintAlpha = if (darkMode) 0.24f else 0.18f,
        refractionStrength = if (scrollActive) 0.65f else 0.82f,
        refractionHeightFraction = 0.30f,
        chromaticAberrationStrength = if (scrollActive) 0.0f else if (darkMode) 0.14f else 0.12f,
        specularIntensity = if (darkMode) 0.50f else 0.62f,
        fresnelExponent = 2.6f,
        useSquircleProfile = true,
    )

    LiquidGlassReadabilityMode.STABLE_CONTENT -> LiquidCapsuleOpticsSpec(
        blurRadiusDp = if (scrollActive) 12f else 15f,
        depth = 0.62f,
        tintAlpha = if (darkMode) 0.56f else 0.52f,
        refractionStrength = if (scrollActive) 0.45f else 0.55f,
        refractionHeightFraction = 0.22f,
        chromaticAberrationStrength = 0.0f,
        specularIntensity = if (darkMode) 0.42f else 0.52f,
        fresnelExponent = 3.0f,
        useSquircleProfile = true,
    )
}

/**
 * 顶栏胶囊的背景效果解析：统一以顶栏自身开关（[DisplaySetting.enableTopBarBlur] /
 * [DisplaySetting.topBarEffectType]）为准，不再误读输入栏开关。
 */
internal fun resolveTopBarCapsuleEffectType(
    displaySetting: DisplaySetting,
): BackgroundEffectType? = if (displaySetting.enableTopBarBlur) {
    displaySetting.topBarEffectType
} else {
    null
}

@Composable
private fun liquidCapsuleGlassStyle(
    containerColor: Color,
    readabilityMode: LiquidGlassReadabilityMode,
    darkMode: Boolean,
    cornerShape: RoundedCornerShape?,
    scrollActive: Boolean = false,
): GlassStyle {
    val spec = resolveLiquidCapsuleOptics(readabilityMode, darkMode, scrollActive)
    val effectiveContainer = when (readabilityMode) {
        LiquidGlassReadabilityMode.AUTO -> containerColor
        LiquidGlassReadabilityMode.STABLE_CONTENT -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val key = GlassStyleCacheKey.of(
        preset = GlassStylePreset.CAPSULE,
        containerColor = effectiveContainer,
        tintAlpha = spec.tintAlpha,
        darkMode = darkMode,
        readabilityMode = readabilityMode,
        cornerShape = cornerShape,
        scrollActive = scrollActive,
    )
    GlassStyleCache.glassStyles.get(key)?.let { return it }
    val created = GlassStyle.Material3(
        containerColor = effectiveContainer,
        tint = effectiveContainer.copy(alpha = spec.tintAlpha),
    ) {
        appearanceResponse(dark = darkMode)
        specularIntensity(spec.specularIntensity)
        fresnelExponent(spec.fresnelExponent)
        chromaticAberrationStrength(spec.chromaticAberrationStrength)
        chromaticAberrationMode(ChromaticAberrationMode.Simple)
        if (spec.useSquircleProfile) {
            surfaceProfile(SurfaceProfile.Squircle)
        }
        optics(
            GlassDefaults.optics.copy(
                refractionStrength = spec.refractionStrength,
                refractionHeightFraction = spec.refractionHeightFraction,
                blurRadius = OpticalSizeValue.Fixed(spec.blurRadiusDp.dp),
                depth = OpticalSizeValue.Fixed(spec.depth),
            )
        )
        if (cornerShape != null) shape(cornerShape)
    }
    return GlassStyleCache.glassStyles.put(key, created)
}

/**
 * 顶栏液态胶囊的背景效果：直接联动 [DisplaySetting.enableTopBarBlur] 与 [DisplaySetting.topBarEffectType]，
 * 并按 [DisplaySetting.liquidGlassReadabilityMode] 在晶莹液态感（AUTO）与高可读厚底（STABLE_CONTENT）之间切换。
 */
@Composable
fun Modifier.topBarCapsuleBackgroundEffect(
    hazeState: HazeState,
    displaySetting: DisplaySetting,
    containerColor: Color,
    shape: Shape,
): Modifier {
    val effectType = resolveTopBarCapsuleEffectType(displaySetting) ?: return this
    val readabilityMode = displaySetting.liquidGlassReadabilityMode
    val thermalTier = LocalGlassThermalTier.current.value
    val scrollActive = LocalGlassScrollActive.current.value
    val lightenBlur = scrollActive || shouldDowngradeGlassToBlur(thermalTier)
    if (effectType == BackgroundEffectType.GLASS &&
        shouldAllowRuntimeShaderBackedGlassEffect(Build.VERSION.SDK_INT) &&
        recoverableBlurEnabled(hazeState) &&
        !shouldDowngradeGlassToBlur(thermalTier)
    ) {
        val darkMode = LocalDarkMode.current
        @OptIn(ExperimentalHazeApi::class)
        return hazeGlass(
            input = HazeInput.Sources(hazeState),
            style = liquidCapsuleGlassStyle(
                containerColor = containerColor,
                readabilityMode = readabilityMode,
                darkMode = darkMode,
                cornerShape = shape as? RoundedCornerShape,
                scrollActive = scrollActive,
            ),
        )
    }
    return recoverableHazeBlur(
        state = hazeState,
        style = when (readabilityMode) {
            LiquidGlassReadabilityMode.AUTO -> cachedBlurStyle(
                containerColor = MaterialTheme.colorScheme.surface,
                blurRadiusDp = if (lightenBlur) 10f else 12f,
            )

            LiquidGlassReadabilityMode.STABLE_CONTENT -> cachedBlurStyle(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                blurRadiusDp = if (lightenBlur) 12f else 16f,
            )
        },
    )
}

/**
 * 顶栏/聊天列表玻璃层的背景效果：各消费点独立选 [BackgroundEffectType]（BLUR/GLASS）。
 *
 * GLASS 走 hazeGlass（RuntimeShader）：<T(33) 或前后台 gate 关闭时退回 blur 路线而非闪退/空渲染；
 * BLUR 即 [liquidGlassBlurStyle]（可读性模式生效）。调用方自行挂用户开关
 * （enableTopBarBlur / enableGlassTheme）并选择正确的采样 state——悬浮层（顶栏）采
 * hazeState（背景+穿底内容），垫底层（列表玻璃层）只采 glassHazeState（背景）。
 */
@Composable
fun Modifier.liquidGlassChromeEffect(
    hazeState: HazeState,
    effectType: BackgroundEffectType,
    readabilityMode: LiquidGlassReadabilityMode,
): Modifier {
    val thermalTier = LocalGlassThermalTier.current.value
    val scrollActive = LocalGlassScrollActive.current.value
    val lightenBlur = scrollActive || shouldDowngradeGlassToBlur(thermalTier)
    if (effectType == BackgroundEffectType.GLASS &&
        shouldAllowRuntimeShaderBackedGlassEffect(Build.VERSION.SDK_INT) &&
        recoverableBlurEnabled(hazeState) &&
        !shouldDowngradeGlassToBlur(thermalTier)
    ) {
        val darkMode = LocalDarkMode.current
        @OptIn(ExperimentalHazeApi::class)
        return hazeGlass(
            input = HazeInput.Sources(hazeState),
            style = liquidGlassStyle(
                containerColor = when (readabilityMode) {
                    LiquidGlassReadabilityMode.AUTO -> MaterialTheme.colorScheme.surface
                    LiquidGlassReadabilityMode.STABLE_CONTENT -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                tintAlpha = liquidGlassTintAlpha(readabilityMode),
                darkMode = darkMode,
                cornerShape = null,
                scrollActive = scrollActive,
            ),
        )
    }
    return recoverableHazeBlur(
        state = hazeState,
        style = if (lightenBlur) {
            cachedBlurStyle(
                containerColor = when (readabilityMode) {
                    LiquidGlassReadabilityMode.AUTO -> MaterialTheme.colorScheme.surface
                    LiquidGlassReadabilityMode.STABLE_CONTENT -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                blurRadiusDp = 12f,
            )
        } else {
            liquidGlassBlurStyle(readabilityMode)
        },
    )
}

// Haze 按系统夜间模式选玻璃的明暗预设，应用内单独设置主题时会选错（深色主题下被提亮发白），
// 所以按应用主题显式写入。深色数值对应库里 internal 的 GlassStyle.regularDark。
private fun GlassStyleScope.appearanceResponse(dark: Boolean) {
    if (dark) {
        specularIntensity(0.38f)
        edgeShadow(Color.Black.copy(alpha = 0.32f))
        ambientResponse(0.08f)
        contrast(0.08f)
        whitePoint(-0.22f)
        chromaMultiplier(1.1f)
    } else {
        specularIntensity(GlassDefaults.specularIntensity)
        edgeShadow(GlassDefaults.edgeShadow)
        ambientResponse(GlassDefaults.ambientResponse)
        contrast(GlassDefaults.contrast)
        whitePoint(GlassDefaults.whitePoint)
        chromaMultiplier(GlassDefaults.chromaMultiplier)
    }
}
