package app.androidrik.mediagen.provider

import app.androidrik.mediagen.model.ImageRole
import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaGenerationRequest
import app.androidrik.mediagen.model.MediaKind

/** [MediaGenerationRequest] 里可选的公共字段。 */
enum class MediaGenerationParameter {
    /** [MediaGenerationRequest.count]：一次请求的产出数量，目前只有部分图像接口支持。 */
    COUNT,

    /** [MediaGenerationRequest.resolution]：视频是清晰度档位（`1080P`），图像是档位或像素尺寸（`2K`、`1536x1024`）。 */
    RESOLUTION,

    /** [MediaGenerationRequest.aspectRatio]：宽高比（`16:9`），部分接口还接受 `adaptive`。 */
    ASPECT_RATIO,

    /** [MediaGenerationRequest.durationSeconds]：视频时长，`-1` 表示交给模型决定。 */
    DURATION,

    /** [MediaGenerationRequest.generateAudio]：视频是否带声音。 */
    GENERATE_AUDIO,

    /** [MediaGenerationRequest.watermark]：是否加上「AI 生成」水印。 */
    WATERMARK,

    /** [MediaGenerationRequest.seed]：随机种子，用来尽量复现同一个结果。 */
    SEED,

    /** [MediaGenerationRequest.promptEnhancement]：是否让厂商先改写提示词再生成。 */
    PROMPT_ENHANCEMENT,
}

/**
 * 厂商适配器在一种 [MediaKind] 下接受的请求形态，供上层决定展示哪些选项、提交前怎样准备素材。
 *
 * 描述的是适配器而不是具体模型：不在 [parameters] 里的公共字段会被适配器直接拒绝，
 * 在里面的字段是否被某个模型接受、取值范围是什么，仍由接口决定。其余各项来自厂商文档里对整个接口的约定。
 */
data class MediaGenerationCapabilities(
    val parameters: Set<MediaGenerationParameter>,
    /** 接口没有默认值、需要调用方给出的字段，是 [parameters] 的子集。 */
    val requiredParameters: Set<MediaGenerationParameter> = emptySet(),
    /** 可用的图片输入角色，为空表示不接受图片输入。 */
    val imageRoles: Set<ImageRole>,
    /** 模型必须携带的图片输入角色（[imageRoles] 的子集），例如依赖首帧的图生视频。 */
    val requiredImageInputs: Set<ImageRole> = emptySet(),
    val videoInput: Boolean = false,
    /** 首帧 / 尾帧和参考素材（参考图、参考视频）是两种生成方式，不能出现在同一个请求里。 */
    val framesExcludeReferences: Boolean = false,
    /** 只用公共字段时提示词是否必填。 */
    val requiresPrompt: Boolean = false,
    /** 素材必须是公网地址；为 false 时图片输入可以直接传本地文件路径。 */
    val requiresRemoteInputs: Boolean = false,
)

/** 适配器没有实现 [kind] 时返回 null。 */
fun MediaGenerationProviderSetting.capabilities(kind: MediaKind): MediaGenerationCapabilities? =
    when (this) {        is MediaGenerationProviderSetting.OpenAI -> when (kind) {
            MediaKind.IMAGE -> OPENAI_IMAGE
            MediaKind.VIDEO -> null
        }

        is MediaGenerationProviderSetting.Aliyun -> when (kind) {
            MediaKind.IMAGE -> ALIYUN_IMAGE
            MediaKind.VIDEO -> ALIYUN_VIDEO
        }

        is MediaGenerationProviderSetting.Volcengine -> when (kind) {
            MediaKind.IMAGE -> VOLCENGINE_IMAGE
            MediaKind.VIDEO -> VOLCENGINE_VIDEO
        }

        is MediaGenerationProviderSetting.MiniMax -> when (kind) {
            MediaKind.IMAGE -> null
            MediaKind.VIDEO -> MINIMAX_VIDEO
        }

        is MediaGenerationProviderSetting.OpenRouter -> when (kind) {
            MediaKind.IMAGE -> OPENROUTER_IMAGE
            MediaKind.VIDEO -> OPENROUTER_VIDEO
        }

        is MediaGenerationProviderSetting.Google -> when (kind) {
            MediaKind.IMAGE -> GOOGLE_IMAGE
            MediaKind.VIDEO -> null
        }

        is MediaGenerationProviderSetting.ApiMart -> when (kind) {
            MediaKind.IMAGE -> APIMART_IMAGE
            MediaKind.VIDEO -> APIMART_VIDEO
        }

        is MediaGenerationProviderSetting.SiliconFlow -> when (kind) {
            MediaKind.IMAGE -> null
            MediaKind.VIDEO -> SILICONFLOW_VIDEO
        }
    }

// 图像接口不区分图片角色，统一当作参考图
private val REFERENCE_ONLY = setOf(ImageRole.REFERENCE)
private val ALL_IMAGE_ROLES = ImageRole.entries.toSet()

// Gemini 图片模型：分辨率走 aspectRatio 映射（见 GoogleMediaGenerationProvider），无 seed/watermark
private val GOOGLE_IMAGE = MediaGenerationCapabilities(
    parameters = setOf(MediaGenerationParameter.COUNT, MediaGenerationParameter.RESOLUTION),
    imageRoles = REFERENCE_ONLY,
    requiresPrompt = true,
)

private val OPENAI_IMAGE = MediaGenerationCapabilities(
    parameters = setOf(MediaGenerationParameter.COUNT, MediaGenerationParameter.RESOLUTION),
    imageRoles = REFERENCE_ONLY,
    requiresPrompt = true,
)

private val ALIYUN_IMAGE = MediaGenerationCapabilities(
    parameters = setOf(
        MediaGenerationParameter.COUNT,
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.WATERMARK,
        MediaGenerationParameter.SEED,
        MediaGenerationParameter.PROMPT_ENHANCEMENT,
    ),
    imageRoles = REFERENCE_ONLY,
    requiresPrompt = true,
)

private val ALIYUN_VIDEO = MediaGenerationCapabilities(
    parameters = setOf(
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.ASPECT_RATIO,
        MediaGenerationParameter.DURATION,
        MediaGenerationParameter.GENERATE_AUDIO,
        MediaGenerationParameter.WATERMARK,
        MediaGenerationParameter.SEED,
        MediaGenerationParameter.PROMPT_ENHANCEMENT,
    ),
    imageRoles = ALL_IMAGE_ROLES,
    videoInput = true,
    framesExcludeReferences = true,
    requiresRemoteInputs = true,
)

private val VOLCENGINE_IMAGE = MediaGenerationCapabilities(
    parameters = setOf(MediaGenerationParameter.RESOLUTION, MediaGenerationParameter.WATERMARK),
    imageRoles = REFERENCE_ONLY,
    // 只有图层拆分可以不带提示词，而它要通过 extraParameters 开启
    requiresPrompt = true,
)

private val VOLCENGINE_VIDEO = MediaGenerationCapabilities(
    parameters = setOf(
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.ASPECT_RATIO,
        MediaGenerationParameter.DURATION,
        MediaGenerationParameter.GENERATE_AUDIO,
        MediaGenerationParameter.WATERMARK,
        MediaGenerationParameter.SEED,
    ),
    imageRoles = ALL_IMAGE_ROLES,
    videoInput = true,
    framesExcludeReferences = true,
    requiresRemoteInputs = true,
)

private val MINIMAX_VIDEO = MediaGenerationCapabilities(
    parameters = setOf(
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.ASPECT_RATIO,
        MediaGenerationParameter.DURATION,
        MediaGenerationParameter.WATERMARK,
    ),
    // 比例只在文生视频时必填（且不能是 adaptive），带首尾帧时会被忽略，这里统一要求给出
    requiredParameters = setOf(
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.ASPECT_RATIO,
        MediaGenerationParameter.DURATION,
    ),
    imageRoles = ALL_IMAGE_ROLES,
    videoInput = true,
    framesExcludeReferences = true,
    requiresPrompt = true,
    requiresRemoteInputs = true,
)

private val OPENROUTER_IMAGE = MediaGenerationCapabilities(
    parameters = setOf(
        MediaGenerationParameter.COUNT,
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.ASPECT_RATIO,
        MediaGenerationParameter.SEED,
    ),
    imageRoles = REFERENCE_ONLY,
    requiresPrompt = true,
)

private val OPENROUTER_VIDEO = MediaGenerationCapabilities(
    parameters = setOf(
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.ASPECT_RATIO,
        MediaGenerationParameter.DURATION,
        MediaGenerationParameter.GENERATE_AUDIO,
        MediaGenerationParameter.SEED,
    ),
    imageRoles = ALL_IMAGE_ROLES,
    videoInput = true,
    // 两者同时出现时接口不报错，但只按首尾帧生成，参考素材被忽略
    framesExcludeReferences = true,
    requiresRemoteInputs = true,
)

private val APIMART_IMAGE = MediaGenerationCapabilities(
    parameters = setOf(
        MediaGenerationParameter.COUNT,
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.ASPECT_RATIO,
    ),
    imageRoles = REFERENCE_ONLY,
    requiresPrompt = true,
)

private val APIMART_VIDEO = MediaGenerationCapabilities(
    parameters = setOf(
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.ASPECT_RATIO,
        MediaGenerationParameter.DURATION,
        MediaGenerationParameter.WATERMARK,
    ),
    imageRoles = ALL_IMAGE_ROLES,
    videoInput = true,
    framesExcludeReferences = true,
    requiresPrompt = true,
    requiresRemoteInputs = true,
)

// image_size 必填，取值为 1280x720 / 720x1280 / 960x960；本地首帧由适配器编码成 data URI，无需公网地址
private val SILICONFLOW_VIDEO = MediaGenerationCapabilities(    parameters = setOf(
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.SEED,
    ),
    requiredParameters = setOf(MediaGenerationParameter.RESOLUTION),
    // 图生视频只接受一张输入图，按首帧使用
    imageRoles = setOf(ImageRole.FIRST_FRAME),
    requiresPrompt = true,
)

/**
 * SiliconFlow 上的 MiniMax-H3 是另一套请求字段：`resolution` 是 480p / 768p 档位，画面比例走
 * `ratio`，时长走 `duration`；首帧 / 尾帧通过 `images[].role` 传入，也可以不带图走文生视频。
 */
private val SILICONFLOW_MINIMAX_VIDEO = MediaGenerationCapabilities(
    parameters = setOf(
        MediaGenerationParameter.RESOLUTION,
        MediaGenerationParameter.ASPECT_RATIO,
        MediaGenerationParameter.DURATION,
        MediaGenerationParameter.SEED,
    ),
    imageRoles = setOf(ImageRole.FIRST_FRAME, ImageRole.LAST_FRAME),
    requiresPrompt = true,
)

// SiliconFlow 的模型名带 I2V 标记的是图生视频（依赖首帧），其余视频模型是文生视频（无图片输入）
private fun MediaGenerationModel.isSiliconFlowImageToVideo(): Boolean = modelId.contains("I2V", ignoreCase = true)

/** 模型名形如 `MiniMaxAI/MiniMax-H3`：硅基上走 MiniMax 自己的视频字段。 */
internal fun MediaGenerationModel.isSiliconFlowMiniMaxVideo(): Boolean =
    modelId.substringAfterLast('/').startsWith("MiniMax-H", ignoreCase = true)

/**
 * 模型级能力：供应商静态能力之外，再按模型本身收紧。
 *
 * 供应商级 [capabilities] 描述的是整个接口能接受的请求形态；同一个接口下不同模型的差异
 * （目前是 SiliconFlow 的 I2V / T2V 与 MiniMax-H3）由这里收敛——上层（目录筛选、编辑器参数选项、
 * 运行前校验、适配器内的请求校验）统一消费这一个函数，不再各自用模型 ID 做字符串匹配。
 */
fun MediaGenerationProviderSetting.modelCapabilities(model: MediaGenerationModel): MediaGenerationCapabilities? {
    val base = capabilities(model.kind) ?: return null
    if (this !is MediaGenerationProviderSetting.SiliconFlow || model.kind != MediaKind.VIDEO) return base
    return when {
        model.isSiliconFlowMiniMaxVideo() -> SILICONFLOW_MINIMAX_VIDEO
        model.isSiliconFlowImageToVideo() ->
            base.copy(imageRoles = setOf(ImageRole.FIRST_FRAME), requiredImageInputs = setOf(ImageRole.FIRST_FRAME))
        else -> base.copy(imageRoles = emptySet())
    }
}
