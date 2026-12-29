package me.rerere.bettertext.markdown

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocal
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import me.rerere.bettertext.text.BetterInline
import me.rerere.bettertext.text.BetterText
import me.rerere.bettertext.text.ComposableInline
import me.rerere.bettertext.text.DrawnInline
import me.rerere.bettertext.text.InlineAlign
import me.rerere.bettertext.text.InlineMetrics
import me.rerere.bettertext.text.appendInline
import me.rerere.bettertext.text.withDashedBox

internal class MarkdownContext(
    val theme: MarkdownTheme,
    val components: MarkdownComponents,
    /** Null opens links with the system UriHandler. */
    val linkListener: LinkInteractionListener?,
)

internal val LocalMarkdownContext = staticCompositionLocalOf<MarkdownContext> {
    error("LocalMarkdownContext is only available inside Markdown()")
}

/** The font size when none is given, the same as [BetterText]'s. */
internal val DefaultFontSize = 14.sp

private val ProvidableMarkdownTextStyle = compositionLocalOf { TextStyle(fontSize = DefaultFontSize) }

/**
 * The text style of the current block, such as a heading or a quote, for components to match,
 * like Material's `LocalTextStyle` but without depending on it. Its font size is always in sp;
 * its color is unspecified when the style given to [Markdown] has none.
 */
val LocalMarkdownTextStyle: CompositionLocal<TextStyle> = ProvidableMarkdownTextStyle

/** Merges [style] onto the current text style for [content]; an em font size is relative to the current one. */
@Composable
fun ProvideMarkdownTextStyle(style: TextStyle, content: @Composable () -> Unit) {
    val current = LocalMarkdownTextStyle.current
    val resolved = if (style.fontSize.isEm) style.copy(fontSize = current.fontSize * style.fontSize.value) else style
    CompositionLocalProvider(ProvidableMarkdownTextStyle provides current.merge(resolved), content)
}

/** Renders inline nodes as one [BetterText]. */
@Composable
internal fun InlineText(content: List<MarkdownInline>, modifier: Modifier = Modifier) {
    val context = LocalMarkdownContext.current
    val footnoteNav = LocalFootnoteNav.current
    val style = LocalMarkdownTextStyle.current
    val density = LocalDensity.current
    val contentColor = style.color.takeOrElse { Color.Black }
    val androidContext = LocalContext.current
    var revealedSpoilers by rememberSaveable(
        stateSaver = listSaver(
            save = { it.toList() },
            restore = { it.toSet() },
        ),
    ) { mutableStateOf(emptySet<Int>()) }
    val rendered = remember(content, context, footnoteNav, style, density, contentColor, androidContext, revealedSpoilers) {
        InlineTextBuilder(
            context = context,
            scope = MarkdownInlineScope(style, density, contentColor, androidContext),
            footnoteNav = footnoteNav,
            revealedSpoilers = revealedSpoilers,
            onToggleSpoiler = { idx ->
                revealedSpoilers = if (idx in revealedSpoilers) revealedSpoilers - idx else revealedSpoilers + idx
            },
        ).build(content)
    }
    BetterText(
        text = rendered.text,
        modifier = modifier,
        style = style.copy(color = contentColor),
        inlineContent = rendered.inlineContent,
    )
}

private class RenderedInlineText(
    val text: AnnotatedString,
    val inlineContent: Map<String, BetterInline>,
)

private val MATH_SOURCE_STYLE = SpanStyle(fontFamily = FontFamily.Monospace)

// Opening quote to closing quote. Single quotes double as apostrophes (don't, it’s), so they don't pair.
private val QUOTE_PAIRS = mapOf('"' to '"', '“' to '”', '「' to '」', '『' to '』')

private class InlineTextBuilder(
    private val context: MarkdownContext,
    private val scope: MarkdownInlineScope,
    private val footnoteNav: FootnoteNavController?,
    private val revealedSpoilers: Set<Int>,
    private val onToggleSpoiler: (Int) -> Unit,
) {
    private val builder = AnnotatedString.Builder()
    private val inlineContent = mutableMapOf<String, BetterInline>()

    // An open quote: the closing quote it waits for and where it starts in the output.
    // Quotes may span bold text, links and other nodes.
    private var pendingQuoteClose: Char? = null
    private var pendingQuoteStart = 0
    private var spoilerCounter = 0
    private var spoilerHiddenDepth = 0

    fun build(content: List<MarkdownInline>): RenderedInlineText {
        append(content)
        return RenderedInlineText(builder.toAnnotatedString(), inlineContent)
    }

    private fun append(nodes: List<MarkdownInline>) = nodes.fastForEach { append(it) }

    private fun append(node: MarkdownInline) {
        when (node) {
            is MarkdownInline.Text -> appendText(node.text)
            is MarkdownInline.Styled -> builder.withStyle(node.style) { append(node.children) }
            is MarkdownInline.Code -> appendCode(node.code)
            is MarkdownInline.Kbd -> appendKbd(node.text)
            is MarkdownInline.Highlight -> builder.withStyle(context.theme.highlight) { append(node.children) }
            is MarkdownInline.Spoiler -> appendSpoiler(node)
            is MarkdownInline.FootnoteRef -> appendFootnoteRef(node)
            is MarkdownInline.Link -> appendLink(node)
            is MarkdownInline.Math -> appendMath(node)
            // Images are split out into their own segments; only the alt text is left here.
            is MarkdownInline.Image -> builder.append(node.alt.orEmpty())
        }
    }

    private fun appendText(text: String) {
        val offset = builder.length
        appendDecorated(text)
        val quoteStyle = context.theme.quotedText ?: return
        text.forEachIndexed { index, char ->
            val close = pendingQuoteClose
            if (close == null) {
                QUOTE_PAIRS[char]?.let {
                    pendingQuoteClose = it
                    pendingQuoteStart = offset + index
                }
            } else if (char == close) {
                // Only closed quotes are styled, so a quote that is still streaming in,
                // or a stray one, doesn't color the rest of the paragraph.
                builder.addStyle(quoteStyle, pendingQuoteStart, offset + index + 1)
                pendingQuoteClose = null
            }
        }
    }

    // Decorations have no alt text, so the offsets of the text in the output don't change.
    private fun appendDecorated(text: String) {
        val decorations = context.components.textDecorations?.invoke(scope, text)
        if (decorations.isNullOrEmpty()) {
            builder.append(text)
            return
        }
        var last = 0
        for (decoration in decorations.sortedBy { it.offset }) {
            val at = decoration.offset.coerceIn(last, text.length)
            builder.append(text, last, at)
            appendDecoration(decoration.item)
            last = at
        }
        builder.append(text, last, text.length)
    }

    private fun appendLink(link: MarkdownInline.Link) {
        if (spoilerHiddenDepth > 0) {
            builder.withStyle(context.theme.link) { append(link.children) }
            return
        }
        val inline = context.components.inlineLink?.invoke(scope, link)
        if (inline != null) {
            appendItem(inline, altText = link.children.plainText())
            return
        }
        val annotation = LinkAnnotation.Url(
            url = link.destination,
            styles = TextLinkStyles(style = context.theme.link),
            linkInteractionListener = context.linkListener,
        )
        builder.withLink(annotation) { append(link.children) }
    }

    private fun appendCode(code: String) {
        context.components.inlineCodePrefix?.invoke(scope, code)?.let(::appendDecoration)
        builder.withStyle(context.theme.inlineCode) { append(code) }
    }

    private fun appendKbd(text: String) {
        if (spoilerHiddenDepth > 0) {
            builder.append(text)
            return
        }
        val custom = context.components.inlineKbd?.invoke(scope, text)
        if (custom != null) {
            appendItem(custom, altText = text)
            return
        }
        val bg = context.theme.kbdBackground.takeOrElse { scope.contentColor.copy(alpha = 0.08f) }
        val border = context.theme.kbdBorder.takeOrElse { scope.contentColor.copy(alpha = 0.28f) }
        appendItem(KbdDrawnInline(text, bg, border, scope.density.density), altText = text)
    }

    private fun appendSpoiler(spoiler: MarkdownInline.Spoiler) {
        val index = spoilerCounter++
        val alwaysRevealed = context.components.spoilerAlwaysRevealed
        val revealed = alwaysRevealed || index in revealedSpoilers
        val mask = context.theme.spoilerMaskColor.takeOrElse { scope.contentColor.copy(alpha = 0.88f) }
        val revealedBg = context.theme.spoilerRevealedBackground.takeOrElse { scope.contentColor.copy(alpha = 0.10f) }
        if (alwaysRevealed) {
            val dashedStroke = scope.contentColor.copy(alpha = 0.35f)
            val dashedFill = revealedBg.copy(alpha = revealedBg.alpha.coerceAtMost(0.12f))
            builder.withDashedBox(dashedFill, dashedStroke) {
                append(spoiler.children)
            }
            return
        }
        val click = LinkAnnotation.Clickable(
            tag = "spoiler:$index",
            linkInteractionListener = LinkInteractionListener { onToggleSpoiler(index) },
        )
        builder.withLink(click) {
            if (revealed) {
                builder.withStyle(SpanStyle(background = revealedBg)) {
                    append(spoiler.children)
                }
            } else {
                spoilerHiddenDepth++
                try {
                    builder.withStyle(SpanStyle(color = Color.Transparent, background = mask)) {
                        append(spoiler.children)
                    }
                } finally {
                    spoilerHiddenDepth--
                }
            }
        }
    }

    private fun appendFootnoteRef(ref: MarkdownInline.FootnoteRef) {
        if (spoilerHiddenDepth > 0) {
            builder.append("[${ref.number}]")
            return
        }
        val nav = footnoteNav
        val openFallback = {
            context.components.onOpenFootnote?.invoke(MarkdownBlock.FootnoteItem(ref.id, ref.number, emptyList()))
        }
        val onClick: () -> Unit = {
            val jumped = nav?.jumpToDefinition(ref.id) == true
            if (!jumped) openFallback()
        }
        val custom = context.components.inlineFootnoteRef?.invoke(scope, ref, onClick)
        if (custom != null) {
            appendItem(custom, altText = "[${ref.number}]")
            return
        }
        val tint = context.theme.link.color.takeOrElse { scope.contentColor }
        val bg = tint.copy(alpha = 0.12f)
        val inline = ComposableInline(align = InlineAlign.Center) {
            val requester = remember(ref.id) { BringIntoViewRequester() }
            DisposableEffect(nav, ref.id, requester) {
                nav?.refRequesters?.put(ref.id, requester)
                onDispose {
                    if (nav?.refRequesters?.get(ref.id) === requester) nav.refRequesters.remove(ref.id)
                }
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = 1.dp)
                    .bringIntoViewRequester(requester)
                    .clip(RoundedCornerShape(4.dp))
                    .background(bg)
                    .clickable { onClick() }
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                BetterText(
                    text = "${ref.number}",
                    style = TextStyle(
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tint,
                    ),
                )
            }
        }
        appendItem(inline, altText = "[${ref.number}]")
    }

    private fun appendMath(math: MarkdownInline.Math) {
        if (spoilerHiddenDepth > 0) {
            builder.withStyle(MATH_SOURCE_STYLE) { append(math.formula) }
            return
        }
        val inline = context.components.inlineMath?.invoke(scope, math.formula)
        if (inline == null) {
            builder.withStyle(MATH_SOURCE_STYLE) { append(math.formula) }
            return
        }
        appendItem(inline, altText = "$${math.formula}$")
    }

    private fun appendDecoration(item: BetterInline) {
        val id = "markdown:${inlineContent.size}"
        inlineContent[id] = item
        builder.appendInline(id, altText = "")
    }

    private fun appendItem(inline: BetterInline, altText: String) {
        val id = "markdown:${inlineContent.size}"
        inlineContent[id] = inline
        builder.appendInline(id, altText.ifEmpty { "�" })
    }
}

private class KbdDrawnInline(
    private val label: String,
    backgroundColor: Color,
    borderColor: Color,
    private val density: Float,
) : DrawnInline() {
    private val workPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = backgroundColor.toArgb()
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = borderColor.toArgb()
        strokeWidth = maxOf(1f, density)
    }
    private val bevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = borderColor.toArgb()
    }
    private val rect = RectF()
    private val fm = Paint.FontMetrics()
    private var lastTextSize = Float.NaN
    private var cachedPadX = 0f
    private var cachedAscent = 0f
    private var cachedDescent = 0f
    private var cachedWidth = 0f

    override fun measure(segment: Int, paint: Paint, metrics: InlineMetrics) {
        val targetSize = paint.textSize * 0.84f
        if (lastTextSize != targetSize) {
            lastTextSize = targetSize
            workPaint.textSize = targetSize
            workPaint.getFontMetrics(fm)
            cachedPadX = maxOf(5f * density, targetSize * 0.42f)
            val padY = maxOf(1.5f * density, targetSize * 0.14f)
            val bevel = maxOf(1.5f * density, 1.5f)
            cachedAscent = -fm.ascent + padY
            cachedDescent = fm.descent + padY + bevel
            cachedWidth = workPaint.measureText(label) + cachedPadX * 2f
        }
        metrics.width = cachedWidth
        metrics.ascent = cachedAscent
        metrics.descent = cachedDescent
    }

    override fun draw(segment: Int, canvas: Canvas, x: Float, baseline: Float, paint: Paint) {
        workPaint.color = paint.color
        val pad = maxOf(1f, density * 0.5f)
        val radius = maxOf(3f * density, 4f)
        val bevel = maxOf(1.5f * density, 1.5f)
        val top = baseline - cachedAscent + pad
        val bottom = baseline + cachedDescent - pad
        rect.set(x + pad, top, x + cachedWidth - pad, bottom)
        // Draw bottom keycap ledge before top surface so the key sits slightly raised.
        canvas.drawRoundRect(rect, radius, radius, bevelPaint)
        rect.bottom -= bevel
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
        canvas.drawText(label, x + cachedPadX, baseline - bevel * 0.25f, workPaint)
    }
}
