package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.CalloutCollapsePolicy
import app.androidrik.rikkahub.data.datastore.CalloutStyle
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.LocalSettings
import com.composables.icons.lucide.Bug
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleHelp
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.FlaskConical
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.OctagonAlert
import com.composables.icons.lucide.Quote
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.TriangleAlert
import me.rerere.bettertext.markdown.CalloutKind
import me.rerere.bettertext.markdown.MarkdownBlock.Callout
import me.rerere.bettertext.markdown.MarkdownBlock.Paragraph
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.MarkdownInlineContent
import me.rerere.bettertext.markdown.ProvideMarkdownTextStyle
import me.rerere.bettertext.markdown.plainText

private val CalloutKind.label get() = when (this) {
    CalloutKind.NOTE -> R.string.callout_note
    CalloutKind.TIP -> R.string.callout_tip
    CalloutKind.IMPORTANT -> R.string.callout_important
    CalloutKind.WARNING -> R.string.callout_warning
    CalloutKind.CAUTION -> R.string.callout_caution
    CalloutKind.SUCCESS -> R.string.callout_success
    CalloutKind.ERROR -> R.string.callout_error
    CalloutKind.QUESTION -> R.string.callout_question
    CalloutKind.EXAMPLE -> R.string.callout_example
    CalloutKind.QUOTE -> R.string.callout_quote
    CalloutKind.SUMMARY -> R.string.callout_summary
    CalloutKind.BUG -> R.string.callout_bug
}

private val CalloutKind.icon get() = when (this) {
    CalloutKind.NOTE -> Lucide.Info
    CalloutKind.TIP -> Lucide.Lightbulb
    CalloutKind.IMPORTANT -> Lucide.Sparkles
    CalloutKind.WARNING -> Lucide.TriangleAlert
    CalloutKind.CAUTION -> Lucide.OctagonAlert
    CalloutKind.SUCCESS -> Lucide.CircleCheck
    CalloutKind.ERROR -> Lucide.CircleX
    CalloutKind.QUESTION -> Lucide.CircleHelp
    CalloutKind.EXAMPLE -> Lucide.FlaskConical
    CalloutKind.QUOTE -> Lucide.Quote
    CalloutKind.SUMMARY -> Lucide.ListChecks
    CalloutKind.BUG -> Lucide.Bug
}

@Composable
private fun CalloutKind.tint(): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.4f
    return when (this) {
        CalloutKind.NOTE -> if (dark) Color(0xFF96C8FF) else Color(0xFF165AA6)
        CalloutKind.TIP -> if (dark) Color(0xFF8AE5A9) else Color(0xFF176735)
        CalloutKind.IMPORTANT -> if (dark) Color(0xFFDBACFF) else Color(0xFF7533A2)
        CalloutKind.WARNING -> if (dark) Color(0xFFFAD075) else Color(0xFF865100)
        CalloutKind.CAUTION -> if (dark) Color(0xFFFFA8A8) else Color(0xFFAC2029)
        CalloutKind.SUCCESS -> if (dark) Color(0xFF80DFD0) else Color(0xFF006B5C)
        CalloutKind.ERROR -> if (dark) Color(0xFFFFB1C5) else Color(0xFFB11D40)
        CalloutKind.QUESTION -> if (dark) Color(0xFFBCC6FF) else Color(0xFF414FAD)
        CalloutKind.EXAMPLE -> if (dark) Color(0xFFCCB4FF) else Color(0xFF6940A5)
        CalloutKind.QUOTE -> if (dark) Color(0xFFC2D0D8) else Color(0xFF4A5965)
        CalloutKind.SUMMARY -> MaterialTheme.colorScheme.primary
        CalloutKind.BUG -> if (dark) Color(0xFFFFBA9D) else Color(0xFF9A3616)
    }
}

@Composable
internal fun CalloutBlock(block: Callout, title: @Composable () -> Unit, body: @Composable () -> Unit) {
    val display = LocalSettings.current.displaySetting
    val config = display.calloutConfig
    val style = display.calloutStyle
    val plain = style == CalloutStyle.PLAIN
    val compact = style == CalloutStyle.COMPACT_INLINE
    val exporting = LocalExportContext.current
    val foldable = block.collapsible && !exporting
    // The body changes on every streamed token. Only the marker and preference initialize disclosure.
    var open by rememberSaveable(block.kind, block.defaultExpanded, config.collapsePolicy) {
        mutableStateOf(when (config.collapsePolicy) {
            CalloutCollapsePolicy.FOLLOW_MARKDOWN -> block.defaultExpanded
            CalloutCollapsePolicy.EXPAND_ALL -> true
            CalloutCollapsePolicy.COLLAPSE_ALL -> false
        })
    }
    val tint = if (plain) Color.Unspecified else block.kind.tint()
    val strength = config.backgroundIntensity.coerceIn(0f, 1.5f)
    val shape = config.cornerRadiusDp?.let { RoundedCornerShape(it.coerceIn(0f, 32f).dp) }
        ?: appSkinRoundedShape(14f)
    val box = when (style) {
        CalloutStyle.SOFT_CARD -> Modifier.background(tint.copy(alpha = .085f * strength), shape)
            .then(if (config.showBorder) Modifier.border(1.dp, tint.copy(alpha = .38f), shape) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp)
        CalloutStyle.LEFT_BAR -> Modifier.drawBehind {
            val width = 3.dp.toPx()
            val x = if (layoutDirection == LayoutDirection.Ltr) width / 2 else size.width - width / 2
            drawLine(tint, Offset(x, 0f), Offset(x, size.height), width)
        }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp)
        else -> Modifier
    }
    val hidden = block.title?.isEmpty() == true
    val inline = compact && !hidden && !block.collapsible && block.children.singleOrNull() is Paragraph &&
        (block.title?.plainText()?.length ?: 0) <= 12
    val header: @Composable () -> Unit = {
        val status = stringResource(if (open) R.string.callout_expanded else R.string.callout_collapsed)
        val action = if (foldable) Modifier.fillMaxWidth().heightIn(min = 40.dp)
            .semantics { stateDescription = status }
            .clickable(role = Role.Button) { open = !open } else Modifier
        Row(action, verticalAlignment = Alignment.CenterVertically) {
            val badge = if (compact) Modifier.background(tint.copy(alpha = .13f * strength), RoundedCornerShape(50))
                .padding(horizontal = 9.dp, vertical = 3.dp) else Modifier
            Row(Modifier.weight(1f, fill = false).then(badge),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!plain && !hidden && config.showHeaderIcon) {
                    Icon(block.kind.icon, null, Modifier.size(18.dp), tint = tint)
                }
                ProvideMarkdownTextStyle(TextStyle(color = tint, fontWeight = FontWeight.SemiBold)) {
                    if (block.title == null) MarkdownInlineContent(listOf(MarkdownInline.Text(stringResource(block.kind.label))))
                    else title()
                }
            }
            if (foldable) {
                Icon(if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                    if (hidden) stringResource(block.kind.label) else null, Modifier.size(20.dp))
            }
        }
    }
    val modifier = Modifier.fillMaxWidth().testTag("callout-${block.kind}").then(box)
    if (inline) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.widthIn(max = 140.dp)) { header() }
            Column(Modifier.weight(1f)) { body() }
        }
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (!hidden || foldable) header()
            if ((!foldable || open) && block.children.isNotEmpty()) body()
        }
    }
}
