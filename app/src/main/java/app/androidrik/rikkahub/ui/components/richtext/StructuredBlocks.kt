package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEachIndexed
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownBlock.CustomContainer
import me.rerere.bettertext.markdown.MarkdownBlock.Heading
import me.rerere.bettertext.markdown.MarkdownBlock.ListBlock
import me.rerere.bettertext.markdown.MarkdownBlock.Paragraph
import me.rerere.bettertext.markdown.MarkdownBlockContent
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.MarkdownInlineContent
import me.rerere.bettertext.markdown.ProvideMarkdownTextStyle
import me.rerere.bettertext.markdown.plainText

internal data class StructuredItem(
    val title: List<MarkdownInline>,
    val body: List<MarkdownBlock>,
)

internal data class TimelineEntry(
    val tag: String?,
    val title: List<MarkdownInline>,
    val body: List<MarkdownBlock>,
)

internal fun extractStepItems(blocks: List<MarkdownBlock>): List<StructuredItem> {
    if (blocks.isEmpty()) return emptyList()
    if (blocks.any { it is Heading }) {
        return splitByLeadingHeadingLevel(blocks)
    }
    val singleList = blocks.singleOrNull() as? ListBlock
    if (singleList != null && singleList.items.isNotEmpty()) {
        return singleList.items.map { item -> StructuredItem(emptyList(), item.children) }
    }
    return emptyList()
}

internal fun extractTimelineItems(blocks: List<MarkdownBlock>): List<TimelineEntry> {
    if (blocks.isEmpty()) return emptyList()
    if (blocks.any { it is Heading }) {
        return splitByLeadingHeadingLevel(blocks).map { section ->
            val (tag, cleanTitle) = splitLeadingTimelineTag(section.title)
            TimelineEntry(tag = tag, title = cleanTitle, body = section.body)
        }
    }
    val singleList = blocks.singleOrNull() as? ListBlock ?: return emptyList()
    return singleList.items.map { item ->
        val firstPara = item.children.firstOrNull() as? Paragraph
        val restBlocks = if (firstPara != null) item.children.drop(1) else item.children
        if (firstPara == null) {
            TimelineEntry(tag = null, title = emptyList(), body = item.children)
        } else {
            val (tag, cleanInlines) = splitLeadingTimelineTag(firstPara.content)
            val body = if (cleanInlines.isNotEmpty()) {
                listOf(Paragraph(cleanInlines, firstPara.style)) + restBlocks
            } else {
                restBlocks
            }
            TimelineEntry(tag = tag, title = emptyList(), body = body)
        }
    }
}

internal fun extractTabItems(blocks: List<MarkdownBlock>): List<StructuredItem> {
    if (blocks.isEmpty()) return emptyList()
    val childTabs = blocks.filterIsInstance<CustomContainer>().filter { it.name == "tab" }
    if (childTabs.isNotEmpty()) {
        if (childTabs.size != blocks.size) return emptyList()
        return childTabs.map { StructuredItem(it.title, it.children) }
    }
    if (blocks.any { it is Heading }) {
        return splitByLeadingHeadingLevel(blocks)
    }
    return emptyList()
}

internal fun extractCompareItems(blocks: List<MarkdownBlock>): List<StructuredItem> {
    if (blocks.isEmpty()) return emptyList()
    val compareChildren = blocks.filterIsInstance<CustomContainer>().filter { it.name in COMPARE_CHILD_NAMES }
    if (compareChildren.isNotEmpty()) {
        if (compareChildren.size != blocks.size) return emptyList()
        return compareChildren.map { StructuredItem(it.title, it.children) }
    }
    if (blocks.any { it is Heading }) {
        return splitByLeadingHeadingLevel(blocks)
    }
    return emptyList()
}

private val COMPARE_CHILD_NAMES = setOf("item", "col", "side", "option")
private val TIMELINE_BRACKET_TAG = Regex("""^\[([^\]]{1,24})]\s*(.*)$""")
private val TIMELINE_SEPARATORS = listOf(" · ", " | ", " — ", " - ")

// Heading-based sections do not own the introduction. Render it once above every panel.
internal fun sectionIntroduction(blocks: List<MarkdownBlock>): List<MarkdownBlock> {
    val first = blocks.indexOfFirst { it is Heading }
    return if (first > 0) blocks.take(first) else emptyList()
}

@Composable
private fun SectionIntroduction(block: CustomContainer, modifier: Modifier = Modifier) {
    val intro = remember(block.children) { sectionIntroduction(block.children) }
    if (intro.isNotEmpty()) {
        Box(modifier) { MarkdownBlockContent(blocks = intro, spacing = 8.dp) }
    }
}

internal fun splitByLeadingHeadingLevel(blocks: List<MarkdownBlock>): List<StructuredItem> {
    val splitLevel = blocks.firstOrNull { it is Heading }?.let { (it as Heading).level } ?: return emptyList()
    val items = mutableListOf<StructuredItem>()
    var currentTitle: List<MarkdownInline>? = null
    var currentBody = mutableListOf<MarkdownBlock>()
    for (block in blocks) {
        if (block is Heading && block.level == splitLevel) {
            if (currentTitle != null || currentBody.isNotEmpty()) {
                items += StructuredItem(currentTitle.orEmpty(), currentBody)
                currentBody = mutableListOf()
            }
            currentTitle = block.content
        } else if (currentTitle != null) {
            currentBody += block
        }
    }
    if (currentTitle != null) {
        items += StructuredItem(currentTitle, currentBody)
    }
    return items
}

internal fun splitLeadingTimelineTag(inlines: List<MarkdownInline>): Pair<String?, List<MarkdownInline>> {
    val first = inlines.firstOrNull() as? MarkdownInline.Text ?: return null to inlines
    val raw = first.text
    TIMELINE_BRACKET_TAG.matchEntire(raw)?.let { match ->
        val tag = match.groupValues[1].trim()
        val remainder = match.groupValues[2]
        val rest = buildList {
            if (remainder.isNotEmpty()) add(MarkdownInline.Text(remainder))
            addAll(inlines.drop(1))
        }
        return tag.takeIf { it.isNotEmpty() } to rest
    }
    for (sep in TIMELINE_SEPARATORS) {
        val idx = raw.indexOf(sep)
        if (idx in 1..24) {
            val tag = raw.substring(0, idx).trim()
            val remainder = raw.substring(idx + sep.length)
            if (tag.isNotEmpty()) {
                val rest = buildList {
                    if (remainder.isNotEmpty()) add(MarkdownInline.Text(remainder))
                    addAll(inlines.drop(1))
                }
                return tag to rest
            }
        }
    }
    return null to inlines
}

@Composable
internal fun StructuredContainerBlock(
    block: CustomContainer,
    title: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    when (block.name.lowercase()) {
        "metrics" -> {
            val metrics = remember(block) { block.metricTable() }
            if (metrics == null) FallbackContainerBlock(block, title, body)
            else MetricCards(metrics, if (block.title.isEmpty()) null else title)
        }
        "progress" -> {
            val spec = remember(block) { block.progressSpec() }
            if (spec == null) FallbackContainerBlock(block, title, body)
            else ProgressCards(spec, if (block.title.isEmpty()) null else title)
        }
        "rating" -> {
            val spec = remember(block) { block.ratingSpec() }
            if (spec == null) FallbackContainerBlock(block, title, body)
            else RatingCards(spec, if (block.title.isEmpty()) null else title)
        }
        "ranking" -> {
            val spec = remember(block) { block.rankingSpec() }
            if (spec == null) FallbackContainerBlock(block, title, body)
            else RankingCards(spec, if (block.title.isEmpty()) null else title)
        }
        "sparkline" -> {
            val spec = remember(block) { block.sparklineSpec() }
            if (spec == null) FallbackContainerBlock(block, title, body)
            else SparklineCards(spec, if (block.title.isEmpty()) null else title)
        }
        "steps" -> StepsBlock(block, title, body)
        "timeline" -> TimelineBlock(block, title, body)
        "tabs" -> TabsBlock(block, title, body)
        "compare" -> CompareBlock(block, title, body)
        else -> FallbackContainerBlock(block, title, body)
    }
}

@Composable
private fun StepsBlock(
    block: CustomContainer,
    title: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    val items = remember(block.children) { extractStepItems(block.children) }
    if (items.isEmpty()) {
        FallbackContainerBlock(block, title, body, modifier = Modifier.testTag("structured-steps"))
        return
    }
    val shape = appSkinRoundedShape(14f)
    val railColor = MaterialTheme.colorScheme.outlineVariant
    val badgeBg = MaterialTheme.colorScheme.primaryContainer
    val badgeFg = MaterialTheme.colorScheme.onPrimaryContainer

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("structured-steps")
            .background(MaterialTheme.colorScheme.surfaceContainerLow, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (block.title.isNotEmpty()) {
            ProvideMarkdownTextStyle(
                TextStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface),
            ) {
                title()
            }
        }
        SectionIntroduction(block)
        Column {
            items.fastForEachIndexed { index, item ->
                val isLast = index == items.lastIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (!isLast) {
                                Modifier.drawBehind {
                                    val cx = 13.dp.toPx()
                                    val startY = 28.dp.toPx()
                                    if (size.height > startY) {
                                        drawLine(
                                            color = railColor,
                                            start = Offset(cx, startY),
                                            end = Offset(cx, size.height),
                                            strokeWidth = 1.5.dp.toPx(),
                                        )
                                    }
                                }
                            } else {
                                Modifier
                            },
                        ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(badgeBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = if (isLast) 0.dp else 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (item.title.isNotEmpty()) {
                            MarkdownInlineContent(
                                content = item.title,
                                style = TextStyle(
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                            )
                        }
                        if (item.body.isNotEmpty()) {
                            MarkdownBlockContent(blocks = item.body, spacing = 8.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineBlock(
    block: CustomContainer,
    title: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    val entries = remember(block.children) { extractTimelineItems(block.children) }
    if (entries.isEmpty()) {
        FallbackContainerBlock(block, title, body, modifier = Modifier.testTag("structured-timeline"))
        return
    }
    val shape = appSkinRoundedShape(14f)
    val railColor = MaterialTheme.colorScheme.outlineVariant
    val dotColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("structured-timeline")
            .background(surfaceColor, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (block.title.isNotEmpty()) {
            ProvideMarkdownTextStyle(
                TextStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface),
            ) {
                title()
            }
        }
        SectionIntroduction(block)
        Column {
            entries.fastForEachIndexed { index, entry ->
                val isLast = index == entries.lastIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val cx = 9.dp.toPx()
                            val cy = 10.dp.toPx()
                            if (!isLast && size.height > cy + 5.dp.toPx()) {
                                drawLine(
                                    color = railColor,
                                    start = Offset(cx, cy + 5.dp.toPx()),
                                    end = Offset(cx, size.height),
                                    strokeWidth = 1.5.dp.toPx(),
                                )
                            }
                            drawCircle(color = dotColor.copy(alpha = 0.2f), radius = 7.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(color = dotColor, radius = 3.5.dp.toPx(), center = Offset(cx, cy))
                        },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Spacer(Modifier.width(18.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = if (isLast) 0.dp else 14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (entry.tag != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = entry.tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                        if (entry.title.isNotEmpty()) {
                            MarkdownInlineContent(
                                content = entry.title,
                                style = TextStyle(
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                            )
                        }
                        if (entry.body.isNotEmpty()) {
                            MarkdownBlockContent(blocks = entry.body, spacing = 8.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabsBlock(
    block: CustomContainer,
    title: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    val items = remember(block.children) { extractTabItems(block.children) }
    if (items.isEmpty()) {
        FallbackContainerBlock(block, title, body, modifier = Modifier.testTag("structured-tabs"))
        return
    }
    val exporting = LocalExportContext.current
    val shape = appSkinRoundedShape(14f)
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    val activeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("structured-tabs")
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        if (block.title.isNotEmpty()) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                ProvideMarkdownTextStyle(
                    TextStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface),
                ) {
                    title()
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        SectionIntroduction(block, Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
        if (exporting) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items.fastForEachIndexed { index, item ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            if (item.title.isNotEmpty()) {
                                MarkdownInlineContent(
                                    content = item.title,
                                    style = TextStyle(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.markdown_tab_fallback, index + 1),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        if (item.body.isNotEmpty()) {
                            MarkdownBlockContent(blocks = item.body, spacing = 8.dp)
                        }
                    }
                    if (index < items.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.fastForEachIndexed { index, item ->
                    val selected = index == activeIndex
                    val pillBg = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                    val pillFg = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Box(
                        modifier = Modifier
                            .testTag("structured-tab-$index")
                            .clip(RoundedCornerShape(8.dp))
                            .background(pillBg)
                            .clickable(role = Role.Tab) { selectedIndex = index }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        if (item.title.isNotEmpty()) {
                            MarkdownInlineContent(
                                content = item.title,
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = pillFg,
                                ),
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.markdown_tab_fallback, index + 1),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = pillFg,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.padding(14.dp)) {
                val selectedItem = items[activeIndex]
                if (selectedItem.body.isNotEmpty()) {
                    MarkdownBlockContent(blocks = selectedItem.body, spacing = 8.dp)
                }
            }
        }
    }
}

@Composable
private fun CompareBlock(
    block: CustomContainer,
    title: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    val items = remember(block.children) { extractCompareItems(block.children) }
    if (items.isEmpty()) {
        FallbackContainerBlock(block, title, body, modifier = Modifier.testTag("structured-compare"))
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("structured-compare"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (block.title.isNotEmpty()) {
            ProvideMarkdownTextStyle(
                TextStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface),
            ) {
                title()
            }
        }
        SectionIntroduction(block)
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val sideBySide = (items.size == 2 && maxWidth >= 520.dp) ||
                (items.size == 3 && maxWidth >= 720.dp)
            if (sideBySide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items.fastForEachIndexed { index, item ->
                        CompareOptionCard(
                            index = index,
                            item = item,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items.fastForEachIndexed { index, item ->
                        CompareOptionCard(
                            index = index,
                            item = item,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareOptionCard(
    index: Int,
    item: StructuredItem,
    modifier: Modifier = Modifier,
) {
    val shape = appSkinRoundedShape(12f)
    val accentHeader = if (index % 2 == 0) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
    }
    Column(
        modifier = modifier
            .testTag("structured-compare-item-$index")
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(accentHeader)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (item.title.isNotEmpty()) {
                MarkdownInlineContent(
                    content = item.title,
                    style = TextStyle(
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            } else {
                Text(
                    text = stringResource(R.string.markdown_compare_fallback, index + 1),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (item.body.isNotEmpty()) {
            Column(Modifier.padding(12.dp)) {
                MarkdownBlockContent(blocks = item.body, spacing = 8.dp)
            }
        }
    }
}

@Composable
private fun FallbackContainerBlock(
    block: CustomContainer,
    title: @Composable () -> Unit,
    body: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = appSkinRoundedShape(14f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (block.title.isNotEmpty()) {
            ProvideMarkdownTextStyle(
                TextStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface),
            ) {
                title()
            }
        }
        if (block.children.isNotEmpty()) {
            body()
        }
    }
}
