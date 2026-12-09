package app.androidrik.rikkahub.data.ai

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 翻译提示词的 `{target_lang}` 必须是**英文语言名**，不是 locale 代码（#2423）。
 *
 * 回归形状：意大利语的代码 `it` 在英文里是代词，模型会把 "translate into it"
 * 读成 "translate into that"，译文仍是英语/夹带解释；印尼语 `in` 同理。
 */
class TranslationTargetLanguageTest {

    @Test
    fun `uses the English display name, not the locale code`() {
        assertEquals("Italian", translationTargetLanguageName(Locale.ITALY))
        assertEquals("Indonesian", translationTargetLanguageName(Locale.forLanguageTag("id-ID")))
        assertEquals("Chinese", translationTargetLanguageName(Locale.SIMPLIFIED_CHINESE))
        assertEquals("English", translationTargetLanguageName(Locale.US))
    }

    @Test
    fun `display name ignores the JVM default locale`() {
        // 本机默认语言可能是中文；输出必须仍是英文名（提示词模板是英文的）。
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
            assertEquals("Italian", translationTargetLanguageName(Locale.ITALY))
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun `the problematic codes are not passed through`() {
        assertNotEquals("it", translationTargetLanguageName(Locale.ITALY))
        assertNotEquals("in", translationTargetLanguageName(Locale.forLanguageTag("id-ID")))
    }
}
