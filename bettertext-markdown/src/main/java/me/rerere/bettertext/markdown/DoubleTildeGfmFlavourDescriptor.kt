package me.rerere.bettertext.markdown

import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.flavours.gfm.HighlightDelimiterParser
import org.intellij.markdown.parser.sequentialparsers.DelimiterParser
import org.intellij.markdown.parser.sequentialparsers.EmphasisLikeParser
import org.intellij.markdown.parser.sequentialparsers.SequentialParser
import org.intellij.markdown.parser.sequentialparsers.SequentialParserManager
import org.intellij.markdown.parser.sequentialparsers.TokensCache
import org.intellij.markdown.parser.sequentialparsers.impl.AutolinkParser
import org.intellij.markdown.parser.sequentialparsers.impl.BacktickParser
import org.intellij.markdown.parser.sequentialparsers.impl.EmphStrongDelimiterParser
import org.intellij.markdown.parser.sequentialparsers.impl.ImageParser
import org.intellij.markdown.parser.sequentialparsers.impl.InlineLinkParser
import org.intellij.markdown.parser.sequentialparsers.impl.MathParser
import org.intellij.markdown.parser.sequentialparsers.impl.ReferenceLinkParser

/**
 * GFM flavour keeping the `25d181c` inline parser pipeline (including CJK/punctuation inline math
 * boundaries and `==highlight==`) while restricting strikethrough strictly to exact `~~...~~` runs.
 */
class DoubleTildeGfmFlavourDescriptor(
    useSafeLinks: Boolean = true,
    makeHttpsAutoLinks: Boolean = true,
) : GFMFlavourDescriptor(useSafeLinks = useSafeLinks, makeHttpsAutoLinks = makeHttpsAutoLinks) {
    override val sequentialParserManager: SequentialParserManager = object : SequentialParserManager() {
        override fun getParserSequence(): List<SequentialParser> = listOf(
            AutolinkParser(listOf(MarkdownTokenTypes.AUTOLINK, GFMTokenTypes.GFM_AUTOLINK)),
            BacktickParser(),
            MathParser(),
            ImageParser(),
            InlineLinkParser(),
            ReferenceLinkParser(),
            EmphasisLikeParser(
                EmphStrongDelimiterParser(),
                DoubleTildeStrikeThroughDelimiterParser(),
                HighlightDelimiterParser(),
            ),
        )
    }
}

private class DoubleTildeStrikeThroughDelimiterParser : DelimiterParser() {
    override fun scan(
        tokens: TokensCache,
        iterator: TokensCache.Iterator,
        delimiters: MutableList<Info>,
    ): Int {
        if (iterator.type != GFMTokenTypes.TILDE) return 0
        var stepsToAdvance = 1
        var endIterator = iterator
        while (endIterator.rawLookup(1) == GFMTokenTypes.TILDE) {
            endIterator = endIterator.advance()
            stepsToAdvance++
        }
        // Reject single tildes (ranges, approximations, paths, casual ~) and 3+ tilde runs
        // before delimiter balancing so inner single tildes cannot hijack ~~...~~ openers.
        if (stepsToAdvance != 2) return stepsToAdvance

        val (canOpen, canClose) = canOpenClose(tokens, iterator, endIterator, true)
        for (i in 0 until stepsToAdvance) {
            delimiters.add(Info(GFMTokenTypes.TILDE, iterator.index + i, 0, canOpen, canClose, '~'))
        }
        return stepsToAdvance
    }

    override fun process(
        tokens: TokensCache,
        iterator: TokensCache.Iterator,
        delimiters: MutableList<Info>,
        result: SequentialParser.ParsingResultBuilder,
    ) {
        var i = delimiters.lastIndex
        while (i >= 0) {
            val info = delimiters[i]
            if (info.tokenType != GFMTokenTypes.TILDE || info.closerIndex == -1) {
                i--
                continue
            }
            var openerIndex = i
            var closerIndex = info.closerIndex
            var count = 1
            while (EmphStrongDelimiterParser.areAdjacentSameMarkers(delimiters, openerIndex, closerIndex)) {
                openerIndex--
                closerIndex++
                count++
            }
            if (count == 2) {
                result.withNode(
                    SequentialParser.Node(
                        delimiters[openerIndex].position..delimiters[closerIndex].position + 1,
                        GFMElementTypes.STRIKETHROUGH,
                    )
                )
            }
            i = openerIndex - 1
        }
    }
}
