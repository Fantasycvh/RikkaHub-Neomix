package app.androidrik.rikkahub.ui.pages.setting.search

/**
 * 搜索关键词纯数据表（SPEC IA-RoundA §6.3 / §6.5：仅编译期常量别名，不含任何界面文案或用户数据）。
 *
 * 本文件是 `ui/pages/setting` 内唯一集中存放中文关键词字面量的纯数据文件（按 scripts/hardcoded_zh_exceptions.json
 * `gate_exempt` 的“搜索关键词表”用途豁免）。页面与 section `SettingItemSpec` 通过 `SettingSearchKeywordData.XXX`
 * 或纯英文/拼音字面量引用，避免在各页面散落硬编码中文关键词。
 */
object SettingSearchKeywordData {

    val KW_MEMORY_CONSOLIDATION_BUDGET_SECTION: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget", "预算")

    val KW_MEMORY_INJECT_BUDGET: List<String> = listOf("记忆预算", "记忆注入", "token", "memory budget")

    val KW_MEMORY_BUDGET_AUTO_MAX_STEPS: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")

    val KW_MEMORY_BUDGET_MANUAL_MAX_STEPS: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")

    val KW_MEMORY_BUDGET_TRANSCRIPT_TOKENS: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")

    val KW_MEMORY_BUDGET_LIBRARY_TOKENS: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")

    val KW_MEMORY_BUDGET_MANUAL_INPUT_PERCENT: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")

    val KW_MEMORY_BUDGET_MANUAL_MAX_WINDOW: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")

    val KW_MEMORY_BUDGET_AUTO_MIN_INTERVAL: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")

    val KW_MEMORY_BUDGET_FILE_PAGE_SIZE: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")

    val KW_MEMORY_BUDGET_FILE_MAX_PROPOSALS: List<String> = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")

    val KW_MEMORY_TRIGGER_MODE: List<String> = listOf("记忆", "记忆整理", "触发", "做梦", "整理", "memory", "trigger", "consolidation", "zhenli", "jiyi")
    val KW_TOOLS_ENABLE_AUTO_APPROVAL: List<String> = listOf("自动审批", "工具审批", "免审批", "权限", "审批", "tool auto approval", "auto approve", "yonghu", "shenpi")
    val KW_MODEL_CHAT_MODEL: List<String> = listOf("对话模型", "主模型", "聊天模型", "chat model", "llm")
    val KW_MODEL_FALLBACK_CHAT_MODEL: List<String> = listOf("备用模型", "兜底模型", "fallback", "backup model")
    val KW_MODEL_FAST_MODEL: List<String> = listOf("快速模型", "快模型", "fast model")
    val KW_MODEL_AUTO_COMPRESS_ENABLED: List<String> = listOf("自动压缩", "压缩上下文", "auto compress", "compaction", "yasuo")
    val KW_MODEL_ENABLE_AUTO_TITLE: List<String> = listOf("自动标题", "标题生成", "auto title", "biaoti")
    val KW_MODEL_TITLE_MODEL: List<String> = listOf("标题模型", "总结模型", "title model")
    val KW_MODEL_TITLE_PROMPT: List<String> = listOf("标题提示词", "标题生成提示词", "title prompt")
    val KW_MODEL_ENABLE_SUGGESTION: List<String> = listOf("聊天建议", "回复建议", "建议", "suggestion", "jianyi")
    val KW_MODEL_SUGGESTION_MODEL: List<String> = listOf("建议模型", "聊天建议模型", "suggestion model")
    val KW_MODEL_SUGGESTION_PROMPT: List<String> = listOf("建议提示词", "聊天建议提示词", "suggestion prompt")
    val KW_MODEL_TRANSLATE_MODEL: List<String> = listOf("翻译模型", "translate model", "fanyi")
    val KW_MODEL_TRANSLATE_THINKING_BUDGET: List<String> = listOf("翻译推理", "翻译思考", "thinking budget", "推理强度", "reasoning")
    val KW_MODEL_TRANSLATE_PROMPT: List<String> = listOf("翻译提示词", "translation prompt")
    val KW_MODEL_OCR_MODEL: List<String> = listOf("OCR 模型", "识别模型", "ocr model", "shibie")
    val KW_MODEL_OCR_BACKEND: List<String> = listOf("ocr", "文字识别", "deepseek ocr", "ocr 后端", "OCR", "DeepSeek")
    val KW_MODEL_OCR_DEEPSEEK_PURPOSE: List<String> = listOf("识别模式", "OCR 模式", "识别用途", "purpose", "layout")
    val KW_MODEL_OCR_DEEPSEEK_INCLUDE_LAYOUT: List<String> = listOf("版面坐标", "包含版面", "layout", "坐标")
    val KW_MODEL_OCR_DEEPSEEK_PROVIDER: List<String> = listOf("OCR 提供商", "DeepSeek 提供商", "provider", "服务提供商")
    val KW_MODEL_OCR_DEEPSEEK_BASE_URL: List<String> = listOf("OCR 地址", "base url", "接口地址", "请求地址")
    val KW_MODEL_OCR_DEEPSEEK_MAX_PAGES: List<String> = listOf("OCR 页数", "最大页数", "页数上限", "max pages")
    val KW_MODEL_OCR_PROMPT: List<String> = listOf("OCR 提示词", "识别提示词", "ocr prompt")
    val KW_MODEL_COMPRESS_MODEL: List<String> = listOf("压缩模型", "总结模型", "compress model", "上下文压缩模型")
    val KW_MODEL_COMPRESS_PROMPT: List<String> = listOf("压缩提示词", "摘要提示词", "compress prompt", "checkpoint")
    val KW_MODEL_COMPRESS_THRESHOLD: List<String> = listOf("压缩阈值", "触发阈值", "threshold", "自动压缩阈值")
    val KW_MODEL_AUTO_COMPRESS_RETAIN: List<String> = listOf("保留比例", "保留百分比", "retain", "压缩保留")
    val KW_MODEL_AUTO_COMPRESS_TARGET: List<String> = listOf("摘要目标", "目标 token", "target tokens", "摘要字数")
    val KW_MODEL_CONTEXT_IMAGE_LIMIT: List<String> = listOf("上下文图片", "图片数量", "图片保留", "context images", "image limit")
    val KW_MODEL_CONTEXT_LENGTH_OVERRIDE: List<String> = listOf("上下文长度", "上下文窗口", "context length", "context window", "token")
    val KW_MODEL_PRUNE_COMPRESSED_PREFIX: List<String> = listOf("删除已压缩", "清理压缩历史", "prune", "不可逆", "历史前缀")
    val KW_MODEL_RETRY_ENABLED: List<String> = listOf("失败重试", "自动重试", "retry", "chongshi", "请求重试")
    val KW_MODEL_RETRY_DELAYS: List<String> = listOf("重试间隔", "重试延迟", "retry delays", "间隔秒数")
    val KW_MODEL_RETRY_KEEP_PARTIAL: List<String> = listOf("保留半截", "保留部分回复", "keep partial", "断流保留")
    val KW_MODEL_RETRY_AFTER_PARTIAL: List<String> = listOf("半截后重试", "部分回复重试", "after partial", "断流重试")
    val KW_MODEL_RETRY_PARTIAL_MIN_CHARS: List<String> = listOf("半截字数", "最小字数", "partial chars", "字数阈值")
    val KW_MODEL_RETRY_FIRST_CHUNK_TIMEOUT: List<String> = listOf("超时", "首段", "断流", "续写次数", "等待", "timeout", "continuation", "首段等待", "首包超时")
    val KW_MODEL_RETRY_STREAM_IDLE_TIMEOUT: List<String> = listOf("超时", "断流", "等待", "timeout", "流中等待", "空闲超时", "stream idle")
    val KW_MODEL_RETRY_AUTO_CONTINUE_INCOMPLETE: List<String> = listOf("断流续写", "不完整续写", "自动续写", "continue incomplete")
    val KW_MODEL_RETRY_AUTO_CONTINUE_LENGTH: List<String> = listOf("撞输出上限", "输出上限", "自动续写", "续写上限", "output limit", "auto continue")
    val KW_MODEL_RETRY_MAX_AUTO_CONTINUATIONS: List<String> = listOf("续写次数", "次数上限", "续写上限", "max continuations")
    val KW_MODEL_PURE_REQUEST: List<String> = listOf("请求兼容性", "保留工具", "酒馆模式", "角色扮演", "clean requests", "keep tools", "纯净请求")
    val KW_MODEL_PURE_REQUEST_KEEP_TOOLS: List<String> = listOf("保留工具", "纯净请求工具", "keep tools", "工具定义")
    val KW_TYPOGRAPHY_MODEL_PICKER_CARD_SCALE: List<String> = listOf("卡片大小", "模型卡片", "选择模型卡片", "card size", "card scale", "模型选择卡片大小")
    val KW_TYPOGRAPHY_MODEL_MANAGE_CARD_SCALE: List<String> = listOf("卡片大小", "模型卡片", "管理页卡片", "card size", "card scale", "模型管理卡片大小")
    val KW_TYPOGRAPHY_MODEL_ADD_CARD_SCALE: List<String> = listOf("卡片大小", "模型卡片", "添加模型卡片", "card size", "card scale", "添加模型卡片大小")
    val KW_TYPOGRAPHY_PROVIDER_CARD_SCALE: List<String> = listOf("卡片大小", "提供商卡片", "服务商卡片", "card size", "card scale", "提供商列表卡片大小")
}
