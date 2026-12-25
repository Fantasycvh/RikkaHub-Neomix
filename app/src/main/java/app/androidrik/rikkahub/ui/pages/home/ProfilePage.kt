package app.androidrik.rikkahub.ui.pages.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import app.androidrik.rikkahub.IM_MODE_PREFERENCE
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.BackupReminderCard
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupIcon
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import app.androidrik.rikkahub.ui.components.ui.Greeting
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.components.ui.normalizeUserNicknameInput
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.hooks.EditStateContent
import app.androidrik.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import app.androidrik.rikkahub.ui.hooks.useEditState
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import app.androidrik.rikkahub.ui.theme.isReduced
import app.androidrik.rikkahub.utils.plus
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.TransactionHistory
import org.koin.androidx.compose.koinViewModel

/** IM 模式个人页：头像与昵称、备份提醒、常用模式快切和设置入口（支持 `embedded` 嵌入 IM 第 4 Tab）。 */
@Composable
fun ProfilePage(
    vm: ProfileVM = koinViewModel(),
    embedded: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val settings = LocalSettings.current
    val navController = LocalNavController.current
    val onUpdateDisplaySetting = vm::updateDisplaySetting
    val nicknameEditState = useEditState<String> { nickname ->
        onUpdateDisplaySetting { it.copy(userNickname = normalizeUserNicknameInput(nickname)) }
    }
    var imMode by rememberSharedPreferenceBoolean(IM_MODE_PREFERENCE, false)

    val listContent: @Composable (PaddingValues) -> Unit = { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + appSkinPagePadding(extraBottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
        ) {
            item(key = "hero") {
                ProfileHero(
                    settings = settings,
                    onEditNickname = { nicknameEditState.open(settings.displaySetting.userNickname) },
                    onUpdateDisplaySetting = onUpdateDisplaySetting,
                )
            }

            if (embedded) {
                item(key = "backup_reminder") {
                    BackupReminderCard(
                        settings = settings,
                        onClick = { navController.navigate(Screen.Backup) },
                    )
                }
            } else {
                item(key = "tiles") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BackupReminderCard(
                            settings = settings,
                            onClick = { navController.navigate(Screen.Backup) },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuickTile(
                                icon = HugeIcons.TransactionHistory,
                                label = stringResource(R.string.chat_page_history),
                                polygon = MaterialShapes.Cookie4Sided,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                onClick = { navController.navigate(Screen.History) },
                                modifier = Modifier.weight(1f),
                            )
                            QuickTile(
                                icon = HugeIcons.InLove,
                                label = stringResource(R.string.favorite_page_title),
                                polygon = MaterialShapes.Clover4Leaf,
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                onClick = { navController.navigate(Screen.Favorite) },
                                modifier = Modifier.weight(1f),
                            )
                            QuickTile(
                                icon = HugeIcons.ChartColumn,
                                label = stringResource(R.string.chat_drawer_statistics),
                                polygon = MaterialShapes.Sunny,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                onClick = { navController.navigate(Screen.Stats) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                item(key = "tools") {
                    CardGroup(title = { Text(stringResource(R.string.profile_page_tools)) }) {
                        entry(HugeIcons.Image02, labelRes = R.string.media_creation_title) {
                            navController.navigate(Screen.MediaCreationSessions)
                        }
                        entry(HugeIcons.LanguageCircle, labelRes = R.string.chat_page_menu_ai_translator) {
                            navController.navigate(Screen.Translator)
                        }
                        if (settings.taskCenterEnabled) {
                            entry(HugeIcons.CheckList, labelRes = R.string.task_center_title) {
                                navController.navigate(Screen.TaskCenter)
                            }
                        }
                    }
                }
            }

            item(key = "quick_modes") {
                CardGroup(title = { Text(stringResource(R.string.profile_quick_modes_title)) }) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_page_im_mode)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_im_mode_desc)) },
                        trailingContent = {
                            Switch(
                                checked = imMode,
                                onCheckedChange = { enabled ->
                                    imMode = enabled
                                    navController.applyImMode(enabled)
                                },
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_chat_input_interaction_mode_title)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.setting_display_page_chat_input_interaction_mode_desc))
                                SegmentedPill(
                                    options = ChatInputInteractionMode.entries,
                                    selectedOption = settings.displaySetting.chatInputInteractionMode,
                                    onOptionSelected = { mode ->
                                        onUpdateDisplaySetting { it.copy(chatInputInteractionMode = mode) }
                                    },
                                    optionToString = { mode ->
                                        when (mode) {
                                            ChatInputInteractionMode.STANDARD -> stringResource(R.string.setting_display_page_chat_input_mode_standard)
                                            ChatInputInteractionMode.HUB_RING -> stringResource(R.string.setting_display_page_chat_input_mode_hub_ring)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        },
                    )
                }
            }

            item(key = "settings") {
                CardGroup {
                    entry(HugeIcons.Settings03, labelRes = R.string.settings) {
                        navController.navigate(Screen.Setting)
                    }
                }
            }
        }
    }

    if (embedded) {
        listContent(contentPadding)
    } else {
        GlassTopBarScaffold(
            displaySetting = settings.displaySetting,
            topBar = {
                TopAppBar(
                    title = {},
                    navigationIcon = { BackButton() },
                    colors = pageGlassTopBarColors(CustomColors.topBarColors),
                )
            },
            containerColor = CustomColors.topBarColors.containerColor,
        ) { innerPadding ->
            listContent(innerPadding)
        }
    }

    nicknameEditState.EditStateContent { nickname, onUpdate ->
        AlertDialog(
            onDismissRequest = { nicknameEditState.dismiss() },
            title = { Text(stringResource(R.string.chat_page_edit_nickname)) },
            text = {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.chat_page_nickname_placeholder)) },
                )
            },
            confirmButton = {
                TextButton(onClick = { nicknameEditState.confirm() }) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { nicknameEditState.dismiss() }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            },
        )
    }
}

@Composable
private fun ProfileHero(
    settings: Settings,
    onEditNickname: () -> Unit,
    onUpdateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
) {
    val nickname = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) }
    val chrome = LocalComponentStyle.current.chrome
    val avatarShape = when (chrome) {
        ChromeStyle.EXPRESSIVE -> MaterialShapes.Cookie12Sided.toShape()
        ChromeStyle.IOS, ChromeStyle.HYPER_OS -> SmoothCornerShape(28.dp)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(8f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(16f)
        ChromeStyle.CLASSIC -> CircleShape
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        UIAvatar(
            name = nickname,
            value = settings.displaySetting.userAvatar,
            shape = avatarShape,
            onUpdate = { avatar -> onUpdateDisplaySetting { it.copy(userAvatar = avatar) } },
            modifier = Modifier.size(112.dp),
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onEditNickname)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = nickname,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = HugeIcons.PencilEdit01,
                contentDescription = stringResource(R.string.chat_page_edit_nickname),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Greeting(
            style = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
        )
    }
}

@Composable
private fun QuickTile(
    icon: ImageVector,
    label: String,
    polygon: RoundedPolygon,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chrome = LocalComponentStyle.current.chrome
    val reduced = LocalMotionTokens.current.isReduced
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed && !reduced) 12.dp else 22.dp,
        label = "profileTileCorner",
    )
    val tileShape = when (chrome) {
        ChromeStyle.EXPRESSIVE -> appSkinRoundedShape(corner.value)
        ChromeStyle.IOS, ChromeStyle.HYPER_OS -> SmoothCornerShape(16.dp)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(6f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(10f)
        ChromeStyle.CLASSIC -> MaterialTheme.shapes.large
    }
    val iconShape = when (chrome) {
        ChromeStyle.EXPRESSIVE -> polygon.toShape()
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(6f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(10f)
        else -> CircleShape
    }
    val border = when (chrome) {
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ChromeStyle.MINIMAL -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
        else -> null
    }

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = tileShape,
        color = MaterialTheme.colorScheme.surfaceBright,
        border = border,
        interactionSource = interactionSource,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 18.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(containerColor, iconShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(22.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun CardGroupScope.entry(icon: ImageVector, labelRes: Int, onClick: () -> Unit) = item(
    onClick = onClick,
    leadingContent = { CardGroupIcon(icon) },
    headlineContent = { Text(stringResource(labelRes)) },
)
