package app.androidrik.rikkahub.ui.components.message

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.workspaceFilePath
import app.androidrik.rikkahub.utils.openFile
import com.dokar.sonner.Toast
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private const val TAG = "WorkspaceUriHandler"

// 本地文件基本瞬间导出完，超过这个时间才提示正在打开，免得闪一下
private val PROGRESS_DELAY = 300.milliseconds

/**
 * 消息与工作区预览使用的 [UriHandler]：指向工作区文件的链接导出到缓存目录后交给系统应用打开，其余链接走原来的处理。
 *
 * Markdown 组件会吞掉 openUri 抛出的异常，所以打不开时要在这里提示原因，否则点击看起来没有反应。
 */
@Composable
internal fun rememberWorkspaceUriHandler(workspaceId: String?): UriHandler {
    val context = LocalContext.current
    val resources = LocalResources.current
    val toaster = LocalToaster.current
    val fallback = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    // 仅在绑定工作区时取仓库，避免无 Koin 的预览环境组合期抛异常
    val workspaceRepository: WorkspaceRepository? = if (workspaceId != null) koinInject() else null
    return remember(context, resources, toaster, fallback, scope, workspaceRepository, workspaceId) {
        object : UriHandler {
            private var opening: Job? = null

            override fun openUri(uri: String) {
                val path = workspaceFilePath(uri, hasWorkspace = workspaceId != null)
                when {
                    path == null -> try {
                        fallback.openUri(uri)
                    } catch (e: Exception) {
                        showError(uri, e)
                    }

                    workspaceId == null || workspaceRepository == null -> toaster.show(
                        message = resources.getString(R.string.chat_message_link_no_workspace),
                        type = ToastType.Error,
                    )

                    // 远程工作区可能要等几秒，期间重复点击不再导出一遍
                    opening?.isActive != true -> opening = scope.launch {
                        openWorkspaceFile(workspaceRepository, workspaceId, path)
                    }
                }
            }

            private suspend fun openWorkspaceFile(
                repository: WorkspaceRepository,
                workspaceId: String,
                path: String,
            ) {
                var progressToast: Toast? = null
                val progressJob = scope.launch {
                    delay(PROGRESS_DELAY)
                    progressToast = toaster.show(
                        message = resources.getString(R.string.chat_message_link_opening),
                        duration = Duration.INFINITE,
                    )
                }
                try {
                    context.openFile(exportToCache(context, repository, workspaceId, path))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showError(path, e)
                } finally {
                    progressJob.cancel()
                    progressToast?.let(toaster::dismiss)
                }
            }

            private fun showError(target: String, error: Exception) {
                Log.w(TAG, "openUri: failed to open $target", error)
                toaster.show(
                    message = resources.getString(R.string.chat_message_link_open_failed, error.message ?: target),
                    type = ToastType.Error,
                )
            }
        }
    }
}

private suspend fun exportToCache(
    context: Context,
    workspaceRepository: WorkspaceRepository,
    workspaceId: String,
    path: String,
): File {
    val file = withContext(Dispatchers.IO) {
        // 按路径哈希分目录再保留原文件名：既防止 #2126 同名文件碰撞，又保留扩展名与 FileProvider 显示名
        val hash = path.hashCode().toUInt().toString(16)
        val dir = File(context.cacheDir, "workspace_share/$hash").apply { mkdirs() }
        File(dir, path.substringAfterLast('/').ifEmpty { "file" })
    }
    try {
        withContext(Dispatchers.IO) {
            file.outputStream().use { output ->
                workspaceRepository.exportRootfsFile(workspaceId, path, output)
            }
        }
    } catch (e: Throwable) {
        withContext(NonCancellable + Dispatchers.IO) { file.delete() }
        throw e
    }
    return file
}
