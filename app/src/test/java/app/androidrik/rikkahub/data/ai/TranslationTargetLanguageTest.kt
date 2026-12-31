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
 *
 * 中文还要求区分简繁（#2423 后续）：`getDisplayLanguage` 对 zh_CN / zh_TW
 * 都返回 "Chinese"，选繁体也会被模型按简体输出。
 */
class TranslationTargetLanguageTest {
    @Test
    fun `filtered translation distinguishes retained partial text from empty or withdrawn output`() {
        assertEquals("draft\n\ncut", refusedTranslation("draft", false, "refused", "cut"))
        assertEquals("refused", refusedTranslation("draft", true, "refused", "cut"))
        assertEquals("refused", refusedTranslation("  ", false, "refused", "cut"))
    }


    @Test
    fun `uses the English display name, not the locale code`() {
        assertEquals("Italian", translationTargetLanguageName(Locale.ITALY))
        assertEquals("Indonesian", translationTargetLanguageName(Locale.forLanguageTag("id-ID")))
        assertEquals("English", translationTargetLanguageName(Locale.US))
    }

    @Test
    fun `keeps simplified and traditional Chinese distinct`() {
        assertEquals("Simplified Chinese", translationTargetLanguageName(Locale.SIMPLIFIED_CHINESE))
        assertEquals("Traditional Chinese", translationTargetLanguageName(Locale.TRADITIONAL_CHINESE))
        // 老式地区码：zh_TW / zh_HK / zh_MO 没有 script，按地区判繁体。
        assertEquals("Traditional Chinese", translationTargetLanguageName(Locale.forLanguageTag("zh-TW")))
        assertEquals("Traditional Chinese", translationTargetLanguageName(Locale.forLanguageTag("zh-HK")))
        assertEquals("Traditional Chinese", translationTargetLanguageName(Locale.forLanguageTag("zh-MO")))
        assertEquals("Simplified Chinese", translationTargetLanguageName(Locale.forLanguageTag("zh-SG")))
        // 显式书写体系优先于地区（zh-Hans-CN / zh-Hant-CN）。
        assertEquals("Simplified Chinese", translationTargetLanguageName(Locale.forLanguageTag("zh-Hans-HK")))
        assertEquals("Traditional Chinese", translationTargetLanguageName(Locale.forLanguageTag("zh-Hant-CN")))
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
        // 简繁都不能退化成同一个 "Chinese"。
        assertNotEquals(
            translationTargetLanguageName(Locale.SIMPLIFIED_CHINESE),
            translationTargetLanguageName(Locale.TRADITIONAL_CHINESE),
        )
    }
}
