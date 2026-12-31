# 世界书 sticky / cooldown 实施与验收记录

依据：[设计稿](../completed/design-worldbook-timing-state.md)。状态：**代码实施与核心验收完成**；JVM 回归和 7 项同包真机迁移/备份用例通过，普通 Debug 构建已恢复并通过 assembleDebug，APK 应用 ID 为 app.androidrik.rikkahub.debug；本轮安装的两个 backupverification 隔离测试包均已卸载，未覆盖用户原有应用。

## 已落地范围

- 纯 Kotlin 时序引擎、版本化状态、消息身份 SHA-256 前缀校验，sticky / cooldown inclusive 边界与分支回退。
- D5：constantActive 免关键词/次键匹配且不产生时序 effect，仍受 delay 前置约束。
- Room v88→v89 新增独立会话状态表；Repository 处理坏 JSON、256 KiB 上限、相等跳写与空效果删除。
- 全量备份仅清理暂存副本中的时序表；恢复时重建空表，增量对象协议与 LAN 同步排除或清理计时状态。
- 主聊天已接入冻结的全量生成基线时钟；历史重生成使用目标之前的完整前缀。工具循环复用 session，AppScope FIFO 提交存储；预览读取前等待排队写入，且只创建无回调的只读 session。

## 验收表

| 检查 | 结果 |
|---|---|
| 时序引擎 / 边界矩阵 / 损坏元数据 / 转换器集成 | 全部通过，覆盖 inclusive 边界、D5、同轮幂等、分支回退、禁用/签名失效、预算裁剪不重置效果 |
| Repository 单测 | 已通过 |
| 备份对象协议单测 | 已通过 |
| Android test 源码编译 | 最终接线后通过：:app:compileDebugAndroidTestKotlin |
| IME 审计 | 通过（无阻断项，仅既有非阻断提示）；审计自身的 15 项测试也通过 |
| 文档一致性审计 | L=0、P=0、N=0 |
| 全量 app JVM 回归 | :app:testDebugUnitTest 通过：4605 项，0 失败，2 跳过；早期 DI 缺参和重复 session 整合问题均已修复 |
| 独立包设备迁移/备份验证 | PJX110 / Android 15，同包隔离宿主返回 OK (7 tests)，7 项全部通过。包含 Room v88→v89 数据保留与级联、WAL 热拷备份、VACUUM 备份、空状态恢复、对象捕获/合并及外键/版本拒绝。跨包运行的 0 用例不计通过 |
| 实际迁移 SQL 本机核验 | 从 Room/KSP 产物读取 v88→v89 SQL，用内存 SQLite 验证旧会话保留、初始状态表为空、删除会话级联和 foreign_key_check 均通过；不冒充真机迁移验证 |

## 设备测试启动方案

复用 [同包宿主处理记录](../completed/design-chat-media-creation.md) 与 [构建模板](../../../scripts/verification/build_media_chat_host.py)，不修改正式 source set、manifest 或 release 依赖。此故障本仓已有多次记录，应优先检索仓内处理方案，而非反复安装跨包 runner。

首轮同包执行已真正进入 7 个用例：6 个通过，1 个备份 fixture 失败。原因是 ContextWrapper 未重写 applicationContext，DataStore 的 preferencesDataStoreFile 转到隔离包共享设置文件，导致损坏设置用例污染后续用例；已在测试 fixture 中让 applicationContext 指回自身，并增加设置文件必须位于各用例临时目录下的断言。正式设置实现未改动，修正后整组 7 项全部通过。

## 兼容性与发布说明草稿（未发布）

- 首次关键词命中不再被 cooldown 吞掉；sticky 表示激活后的保持，而非增加关键词扫描范围。
- 常驻条目仍需满足 delay，跳过 sticky/cooldown 且不记录 effect。
- 零 sticky/cooldown 条目保持原有匹配、预算、位置与排序行为。
- 计时状态为设备本地元数据，不包含于备份、导出或同步；恢复/同步后从空计时开始。
- 群聊与子代理不启用 sticky/cooldown 持久化；预览仅作只读推演。

本次不提交、不推送、不发布，不改版本号。保留用户原有暂存区和工作区文档修改。
