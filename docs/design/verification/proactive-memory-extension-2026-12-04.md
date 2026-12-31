# P01 / P02 / M01 实施验收

日期：2026-12-04。基线 `fb57315760`；实现见 [主动跟进与记忆证据](../completed/design-proactive-memory-extension.md)。按用户要求，实施前先暂存准备稿和当时的总规划，随后继续编码。准备文档提交 `fc38d0eaaa`，P01/P02 跟进管理与时间控制提交 `483ee90854`；M01 记忆证据与联合验收材料见本记录所在提交。均为本地提交，未推送。

## 实现范围

- P01：任务页的跟进筛选、跨助手汇总、状态/助手筛选、日期分组、接收会话/事项/运行记录入口。事项导航包含稳定助手/库/条目 ID，来源失效有提示。
- P02：自定义发送日期/分钟，同日/跨夜整点允许时窗；未触发授权单次延后一小时。暂停和旧认领/回写有事务及版本保护，不重新启用已触发授权。旧小时字段、默认窗口及全天兼容，无数据库迁移。
- M01：卡片/详情/星图按需查看本条留存审计、适用范围与读取归因；旧来源显示未记录。查询前后复核当前库，查看不修改版本或读取计数；未采集新的聊天来源外键。

## JVM、静态与构建

针对 `MemoryFollowUpTest`、`FollowUpPresentationTest`、`*Scheduled*Test`、`ProactiveFollowUpDisplayTest`、`MemoryStarLayoutTest`：120 项测试通过，0 失败/错误/跳过。覆盖同日/跨夜边界、系统时区、夏令时缺失/重复时刻、旧载荷、任务投影、延期后的旧认领、暂停后的旧重排、已触发授权不能重新启用、原调度与星图布局回归。

JVM 仓库测试使用 Fake DAO，不能替代 SQL 验收。下述实体机另验证实际 Room/SQLite 条件。

IME 审计 A=0、A'=0，未新增豁免；现有 B/C/E/G 告警保留。审计器 15 项自测通过。Git 差异及文档本地链接检查作为最终检查执行。

最终普通 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` 通过（4m39s），复核仍为 120 项测试、0 失败/错误/跳过；R8 校验 594 required classes 通过。普通包名分别为 `app.androidrik.rikkahub.debug` / `app.androidrik.rikkahub`，无 instrumentation 或本批验收测试类。没有把普通包安装到正常用户配置；Release 仅构建与 R8 检查，未另做装机运行。

最终 arm64 APK SHA-256：

- 隔离宿主：`4e3376fb58cef34e8542a6873cf30d0d1520cb6065085ff1991bb6e004ff7000`。
- 普通 Debug：`2b823391346b0f120b7199f98660f8a63edfe9f17cd4a100c8d07d3ed67ed1e3`。
- 普通 Release：`953a368302da5c27e5e66dfecb8d3262cf54346ecaf867336b24655322429380`。

## 隔离实体机

设备 PJX110 / Android 15 / API 35 / arm64，序列号 `6c841f95`。已核对解锁/亮屏状态，并核对 APK 包名为 `app.androidrik.rikkahub.nativeverification.debug` 后安装。真实 Application、Koin、Room 与生产界面/仓库；助手、记忆、会话和任务均为隔离包中的合成数据。模型配置指向本机未使用的 fixture 地址，无真实聊天模型请求。

`ProactiveMemoryExtensionDeviceTest#sqlClaimsUiNavigationTimeAndReadOnlyEvidence` 最终通过，5.956 秒：

1. 创建一次性授权，延后后用原快照认领，实际 SQLite 拒绝旧快照；暂停任务不能延期。
2. 全局任务页切到记忆跟进及日期视图，通过按钮延后一小时，直达带正确记忆库 ID 的原事项。
3. 通过事项详情进入跟进表单，打开分钟时间选择器，保存 `21:00–07:00` 跨夜窗口；确认数据库保存的时窗与分钟时刻。
4. 按正确库读取单条历史；错误库请求拒绝。打开卡片证据 sheet，显示原聊天来源未记录；查看前后 revision、总读取数和聊天读取数均不变。
5. 实际认领后用户暂停；旧执行的延后 SQL 返回 0，旧状态回写不能覆盖用户暂停状态，任务保持禁用。

验收初次卡在“保存跨夜窗口”：测试用 `createTaskConversation` 生成了隐藏会话，跟进表单按原规则不提供该目标，保存按钮未启用。夹具改为可见的普通会话后通过，并补充原接收位置失效提示。没有通过放宽接收会话规则来使测试通过。

此 UI 验收直接调用生产 composable 并检查来源导航参数，没有逐项走查真实 AppNavHost 返回栈、接收聊天页、星图证据按钮、日期选择器选新日期、所有筛选组合、大字体或人工 TalkBack。已有星图布局 JVM 回归通过，不扩大为新一轮性能/无障碍设备结论。

## 证据及恢复

- 构建入口：`scripts/verification/build_proactive_memory_extension_host.py`。
- 本地目录：`build/proactive-memory-extension/`，包括 `unit.log`、`host.log`、`device.log`、`passed.txt`、`ime.log`、`ime-tests.log`、`native-host.apk`、最终 `final-build.log`、`r8.log` 与 `apk-audit.json`。中途失败的诊断文件只作本地定位材料，不作为通过证据。
- 测试结束删除本次授权及运行记录，关闭 Activity/VM，恢复隔离包原设置；已 force-stop 隔离包。合成会话/记忆只留在隔离包，正常用户包未清数据、未覆盖安装。本轮未更改设备保持唤醒、后台或精确闹钟权限。

## 未覆盖与后续

本批未重跑真实模型自然语言闭环、Deep Doze、系统时间手动回拨、时区广播重排、其他 ROM 或低端机；旧 V03/V04/V05 结果继续以原记录为准，不替代本批新边界。自定义发送时间保存绝对时刻，允许窗口随系统时区；夏令时纯逻辑由 JVM 覆盖，未切换设备时区实测。

P03–P05、M02–M05、原聊天来源采集、文件型/群记忆的证据 UI、重复追问策略和全部来源的备份/LAN 映射均未包含在本批。没有新后台调度器、自动关系推断或静默增加跟进授权。
