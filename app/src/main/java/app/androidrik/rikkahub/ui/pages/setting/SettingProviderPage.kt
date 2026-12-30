package app.androidrik.rikkahub.ui.pages.setting

import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.DragDropHorizontal
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Cancel01
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachIndexed
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.DEFAULT_MODEL_CARD_SCALE
import app.androidrik.rikkahub.data.datastore.ProviderCategory
import app.androidrik.rikkahub.data.datastore.category
import app.androidrik.rikkahub.ui.components.ai.CatalogAutoRefreshEffect
import app.androidrik.rikkahub.ui.components.ai.CatalogBatchControls
import app.androidrik.rikkahub.ui.components.ai.CatalogProviderStatus
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AutoAIIcon
import app.androidrik.rikkahub.ui.components.ui.Tag
import app.androidrik.rikkahub.ui.components.ui.TagType
import app.androidrik.rikkahub.ui.components.ui.cardGroupItemShape
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.DragOrderState
import app.androidrik.rikkahub.utils.reorderForDragByKey
import app.androidrik.rikkahub.utils.plus
import kotlin.uuid.Uuid
import org.koin.androidx.compose.koinViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor

@Composable
fun SettingProviderPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val providerCardScale = settings.displaySetting.providerCardScale.coerceIn(0.75f, 1.5f)
    CatalogAutoRefreshEffect(settings.providers)
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var searchQuery by remember { mutableStateOf("") }
    // 类别筛选：null 表示全部，只存内存状态不落设置；进详情页再返回时保留筛选（上游 db68fa6d4）
    var selectedCategory by rememberSaveable { mutableStateOf<ProviderCategory?>(null) }
    val lazyListState = rememberLazyListState()
    // 拖动只改本地顺序、松手才落盘：设置异步回流会把每帧移动改回去（抽搐，同 ModelList dc2a43003）
    val providerDragOrder = remember { DragOrderState<ProviderSetting>() }
    LaunchedEffect(searchQuery, selectedCategory) {
        // 搜索或类别筛选时拖拽与过滤显示脱钩，丢弃本地顺序
        if (searchQuery.isNotBlank() || selectedCategory != null) providerDragOrder.reset()
    }
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        providerDragOrder.onMove(settings.providers) { it.reorderForDragByKey(from.key, to.key) { provider -> provider.id } }
    }
    LaunchedEffect(settings.providers) { providerDragOrder.syncFromSource(settings.providers) }

    // 当前默认对话模型名（与设置首页同口径）：提供商页顶部反向链接卡展示
    val defaultChatModelName = remember(settings.chatModelId, settings.providers) {
        settings.findModelById(settings.chatModelId)?.let { model ->
            model.displayName.takeIf { it.isNotBlank() } ?: model.modelId.takeIf { it.isNotBlank() }
        }
    }

    val availableCategories = remember(settings.providers) {
        val present = settings.providers.map { it.category }.toSet()
        ProviderCategory.entries.filter { it in present }
    }
    // 该类别的最后一个提供商被删掉后回到全部
    val activeCategory = selectedCategory?.takeIf { it in availableCategories }
    LaunchedEffect(settings.init, selectedCategory, activeCategory) {
        if (!settings.init && activeCategory == null && selectedCategory != null) selectedCategory = null
    }
    val filteredProviders = remember(settings.providers, searchQuery, activeCategory) {
        settings.providers.filter { provider ->
            (activeCategory == null || provider.category == activeCategory) &&
                (searchQuery.isBlank() || provider.name.contains(searchQuery, ignoreCase = true))
        }
    }
    // 拖动按完整列表的下标写回，列表被过滤时下标对不上，因此筛选态禁用拖动排序
    val canReorder = searchQuery.isBlank() && activeCategory == null

    // 设置是异步写入的：等新提供商真正出现在列表里再滚过去；新建会跳详情页，所以状态要能跨页面保存
    var pendingScrollId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingScrollId, filteredProviders, canReorder) {
        val id = pendingScrollId ?: return@LaunchedEffect
        val index = filteredProviders.indexOfFirst { it.id.toString() == id }
        if (index >= 0) {
            // The default-model shortcut occupies the first slot in the unfiltered list.
            lazyListState.animateScrollToItem(if (canReorder) index + 1 else index)
            pendingScrollId = null
        }
    }

    fun addProvider(provider: ProviderSetting) {
        // 搜索词或类别可能把新提供商过滤掉，用户会以为「没加上」
        searchQuery = ""
        selectedCategory = null
        pendingScrollId = provider.id.toString()
        vm.updateSettings { latest ->
            latest.copy(providers = listOf(provider) + latest.providers)
        }
    }

    val handle = rememberSettingRevealHost(spec = providerPageSpec, settings = settings, onSelectTab = { }, onExpandFold = { }, pageTopAnchorId = providerPageSpec.pageTopAnchorId)
    CompositionLocalProvider(LocalSettingAnchorRegistry provides handle.registry, LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value) {
        GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = {
                        Text(text = stringResource(R.string.setting_provider_page_title))
                    },
                    navigationIcon = {
                        BackButton()
                    },
                    actions = {
                        AddButton { provider ->
                            addProvider(provider)
                            navController.navigate(
                                Screen.SettingProviderDetail(providerId = provider.id.toString())
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = pageGlassTopBarColors(CustomColors.topBarColors)
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor,
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .settingAnchor("SettingProvider.top")
            ) {
                // Search bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text(stringResource(R.string.setting_provider_page_search_providers)) },
                    leadingIcon = {
                        Icon(HugeIcons.Search01, contentDescription = null)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(HugeIcons.Cancel01, contentDescription = "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                )

                CatalogBatchControls(settings.providers, showAutoSwitch = true, modifier = Modifier.padding(horizontal = 16.dp))

                ProviderCategoryFilter(
                    categories = availableCategories,
                    selected = activeCategory,
                    onSelect = { selectedCategory = it },
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .imePadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp) +
                        PaddingValues(bottom = innerPadding.calculateBottomPadding()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    state = lazyListState,
                ) {
                    // 反向链接（原提案 P0-3）：查找模型→提供商后可直接回到「默认对话模型与提示词」，
                    // 搜索态下隐藏，避免把过滤结果挤出首屏。
                    if (canReorder) {
                        item(key = "default_chat_model_shortcut") {
                            DefaultChatModelShortcut(
                                modelName = defaultChatModelName,
                                onClick = { navController.navigate(Screen.SettingModels) },
                            )
                        }
                    }
                    items(
                        if (canReorder) providerDragOrder.pendingOrder ?: filteredProviders else filteredProviders,
                        key = { it.id },
                    ) { provider ->
                        ReorderableItem(
                            state = reorderableState,
                            key = provider.id
                        ) { isDragging ->
                            ProviderItem(
                                modifier = Modifier
                                    .scale(if (isDragging) 0.95f else 1f)
                                    .fillMaxWidth(),
                                cardScale = providerCardScale,
                                provider = provider,
                                dragHandle = {
                                    val haptic = LocalHapticFeedback.current
                                    IconButton(
                                        onClick = {},
                                        modifier = Modifier
                                            .then(
                                                if (canReorder) Modifier.longPressDraggableHandle(
                                                    onDragStarted = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                                    },
                                                    onDragStopped = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                                        providerDragOrder.onDragStopped { order ->
                                                            vm.updateSettings(settings.copy(providers = order))
                                                        }
                                                    }
                                                ) else Modifier
                                            )
                                    ) {
                                        Icon(
                                            imageVector = HugeIcons.DragDropHorizontal,
                                            contentDescription = null
                                        )
                                    }
                                },
                                onClick = {
                                    navController.navigate(Screen.SettingProviderDetail(providerId = provider.id.toString()))
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

// 新建时只选类型，其余配置到详情页里填
@Composable
private fun AddButton(onAdd: (ProviderSetting) -> Unit) {
    var showSheet by remember { mutableStateOf(false) }
    // 账号类（ChatGPT / Grok）也在新建入口里：它们的 API 格式由登录方式决定，
    // 不能像 API Key 类那样事后切换类型，只能从这里创建。
    val templates = remember {
        listOf(
            ProviderSetting.OpenAI(),
            ProviderSetting.Google(),
            ProviderSetting.Claude(),
            ProviderSetting.ChatGPT(),
            ProviderSetting.Grok(),
        )
    }

    IconButton(
        onClick = { showSheet = true },
        modifier = Modifier.settingAnchor("provider.add_provider"),
    ) {
        Icon(HugeIcons.Add01, "Add")
    }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            sheetState = rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.setting_provider_page_add_provider),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    templates.fastForEachIndexed { index, template ->
                        Surface(
                            onClick = {
                                showSheet = false
                                onAdd(template.copyProvider(id = Uuid.random()))
                            },
                            shape = cardGroupItemShape(index, templates.size),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AutoAIIcon(
                                    name = template.name,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = template.name,
                                    style = MaterialTheme.typography.titleMediumEmphasized,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = HugeIcons.ArrowRight01,
                                    contentDescription = null,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderItem(
    provider: ProviderSetting,
    modifier: Modifier = Modifier,
    cardScale: Float = DEFAULT_MODEL_CARD_SCALE,
    dragHandle: @Composable () -> Unit,
    onClick: () -> Unit
) {
    val baseDensity = LocalDensity.current
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = if (provider.enabled) {
                CustomColors.listItemColors.containerColor
            } else MaterialTheme.colorScheme.errorContainer,
        ),
        onClick = {
            onClick()
        }
    ) {
        // 卡片内容整体按 cardScale 等比缩放（dp+sp），只乘 density 不叠加系统字号缩放
        CompositionLocalProvider(
            LocalDensity provides Density(baseDensity.density * cardScale, baseDensity.fontScale)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutoAIIcon(
                    name = provider.name,
                    modifier = Modifier.size(40.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = provider.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                        CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.7f)) {
                            provider.shortDescription()
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Tag(type = if (provider.enabled) TagType.SUCCESS else TagType.WARNING) {
                            Text(stringResource(if (provider.enabled) R.string.setting_provider_page_enabled else R.string.setting_provider_page_disabled))
                        }
                        Tag(type = TagType.INFO) {
                            Text(
                                stringResource(
                                    R.string.setting_provider_page_model_count,
                                    provider.models.size
                                )
                            )
                        }
                        if (provider.name == "AiHubMix") {
                            Tag(type = TagType.INFO) {
                                Text(stringResource(R.string.setting_provider_page_aihubmix_discount))
                            }
                        }
                    }
                    CatalogProviderStatus(provider, compact = true)
                }
                dragHandle()
            }
        }
    }
}

/**
 * 提供商页顶部「默认对话模型与提示词」反向链接卡（原提案 P0-3）。
 * 与设置首页同名行同口径：展示当前 `chatModelId` 的模型名，点击回到 `Screen.SettingModels`。
 */
@Composable
private fun DefaultChatModelShortcut(
    modelName: String?,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = cardGroupItemShape(0, 1),
        color = CustomColors.listItemColors.containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = HugeIcons.AiMagic,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.setting_page_default_model),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = modelName ?: stringResource(R.string.setting_page_summary_unset),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = HugeIcons.ArrowRight01,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


@Composable
private fun ProviderCategoryFilter(
    categories: List<ProviderCategory>,
    selected: ProviderCategory?,
    onSelect: (ProviderCategory?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (listOf(null) + categories).forEach { category ->
            FilterChip(
                selected = category == selected,
                onClick = { onSelect(category) },
                label = { Text(category.label()) },
                shape = CircleShape,
            )
        }
    }
}

@Composable
private fun ProviderCategory?.label(): String = stringResource(
    when (this) {
        null -> R.string.setting_provider_page_category_all
        ProviderCategory.OFFICIAL -> R.string.setting_provider_page_category_official
        ProviderCategory.AGGREGATOR -> R.string.setting_provider_page_category_aggregator
        ProviderCategory.THIRD_PARTY -> R.string.setting_provider_page_category_third_party
        ProviderCategory.CUSTOM -> R.string.setting_provider_page_category_custom
    }
)
