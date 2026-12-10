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

## 已知边界

- **已经由旧 V7 删除来源字段的规则无法自动辨认来源。** 不把这些无标记规则一律切成 Java 模式，以免破坏新建 ST 规则。需要从含旧字段的迁移前备份重新迁移才能可靠恢复原模式。
- 外部 ST 客户端可能忽略 `rikkaLegacyJavaReplacement`，该扩展保证本仓导入/导出往返，不宣称外部执行器具备 Java 替换模式。
- 未持久化时钟且无内存 session 的手动续写，无法精确重建续写前的助手尾部，冷恢复回退到最近用户消息；正常进程内审批保留精确时钟。
- 没有在线模型请求验收，也没有在真实聊天界面跑完整工具审批。签名与时序结果来自源码调用链、JVM 测试；saved state 设备验证是实际 Compose 卡片的注册表快照检查，不冒充后台 Binder 崩溃复现。

四项修复与验收记录按功能边界分批本地提交；本轮不推送、不发布，不改版本号，保留预先存在的 Companion 文档和 `.workbuddy/` 改动。
