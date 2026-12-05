package app.androidrik.ai.registry

import app.androidrik.ai.provider.Modality
import app.androidrik.ai.provider.ModelAbility

fun interface ModelData<T> {
    fun getData(modelId: String): T
}

object ModelRegistry {
    private val GPT4O = defineModel {
        tokens("gpt", "4", "o")
        visionInput()
        toolAbility()
    }

    private val GPT_4_1 = defineModel {
        tokens("gpt", "4", "1")
        visionInput()
        toolAbility()
    }

    val OPENAI_O_MODELS = defineModel {
        tokens(tokenRegex("^o$"), tokenRegex("^\\d+$"))
        visionInput()
        toolReasoningAbility()
    }

    private val GPT_OSS = defineModel {
        tokens("gpt", "oss")
        toolReasoningAbility()
    }

    val GPT_5 = defineModel {
        tokens("gpt", "5")
        notTokens("gpt", "5", ".")
        notTokens("gpt", "5", "chat")
        visionInput()
        toolReasoningAbility()
    }

    private val GPT_5_1 = defineModel {
        tokens("gpt", "5", "1")
        visionInput()
        toolReasoningAbility()
    }

    private val GPT_5_2 = defineModel {
        tokens("gpt", "5", "2")
        visionInput()
        toolReasoningAbility()
    }

    private val GPT_5_3 = defineModel {
        tokens("gpt", "5", "3")
        visionInput()
        toolAbility()
    }

    private val GPT_5_4 = defineModel {
        tokens("gpt", "5", "4")
        visionInput()
        toolReasoningAbility()
    }

    private val GPT_5_4_MINI = defineModel {
        tokens("gpt", "5", "4", "mini")
        visionInput()
        toolReasoningAbility()
    }

    private val GPT_5_4_NANO = defineModel {
        tokens("gpt", "5", "4", "nano")
        visionInput()
        toolReasoningAbility()
    }

    private val GPT_5_5 = defineModel {
        tokens("gpt", "5", "5")
        visionInput()
        toolReasoningAbility()
    }

    private val GPT_5_6 = defineModel {
        tokens("gpt", "5", "6")
        visionInput()
        toolReasoningAbility()
    }

    private val GPT_6 = defineModel {
        tokens("gpt", "6")
        visionInput()
        toolReasoningAbility()
    }

    private val GEMINI_20_FLASH = defineModel {
        tokens("gemini", "2", "0", "flash")
        visionInput()
        toolAbility()
    }

    val GEMINI_2_5_FLASH = defineModel {
        tokens("gemini", "2", "5", "flash")
        notTokens("image")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_2_5_PRO = defineModel {
        tokens("gemini", "2", "5", "pro")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_2_5_IMAGE = defineModel {
        tokens("gemini", "2", "5", "flash", "image")
        visionInput()
        imageOutput()
    }

    val GEMINI_3_PRO_IMAGE = defineModel {
        tokens("gemini", "3", "pro", "image")
        visionInput()
        imageOutput()
    }

    val GEMINI_NANO_BANANA = defineModel {
        tokens("nano", "banana")
        visionInput()
        imageOutput()
    }

    val GEMINI_3_PRO = defineModel {
        tokens("gemini", "3", "pro")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_3_FLASH = defineModel {
        tokens("gemini", "3", "flash")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_3_1_PRO_PREVIEW = defineModel {
        tokens("gemini", "3", "1", "pro", "preview")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_3_1_PRO_PREVIEW_CUSTOMTOOLS = defineModel {
        tokens("gemini", "3", "1", "pro", "preview", "customtools")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_3_1_FLASH_IMAGE = defineModel {
        tokens("gemini", "3", "1", "flash", "image")
        visionInput()
        imageOutput()
        reasoningAbility()
    }

    val GEMINI_3_5 = defineModel {
        tokens("gemini", "3", "5")
        visionInput()
        toolReasoningAbility()
    }

    /**
     * Gemini 4（上游 `3a9ae690`）：推理参数与 3 系列同走 `thinkingLevel`，见 GoogleProvider。
     *
     * **刻意用泛化的代际写法 `tokens("gemini", "4")`**（而不是像 3 系列那样枚举 `pro`/`flash`）：
     * 一条就覆盖 4 系列任意命名——`gemini-4-pro`、`gemini-4.5-flash`、`gemini-4-flash-lite`、
     * 带日期后缀的各种 id 都命中（token 是子序列匹配）。**新代际照这个形状加一条即可**。
     * 3 系列仍枚举式是因为它是在泛化写法成为惯例之前定的、且**已冻结**（不会有下一个 3.x id），
     * 所以不必回头补泛化条目——别把它当成遗漏去「修」。
     *
     * 这条泛化写法成立的前提是** id 里带代际数字**：像 `gemini-omni-flash-preview` 这种不带数字的
     * 命名族（官方文档里已有这类名字）不会被兜住，仍需在注册表**点名一条**。
     */
    val GEMINI_4 = defineModel {
        tokens("gemini", "4")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_4_HYDROGEN = defineModel {
        tokens("gemini", "4", "hydrogen")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_4_NEON = defineModel {
        tokens("gemini", "4", "neon")
        visionInput()
        toolReasoningAbility()
    }

    /**
     * 支持 `thinkingLevel = "xhigh"` 的 Gemini 模型族（官方支持表仅 Hydrogen / Neon 支持 xhigh；
     * Gemini 3 系列与 Gemini 4 Carbon / Argon 等其余模型最高仅支持 high）。
     */
    val GEMINI_XHIGH_SERIES = defineGroup {
        add(GEMINI_4_HYDROGEN, GEMINI_4_NEON)
    }

    val GEMINI_FLASH_LATEST = defineModel {
        exact("gemini-flash-latest")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_PRO_LATEST = defineModel {
        exact("gemini-pro-latest")
        visionInput()
        toolReasoningAbility()
    }

    val GEMINI_LATEST = defineGroup {
        add(GEMINI_FLASH_LATEST, GEMINI_PRO_LATEST)
    }

    val GEMINI_3_SERIES = defineGroup {
        add(GEMINI_3_PRO, GEMINI_3_FLASH, GEMINI_3_1_PRO_PREVIEW, GEMINI_3_1_PRO_PREVIEW_CUSTOMTOOLS, GEMINI_3_5)
    }

    val GEMINI_SERIES = defineGroup {
        add(GEMINI_20_FLASH, GEMINI_2_5_FLASH, GEMINI_2_5_PRO, GEMINI_3_SERIES, GEMINI_4, GEMINI_LATEST)
    }

    private val CLAUDE_SONNET_3_5 = defineModel {
        tokens("claude", "3", "5", "sonnet")
        visionInput()
        toolReasoningAbility()
    }

    private val CLAUDE_SONNET_3_7 = defineModel {
        tokens("claude", "3", "7", "sonnet")
        visionInput()
        toolReasoningAbility()
    }

    private val CLAUDE_4 = defineModel {
        tokens("claude", "4")
        visionInput()
        toolReasoningAbility()
    }

    val CLAUDE_4_5 = defineModel {
        tokens("claude", "4", "5")
        visionInput()
        toolReasoningAbility()
    }

    private val CLAUDE_SONNET_4_6 = defineModel {
        tokens("claude", "sonnet", "4", "6")
        visionInput()
        toolReasoningAbility()
    }

    private val CLAUDE_OPUS_4_6 = defineModel {
        tokens("claude", "opus", "4", "6")
        visionInput()
        toolReasoningAbility()
    }

    private val CLAUDE_OPUS_4_7 = defineModel {
        tokens("claude", "opus", "4", "7")
        visionInput()
        toolReasoningAbility()
    }

    private val CLAUDE_OPUS_4_8 = defineModel {
        tokens("claude", "opus", "4", "8")
        visionInput()
        toolReasoningAbility()
    }

    /**
     * Claude 5 / 5.5（上游 `aa487c8c` 的 5 与 `3443dd45` 的 5.5；fork 此前漏吸收 5 这一批）。
     *
     * `notTokens("claude", …, "4")` 是关键：`claude-sonnet-4-5` 这类 id 同时含 `sonnet` 与 `5`，
     * 不排除 4 代就会被判成 5 代、凭空多出 1M 上下文。
     */
    private val CLAUDE_SONNET_5 = defineModel {
        tokens("claude", "sonnet", "5")
        notTokens("claude", "sonnet", "4")
        visionInput()
        toolReasoningAbility()
        contextLength(1.m)
    }

    private val CLAUDE_OPUS_5 = defineModel {
        tokens("claude", "opus", "5")
        notTokens("claude", "opus", "4")
        visionInput()
        toolReasoningAbility()
        contextLength(1.m)
    }

    private val CLAUDE_SONNET_5_5 = defineModel {
        tokens("claude", "sonnet", "5", "5")
        notTokens("claude", "sonnet", "4")
        visionInput()
        toolReasoningAbility()
        contextLength(1.m)
    }

    private val CLAUDE_OPUS_5_5 = defineModel {
        tokens("claude", "opus", "5", "5")
        notTokens("claude", "opus", "4")
        visionInput()
        toolReasoningAbility()
        contextLength(1.m)
    }

    val CLAUDE_SERIES = defineGroup {
        add(
            CLAUDE_SONNET_3_5,
            CLAUDE_SONNET_3_7,
            CLAUDE_4,
            CLAUDE_4_5,
            CLAUDE_SONNET_4_6,
            CLAUDE_OPUS_4_6,
            CLAUDE_OPUS_4_7,
            CLAUDE_OPUS_4_8,
            CLAUDE_SONNET_5,
            CLAUDE_OPUS_5,
            CLAUDE_SONNET_5_5,
            CLAUDE_OPUS_5_5
        )
    }

    private val DEEPSEEK_V3_MODEL = defineModel {
        tokens("deepseek", "v", "3")
        toolAbility()
    }

    private val DEEPSEEK_CHAT = defineModel {
        tokens("deepseek", "chat")
        toolAbility()
    }

    private val DEEPSEEK_V3 = defineGroup {
        add(DEEPSEEK_V3_MODEL, DEEPSEEK_CHAT)
    }

    private val DEEPSEEK_R1_MODEL = defineModel {
        tokens("deepseek", "r", "1")
        toolReasoningAbility()
    }

    private val DEEPSEEK_REASONER = defineModel {
        tokens("deepseek", "reasoner")
        toolReasoningAbility()
    }

    // 对齐上游 46cacf23：裸 deepseek-flash（无版本前缀 id）
    private val DEEPSEEK_FLASH = defineModel {
        tokens("deepseek", "flash")
        visionInput()
        toolReasoningAbility()
    }

    private val DEEPSEEK_V4_FLASH = defineModel {
        tokens("deepseek", "v", "4", "flash")
        toolReasoningAbility()
    }

    private val DEEPSEEK_V4_1_FLASH = defineModel {
        tokens("deepseek", "v", "4", "1", "flash")
        visionInput()
        toolReasoningAbility()
        contextLength(1.m)
    }

    /** 上游 `f167a855`（fork 此前漏吸收）：同名视觉版，token 更长 ⇒ 优先于 DEEPSEEK_V4_FLASH 取胜 */
    private val DEEPSEEK_V4_FLASH_VISION_EXP = defineModel {
        tokens("deepseek", "v", "4", "flash", "vision", "exp")
        visionInput()
        toolReasoningAbility()
    }

    private val DEEPSEEK_V4_PRO = defineModel {
        tokens("deepseek", "v", "4", "pro")
        toolReasoningAbility()
    }

    private val DEEPSEEK_R1 = defineGroup {
        add(DEEPSEEK_R1_MODEL, DEEPSEEK_REASONER)
    }

    private val DEEPSEEK_V3_1 = defineModel {
        tokens("deepseek", "v", "3", "1")
        toolReasoningAbility()
    }

    private val DEEPSEEK_V3_2 = defineModel {
        tokens("deepseek", "v", "3", "2")
        toolReasoningAbility()
    }

    private val QWEN_3 = defineModel {
        tokens("qwen", "3")
        toolReasoningAbility()
    }

    private val QWEN_3_VL = defineModel {
        tokens("qwen", "3", "vl")
        visionInput()
        toolReasoningAbility()
    }

    private val QWEN_3_5 = defineModel {
        tokens("qwen", "3", "5")
        visionInput()
        toolReasoningAbility()
    }

    private val QWEN_3_6 = defineModel {
        tokens("qwen", "3", "6")
        visionInput()
        toolReasoningAbility()
    }

    private val QWEN_3_7 = defineModel {
        tokens("qwen", "3", "7")
        visionInput()
        toolReasoningAbility()
    }

    // 注册 Qwen 3.8（对齐上游 0826a3b9）
    private val QWEN_3_8 = defineModel {
        tokens("qwen", "3", "8")
        visionInput()
        toolReasoningAbility()
    }

    private val QWEN_3_5_MAX = defineModel {
        tokens("qwen", "3", "5", "max")
        toolReasoningAbility()
    }

    private val QWEN_3_6_MAX = defineModel {
        tokens("qwen", "3", "6", "max")
        toolReasoningAbility()
    }

    private val QWEN_3_7_MAX = defineModel {
        tokens("qwen", "3", "7", "max")
        toolReasoningAbility()
    }

    private val QWEN_3_8_MAX = defineModel {
        tokens("qwen", "3", "8", "max")
        toolReasoningAbility()
    }

    private val DOUBAO_1_6 = defineModel {
        tokens("doubao", "1", "6")
        visionInput()
        toolReasoningAbility()
    }

    private val DOUBAO_1_8 = defineModel {
        tokens("doubao", "1", "8")
        visionInput()
        toolReasoningAbility()
    }

    private val DOUBAO_2_0 = defineModel {
        tokens("doubao", "2", "0")
        visionInput()
        toolReasoningAbility()
    }

    private val DOUBAO_2_1 = defineModel {
        tokens("doubao", "2", "1")
        visionInput()
        toolReasoningAbility()
    }

    private val GROK_4 = defineModel {
        tokens("grok", "4")
        visionInput()
        toolReasoningAbility()
    }

    private val KIMI_K2 = defineModel {
        tokens("kimi", "k", "2")
        toolReasoningAbility()
    }

    val KIMI_K2_5 = defineModel {
        tokens("kimi", "k", "2", "5")
        visionInput()
        toolReasoningAbility()
    }

    val KIMI_K2_6 = defineModel {
        tokens("kimi", "k", "2", "6")
        visionInput()
        toolReasoningAbility()
    }

    val KIMI_K3 = defineModel {
        tokens("kimi", "k", "3")
        visionInput()
        toolReasoningAbility()
    }

    // 兼容不带 kimi 前缀的裸 id "k3"
    val KIMI_K3_ALIAS = defineModel {
        exact("k3")
        visionInput()
        toolReasoningAbility()
    }

    private val STEP_3 = defineModel {
        tokens("step", "3")
        visionInput()
        toolReasoningAbility()
    }

    private val STEP_3_7_FLASH = defineModel {
        tokens("step", "3", "7", "flash")
        visionInput()
        toolReasoningAbility()
    }

    /** 上游 `c3d6867c`（fork 此前漏吸收） */
    private val STEP_5 = defineModel {
        tokens("step", "5")
        visionInput()
        toolReasoningAbility()
    }

    private val INTERN_S1 = defineModel {
        tokens("intern", "s", "1")
        visionInput()
        toolReasoningAbility()
    }

    private val GLM_4_5 = defineModel {
        tokens("glm", "4", "5")
        toolReasoningAbility()
    }

    private val GLM_4_6 = defineModel {
        tokens("glm", "4", "6")
        toolReasoningAbility()
    }

    private val GLM_4_7 = defineModel {
        tokens("glm", "4", "7")
        toolReasoningAbility()
    }

    private val GLM_5 = defineModel {
        tokens("glm", "5")
        toolReasoningAbility()
    }

    private val GLM_5_1 = defineModel {
        tokens("glm", "5", "1")
        toolReasoningAbility()
    }

    private val GLM_5_2 = defineModel {
        tokens("glm", "5", "2")
        toolReasoningAbility()
    }

    // 注册 GLM 5.3 / 5.3 Flash（对齐上游 5b58c957）
    private val GLM_5_3 = defineModel {
        tokens("glm", "5", "3")
        toolReasoningAbility()
    }

    private val GLM_5_3_FLASH = defineModel {
        tokens("glm", "5", "3", "flash")
        visionInput()
        toolReasoningAbility()
    }

    private val MINIMAX_M2 = defineModel {
        tokens("minimax", "m", "2")
        toolReasoningAbility()
    }

    private val MINIMAX_M2_5 = defineModel {
        tokens("minimax", "m", "2", "5")
        toolReasoningAbility()
    }

    private val MINIMAX_M2_7 = defineModel {
        tokens("minimax", "m", "2", "7")
        toolReasoningAbility()
    }

    private val MINIMAX_M3 = defineModel {
        tokens("minimax", "m", "3")
        visionInput()
        toolReasoningAbility()
    }

    private val XIAOMI_MIMO_V2 = defineModel {
        tokens("mimo", "v", "2")
        toolReasoningAbility()
    }

    private val XIAOMI_MIMO_V2_PRO = defineModel {
        tokens("mimo", "v", "2", "pro")
        toolReasoningAbility()
    }

    private val XIAOMI_MIMO_V2_5 = defineModel {
        tokens("mimo", "v", "2", "5")
        visionInput()
        toolReasoningAbility()
    }

    private val XIAOMI_MIMO_V2_5_PRO = defineModel {
        tokens("mimo", "v", "2", "5", "pro")
        toolReasoningAbility()
    }

    /** 上游 `068103dd`（fork 此前漏吸收） */
    private val XIAOMI_MIMO_V2_6 = defineModel {
        tokens("mimo", "v", "2", "6")
        visionInput()
        toolReasoningAbility()
    }

    private val XIAOMI_MIMO_V3 = defineModel {
        tokens("mimo", "v", "3")
        visionInput()
        toolReasoningAbility()
    }

    private val XIAOMI_MIMO_V3_PRO = defineModel {
        tokens("mimo", "v", "3", "pro")
        visionInput()
        toolReasoningAbility()
    }

    private val HY3 = defineModel {
        tokens("hy", "3")
        toolReasoningAbility()
    }

    // 注册 HY4（对齐上游 86c85236 + 5b890d22 移除 vision）
    private val HY4 = defineModel {
        tokens("hy", "4")
        toolReasoningAbility()
    }

    private val LONGCAT_2 = defineModel {
        tokens("longcat", "2", "0")
        toolReasoningAbility()
    }

    val QWEN_MT = defineModel {
        tokens("qwen", "mt")
    }

    /** 上游 `04d6c4ea`（fork 此前漏吸收；同名提交还把 `muse` 加进 Meta 图标匹配） */
    private val MUSE_SPARK = defineModel {
        tokens("muse", "spark")
        visionInput()
        toolReasoningAbility()
    }

    private val MUSE_GLIMMER = defineModel {
        tokens("muse", "glimmer")
        visionInput()
        toolReasoningAbility()
    }

    private val ALL_MODELS = listOf(
        GPT4O,
        GPT_4_1,
        OPENAI_O_MODELS,
        GPT_OSS,
        GPT_5,
        GPT_5_1,
        GPT_5_2,
        GPT_5_3,
        GPT_5_4,
        GPT_5_4_MINI,
        GPT_5_4_NANO,
        GPT_5_5,
        GPT_5_6,
        GPT_6,
        GEMINI_20_FLASH,
        GEMINI_2_5_FLASH,
        GEMINI_2_5_PRO,
        GEMINI_2_5_IMAGE,
        GEMINI_3_PRO_IMAGE,
        GEMINI_NANO_BANANA,
        GEMINI_3_PRO,
        GEMINI_3_FLASH,
        GEMINI_3_1_PRO_PREVIEW,
        GEMINI_3_1_PRO_PREVIEW_CUSTOMTOOLS,
        GEMINI_3_1_FLASH_IMAGE,
        GEMINI_3_5,
        GEMINI_4,
        GEMINI_FLASH_LATEST,
        GEMINI_PRO_LATEST,
        CLAUDE_SONNET_3_5,
        CLAUDE_SONNET_3_7,
        CLAUDE_4,
        CLAUDE_4_5,
        CLAUDE_SONNET_4_6,
        CLAUDE_OPUS_4_6,
        CLAUDE_OPUS_4_7,
        CLAUDE_OPUS_4_8,
        CLAUDE_SONNET_5,
        CLAUDE_OPUS_5,
        CLAUDE_SONNET_5_5,
        CLAUDE_OPUS_5_5,
        DEEPSEEK_V3_MODEL,
        DEEPSEEK_CHAT,
        DEEPSEEK_R1_MODEL,
        DEEPSEEK_REASONER,
        DEEPSEEK_FLASH,
        DEEPSEEK_V4_FLASH,
        DEEPSEEK_V4_FLASH_VISION_EXP,
        DEEPSEEK_V4_1_FLASH,
        DEEPSEEK_V4_PRO,
        DEEPSEEK_V3_1,
        DEEPSEEK_V3_2,
        QWEN_3,
        QWEN_3_VL,
        QWEN_3_5,
        QWEN_3_6,
        QWEN_3_7,
        QWEN_3_8,
        QWEN_3_5_MAX,
        QWEN_3_6_MAX,
        QWEN_3_7_MAX,
        QWEN_3_8_MAX,
        DOUBAO_1_6,
        DOUBAO_1_8,
        DOUBAO_2_0,
        DOUBAO_2_1,
        GROK_4,
        KIMI_K2,
        KIMI_K2_5,
        KIMI_K2_6,
        KIMI_K3,
        KIMI_K3_ALIAS,
        STEP_3,
        STEP_3_7_FLASH,
        STEP_5,
        INTERN_S1,
        GLM_4_5,
        GLM_4_6,
        GLM_4_7,
        GLM_5,
        GLM_5_1,
        GLM_5_2,
        GLM_5_3,
        GLM_5_3_FLASH,
        MINIMAX_M2,
        MINIMAX_M2_5,
        MINIMAX_M2_7,
        MINIMAX_M3,
        XIAOMI_MIMO_V2,
        XIAOMI_MIMO_V2_PRO,
        XIAOMI_MIMO_V2_5,
        XIAOMI_MIMO_V2_5_PRO,
        XIAOMI_MIMO_V2_6,
        XIAOMI_MIMO_V3,
        XIAOMI_MIMO_V3_PRO,
        HY3,
        HY4,
        LONGCAT_2,
        MUSE_SPARK,
        MUSE_GLIMMER,
        QWEN_MT
    )

    @Volatile
    private var catalog: ModelsDevCatalog? = null

    /** 安装 models.dev 数据：查得到的模型以它为准，查不到的再走上面的 token 规则 */
    fun installCatalog(catalog: ModelsDevCatalog?) {
        this.catalog = catalog
    }

    val MODEL_INPUT_MODALITIES = ModelData { modelId ->
        val info = catalog?.find(modelId)
        if (info != null) {
            sortModalities(info.inputModalities)
        } else {
            resolveModalities(modelId) { it.inputModalities }
        }
    }

    val MODEL_OUTPUT_MODALITIES = ModelData { modelId ->
        val info = catalog?.find(modelId)
        if (info != null) {
            sortModalities(info.outputModalities)
        } else {
            resolveModalities(modelId) { it.outputModalities }
        }
    }

    val MODEL_ABILITIES = ModelData { modelId ->
        val abilities = catalog?.find(modelId)?.abilities
            ?: resolveModels(modelId)
                .flatMap { it.abilities }
                .toSet()
        buildList {
            if (ModelAbility.TOOL in abilities) add(ModelAbility.TOOL)
            if (ModelAbility.REASONING in abilities) add(ModelAbility.REASONING)
        }
    }

    /**
     * 注册表声明的上下文长度（未声明 = null）。与上游同名访问器一致。
     *
     * fork 此前只写了 `contextLength(...)` 声明却没有读取口（如 DeepSeek V4 全系），
     * 于是那些值既用不上也测不了；补上后「5 代 1M / 4 代不误判」这类声明才有断言可钉。
     */
    val MODEL_CONTEXT_LENGTH = ModelData { modelId ->
        catalog?.find(modelId)?.contextLength
            ?: resolveModels(modelId).firstNotNullOfOrNull { it.contextLength }
    }

    private fun resolveModels(modelId: String): List<ModelDefinition> {
        val tokens = tokenize(modelId)
        var bestScore: Int? = null
        val matches = mutableListOf<ModelDefinition>()
        for (model in ALL_MODELS) {
            val score = model.matchScore(modelId, tokens) ?: continue
            when {
                bestScore == null || score > bestScore -> {
                    bestScore = score
                    matches.clear()
                    matches.add(model)
                }

                score == bestScore -> matches.add(model)
            }
        }
        return matches
    }

    private fun resolveModalities(
        modelId: String,
        selector: (ModelDefinition) -> Set<Modality>
    ): List<Modality> {
        val modalities = resolveModels(modelId)
            .flatMap { selector(it) }
            .toSet()
        return sortModalities(modalities)
    }

    private fun sortModalities(modalities: Set<Modality>): List<Modality> {
        return if (modalities.isEmpty()) {
            listOf(Modality.TEXT)
        } else {
            listOf(Modality.TEXT, Modality.IMAGE).filter { it in modalities }
        }
    }

    private fun ModelDefinitionBuilder.visionInput() {
        input(Modality.TEXT, Modality.IMAGE)
    }

    private fun ModelDefinitionBuilder.imageOutput() {
        output(Modality.TEXT, Modality.IMAGE)
    }

    private fun ModelDefinitionBuilder.toolAbility() {
        ability(ModelAbility.TOOL)
    }

    private fun ModelDefinitionBuilder.reasoningAbility() {
        ability(ModelAbility.REASONING)
    }

    private fun ModelDefinitionBuilder.toolReasoningAbility() {
        ability(ModelAbility.TOOL, ModelAbility.REASONING)
    }

    private val Int.k: Int get() = this * 1_000
    private val Int.m: Int get() = this * 1_000_000
}
