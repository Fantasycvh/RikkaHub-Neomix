package app.androidrik.rikkahub.ui.pages.extensions.skills

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.files.SkillValidationError
import app.androidrik.rikkahub.data.files.SkillValidator

/**
 * 校验错误 → 用户文案。
 *
 * 页面（Compose）与 SkillsVM（导入失败提示）共用同一张映射表：
 * 上游把这张表放在页面文件里，本仓加了导入流程的分级提示，独立成文件避免 VM 反向依赖页面实现。
 */
@get:StringRes
internal val SkillValidationError.messageRes: Int
    get() = when (this) {
        SkillValidationError.MissingName -> R.string.skills_page_name_error
        SkillValidationError.NameHasSurroundingWhitespace -> R.string.skills_page_name_whitespace_error
        SkillValidationError.NameTooLong -> R.string.skills_page_name_too_long_error
        SkillValidationError.NameStartsWithDot -> R.string.skills_page_name_dot_error
        SkillValidationError.NameHasInvalidChars -> R.string.skills_page_name_invalid_chars_error
        SkillValidationError.MissingDescription -> R.string.skills_page_description_error
    }

internal val SkillValidationError.formatArgs: Array<Any>
    get() = if (this == SkillValidationError.NameTooLong) {
        arrayOf(SkillValidator.MAX_NAME_LENGTH)
    } else {
        emptyArray()
    }

/** 非 Compose 场景（ViewModel / 测试）取本地化文案 */
internal fun SkillValidationError.localized(context: Context): String =
    context.getString(messageRes, *formatArgs)

/** Compose 场景取本地化文案 */
@Composable
internal fun SkillValidationError.localizedText(): String = stringResource(messageRes, *formatArgs)
