# 正则与世界书审查修复验收

用户批准修复 `27b38e391f..da85a75cf8` 审查发现的四项问题。本记录只覆盖该批修复，不代表全仓审计。

## 修复结果

1. `TavernRegexPromptTransformer` 跳过 `isProviderSigned()` 的 Reasoning；相邻的 `RegexOutputTransformer` 写入历史路径同样保护签名块。普通正文和无签名思考继续执行正则，不删除签名换取可编辑性。
2. `AssistantRegexCard` 的名称、模式、替换串、trim 文本使用 `saveable=false`。本地编辑态生命周期、去抖持久化、离开页面补写和草稿导出路径保持原有方式；折叠不销毁编辑态。
3. 有旧字段来源的规则保留 `legacyJavaReplacement=true`，继续委托 Kotlin/Java 字符串替换器处理 `$10`、`${name}`、转义、可选组和非法替换异常。ST 规则保持现有展开语义。DataStore V7 与旧备份迁移都写入该模式，未迁移旧对象运行时也识别；自有备份保留模型字段，独立正则 JSON 通过可选 `rikkaLegacyJavaReplacement` 扩展保留本仓往返语义，去重键区分两种模式。
4. 冻结时钟和 effect 由 `ConversationSession` 持有，跨单项批准、拒绝、批量审批续跑复用；新发送、重生成、手动续写经 `beginNewTurn` 清空。会话被回收时，审批恢复尝试经过哈希校验、包含最新用户消息的持久化前缀，否则排除本轮助手/工具尾部。群聊保持原有不启用持久时序的路径。

签名保护遵守 [Claude thinking 文档](https://platform.claude.com/docs/en/build-with-claude/extended-thinking) 的原样回放约束；本次没有更改提供商请求参数或模型配置。

## JVM 与静态验证

- App 针对性测试：24 个 suite、113 项，0 失败、0 跳过。覆盖全部正则引擎、深度、编辑、导入、黄金对拍、旧规则迁移、独立文件往返、草稿导出、世界书引擎/Repository/转换器及 ConversationSession。
- AI 模块 `ClaudeThinkingReplayTest`：5 项，0 失败、0 跳过。
- 新回归包括五种签名/加密元数据保护、Java 数字组歧义与转义对拍、迁移幂等、备份/独立 JSON 往返、反复审批冻结、新轮重置、会话回收、旧分支和过期前缀。
- `python scripts/audit_ime_trap.py`：A=0、A'=0；其余为既有非阻断提示。
- `git diff --check`：通过。

测试日志保存在工作区忽略目录 `build/regex-fixes-test.log`、`build/regex-fixes-ime-audit.log`。

## 设备验证

设备：23076RA4BC / Android 15，序列号 `b311c10e1a7d`。独立 application ID 为 `app.androidrik.rikkahub.regexverification.debug`，安装前核对 APK metadata；未覆盖日常应用。

同包 instrumentation 最终返回 **`OK (3 tests)`**，19.374 秒，三个用例均有 `INSTRUMENTATION_STATUS_CODE: 0`：

- 折叠卡片装载 110 万字符替换串后，实际 Compose `SaveableStateRegistry.performSave()` 快照长度低于 10,000 字符，同时导出草稿仍含完整替换串。
- 展开编辑后，持久层尚未回流时导出最新名称、模式和替换串。
- 折叠再展开后，注册的草稿提供器仍保留最新编辑值和全局 flag。

设备首次拒绝 USB 安装，用户允许后安装成功。首次运行被系统后台 Activity 启动限制阻塞（日志 `Abort background activity starts`）；改为由脚本在每项用例启动时用 ActivityScenario 相同的 MAIN/LAUNCHER Intent 显式打开隔离宿主，再完整重跑取得以上结果。没有修改系统权限或正式应用代码来迁就该限制。

本轮隔离包已卸载并确认不存在。构建脚本、metadata、最终 runner 输出保存在忽略目录 `build/regex-fixes-device/`；最终结果文件为 `instrumentation.log`，运行脚本为 `run_instrumented.py`。

## 用例补全增补（2026-12-10）

在不改生产代码的前提下，把验收清单里可由用例覆盖的项补齐；未提交、未推送。

新增/扩展：

- **A1 角色卡正则导入**：新增 fixture `app/src/test/resources/sillytavern/st-card-regex-parity-v2.json`（v2 卡、9 条脚本），并在 `SillyTavernCardRegexImportTest` 增加完整链路用例：`minDepth/maxDepth`、`runOnEdit`、`substituteRegex`、`trimStrings`、placement 1/2/6、camelCase 与 snake_case 混用、`\p{Lu}`、`\u{...}/u`、`$<name>`；变长 lookbehind 只要求单条隔离，不阻断其它规则。
- **B1–B5 世界书时序**：在 `WorldBookTimingEngineTest` 增加 Kelivo 同源向量：`delay→sticky→cooldown→重触发` 8 步序列（`[F,T,T,T,T,F,F,T]`）、同钟重试幂等、仅 cooldown 的触发/重试窗口、keyword delay 门控与重复命中不刷新 `activatedAt`。
- **A7 Android ICU 对拍**：新增 `app/src/androidTest/.../data/ai/regex/TavernRegexIcuDeviceTest.kt`，把 JVM 黄金向量（flags、`\p{Lu}`、`\u{...}/u`、命名组展开）搬到设备；不可移植的 var-length lookbehind 只验证单条隔离、不抛出。
- **D2 sandbox 链接**：核对后确认路径解析纯函数已由 `workspace/src/test/.../RootfsPathResolutionTest` 覆盖（bind mount 前缀、`/workspace` 映射、遍历拒绝、内核伪文件系统拒绝），本轮不重复造用例。

验证结果：

- JVM（定向选择）：`data.ai.regex.*`、`data.ai.worldbook.*`、`WorldBookTimingIntegrationTest`、`WorldBookTimingRepositoryTest`、`WorldBookApprovalResumeTest`，共 20 个 suite、93 项，0 失败。
- 真机：PJX110（序列号 `6c841f95`）同包隔离宿主 `app.androidrik.rikkahub.nativeverification.debug` 执行 `TavernRegexIcuDeviceTest`，返回 **`OK (4 tests)`**。
- 收尾：隔离宿主与残留 `.test` 包均已卸载；已重新构建普通 debug APK，outputs 恢复为 `app.androidrik.rikkahub.debug`。宿主构建用的 init script 与 manifest 位于忽略目录 `build/regex-icu-host/`。
- 仍未用例化、保持人工验收：A5/A8（真实 provider key）、C2（需人工交互的界面流程）、E1（真实在线模型请求）。

### 真实角色卡补验（2026-12-10，设备）

用设备当前位置的一张真实卡 `V1.01.png`（`/storage/emulated/0/Rikkahub_plus/测试文件/`）走完整导入流程，补上 fixture 之外的实测：

- 卡片：`帕斯卡莉亚`，`spec = chara_card_v3`，PNG 同时带 `chara` 与 `ccv3` 两个 tEXt chunk，294 KB；内嵌 `character_book` 1 条，`extensions.regex_scripts` 不存在。
- 设备/包：PJX110（`6c841f95`），本轮新构建的 `app.androidrik.rikkahub.debug`。
- 路径：设置 → 助手 → 添加 → 导入酒馆角色卡 (PNG) → 系统文件选择器 → 该文件 → 开场白选择“用这条”。
- 结果：助手“帕斯卡莉亚”导入成功并启用；自动生成的会话带首条开场白；对话背景使用卡图；扩展管理 → 世界书出现“帕斯卡莉亚 V1.01（1 条目）”且绑定到该助手；提示词页正则区域为空，与卡内无 `regex_scripts` 一致；logcat 无 FATAL 或导入异常。
- 截图（构建忽略目录）：`build/import-2-detail.png`、`build/import-3-list.png`、`build/import-7-worldbook.png`、`build/import-8-chat.png`。
- 本轮把该助手、内嵌世界书和会话留在 debug 应用数据中作为证据，未写入 release 应用。
- 附带发现（同一设备上既有的“直播界面”正则）：替换串是 ` ```html ` + 完整文档，脚本依赖酒馆助手桥 `getChatMessages/getCurrentMessageId` 与 jQuery `$`，本仓 WebView 不注入这些环境，预览会停在“正在加载…”。规则字段本身（无 `g` 只替换首处、`markdownOnly`、仅用户输入+AI 输出）与本仓语义一致，属卡侧 HTML 的环境依赖，不是导入或执行缺陷。证据：`build/now.png`、`build/live_status_replacement.txt`。自动转换方案已记录为候选并暂缓，见 `docs/design/drafts/design-tavern-regex-parity.md` 第十节。

## 已知边界

- **已经由旧 V7 删除来源字段的规则无法自动辨认来源。** 不把这些无标记规则一律切成 Java 模式，以免破坏新建 ST 规则。需要从含旧字段的迁移前备份重新迁移才能可靠恢复原模式。
- 外部 ST 客户端可能忽略 `rikkaLegacyJavaReplacement`，该扩展保证本仓导入/导出往返，不宣称外部执行器具备 Java 替换模式。
- 未持久化时钟且无内存 session 的手动续写，无法精确重建续写前的助手尾部，冷恢复回退到最近用户消息；正常进程内审批保留精确时钟。
- 没有在线模型请求验收，也没有在真实聊天界面跑完整工具审批。签名与时序结果来自源码调用链、JVM 测试；saved state 设备验证是实际 Compose 卡片的注册表快照检查，不冒充后台 Binder 崩溃复现。

四项修复与验收记录按功能边界分批本地提交；本轮不推送、不发布，不改版本号，保留预先存在的 Companion 文档和 `.workbuddy/` 改动。
