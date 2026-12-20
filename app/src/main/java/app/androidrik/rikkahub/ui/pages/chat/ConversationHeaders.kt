package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import androidx.paging.PagingData
import androidx.paging.insertSeparators
import androidx.paging.map
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.utils.toLocalString
import java.time.LocalDate
import java.time.ZoneId

/** 日期分组标题：今天、昨天，更早显示日期（跨年带年份）。 */
internal fun Context.conversationDateLabel(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> getString(R.string.chat_page_today)
        today.minusDays(1) -> getString(R.string.chat_page_yesterday)
        else -> date.toLocalString(date.year != today.year)
    }
}

/** 为按「置顶优先、再按时间或自定义顺序」排好序的会话分页插入分组头。 */
internal fun PagingData<Conversation>.withConversationHeaders(
    wantDateHeader: Boolean = true,
    dateLabel: (LocalDate) -> String,
): PagingData<ConversationListItem> = map { ConversationListItem.Item(it) }
    .insertSeparators<ConversationListItem.Item, ConversationListItem> { before, after ->
        when {
            after == null -> null
            else -> listSeparatorBetween(before, after, wantDateHeader, dateLabel)
        }
    }

/**
 * 分组头规则的**单一事实源**：相邻两行之间应插入的分组头（抽屉分页链、IM 首页与
 * 日期分组测试共用，改规则只改这里）。
 *
 * 语义（与原分页链逐字一致）：
 * - 列表首行是置顶会话 → 置顶头（两模式都保留——它标记的是档位，不是日期）；
 * - 列表首行未置顶且开了日期分组 → 日期头；
 * - 自定义顺序下**不插日期分组头**（顺序由用户定义，按日期分组只会把同一档切成无意义的段落）；
 * - 置顶→未置顶档位边界：自动模式下表现为日期头（展示未置顶档首项的日期），自定义模式下不插；
 * - 未置顶档内跨日 → 日期头；置顶档内不插日期头。
 */
internal fun listSeparatorBetween(
    before: ConversationListItem.Item?,
    after: ConversationListItem.Item,
    wantDateHeader: Boolean,
    dateLabel: (LocalDate) -> String,
): ConversationListItem? {
    val afterDate = after.conversation.updateAt.atZone(ZoneId.systemDefault()).toLocalDate()
    return when {
        before == null -> when {
            after.conversation.isPinned -> ConversationListItem.PinnedHeader
            wantDateHeader -> ConversationListItem.DateHeader(date = afterDate, label = dateLabel(afterDate))
            else -> null
        }

        before.conversation.isPinned && !after.conversation.isPinned ->
            if (wantDateHeader) ConversationListItem.DateHeader(date = afterDate, label = dateLabel(afterDate)) else null

        !after.conversation.isPinned && wantDateHeader -> {
            val beforeDate = before.conversation.updateAt.atZone(ZoneId.systemDefault()).toLocalDate()
            if (beforeDate != afterDate) ConversationListItem.DateHeader(date = afterDate, label = dateLabel(afterDate)) else null
        }

        else -> null
    }
}
