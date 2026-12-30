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
}
