# NMoi-Agent（NickEntry/NMoi-Agent）借鉴评估

> 评估：**2026-10-26**（原 §十三，本地源码调研 `<work>\projects\nmoi`，commit `6149f2a`）。
> 定位：Rust 无头核心 + 各平台原生 UI 的本地优先 LLM 客户端；**stage 0 且大量「写了没接线」** ⇒ 借鉴价值在思路与判据，不在移植代码。代码质量高，每个魔法数带实测依据。
> 返回 [索引](../../research/peer-apps-benchmark.md)。

## 十三、NMoi-Agent（NickEntry/NMoi-Agent）评估（2026-10-26，本地源码调研 `<work>\projects\nmoi`，commit `6149f2a`）

**定位**：Rust 无头核心（~29.3k LOC，510 测试）+ 各平台原生 UI 的本地优先 LLM 客户端（OpenAI-compat / Responses / Anthropic / Gemini 四端口）。**状态 stage 0 且大量「写了没接线」**：写入时刻路由/内容形态 F1-F5/退化检测均有测试但未接进 session/stream 主路径；压缩梯队 L1-L3 仅设计稿（docs/compression.md 自注「未实现」）；Android 壳 ~3.2k LOC 无 DI 无 ViewModel、发送按钮灰置。⇒ **借鉴价值在思路与判据，不在移植代码**（唯一例外是可独立移植的小件）。代码质量本身很高：每个魔法数带实测依据（token 估算误差表、D143 窗口形态修正的口头禅率 0.00→2.30），决策编号（D44/D137/D143/D148）贯穿注释。

### 13.1 值得借鉴（按价值排序）

**① 备份发布前自校验**（`crates/storage/src/backup.rs`）——备份 = Online Backup API 导出到 `dest.tmp`，**在副本上**跑 `integrity_check` + `foreign_key_check`（integrity_check 不查 FK，两个都要），通过才原子改名发布；失败不发布、旧备份不动。fork 已 VACUUM INTO 快照（BackupArchiveEngine.addDatabaseToZip），加一步对快照跑 integrity_check 再进 zip 即可，~0.5 天，直接补强批次 3。**本节最划算项。**

**② 重复读路由 R4**（`crates/core/src/router.rs:167`）——同路径/URL 重复读：未变 → F3 掩码占位（~10 tok），变了 → F2 截断+「与上次差 N 处」。fork 读文件分页已有、**重复读检测空白**——agent 循环反复 cat 同一文件是最常见的上下文浪费。路由共 9 条确定性规则（用户输入/protected 永不路由、二进制→指针、>32k→指针、>8k→截断、>2k 仅可预测类型截断），纯函数命中即停；连同 F1-F5 形态（指针行带 source+位置+token 数+一行描述，模型可自行决定取回）与「内容寻址 ref + 取回确定性严格（不存在就报错，拒绝模糊匹配）」整套归档观 → **沉淀进 `design-tool-output-budget.md`**。

**③ 卸载成本模型两判据**（`budget.rs`）——对批次 1 的 85%/90% 闸门是判据级修正：
- **净节省显式计入回灌成本**：`d·r·turns − (L−i)(w−r) − Σ(refill×turns)`，有测试证明回灌可把节省翻负（budget.rs:873）；
- **`reserve_fixed`**：系统提示/skills 等不随压缩收缩的固定开销先扣再算百分比阈值（budget.rs:96），防「每轮都触发压缩」死循环。

**④ 内容级脱敏**（`redact.rs`，6 类正则：ghp_/sk-/AKIA/PEM 私钥块/URL 凭据/JWT）——在工具输出**进归档时**脱敏（URL 凭据规则须排最前，userinfo 可能嵌 token），命中只记 kind+长度不留片段，幂等有测试；导出时 `contains_secret` 二次扫描（注意：该函数当前只有测试引用，导出路径未接线——抄判据别照抄「已实现」的印象）。fork 批次 4 只做了**日志**脱敏，内容级空白。与上游 #2254 备份加密同属「数据离开设备」防线。~0.5 天，可与 ① 同批。**【2026-11-21 收官】**与 OpenHands #6 合并立项 [`design-redaction-pipeline.md`](../../design/completed/design-redaction-pipeline.md) 并实施：语义边界拍板「仅导出/备份」（落库原文保留）、默认开、URL 凭据规则未进白名单（中置信，确有样本再议）、`contains_secret` 式导出二次扫描未做（本仓 Redactor 落点在出口单点，无二次扫描需求）。

**⑤ 实测判据若干（判据级记账，不实现）**：
- **D46：某上游流式静默丢 `tool_calls` ⇒ 工具循环一律走非流式 `complete()`**——值得对着 fork 常用的中转场景核实一次；
- usage 归一表：Anthropic `input_tokens` 不含 cache 需加 `cache_read+cache_creation`、Gemini `usageMetadata` 累计值用 max 合并、`message_start` 的 cache 计数是占位不可信；
- token 估算**按 (模型，层级，内容类) 三维标定**：L1 用 cl100k 估中文误差 1.94×；EWMA α=0.3、≥3 样本、ratio 夹 0.7–1.8、<1500 token 样本拒收（固定开销稀释）；安全系数只用于预算线判定（L0 ×1.3 / L1 ×1.1 / 已标定 1.0），展示值不带系数；
- 退化检测：流式 n-gram（n=5）连续重复监视器 min_repeats=20 且 min_words≈2000 门控（生成中途停），与 fork loop_detector（回合间）位置不同、互补。

**⑥ 消息编辑分层 D148**（schema v6，`6149f2a`）——用户编辑与 AI/工具改写分独立层（`user_text`+`user_edit_of` vs `edited_text`+`edited_by_tool`），红/蓝色只表示「被工具/AI 改过」，「我改了个错字」不再染成「模型重写过」；配套 D137 的教训：**列表摘要查询的键与实体加载的键必须对齐并用测试钉住**（真机踩过：列表显示 0/0、面板读出 2/2）。对 fork 是 DB 40+ 级另议，与会话级覆盖列议题放一起。

### 13.2 已有等价 / 不吸收

- **已有等价**：三级截断+截断告知（行 2000/256KiB/单行 4KiB + remaining 计数 + 恢复提示——fork 批次 1 同款且阈值动态化更细）；`force_full` 逃生口优先级最高（fork read_file 分页可覆盖，可顺手补一个同名参数，小）；路径安全 resolve/ensure_inside（fork SkillPaths + zip-slip 防护同族）；unique-match edit + AmbiguousMatch（fork edit 工具同款）；上下文分界线（fork 检查点模型无此概念且无意引入）；protected/pinned/locked 三标记（fork 无多级编辑锁需求；注意其反直觉决策 Q7/D11：locked 允许压缩）。
- **不适用**：Rust/FFI 架构（C ABI + panic 不跨界 + JNI 桥 + 符号一致性 CI 脚本——工程上漂亮但前提是业务逻辑在 Rust）；crates/cli doctor（fork 无独立可执行诊断入口的形态）；**Android 壳整体**（stage 0 骨架）；NativeEditText 决策记为**已知问题参照**而非借鉴项——BasicTextField 横屏全屏提取编辑退格残留/密码框明文闪（其文档自认依赖 Compose foundation 版本、非独立可证），fork 纯 Compose 遇到再回来查；D146 返回键分层（fork 已有等价 BackHandler 分层）。
- **不照搬**：启动校验 L0-L3 全套 + 隔离区/undo 双审计表（fork 恢复走 safety_backup 全量回滚路线，行级 quarantine 是另一套哲学；但 **L0 的 WAL 取证一条值得记**：主库缺失而 -wal/-shm 还在 = 同步撕裂 → 拒开；0 字节主库 + WAL 存在 → 拒开（SQLite 会静默丢 WAL）——fork 恢复路径已清陈旧 sidecar，但**启动路径**无此检查，记账备查）。

## 13.3、2026-10-26 → 11-03 增量评估（2026-11-03，`6149f2a..1dd1a24`，155 提交）

155 条全为 NickEntry、0 merge，按 9 组主题评估（Rust/FFI/桌面/Android 壳本身不移植）。总评：**吸收 1 / 候选 3 / 已有等价 7 / 记账与不适用其余**。

**阶段判断（修正）**：`README.md` 仍写「stage 0（地基）」、`docs/PLAN.md` S0 仍进行中——正式阶段**未晋升**；但功能面已从「写了没接线」推进到 Android 0.15 可用聊天（`turn_run` 真发请求/逐字流式/消息·版本·助手·会话·模型编辑/代理/容器壳）。变化最大的是**过程纪律**（PLAN 每条三态化 + `docs/verification.md` V1–V58 真机清单，commit body 普遍写明「真机 Vxx 未走」）⇒ 结论改判为「**接线率大幅提升，但大量处于已实现未真机验证**」，借鉴仍取判据不取代码。

### 吸收（1）

`e3cbed8`：有 tools 时**显式**发 `tool_choice:"auto"`。省略时该网关走另一条翻译路径，`tool_calls.name` 全程空串、工具全废（真机 2026-11-03 定位）；bigeye `llm.py:983` 独立同证。本仓 `*.kt` grep `tool_choice` **0 命中**，落点 `ai/.../ChatCompletionsAPI.kt:556` tools 块后 +1 行 + 单测（tools 为空时不得发）。**✅ 已落地 `064a8b772`（2026-11-03）：`ChatCompletionsToolChoiceTest` 钉住「有 tools 必发 / 无 tools 不发」。**

### 候选（3）

`ddd2860`（D199）零字流退回非流式重发一次（已有正文不重发，否则会拼出不存在的回答；本仓无此回落，需先实测 EventSource 对「忽略 stream 的端点」的实际行为）· `ed39bf2`（D185）压缩摘要尾附「历史已结清。当前任务：<原样复述用户指令>」（本仓 `CompressPrompt.kt` 无此字段；不概括、不新增消息，避免 `last_user` 指到锚点）· 主题聚类中的其余候选均已有等价或记账（见下）。

### 已有等价（7，勿重复立项）

逐字输出开关 = `Assistant.streamOutput` · 多会话并发 + 发送队列 = `ChatService.kt:737/778/1116` · 压缩窗口读回 = `Conversation.kt:177-194` · 过程块折叠 = `ChatMessageThinkingSteps.kt:39-46` · tool_call 空 id 兜底 = `ChatCompletionsStreamDecoder.kt:232` · 备份带 workspace = `BackupArchiveEngine.kt:120-128` · 重试保留上一版 = `GenerationHandler.kt:1494-1496`。

### 修正既有结论（§13.1）

- **⑤ D46「工具循环一律非流式」存疑**：NMoi 本轮已把**每轮**都改成流式（含工具轮），根因最终定位到网关缺 `tool_choice` 与零字流，而非「流式本身丢 tool_calls」。⇒ 建议改判为「显式 `tool_choice` + 零字退回非流式重发一次后，流式可用」；D46 的原始证据是否同因待核。
- **⑥ 消息编辑分层 D148 已被作者真机两次撤回**：v6 双覆盖层（后改顶掉先改）→ v8「一版两正文列 `origin_message`/`tooledit_message`」，编辑就地改当前显示组。本仓无「AI/工具改消息」层，**不应再作借鉴目标**；可借判据只剩 D150「显示的那一组是唯一真相」。
- **D231–D233 per-conversation workspace 当天回退**：负面样本（迁进去等于把老文件藏起来）——老数据默认留共享、迁移须增量可回退。

> 记账：`0.15an` 并行工具批次、`0.15ax`「吞块」、`0.15ay` 容器覆盖安装均标「未动工」，不要当已实现引用；`0.15ap` 世界书、`0.15aq` 档位设置同。**（2026-11-08 修正：`0.15ap` 世界书 D278–D283、`0.15aq` 档位 D274/D275、`0.15an` 车道并行 D254 均已在本期落地接线，见 §13.4。）**

## 13.4、2026-11-03 → 11-08 增量评估（2026-11-08，`1dd1a24..d7fe1b0`，173 提交，D185–D289）

173 条全为 NickEntry（0 merge），三路源码深读（世界书 / 其余特性簇 / 对照本仓现状）。总评：**吸收 0 / 候选 5 / 已有等价 12 / 记账与不适用其余**。阶段判断：原记账里的三大「未动工」项本期全部落地并接线（世界书、档位、车道并行），「写了没接线」模式收敛为两处残留（世界书命中说明 UI、`reserve_fixed` 未与世界书体积挂钩）；但流程上新增「设计稿先落 docs、实现带 D 编号、验证清单 V 编号」的三段纪律，工程节奏健康。

### 候选（5，按价值排序）

1. **上下文图片清单 + 淘汰 + View-Image 工具（D248/D269/D270/D272）**——本仓**无任何历史图片上下文管理**：附件随消息永久重发，长会话带图上下文只增不减。NMoi 机制：`images.rs` 清单默认 20/硬顶 100、新图置前超容丢最旧；「临时额度」= 满了还能多留几张、活到下一次思考结束（`agent.rs:308` 每轮 trim）；`view_image` 工具（注册 `tools.rs:278`，path 限附件目录）让模型**主动把被淘汰的图拉回上下文**；两种模式 D270——inline 直发 / path 只附路径+要求模型真调得动（`session.rs:554`）。对本仓落点：图片清单可挂在请求组装处（input transformer），View-Image 挂 workspace/工具生态，~2 天。**候选池里最值钱的一项。**
2. **工具调用按车道并行（D254，`1e2b32a`）**——本仓 `GenerationHandler.kt:804` 对 tool_calls **串行** forEach。NMoi 判据：车道 = Read(并发4)/Workspace(1)/Process(并发4)，未声明的默认 Workspace 串行防写冲突；结果按调用下标 slots 回填保证顺序；`agent.rs:535 run_batch` + 单测。对本仓可直接映射（读类工具并行、shell/workspace/审批类串行），~1 天，注意与本仓审批流（Pending 挂起）的交互。
3. **任务锚点（D185，`ed39bf2`，§13.3 已列候选）**——本期已接线（`session.rs:767/1091` 拼进压缩摘要消息末尾，`anchor.rs:26` 从最后一条 user 消息**原样**截取不概括、不新增消息防 `last_user` 指错）。本仓 `CompressPrompt.kt` 仍无此字段，判据不变，~0.5 天。
4. **DB 迁移前留副本（`65e13bf`）+ 迁移可重执行（D260，`284e0b1`）**——`.v<旧版本>.bak` 副本 + 迁移函数幂等（v17 撞 duplicate column 的真机教训）。本仓已有降级隔离重建（beta.14）但**升级路径**无迁移前快照；Room 迁移包一层「先 VACUUM INTO 快照再跑 migration」+ 幂等守卫，与 [[db-downgrade-rebuild-and-schema-version]] 的防护哲学同族补齐另一半，~0.5 天。
5. **发图压缩（`4a7d465` 内）**——本仓发送侧未见位图压缩代码（对照报告确认）。NMoi 发图压缩 + 附件尺寸上限。小件，可与候选 1 同批。

### 已有等价（12，勿重复立项）

- **世界书核心语义（D278–D283）**：本仓是 NMoi 的**字段超集**——本仓有 secondaryKeywords+selectiveLogic 二次收窄（NMoi 多关键词只 OR）、`lorebookInjectBudgetTokens` 预算裁剪（NMoi 无 token 预算）、`lorebookIds` 多册任意绑定（NMoi 只有 enabled 合并无优先级）、SillyTavern 内嵌卡导入（NMoi 只有自有格式，ST 导入仅计划稿）、大小写不敏感枚举（两边都已根治）。位置枚举两边同族（BEFORE/AFTER_SYSTEM/TOP/BOTTOM/AT_DEPTH/BOTTOM_OF_CHAT）。差异判据两条可记账：NMoi 扫描窗口**含 assistant 消息与思考文本**（本仓「非 SYSTEM 消息」是否含思考待核）；NMoi 注入消息带 `SourceTag::WorldBook` 进档位白名单不降级（本仓压缩对注入内容的处理判据可对照）。
- 只换一条 regen（D284）= 本仓 MessageNode 追加候选天然只换那一条；重试失败三选一（D227/D228）= 树结构天然保留两版（残文候选 + 上一版），线性+版本模型才需要三选一弹窗。
- 按角色分模型（D289 六角色 disabled/follow/model 三态）= 本仓 Settings 已有 9 个角色字段（title/suggestion/ocr/compress/translate/fast/memoryConsolidation/imageGeneration/fallback），translate 回落 chat 即「follow」态。
- 代理栈（D226）= 本仓全局 + per-provider 代理（`SettingsProxySelector` + provider 级 Inherit）比 NMoi 全局单代理更细；其本地 SOCKS5 收拢端点与容器 netshim 垫片不适用（容器接线已停，bionic/glibc 不兼容，D237 只留清理——负面样本）。
- 「正在生成」卡死修（D249 finally + 对账）= 本仓已根治（[[generation-hang-subagent-runjob]]，SubagentRunner 裸 runJob）。
- 流式逐字 / 停手自动保存 / 会话绑工作区（D271，`workspace_id` NULL=跟助手）= 本仓同形（助手绑 + 会话 `workspaceCwd` 覆盖）。
- 消息=parts/v15、按块编辑、折行、版本=块（D255–D259）= 本仓 UIMessage content parts 同构，线性版本层是其存储形态的必然，无增量判据。
- 会话私有附件目录 + 删除即清目录（D216）= 本仓 FilesManager filesDir 子目录同族；存储管理页本仓刚做完工作区磁盘占用（`6b049a40f`），会话图片维度暂无需求。

### 记账（判据级，不立项）

- **压缩两条线默认 0.45/0.55 + 默认窗口 1M（D285/D286，`budget.rs:313/721`）**：作者真机迭代后把触发线从 0.75/0.92 大幅下调到建议线 0.45/绝对线 0.55、窗口默认 128k→1M。本仓 ladder 触发默认 80%——**方向相反的数据点**，等净化观察期（[[context-purification-design-state]]）双口径数据回来后一起判，不单独动默认值。
- **edit_message 工具（D177）**：模型经工具改自己历史消息（只排队、轮收尾统一落库 `session.rs:1287`；锁定消息拒绝；只读工作区不声明；改写落红 `blockedit.rs:6`）。本仓无此能力且暂无需求场景，安全边界四件套记档备查。
- **随包预设四态（D178/D287）**：`preset.rs` Follow/LocalEdited/UpstreamNewer/Conflict，判据 = 本地摘要 vs base_hash、上游 version/hash（非时间戳）；内置册 = 虚拟册不复制数据、「恢复默认」=逐条 follow、补缺不删。本仓若将来做「随包提示词/预设内容更新」机制，这套状态机是现成判据。
- **世界书命中说明 UI（`summarize`/`matched_keyword` 已导出未接线）**：又一个「写了没接线」残留，若本仓做 lorebook 命中调试面板，直接实现「上下文面板显示每条命中关键词」即可，不参照其半成品。
- 模型字段来源徽标/资源更新按字段对齐（D201–D213）、界面刷新周期可调（D277）、模型多选与五档资源匹配（D202/D214）——壳层 UX，无判据增量。

### 不适用（Rust/FFI/桌面/壳层本身）

signing 指纹钉死（D170）、tar.gz 自研解包（D164）、容器覆盖安装自检（D165/afcf82f）、netshim arm64 CI、目标占用报告脚本、抽屉/过程卡系列 UI 修复（D209/D265–D268）、Windows 阻塞继承修复（e2bb959）等基建与壳层件。

### 修正既有结论

- §13.3 修正项⑥「消息编辑分层不再作借鉴目标」不变；但 D150「显示的那一组是唯一真相」在本期继续演化成 v15 parts 投影（`04e8bce`）——本仓 parts 模型天然满足，判据关闭。
- §13.1⑤ D46 已彻底改判（本期全流式 + `tool_choice` 显式 + 零字退回三件套），原「工具循环一律非流式」结论作废。
- 阶段词「stage 0」从本期起停用：README 仍写 stage 0 但功能面（世界书/档位/并行/图片管理/存储管理/代理）已越过可用线，风险只剩两处残留接线（见上）。

> 判决汇总（候选 7 / 记账 14 / 等价 12+ 的拍板清单）：[peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md)

## 13.5、2026-11-08 → 11-10 增量评估（2026-11-10，`d7fe1b0..92585e8`，32 提交，D290–D309）

> 证据分级：**S** = 本仓源码 file:line 实读；**D** = NMoi 提交 diff 实读（`git -C F:/build/projects/nmoi show`）；**G** = 本仓 grep 扫描（非穷尽，「0 命中」不证明绝对不存在）；**待核** = 未证实，仅作线索。
> 范围：32 条（功能 17 / 重构 2 / 修复 2 / 文档 11），全 NickEntry、0 merge，`git diff --stat` 44 文件 +6224/−432；阶段判断不变（README/PLAN 本区间未改，「stage 0」一词继续停用）。

总评：**吸收 0 / 候选 5（P2×1、P3×4）/ 已有等价 12 / 不适用 7 / 记账 11（均按项计，`ed9b336` / `22fc123` / `5144a1b` 跨类）**。本轮 NMoi 在「世界书触发时序」「压缩入口 + 文件清单」「视觉覆盖」「多 Key 池」「两级多选 / 拖动排序」上集中补课，方向与本仓既有实现大面积重合——**真正有增量的只有一条判据：压缩摘要保留本段工具痕迹 / 文件清单（D296）**，其余是补课、UI 细节或本仓已领先。另有两处进展要记：D305 把挂了两个月的「压缩没有任何入口」补上（D296 的清单因此才真正可消费）；D291 主动标注「这一批没有本机实测」——「写了没接线」的老毛病仍在（组件先落地、消费者后补），但从「当已实现引用」变成了「自己标注」。

**判决一览**：D290 等价 · D291 等价（+记账）· D292 **候选 P3**（面板）/不适用（会话私有路径设计稿）· D293 等价（注入进内置册）/不适用（/tmp 隔离）· D294 不适用 · D295 不适用 · D296 **候选 P2** · D297 等价+记账 · D298 等价 · D299 等价 · D300 **候选 P3** · D301 等价 · D302 等价+记账 · D303 等价 · D304 等价（本仓领先）· D305 等价+**候选 P3** · D306 等价（本仓领先）· D307 等价 · D308 **候选 P3** · D309 等价（本仓保真度更高）· `84abaf4`/`2d7d38d`/`11ad376`/`92585e8` 不适用 · 文档 11 条（10 条记账；`5144a1b` 归 D293 计）。

### 候选（5，按价值排序）

1. **P2｜压缩摘要里保留本段用过的文件 / 工具痕迹（D296 `1dfda3c`，D305 `566607c` 前置解除）** —— 本仓压缩输入**只取 Text part**：`summaryAsText` 的 `when (part)` 里 `Reasoning` / `Tool` 全为空串（S：`ai/src/main/java/app/androidrik/ai/ui/Message.kt:222-231`），而压缩源正是 `plan.toCompress.map { it.currentMessage }.messagesForAuxGeneration()`（S：`ChatService.kt:2195`）⇒ **工具调用的参数（文件路径）与被读结果都进不了摘要，也没进覆盖率闸的分母**；本仓设计稿已自认这是损失①（S：`docs/design/in-progress/design-multi-pass-compression.md:22`、`:37`）。NMoi 判据（D：`crates/core/src/compress/files.rs`、`compress.rs` 的 `append_section` 两处调用）：从这段工具调用参数里扫会话路径，摘要末尾加「这一段用到的会话文件」一节，12 条 / 600 字封顶，超了写「其余 N 条没列出」；**只搬清单不搬内容**、只留真的还在的、预算不够整节不接、附件不进清单。本仓落点：压缩前扫 `UIMessagePart.Tool.input`（S：`UIMessagePart.kt:173-176`，`toolName` + JSON `input` 现成）抽路径 → 与 `summaryAsText` 产物并列成附录（或让摘要器看到「工具名 + 关键参数」一行）；可写前缀按本仓可写/只读区取 `/workspace`、`/tmp`、`/upload`、`/skills`、`/tool_outputs`（S：`WorkspaceTools.kt:1000-1014`、`di/RepositoryModule.kt:95-113`）。量级 **~1–1.5 天**（扫描 + 去重 + 截断 + 单测，无 UI）。**两处差异待核**：(a) 本仓文件在**工作区**（可跨会话、可远程 SSH、可离线），NMoi「只留真的还在的」在本仓远程/离线工作区拿不到存在性 → 建议清单标「存在性未核」而非静默过滤；(b) 本仓工具痕迹里还有 `/tool_outputs` 这类归档路径，是否都该进清单要看本仓工具输出归档策略。

2. **P3｜世界书触发时序四字段：`matchWholeWords` / `sticky` / `cooldown` / `delay` + ST 导入映射（D307/D308/D309，`22fc123`）** —— 本仓 `RegexInjection` 有 `keywords/useRegex/caseSensitive/scanDepth/constantActive/secondaryKeywords/selectiveLogic/matchAssistantPrompt`（S：`Assistant.kt:621-660`），**没有**整词匹配与 sticky/cooldown/delay；匹配是 `contains`（S：`Assistant.kt:753-768`），ST 导入的 `SillyTavernEntry` 也没有这四字段 ⇒ `ignoreUnknownKeys` 下**静默丢弃**（S：`ExportSerializer.kt:484-520`）。NMoi 判据（D）：sticky 把扫描窗口由 `scan_depth` 伸到 `scan_depth + sticky`；delay = 历史不足 N 条不激活；cooldown = 最近 N 条提到过就先不注入，**判据是「最近一次提到」而非「上一次生效」**——后者要跨轮状态、会和归档/压缩打架，其注释与界面都写明这是近似；整词匹配用词边界、**中文没有词边界要写进界面**。落点：`RegexInjection` 加 4 个同款默认值字段（0 / false）+ `isTriggered` 时序判定 + ST 映射 + 条目编辑面板 3 个数字框 / 1 个开关。量级 **~1 天**。**不要照抄的两点**：(a) 其 `is_active` 里 `nearest >= reach` 是恒假死判断（`window.iter().rev().position` 值域 ≤ reach−1），借判据别抄代码；(b) 整词匹配在 Rust regex 的 Unicode `\b` 下对中文并非绝对不命中（汉字也是 word char，被标点/空格包住仍可能命中），其「等于匹配不到」的界面文案**不严格，待核**——本仓若做，文案写「按词边界（对连续中文基本不生效）」。

3. **P3｜世界书两级多选：批量导出 / 条目复制移动（D300，`74290c9`）** —— 本仓世界书页只有**单册**导出与导入（S：`LorebookPage.kt:416`/`:433`、`:290`），没有多选、没有跨册复制/移动；册与条目两级均已支持左滑删除与拖拽排序（S：`LorebookPage.kt:333`/`:672`/`:185`）。NMoi 判据（D）：册/条目两级多选互斥、状态只活在页面；多册打包成 `{"version":1,"type":"lorebook","books":[…]}` 可原样导回；**条目复制/移动到另一册必须换新 id**（同 id 在别的册里可能是另一条）；长按 2 秒进多选、长按那行自动勾上。本仓已有可复用的多选 + 批量 zip 导出范本（S：`ui/pages/chat/DrawerFilesPanel.kt:64-94` 工作区文件面板），落地主要是 LorebookPage 的 UI 改造。量级 **~1 天（纯 UI）**。价值中等：重度用户整理多册时才有感，排在 1–2 之后。

4. **P3｜手动压缩先 plan 后 run：按前显示「压走哪一段」（D305，`566607c`）** —— 本仓手动压缩对话框只给参数（目标 token / 保留比例 / 保留条数 / 追加指令），点确认就跑（S：`CompressContextDialog.kt:43-250`）；切分函数 `estimateCompressionPlan` 已是纯函数且有测试（S：`CompressionPlanner.kt:69-100`、`CompressionPlannerTest.kt`），真实压缩路径也先在执行侧算 plan（S：`ChatService.kt:2188-2193`）⇒ 对话框打开时先调同一函数显示「将压缩 N 条（约 X token）/ 保留 M 条」成本很低。NMoi 判据（D）：压缩**永久移走一段历史**，先让用户看清移走哪段再按，比点下去就消失的按钮诚实；plan 不调模型、不动数据。量级 **~0.5 天**。

5. **P3｜会话信息面板（长按会话 → 详细信息，六项可长按复制）（D292，`ed9b336`）** —— 本仓 grep `会话信息|详细信息|ConversationInfo` 于 `app/src/main/java` **0 命中**（G）；抽屉长按菜单有置顶 / 重生成标题 / 移动助手 / 移动文件夹 / 记忆 / 删除等，但没有信息面板（S：`ConversationList.kt:385-430` 菜单项、`ChatDrawer.kt:410-460` 回调）。NMoi 六项：会话 id（要能复制，因为上下文里永不出现 id）、名称、当前版本消息数 / 请求数 / 用户数 / 助手数；**「当前版本」不是所有版本加起来**；读不出来写「…」不写 0（0 会被当成空会话）；代价是现读一次库、**不做缓存（缓存 = 第二份真值）**。本仓数据现成（`Conversation.messageNodes`、`ConversationEntity`），量级 **~0.5 天**。价值偏低（诊断 / 外链用：本仓无跨会话工具，会话 id 主要用于 Web API 与反馈排查）——列出来备查，不建议排在 1–4 之前。

### 吸收（0）

无。本轮没有可「直接照做」的判据：D296 是补本仓已自认的损失，但仍需按本仓工作区模型重新设计；其余为补课 / UI。

### 已有等价（12，勿重复立项）

1. **D290 助手级世界书启用集 + ＋面板计数（`9570052`）** —— 本仓 `Assistant.lorebookIds` 即「助手级生效册集合」，另有 `allowConversationPromptInjection` 让会话单独覆盖（S：`Assistant.kt:176`/`:186`）；＋ 面板扩展行显示生效计数（S：`FilesPicker.kt:216-239`），两级选择器按册绑定、只读展示条目、`Lorebook.enabled` 控制是否可选（S：`ExtensionPicker.kt:194-260`）。差异仅「生效 / 启用」双计数 vs 本仓单计数——记账即可。
2. **D291 视觉覆盖：发图前先转录（`a1d33ba`）** —— 本仓 `OcrTransformer` 同角色：主模型无 IMAGE 模态时逐张图调 OCR 模型转文字替换图片、带缓存（S：`OcrTransformer.kt:43-100`），模型用 `settings.ocrModelId`、提示词可编辑 `settings.ocrPrompt`（S：`Settings.kt:98-100`）。差异：本仓只在主模型不收图时触发（`OcrTransformer.kt:66`），失败写 `[ERROR, OCR failed]` 继续而不是回落发原图；NMoi 可强制覆盖 + 失败回落。**不立项**；若将来要「强制视觉覆盖」开关，架构已就位（记账）。
3. **D297 界面四件（`5cedf80`）** —— (1) 默认窗口值：本仓窗口来源是 `customContextLength > contextLength > 全局覆盖 > 256K 兜底`单点解析（S：`utils/ContextLength.kt:20-21`、`Settings.kt:210`），没有 NMoi 那种 placeholder 写死 `128000` 的第二处；(2) 角色卡 ↺：本仓 `onClear` 置 null 即「跟随 / follow」（S：`SettingModelPage.kt:162-272`）；(3) 动作行只留最后一段：本仓动作行按消息渲染，没有「一轮多段各挂一排」形态；(4) 置顶高亮：本仓有置顶分区头 + 图钉（S：`ConversationList.kt:262-280`/`:366`），但没有主色加粗——纯装饰差异，记账。
4. **D298 角色卡齿轮 + 角色系统提示词（`868b722`）** —— 本仓六个旁路角色的提示词均可编辑：`titlePrompt` / `translatePrompt` / `suggestionPrompt` / `ocrPrompt` / `compressPrompt` / `memoryConsolidationPrompt`（S：`Settings.kt:81-103`），角色模型选择在设置页集中给出（S：`SettingModelPage.kt:162-272`/`:587-649`）；「没有消费者就不摆开关」本仓同哲学。差异只是入口形态（集中设置页 vs 每卡齿轮）。
5. **D299 世界书条目左滑删除（`4e52242`）** —— 本仓册与条目两级都已是 `SwipeToDismissBox` + 确认对话框（S：`LorebookPage.kt:333-361`/`:672-700`、`:440-453`）。
6. **D301 供应商 / 模型长按拖动排序（`ae1deb8`）** —— 本仓供应商列表与模型列表都已可拖（S：`SettingProviderPage.kt:89-223`、`ModelListPage.kt:131-200`），且同样「搜索框有词时不给拖」（S：`SettingProviderPage.kt:92`）；本仓用显式拖柄，不需要 2 秒长按（更易发现）。NMoi 的「顺序原来没有存处 → 拖完回弹」是本仓未踩过的坑（本仓顺序即持久化列表）。
7. **D302 多 Key 模式与 Key 池（`950accb`）** —— 本仓是超集：`apiKeys: List<ApiKeyEntry>`（每把 key 带 `enabled`、稳定 id）+ 每 provider 内联编辑器（新增 / 删除 / 启停 / **拖拽优先级**）（S：`ProviderSetting.kt:157`/`:209-213`、`ProviderConfigure.kt:808-925`）；失败按序换 key（S：`GenerationErrorPolicy.kt:89-124`），HTTP 状态码识别比 NMoi「用户手点状态」更准（S：`GenerationErrorPolicy.kt:117-126`）。差异：本仓默认「顺序 = 优先级」（`KeyRoulette.default()` = `OrderKeyRoulette`，S：`ai/.../util/KeyRoulette.kt:16`/`:37`）；**按请求轮询的 `LruKeyRoulette` 已实现，但只在搜索线接线**（S：`search/src/main/java/app/androidrik/search/SearchService.kt:93`，聊天 provider 全用 `default()`，如 `OpenAIProvider.kt:135`）——那是本仓自身可选策略（顺序 = 优先级更贴前缀缓存），不是本轮 NMoi 增量；NMoi 的「手动标正常 / 错误」被本仓启停开关等价，「收藏优先」= 本仓顺序首位。记账。
8. **D303 ＋面板格子（`4beef0b`）** —— 本仓 ＋ 面板已是 `FlowRow` 格子：拍照 / 相册 / 草图 / 视频 / 音频 / 文件（S：`FilesPicker.kt:160-178`），下方是扩展（带生效计数）、手动压缩（带消息数）、提示词预览、定时任务、工作区 / MCP 行（S：`FilesPicker.kt:216-285`）；NMoi 五格中四格是假入口，本仓相反（视频 / 音频只在 Google 供应商下显示，隐藏优于假入口）。差异只有「按住渐深」纯样式（记账）。
9. **D304 文件附件只收文本、拼正文（`996fed2`）** —— 本仓是**超越**：`DocumentAsPromptTransformer` 把 PDF / DOCX / PPTX / EPUB 解析成文字进提示词（S：`data/ai/transformers/DocumentAsPromptTransformer.kt:15`，`document/src/main/java/app/androidrik/document/` 下 Pdf/Docx/Pptx/Epub 四个解析器），NMoi 自认「PDF / 图片 OCR / docx 没做」。
10. **D305 压缩入口（`566607c`）** —— 本仓压缩线本就领先：手动压缩对话框 + 自动压缩阶梯 C3→C2→C4 + 覆盖率闸（硬事实逐字 ≥0.8）+ 检查点表（S：`CompressionLadder.kt:1-60`、`CompressContextDialog.kt`、`ChatService.kt:2147-2300`）；缺的只是 plan 预览（→候选 4）与摘要工具痕迹（→候选 1）。
11. **D306 四角色接消费者（`8cbae23`）** —— 本仓四角色全有消费者且提示词可编辑：标题（S：`ChatService.kt:1985-1990`）、建议（S：`ChatService.kt:2063`）、翻译（S：`data/ai/TranslationGenerator.kt:49`）、压缩（S：`data/datastore/SettingsExtensions.kt:46`、`ChatService.kt:2179-2190`）；另有 fast / memoryConsolidation / imageGeneration / fallback 角色（S：`Settings.kt` 角色字段区）。
12. **D307 / D309 次级关键词 + SillyTavern 导入（`22fc123`）** —— 本仓已有且保真度更高：`secondaryKeywords` + `selectiveLogic` 四逻辑（S：`Assistant.kt:641-643`、`:783-804`）、per-entry `scanDepth` / `caseSensitive` / `useRegex` / `constantActive`、token 预算裁剪（S：`Assistant.kt:861-884`）；ST 导入是独立实现：`entries` 对象识别、`key` / `keysecondary` 的 `/regex/flags` 解析、`selective=false` 丢次键、六个 `match*` 合并成 `matchAssistantPrompt`、ANTop / ANBottom → `AT_DEPTH` 修正（S：`ExportSerializer.kt:333-458`/`:484-520`），比 NMoi 的机械翻译更全。缺的只有候选 2 的 4 个时序字段。

### 不适用（7）

- **D294 `/tmp` 会话隔离（`6622d38`）+ D293 前半（`5144a1b`）**：本仓隔离单位是**工作区**而不是会话——rootfs 内 `/tmp` 按工作区一份、启动时清 rootfs `/tmp` 与 `/var/tmp`、删工作区整目录删（S：`WorkspaceManager.kt:39`/`:89`/`:93-96`/`:476-483`），会话共享工作区是**特性**（多会话 / 子代理 / 终端协同），会话级 `/tmp` 隔离与共享工作台语义冲突；「没有会话上下文时 `/tmp` 报错不回落」在本仓无对应概念。**记账一条**：proot `-b` 目录不存在时静默不生效——本仓容器挂载前是否也 `mkdirs`，**待核**（`WorkspaceManager.kt` 的 tempDir 创建路径未逐行核）。
- **D295 跨会话只读 Session-Files（`c80adee`）**：前提是「会话私有 `/tmp` 与 `/chat`」；本仓无会话私有文件概念（附件是按 folder 的 ManagedFile，工作区文件按工作区共享，S：`data/files/FilesManager.kt:56-77`），需求被「共享工作区持久化」天然满足。工具设计判据仍记档：开关关着**不声明**（不是声明了再拒）、只读、五步校验每步点名、结果带「来自另一个会话」来源、**上下文里永不注入会话 id**。
- **D292 的会话私有路径 / 压缩继承设计稿（`ed9b336` 内 `docs/session-paths.md`）**：同上，路径模型不适用；面板部分已进候选 5。
- **`84abaf4` SwipeDeleteRow 抽取 / `2d7d38d` 多选顶栏动作条抽取 + 2 秒长按**：组件层重构，本仓已有 `DragOrderState` / `SwipeToDismissBox` / 多选组件，无判据增量。
- **`11ad376` clippy / `92585e8` 拖动 1 秒 + 末行居中**：样式与工程细节。
- **D297 动作行只留最后一段**：本仓无「一轮多段正文各挂动作行」形态。
- **10 条纯文档提交**（`0bf7f36` / `216eeb5` / `a2d46b7` / `555af8b` / `8f7843e` / `961b71a` / `411a14f` / `0913e81` / `83ba756` / `fce14bb`）：验证单 / 执行单，计入记账，不单列。

### 记账（判据级，不立项）

- **D292 两条通用判据**：「读不出来写「…」不写 0」（0 是另一种假话）；「低频面板现读一次库，不为它加缓存——缓存就是第二份真值」。
- **D293**「凡应用往上下文里塞的话一律进可编辑内置册」——本仓角色提示词集中在 `Settings` 可编辑（S：`Settings.kt:81-103`）已符合大半；细粒度「逐角色恢复默认」暂无，若做角色齿轮再加。
- **D296 设计约束**（候选 1 详）：只搬清单；预算不够整节不接、草稿正文一字不动；附件不进清单（本仓附件与工作区文件本就是两套，天然如此）。
- **D297**「默认值只有一个来源，界面读常量」——本仓 `ContextLength.kt:20-21` 是单点，同判据已满足。
- **D301**「搜索有词不给拖」本仓已同款（S：`SettingProviderPage.kt:92`）；「行高用 `onGloballyPositioned` 实测而不是固定行高」「`key()` 保住 Composable 身份」「超时只能靠 `withTimeout`」——Compose 细节，本仓 `DragOrderState` 已覆盖前两点。
- **D302**「轮询位置只在内存」「删供应商把 key 池一起清」——本仓 key 存在 provider 文档里，天然随 provider 删除；「状态用户手点、不猜请求结果」本仓反而更准（已能提取 HTTP 状态码）。
- **D303**「不给假开关但也不让点了没反应」；「按住渐深 0→0.9 / 120ms 明确反馈」。
- **D304**「只看 MIME 会把 `.md` 挡在门外 → 扩展名白名单 + 读时看 0 字节」；「截断这件事写在正文里，不只写日志」（本仓文档解析的上限提示是否同款，**待核**）。
- **D305**「plan / run 两步」「不给百分比假进度条」「兜底默认开且返回 `forced` 并照实写」「压缩与聊天用同一个 key 选择」——前两条进候选 4，后两条本仓已同（压缩走同一 provider / key 链路）。
- **D306**「旁路不落库」「没有配置就不发请求、失败不出声；只有用户明确点的那一次才写原因」「建议点一下只填输入框不直接发」「记 `suggestFor` 防删光重发再扣一次费」——最后一条本仓是否有同款去重，**待核**。
- **D307 / D308**「次级键为空 = 老数据零变」「三个时序字段默认 0 = 关」「中文无词边界写进界面」「cooldown 判据是最近一次提到、不是上次生效」——候选 2 的设计约束。
- **D309**「认不出的位置数字点名报错，不替用户挑一个最常见的位置」「`selective=false` 丢 `keysecondary`」「单册分支曾把原始文本喂给导入、转换后的 root 被忽略（真 bug）」——本仓 ST 导入已修同类坑：曾把任意 JSON 静默导成 0 条目空册（S：`ExportSerializer.kt:339-344` 注释），两条可并列做回归清单。
- **「写了没接线」复查**：D296 的 `files.rs` 在 D305 之前只有单测与 example（作者明说）；D298 只给已接消费者的卡上齿轮；D303 五格四假入口但配「差什么」文案；D291 明说这一批没有本机实测（唯一验收面 V102）。⇒ 老毛病仍在（组件先落地、消费者后补），但已从「当已实现引用」变成「主动标注」；引判据时仍要逐个查消费者。
- **未真机验证**：D291 V102（无本机实测）、D300 从 `Switch` 上起手左滑未验、D302 自动标错要等 core 带回错误码（现在带不回）——采用对应判据时须自测。

### 修正既有结论

- **§13.4「本仓世界书是 NMoi 字段超集」收窄**：NMoi 本期补了 4 个触发时序字段（`matchWholeWords` / `sticky` / `cooldown` / `delay`）并映射进 ST 导入（D307–D309）；本仓 `Assistant.kt:621-660` 无这四项 ⇒ 本仓仍是**主键 / 次键 / 四逻辑 / 预算 / 扫描源（6 个 `match*` 合并）/ 大小写 / 正则** 的超集，但**触发时序维度落后**，见候选 2。
- **§13.4「NMoi 只有自有世界书格式、ST 导入仅计划稿」作废**：D309 已落机械翻译（位置 / 角色 / `selectiveLogic` 数字映射 + 认不出报错），且修了「单册分支读原始文本」的真 bug；本仓导入保真度仍更高（正则关键词、`match*` 六开关、ANTop 修正），差异只剩候选 2 的 4 字段被丢。
- **「压缩 / 提供商线本仓领先」维持但两处收窄**：(a) 压缩**输入只取 Text part**，工具调用与结果不进摘要、也不进覆盖率闸（本仓设计稿自认）→ D296 判据补这一块，见候选 1；(b) 手动压缩无「先看切点」预览 → 候选 4。
- **「多 Key 线本仓领先」维持，补一条本仓自身现状**：`LruKeyRoulette` 只在搜索线接线、聊天 provider 全用 `KeyRoulette.default()`（S：`KeyRoulette.kt:16` vs `OpenAIProvider.kt:135` / `ClaudeProvider.kt:90` / `GoogleProvider.kt:97`），NMoi D302 的「按请求轮询」对本仓是**可选策略**而非缺口（顺序 = 优先级更贴本仓前缀缓存策略）。
- **§13.3 候选「零字流退回非流式」（`ddd2860`）** 不在本区间，维持待核。
- **§13.4 记账「世界书命中说明 UI」** 仍未接线（D307 只加了「命中了哪个关键词」的判据函数），维持记账。

## 13.5、2026-11-08 → 11-14 增量评估（2026-11-14，`d7fe1b0..a30d0cd`，69 提交，D290–D329 + 0.16b–0.17b）

69 条中约 12 条为唱歌/TTS/ASR 语音域（0.17b，域内不适用）；其余按 7 簇评估。总评：**吸收 0 / 候选 3 / 已有等价 4 / 不适用其余**。背景：§13.4 候选 ①②③④ 已于 11-08 后在本仓落地推送（图片上下文/车道并行/任务锚点/迁移快照），发图压缩判已有等价；本仓另已同源落地世界书触发时序四字段（`d2db4b0f7`，注明 D307-D308）与轮中压缩。注：本地克隆检出分支已从 `toolchain/agp9-neomix` 换到 `master`。

### 候选（3）

1. **压缩分界线可撤回（D324–D327，`26ba288`/`32efd8b`/`cfdd73e`）→ 已落地（2026-11-29 核实，另一会话实施）**：`CompactionCheckpoint.kt:285`「删线即还原」二次确认弹窗，折叠行直接点撤回与摘要 sheet 撤回共用。原判据：归档+摘要+分界线单事务；自动压缩默认关、只认绝对线、只在轮末、进会话不压、armed 过线一次只压一次。注意差异：本仓有 mid-turn 压缩（NMoi 明确不做轮中压，两哲学并列，不改）。
2. **会话私有 /tmp + 跨会话只读 Session-Files + 压缩摘要带文件清单（D294–D296，`6622d38`/`c80adee`/`1dfda3c`）**——会话私有 `sessions/<id>/tmp`、文件工具与容器 `/tmp` 绑定同一份（目录先建否则静默失效）、系统 shell 不映射；Session-Files 跨会话只读默认关不声明（gate CrossSessionRead→Local）；摘要只认 /tmp 与 /chat 前缀列路径+用过它的工具。本仓 workspace 为共享根、无会话私有暂存——**差异真实**，对本仓 workspace 模块是结构性增强。~1–2 天。
3. **命令执行前内容级询问（D329，`ad5485d`）**——三段式：拆子命令→归一化剥 sudo/xargs/timeout→argv 结构化匹配（`-rf`/`-R`/`--recursive`），79 条十组规则库；询问进 turn_busy.asks 异步作答。本仓审批是**工具/子代理级**（`SubagentApprovalQueue` 按 callId），无命令内容级判定——对本仓 shell 审批是精细化方向，规则库可整套移植（纯数据）。~1 天。

### 已有等价（4）

- **世界书反超件 D307–D309**（`22fc123`）：次级关键词/整词/粘性冷却延迟/ST 导入——**本仓 `d2db4b0f7` 已同源落地**（Assistant.kt:651-694 时序判定语义一致），且本仓 ST 导入（ExportSerializer.kt:380-410）更细：`/pattern/flags` 正则识别、selective=false 次键整体作废、ST 六个 match* 并成 matchAssistantPrompt、未知 logic 回退 AND_ANY；NMoi 认不出点名报错+丢弃 probability/vectorized。细节判据一条可记：NMoi 冷却判「最近一次提到」非「上次生效」，避免跨轮状态与归档打架；次级关键词只在正常窗口判、粘性带入的旧命中不被次级再拦。世界书线彻底收官：两家互超的部分都已互相吸收。
- 多 Key 池（D302/D315）：本仓 `ProviderSetting.apiKeys` 列表 + `GenerationErrorPolicy` 401/403/429 换 key + 请求内 rotateProviderKeys 轮换，偏强；NMoi 独有判据 = `markError` 只标一把 + 401/403 **持久标错预跳过**（本仓是轮换重试、无持久 ERROR 标记），小件可补。**仍开（2026-11-29 核实）**。
- 视觉覆盖转录（D291/D298）：本仓 OcrTransformer 整链替换等价；触发条件「模型能力」vs「角色指定」不同，机制等价。
- 断流残文入库可续写（D327 `cfdd73e`）：本仓已有等价收尾路径。

> 记账：D329 询问进 `turn_busy.asks` + `nmoi_tool_answer_json`（JNI 58）异步作答、D318 三层系统提示词拼接、D322 索引摘要批量补写——壳/FFI 形态，不适用。

> 判决汇总见 [peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md) §五 2026-11-14 轮。

## 13.6、2026-11-14 晚增量评估（a30d0cd..122fe5a，2 提交，D330）

> 同步方式：本地克隆直连 fetch（7890 代理挂，`-c http.proxy=` 直连成功）。2 提交全量读 diff。

| 提交 | 实质 | 判定 |
|---|---|---|
| `122fe5a` | fix(audio)：淡入淡出改迭代器（CI clippy 1.100 `needless_range_loop`） | 不适用（CI lint 顺带） |
| `68dc7ee` | **Voice-Caps 只读能力表（D330）**：`voicecaps.rs` 407 行 + `Capability::Voice` 两层声明；模型合成/识别前先问 `{tts, asr, sing, note}`，参数格以回答为准 | 工具本体**不适用**——本仓语音是生成后 UI 播放 + ASR 输入，模型不调用语音工具，「模型先问能力」的产品前提不存在。**判据记账 3 条**：① 工具 JSON 输出「缺字段 ≠ 没配」，未配置条目**显式 `null`**（模型无法从缺失读出「这条没配」）；② 能力声明**两层制**——`Capability` 说「这一档允许」+ `any()` 说「这一轮有东西可答」，只装声库引擎没接不算，防「只会回唱不了的」工具占声明位让模型白试；③ `known_*` 是**快捷清单不是白名单**（写进返回体 `note` 自解释）。④ UI 开关与模型可见判据同源（`svsEngine()` + `VoiceBankRepository.installed`）——本仓既有纪律的又一互证 |

> 判决汇总见 [peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md) §八。

## 13.7、2026-11-17 → 11-18 增量评估（`cc9911a..a0c80bb`，2 提交，D339）

> fetch：SSH（`ssh-fresh/main`）。11-17 轮（`122fe5a..cc9911a`，24 提交）抽样判决已记 §九，未立本台账节；本节起锚点 `cc9911a`。

| 提交 | 实质 | 判定 |
|---|---|---|
| `9db3925` | **图片走 /images，与 /chat 各归各位（D339）**：图片模式的提示写 `/chat/images/<file>`，但文件工具的 `/chat` 前缀只映射会话目录——容器里读得到、工具里读不到，「同一路径两套答案」；统一 `/images`（工具只读前缀 + 容器挂载各归各），旧前缀留兼容，View-Image 两种都认 | **判据记账 2 条**：① **产物路径按域分离，且「提示词里的路径」必须与「工具可见前缀 + 容器挂载」三者一致**——同一路径在不同子系统下可见性不同是最隐蔽的上下文谎报（模型看得到 ≠ 工具拿得到）；本仓媒体文件（MediaStore/files）与工作区 `/workspace` 天然分离，但「给模型的引用路径」与「工具实参路径」是否永远同 namespace 值得挂账核对（压缩摘要机械携带句柄判据的同族延伸）。② 认不出的 `image/*` 用 MIME 子类型当扩展名，不再一律 `.bin`（小件，下载/落盘路径通用） |
| `a0c80bb` | docs(notes)：D339 与 V146 | 不适用（文档） |

**总评：吸收 0 / 候选 0 / 判据记账 2。** 图片域从 chat 独立的方向与本仓画板线一致，无新增动作。

> 判决汇总见 [peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md) §十。

## 13.8、2026-11-18 → 11-28 增量评估（`a0c80bb..1c374470`，150 提交，D340–D443，0.21a）

> fetch：SSH（远端 master→main 改名，merge-base 核验祖先关系）。本轮是懒加载分页/预渲染/文件变更卡片/tokenizer 四条功能线的密集批。总评：**吸收 0 / 候选 1（P3 需拍板）/ 已有等价 ~4 / 判据记账 ~6 / 不适用其余**。

**候选 → 当日落地核查反转为已有等价（吸收 0）**：「workspace 会话文件变更摘要卡片」——本仓 `EditedFilesList`（ChatMessageEditedFiles.kt，ChatMessage.kt:381 已接线）已覆盖工具调用聚合形态：`workspace_write_file`/`workspace_edit_file` 去重聚合、默认 3 条 chips + N 展开、点按导出/分享 sheet，与 D372–D391 的芯片+详情形态同构。**11-28 初判「无变更聚合展示」漏检该组件，勘误**；NMoi 超出部分=shell 侧写入归属（`ff020dd` 共享扫描器+三道归属判据），列观察级不立项。

**判据记账**：① D342 超窗「先摘图、真实超窗压过水位线、提示行说清撤了什么」——本仓 ContextImageEviction 已有摘图，缺「向模型/用户说清撤了什么」的提示行；② D343 read_file 一次一页 48KB 且 force_full 不豁免——预算硬边界不让参数绕过；③ D355–D367 会话分页读五页缓存+「滑动中读库/改窗口/巡游」整套 revert（D357）——与本仓懒加载阶段 1–11 互证：滑动路径上不做读库/改窗口是两家共同教训；④ D346–D353 新页后台预渲染+「页面读完自己报 ready，不靠猜」；⑤ D359 启动七段计时+后台两条车道；⑥ D360 滑动期间请求 120 帧/启动钉最高刷新率（与 BiliPai 帧率判据互证）。

**已有等价**：D439–D441 自写 HF tokenizer（本仓真 BPE 估算不需要）；D442 usage 落库+消息尾行 tokens（本仓 UsageSource 流水线）；D426 删图片/文件连 attachments 行（本仓附件删除链真机验证过）；D423–D425 备份提速 6.4 倍/分项账本/7z 导出（判据级，本仓 BackupArchiveEngine 另有节奏）。

**域外**：D340 内置组跟目录走、D344 工具块归属、D428–D432 模型侧消息编辑工具（模型用工具改消息——与消息树分支模型冲突，观察不跟）、D436–D438 lorebook 内置册/词表条目页、D443 上下文管理面板。

## 13.9、2026-12-23 备份恢复六条（NMoi `d190eb8` / D596）——P2 吸收

> `d190eb8` 修备份恢复六条：①覆盖只清包里真收了的工作区、②pending 库先 `.tmp`+fsync+原子换名并校验 SQLite 头、③换库前 SQLite Backup API 一致快照（含 WAL）+校验+摘要、④换库仅进程级一次、⑤merge 记录基准摘要、换库前变了就中止并提示、⑥草稿仅文字进备份（覆盖清文字留附件）。

本仓吸收（2026-12-24）：②⑤⑥按本仓架构实施（`PendingRestoreStore` 头校验/持久化、`DatabaseFingerprint` VACUUM INTO 摘要+`baseDigest`+过期弹窗、`DraftBackup` under FILES/MISC + `ChatDraftStore.restoreTexts`）；①③④本仓已有等价（恢复不整目录清工作区；safety_backup VACUUM INTO+旧库三件套回滚；`RikkaHubApp.doBoot` 进程级换库）。详见 [backup-restore-six-2026-12-24.md](../../design/verification/backup-restore-six-2026-12-24.md)。

## 13.10、2026-12-31 晚 → 2027-01-01 上午增量评估（`aa1d6cec5c..901f3e65`，14 提交，D647 / D648）——新候选 2

> 评估：**2027-01-01**（本地克隆 `<work>\projects\nmoi`；`origin/main` 与远端 `ls-remote` 均为 `901f3e65e9edccc7ccc389ce3c77ccde1c535390`，已评估基线 `aa1d6cec5c`）。范围含 12-31 23:13 至 01-01 10:45：D647 稳定性修复批（`f44003a6` 等 4 个功能/修复提交）、D648 重试编排 + 报错块 + 子代理状态（`c0cb9a40` 及 5 个后续修复/测试/clippy）、v1.1 发版与 D647/D648 记录、review 后续计划。**总评：新候选 2（P2×1、P3×1）；实施 0。** 上一轮候选（R4 重复读取、会话私有临时工作区等）本轮未落地，状态不变。

### 候选（2，按价值排序）

1. **P2｜持久化报错块（D648，`c0cb9a40`）**
   - **NMoi**：新增 `Part::Error { id, code, text, at }`。轮次终态失败时 `Storage::append_error_message` 追加一条只带报错块的助手消息；`wire.rs` 跳过它，**不进模型上下文**；`ffi/src/errorblock.rs` 分类 `empty / network / auth / http_<code> / unknown`，Kotlin 按类给标题。用户「已读」走 `Storage::dismiss_error`（摘块；整条只剩它就删消息）。取消/停止不挂报错块。
   - **本仓现状**：[ChatErrorReporter.kt](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatErrorReporter.kt#L15-L16) 只在内存 `MutableStateFlow<List<ChatError>>` 中保存错误；[ErrorCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ErrorCard.kt#L116-L117) 默认约 5 秒自动消失。[UIMessagePart.kt](../../../ai/src/main/java/app/androidrik/ai/ui/UIMessagePart.kt#L73-L181) 无报错部件，重启或回看时找不到上轮失败原因。
   - **可复用底座**：本仓已有 [UiNotice.kt](../../../ai/src/main/java/app/androidrik/ai/ui/UiNotice.kt#L15-L87) 的 `uiNotice` 过滤，但目前只给「已生成可见正文后被打断」追加提示，零输出中断刻意不追加。无需照搬 Rust 部件类型；可扩展现有机制或新增专用部件，让终态失败随会话持久化、用户手动关闭，并保留重试入口。
   - **实现红线**：报错只是 UI 事实，不得进入出向请求或改变对话结构；遇到**整条只剩报错**时必须跳过整个消息，不能只剥 part 留下空 assistant 消息（现 `withoutUiNotices` 对只剩 UI 提示的消息返回原样，正是为避免该形态，迁移时需一并处理）。取消与用户主动停止不记失败。工作量估约 0.5–1 天，需补 `wire`/导出/恢复/关闭与重试测试。

2. **P3｜子代理运行状态查询 `sub_agent_status {job_id}`（D648，`c0cb9a40`）**
   - **NMoi**：`SubAgentHost::status` + FFI job 表补 `reason`，工具返回 `{status: running|done|failed|cancelled, reason}`，可按 job id 查询后台子代理。
   - **本仓现状**：[SubagentTools.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/SubagentTools.kt#L50-L110) 的 `SubagentRunResult` 已有 `runId / status / summary / error`；[派发工具](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/SubagentTools.kt#L192) 可后台运行，[列表工具 `list_agents`](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/SubagentTools.kt#L268) 只列预设，不查运行实例。完成结果由系统通知/`await_background_tasks` 送达，本仓采用事件驱动而非轮询。
   - **判据**：如补，只做一个按 `run_id` 读账本/运行器的只读工具，返回终态、结果摘要或失败原因即可；不改变自动续跑与完成通知，不建议引入轮询。由于通知与等待已覆盖主路径，维持 **P3 可选**，不抢在持久化报错块之前。

### 已有等价 / 不立项

- **D648 重试编排**（`crates/core/src/retry.rs`：时刻表 / 区间 + 算式 + 抖动 / 最大延迟 / 网络开关重写）：本仓 [RetrySetting](../../../ai/src/main/java/app/androidrik/ai/provider/ProviderSetting.kt#L21-L27) 已有全局与单提供商覆盖的任意 `delaysSeconds` 阶梯、`keepPartialOnFailure`、`retryAfterPartial`；[GenerationRetryPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationRetryPolicy.kt#L27-L94) 已有次数预算、换 Key、等待状态提示，[GenerationErrorPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationErrorPolicy.kt#L29-L92) 已区分可重试状态、`Retry-After`/准入限流、内容风控、鉴权及半截输出。固定阶梯已能表达时刻表，公式编辑器与独立网络开关收益低，不立项；并发抖动最多留作以后小增强。
- **D648 流式零输出重试 + 重试进度**：本仓 `withGenerationRetry` 已包住生成请求，半截输出分流为 `GenerationPartialFailureException` 保留草稿，零输出走原重试循环；等待文案已有。已有等价，不重复。
- **D647 B1/B2 整轮编辑、用户消息 + 附件 + 回执事务**：NMoi 是就地改单元、提交后删文件并用 `request_id` 幂等；本仓是会话实体 + 消息版本树，旧分支仍引用旧附件，不能照搬即时删文件。附件回收已有 [ConversationRepository.deleteFilesWithReferenceCheck](../../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationRepository.kt#L1008-L1025) 保护消息/草稿引用；不把不同持久化模型当成缺口。
- **D647 B3 定时任务单写者 + 条件回执**：本仓 [ScheduledTaskDAO.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/db/dao/ScheduledTaskDAO.kt#L36-L96) 已有 `claim` / `claimOnce` 的 `WHERE next_run_at = :seen` 乐观锁、单次任务快照校验与 `deferFollowUp` 防覆盖较新的用户重排；已有等价且约束更细。
- **D647 B4 合并恢复先核对再换库**：本仓 [PendingRestoreStore.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/PendingRestoreStore.kt#L14-L50) 已由 D596 吸收：marker 最后写、大小/头校验、`baseDigest`、异常不换库并留回滚；已有等价。
- **D647 B5 分页游标按单元**：本仓消息树与懒加载窗口不是 NMoi 的 unit `first_seq/MAX(seq)` 模型，不同构，不立项。
- **D647 S1 搜索按助手下推 SQL**：本仓 [MessageFtsManager.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/db/fts/MessageFtsManager.kt#L225-L254) 已在 `LIMIT 50` 前拼 `assistantIds` 过滤，已有等价。
- **D647 S3 世界书原子落盘 / S11 备份预检保持忙碌**：属 NMoi Android 状态机与 FFI 文件层的本地修复，本仓持久化/备份路径不同，本次未发现同构缺口，不立项。
- **D647 S4 工作区只取引用不数文件**：本仓 [WorkspaceVM.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/workspace/WorkspaceVM.kt#L57-L72) 已在 `viewModelScope` 后台补算 `diskSize`，列表不等待计数；已有异步口径，不重复。
- **D647 S7 计量指纹按内容 + 锁不跨 IO + 按代次收结果**：通用并发加固判据（旧异步结果不得盖新指纹、锁不跨 IO、失败不记指纹）；本仓顶栏用量走 `produceState`，未发现同构竞态，先记账不立项。
- **其余提交**：`9481dd0d` / `ee4e9a99` / `d9561257` / `8850d130` / `3ed848a6` 是 D648 的编译修复、断言更新与测试；`80b70507` / `154f72f9` / `e9424269` 是构建验证及 v1.1 发版记录；纯代码维护/文档，无候选。

### review-followups 只是上游后续计划

`901f3e65` 新增的 `notes/design/review-followups.md` 明列 **尚未做**：S2 自动保存草稿、S8 缓存版本失效顺序、S11 日志写入完成屏障、S6 Markdown 解析/布局虚拟化、S5 流式增量协议、S9 页面过渡、S10 终端锁，以及 S1 剩余两处/S3 词表/S4 剩余阻塞/S7 输入框双草稿。它们不是本轮已落地能力，不能当新功能照搬。对照：S2 本仓已有 `PersistedTextFieldState` 本地权威 + 离开页 flush；S8 的 `PageCache`、S11 的 `LogFile` 在本仓无同构对象；S5/S9/S10 强绑定 NMoi FFI/两棵页面树/终端锁。S6（D629 长消息块虚拟化）仍是未实施的性能观察项，维持原判，等基准对照再拍板。

> 同日跨项目汇总见 [peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md) §二十二。

## 13.11、2027-01-01 专项评估：上下文管理、安全设计与隐私（基线 `901f3e65`，只读源码）

> 方法：只读核对 NMoi `<work>\projects\nmoi` 的 Rust core、FFI、Android 实现与 `notes/`，再对照本仓当前源码和已拍板边界。**总评：上下文机制强调确定性、可逆、失败安全，安全设计强调凭据不交给不可信进程；但设计稿、库函数与生产接线必须分开算。** 本节是架构评估，不新增实施记录；「候选」均待拍板，不覆盖 `#2488` 等既有不做决定。

### 上下文管理：真实状态与边界

- **预算/触发（部分接线）**：`crates/core/src/budget.rs:87-132` 的 `Budget.usable = min(声明,实测) − reserve_output − reserve_fixed` 是正确的口径；但 `with_reserve_fixed` 只出现在定义与测试。生产 `crates/ffi/src/turn.rs:731-745` 只构造 `Budget::new(window, window, reserve)`，`reserve_fixed=0`；`net_saving/cache_cost/payback_turns` 也只在策略库与测试找到，不能当已产生收益的生产闭环。会话在造请求、落用户消息前判定（`session.rs:1553-1580`）。
- **确定性路由 R1–R9（部分接线）**：`router.rs:128-305` 默认 small/large/huge=2000/8000/32000、头尾各 1000 token，纯函数命中即停；`session.rs:850-960` 的 `apply_forms` 仅对模式二及以上、白名单工具结果且**非最新一条**降级，归档失败保留全文。默认 `ContextMode::Full`（`message.rs:95-139`）；生产只传 `Role::Tool/ToolResult/文本`，`path/tool_name/protected/prior_read` 均未填，故 **R4 重复读取去重与 protected 路径未在生产生效**，不能把该函数当已验证收益。
- **归档（已接线）**：`archive.rs:58-123` 写入时先脱敏再算内容寻址 ref/哈希，带来源与可读指针 `/archive/<hex>.txt`；回取靠文件工具读取物化文件，不是独立模型取回工具。降级块的索引摘要会增加旁路模型调用，失败留空待补。
- **压缩（L0 真实，L1–L4 是设计）**：`compress.rs:1-30,1080-1180` 的模型只写内存草稿，代码校验并提交；草稿 64 KiB、单次追加 8 KiB、64 次操作、退回 2 轮；摘要硬顶 2048 token，空稿拒绝；硬事实覆盖不过退回，失败走确定性归档指针兜底。`facts.rs:1-32` 自认只是路径/错误码/标识符等字面匹配，**不保证语义、约束与未完成项**；`notes/compression.md:3` 明示更复杂的多级失败阶梯未实现。
- **多模态上下文（已接线）**：`images.rs:14-40` 覆盖图片/视频/音频/PDF，默认上限 20/4/4/4、硬顶 100；同类满才淘汰同类最旧项；`view_media.rs:149-175` 先看模型能力声明，不支持则给转写/抽帧/换模型建议。清单仅在进程内存，重启后「本轮要发哪些媒体」丢失；预算触发仍以文本估算为主，多模态长会话可能低估。
- **超窗与退化（有界回退）**：`overflow.rs` 分确定/可能/否，只有确定才先摘最旧图、撤回本轮最大工具结果、归档并重发请求；覆盖依赖上游错误文本。`degenerate.rs:27-40` 用 n=5、连续 20 次、最少 2000 词，CJK 按字切词；`agent.rs:643-655` 实际只裁剪 reasoning 重复段，**不中止正文生成**，是止损而非完整防循环。
- **token（多把尺子）**：校准估算器用于预算/压缩切点，但路由、部分旁路仍用字符近似 `estimate_tokens`；`notes/token-estimation.md` 标 L2 已落库但未在真端点报样本。本仓已有官方 DeepSeek 词表 + 磁盘计数缓存，不照搬这套校准工程。

### 安全与隐私：真实控制、威胁模型与缺口

- **Keystore Vault（真实且设计强）**：`android/.../Vault.kt:54-127,464-509` 用 AndroidKeyStore 不可导出主密钥 + AES-GCM，按供应商/范围分文件，文件名作 AAD 防密文调换，随机临时文件、同文件串行、优先 StrongBox；旧无 AAD 格式有升级回退，确认全部升级后关闭回落。API Key、Key 池、代理密码、MCP 自定义 Header 走 Vault，SQLite 自动备份 `allowBackup=false`。边界：等同 UID 恶意代码诱导 App 解密仍非该层能阻止，完整凭据代理不是已完成能力。
- **Forge 凭据网关（真实，优秀范式）**：`forge.rs:259-330` 只放行 GitHub/Codeberg git 智能 HTTP 规定方法，读写分门；`forge_gateway.rs:1-34` 仅回环监听、随机路径前缀、丢弃容器自带 `Authorization`、转发时由 App 注入真实令牌，审计不记令牌/查询串；`honeypot.rs` 用假令牌检测容器窃取。令牌不进容器、模型上下文或数据库。
- **核心句柄**：`secrets.rs:49-121` 的 `SecretHandle` 不 Clone、Debug/Display 不输出全文、Drop 清零，用于 Forge；但 `fingerprint()` 保留前 6 个可打印字符，Drop 清零也不保证清除运行期 core dump/调用栈副本，不能宣称内存取证级防护。
- **文件/能力/命令**：`workspace.rs:1-16` 用根 fd 逐段 `openat(O_NOFOLLOW)` 防符号链接与 TOCTOU；`policy.rs:155-171` 新助手默认全关，工作区绑定 + 能力开关双层。`shellask.rs` 超时 60 秒=拒绝，`AllowRule` 只在内存活到重启；但 `shellguard.rs:176-184` 在 `ask=false` 时连 `deny` 也放行，内置硬拒绝只有 `dd of=/dev/` 与递归删除根目录两条。无会话上下文的直接调用不问；脚本、变量、编码、静态链接程序可绕过静态规则/代理垫片。**PRoot 不是边界，黑名单只是降打扰。**
- **环境变量面**：`shell.rs:930-946` 与 `mcp.rs:493-516` 的 `Command` 默认继承宿主全部环境；若部署把凭据放环境变量，本地命令/第三方 MCP 可直接继承。Vault 的自觉隔离不等于子进程最小环境。
- **脱敏（窄而准确，不是 DLP）**：`redact.rs:89-182` 12 类凭据，URL userinfo 先处理，报告只回类别/长度；`archive.rs:58-69` 写入归档前脱敏。生产调用集中在归档 capture、手动 FFI、库修复；**不是所有消息、日志、导出、压缩的自动网关**。路由只改请求副本为脱敏指针，原入库消息未全部重写；最新/小工具输出、用户正文仍可原样保存和发送。`contains_secret` 只有定义/测试，未接导出二次扫描。固定正则不覆盖任意供应商密钥、编码/PEM 转义、一般 PII 或业务机密。
- **库体检 + 原地修复（真实隐私闭环）**：`storage/src/validate.rs:475-563` 的深度体检扫描 `message_parts`、`message_versions`、`archive`、`settings`，明文凭据只报 Warning、不回显片段；`heal.rs:393-520` 手动修复时原地脱敏，并重建归档 ref/哈希/引用与物化文件。不是开库自动全盘清理，不覆盖工作区/附件等任意文件，也不等于安全擦除 SQLite 历史页/WAL/旧备份。
- **备份**：手动备份默认不加密；可选整包加密 `BackupCrypto.kt:20-94` 用 PBKDF2-HMAC-SHA256 21 万轮 + AES-256-GCM、流式、header 作 AAD，连压缩包文件名一并保护。默认包含 Vault 密文（换机解不开）、不含安全开关（防恶意备份代开权限），日志默认不打包。用户选不加密导出时聊天/工作区/归档仍是明文包。
- **网络/系统面**：`android/app/src/main/res/xml/network_security_config.xml` 全局 `cleartextTrafficPermitted=true`，并非只限局域网；用户填 `http://` 公网端点时消息与鉴权头明文过网。Manifest 声明 `MANAGE_EXTERNAL_STORAGE` 供系统 shell 看共享存储，模型命令被提示注入时影响面超工作区。MCP SSE endpoint 同源校验能防鉴权头送给第三方 endpoint，是正向控制。
- **日志/遥测/同步**：依赖与源码未发现 Sentry/Crashlytics/广告分析 SDK，本地优先；但 `NLog` 无统一脱敏，232 处调用靠自律，错误消息可能带服务端回显。其余设计稿不当作已实现；`notes/sandbox.md`、`notes/sync-design.md` 明示未开始，`notes/secrets.md` 顶部状态已落后于 Vault/Forge（以代码为准）。同步设计未给端到端加密承诺，不能把本地优先等同同步密文。

### 对本仓的候选更新（待拍板，不直接照搬）

1. **P2｜工具输出落盘/归档写入时凭据脱敏（并入既有「出站敏感文本过滤 / 落盘明文凭据治理」）**：本仓 `ToolOutputCompressor.kt` 已有 VERBATIM→DEDUPED→MECHANICAL_HEAD_TAIL→MINIMAL_ENVELOPE、关键原子、`/tool_outputs` 回提与失败不改执行结论；组件本身未见脱敏调用。先核对完整调用链，再把凭据脱敏前移到写原输出副本与送去总结之前。NMoi 的归档写入脱敏、`validate+heal` 可作落盘修复参考；**其本身没有普通出站 DLP，不能拿来充当现成出站方案**。
2. **P2 校准项｜自动压缩先扣固定开销**：先核实本仓聊天自动压缩百分比闸是否把系统提示、工具 Schema、常驻世界书当可压缩内容；若是，先扣最坏情况固定占用 + 输出预留。NMoi 是正确的设计原则但自身未接线，不能引用它证明收益，也不采用其整套公式/阈值。
3. **P3｜媒体上下文扩到视频/音频/PDF，分类限额**：本仓 `ContextImageEvictionTransformer` 现只覆盖 Image；可借同类默认 20/4/4/4、同类淘汰、模型能力准入与替代建议。需明确状态归属，避免 NMoi 纯进程内存的隐性上下文丢失。
4. **P3 可选观察｜流式退化早期止损**：只剪 reasoning 重复，不等整轮结束；可与本仓 loop detector 互补，但上游不中止正文，不应当作完整护栏或正式立大项。

### 不重复立项 / 禁抄边界

- **本仓已有等价或更强**：`ToolOutputCompressor.kt` 的分级降级/原输出回提；`CompressionLadder.kt` 的硬事实覆盖闸、取消不降档、确定性兜底；`AnchoredFileAccess.kt` 的锚定文件访问；`ShellCommandApproval` 的 DANGEROUS 强制确认 + 复杂 shell 递归拆解；图片淘汰与 `view_image`。不把 NMoi 通用输出路由、压缩覆盖、路径打开、黑名单审批重新列新候选。
- **实验性/未接线**：R4 `prior_read`、`reserve_fixed` 的既有生产收益、缓存回本公式、默认 0.45/0.55 双线、整条 `read_context` 伪装合成历史、首行 200 字锚点、全自动 L1–L4 失败阶梯。方向可参，实现与收益未经证明。
- **安全边界禁抄**：PRoot 当隔离、Shell 黑名单当安全模式、有限正则当合规 DLP、同 UID 内存秘密当不可获取、未实现 broker/sandbox/同步稿当现有保证。`#2488` API Key 保险库已被用户明确拍板不做，不借本次评估重开；Forge 网关只作未来终端/Agent 对接 Git 凭据时的架构参考。
- **共同加固机会（不是 NMoi 强项）**：本仓 `network_security_config.xml` 同样全局允许明文，并额外信任用户 CA；若专项处理，应另立最小范围、WSS/HTTPS 默认、重定向不降级与端点告警，不能称作借鉴 NMoi 已有控制。

> 跨项目摘要见 [peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md) §二十三。
