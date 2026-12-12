package app.androidrik.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/**
 * `toLocalString(includeYear = false)` 的月日格式契约（纯函数，无需 Android）。
 *
 * 生产路径的格式串来自 `DateFormat.getBestDateTimePattern(locale, "MMMd")`，单测里把这个值
 * 按各语言的 CLDR 结果显式传入。钉住的是：先后、分隔符与后缀完全由格式串决定，
 * 调用方不再手动拼接（上游 `3fd69c8423` 修的「2 12月」就是手动拼接造成的）。
 */
class MonthDayFormatTest {

    private val date = LocalDate.of(2026, 12, 12)

    @Test
    fun `简体中文月在前且没有多余空格`() {
        assertEquals("12月12日", monthDayFormatter(Locale.SIMPLIFIED_CHINESE, "M月d日").format(date))
    }

    @Test
    fun `繁体中文同样月在前不再显示成日月`() {
        // 旧实现按国家表判定，TW 不在表里，会落到「日 月」那一支拼出「12 12月」
        assertEquals("12月12日", monthDayFormatter(Locale.TRADITIONAL_CHINESE, "M月d日").format(date))
    }

    @Test
    fun `美式英语是月日在前`() {
        assertEquals("Dec 12", monthDayFormatter(Locale.US, "MMM d").format(date))
    }

    @Test
    fun `英式英语是日在前`() {
        assertEquals("12 Dec", monthDayFormatter(Locale.UK, "d MMM").format(date))
    }

    @Test
    fun `德语保留自己的分隔符与后缀`() {
        assertEquals("12. Dez.", monthDayFormatter(Locale.GERMANY, "d. MMM").format(date))
    }
}
