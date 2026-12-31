# 可视记忆与主动跟进：首批闭环

实施范围：助手的条目记忆提供卡片、变化时间线与一次性跟进。
2026-12-01 状态更新：[记忆星图](design-memory-star-map.md)与[多助手群聊首版](design-group-chat.md)已在后续批次实现，
不再是待实现项；自主生成跟进候选、重复跟进策略与群内跟进仍待设计。

## 用户路径

助手 → 记忆 → 浏览记忆。卡片支持搜索、按类型过滤、编辑和新建待办；原设置与拖动排序保留在“管理与设置”。

打开未完成的待办，选择“安排跟进”，明确选择接收会话、时间和允许询问时段。首版提供一小时后、明天或三天后的 19:00、截止时跟进。默认允许时段为本地时间 09:00–21:00，可选全天。

到期后助手针对最新内容询问一次，历史显示“主动跟进”的来源卡片。用户回复后，模型通过原有 `memory_tool` 更新进展或完成状态，遵循原有修改审批；不会因为到期或收到任意回复就自动完成。

## 数据与执行

- 复用 `MemoryKind.TASK` 与 `OPEN/DONE/DROPPED`，不引入第二套待办状态。
- 跟进授权放入 `SchedulePayload.memoryFollowUp`，绑定助手、记忆库、记忆 ID、过期时间和允许时段；无需数据库迁移。
- 同一助手、同一库、同一条记忆使用稳定任务 ID，重新安排覆盖待执行的问题。已触发的授权不能直接重新启用；需在卡片中重新安排，模型无权启用跟进。
- 复用定时任务的认领、运行账本、通知与取消机制。跟进强制走会话生成路径，开启 headless 模式也不改变接收位置。
- 执行前重验助手、记忆库、条目模式、工具能力、会话记忆开关及事项状态。删除、关闭事项、切库或过期均跳过，原因写入运行记录。
- 暂停、审批、生成、排队、有草稿时延后，不恢复用户暂停的队列。最终发送在 session 锁中再次检查忙闲，竞争失败重新安排。
- 每位助手本地每天最多 3 次成功跟进；进行中的尝试占用额度。超过原定时间 48 小时则过期，不集中补问。
- 跟进指令按 SYSTEM 落库，跳过用户输入预处理；不作为用户意图参与标题、建议和记忆素材提取。旧 `ScheduledTrigger` 的默认行为保持兼容。
- PNG、Markdown、HTML 导出展示来源说明；JSON 归档保留完整原始消息与注解。

## 时间线

按当前记忆库查询最近 300 条审计事件，每条记忆原有上限为 20 个版本。新增和回收站恢复展示初始快照；修改、删除、状态变化展示变更前快照。点击仍存在的记忆可以查看当前内容。

卡片的“聊天读取次数”仅表示工具读取，不宣称某次回复实际使用了该记忆。当前没有为历史数据补造来源、关系或置信度。

## 验证方式与边界

- JVM 覆盖授权序列化、免打扰边界、事项生命周期、稳定任务替换、延后 CAS、已触发授权不可重新启用、模型权限、库隔离、消息身份与导出投影。
- `MemoryFollowUpAcceptanceTest` 使用独立 application ID、内存数据库、设备内 loopback 假提供商验证真实聊天管线与工具执行。覆盖询问、明确完成回复、状态更新、跳过已解决事项及切库隔离，并检查卡片、时间线和编辑输入。
- OEM 的 instrumentation 查找失败可用 `scripts/verification/build_memory_follow_up_host.py` 构建同包隔离宿主；不修改正式应用的依赖与 manifest。
- 假提供商验证应用编排，不代表真实模型一定会正确判断每种自然语言回复。首批不承诺任意 ROM 的熄屏准点性；延用现有 AlarmManager / WorkManager 机制。

## 2026-12-01 验证记录

- JVM：app 557 项、ai 6 项，全部通过；覆盖记忆、定时任务、模型管理任务权限、统一任务状态映射、消息身份与可读导出。
- IME 审计：A/A' 违规为 0；审计器 15 项自测通过。没有增加豁免。
- PJX110（Android 15）：独立 `app.androidrik.rikkahub.backupverification.debug` 包，内存数据库和设备内假提供商，闭环与 Compose 编辑测试通过。普通日常应用数据不参与测试。
- 使用同包宿主绕过 OEM 的 `Unable to find instrumentation info`；原始 test APK 已编译通过。
- 普通 Debug 构建与代码空白检查通过；不涉及发布或推送。

复现设备验收：

```powershell
python scripts/verification/build_memory_follow_up_host.py
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb shell am instrument -w -r -e class app.androidrik.rikkahub.data.ai.MemoryFollowUpAcceptanceTest app.androidrik.rikkahub.backupverification.debug/app.androidrik.rikkahub.data.repository.MemoryIsolationTestRunner
```

安装前须核对 APK metadata 中的 application ID。测试宿主仅用于上述隔离包；重新执行普通 `:app:assembleDebug` 会恢复正常的 Debug 产物。

## 后续扩展

统一规划见 [后续扩展规划](../drafts/design-companion-next-steps.md)：P01 跟进列表/日程、P02 时间与暂停操作、
P03 有来源的跟进候选草稿、P04 授权的多次跟进与打扰控制、P05 群内公开事项跟进。
2026-12-04 已补充 P01 跟进汇总/日程及直达入口、P02 自定义日期/分钟、跨夜整点时窗和未触发任务“稍后再问”，见 [本批实现](design-proactive-memory-extension.md)。P03–P05 仍待后续；既有通用定时任务和 AI 管理任务能力继续复用。
真实语言闭环和后台时间边界 V03/V04 已在 [补充验收](../verification/companion-v01-v05-device-acceptance-2026-12-01.md) 中按注明范围通过，
并修复免打扰防自旋及重启/时间变化重排；其他 ROM 的调度表现仍不扩大宣称。

新设备补验：2026-12-01 在 Xiaomi 23076RA4BC / Android 15 上复跑本地跟进与可视记忆闭环通过，见 [独立记录](../verification/group-memory-xiaomi-device-acceptance-2026-12-01.md)。
