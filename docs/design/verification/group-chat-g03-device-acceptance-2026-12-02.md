# G03 群公开历史压缩验收

日期：2026-12-02。实现前及验收基线：`2957e52852`（已包含 G02 提交及 IME 滚动协调修复）；本记录对应 G03 实现与验收。
对应 [G01–G03 实施记录](../completed/design-group-chat-next-phase.md)。

## 实现与决策

- 复用现有检查点表、边界指纹、投影与撤回；不新增数据库版本，不改原消息树。
  即使全局启用物理清理前缀，本群也保留原文和分支。
- 共享摘要采用 `rikka.group-summary.v1` 信封，历史成员 ID/名称由来源记录确定，合并时保留并去重。
  用户界面只显示和编辑可读正文，保存时保持版本与身份元数据。
- 摘要输入重新构造为带身份的公开正文记录，排除所有推理、签名、工具输出、注解和记忆。
  专用提示词要求保留用户要求、各成员观点、共识、分歧、未决问题。
- 请求时将摘要投影成受保护的 quoted USER 数据，绕过模板与系统提醒提升。
  不直接共享原始 provider 消息信封，也不把其他成员观点提升成 system 指令。
- 手动压缩仅限空闲且无待发消息。常驻滚动 sheet 显示摘要模型、输入预算、目标和保留量；先预览来源范围再确认。
  手动压缩期间拒绝名单/参数更新及重试/续写；生成或有待发消息时拒绝编辑/撤回摘要。
- 轮前自动压缩使用现有全局开关（默认关闭）及阈值/目标/保留比例。
  根据冻结的本轮成员计划，采用扣除回复保留量后的最小输入窗口；整轮开始前完成检查点提交。
  明确点名发言也走该路径。预算包含当前成员自身推理，排除其他成员推理，不引用外人成本 usage 锚点。
- 每位成员开始前及实际请求组装后再次检查预算；备用模型使用自己的窗口。
  群请求关闭私聊消息条数截断。成员间超窗则停止后续成员，不在流式中或成员间重新压缩。
- 失败、空摘要、覆盖不足或取消不写截断兜底检查点；自动路径走错误/暂停收尾。
  网络阶段可取消，短提交段保持 DB/内存一致；提交前复核来源指纹。

复用检查点而不另建摘要存储，延续既有分支/撤回/归档兼容；采用整轮前预算而不在成员间重压，避免同一轮成员读取不同摘要边界。

## 环境和隔离

- 实体机 PJX110 / Android 15，ADB `6c841f95`。
- 设备测试包为 `app.androidrik.rikkahub.nativeverification.debug`，真实 Application、Room、ChatService、聊天页面和请求装配。
  包名与启动加载状态先校验；临时设置在 `finally` 恢复。普通 Debug 和 Release 不接收夹具数据。
- 真实接口通过主机回环代理转发，读取既有正常 Debug 提供商配置；真实密钥只留主机内存。
  设备收到新建的模型/提供商引用和虚拟 token。源设置前后哈希一致，结束时清理临时配置和 ADB reverse。

## 结果

| 项目 | 实际结果 |
| --- | --- |
| JVM / 普通构建 | **794 项相关单测通过，0 失败/错误/跳过**，含 12 项新增公开摘要/身份/预算/编辑/导入用例；普通 arm64 Debug 构建通过 |
| 手动 UI | 真正打开群「压缩历史」面板，预览来源并确认；显示模型及本轮最小输入预算，原消息节点不变；面板截图已检查 |
| 本地接口矩阵 | **15 次请求捕获通过**：手动摘要、两成员请求、THIS_ONLY 重试、续写、空摘要失败、取消、自动压缩、失败暂停、成员间超窗、轮前停止 |
| 隔离 | 摘要请求不含夹具思考/工具/注解；摘要不出现在 system 段，另一位成员请求不带外人推理。自身历史推理仍按现有提供商语义处理，不宣称所有成员请求都去除自身推理 |
| 重试与续写 | 重试压缩区域中的旧回复，旧候选及原发言者保留，摘要失效；恢复有效检查点后续写仍保留发言者与边界 |
| 原文与撤回 | 全局 prune=true 时群原文及分支仍保留；撤回恢复完整窗口；分支/候选变化及切回的指纹行为由 JVM 覆盖 |
| 自动压缩 | 32K 与 4096 配置窗口混合，扣除 512 回复预算后以 3584 输入预算处理。摘要提交后依次发言；首位长回复导致下一位超窗时停止，不移动边界 |
| 失败/取消 | 空摘要不落截断检查点；自动失败暂停且无成员启动；轮前压缩中停止无成员启动；手动压缩期间拒绝并发重生成，取消不落检查点 |
| 冷启动 | 独立 force-stop 后重新运行测试进程，从 Room 加载检查点和正确窗口，原始历史仍在 |
| 真接口 | **3 次 HTTP 200**：`deepseek-flash` 生成摘要并作为成员 A 使用摘要；`zai-org/GLM-5.3-Flash` 作为成员 B 使用同一公开摘要。来源哈希未变 |
| G02 回归 | **12 次夹具请求通过**，继承/覆盖/预设、队列冻结、重试/续写、备用模型和缺失引用行为保持 |
| 导出/恢复 | PNG、JSON/ZIP 导入、新 ID 重映射、备份恢复和 LAN 双 peer 往返通过；新增摘要正文、身份、有效边界均保留 |
| 输入审计 | A=0、A'=0，未新增豁免；15 项审计自测通过 |
| 普通应用 | 核对正常 Debug 应用 ID、无测试 instrumentation 后更新安装，RouteActivity 冷启动和前台活动检查通过（本次启动约 1.1 秒） |

新增设备测试使用受控 Compose v2 时钟，等待真实 IO 时推进时钟。
Room 时间字段按毫秒核对。导入/备份/LAN 夹具与生产导入器一致，单独落库检查点，不假设 `insertConversation` 保存独立表。

普通包：`build/group-chat-g03/Neomix-group-chat-g03-debug.apk`。
SHA-256：`528467871332e4825e36058e3bcf1a64d8c091013ab65340d9acc52c3d6559c3`。

## 复现与证据

```powershell
$env:GRADLE_USER_HOME = '<work>\gradle-home'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
python -B scripts/verification/build_group_chat_g03_host.py
python -B scripts/verification/run_group_chat_g03_device.py --serial 6c841f95
python -B scripts/verification/run_group_chat_g03_device.py --serial 6c841f95 --live --skip-install
```

普通构建和相关单测：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest `
  --tests '*Group*Test' --tests '*Compress*Test' --tests '*Checkpoint*Test' `
  --tests '*Conversation*Test' --tests '*Prompt*Test' --tests '*MessageQueue*Test' `
  --tests '*Context*Test' --tests '*SubscriptionProviderLockTest' `
  --tests '*SchemaVersionConsistencyTest' --tests '*UpstreamConversationConfigTest' `
  --tests '*MessageFts*Test' --tests '*Reasoning*Test' --offline --max-workers=2 --console=plain
```

`--live` 要求源 Debug 已有上述两个兼容提供商的可用配置；不从命令行传入密钥。
证据在 `build/group-chat-g03/`：

- `fixture/`、`live/`：请求元数据、主流程和冷启动日志、源配置哈希、事件、合成会话及面板截图。
- `native-build.log`、`G03-native-host.apk`：独立设备宿主。
- `g02-regression.log`、`g02-requests.json`：G02 回归。
- `v02-regression.log`：带新摘要的 PNG/归档/备份/LAN 往返。
- `final-build.log`、`jvm-summary.json`、`ime-audit.log`、`ime-audit-tests.log`：普通构建、测试和审计。
- `normal-startup.log`、`normal-output-metadata.json`、`Neomix-group-chat-g03-debug.apk`：普通应用装机、启动与产物。

## 验收边界

- token 占用为本地估算，实际组装后再检查；不保证所有提供商计数完全相同。测试配置窗口用于预算选择，不测试远端服务最大窗口。
- 真接口为既有 OpenAI 兼容接入，未扩大验证到 Google/Anthropic 原生协议或订阅提供商线上身份签名。
- 模型摘要的观点覆盖受提示词和既有硬事实覆盖检查约束；不保证自然语言摘要无语义损失。原文保留、可撤回、失败不截断兜底。
- LAN 为同一实体机上的隔离双 peer 经实际网络传输；未做两台实体机或旧客户端互测。
- 未运行 Release/R8、低端机、其他 ROM、人工 TalkBack 或键盘逐字输入专项。群队列仍未新增跨重启恢复。
- 不包含 G02 其他生成参数覆盖，也不实现 G04–G07 的多成员点名、群记忆、群工具或主持策略。
