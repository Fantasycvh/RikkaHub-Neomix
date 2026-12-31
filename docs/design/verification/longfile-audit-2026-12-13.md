# 超过 800 行的源码盘点 · 2026-12-13

## 2026-12-16 进度复核

从 `749381a04c` 到 `1962cc82c5` 共 24 个本地提交，覆盖[前三轮 P1–P8](../completed/design-longfile-architecture-2026-12-13.md)、[第四轮 P9–P14 及后续修复](../completed/design-chatservice-responsibility-refactoring-2026-12-13.md)。按 `--threshold 801` 重扫，仍是原来 58 个路径。根据[长文件台账](../../../scripts/longfile_decisions.json)，6 个已开展拆分，6 个保留，46 个待裁决。原建议中还有 39 个拆分候选和 7 个暂留候选。

| 已拆分的入口 | 原行数 | 现行数 | 减少 | 已分离的职责 |
|---|---:|---:|---:|---|
| ChatService.kt | 6,022 | 3,520 | 2,502 | 会话注册、输入、压缩、群聊、编辑、请求准备、发送调度等 |
| GenerationHandler.kt | 2,855 | 2,249 | 606 | 工具审批、结果合并、工具批次调度与执行 |
| ChatPage.kt | 1,946 | 1,881 | 65 | 命令判断及部分确认弹窗 |
| ChatList.kt | 1,581 | 1,155 | 426 | 预览、搜索与检查点卡片 |
| PreferencesStore.kt | 1,508 | 1,004 | 504 | 设置字段编解码 |
| ChatToolFactory.kt | 834 | 830 | 4 | 群工作区与 Linux 镜像资源改由共享管理器提供 |

58 个文件合计从 70,172 行降至 66,065 行，减少 4,107 行。另有 22 个新增生产文件，最长的 `GenerationToolExecutor.kt` 为 624 行。按 `git diff --numstat` 统计，同期 `app/src/main` 整体净增 2,280 行，包含职责迁移所需的接口、委托及后续修复。

下一轮建议先评估 [TTSProviderConfigure](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/TTSProviderConfigure.kt) 的 12 个提供商表单。保留统一选择和配置创建入口，分离各提供商编辑器。聊天服务的停止恢复与群聊删除刚调整过同步顺序，建议先保留。此项尚未排期。

## 12 月 13 日实施前基线（749381a04c）

- **58 个文件，共 70,172 行**。其中 5 个至少 1,500 行，另有 30 个在 1,000 至 1,499 行，23 个在 801 至 999 行。
- Android 应用占 50 个，其中 UI 34 个（设置页目录占 12 个）、数据层 12 个、服务层 3 个、应用入口 1 个。其余为 AI SDK 4 个、Web 前端 3 个、工作区模块 1 个。
- **52 个待裁决**。建议 45 个按职责拆分，其中 5 个给出了具体的试点顺序，另 7 个暂留。已有的 6 个 keep 沿用原裁决。建议拆分仅指有可分出的职责，未排期的候选无需为行数单独开工。
- 相对[上期基线](longfile-audit-2026-12-05.md)的提交 `0cad5c47e6`，总数从 59 降为 58。[ImgGenPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/imggen/ImgGenPage.kt) 从 907 降到 596 行。当前仍超标的 58 个文件中，31 个被改过，合计净增 340 行。仅跟踪超标数量会漏掉核心文件的持续增长。

## 近期变更与风险

| 观察 | 建议 | 风险 |
|---|---|---|
| 会话服务增加 303 行。最近连续修订同 ID 工具结果回填、停止恢复和定时记忆审批（`46a4f79ae3`、`508a992960`、`6895842a8d`） | 优先隔离输入转换，保留停止和落库的单一执行路径 | 只按调用 ID 复原会覆盖其他工具，取消时改动回填顺序可能丢失最后一个结果 |
| 聊天页和列表各改动 7 次，列表只增长 14 行 | 先划分预览与常规列表，再处理命令和弹层 | 压缩后预览索引和主列表不一致，跳转需按节点定位 |
| 助手模型与设置索引分别增加 111、83 行，各改动 6 次 | 助手先抽文本处理，索引按页面顺序聚合 | 变动序列化标识会影响历史数据，重排索引会改变同分结果 |
| 设置通用页、助手提示词页、输入框分别减少 243、212、140 行 | 保留已有分组，优先处理独立编辑器 | 再拆输入宿主可能破坏焦点或离页写回 |

## 逐文件判断

表内链接指向当前源码。行数和变更量固定在本次快照，Δ 表示相对基线的净增行数，次数取 `git log --no-merges --name-only 0cad5c47e6..749381a04c` 中出现该路径的提交数。试点编号表示先后顺序。

| 文件 | 行数 | Δ | 次数 | 判断 | 可拆边界或保留理由 |
|---|---:|---:|---:|---|---|
| [service/ChatService.kt](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) | 6022 | +303 | 15 | split 试点 1 | 消息输入、编辑与轮中引导可以独立测试。保留会话写入、取消和队列调度。 |
| [data/ai/GenerationHandler.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationHandler.kt) | 2855 | +51 | 5 | split 试点 2 | 审批筛选与结果合并已有独立函数。循环、并发执行和流式发射留在原处。 |
| [ui/pages/chat/ChatPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt) | 1946 | +68 | 7 | split 试点 4 | 先分离斜杠命令的判断和展示，再评估弹层。发送、草稿和焦点仍由原页面持有。 |
| [ui/pages/chat/ChatList.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt) | 1581 | +14 | 7 | split 试点 3 | 预览搜索、检查点卡片与跳转有独立模型。正常列表的滚动与锚点留在原处。 |
| [data/datastore/PreferencesStore.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/PreferencesStore.kt) | 1508 | +17 | 2 | split 试点 5 | 按设置域成对提取读写映射。保留键名、迁移、锁和单次写事务。 |
| [ui/pages/assistant/detail/AssistantMemoryPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantMemoryPage.kt) | 1437 | +33 | 2 | split 建议 | 拆条目卡片和到期编辑器，授权与共享操作仍由页面协调。 |
| [data/repository/WorkspaceRepository.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/repository/WorkspaceRepository.kt) | 1424 | 0 | 0 | keep 已登记 | 可取消读与不可取消写共享后端选择和资源释放逻辑。 |
| [ui/pages/setting/SettingMcpPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingMcpPage.kt) | 1407 | 0 | 0 | split 建议 | 分服务器配置、工具列表、JSON 导入，保留一处配置提交。 |
| [ui/pages/setting/SettingModelPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingModelPage.kt) | 1356 | +24 | 2 | split 建议 | OCR 编辑与模型选择、自动压缩参数可独立维护。 |
| [ui/pages/mediacreation/MediaCreationComposer.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/mediacreation/MediaCreationComposer.kt) | 1346 | +5 | 2 | split 建议 | 参数面板和素材选择器各自成组，保留草稿及生成请求的所有权。 |
| [ui/pages/setting/SettingPreferencesUIPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesUIPage.kt) | 1326 | +18 | 4 | split 建议 | 分字体文件管理、外观方案预览，保留统一设置更新入口。 |
| [ui/pages/setting/components/TTSProviderConfigure.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/TTSProviderConfigure.kt) | 1307 | 0 | 0 | split 建议 | 按提供商拆配置表单，保留类型分派与公共字段。适合作为独立的小批次。 |
| [data/ai/tools/WorkspaceTools.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/WorkspaceTools.kt) | 1284 | 0 | 0 | split 建议 | 读写工具、Shell、后台任务分别构建，原入口控制工具顺序及审批。 |
| [web-ui/app/components/conversation-sidebar.tsx](../../../web-ui/app/components/conversation-sidebar.tsx) | 1283 | 0 | 0 | split 建议 | 拆分日期分组、行组件和文件夹栏，保留选择与导航状态。 |
| [data/repository/ConversationRepository.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationRepository.kt) | 1277 | +15 | 3 | split 建议 | 先分查询和页结果组装，保留排序物化、文件引用及写事务。 |
| [ui/pages/setting/SettingThemePage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingThemePage.kt) | 1263 | +41 | 4 | split 建议 | 分离 HSL 编解码、颜色选择器和主题编辑表单，保留预览及保存时序。 |
| [ai/provider/providers/openai/ResponseAPI.kt](../../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ResponseAPI.kt) | 1262 | +4 | 1 | split 建议 | 拆历史消息编码、非流式输出解析。保留请求发送与流式解码边界。 |
| [web-ui/app/routes/conversations.tsx](../../../web-ui/app/routes/conversations.tsx) | 1228 | 0 | 0 | split 建议 | 分离编辑草稿转换与节点事件合并，路由继续负责订阅和清理。 |
| [ui/pages/stats/StatsPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/stats/StatsPage.kt) | 1226 | 0 | 1 | split 建议 | 热图、趋势和排行榜可独立展示，共享筛选和日期范围。 |
| [ai/provider/providers/openai/ChatCompletionsAPI.kt](../../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsAPI.kt) | 1202 | +4 | 1 | keep 已登记 | 重发和连接跟踪共享流式闭包，历史修复依赖其顺序。 |
| `ui/pages/setting/search/SettingSearchIndex.kt` | 1201 | +83 | 6 | split 建议（历史快照） | 按页面连续区段拆索引；本文件已于 IA-RoundA B5 整体删除并由 PageSpec 聚合替代，恢复见 `git show 61e9a7290e:app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchIndex.kt`。 |
| [ui/components/message/ChatMessage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessage.kt) | 1185 | +63 | 4 | split 建议 | 分离正文、失败提示与内容分派，保持推理和工具穿插顺序及导出语义。 |
| [ui/pages/chat/ChatDrawer.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatDrawer.kt) | 1179 | -10 | 4 | split 建议 | 先抽批量选择和删除目标计算，保留抽屉分页、定位与视口恢复。 |
| [RikkaHubApp.kt](../../../app/src/main/java/app/androidrik/rikkahub/RikkaHubApp.kt) | 1125 | 0 | 0 | keep 已登记 | 启动哨兵、同步步骤及原始设置流的先后关系集中可见。 |
| [data/model/Assistant.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/model/Assistant.kt) | 1124 | +111 | 6 | split 建议 | 先抽卡片提示词拼装和正则转换，序列化类型、字段及默认值留在原处。 |
| [ui/components/message/tools/BuiltinToolUIs.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/tools/BuiltinToolUIs.kt) | 1114 | 0 | 0 | split 建议 | 按记忆、搜索、设备工具分组，注册顺序和审批预览不变。 |
| [ui/pages/chat/ChatVM.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt) | 1113 | +43 | 5 | split 建议 | 群聊操作与草稿协调分批评估，保留生命周期、会话切换与离页写回。 |
| [ui/pages/extensions/LorebookPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/LorebookPage.kt) | 1108 | 0 | 1 | split 建议 | 列表、详情和条目编辑器可各自维护，保留编辑状态和优先级语义。 |
| [ui/components/message/tools/WorkspaceToolUIs.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/tools/WorkspaceToolUIs.kt) | 1078 | 0 | 0 | split 建议 | 分离文件差异、Shell 展示和后台任务卡，保留工作区身份解析。 |
| [ui/pages/assistant/detail/AssistantPromptPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantPromptPage.kt) | 1066 | -212 | 4 | split 建议 | 卡片槽位编辑与开场白选择独立成组，保留输入状态和回写。 |
| [ui/pages/setting/SettingSpeechPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingSpeechPage.kt) | 1062 | -46 | 4 | split 建议 | 按 TTS 和 ASR 分列表及条目，保留选中项与试听生命周期。 |
| [data/sync/repo/IncrementalBackupEngine.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/repo/IncrementalBackupEngine.kt) | 1050 | 0 | 0 | keep 建议 | GC 租约、重打包和崩溃恢复相互约束，先保留整条恢复路径，待故障注入用例齐备后复评。 |
| [ui/pages/setting/SettingSearchDetailPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingSearchDetailPage.kt) | 1038 | +44 | 1 | split 建议 | 各搜索服务选项独立，保留公共密钥编辑与连接测试入口。 |
| [data/files/FilesManager.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/files/FilesManager.kt) | 1011 | 0 | 0 | keep 已登记 | 孤儿文件保护、目录语义与异步异常处理共享生命周期。 |
| [ui/pages/setting/components/ProviderConfigure.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/ProviderConfigure.kt) | 1010 | 0 | 0 | split 建议 | 拆各协议配置表单和密钥编辑器，公共 URL 处理只保留一处。 |
| [ui/pages/extensions/workspace/WorkspaceBasicTab.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/workspace/WorkspaceBasicTab.kt) | 980 | 0 | 0 | split 建议 | 镜像源和审批规则各自成卡，保留工作区切换及设置提交入口。 |
| [ui/pages/setting/ModelListPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/ModelListPage.kt) | 980 | 0 | 0 | split 建议 | 分离新增模型、选择器和模型卡片，保留提供商级修改。 |
| [ui/components/ai/ModelList.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ModelList.kt) | 970 | +16 | 1 | split 建议 | 选择器内容与模型标签可单列，保留展开、搜索和选中状态。 |
| [service/SubagentRunner.kt](../../../app/src/main/java/app/androidrik/rikkahub/service/SubagentRunner.kt) | 946 | 0 | 1 | keep 建议 | 调度名额、任务归属、审批等待及取消释放是一条运行生命周期，先补跨阶段测试。 |
| [ui/pages/extensions/workspace/WorkspaceDetailPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/workspace/WorkspaceDetailPage.kt) | 941 | 0 | 0 | split 建议 | 先拆安装对话框和导出结果映射，SAF 启动器与待处理状态保持在当前宿主。 |
| [data/ai/PromptInspector.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptInspector.kt) | 936 | +13 | 3 | split 建议 | 分离检查结果模型、分段映射与令牌细化，沿用真实请求的组装次序。 |
| [ai/provider/providers/GoogleProvider.kt](../../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt) | 921 | 0 | 0 | split 建议 | 按请求内容编码和响应片段解析拆分，保留流式请求生命周期。 |
| [ui/components/ai/ChatInput.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt) | 907 | -140 | 5 | keep 建议 | 输入、焦点、发送和清空共用编辑状态。近期已经缩短，先观察继续增长的职责。 |
| [ai/registry/ModelRegistry.kt](../../../ai/src/main/java/app/androidrik/ai/registry/ModelRegistry.kt) | 892 | 0 | 0 | keep 已登记 | 数据表集中可查，顺序参与同分匹配，拆散还会影响 R8 约束。 |
| [ui/pages/backup/BackupVM.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/backup/BackupVM.kt) | 888 | 0 | 0 | split 建议 | 本地导入预览及格式转换可独立，任务取消与恢复确认留在 VM。 |
| [ui/theme/GoogleSans.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/theme/GoogleSans.kt) | 883 | 0 | 0 | keep 已登记 | 沿用既有字体声明裁决。如需清理，另查实际引用，单独决策。 |
| [ui/pages/setting/SettingPreferencesGeneralPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt) | 872 | -243 | 3 | keep 建议 | 已有护栏、保活两个内部组，本期减少 243 行，暂未见进一步拆分的收益。 |
| [ui/pages/setting/ModelSettingsForm.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/ModelSettingsForm.kt) | 849 | +10 | 2 | split 建议 | 价格编辑和模态选择可独立展示，保留统一编辑草稿。 |
| [web-ui/app/components/input/chat-input.tsx](../../../web-ui/app/components/input/chat-input.tsx) | 837 | 0 | 0 | split 建议 | 拆上传文件转换和快捷消息按钮，保留组合输入、粘贴及发送时序。 |
| [data/ai/tools/ChatToolFactory.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt) | 834 | +6 | 1 | split 建议 | 提取各类工具段构建器，保留聚合次序、冲突处理及子代理延迟解析。 |
| [data/ai/tools/ShellCommandApproval.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ShellCommandApproval.kt) | 828 | 0 | 0 | keep 建议 | 分词、嵌套命令和风险判定一起审阅更容易检查遗漏，暂留同一文件。 |
| [ui/components/message/ChatMessageTools.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessageTools.kt) | 824 | 0 | 0 | split 建议 | 单列提问与拒绝对话框，审批状态及调用身份仍由工具步骤持有。 |
| [service/ScheduledTaskRunner.kt](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledTaskRunner.kt) | 818 | 0 | 0 | split 建议 | 先拆提示词、结果判定和清理目标选择，保留任务认领与结束写回。 |
| [ui/pages/promptinspect/PromptInspectPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/promptinspect/PromptInspectPage.kt) | 818 | 0 | 0 | split 建议 | 将摘要、差异诊断和分段卡片分组，保留选择与分享操作。 |
| [workspace/WorkspaceBackgroundTasks.kt](../../../workspace/src/main/java/app/androidrik/workspace/WorkspaceBackgroundTasks.kt) | 818 | 0 | 0 | split 建议 | 日志尾缓冲及日志文件管理可独立，保留注册表和回收器的锁边界。 |
| [ui/pages/mediacreation/MediaCreationRecordItem.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/mediacreation/MediaCreationRecordItem.kt) | 812 | +5 | 1 | keep 建议 | 进度、失败、结果与动作均服务一条记录，已有局部组件，无需再传递整套回调。 |
| [data/ai/tools/local/PhoneUseTool.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/local/PhoneUseTool.kt) | 808 | 0 | 0 | keep 建议 | 动作处理与会话限制紧密关联，保留同一审阅范围，待独立格式化需求出现再评估。 |
| [ui/pages/extensions/skills/SkillsPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/skills/SkillsPage.kt) | 806 | 0 | 0 | split 建议 | 导入弹层与无效目录提示可单独维护，保留安装、更新和删除操作。 |

## 复核口径

```powershell
python scripts/audit_longfile.py
python scripts/audit_longfile.py --threshold 801 --format tsv
python scripts/audit_docs_status.py --strict
```

[审计脚本](../../../scripts/audit_longfile.py)使用大于等于阈值的判断。两个阈值均命中 58 个，本次没有恰好 800 行的文件。扫描 Kotlin、Kotlin 脚本、Java、TS、TSX、JS 和 Python，按脚本跳过测试目录、依赖、构建输出及台账豁免项。58 个路径都在 Git 跟踪范围内。另核过跟踪的 C/C++、Rust、Shell、MTS、HTML 和 CSS 源码，没有额外命中。未把资源表、数据文件和文档计入。
