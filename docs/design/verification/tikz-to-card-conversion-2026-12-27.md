# 历史 TikZ 转现存卡片（缓存固化 + 原位回填）验证记录

日期：2026-12-27
状态：代码与 JVM 单测、静态审计通过；正式 Release 构建并安装到 PJX110
关联设计：[design-interactive-cards-and-selection-quote-2026-12-26.md](../drafts/design-interactive-cards-and-selection-quote-2026-12-26.md) §8.4

## 范围与背景

T1（包 5）移除原生 TeX 引擎后，历史 TikZ 仅剩 `TikzSvgCache` 只读 SVG 回放与源码卡片两档。为把历史 TikZ 衔接到现存图表体系（`chart_display` 工具、`html-card` / `svg` 卡片围栏），本次落地两条路径，**不重新引入任何 TeX 引擎、不改变默认原生图表设置**：

### P0：本地离线缓存固化 + 存储清理联动（零 Token）
- **精确区间定位**：`TikzBlockLocator`（纯 JVM）复用 `markdownCodeRegions` 与 `TikzDiagramDetector`，只匹配会进入 `TikzJax` 的三类块（闭合代码围栏、`$$`/`\[...\]` 块公式、行首裸环境），跳过行内代码、非 TikZ 围栏、未闭合围栏与 `python` 等编程语言围栏内的示例代码。`code` 经 `stripMathWrappers` + `normalizeDisplayMath` 处理，与聊天/导出计算 `TikzSvgCache` 缓存键的字符串口径一致（有导出 `extractTikzPlaceholders` 一致性单测）。
- **SVG → `svg` 围栏封装**：`TikzCardConversion.buildSvgFence` 剥离 XML 声明与 DOCTYPE、保留 `xmlns:xlink` 等命名空间；缺失 `viewBox` 时按数值 `width`/`height` 推导并格式化整数；写入 `max-width:100%;height:auto` 行内样式；在根节点下垫铺满 viewBox 的白底 `<rect>`，保证黑线笔画在透明卡片背景与暗色主题下可读；内部含三反引号时自动改用四反引号围栏。
- **写库安全**：`TikzCacheSolidifier` 用 `MessageNodeDAO` 的 `instr(...)` SQL 超集粗筛 + `conversation_id` 键集分页（避免边改边跳页），仅对 `parseValidTikzSvg` 校验通过的缓存 SVG 做替换；未命中缓存的 TikZ 原样保留；不触碰消息 `id`、`selectIndex`、拓扑和会话 `updateAt`；走 `ConversationRepository.updateConversation`（增量节点差集写、同事务同步文件引用与 FTS 索引）。正在生成的会话跳过，写后通过 `ChatService.refreshConversationsAfterLocalWrite` 刷新已加载 session 快照。
- **入口（2026-12-27 下午更新）**：`SettingStoragePage` 的 TikZ 缓存弹窗高亮主按钮默认为非破坏性的「仅固化到消息（保留缓存）」（实心 Button），下方依次为「固化预览并清理缓存」「直接清理缓存（保留自动归档）」「取消」；存储页顶部另有常驻「历史 TikZ 预览保护」卡片，无需打开清理弹窗即可直接一键固化。固化过程有进度弹窗并持有 `DataOperationLock(STORAGE_CLEANUP)` 互斥锁。

### P1：AI 转换提示词分流 + 用户确认后原位回填
- 三语 `tikz_convert_prompt` 改为按内容选择单一路径：标准折线/柱/散点优先 `chart_display`（需回填时输出 `html-card` 配本地 Chart.js）；几何/电路/化学/交换图优先 `svg`（需交互或公式时 `html-card` 配本地 KaTeX/mhchem）；明确禁止编造数值、禁止远程脚本/字体/图片。
- `CardChatHost` 新增默认方法 `requestTikzConvert(text, tikzCode)`（默认实现仍为 `fillInput(text, false)`，兼容卡片桥既有测试与调用方），`TikzJax` 源码卡片按钮改调该方法；仍**不自动发送**。
- `ChatPage` 记录待回填会话并在输入栏上方显示 `TikzBackfillBanner`：从新回复（非基线助手消息）中用 `TikzCardConversion.findBackfillFence` 提取首个可被 `HtmlCardSplitter`（关闭自动 HTML 渲染）识别为卡片的 `html-card`/`svg`/`svg-card` 围栏。用户点击「回填替换」后才由 `ChatVM.applyTikzBackfill` 原位替换包含该 `code` 的片段；「撤销替换」通过 `undoInMessage` 校验该 Text 部件未被二次编辑后字节级恢复原文。若 AI 使用 `chart_display` 工具出图，工具图已在回复中正常显示，不回填以免向历史消息注入可能缺少配对 `tool` 结果的 `Tool` part（规避后续 API 400 风险）。

## 验证结果

- JVM 单测：新增 `TikzCardConversionTest` 覆盖定位器边界、导出缓存键一致性、SVG 清洗/viewBox/白底/围栏长度、部分缓存固化与幂等、行内相邻边界、回填提取规则、回填与字节级撤销及二次编辑拒绝撤销。连同 `*Tikz*Test`、`*Card*Test`、`*HtmlCard*`、`*LatexEnv*Test` 共 **17 个测试类 131 项，0 失败 0 跳过**。
- 为 `MessageNodeDAO` 两个手实现 Fake（`FileRefSyncTest`、`ConversationNodeStoreIsolationTest`）补齐新增方法桩；常规 `:app:compileDebugKotlin` 编译通过。
- 静态门禁：`audit_ime_trap.py` `A=0, A′=0`（自测通过），`audit_docs_status.py` `L=0, P=0, N=0`。
- 三语 `strings.xml` 通过 XML 解析校验，`<svg>` 与 `\n` 已按 Android 资源规则转义。

## 边界与未覆盖项
- 未命中 `TikzSvgCache` 的历史 TikZ 离线无法在本机重新生成预览（引擎已移除），仍走 AI 重绘或保持源码卡片。
- 回填仅针对 `html-card`/`svg` 围栏，不会自动改写原文（需用户点击确认）；固化会把原生 Canvas 回放变为占用卡片池槽位的 WebView `svg` 卡片，因此默认提供「仅固化不清理」供用户先验证再清理缓存。
- 真机 UI 点击链路（存储弹窗按钮、横幅出现/替换/撤销）建议在 Release 装机后由用户按实际历史图做一次手动抽检。


---

## 追加：默认归档保护、弹窗默认主推项与显眼固化入口（2026-12-27 下午）

### 1. 默认归档保护（`TikzSvgCache`）
- 新增独立目录 `filesDir/tikz_archive/`（`ARCHIVE_DIR`），不属于 `StoragePaths.TIKZ_CACHE`，存储页「清理 TikZ 图表缓存」只清理 `tikz_cache`，不会删除归档目录。
- `TikzSvgCache.get()` 行为：命中 `tikz_cache` 时读出文本，并顺手把该 SVG 文件用 `java.nio.file.Files.createLink` **硬链接**进 `tikz_archive`（同一 `filesDir` 文件系统共享 inode，**不产生额外磁盘占用**；不支持硬链接时回退普通复制；失败只跳过保护不影响读取）；若 `tikz_cache` 未命中则**自动回查 `tikz_archive`**。
- `pinAllExisting(filesDir)`（经 `TikzCacheSolidifier.protectArchiveAndCount()` 在 IO 线程幂等执行）：进入存储页刷新时自动把尚未归档的全部缓存 SVG 保护起来，无需用户先打开每个会话。
- 效果：**消息正文一字不改、继续走原生 Canvas 零 WebView 池槽位回放、模型上下文 Token 不变**；清理 `tikz_cache` 后已保护预览照常显示。手动「固化到消息」读取 `TikzSvgCache.get()` 也因此能读到已归档的 SVG（即使缓存目录已清过）。

### 2. 三处 UI 入口
- **存储页清理弹窗**：`confirmButton` 中把非破坏性的「仅固化到消息（保留缓存）」设为实心 `Button` 主按钮；「直接清理缓存」标注为保留自动归档（红色文字区分破坏性操作）。同步修正了原「清理后必退回源码」的警告文案，避免误导。
- **存储页顶部常驻保护卡片**：位于存储概览卡下方，展示「历史 TikZ 预览保护」、已保护归档预览数量（`state.tikzArchiveCount`）以及一键「仅固化到消息（保留缓存）」主按钮。
- **消息内已缓存预览工具栏**：新增紧凑「固化」按钮（仅非导出且由 `ChatMessage` 提供的 `LocalTikzInlineSolidifyAction` 非空时出现）。点击弹确认框，确认后只替换当前这一条消息中匹配该 `code` 的 TikZ 片段：
  - 通过 `ChatMessage` 既有的 `onUpdate`（`ChatPage` 中带 `rejectMessageEditWhileGenerating` 守卫的编辑回调，执行 `vm.updateMessageNode` + `vm.saveConversationAsync()`）落库；
  - 纯计算在 `Dispatchers.IO` 完成，落库前校验目标消息 `parts` 未发生并发改动（若已被编辑则放弃本次写入），不改候选分支与消息 `id`。

### 3. 验证
- 新增 `TikzSvgCacheArchiveTest`（命中自动归档、删除整个 `tikz_cache` 目录后仍从归档读回、`pinAllExisting` 全量幂等、未缓存返回 null），连同 `*Tikz*Test`、`*StorageVM*`、`*ChatMessageEditGuard*`、`*Card*Test` 共 **18 个测试类 122 项 JVM 单测全部通过**。
- `:app:compileDebugKotlin` 与 `:app:compileReleaseKotlin` 串行编译通过；IME 审计 `A=0, A′=0`（自测通过），文档审计 `L=0, P=0, N=0`。
- `audit_longfile.py --fail-on-new` 仍报告存量未裁决项（如 `ChatMessage.kt` 在改动前 HEAD 已有 1299 行，属既有 48 项待裁决之一），本轮不代替人工裁决。
- 正式 Release（`assembleRelease`，含 R8 与 `lintVital`）装机结果见当日记录。
