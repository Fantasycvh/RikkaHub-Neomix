package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetDefaults
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 统一的 BottomSheet 退场控制器（纯状态机，可在 JVM 单测直驱）。
 *
 * 解决各处 `ModalBottomSheet` 各自手写关闭的三个常见问题：
 * 1. 直接调 `onDismiss()` 把 sheet 硬切出树，缺少下滑退场动画；
 * 2. 手写 `scope.launch { sheetState.hide(); onDismiss() }` 在动画被取消或抛异常时漏掉 `onDismiss()`，
 *    导致调用方布尔状态卡死；
 * 3. 快速连点「关闭/确认」按钮触发多次 `onDismiss()` 重入。
 */
class SheetDismissController(
    private val hide: suspend () -> Unit,
    private val onDismiss: () -> Unit,
) {
    private val dismissing = AtomicBoolean(false)

    val isDismissing: Boolean
        get() = dismissing.get()

    /**
     * 执行一次幂等退场：先跑完 [hide] 动画，无论成功、取消还是抛错都在 `NonCancellable`
     * 下保证调用一次 [onDismiss]。
     */
    fun dismiss(scope: CoroutineScope) {
        if (!dismissing.compareAndSet(false, true)) return
        scope.launch {
            try {
                runCatching { hide() }
            } finally {
                withContext(NonCancellable) {
                    onDismiss()
                }
            }
        }
    }
}

/**
 * 记住一个绑定到 [sheetState] 的统一退场回调：点击内部关闭/完成按钮时调用它，
 * 会先播放 `sheetState.hide()` 退场动画，结束后可靠回调 [onDismiss]（且防连点重入）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetDismiss(
    sheetState: SheetState,
    onDismiss: () -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val controller = remember(sheetState) {
        SheetDismissController(
            hide = { sheetState.hide() },
            onDismiss = { latestOnDismiss() },
        )
    }
    return remember(controller, scope) {
        { controller.dismiss(scope) }
    }
}

/**
 * 统一退场语义的 [ModalBottomSheet] 薄包装。
 *
 * 将带退场动画与防重入保护的 `dismiss` 函数透传给 [content]；
 * 外部点击遮罩/下拉手势仍走 Material3 原生退场后触发 [onDismissRequest]。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.windowInsets },
    properties: ModalBottomSheetProperties = ModalBottomSheetDefaults.properties,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    val dismiss = rememberSheetDismiss(sheetState = sheetState, onDismiss = onDismissRequest)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidth,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        tonalElevation = tonalElevation,
        scrimColor = scrimColor,
        dragHandle = dragHandle,
        contentWindowInsets = contentWindowInsets,
        properties = properties,
    ) {
        content(dismiss)
    }
}
