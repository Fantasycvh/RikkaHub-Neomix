package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import kotlin.math.roundToInt
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelType
import app.androidrik.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiBrain01
import me.rerere.hugeicons.stroke.AiEditing
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Clock02
import me.rerere.hugeicons.stroke.Cancel01
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.PersistedIntSetting
import app.androidrik.rikkahub.ui.pages.setting.components.MemoryConsolidationBudgetSettingsCard
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.OcrBackend
import app.androidrik.rikkahub.data.datastore.OcrDeepSeekPurpose
import app.androidrik.rikkahub.data.datastore.DEFAULT_OCR_DEEPSEEK_BASE_URL
import app.androidrik.rikkahub.data.datastore.OCR_DEEPSEEK_MAX_PAGES_LIMIT
import app.androidrik.rikkahub.ui.components.ai.ModelListSheet
import app.androidrik.rikkahub.ui.components.ai.ReasoningButton
import app.androidrik.rikkahub.ui.components.ai.rememberModelListState
import app.androidrik.rikkahub.ui.components.ui.FormItem
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.hooks.rememberSyncedPersistedTextFieldState
import app.androidrik.rikkahub.data.ai.compression.AUTO_COMPRESS_RETAIN_PERCENT_RANGE
import app.androidrik.rikkahub.data.ai.compression.AUTO_COMPRESS_THRESHOLD_PERCENT_RANGE
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_TARGET_TOKENS_RANGE
import app.androidrik.rikkahub.data.datastore.CONTEXT_IMAGE_LIMIT_RANGE
import app.androidrik.rikkahub.data.ai.compression.clamped
import app.androidrik.rikkahub.ui.components.ai.CompressPresetManageDialog
import app.androidrik.rikkahub.ui.components.ai.CompressPresetSelector
import app.androidrik.rikkahub.ui.components.ai.builtInCompressPresetNames
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchReveal
import app.androidrik.rikkahub.ui.pages.setting.search.rememberRevealTokenHighlight
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.utils.formatContextLength
import app.androidrik.rikkahub.utils.parseContextLengthInput
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel
import kotlin.uuid.Uuid

@Composable
fun SettingModelPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pagerState = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    val pendingReveal by SettingSearchReveal.pending.collectAsStateWithLifecycle()
    val initialReveal = remember { SettingSearchReveal.pending.value }
    val validModelFold = setOf(
        SettingAdvancedSection.MODEL_OCR_BACKEND,
        SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE,
    )
    val initialSection = initialReveal?.target?.foldId?.takeIf {
        initialReveal.target.route == Screen.SettingModels && it in validModelFold
    }
    var revealSection by remember { mutableStateOf<String?>(initialSection) }
    var revealToken by remember { mutableStateOf<Long?>(if (initialSection != null) initialReveal?.token else null) }
    LaunchedEffect(pendingReveal?.token) {
        val req = pendingReveal ?: return@LaunchedEffect
        val fold = req.target.foldId
        if (req.target.route == Screen.SettingModels && fold in validModelFold) {
            revealSection = fold
            revealToken = req.token
        }
    }

    GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
        containerColor = CustomColors.topBarColors.containerColor,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_model_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        bottomBar = {
            BottomAppBar(
                containerColor = CustomColors.cardColorsOnSurfaceContainer.containerColor
            ) {
                NavigationBarItem(
                    selected = pagerState.currentPage == 0,
                    onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                    icon = { Icon(HugeIcons.AiBrain01, null) },
                    label = { Text(stringResource(R.string.setting_model_page_tab_model)) }
                )
                NavigationBarItem(
                    selected = pagerState.currentPage == 1,
                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                    icon = { Icon(HugeIcons.AiEditing, null) },
                    label = { Text(stringResource(R.string.setting_model_page_tab_prompt)) }
                )
            }
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    ) { contentPadding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            when (page) {
                0 -> ModelSettingsPage(
                    settings = settings,
                    vm = vm,
                    contentPadding = contentPadding,
                    revealSection = revealSection,
                    revealToken = revealToken,
                )
                1 -> PromptSettingsPage(settings = settings, vm = vm, contentPadding = contentPadding)
            }
        }
    }
}

@Composable
private fun ModelSettingsPage(
    settings: Settings,
    vm: SettingVM,
    contentPadding: PaddingValues,
    revealSection: String? = null,
    revealToken: Long? = null,
) {
    val navController = LocalNavController.current
    val scrollState = rememberScrollState()
    var ocrExpanded by rememberSaveable(revealSection) {
        mutableStateOf(revealSection == SettingAdvancedSection.MODEL_OCR_BACKEND)
    }
    var overrideExpanded by rememberSaveable(revealSection) {
        mutableStateOf(revealSection == SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE)
    }
    val ocrHighlighted = rememberRevealTokenHighlight(
        revealToken?.takeIf { revealSection == SettingAdvancedSection.MODEL_OCR_BACKEND },
    )
    val overrideHighlighted = rememberRevealTokenHighlight(
        revealToken?.takeIf { revealSection == SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE },
    )
    var ocrSectionY by remember { mutableIntStateOf(-1) }
    var overrideSectionY by remember { mutableIntStateOf(-1) }
    var lastScrolledToken by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(revealSection, revealToken, ocrSectionY, overrideSectionY) {
        val token = revealToken ?: return@LaunchedEffect
        if (lastScrolledToken == token) return@LaunchedEffect
        val targetY = when (revealSection) {
            SettingAdvancedSection.MODEL_OCR_BACKEND -> ocrSectionY
            SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE -> overrideSectionY
            else -> -1
        }
        if (targetY >= 0) {
            lastScrolledToken = token
            scrollState.animateScrollTo(targetY)
            SettingSearchReveal.complete(token)
        }
    }
    // 非 Lazy 常驻 Column + imePadding 在 verticalScroll 之前（AGENTS TextField Host Rules）：
    // 本页全是静态配置项且含多处数字/上下文窗口输入框，不再使用 LazyColumn 以免键盘收缩视口裁出 item。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(scrollState)
            .padding(contentPadding + appSkinPagePadding(extraHorizontal = 8.dp)),
        verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
    ) {
        ModelCoreSelectionSection(settings = settings, vm = vm)
        ModelToolAutoApprovalSection(settings = settings, vm = vm)
        ModelMemorySection(settings = settings, vm = vm)
        ModelTitleGenerationSection(settings = settings, vm = vm)
        SuggestionModelSettingItem(
            settings = settings,
            vm = vm,
        )
        ModelSettingItem(
            title = stringResource(R.string.setting_model_page_translate_model),
            description = stringResource(R.string.setting_model_page_translate_model_desc),
            modelId = settings.translateModeId,
            providers = settings.providers,
            onSelect = { vm.updateSettings(settings.copy(translateModeId = it.id)) },
        )
        ModelSettingItem(
            title = stringResource(R.string.setting_model_page_ocr_model),
            description = stringResource(R.string.setting_model_page_ocr_model_desc),
            modelId = settings.ocrModelId,
            providers = settings.providers,
            onSelect = { vm.updateSettings(settings.copy(ocrModelId = it.id)) },
        )
        Column(
            modifier = Modifier.onGloballyPositioned {
                ocrSectionY = it.positionInParent().y.toInt()
            },
        ) {
            OcrBackendSettingItem(
                settings = settings,
                vm = vm,
                expanded = ocrExpanded,
                onExpandedChange = { ocrExpanded = it },
                highlighted = ocrHighlighted,
            )
        }
        ModelSettingItem(
            title = stringResource(R.string.setting_model_page_compress_model),
            description = if (settings.compressModelId == null) {
                // 已选「跟随当前对话模型」
                stringResource(R.string.setting_model_page_compress_model_follow)
            } else {
                // 预设为固定模型；提示清除后可改为跟随对话
                stringResource(R.string.setting_model_page_compress_model_desc) + "\n" +
                    stringResource(R.string.setting_model_page_compress_model_clear_hint)
            },
            modelId = settings.compressModelId,
            providers = settings.providers,
            onSelect = { vm.updateSettings(settings.copy(compressModelId = it.id)) },
            onClear = { vm.updateSettings(settings.copy(compressModelId = null)) },
            emptyText = stringResource(R.string.setting_model_page_compress_model_follow),
        )
        Column(
            modifier = Modifier.onGloballyPositioned {
                overrideSectionY = it.positionInParent().y.toInt()
            },
        ) {
            ContextLengthOverrideSetting(
                settings = settings,
                vm = vm,
                expanded = overrideExpanded,
                onExpandedChange = { overrideExpanded = it },
                highlighted = overrideHighlighted,
            )
        }
        AutoCompressSetting(
            settings = settings,
            vm = vm,
        )
        ContextImageLimitSetting(
            settings = settings,
            vm = vm,
        )
        ModelCardScaleSetting(
            settings = settings,
            vm = vm,
        )
    }
}

