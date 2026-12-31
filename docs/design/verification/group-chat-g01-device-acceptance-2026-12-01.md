# G01 独立群聊与生命周期验收

日期：2026-12-01。基线：`8e264a2f03`。
本地提交：准备文档 `1a21e4a0f5`、存储与生命周期保护 `b5f7acebc6`、独立群聊界面 `e04085c55a`；
本记录与设备验收用例作为第四批提交，未推送。
对应 [实施记录](../completed/design-group-chat-next-phase.md) 与 [后续规划](../drafts/design-companion-next-steps.md)。

## 交付范围

- 数据库 86→87 增加 `conversation_kind` 和索引。类型由合法 `upstreamConfig.groupChat` 派生，
  JSON/ZIP 与 LAN 的便携格式继续只保存原群配置，不引入第二个类型权威。
- 旧群回填 `group` 并脱离私聊文件夹；原会话 ID、消息候选、分支、检查点、附件引用和名称快照不变。
- 抽屉「群聊」、顶栏更多「群聊列表」提供独立入口；群列表独立分页，支持群名搜索、成员筛选、置顶与详情。
  详情可修改群名、成员与顺序。缺失成员显示「已删除」，保存调整后仍保留历史发言。
- 群生命周期不再由兼容字段 `assistantId` 决定。助手私聊查询、批量删除、排序、归属/文件夹移动排除群；
  私聊 AI 历史读取与按助手全文搜索也排除群。打开群不改当前私聊助手。
- 抽屉的「定位当前对话」仅对私聊显示和执行，避免将群 ID 用于私聊分页定位。

## 环境与隔离

- 实体机：PJX110，Android 15，ADB `6c841f95`。
- UI、删除与迁移测试在独立包 `app.androidrik.rikkahub.nativeverification.debug` 运行，使用真实 `RikkaHubApp`、
  Room、SettingsStore、ChatService 和页面。测试先检查包名并等待应用启动/设置加载完成。
- 构建入口：[build_group_chat_g01_host.py](../../../scripts/verification/build_group_chat_g01_host.py)。
  仅在 `build/group-chat-g01/host/` 生成测试源码、manifest 与 Gradle init script；正常构建不带这些源或测试依赖。
- 新增 UI 用例使用 Compose v2 测试调度器；旧 Unconfined 测试调度在 Room 回调后会在数据库线程重组弹窗，
  属测试宿主问题，未以修改产品调度或放宽断言规避。
- 测试设置在 `finally` 恢复；数据夹具保留在隔离包，正常应用的数据未用于合成测试。

## 验收结果

| 项目 | 结果与实际范围 |
| --- | --- |
| 86→87 迁移 | `Migration_86_87_Test` 通过：合法群、普通配置、空成员非法群配置、坏 JSON 共四行；只有合法群改变类型和文件夹。ID、标题、排序值、配置原文、消息 JSON、候选下标与选中消息 ID 保持不变；Room schema 校验通过 |
| 删除创建助手 | 实际渲染 `AssistantPage`，点击删除与确认，经过 `AssistantVM.removeAssistant` 的完整清理链；创建者私聊消失，群及其两个回复候选、检查点和共享 PNG 仍在 |
| 私聊隔离与指针 | 群不进入按助手会话查询；私聊 AI 按 ID 读取返回空，按助手全文搜索不返回群片段；打开群时当前私聊助手不变 |
| 独立分页 | PagingSource 对 65 个群分多页读取，时间顺序正确，ID 无重复/遗漏；按已删除成员的稳定 ID 筛出 33 个群 |
| 群列表 UI | 从真实聊天顶栏进入；群名搜索、成员不匹配空态/重新匹配、缺失成员提示、置顶、详情改群名、补选有效成员后保存通过。修改后原消息候选完全一致 |
| 移动保护 | 群移动到私聊文件夹被拒绝；按助手批量移动跳过群，兼容 owner ID 不变 |
| 进程冷启 | 明确 `force-stop` 隔离包后重新启动 instrumentation；群类型、配置、全部候选、检查点、图片仍在；从另一位当前助手打开群，再进入独立列表并搜索到目标群 |
| V02 复验 | 真正生成 1 页 PNG（1890×1666）；JSON/ZIP 重导入、数据库备份恢复、LAN 双 peer 传输通过；三条恢复路径均新增数据库 `conversationKind == group` 断言，同名不同 ID 成员仍拒绝绑定 |
| JVM | 240 项相关测试通过，0 失败/错误/跳过，包括新增的群类型映射、旧便携格式、轻量行和普通配置测试，以及既有会话/版本/排序护栏 |
| 输入框与差异 | IME 审计 A=0、A'=0，未增加豁免；15 项审计自测通过；`git diff --check` 与已暂存差异检查通过 |

四个设备测试入口：

```text
app.androidrik.rikkahub.data.db.migrations.Migration_86_87_Test
app.androidrik.rikkahub.ui.pages.chat.GroupChatLifecycleDeviceTest#deleteCreatorPreservesGroupAndIndependentNavigation
app.androidrik.rikkahub.ui.pages.chat.GroupChatLifecycleDeviceTest#coldRestartKeepsGroupHistoryAndIndex
app.androidrik.rikkahub.ui.pages.chat.CompanionNextStepsVerificationTest#verifyV02GroupPngArchiveBackupAndLanSync
```

相关构建命令（PowerShell，JDK 21 与已缓存依赖）：

```powershell
$env:GRADLE_USER_HOME = '<work>\gradle-home'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
python scripts/verification/build_group_chat_g01_host.py
```

普通构建不加 init script 和 `nativeIsolatedTests`：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest `
  --tests '*GroupChat*Test' --tests '*GroupConversationIndexTest' `
  --tests '*Conversation*Test' --tests '*SchemaVersionConsistencyTest' `
  --tests '*UpstreamConversationConfigTest' --tests '*MessageFts*Test' `
  --offline --max-workers=2 --console=plain
```

## 普通安装包与证据

普通 arm64 Debug 包为 `build/group-chat-g01/Neomix-group-chat-g01-debug.apk`。
安装前以 metadata 和 APK manifest 核对 `app.androidrik.rikkahub.debug`，且没有测试 instrumentation。
已更新安装到 PJX110 并冷启动 `RouteActivity`；前台活动和进程正常。
最终 APK SHA-256：`a79eee042979781855966266ccdc880e1ad115a16553f619ff631dca778583ce`。

本地证据目录 `build/group-chat-g01/`：

- `migration-device.log`、`lifecycle-device.log`、`restart-device.log`、`v02-device.log`：均为 `OK (1 test)`。
- `final-build.log`、`ime-audit.log`：普通构建/相关单测与输入审计。
- `assistant-deleted.png`、`group-list-missing-member.png`、`group-list-reconfigured.png`、`cold-restart.png`：已检查实际图像。
- `conversation.json`、`passed`、`restart-passed`、`v02-report.json`、`v02-events.json`：隔离夹具与结果。
- `G01-native-host.apk`：隔离验收宿主；不能作为普通应用包发布。

## 验收边界与后续

本批没有新增模型接口语义，也没有新增真实 LLM 请求；真实接口范围仍按既有 V01 记录表述。
LAN 验证为 PJX110 上两个独立数据根的 peer 经实际网络传输，并非两台实体设备互测。
65 条深分页验证在真实 Room/PagingSource 层完成；UI 实测搜索、成员筛选、置顶和详情，未扩展成长时间滚动压测。
未运行 Release/R8、低端机或人工 TalkBack 验收。

G02 群内成员参数覆盖、G03a 手动压缩和 G03b 轮前自动压缩仍未实现；群聊仍关闭私聊记忆、工具与压缩。
本批检查点仅作为兼容保留夹具，不表示群压缩入口已开放。
准备、存储保护、界面、验收及规划回填分四批本地提交；未推送。
