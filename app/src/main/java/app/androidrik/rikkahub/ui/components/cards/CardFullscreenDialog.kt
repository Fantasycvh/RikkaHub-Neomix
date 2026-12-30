package app.androidrik.rikkahub.ui.components.cards

import app.androidrik.rikkahub.ui.components.visual.VisualCardActions
import app.androidrik.rikkahub.ui.components.visual.rememberVisualSvgExport
import app.androidrik.rikkahub.ui.components.visual.captureVisualFrame
import app.androidrik.rikkahub.ui.components.visual.rememberVisualReader
import android.webkit.WebView
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.androidrik.rikkahub.ui.components.charts.ChartEvent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopup
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopupAlignment
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopupPlacement
import app.androidrik.rikkahub.ui.components.ui.Tooltip
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.Download01
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Refresh03
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.WebDesign01

@Composable
internal fun CardFullscreenDialog(
    html: String,
    title: String,
    sourceLanguage: String,
    cardKey: CardKey,
    interaction: CardInteractionSpec?,
    allowExternalResources: Boolean,
    maxActiveCards: Int,
    onDismiss: () -> Unit,
    onChartEvent: ((ChartEvent, Long) -> Unit)? = null,
) {
    var source by rememberSaveable(cardKey.contentHash) { mutableStateOf(false) }
    var reloadEpoch by rememberSaveable(cardKey.contentHash) { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val vector = sourceLanguage.equals("svg", ignoreCase = true)
    val svgExport = rememberVisualSvgExport()
    val readSnapshot = rememberVisualReader(html, title, html) {
        captureVisualFrame(checkNotNull(webView), vector)
    }
    var menuExpanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val activity = LocalActivity.current
    val resources = LocalResources.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        val context = LocalContext.current
        val darkMode = LocalDarkMode.current
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkMode
                isAppearanceLightNavigationBars = !darkMode
            }
        }
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .heightIn(min = 56.dp)
                            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = HugeIcons.WebDesign01,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Tooltip(tooltip = { Text(title) }) {
                                Text(
                                    text = title,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Box {
                            IconButton(
                                enabled = !exporting,
                                onClick = { menuExpanded = true },
                            ) {
                                if (exporting) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(
                                        imageVector = HugeIcons.MoreVertical,
                                        contentDescription = stringResource(R.string.more_options),
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            ExpressivePopup(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                placement = ExpressivePopupPlacement.Below,
                                alignment = ExpressivePopupAlignment.End,
                            ) {
                                if (!source) webView?.let { view ->
                                    VisualCardActions(view, vector, readSnapshot, svgExport) { menuExpanded = false }
                                }
                                if (!source) {
                                    if (activity != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.card_action_save_png)) },
                                            enabled = webView != null && !exporting,
                                            onClick = {
                                                menuExpanded = false
                                                val preview = webView ?: return@DropdownMenuItem
                                                exporting = true
                                                scope.launch {
                                                    try {
                                                        val saved = CardImageExporter.saveToGallery(
                                                            context = context,
                                                            activity = activity,
                                                            webView = preview,
                                                            title = title,
                                                        )
                                                        if (saved) {
                                                            toaster.show(
                                                                resources.getString(R.string.card_export_success),
                                                                type = ToastType.Success,
                                                            )
                                                        } else {
                                                            toaster.show(
                                                                resources.getString(R.string.card_export_failed),
                                                                type = ToastType.Error,
                                                            )
                                                        }
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (_: Exception) {
                                                        toaster.show(
                                                            resources.getString(R.string.card_export_failed),
                                                            type = ToastType.Error,
                                                        )
                                                    } finally {
                                                        exporting = false
                                                    }
                                                }
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = HugeIcons.Download01,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.card_action_share_png)) },
                                        enabled = webView != null && !exporting,
                                        onClick = {
                                            menuExpanded = false
                                            val preview = webView ?: return@DropdownMenuItem
                                            exporting = true
                                            scope.launch {
                                                try {
                                                    CardImageExporter.sharePng(context, preview, title)
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (_: Exception) {
                                                    toaster.show(
                                                        resources.getString(R.string.card_share_failed),
                                                        type = ToastType.Error,
                                                    )
                                                } finally {
                                                    exporting = false
                                                }
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = HugeIcons.Share04,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                if (source) R.string.card_action_view_preview else R.string.card_action_view_source,
                                            ),
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        source = !source
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (source) HugeIcons.View else HugeIcons.Code,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.card_action_reload)) },
                                    onClick = {
                                        menuExpanded = false
                                        reloadEpoch++
                                        source = false
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = HugeIcons.Refresh03,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = HugeIcons.Cancel01,
                                contentDescription = stringResource(R.string.card_action_close_fullscreen),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                val fullscreenSlotToken = remember(source) { Any() }
                SafeCardSlotLayout(
                    visible = true,
                    slotToken = fullscreenSlotToken,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    contentModifier = Modifier.fillMaxSize(),
                ) {
                    if (source) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            CardSource(html = html, language = sourceLanguage)
                        }
                    } else {
                        CardPreview(
                            html = html,
                            sourceLanguage = sourceLanguage,
                            cardKey = cardKey,
                            allowExternalResources = allowExternalResources,
                            maxActiveCards = maxActiveCards,
                            fullscreen = true,
                            interaction = interaction,
                            onChartEvent = onChartEvent,
                            modifier = Modifier.fillMaxSize(),
                            reloadEpoch = reloadEpoch,
                            onWebViewChanged = { webView = it },
                        )
                    }
                }
            }
        }
    }
}
