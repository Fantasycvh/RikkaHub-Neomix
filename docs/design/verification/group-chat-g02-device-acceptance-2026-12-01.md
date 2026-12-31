# G02 群内成员参数覆盖验收

日期：2026-12-01。实现前基线：`3ee272c602`；本记录对应 G02 首批实现与验收。
对应 [G01–G03 实施记录](../completed/design-group-chat-next-phase.md) 与 [后续规划](../drafts/design-companion-next-steps.md)。

## 实现范围

每位群成员新增可选模型和思考覆盖，保存于原 `groupChat.members[].overrides` 配置中，数据库仍为 v87。

| 状态 | 行为 |
| --- | --- |
| 模型覆盖为空 | 沿用助手模型；助手未指定时沿用全局默认 |
| 存在模型覆盖，模型 ID 为空 | 明确使用全局默认，不跟随助手以后换模型 |
| 存在具体模型 ID | 仅该群、该成员使用指定模型 |
| 思考覆盖为空 | 沿用助手档位及预设 |
| 存在思考覆盖 | 使用本群档位/命名预设，AUTO 与空预设均为显式选择 |
| 恢复沿用 | 清除对应覆盖；「全部恢复沿用助手」同时清除模型与思考覆盖 |

「本群参数」面板及输入栏模型/思考快捷控件均通过字段级会话更新保存，不写回助手全局。
成员管理和点名/排序不拥有覆盖字段，旧界面快照不会覆盖刚保存的参数。生成中修改只影响之后发起的轮次。

生成、提示词预览、UI 当前模型及预算统一使用 `Conversation.resolveGroupMember`；
缺失成员、模型、预设和已失效能力均明确报错，不按同名对象重新绑定。
订阅历史限制只检查本成员的公开发言，另一位成员的订阅模型不锁定当前成员；失败回退也不能绕过该边界。

入队时冻结预期成员、有效模型 ID、思考档位、预设及标量映射、当时可用的备用模型 ID 与思考映射。
派发时重新检查引用、能力和历史限制。计划不包含 Settings、Provider、密钥或请求头。
冷启动配置尚未加载时延后捕获计划，等待真实设置后再解析，避免冻结初始化占位配置造成的缺失错误。
重试/续写保留原发言者，使用该成员当前本群配置；旧候选与模型快照保持原样。

## 环境与隔离

- PJX110 / Android 15，ADB `6c841f95`。
- 设备测试运行于独立包 `app.androidrik.rikkahub.nativeverification.debug`，使用真实 Application、Room、设置、ChatService 和聊天页面。
- 测试先校验包名并等待应用和设置加载，临时设置在 `finally` 恢复。
- 真接口只读正常 Debug 应用的既有提供商配置；真实密钥仅存在主机回环转发器内存。
  设备接收新建的提供商/模型引用及虚拟 token，不复制源提供商对象或其自定义鉴权字段。
- 本地夹具及真实接口运行均记录源设置 SHA-256，前后一致。临时转发配置文件与 ADB reverse 在结束时清理。

## 验收结果

| 项目 | 实际结果 |
| --- | --- |
| JVM | **516 项通过，0 失败/错误/跳过**。含 19 项新增 G02 测试，以及会话、队列、预览、思考配置、订阅锁定和版本/排序护栏回归 |
| 本群参数 UI | 真正打开面板，选择全局默认与 OFF；模型选择弹层切到指定模型，选择命名预设并保存；再通过 UI 恢复沿用并重新选择全局默认。助手全局与另一群配置不变 |
| 本地 HTTP 接口 | **12 次请求捕获通过**：同一助手在私聊、群 A、群 B 使用预期配置；第二成员非流式发言使用自己的覆盖；所有群请求无工具和私聊 canary |
| 命名预设 | UI 选择 `G02专注` 后，实际请求捕获 `reasoning_effort = g02-focus-effort`，非仅检查存储字段 |
| 队列与失效 | 流式响应被夹具暂缓时入队 A/HIGH，再把群和全局改为 B/OFF；派发仍为 A/HIGH。删除已排队模型时显示错误并暂停，不发出该请求，不替换成其他模型 |
| 重试/续写/回退 | 旧回复 THIS_ONLY 重试后旧候选和原模型仍在，新候选按原成员的当前覆盖生成；续写同样保持成员。注入 503 后采用原定备用模型，身份和工具隔离不变 |
| 冷启动 | 明确 force-stop 后重启测试进程，覆盖、显式全局默认、OFF 与完整历史均保持，面板选中状态正确 |
| 真实接口 | **3 次 HTTP 200**：`zai-org/GLM-5.3-Flash` 流式（A 的显式全局默认）；`deepseek-flash` 流式（另一群的 A 沿用助手）；GLM 非流式（B 的本群覆盖，界面仍点名 A） |
| 首版完整群聊回归 | 真实页面创建空群、点名/依次发言、成员间停止、流式中停止、重试、续写、图片导出与进程冷启动/成员重排均通过 |
| G01 回归 | 删除创建者的真实 UI 清理链、65 条分页/筛选、分支/检查点/共享图片保留、独立列表编辑与冷启动通过；86→87 迁移测试通过 |
| V02 回归 | PNG、JSON/ZIP、数据库备份恢复与 LAN 双 peer 传输通过。夹具新增指定模型、显式全局默认与思考覆盖，全部配置及稳定 ID 往返一致，群类型仍为 group |
| 输入审计 | A=0、A'=0，未新增豁免；15 项审计自测通过；差异空白检查通过 |
| 普通应用 | 普通 arm64 Debug 构建通过，核验应用 ID 与无测试 instrumentation 后更新安装；RouteActivity 冷启动与前台活动检查通过 |

新增 G02 用例使用 Compose v2 测试时钟。等待真实网络时显式推进受控时钟，避免页面收集器清理及 SharedFlow 完成通知等待测试调度器。
本地 SSE 夹具使用稳定响应 ID；截图采用实际设备画面，避免多窗口局部捕获的缩放误差。最终面板截图已检查。
设备矩阵完成后增加的初始化占位配置保护由新增 JVM 用例验证；最终普通包重新构建、装机并冷启动通过，未为此重复付费接口请求。

## 复现与证据

设备宿主构建：

```powershell
$env:GRADLE_USER_HOME = '<work>\gradle-home'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
python scripts/verification/build_group_chat_g02_host.py
python scripts/verification/run_group_chat_g02_device.py --serial 6c841f95
python scripts/verification/run_group_chat_g02_device.py --serial 6c841f95 --live --skip-install
```

`--live` 需要源 Debug 应用已有 DeepSeek 及第二个兼容提供商的可用配置，不从命令行接收或打印密钥。
首版停止/导出回归使用 `run_group_chat_device.py --fixture`；新群入口定位改用独立群查询。

普通构建与 JVM：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest `
  --tests '*GroupChat*Test' --tests '*GroupConversationIndexTest' `
  --tests '*Conversation*Test' --tests '*MessageQueue*Test' `
  --tests '*SchemaVersionConsistencyTest' --tests '*UpstreamConversationConfigTest' `
  --tests '*MessageFts*Test' --tests '*Prompt*Test' --tests '*Reasoning*Test' `
  --tests '*SubscriptionProviderLockTest' --offline --max-workers=2 --console=plain
```

证据位于 `build/group-chat-g02/`：

- `fixture/`：G02 主流程/冷启动日志、12 次请求元数据、事件、配置/历史与面板截图。
- `live/`：3 次真实接口请求元数据、主流程/冷启动日志、事件与源设置哈希。
- `core-regression/fixture/`、`core-regression.log`：首版完整流程与停止/导出回归。
- `v02-regression.log`、`g01-regression.log`、`g01-restart.log`、`migration-regression.log`：恢复、生命周期和迁移回归。
- `final-build.log`、`ime-audit.log`、`ime-audit-tests.log`、`normal-startup.log`：构建、审计和普通应用启动。
- `G02-native-host.apk`：独立验收宿主；`Neomix-group-chat-g02-debug.apk`：普通应用包。

普通包 SHA-256：`5b405c469c0121c8f5196ac058b070e812787189d7d6e06f7e1c2583711d36e3`。

## 保留边界

- 首批覆盖模型、思考档位及命名预设。温度、top-p、maxTokens 等仍从助手读取，未提供群内覆盖。
- 队列仍为进程内队列；冷启动验证的是已保存的群配置和历史，不表示待发队列新增了跨重启恢复能力。
- 真接口采用回环转发的 OpenAI 兼容接入，捕获到的 OFF 对应通用编码为 `reasoning_effort: low`。
  不据此扩大宣称 DeepSeek 原生 thinking 字段、Google/Anthropic 原生协议或订阅提供商线上能力已验证。
  订阅历史边界、缺失预设和能力变更由 JVM 用例覆盖。
- 测试模型窗口配置为 32K/64K，以检查 UI 与运行时选择一致，不测试服务端最大上下文。
- LAN 为单实体机上的独立双 peer 数据根，经实际网络传输；未做两台实体机互测。
  两端均为本批代码，旧客户端不承诺理解或保留新增的覆盖字段。
- 未运行 Release/R8、低端机或人工 TalkBack 专项；G03 手动/自动群压缩尚未实现。
