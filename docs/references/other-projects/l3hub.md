# L3Hub（AndyerNotFound/L3Hub-RikkaHub-Fork-WFadnf）借鉴评估

> 评估：**2026-12-05**（全量面首轮）。许可证 **AGPL-3.0**（`FORK.md` 许可证节 + 仓库根 `LICENSE` 在；文本未逐字核对）。
> 定位：RikkaHub 的**同源二次开发版**，对外名 L3Hub，靠独立 `applicationId` 与原版共存；主笔 Wether Flar（615 笔 first-parent 里 594 笔），仓库主 AndyerNotFound；在 Termux 上开发、**本机不编译**、不走 PR、直推 master。
> 本地副本：`<work>\projects\L3Hub-RikkaHub-Fork-WFadnf`（独立克隆，HEAD `594e33367`，2026-12-02，已与 origin 核对一致）。旧的部分克隆 `<work>\projects\fork-l3hub` 停在 `e5f7e196`（11-02），**已过期勿再用**。
> 与既有评估的关系：[design-agent-task-runtime.md](../../design/in-progress/design-agent-task-runtime.md) §二（2026-11-02，HEAD `e5f7e196`）只解剖了它的**子代理执行模型**，结论「只学投递协议、不学执行模型」，已随 P0–P4 落地，**本轮决议不变**。本轮覆盖其余全部功能域的增量（`e5f7e196..594e33367`）。
> **2026-12-12 更新**：首轮 14 条候选里 11 条已由另一会话在 12-05 落地（见 §八）；增量复检到 `97dcb20b58`（见 §九），它已把子代理运行时从 Rust 内核搬回 Kotlin，上面的决议再次得到印证。增量新增的 2 条 P3：工具调用 ID 校验已于当日（12-12）在本仓落地（`14ef95ce4b` + `46a4f79ae3`，做法见 §九），任务清单回执瘦身暂缓。
> 路径缩写：fork 侧 `R/` = `app/src/main/java/me/rerere/rikkahub/`、`F-AI/` = `ai/src/main/java/me/rerere/ai/`、`F-WS/` = `workspace/src/main/java/me/rerere/workspace/`；本仓侧 `N/` = `app/src/main/java/app/androidrik/rikkahub/`、`N-WS/` = `workspace/src/main/java/app/androidrik/workspace/`。
> 返回 [索引](../../research/peer-apps-benchmark.md)。

## 〇、规模与证据级别

| 项 | 值 | 口径 |
|---|---|---|
| 本轮增量 | **764 提交**（first-parent 615，其中合并 20） | `git rev-list e5f7e196..HEAD`；含两次上游合并（3.3.0 @ 11-17、3.3.3 @ 12-02） |
| 相对上游 3.3.3 的分叉量 | 1427 文件，+123,005 / −15,416；新增 997 文件 | `git diff 17739023e HEAD`；新增里 app 主源码 241、**单测 78**、`:datacenter` 26、`:ai` 25、`:workspace` 18 |
| 自有模块 | `:datacenter`（独立 App）、`:syncproto`、`:extension-api`、`:mediagen`、`:oauth`、`:ui` | 根目录目录结构 |
| 文档 | `FORK.md` 1736 行（实现笔记 + 失败记录）、`docs/fork-features.md` 906 行（按域验收清单）、专题稿 6 份 | 本轮全量读了前两份 |

**证据级别**：fork 文档全量 + **候选项逐一回 HEAD 源码核实** + 本仓侧 grep / 读文件取证。未覆盖：56 条远端分支里未合并的约 40 条（只评 master）；未装机实测（设备上装有 `com.rikkahub.l3hub.wfadnf.debug`，本轮未操作）。

**读它的文档要打两个折扣**（都已实证）：① 它自述本机不编译、验证走 CI，FORK.md 里十几处标「未编译验证 / 未真机验证」；② **文档漂移**——11-02 轮发现 wait 模式与层数写错，本轮又发现 11-16 写的 `AnimatedModalBottomSheet` / `ui/components/SheetMotion.kt` 在 HEAD 已不存在（`SaltModalSheet(` 51 处、`ModalBottomSheet(` 0 处）。**结论以代码为准。**

## 一、它是什么

同源 fork，但已经长成另一个产品：上游 3.3.3 的全部功能 + 自有的**上下文门限（MAX 硬拦）**、**轮中引导**、**子代理**、**提供商请求调度（RPM/TPM/时间窗/定时锁定）与计费**、**工作区安全（三态权限 / 拦截命令 / 联网隔离 / 路径掩盖）**、**横屏三栏**、**跨构建数据搬运（`.l3b` 分层包 + 数据中心 App）**、**调色板 / 动效 / 形状体系**、**内置 SSH 服务端**。相对上游 +12.3 万行，是本仓台账里体量最大的同源 fork。

对本仓的意义有两类：**少数真缺口**（本仓审批是工具级、它做到了命令级；本仓设置解码是整份的、它做到了逐条）和**一份同题对照件**（权限三档、备份互通、动效收口，它都先做了一遍，包括做错又回滚的部分）。

## 二、值得借鉴（按价值排序；落地状态见 §八）

### 2.1 候选池

| # | 项 | fork 实现 | 本仓现状（取证） | 量级 / 判定 |
|---|---|---|---|---|
| 1 | **Shell 命令分档免审批** | `R/data/ai/tools/WorkspaceCommandPolicy.kt`（167 行纯函数）：`Risk { READ_ONLY, WRITE, DANGEROUS }`；自写引号词法，遇 `$` 反引号 `>` `<` `(` `)` `{` `}` 直接判「不确定」；对 `find -exec/-delete`、`git` 子命令、`sort -o`、`xxd -r`、`rg --pre` 做参数级特判。**只读免审批，危险命令即使用户把工具设成免审批也要确认**，拿不准一律审批。`WorkspaceCommandPolicyTest` | `N/data/ai/tools/WorkspaceTools.kt:100-110` 默认 `workspace_shell` 需审批；覆盖表是 `Map<String, Boolean>`（`resolveWorkspaceToolApproval`，`:109`）——一放开连 `rm -rf` 一起放开，**无命令级判定**（`WorkspaceCommandPolicy\|isReadOnlyCommand` 0 命中；`RuleEngine.kt` 是写后出口审计，不是准入分档） | **P2，~0.5–1 天**。同时关掉两条旧挂账的「放行」半边：NMoi ③ 命令内容级判定、PurrCat blocked-first |
| 2 | **多态列表逐条宽容解码** | `R/data/datastore/SettingsFields.kt:82` `decodeListLenient`（约 20 行）：整表解码抛 `SerializationException` 时改成逐条 `decodeFromString`，认不出的只丢那一条并记日志；提供商 / 媒体生成 / TTS / ASR 四个列表都走它。`SettingsLenientDecodeTest` | `N/data/datastore/PreferencesStore.kt:776` 整体 `decodeFromString`；本仓有意「读取失败绝不回退为空配置」（`:1102-1104`，防默认值抹盘），但没有逐条兜底 ⇒ **一条未知 `type` 让整份设置解码失败、启动卡死**。触发面：导入别家 fork 的备份、装过带新提供商类型的分支构建后回切 | **P2，~2–3 小时**。只取逐条解码这半边，「失败退回默认值」那半边不跟（与本仓防抹盘设计相反） |
| 3 | **工作区拦截命令规则** | `command_intercept_enabled` / `command_intercept_rules` 两列（DB 42→43）；每行一条，`glob:rm -rf *` 或裸通配符按整段匹配、`regex:` 做包含匹配；整条命令与 `;` / 换行 / 管道 / `&&` 分段都查；拦截点 `R/data/repository/WorkspaceRepository.kt:253`，执行前读库；被拦命令以工具 JSON 回给模型（带命中规则），不抛异常栈 | 0 命中 | **P3，~0.5 天**。与 #1 配套：#1 是内置分档，这条是用户 deny 表 |
| 4 | **SSH 工作区写工具 + 后台命令** | 写工具：翻转 `fileWriteTools` 能力位，写走 SFTP。后台命令：`F-WS/ssh/SshWorkspaceBackend.kt:237` `startBackgroundCommand`，状态文件放远程 `/tmp/rikkahub/background/<taskId>.{log,pid,status}`，`setsid`（回退 `nohup`）脱离会话，退出码先写临时文件再 rename，进程组 TERM→KILL；`SshWorkspaceBackendTest`（嵌入式 SSHD [自述]） | `N-WS/Workspace.kt:33-42` SSH 能力位 `fileWriteTools = false`、`backgroundTasks = false`（注释「只能经 shell 修改文件」）；但后端 `N-WS/ssh/SshWorkspaceBackend.kt:66 writeText` / `:142 writeAbsoluteText` **已存在** | **P3，~1–2 天**。写工具只差能力位 + 审批路径核对；后台命令要实现 |
| 5 | **提供商请求调度 ProviderGuard** | `F-AI/provider/ProviderGuard.kt:23`（rpm / tpm / 自定义时间窗 / 定时锁定 / 余额刷新间隔 / cURL 覆写）+ `R/data/ai/ProviderGate.kt:150`（校验点在 `UsageRecorder` 包住每次请求的位置，聊天 / 标题 / 翻译 / OCR 共用）；三种窗口算法（滚动 / 固定 / 首条请求）；历史用量从 `usage_record` 回读，重启后长窗口仍有效。`ProviderGuardTest` | 0 命中。本仓有 `UsageSource` 流水，数据面现成 | **P3，~1–2 天** |
| 6 | **费用估算 + 余额预警** | `ModelPricing`（输入 / 输出 / 缓存命中与写入 / 每次固定费）+ `PriceRule`（时间段 / 输入 token 数 / 表达式三种变价），请求开始那一刻的价目结算。`ModelPricingTest` / `ModelRepricingTest` / `BalanceThresholdTest` | `ModelPricing\|PriceRule\|\.cost\b` 0 命中；`balanceWarning` 0 命中 | **P3**：费用 ~1 天，余额预警 ~2 小时 |
| 7 | **轮中引导（Guidance）** | `R/data/ai/GuidanceInjection.kt`（188 行）：引导包成一条**合成工具调用**写进当前助手消息（工具名 `guidance` 不注册进工具表；id `g_` + 16 位十六进制，规避 OpenAI 40 字符上限；每次插入新 id）；请求组装时 `expandInjectedTools` 展开成 user 消息；顺序 通知 → 清单 → 引导；本轮第一步不插；末尾已是合成调用则整批跳过。`GuidanceInjectionTest` / `GuidanceInboxTest` | 无轮中注入钩子（`pendingParts\|AgentHooks\|ConversationInbox` 0 命中）；只有「跳过提问并发送」（`N/service/ChatService.kt:1185` `enqueueFirst`）。上游 #2383（消息队列直接插话）仍在观察 | **P3，~1–1.5 天，需拍板**（要动 agent 循环钩子与请求组装） |
| 8 | **输出被上下文挤占截断 → 压缩重试一次** | 提交 `9e4e4f640`：`F-AI/ui/Truncation.kt` `isTruncatedOutput()`；`AgentLoop.kt` 里「finishReason 是截断 **且** `completion×10 < maxTokens×9`」判为被上下文挤占（不是撞输出上限），丢弃未执行的工具调用，`ChatService` 压缩后重试，只重试一次。`AgentLoopTest` +74 行 | `N/data/ai/ContinuationPolicy.kt` 对 `length` 一律走续写；挤占场景续写会带着同样的上下文原地再截 | **P3，~半天**。启发式（Gemini 思考吃掉输出预算时会误判，但只多压一次、失败无害）；建议先确认真实样本再做 |
| 9 | **设置字段登记表 + 反射守卫测试** | `SETTINGS_FIELDS`：每个字段一条 `SettingsField(key, property, set, encode, decode)`，键声明 / 读 / 写三合一；`SettingsFieldsTest` 用例含 every settings property has exactly one field / round trip / only changed fields are written | 无等价守卫（`SETTINGS_FIELDS\|SettingsFieldsTest` 0 命中）。本仓踩过同款坑：DeepSeek OCR 六个字段漏接 `PreferencesStore` 落盘 | **P3**。轻量版只加守卫测试 ~半天；完整版字段表重构是大改，不建议 |
| 10 | **SSH 凭据解不开时清理** | `R/data/sync/SshCredentialSanitizer.kt:20` `dropUnreadable()`：导入时（`BackupManager.kt:420`）清掉解不开的密文段，打开编辑页时再校验一次并回写，界面如实显示「未填写」 | 只有报错文案（`N/data/repository/WorkspaceRepository.kt:1224`「Saved SSH credentials cannot be decrypted…」），坏密文一直留着 | **P3，~2–3 小时** |
| 11 | **Sheet 统一退场** | 原则 [自述]：`visible=false` 时先 `hide()` 播完再拆窗口，52 处调用点统一；参考实现 `SheetMotion.kt` **已不在 HEAD**（被 SaltUI 迁移替换，只在历史里） | 98 处 `ModalBottomSheet(`、53 处 `rememberBottomSheetState(`、20 处 `.hide()`——按钮触发的关闭多数是硬切（打开有动画、关闭一帧消失） | **P3，~0.5–1 天**。自研，不依赖它的代码 |
| 12 | **工作区联网隔离** | `workspace/src/main/cpp/workspace_exec.c`：`exec proot` 前装 seccomp BPF，`socket()` 非 `AF_UNIX` 域返回 `EACCES`，另拒 `io_uring_setup` / `pidfd_getfd`；启动器缺失、过滤器装不上、自检不过一律**拒绝启动**。已知不覆盖：已继承的 fd、`SCM_RIGHTS` 传来的 fd、经 `AF_UNIX` 连本机 daemon [自述] | 0 命中（本仓的「Shell 兼容模式」是关 seccomp 加速，不是隔离） | **P3，~1–2 天，需拍板**。是否要沙箱断网是产品决定 |
| 13 | **路径掩盖 `~/`** | `R/data/ai/tools/WorkspaceTools.kt:62` `maskText`：提示词、参数说明、结构化结果、命令输出里的工作区根路径对外显示为 `~/`，工具输入接受 `~` 并还原；本地与 SSH 通用。`WorkspacePathMaskTest` | 0 命中 | **P3，~半天**。提示词卫生：省 token、不把 `/data/data/…` 泄进对话 |
| 14 | 小件 | `list_agents` 工具（`R/data/ai/tools/local/SubAgentTool.kt:22`）；`AskUserSheet` 抽屉问答（`R/ui/components/message/AskUserSheet.kt:50`）；应用内语言；应用锁；界面缩放 50–200%；显示模式四选一 | 并发池本仓已有（`SettingsDefaults.kt:120`）但模型无法列出在跑的子代理；`ask_user` 本仓走 [design-ask-user-interrupt](../../design/completed/design-ask-user-interrupt.md)（结构不同）；语言 / 锁 / 缩放 / 显示模式 0 命中 | **P3**，各 2 小时–半天 |

### 2.2 同题对照件（不是独立候选，供在审设计稿参考）

- **权限三档**。本仓 [design-session-permission-modes.md](../../design/completed/design-session-permission-modes.md)（已落地）是**会话级** `PLAN/GUARDED/FULL`，并写明非目标「不做工具白名单级 override」。L3Hub 已上线的是**两层**：助手级 `ExecutionPermission { READ_ONLY, APPROVAL, FULL }`（`R/data/model/Assistant.kt:132`）+ 工作区级每工具 `WorkspaceToolMode { DISABLED, APPROVAL, AUTO }`（`R/data/model/WorkspaceToolMode.kt:9`）。评审时可对照四点：① `FULL` 只跳过审批，**不重新启用被关闭的工具**；② 独立的「计划模式」开关被它移除并折进 `READ_ONLY`，旧 `planMode=true` 迁移为 `READ_ONLY`；③ 三态复用 `tool_approvals` 列不升 DB，旧布尔 `true→APPROVAL`、`false→AUTO`，**未知值解码为 `DISABLED`**（源码注释：An unrecognized value must not re-enable a tool that was disabled）；④ 尚未开始的调用在执行前再查一次关闭状态。
- **备份互通**。本仓「备份互通根治」未立项。fork 的原版兼容导出（fork-features §9.1 [自述，未读源码]）：把库 `user_version` 降到原版的 34、换 `room_master_table` 指纹、把原版解码会报错的多态取值降级或丢弃。本仓 DB 已到 85，与上游差距远大于它的 43 对 34，**风险更高，只列观察**。

## 三、已有等价（勿立项）

| fork 功能 | 本仓对应 |
|---|---|
| 消息双层折叠「展开前面的 N 步」 | `N/ui/components/message/ChatMessageCot.kt:94-100` 整轮折叠（design-whole-turn-folding） |
| `workspace_read_file` 的 `offset` / `limit` | `createReadFileTool` 已带同参数 |
| `workspace_glob` / `workspace_grep` | 同名工具已存在 |
| 恢复备份时改写附件绝对路径 | `N/data/sync/LegacyBackupConverter.kt:419` `pathRewrites`（旧包名 → 当前 applicationId，`.debug` 长前缀优先）。注：`AvatarMigration.kt:234 resolveInFilesDir` 只服务迁移、越界返回 null，不是恢复链路 |
| WebDAV / S3 增量备份（`.l3b`） | `N/data/sync/repo/IncrementalBackupService.kt` + 内容寻址仓库（`WebDavPaths.kt` `v3/objects/`） |
| 会话详情里的最终提示词 / 注入来源 | `N/data/ai/PromptInspector.kt` + `PromptAssembly.kt` |
| 动效档位、关闭动效 | `AppSkin.kt:138` `AppSkinMotionTokens` + `DecorativeAnimationGate`（跟随系统 reduce-motion） |
| 子代理并行上限 | `subagentMaxConcurrentRuns`（默认 2） |
| 跨构建数据搬运（数据中心 / IPC 版本同步） | 本仓有 LAN 同步，同设备场景可走本机；且本仓无三渠道同装需求 → 不适用 |
| 自动压缩、DeepSeek 搜索 / OCR / 语音、多 Key 轮换、AMOLED、调色板、自定义字体 | 本仓压缩引擎 / DeepSeek 适配包 / `KeyRoulette` / 皮肤与主题体系均已有 |

## 四、不照搬

- **子代理 = 普通会话 + 全权限 + 自动回投**：11-02 已判不学，本轮未改（它新增的 `wait=true`、回传账本、`list_agents` 不改变结论）。
- **UI 框架线**：Miuix（11-10）→ ImageToolbox 移植（11-21）→ Kelivo 规格层（11-23，当天 Revert）→ SaltUI + Decompose 替换 navigation3（11-22/23）→「设置页与组件层以上游为底本收口」（11-23，46 个文件对齐、17 个整页换回上游）→ M3 官方 `SegmentedListItem`（11-24）。**两周内四换后回滚**，本仓皮肤体系不跟。
- **数据中心独立 App、`.l3b` 分层包**：工程量大，本仓无对应需求。
- **内置 SSH 服务端**（sshd-core，+2 MB，密码复用 Web 口令）：本仓 Web API 已覆盖同等能力，不新增攻击面。
- **文件夹绑定工作区**：本仓无会话文件夹，前提缺失。
- **debug 变体 `isDebuggable = false`**（`app/build.gradle.kts:105`，为 ART AOT 提速）：会破坏本仓依赖 `run-as` 的真机验证流程。
- **强制插话 / 消息队列开关**：本仓队列语义不同，观察。
- **本地推理提供商（LiteRT / GGUF / ONNX）**：它 11-13 加、11-23 自己移除。
- **视频头像 / 动图裁剪 / 视频识别**：域外观察。

## 五、判据记账

- **权限放行不等于重新启用**：全自动档只跳过审批，关闭项保持关闭；未知枚举值一律落到最严的一档。
- **不确定即审批**：命令分档器对任何解析不确定的写法都判需审批——误判只多一次点击，不会绕过确认。
- **危险项不受用户免审批设置影响**：`DANGEROUS` 档在免审批下仍确认。
- **合成载体不注册成真工具**：声明了反而诱导模型去调；短 id 规避 provider 的 `tool_call_id` 长度上限；同一条消息里 id 不得重复（Anthropic 整条拒）。
- **隔离设施失败关闭**：装不上、自检不过就拒绝启动，不静默放行。
- **未知数据不得判死刑**：多态列表逐条解码，丢一条不丢整份。
- **合并恢复只动用户维护的集合**：单值偏好不被备份改动。
- **水位回退 2 秒**：导出期间正在写的会话宁可下次多带一遍，不漏。
- **同设备中转不压缩**：1.2 GB 库压缩约 70 秒，整份复制 0.7 秒。
- **「按标签逐项收放」的官方实现优先**：它 11-24 删掉自写的按压形变插值，理由是 M3 对 `CornerBasedShape` 本就会做。

## 六、负面样本（它的失败比它的功能更有用）

| 现象 | 证据 |
|---|---|
| UI 框架两周四换后回滚 | 见 §四；另有 `archive/pre-rollback-20261201`、`archive/ui-redesign-1201` 两条归档分支 |
| 文档先行、本机不编译 → 「修编译错误」提交密集 | 11-06 / 11-12 / 11-21 / 11-23 多条 `fix(xxx): 修编译失败`；`fix(build): repair compile errors that CI never reached` |
| 守卫加了又删 | 文件行数闸门 11-20 加入 CI（大文件只许降不许升），11-23 移除（`52f09d1fc`，**提交无说明**） |
| 功能加了又删 | 本轮改动卡片 + 撤销（11-15 加，11-23 删，`6a5b08a1d`）；本地推理提供商（11-13 加，11-23 删）；`todo_update` 工具（冗余，删） |
| 提交信息失控 | 多条无意义标题（`BWKBKBXKNKDNKXJ`、`smejsjmsmsnwm`、一串随机 Base64）；提交信息是 GBK 双重编码，直接 `git log` 是乱码，需 `.encode('gbk').decode('utf-8')` 转码 |
| 文档漂移 | 见 §〇 |

对本仓的映射：**文件行数闸门**那条值得记进 longfile 台账——同题尝试过并放弃，虽无原因说明，但说明「只许降」的硬闸在快速迭代期会被移除；本仓的守护测试 + 审计脚本路线（`audit_ime_trap.py` 等）不受影响。

## 七、建议顺序

1. **#2 宽容解码**（2–3 小时，消一类启动卡死）
2. **#1 命令分档免审批**（关两条旧挂账；与在审的权限三档设计稿一起定）
3. **#10 SSH 凭据清理** → **#4 SSH 写工具 / 后台命令**
4. **#3 拦截命令规则**（#1 落地后顺势做）
5. **#5 ProviderGuard** → **#6 费用 / 余额预警**
6. **#7 轮中引导**、**#8 截断重试**、**#13 路径掩盖**（需拍板）
7. **#9 守卫测试（轻量版）**、**#11 Sheet 退场**、**#14 小件**

## 八、落地记录（2026-12-12 回填）

首轮评估只评不施。同日（12-05）另一会话按 §七 的顺序把大部分候选直接落地，下表按提交标题与关键文件核对，实现细节未逐条验收：

| 候选 | 状态 | 本仓提交 |
|---|---|---|
| #1 命令分档免审批、#3 拦截命令规则、#13 路径掩盖 | 已落地 | `80a7bf684b`（`ShellCommandApproval.kt` 三档分档、`ShellCommandBlockRules.kt`、`WorkspacePathMasker.kt` 双向掩盖） |
| #2 多态列表逐条宽容解码 | 已落地 | `2defc143d1` |
| #4 SSH 写工具 + 后台命令 | 已落地 | `c700abf3d4` |
| #5 ProviderGuard、#6 费用估算 + 余额预警 | 已落地 | `77a460298c` |
| #7 轮中引导、#8 截断被上下文挤占 → 压缩重试 | 已落地 | `e8724fb8db` |
| #9 设置字段守卫测试、#11 Sheet 统一退场、#14 里的 `list_agents` / 应用锁 / 界面缩放 | 已落地 | `b21e2fe7f1` |
| — | 上线当日的补洞 | `101ea9cad1`（关掉工作区审批与应用锁的绕过） |
| #12 工作区联网隔离（seccomp） | 不跟 | 没有移植。`80a7bf684b` 改用「一键屏蔽常见外网 CLI」的预设规则，注释写明理由是内核 seccomp 方案兼容风险高（`ShellCommandBlockRules.kt:33`） |
| #10 SSH 凭据解不开时清理 | 仍挂账 | 未见对应提交与符号 |
| #14 里的应用内语言、显示模式四选一 | 未核实 | 提交标题里没有，未回代码查 |

权限三档对照件：本仓设计稿仍在评审（见 §2.2），没有变化。

## 九、2026-12-12 增量复检（`6253db9691..97dcb20b58`，74 条，72 条非合并）

12-09 轮已按标题复检过 `594e33367..6253db9691` 的 27 条（记在 upstream-analysis 12-09 节）。本轮读了相关提交的 diff，并回本仓代码逐处核对，明细在 [peer-verdicts §十五](../../research/peer-verdicts-2026-11-08.md)。结论：

- **新增候选 2（均 P3）**：工具调用 ID 校验（`341e077c5`，本仓同 id 合并会拼接 `toolName` / `input` / `output`）——**本仓已于 12-12 落地，`14ef95ce4b` + `46a4f79ae3`**。做法与它不同：不拒绝重复 id；已执行的同 id 分片视为定稿，新调用另起一条，按 id 改写时只动尚未执行的那一条（`UIMessagePart.kt` 的 `isUnexecutedToolCall` / `indexOfToolCallUpdateTarget`）。本仓没动的一处：`tool_outputs/` 落盘文件名只按 id 取，同 id 复用会互相覆盖。任务清单回执瘦身（`5c3b6e339`）——**暂缓（用户 12-12 拍板）**。
- **已有等价 7**：收件箱投递（`fa27af797`）→ `WorkspaceNoticeInbox`；`ToolOutbox` → `ToolResourceCoordinator`；`result_selector`（`14601b8cd`）→ 落盘 + 翻页 + `ToolOutputCompressor`；环境探针免审批（`e2cee288f`）；后台回执带任务句柄（`9c87c4eb7`）；清单提醒走独立合成消息；路径掩盖的 `~` 语义（它的 `~` 是工作区而 shell 的 `~` 是 HOME，`7e9aa04b0` 才修；本仓 `~` 就是 shell 的 HOME）。
- **负面样本**：`28b6f6834` / `8fdf580f2` 把 12-09 才上线的 Rust 子代理内核整个移除。FORK.md 的原话：子代理能跑，但鉴权、传输和结果回传都得跨进程重做，把主循环也搬过去的那一半没做完就停了。**§2.1 之外再记一条：子代理运行时不要跨进程搬家。**
- **每工具运行时面板**（`cf4f95c2e`：按工具的回执开关、调用频率 1–12 轮、结果查询模式，39 文件 +1883，workspaces 加 `tool_runtime` 列）：观察。本仓只有按工具的审批覆盖与启停，没有调用频率节流。
- **「并行工具调用数」滑杆 1–12、代理上限收窄到 1–4**（`fa27af797`）：观察。
- **proot 绑定告警按精确前缀丢弃**（`e2cee288f`）：本仓没有对应过滤，是否有这条固定噪音需真机抓 stderr 确认。
- **已合入上游 3.3.4 与依赖批**（`bcc8a28d9` / `f14dd5185`，`d711f0dfc` 记了 31 处冲突的取舍）：Kotlin 2.5.0、Compose BOM 2026.12.00、M3 1.5.0、haze 2.2.0，由 CI 编译。可作为本仓「依赖批」的可行性旁证；它的 `ChainOfThought.kt` 是整份重写的，本仓思考链皮肤已分叉，不照搬。

## 附：同步方法

```bash
cd "F:/build/projects/L3Hub-RikkaHub-Fork-WFadnf" && git fetch origin
# 提交标题是 GBK 双重编码，转码后再读：
git log --first-parent --format="%ad%x09%s" --date=short <旧锚点>..HEAD | python -c "import sys;[print(l.encode('gbk').decode('utf-8','replace'),end='') for l in sys.stdin]"
```

下一次评估的锚点：**`97dcb20b58`**（2026-12-10；克隆里看 `origin/master`，本地工作树仍停在旧提交，比较一律用 `origin/master`）。它 12-09 已合并上游 3.3.4（`17739023e..619fe7c75`），本仓同步点在 2026-12-12 已到 `077924ae2c`，这段上游增量不再欠账。读它的提交信息用上面代码块里的转码命令；`git log` 默认顺序下 tip 若是合并提交不会出现在 `--no-merges` 列表里，tip 哈希以 `git rev-parse origin/master` 为准。
