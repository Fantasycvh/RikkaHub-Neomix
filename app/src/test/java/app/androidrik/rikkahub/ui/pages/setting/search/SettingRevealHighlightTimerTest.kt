package app.androidrik.rikkahub.ui.pages.setting.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC IA-RoundA §6.6 / §6.7 回归守护：
 * `complete(token)` 清空 `pending` 会改变 `LaunchedEffect(pending?.token, ...)` 的 key 并取消其协程；
 * 1200ms 高亮计时必须在独立的 `LaunchedEffect(highlightTimerToken)` 中执行，否则高亮永不消退（真机实测复现）。
 */
class SettingRevealHighlightTimerTest {

    private fun hostSource(): String {
        val rel = "app/androidrik/rikkahub/ui/pages/setting/search/SettingRevealHost.kt"
        val file = listOf(File("src/main/java/$rel"), File("app/src/main/java/$rel")).firstOrNull { it.isFile }
            ?: error("Missing $rel")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `highlight timer lives in separate effect so complete token cannot cancel the 1200ms reset`() {
        val src = hostSource()

        val requestEffectStart = src.indexOf("LaunchedEffect(pending?.token, spec.route)")
        assertTrue(requestEffectStart >= 0)
        val timerEffectStart = src.indexOf("LaunchedEffect(highlightTimerToken)")
        assertTrue(timerEffectStart > requestEffectStart)

        val requestBlock = src.substring(requestEffectStart, timerEffectStart)
        assertTrue("request block must complete token", requestBlock.contains("channel.complete(request.token)"))

        val timerBlock = src.substring(timerEffectStart, src.indexOf("val highlightedState =", timerEffectStart))
        assertEquals(1, src.split("delay(REVEAL_HIGHLIGHT_DURATION_MS)").size - 1)
        assertTrue("1200ms delay must live exclusively in highlightTimerToken effect", timerBlock.contains("delay(REVEAL_HIGHLIGHT_DURATION_MS)"))
        assertTrue(timerBlock.contains("highlightedAnchor = null"))
        assertFalse("timer block must not complete request tokens itself", timerBlock.contains("channel.complete"))
        assertTrue("timer token must be assigned before complete", src.indexOf("highlightTimerToken = request.token") < src.indexOf("channel.complete(request.token)"))
    }
}
