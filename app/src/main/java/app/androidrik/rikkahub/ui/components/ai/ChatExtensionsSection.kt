package app.androidrik.rikkahub.ui.components.ai

// P2 平移：扩展（快捷消息/注入/技能）行与其面板自 FilesPicker.kt 抽出，改为「行自带面板」。
// 抽出原因：会话配置盒要同一个入口，不能复制 ExtensionSelector 的 4 个管理页跳转与
// detail-back 处理（ModalBottomSheetProperties.shouldDismissOnBackPress = !navigation.isDetail）。

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.components.ui.ExtensionSelector
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Package
import kotlin.uuid.Uuid

/**
 * 扩展入口当前生效项数（快捷消息 + 注入/世界书 + 技能）。
 * 计数口径与「+」面板一致：`allowConversationPromptInjection` 决定注入用的是会话还是助手的绑定。
 */
internal fun chatExtensionsActiveCount(assistant: Assistant, conversation: Conversation): Int {
    val modeAndLorebookCount = if (assistant.allowConversationPromptInjection) {
        conversation.modeInjectionIds.size + conversation.lorebookIds.size
    } else {
        assistant.modeInjectionIds.size + assistant.lorebookIds.size
    }
    return assistant.quickMessageIds.size + modeAndLorebookCount + assistant.enabledSkills.size
}

/**
 * 扩展行：点击打开 [ChatExtensionsSheet]（自身持有开关，父级不必再传状态）。
 *
 * [onDismissHost] 只在「跳去管理页」时调用：那一跳会离开当前页面，宿主 sheet（「+」面板或
 * 配置盒）必须一起收起，否则返回时会看到一个没有内容的空壳。
 */
@Composable
internal fun ChatExtensionsRow(
    assistant: Assistant,
    conversation: Conversation,
    settings: Settings,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversationInjections: (Set<Uuid>, Set<Uuid>) -> Unit,
    onDismissHost: () -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }
    val activeCount = chatExtensionsActiveCount(assistant, conversation)

    CompactPickerListItem(
        icon = HugeIcons.Package,
        text = stringResource(R.string.assistant_page_tab_extensions),
        onClick = { showSheet = true },
    ) {
        if (activeCount > 0) {
            Text(
                text = activeCount.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 4.dp),
            )
        }
    }

    if (showSheet) {
        ChatExtensionsSheet(
            conversation = conversation,
            assistant = assistant,
            settings = settings,
            onUpdateAssistant = onUpdateAssistant,
            onUpdateConversationInjections = onUpdateConversationInjections,
            onDismiss = { showSheet = false },
            onDismissHost = {
                showSheet = false
                onDismissHost()
            },
        )
    }
}

@Composable
internal fun ChatExtensionsContent(
    conversation: Conversation,
    assistant: Assistant,
    settings: Settings,
    navigation: ExtensionPickerNavigation,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversationInjections: (Set<Uuid>, Set<Uuid>) -> Unit,
    onDismissHost: () -> Unit,
    modifier: Modifier = Modifier,
    scopeBanner: (@Composable (ExtensionTab) -> Unit)? = null,
) {
    val navController = LocalNavController.current
    ExtensionSelector(
        assistant = assistant,
        settings = settings,
        onUpdate = onUpdateAssistant,
        conversation = conversation,
        onUpdateConversation = { updated ->
            onUpdateConversationInjections(updated.modeInjectionIds, updated.lorebookIds)
        },
        modifier = modifier,
        navigation = navigation,
        scopeBanner = scopeBanner,
        onNavigateToQuickMessages = {
            onDismissHost()
            navController.navigate(Screen.QuickMessages)
        },
        onNavigateToPrompts = {
            onDismissHost()
            navController.navigate(Screen.Prompts)
        },
        onNavigateToWorldbooks = {
            onDismissHost()
            navController.navigate(Screen.Worldbooks)
        },
        onNavigateToSkills = {
            onDismissHost()
            navController.navigate(Screen.Skills)
        },
    )
}

@Composable
internal fun ChatExtensionsSheet(
    conversation: Conversation,
    assistant: Assistant,
    settings: Settings,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversationInjections: (Set<Uuid>, Set<Uuid>) -> Unit,
    onDismiss: () -> Unit,
    onDismissHost: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val navigation = remember { ExtensionPickerNavigation() }
    val dismissForManagement = {
        onDismiss()
        onDismissHost()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Detail Back belongs to ExtensionSelector; scrim/swipe still dismiss the sheet.
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !navigation.isDetail),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .padding(horizontal = 16.dp),
        ) {
            ChatExtensionsContent(
                conversation = conversation,
                assistant = assistant,
                settings = settings,
                navigation = navigation,
                onUpdateAssistant = onUpdateAssistant,
                onUpdateConversationInjections = onUpdateConversationInjections,
                onDismissHost = dismissForManagement,
                modifier = Modifier.weight(1f),
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

/** 扩展 tile（配置盒两列网格）：与 [ChatExtensionsRow] 共用同一面板与计数口径。 */
@Composable
internal fun ChatExtensionsTile(
    assistant: Assistant,
    conversation: Conversation,
    settings: Settings,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversationInjections: (Set<Uuid>, Set<Uuid>) -> Unit,
    onDismissHost: () -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    var showSheet by remember { mutableStateOf(false) }
    val activeCount = chatExtensionsActiveCount(assistant, conversation)

    ConfigTile(
        modifier = modifier.fillMaxWidth(),
        spec = ConfigTileSpec(
            icon = HugeIcons.Package,
            label = stringResource(R.string.assistant_page_tab_extensions),
            supporting = activeCount.takeIf { it > 0 }
                ?.let { stringResource(R.string.chat_config_sheet_extensions_active, it) },
            onClick = {
                if (onClick != null) {
                    onClick()
                } else {
                    showSheet = true
                }
            },
        ),
    )

    if (onClick == null && showSheet) {
        ChatExtensionsSheet(
            conversation = conversation,
            assistant = assistant,
            settings = settings,
            onUpdateAssistant = onUpdateAssistant,
            onUpdateConversationInjections = onUpdateConversationInjections,
            onDismiss = { showSheet = false },
            onDismissHost = {
                showSheet = false
                onDismissHost()
            },
        )
    }
}
