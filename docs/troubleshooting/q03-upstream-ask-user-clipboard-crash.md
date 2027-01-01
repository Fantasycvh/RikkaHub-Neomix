# Q：上游 RikkaHub 询问栏长按选项崩溃，本仓是否受影响？

## 结论

- **归属上游**：用户反馈的上游 `ask_user` 询问栏长按/选词异常，对应本仓既有上游台账中的 [#2518](https://github.com/rikkahub/rikkahub/issues/2518)。2026-12-31 的台账快照记为 open；本记录未联网刷新该 issue 的当前状态。
- **本仓结论**：在本仓 `master` 的已查源码范围内，不存在该异常要求的前提——生产代码没有把自定义 `QuoteClipboard` 作为 `LocalClipboard` 注入。询问栏使用原生 `OutlinedTextField`，划选引用只定制选区工具栏和回调。
- **处理决定**：不修改生产代码，不新增修复提交，也不回移上游的自定义剪贴板包装。
- **证据边界**：结论来自源码核对和 7 项 JVM 测试；本次没有在真机上复现长按，也没有运行上游 APK，不能据此排除其他原因导致的设备端选择工具栏异常。

## 上游反馈与现象

反馈信息为 `Thread: main` 上的 `IllegalArgumentException`：

```text
Extracting native reference is only supported from
androidx.compose.ui.platform.AndroidClipboard instances
but received me.rerere.rikkahub.ui.components.message.QuoteClipboard
```

关键的调用路径（节选）：

```text
TextFieldSelectionManager.updateClipboardEntry
  -> ScaleKt.getNativeClipboardManager
TextFieldSelectionManager.showSelectionToolbar
  -> TextFieldSelectionManager$touchSelectionObserver$1.onEnd / onStop
  -> SelectionManagerKt.touchSelectionFirstPress
  -> SuspendingPointerInputModifierNodeImpl.onPointerEvent
```

异常发生在长按建立文本选区、准备显示选择工具栏的阶段，而不是回答提交、网络请求或工作区重置阶段。原始堆栈下半段同时出现 `WorkspaceDetailVM$resetSandbox$1` 和 `mcp4k.client.Client$connect$3` 等与选区工具栏不相邻的帧；这些帧不足以支持「工作区重置」或 MCP 连接触发本次崩溃的判断，也可能是优化后的堆栈重排或映射失真。根因证据是异常类型及消息，以及其上方连续的选择管理器帧。

### 为什么会抛出这个异常

Compose 的 Android 文本选择管理器要从当前 `LocalClipboard` 取出原生 `AndroidClipboard` 引用，以更新选择工具栏的剪贴板行为。运行时收到的是自定义 `QuoteClipboard`，无法强转为原生实现，因此类型不匹配直接抛异常。这里的 `QuoteClipboard` 是报告所对应构建中的剪贴板包装；不是本仓存在同名类。

本仓 [上游分析台账](../planning/upstream-analysis.md) 将这种写法关联到上游 `090f23017` 的 ActionMode 拦截方案，并据此决定不跟该提交。本次在本地浅克隆里不能检出 `090f23017`，因此没有独立复核上游提交的具体实现；「归因于自定义剪贴板包装」由反馈的异常信息支持，「对应上游哪次提交」沿用已有台账记录。

## 本仓排查

排查基线为 `223f90be8a`（2026-12-31 的上游评估点，也是实际运行相关 JVM 测试的树）；补记时复核至 `1ba9e42e9e`（2027-01-01）。两次核查之间只有与文本选择无关的性能提交。

| 检查点 | 本仓实现 | 对异常前提的影响 |
| --- | --- | --- |
| 自定义剪贴板类 | 跟踪的生产、测试源码中均无 `QuoteClipboard` | 报告中的包装类不在本仓 |
| `LocalClipboard` 注入 | 生产源码没有 `LocalClipboard provides`；仅设备测试使用隔离替身 | 应用运行时没有用非原生实现替换 `LocalClipboard` |
| 划选引用工具栏 | [SelectableContent.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/SelectableContent.kt#L110-L131) 使用 `LocalTextToolbar` 与引用工具栏，provider 内恢复原始 `LocalTextToolbar` 给子组件 | 改的是工具栏通道，不是 `LocalClipboard` |
| 引用工具栏实现 | [QuoteTextToolbar.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/QuoteTextToolbar.kt#L62-L93) 实现 `BetterSelectionTextToolbar`，拦截 ActionMode 菜单 | 不是 `androidx.compose.ui.platform.Clipboard` 的实现，不进入 `LocalClipboard` |
| 复制与引用动作 | [SelectionContainer.kt](https://github.com/Fantasycvh/bettertext/blob/deb43d3b5e7f1517d9c4732c0803654516046291/text/src/main/java/me/rerere/bettertext/text/SelectionContainer.kt#L187-L215) 直接使用 `LocalClipboard.current`；复制写入系统剪贴板，引用读取选区文本后回调并清除选区 | 引用不依赖剪贴板，也未包装剪贴板 |
| 询问栏单选、多选与自由回答 | [ChatMessageTools.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessageTools.kt#L660-L775) 的选项是 `FilterChip`，三个自定义回答框在 688、730、766 行使用 `OutlinedTextField` | 未给这些输入框注入自定义剪贴板 |
| 输入框实际委托 | [AppSkinComponents.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/AppSkinComponents.kt#L176-L192) 的文本输入框直接委托 Material 3 `OutlinedTextField` | 没有隐藏的剪贴板替换 |

`SelectableContent.kt` 中对 `LocalTextToolbar` 的覆盖及恢复属于选区菜单实现；`LocalTextToolbar` 与 `LocalClipboard` 是两个不同的组合局部值。仅恢复前者不会使自定义剪贴板合法，本仓也根本未注入后者。

### 验证记录

在基线 `223f90be8a` 上运行（关闭 Web 打包，仅验证 JVM 侧）：

```powershell
./gradlew.bat :app:testDebugUnitTest --tests "*QuoteTextToolbarTest" --tests "*ChatSelectionQuotePolicyTest" -x :web:buildWebUi --console=plain --offline
```

> **迁移注记（2027-01-01）**：上表与命令是基线 `223f90be8a` 的历史验证记录，当时 BetterText 尚内嵌为 `:bettertext-text`。现在源码已迁至独立 fork，`SelectionQuoteActionTest` 在 fork 克隆中运行 `./gradlew :text:testDebugUnitTest --tests "*SelectionQuoteActionTest"`；本仓只运行 `:app` 侧测试。

| 测试套件 | 结果 | 覆盖内容 |
| --- | --- | --- |
| `QuoteTextToolbarTest` | 3/3 通过 | 选区菜单更新、禁用引用与自动填充条件、引用文本归一化及清除选区 |
| `ChatSelectionQuotePolicyTest` | 2/2 通过 | 选区所属消息识别、多选与流式期间的引用限制 |
| `SelectionQuoteActionTest` | 2/2 通过 | 引用动作要求有效选区及回调，并转发选中分组 |

Gradle 构建成功，三组共 7 项通过，0 项失败或跳过。仓内另有真机用例 [SelectionQuoteDeviceTest.kt](../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/richtext/SelectionQuoteDeviceTest.kt)，覆盖真实 ActionMode 划选引用且不修改剪贴板；本次未执行，不能把上述 JVM 结果当成设备端复现证明。

### 后续边界

- 若上游或其他设备仍有长按异常，需要另附完整堆栈的首个应用帧、应用版本/提交、Android 版本和设备型号，核对报告构建是否包含剪贴板包装；本记录不能替代该设备上的复现。
- 本仓应继续保持：引用/toolbar 定制不替换 `LocalClipboard`；若需要新的选择菜单行为，优先沿用 `LocalTextToolbar` 和选区回调。此约束已记入 [上游台账](../planning/upstream-analysis.md)。
- 本记录是 2027-01-01 的本地排查快照，不代表已向上游仓库提交评论、PR 或更新 issue 状态。
