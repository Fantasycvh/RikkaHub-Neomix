# 权限请求组件（permission）

本目录提供基于 Compose / Activity Result API 的运行时权限请求封装，包名为 `app.androidrik.rikkahub.ui.components.ui.permission`。核心文件：

- `PermissionTypes.kt`：`PermissionInfo`、`PermissionStatus`、`PermissionResult` 等数据类型，以及预置权限项（`PermissionCamera`、`PermissionRecordAudio`、API 33+ 的 `PermissionNotification`、API 37+ 的 `PermissionLocalNetwork`）。
- `RememberPermissionState.kt`：`rememberPermissionState` 多个重载，创建并绑定 `ActivityResultLauncher` 与生命周期刷新。
- `PermissionState.kt`：权限状态与请求方法。
- `PermissionManager.kt`：`PermissionManager(permissionState) { ... }` 组合函数——**只负责按需弹出权限说明对话框并执行 `content()`**，本包**没有 `PermissionCheck` 组件**，授权/拒绝分支由调用方自行组合 UI。

## 基本用法

### 单个权限

`rememberPermissionState` 单权限重载的参数为 `permission`、`displayName`、`usage`、`required`（`displayName` 必填）：

```kotlin
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionInfo
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionManager
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionStatus
import app.androidrik.rikkahub.ui.components.ui.permission.rememberPermissionState

@Composable
fun CameraScreen() {
    val state = rememberPermissionState(
        permission = android.Manifest.permission.CAMERA,
        displayName = { Text("相机") },
        usage = { Text("用于拍照或录制视频") },
        required = true,
    )

    PermissionManager(permissionState = state) {
        if (state.permissionStates[android.Manifest.permission.CAMERA] == PermissionStatus.Granted) {
            Text("相机已授权（在此放置相机预览）")
        } else {
            Button(onClick = { state.requestPermission(android.Manifest.permission.CAMERA) }) {
                Text("请求相机权限")
            }
        }
    }
}
```

### 多个权限

也可以传 `Set<PermissionInfo>`。因为 `rememberPermissionState` 以 `permissions` 作为 `remember` 的 key，动态构造集合时建议用 `remember { ... }` 固定引用：

```kotlin
val permissions = remember {
    setOf(
        PermissionInfo(
            permission = android.Manifest.permission.CAMERA,
            displayName = { Text("相机") },
            usage = { Text("用于拍摄照片") },
            required = true,
        ),
        PermissionInfo(
            permission = android.Manifest.permission.RECORD_AUDIO,
            displayName = { Text("麦克风") },
            usage = { Text("用于录制声音") },
            required = false,
        ),
    )
}
val mediaState = rememberPermissionState(permissions)

PermissionManager(permissionState = mediaState) {
    if (mediaState.allRequiredPermissionsGranted) {
        Text("必需权限已就绪")
    } else {
        Button(onClick = { mediaState.requestPermissions() }) {
            Text("授予所需权限")
        }
    }
}
```

## API 速查

`PermissionInfo`：

- `permission: String`（权限字符串）
- `displayName: @Composable () -> Unit`（权限名称，必填，用于说明对话框展示）
- `usage: @Composable () -> Unit`（用途说明）
- `required: Boolean = false`

`PermissionState` 常用属性与方法：

- 状态：`permissionStates: Map<String, PermissionStatus>`、`allPermissionsGranted`、`allRequiredPermissionsGranted`、`deniedPermissions`、`permanentlyDeniedPermissions`
- 方法：`requestPermissions()`、`requestPermission(permission)`、`updatePermissionStates()`、`refreshPermissionStates()`、`openAppSettings()`
- 枚举 `PermissionStatus`：`NotRequested`、`Granted`、`Denied`、`DeniedPermanently`

## 注意事项

1. 必须在 `ComponentActivity` 内调用 `rememberPermissionState`（内部通过 `LocalActivity` 强转，非 Activity 宿主会抛异常）。
2. 权限仍需在 `AndroidManifest.xml` 中声明。
3. 权限说明对话框的弹出与「去设置」引导由 `PermissionManager` 统一处理；不要把 `PermissionManager` 省略后又期待 `requestPermissions()` 自动展示说明弹窗。
4. 应用从后台回到前台（`ON_START` / `ON_RESUME`）会自动刷新状态，覆盖用户在系统设置页手动改权限的场景。
