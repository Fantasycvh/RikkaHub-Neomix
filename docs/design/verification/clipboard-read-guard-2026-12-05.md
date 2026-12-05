# 剪贴板读取兜底插桩与真机验收（2026-12-05）

对应 `docs/peer-verdicts-2026-11-08.md` D5（BiliPai `371166ba2`）。判决要求「先真机复现，再决定是否 ASM 插桩」；本轮完成了复现、插桩、真机验收。

## 一、复现

设备：Redmi `23076RA4BC`，Android 15（SDK 35），arm64-v8a。
拒绝方式：`adb shell appops set --uid app.androidrik.rikkahub.debug READ_CLIPBOARD deny`。

包级 deny 会被 uid 级 `foreground` 模式盖过，读仍成功；必须用 `--uid` 才稳定复现。复现后两条崩溃路径都不经过应用代码：

| # | 触发 | 崩溃链 |
| --- | --- | --- |
| ① | 长按输入框开选择菜单 | `ClipboardPasteState.update()` → `ClipboardManager.hasPrimaryClip()` → `SecurityException` |
| ② | 无障碍服务取节点树（TalkBack 在前台） | `AndroidComposeViewAccessibilityDelegateCompat.populateAccessibilityNodeInfoProperties` → `AndroidClipboardManager.hasText()` → `getPrimaryClipDescription()` → `SecurityException` |

两条都在 Compose 库内，应用层 `try/catch` 兜不住；`ClipboardTool`、终端粘贴、翻译页「从剪贴板读取」这类自有读取点则可以直接降级。

## 二、插桩方案

`build-logic` 新增 `ClipboardReadGuard`（`AsmClassVisitorFactory`）+ `ClipboardReadGuardPlugin`（`rikkahub.clipboard.guard`，仅在 `com.android.application` 上生效）：

- `InstrumentationScope.ALL`：目标类在依赖里，`PROJECT` 范围不会覆盖；本轮首次构建未生效就是这个原因。
- `setAsmFramesComputationMode(COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS)`：加了 try/catch 改变了控制流，栈帧必须重算。
- 类名归一化 `/` → `.`：依赖侧 `ClassData.className` 给的是内部名，不归一化匹配不上。
- 目标方法缺失 → `visitEnd` 抛 `IllegalStateException` 让构建失败，避免 Compose 升级后补丁静默失效。

方法体整体套 `catch (SecurityException)`，按签名返回固定降级值：

| 类.方法 | 降级返回值 |
| --- | --- |
| `AndroidClipboardManager.hasText()Z` | `false` |
| `AndroidClipboardManager.getText()Landroidx/compose/ui/text/AnnotatedString;` | `null` |
| `AndroidClipboardManager.getClip()Landroidx/compose/ui/platform/ClipEntry;` | `null` |
| `ClipboardUtils.hasText(Landroidx/compose/ui/platform/Clipboard;)Z` | `false` |
| `ClipboardPasteState.update(Lkotlin/coroutines/Continuation;)Ljava/lang/Object;` | `kotlin.Unit.INSTANCE` |

两点形态判断：

- `ClipboardUtils.hasText(Clipboard)` 是 `static`，静态方法同样能套 try/catch；只有 abstract/native 才让补丁失效，断言据此放宽（首次构建失败即卡在这里）。
- 写入（`setText` / `setClip`）被拒时不抛，不做兜底。`ClipboardUtils.hasText(ClipEntry)` 是有意不碰的一层：它只对已取到的 entry 做 MIME 判断，不触原生读。

## 三、应用层同类读取点

| 位置 | 处理 |
| --- | --- |
| `ContextUtil.readClipboardText()` | 拆出 `readClipboardTextOrNull()`，`SecurityException` → `null` 并 `Log.w`；原函数返回空串保持兼容 |
| `ClipboardTool`（AI 读剪贴板） | 拒绝时返回 `{"text":"","error":"clipboard_unavailable"}`，不假装剪贴板为空 |
| 终端 `onPasteTextFromClipboard` | 拒绝时 no-op，不崩在粘贴动作里 |
| 翻译页「从剪贴板读取」 | 拒绝时 toast `clipboard_read_unavailable`（三语新增） |

## 四、静态校验（最终 APK）

`dexdump -d` 逐类核对：

- `AndroidClipboardManager`：`getClip` / `getText` / `hasText` 均 `catches: 1`，handler 为 `move-exception` 后返回 `0`/`null`。
- `ClipboardUtils.hasText(Clipboard)`：`catches: 1`。
- `ClipboardPasteState.update`：`catches: 1`。
- `ClipboardUtils.hasText(ClipEntry)`：`catches: (none)`，符合预期。

## 五、真机验收

debug 探针 `PasteMenuProbeActivity`（debug source set，release 不含）渲染 Compose 输入框，`seed=true` 先写入 `clipboard-text`，再长按开菜单。

| appops | 输入框 API | 菜单「贴上」 | 前台 | 崩溃 |
| --- | --- | --- | --- | --- |
| allow | `BasicTextField(value=)` | 有（贴上 / 全部选取 / 自动填入） | 是 | 无 |
| deny | `BasicTextField(value=)` | 无（只剩余两项） | 是 | 无 |
| allow | `BasicTextField(state=)` | 有 | 是 | 无 |
| deny | `BasicTextField(state=)` | 无 | 是 | 无 |
| deny | `BasicTextField(value=)` | 无 | 是，TalkBack 已绑定（`dumpsys accessibility` 列出 `Service[label=TalkBack, eventTypes=TYPES_ALL_MASK]`） | 无 |

判定：拒绝时降级为「剪贴板里没有文本」，菜单少一项而非崩溃；允许时功能无回归。修复前同一操作（deny + 长按）必崩，与本轮 0 次 `FATAL EXCEPTION` 形成对照。

> 复测时确认 `appops get` 同时显示 `Uid mode: READ_CLIPBOARD: deny` 才有效。重新 `adb install` 后包级设置可能回落到 `default`，只改包级不生效。

## 六、构建与测试

- **web-ui 已补齐**：`pnpm` 实际装在 `C:\Users\Lenovo\AppData\Local\pnpm`（10.33.0，未进 PATH），`web-ui/node_modules` 为空。直连 `registry.npmjs.org` 大量 `ECONNRESET`/502，改用 `--registry=https://registry.npmmirror.com` 后 608 个依赖装齐；`pnpm run build` → `:web:buildWebUi` 通过，产物与仓库中已提交的 `web/src/main/resources/static` 字节一致（`git status` 无 diff），说明静态资源可以按需重建而非只能沿用旧产物。
- `./gradlew :app:assembleDebug`（不再跳过 web 任务）通过，APK 内含 `static/assets/*` 资源。
- 全量清理后重跑（删 `app/build`、`build-logic/build`、`.gradle`）才会让新插件生效；此前复用旧产物导致插桩「看似没跑」。
- `:app:testDebugUnitTest`：4450 例，4 失败、2 跳过。4 例全部是 ChatService 护栏 reset 的源码扫描断言（`RuleReminderWiringTest` ×2、`ThinkingDegenerationWiringTest`、`TurnBackgroundTaskCancelGuardTest`），断言对象 `app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt` 本次未改动（工作区 diff 为空，文件仍有 6 处直接 `reset()`），属基线既有失败，与剪贴板改动无关。

## 七、遗留

- `pnpm` 不在 PATH：跑 `:web:buildWebUi` 前需 `PATH="C:\Users\Lenovo\AppData\Local\pnpm:$PATH"`，且 npm registry 建议显式指镜像源。
- `PasteMenuProbeActivity` 保留作手动回归探针（debug only），后续 Compose 升级后可复跑本表。
