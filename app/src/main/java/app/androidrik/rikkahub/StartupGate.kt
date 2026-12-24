package app.androidrik.rikkahub

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import app.androidrik.rikkahub.ui.activity.RecoveryExportActions
import app.androidrik.rikkahub.ui.activity.RecoveryExportViewModel
import app.androidrik.rikkahub.ui.pages.agentrun.SubagentApprovalDialog
import app.androidrik.rikkahub.utils.SingletonImageLoaderGuard
import okhttp3.OkHttpClient

@Composable
internal fun AppStartupGateContent(
    okHttpClient: OkHttpClient,
    appRoutes: @Composable () -> Unit,
) {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .crossfade(true)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { okHttpClient },
                        cacheStrategy = { CacheControlCacheStrategy() },
                    )
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(SvgDecoder.Factory(scaleToDensity = true))
            }
            .build()
            .also { SingletonImageLoaderGuard.markInitialized() }
    }
    appRoutes()
    app.androidrik.rikkahub.ui.pages.agentrun.SubagentApprovalDialog()
}

/** Restoring 阻塞屏：换库 + Koin 完成前的全屏转圈。基础 Material 主题（不走 Koin）。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StartupBlockingScreen() {
    GateTheme {
        Box(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularWavyProgressIndicator()
                Text(
                    text = stringResource(R.string.startup_restore_running),
                    modifier = Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/**
 * 降级隔离的两个弹窗（design-db-downgrade-rebuild.md §4.5/§5，2026-10-31 拍板：弹窗需要）：
 * 1. [RikkaHubApp.DowngradeState.quarantined] 非空 = 本次启动发生了隔离 → 一次性告知（不可点外关闭）；
 * 2. 否则有可恢复隔离件 → 恢复提示：确认则 stage + 走 RestoreRestartGate 强制重启，
 *    「不再提示」写 dismissed.marker，备份页常驻入口仍可见（拍板：双入口）。
 */
@Composable
internal fun DowngradeDialogs(startupApp: RikkaHubApp) {
    val state by startupApp.downgradeState.collectAsState()
    val restoreExpired by startupApp.restoreExpiredNotice.collectAsState()
    val scope = rememberCoroutineScope()

    if (restoreExpired) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.startup_restore_expired_title)) },
            text = { Text(stringResource(R.string.startup_restore_expired_message)) },
            confirmButton = {
                TextButton(onClick = { startupApp.acknowledgeRestoreExpiredNotice() }) {
                    Text(stringResource(R.string.startup_downgrade_acknowledge))
                }
            },
        )
        return
    }

    val quarantined = state.quarantined
    if (quarantined != null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.startup_downgrade_quarantined_title)) },
            text = {
                Text(stringResource(R.string.startup_downgrade_quarantined_message, quarantined.schemaVersion))
            },
            confirmButton = {
                TextButton(onClick = { startupApp.acknowledgeDowngradeNotice() }) {
                    Text(stringResource(R.string.startup_downgrade_acknowledge))
                }
            },
        )
        return
    }

    val entry = state.recoverable.firstOrNull() ?: return
    val backupDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        .format(Date(entry.marker.quarantinedAt))
    // 失败信息内联展示（本层在 Toaster provider 之外；弹窗失败不关，内联比 toast 直观）
    var restoreError by remember { mutableStateOf<String?>(null) }
    val unknownError = stringResource(R.string.startup_downgrade_unknown_error)
    val baseMessage = stringResource(R.string.startup_downgrade_recoverable_message, backupDate, entry.marker.schemaVersion)
    val errorSuffix = restoreError?.let { stringResource(R.string.startup_downgrade_restore_error_suffix, it) } ?: ""
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.startup_downgrade_recoverable_title)) },
        text = {
            Text(baseMessage + errorSuffix)
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    startupApp.restoreDowngradeEntry(entry).onFailure { e ->
                        restoreError = e.message ?: unknownError
                    }
                }
            }) { Text(stringResource(R.string.startup_downgrade_restore_and_restart)) }
        },
        dismissButton = {
            TextButton(onClick = {
                scope.launch { startupApp.dismissDowngradeEntry(entry) }
            }) { Text(stringResource(R.string.startup_downgrade_dont_ask_again)) }
        },
    )
}

/** Failed 阻塞屏：applyIfPending 可重试；Koin/Room 失败只能重启进程。 */
@Composable
internal fun StartupFailedScreen(state: StartupState.Failed, onRetry: () -> Unit) {
    GateTheme {
        val export: RecoveryExportViewModel = viewModel()
        Box(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 32.dp),
            ) {
                Text(
                    text = if (state.canRetry) {
                        stringResource(R.string.startup_restore_failed, state.message)
                    } else {
                        stringResource(R.string.startup_restore_failed_exit, state.message)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (state.canRetry) {
                    Button(onClick = onRetry, enabled = !export.busy) {
                        Text(stringResource(R.string.startup_restore_retry))
                    }
                }
                RecoveryExportActions(export)
            }
        }
    }
}

/** Koin 之外的兜底主题：仅随系统深浅色取默认配色，不解析任何 Koin 依赖。 */
@Composable
internal fun GateTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(),
        content = content,
    )
}
