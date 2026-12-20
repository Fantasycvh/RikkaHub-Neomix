package app.androidrik.rikkahub.utils

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「超限就不进包」这条契约只有一句话：save 返回 null 表示这条不存。
 * Compose 会保留进程内的值，重建后落回初始值——所以这里断言的就是 null 本身。
 */
class CappedStringSaverTest {

    private val scope = object : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    @Test
    fun `text within the cap is saved as is`() {
        val saver = CappedStringSaver(maxChars = 8)

        assertEquals("12345678", with(saver) { scope.save("12345678") })
    }

    @Test
    fun `text over the cap is not saved at all`() {
        val saver = CappedStringSaver(maxChars = 8)

        // 不是截断成前 8 位——截断会把用户的草稿悄悄改短，宁可不存
        assertNull(with(saver) { scope.save("123456789") })
    }

    @Test
    fun `restore returns the saved text unchanged`() {
        val saver = CappedStringSaver(maxChars = 8)

        assertEquals("草稿", saver.restore("草稿"))
    }
}
