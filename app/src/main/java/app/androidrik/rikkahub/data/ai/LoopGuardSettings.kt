package app.androidrik.rikkahub.data.ai

import app.androidrik.rikkahub.data.datastore.Settings

/** 主会话与子代理共用；每次工具调用前读取，设置修改无需重建会话。 */
fun Settings.loopGuardConfiguration(): ToolCallLoopGuard.Configuration {
    val (window, defaultSuccess, defaultFailure) = parseLoopGuardSensitivity(loopGuardSensitivity).guardThresholds()
    val success = loopGuardRepeatLimit.coerceIn(0, ToolCallLoopGuard.MAX_REPEAT_LIMIT)
        .takeIf { it > 0 } ?: defaultSuccess
    val failure = loopGuardFailureRepeatLimit.coerceIn(0, ToolCallLoopGuard.MAX_REPEAT_LIMIT)
        .takeIf { it > 0 } ?: defaultFailure
    return ToolCallLoopGuard.Configuration(
        enabled = loopGuardEnabled,
        // 失败是在执行后标记的，第 failure + 1 次请求才会被拦，因此多留一个位置。
        windowSize = maxOf(window, success, failure + 1),
        successThreshold = success,
        failureThreshold = failure,
    )
}
