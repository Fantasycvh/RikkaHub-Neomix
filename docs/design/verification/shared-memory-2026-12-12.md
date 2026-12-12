# 共享记忆库验收

对应[共享记忆库设计](../completed/design-selective-memory-sharing.md)。基线为 `98fe494ca7`，Room 89 升至 90。

## 环境与数据边界

- Windows，使用本机 Gradle 缓存离线构建。常规 Debug 构建与临时测试宿主分别生成。
- 小米 23076RA4BC，Android 15，arm64。隔离应用 ID 为 `app.androidrik.rikkahub.backupverification.debug`。聊天和授权测试用内存 Room 与合成的助手、会话和记忆。完整备份在临时目录中重定向数据库、缓存、恢复标记和用户文件路径。
- 模型端为设备本机回环地址上的测试服务，经过应用的 OpenAI 兼容请求链，覆盖流式和非流式。没有使用外部账号或生产密钥。局域网部分在本机回放清单并调用实际的同步和恢复逻辑，未做双机传输。

## 结果

- 常规 Debug 应用及测试 APK 构建通过。三个 ABI 输出的合并清单均使用 `app.androidrik.rikkahub.debug`，未注册测试组件。检查 arm64 APK 的 DEX，包含共享记忆管理页和仓库，不包含隔离 runner 或本次新增的四个真机测试类。
- JVM 共 5,273 项通过，0 项失败。应用模块 4,630 项通过，AI 模块 643 项通过。另有 2 项按既有条件跳过，分别是需要外部模型配置的清理实验和当前环境无法建立符号链接的存储测试。
- 真机共 13 项通过。数据库、同步和聊天合跑 12 项，Compose 操作单独跑 1 项。
- 对比 Room 导出的 89 和 90 两份 schema，原有 32 张表的定义一致，新增共享库、成员和授权三张表。升级后不会自动开放任何记忆。
- 英文、简体中文和繁体中文各有 60 个共享记忆文案键。此次只验证 Debug 功能，未验证 Release 或测量性能。
- 输入法审计无阻断项，脚本自测 15 项通过。设置页中文硬编码门禁通过。

常规构建及单测使用以下命令。缓存路径为本机配置。

```powershell
.\gradlew.bat -g F:/build/gradle-home --offline --console=plain --max-workers=2 :app:testDebugUnitTest :ai:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest --continue
```

## 已核对的行为

| 范围 | 验证方法 |
| --- | --- |
| 升级和隔离 | 使用真实旧 schema 建库后迁移，私有与全局条目保留，三个授权表为空。助手停用记忆、切换到全局或文件、会话禁用记忆、定时任务均不接收。重复公开 ID 即使来自全局库也会被排除。 |
| 多库和版本 | 重叠授权去重，撤销一条路径保留另一条。成员退出重加不能重放旧结果。来源整理改写后仅明确确认的库恢复可读。过期预览提交失败。删除库保留原文，删除原文会级联撤销，回收站恢复不恢复授权。 |
| 备份 | 实际生成 ZIP、校验并暂存、应用待恢复数据库，再用 Room 打开。已授权、待确认和未共享各一条，只有已授权条目能被成员读取。增量捕获与合并测试检查三张表、外键与授权路径。 |
| 助手身份 | 在第二个助手发生并发修改时触发同步回滚，第一位助手及原成员授权保留。提交删除后成员记录消失，同 ID 重新导入未继承遗留关系。 |
| 界面 | 创建库，按搜索结果全选，预览后由另一处编辑原文。旧预览无法提交授权。重新搜索和确认后加入成员，成员只看到选中的新版。再从来源条目撤销所有库，原文仍在。 |
| 四助手、两库 | 按设计示例分别发起四次聊天。写作读到三条共享记忆，翻译只读到两条。编程助手自己的技术栈只出现一次。日常助手提供两条通用记忆，不能读取技术栈。多库重复授权的条目在搜索中只出现一次，保留两条有效路径。分别核对预览、发出请求、搜索记录及已知 ID 读取。 |
| 请求与审批 | 预览与实发只包含自己的记忆和允许的共享内容。搜索混合命中、重复读取与按 ID 读取均检查授权。撤权后审批续跑不重放旧工具结果。相同回复中的后续写入仍需批准。审批前切换到全局模式，已批准的内容仍写入原私有库。 |
| 生成途中撤权 | 在第一轮请求发出后、模型返回读取调用前撤销最后一条授权路径。工具没有返回共享正文，生成停止并提示重新生成，测试服务只收到一次请求。 |
| 历史与整理 | 检查旧消息序列化兼容、权限记录往返、混合结果整体过滤、总预算、工具输出落盘限制、跳过带共享内容回复以及保留用户原话和推进整理进度。 |

## 历史问题与复测方法

- 小米系统能列出独立测试组件，启动时仍可能报告 `Unable to find instrumentation info`。沿用 `9c2d732c96` 的[同包测试宿主](group-memory-xiaomi-device-acceptance-2026-12-01.md)，生成文件仅位于构建目录。正常构建不包含这些测试类或测试 runner。
- 当系统拦截测试从后台打开界面时，在测试启动后通过 `adb shell am start -W -n app.androidrik.rikkahub.backupverification.debug/app.androidrik.rikkahub.SketchTestHostActivity` 将隔离宿主带到前台，无需更改系统权限。
- 主动跟进的消息往返断言曾因动态默认值 `createdAt` 相差约 0.54 毫秒而失败。按 `ab6e576d5d` 中 `NoticeProtocolTest` 的历史处理，将测试编码器配置为与生产持久化一致的 `encodeDefaults = true`，保留完整对象相等断言。
- 同包宿主可用 `python scripts/verification/build_memory_follow_up_host.py --shared --gradle-home F:/build/gradle-home` 构建。核对 APK 的 applicationId 后，只在干净的隔离测试资料中安装。运行组件为 `app.androidrik.rikkahub.backupverification.debug/app.androidrik.rikkahub.data.repository.MemoryIsolationTestRunner`，通过 `-e class` 指定下列测试。

| 测试类，均位于 `app.androidrik.rikkahub` 下 | 覆盖范围 |
| --- | --- |
| `data.repository.SharedMemoryInstrumentedTest` | Room 迁移、权限、版本及级联 |
| `data.sync.repo.DatabaseObjectRealSchemaInstrumentedTest` | 完整 ZIP、增量捕获和合并 |
| `data.sync.lan.SharedMemorySyncTest` | 删除、回滚和重新导入 |
| `data.ai.SharedMemoryChatTest` | 仅在隔离应用和专用 runner 下执行，覆盖四助手、聊天、审批和撤权 |
| `ui.pages.setting.memory.SharedMemoryUiTest` | 创建库、选择记忆和成员、预览、接收与撤销 |

撤销只限制后续访问。已发出的请求、已有聊天正文、摘要、导出或另存的副本无法收回。
