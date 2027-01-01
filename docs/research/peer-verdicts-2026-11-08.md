# 借鉴判决与判据总集

> 首发于 2026-11-08 轮（NMoi-Agent 173 提交 + BiliPai 108 提交增量评估），2026-11-08 起扩展为**跨项目历史教训与判据的常设总集**：把各评估台账中可迁移的判据、负面样本、方法论规则精简提炼汇总于此。
> 细节与证据回查源台账：[peer-apps-benchmark.md](peer-apps-benchmark.md)（总索引）、[upstream-analysis.md](../planning/upstream-analysis.md)、[references/other-projects/](../references/other-projects/) 各文档。
> 维护约定：每轮增量评估的**新增候选判决**进当轮章节（§五 为 11-08 首发轮，§六 起按日期编号）；通用判据沉淀进 §二（标日期）；教训进 §三。
> 执行约定：用户拍板跟哪条 → 实施 → 真机验证；**提交、推送、发版均须用户明确授权**（AGENTS.md 强制规则：先授权后执行，未获授权只保留草稿、不提交不推送）。

## 一、跨项目同证判据（多家独立得出，置信最高）

1. **稳定前缀纪律**——易变块（时间/记忆/动态注入）一律排尾、同回合只采样一次；首条 user 是缓存 pin 不可跨越；wire 字节恒等。反例 `{{cur_date}}` 放 system；senera 实测一次记忆写入致命中 99%→72%（agentd §9.4 / senera §7.4 / billion-context §B / sillytavern §6.7④）。
2. **压缩须追加式不重写**——级联小折叠比一次大折叠贵 ~70 倍，「每次请求都压一点」是净亏反模式；触发改增量门非占用率（billion-context §B/D/E；另证「单 checkpoint 替换式压缩」结构性反模式）。
3. **工具结果一律「落盘 + 句柄 + 受限翻页」**——截断预览＋一次续读＋回取指回原工具；大输出到达即外置（SoLab / senera / NMoi R4 重复读路由 / billion-context，四家同证；判据已沉淀进 `design-tool-output-budget.md`）。
4. **工具 schema 三档 / 元工具懒加载**——本地工具 >20 个后决定可用性交给检索；检索 lexical-first，embedding/rerank 默认关（solab §二.1 / senera §7.1）。
5. **模型自报「完成」不可当成功**——以交付物/文件验收（agentd §9.4A3 / purrcat §3.5）。
6. **错误文案即修复指令**——稳定规则码＋修复清单让模型自修而非重掷（archify §十二 / rikkahub-agent §二.6）。
7. **usage 锚点估算 + 换模型 ⇒ 基线作废**——否则压缩判定永不触发（rikkahub-agent §二.1 / billion-context B4）。
8. **后台/无头运行必须持久化账本**——awaiting_approval 一等状态 + process_lost 诚实终态（rikkahub-agent §二.4 / purrcat §3.2 / yuihub 恢复状态机）。
9. **语义检索（embedding）不做**——Yuihub 上线次日删除 + 本仓成本/隐私判断，三家共识（PB §4.1 #1）。

## 二、域判据总集（一行一条，带源出处）

### A. 上下文与缓存
- 缓存身份**内容寻址**；折叠身份用 **wire 顺序**不用内容哈希（senera §7.3 / billion-context B1）。
- 锚点解析**不得改写 pin 位置**——曾改写 index 0 酿 56% 未命中事故（billion-context §B）。
- 跨请求前缀差分诊断：对比两次请求字节前缀定位失效源（huadeng §8.1E）。
- token 估算按 (模型,层级,内容类) 三维标定；估算**覆盖面 > 精度**（NMoi budget.rs / sillytavern §6.12）。
- 上下文档位 F1–F4 一个旋钮 + 任务锚点（最后一条 user **原样**截取拼进压缩摘要尾、不新增消息防 last_user 指错）（NMoi anchor.rs / senera F1-F5）。
- 压缩触发线数据点：NMoi 真机迭代默认 0.75/0.92 → **0.45/0.55**、窗口默认 1M（budget.rs:313/721）——与本仓 80% 触发方向相反，**等净化观察期双口径数据一起判**（2026-11-08 新）。
- 世界书扫描窗口含 assistant 消息与思考文本（NMoi lorebook.rs:199）——本仓是否含思考待核（2026-11-08 新）。
- 压缩摘要**机械携带**本段工具/文件痕迹与媒体句柄：可重取句柄（URL/fileId/fileUri）机械追加进摘要块、穿过折叠/合并/蒸馏，绝不靠模型自觉；本仓摘要输入只取 Text/Notice（`Message.kt:222-231`），折叠区图片/文档进摘要器前即被丢弃（NMoi D296 / billion-context `d126087ab`，2026-11-10 候选）。
- web/App 统计行 token 口径：取**最后一次** step 的 usage，不累加；`lastUsage`/`contextTokens` 落进 UIMessage（upstream `921427f95`，2026-11-10 候选 P2）。
- 自动压缩必须加「刚压过 / 已有 checkpoint」闸门：只看占用率会在压缩后尾部仍满时立刻再压一次 → 双份前缀失效 + 两次摘要调用（本仓 `design-auto-compaction.md` 2026-10-17 评估）。
- 上下文占用必须压缩感知：压缩后 `usage.promptTokens` 仍是压缩前全量（显示虚高），须按检查点 `createdAt` 判陈旧并回退本地估算；估算对象是发送窗口 `requestWindowMessages()` 而非全量历史（本仓 `5434b070` / 2026-09-16）。
- token 统计口径必须显式声明：全分支求和是「花费账本」，按 `json_each.key = select_index` 过滤才是「对话规模」；模型/提供商名存**快照**而非 id，防删除重建裂成两行（本仓 `d92ecb0e` / 2026-09-12）。
- 注入落点成本分档：改写 system（`BEFORE/AFTER_SYSTEM_PROMPT`）⇒ 整段前缀全废；`TOP_OF_CHAT` 废大半；`BOTTOM_OF_CHAT`/`AT_DEPTH` 只废后缀——缓存优先时一律选尾部注入（本仓 2026-09-14 #1542 评估；上游 #1630 尾部注入 DeepSeek 命中 0%→75.2% 旁证）。

### B. 压缩与读回
- 压缩按节点 ID **不删原文只换视图**；压缩后读回以 CompactionCheckpoint 指纹、编辑消息自动失效（rikkahub-agent §二.3 / yuihub §四.7）。
- 世界书注入带 SourceTag 进档位白名单不降级（NMoi session.rs:536）（2026-11-08 新）。
- 折叠对账**分级**：直接 ID 多数存活 = 部分丢失，不做「有缺即全量」的二次决策；压缩产物不得保留可调用形状（relocate v2 载体）；「淘汰清单条数上限」是陷阱——>64 张图永远压不到预算下会无限重试，必须另设字节/条数双维硬顶（billion-context #5745/#5968/#5470，2026-11-10 记账）。
- 一轮中途也要能压缩：长 agent run 只有轮前压缩 + 工具循环优雅停止，循环层压不住上下文（upstream `bcc649abc`，2026-11-10 候选 P2）。
- 压缩检查点的合成消息绝不能当回写基线：`generateText` 的 `messages` 必须传全量（与 messageNodes 索引对齐），provider 上下文另走 `windowMessages`，否则每个节点被追加「后文副本」、`selectIndex` 被改指副本（本仓 `15142509` / 2026-09-13）。
- 检查点清洗判据不能用 `isSynthetic`：该字段 `@Transient`，持久化后读回恒 false；只能用合成消息的文本前导语（本仓 `15142509` / 2026-09-13）。
- 区域指纹必须含「选中消息 id」：只拼节点 id 会漏检「原地替换选中候选」；指纹是纯函数 ⇒ 失效可逆（切回原分支即恢复）（本仓 `d3d25c1f` 2026-09-13 / `8387fd9cd` 2026-11-15，DB v72）。
- 摘要提示词必须结构化并强制保留精确路径/命令/错误串/标识符——自由文本摘要会把这些丢光（本仓 `ea4d997f` / 2026-09-13）。

### C. 工具与执行
- 重复读路由：同路径未变 → 掩码占位 ~10tok，变了 → 截断+差异计数（NMoi router.rs:167，判据沉淀进 design-tool-output-budget.md）。
- 工具调用**车道并行**：Read(4)/Workspace(1)/Process(4)，未声明默认串行防写冲突，结果按调用下标回填（NMoi agent.rs:535）（2026-11-08 候选 C2）。
- edit_message（模型改历史）安全四件套：只排队轮收尾统一落库 / 锁定消息拒绝 / 只读工作区不声明 / 改写落红（NMoi session.rs:1287）（2026-11-08 新）。
- LoopGuard 按工具语义 TTL + 只读豁免；重复度判据用**逐字周期**不用低熵比值（rikkahub-agent §二.2 / upstream §注意点 15）。
- native/MCP 挂死 = 永久不可用 → **串行门 + 熔断**；失败调用须 forget（solab §二.6 / LoopGuard）。
- 上下文图片清单 + 淘汰 + View-Image 回取：清单 20/硬顶 100、临时额度活到下次思考结束、模型可把被淘汰的图拉回（NMoi images.rs）（2026-11-08 候选 C1）。
- 工具超时/轮数边界：真正的边界是上下文/取消/上游，轮数 0=无上限（NMoi e38fc29）。
- 后台入口（WorkManager 冷启动）不能读 `settingsFlow.value`：加载前是 `Settings.dummy()`，`findModelById(...) ?: return` 会静默返回且任务记 OK——执行前须 `awaitLoaded()` + `ensureConversationLoaded()`（本仓 `design-scheduled-ai-tasks.md` rev3 / 2026-10-30 真机事故）。
- 「无异常」不是成功：后台/定时任务的成功判定必须有**产出证据**（必须新增 assistant 消息），失败要可见（错误卡），不能用「job 正常结束」代替（同上）。
- 取消生成必须回收进程句柄：`workspace_run_background` 曾丢弃 taskId 留孤儿进程继续吃 CPU/联网/写文件且 UI 无法终止（本仓 2026-10-18 changelog）。
- 工具装配顺序是契约：`ChatToolFactory` 迁移时保持顺序不变——Claude `promptCaching` 断点打在最后一个工具上（本仓 `4f7feea6` / 2026-09-14）。
- 群聊工具授权用「定义指纹 + 双层许可 + 实时撤权」，连接刷新后必须重新鉴权；排队上限与持久化归属同样要测（本仓 `group-chat-g06-mcp-device-acceptance-2026-12-03.md`）。

### D. 审批与安全
- **previewToken 参数指纹审批**——防「批准 A 执行 B」（solab §二.3）。
- 仅只读免审批工具可参数复用，且复用前重校验（senera §7.3）。
- 高危工具**子集**禁永久授权（rikkahub-agent §二.5）。
- 沙箱不可用时**明确拒绝**，不悄悄本机执行（senera §7.4）。
- 危险操作三档：放开一类保护 = 每次确认、无「不再提示」；「问 AI」只预填不直发（dsh-go §2.4）。
- KILL 前 2.5s 预算快照：只采「有 windowFocus 的 activity + 滚动锚点 + 断点」；快照带 processSessionId/账号 mid 防串号、consume 一次性消费、恢复前清旧请求态（BiliPai FairMemoryReceiver.kt）（2026-11-08 新，厂商广播不可移植、结构可借）。
- 内容级脱敏 6 类正则（ghp_/sk-/AKIA/PEM/URL 凭据/JWT），URL 凭据规则排最前；导出与落库路径分开、语义边界待拍板（NMoi redact.rs）。
- 能力生产线 = 沙盒起草 + 同一校验器双跑 + 人工审批 + 版本回滚（purrcat §3.3）。
- 用户显式档位被源级/模型级配置静默覆盖 → 必须显式提示冲突（bigeye：思考档位被 extra_body 覆盖；本仓 `Request.kt:115-135` `mergeCustomBody` 同构，2026-11-10 候选）。
- 「接口没报错」≠ 字段生效：探活不得替用户定档；默认档 = 删记录而非只不传字段（bigeye，2026-11-10）。
- 风控/违禁类 403 必须先于「key 轮换」判定排除（网关常包成 IOException）：否则白旋转 key 额度，用 `CONTENT_BLOCKED_MARKERS` 前置（本仓 `1853b349` / 2026-09-14）。
- 审批分档按 action：`create` 追加式可放行、`edit/delete` 不可逆须审批；未知/缺失 action 按更严档兜底（本仓 `c06c69cd` / 2026-09-14）。
- 审批预览必须从**实际写入路径**读原文，不能读另一份内存副本或另一条解析链（本仓 `21b651f1e3`）。
- 可写挂载判定用最长前缀匹配 + 挂载失效显式报错，防 `..`/前缀绕过；能力不可用时明确拒绝（本仓 `5c37aa595` 2026-11-17；`101ea9cad1` 补 shell 拒绝保持与参数保守分类）。

### E. 存储与备份
- **迁移前留 `.v<旧版本>.bak` 副本 + 迁移函数可重执行**（NMoi 65e13bf/D260 duplicate column 真机教训）（2026-11-08 候选 C4）。
- 备份发布前自校验：**2026-11-08 已实现**，完整 ZIP 与增量备份在快照上跑 `integrity_check` + `foreign_key_check`，通过才继续；详见 [实施记录](../design/verification/attachments-backup-memory-order-2026-11-08.md)。
- 备份 manifest + 双 SHA-256 + **staged 换库启动回滚**（推迟 startKoin 化解检测难题）（yuihub §四.8）。
- WAL 取证：主库缺失而 -wal/-shm 在 = 同步撕裂拒开；0 字节主库 + WAL 在 = 拒开（SQLite 会静默丢 WAL）——**启动路径**要查，不只恢复路径（NMoi L0）。
- U+FFFD 拒写二进制；裸 EOF 标 finishIncomplete 不当正常结束（yuihub §四.8/§四.5）。
- Room `fallbackToDestructiveMigrationOnDowngrade(true)`；sealed @Serializable 子类须有直接代码引用防 R8 删（huadeng §八.1）。
- 安装/更新事务化：SHA-256 校验 + staging 原子切换留旧环境；签名是更新最后防线（dsh-go §2.3）。
- 附件落**会话私有目录**、删会话清目录；库只存路径 BLOB 懒迁移（NMoi D216）。
- 生成产物入库必须 CI 重建 + `git diff --exit-code` 比对并 pin LF；更优解是产物不入库、构建期生成（purrcat，2026-11-10）。
- 应用内安装/更新回执：dispatch 完成 / Activity resume / CLI 确认**都不算安装成功**，必须核对实际安装包+签名集+version+摘要；未知结果不自动重试、不重建命令/路径重放（dsh-go §7.2，2026-11-10 记账）。
- 恢复整库文件必须：先复制到目标目录 → `appDatabase.close()`（WAL checkpoint）→ 删陈旧 `-wal/-shm` → 同目录 rename；否则残留 WAL 会回放盖掉刚恢复的数据（「恢复成功但聊天记录没变」），且恢复后必须重启（本仓 `f320628a` / 2026-09-14）。
- `Settings` 新字段必须补 PreferencesStore 三件套（key/读/写）——漏了 UI 能选、重启即丢；`Assistant` 对象字段则随 `@Serializable` 自动持久化，两类不可混（本仓 `settings-persistence-trio` / 2026-09-09）。
- 启动早期 `updateLocked` 的 `if (settings.init) return` 会静默吞写；消费 `safe_mode_reset` 这类一次性标志前必须先等加载完成（本仓外置语言包验收 2026-12-02）。
- 增量保存签名必须含内容（id + select_index + messages）：只比 id 会漏掉「编辑」（id 不变、候选与 selectIndex 变）⇒ 编辑丢失；节点列表为空时不得触碰节点表（本仓 `8e629daa` / 2026-09-13）。
- 导出/落盘一律原子写（临时文件 + fsync + rename），禁止「先删旧再写新」——同名文件写入失败会毁掉前一份（本仓 `6160af12` / 2026-09-16）。
- 导出「成功」≠ 面板弹出：`ACTION_SEND` 无结果回调，必须走 SAF `CreateDocument` 的真实结果；取消 = 中止后续破坏性操作；「清场」与「续作」共用一个状态时顺序即语义（本仓 `6160af12` / 2026-09-16）。
- 打包/恢复的目录→前缀映射两侧必须同源派生，并在能直测产物的层级写测试；根路径校验正则的字符类若含 `.` 会放行 `.`/`..`（目录逃逸，`c6c5d32f` / 2026-09-13）。
- 删除附件前做引用计数（fork/多会话共享文件不误删）；导出 TTL 清理后必须对账 `managed_files`，否则留悬空记录（本仓 `0e755fecc9` 2026-11-15 / `a98e8ad5a`）。
- 手写迁移必须用「旧数据 + 新校验」验：历史列类型/空值问题只有在旧库迁移后才暴露（本仓 `b66d168fc3` 旧知识库向量列迁移类型校验）。
- 解码失败的节点要保留拓扑再隐藏：不可读节点需在聊天路径/导出/ID remap/DB 重载/LAN 同步全程保留占位，不能直接丢（本仓 `2db1dfec58` / 2026-12）。

### F. UI / 玻璃 / 动效 / 输入
- 液态玻璃门控层三件（SDK 分级 / 前后台 gate / hazeSourceCompat）+ 可读性一等设置——**✅ 已落地 2026-10-31**；ReduceMotion + VisualWorkPolicy——**✅ 已落地 `3254e33b0`**（bilipai.md）。
- **TextFieldState 单向同步纪律**：编辑态唯一权威是 TextFieldState / VM 字段只做投影 / 程序化写入先比较再 `setTextAndPlaceCursorAtEnd` / 绝不向活跃 IME 会话回写（BiliPai SearchScreen.kt:699）（2026-11-08 候选 C6，与 AGENTS.md TextField Host Rules 互补：宿主拓扑 vs 状态流向）。
- **动效令牌收口**：object + @Composable accessor + 命名时长/弹簧族（BiliPai AppMotionTokens.kt:85-189；本仓全仓零中央令牌）（2026-11-08 候选 C5）。
- 玻璃预设 = progress 三锚点曲线 + 一键预设**原子提交**（材质+高级参数同提交）防半套配方（BiliPai LiquidGlassTuning.kt）（2026-11-08 新）。
- **渐进模糊首帧闪烁**：恒定半径模糊只靠 layerAlpha 淡入时来源页不先 drawContent → 开场透出窗口底色；修复 = 锐利原层按 (1-blurAlpha) 垫底参与混合（BiliPai ab16ad9c4）——对任何 haze 转场最有价值（2026-11-08 新）。
- 转场位图坑族：HARDWARE 位图进软件 Canvas 直接 IAE → 建同配置 HARDWARE 目标+硬件画布；可变位图反向 PixelCopy 落软件（重载 API29+、SAM 推断失败 → `source.copy(ARGB_8888,false)`）；透明位图先 drawColor 底色；失败一律显式降级不硬崩（BiliPai SystemVideoCardTransition.kt）（2026-11-08 新）。
- MaterialBackdropBlur 磨砂参数：`downscaleFactor=1`、sigma=radius×0.45、padding=3σ，防大半径降采样滚动闪烁（BiliPai）（2026-11-08 新）。
- 跨应用划词翻译零权限正解 = `ACTION_PROCESS_TEXT` 对话框 Activity——**✅ 已落地**（miffan.md）。
- 装饰/可视工作的门控必须含**视口可见性**（离屏页前后台 gate 管不到），且绝不覆盖数据更新与副作用（BiliPai `DecorativeAnimationGate` ↔ 本仓 `VisualWorkPolicy.kt:13-14`，2026-11-10）。
- **材质配方与采样源不得同批改**：同批改则回归无法二分归因（BiliPai 当日互为逆提交整体回滚，2026-11-10）。
- 模态预测返回：手势只作预览（≤25%），完成回调可被业务校验拒绝 → 必须复位 `isCompleting` 与可交互外观（BiliPai `e763dcedb`，2026-11-10 候选 P3）。
- 第三方库内崩溃只能在构建期兜底（ASM 补丁 fail-closed：目标签名/方法缺失即构建失败，不许静默失效）（BiliPai `371166ba2`，2026-11-10 记账）。
- 设置类文本域写穿回灌的修法：`rememberTextFieldState` 只初始化一次 + 250 ms 去抖**单向写出** + `onDispose` 补写 + 提交走 `AppScope` 字段级 transform；判据：**写盘频率无害，回灌才是病灶**（本仓 `1808d418f` 2026-11-12 → `eded3a3f0b`/`72497eeec1` 2026-11-13）。
- 长表单/多字段禁止内联在 Lazy item；AlertDialog 放多字段必须 `verticalScroll + imePadding`，且 `imePadding` 要在 `verticalScroll` 之前（视口侧）（本仓 `cb449b30c9`/`9868c59627`；审计 `audit_ime_trap.py`）。
- 静态 IME 审计要能阻断：A/A' 命中即失败，豁免清单带 count、超量仍阻断，新增违规禁止加豁免（本仓 `scripts/ime_trap_exceptions.json`）。
- Lazy item `key` 必须是持久化稳定 id，禁用 `content.hashCode()`（内容一变即重建 → 焦点丢失 + 动画抖动）。
- M3 `ListItem` 的 `supportingContent` 只渲染第一个直接子节点：多块内容必须 `Column {}` 包一层，条件行不能与主控件平级（本仓 `d3212c913`）。
- 代码生成/截取必须按括号深度计数：配对括号截取错位会注册空表 → 启动即崩 `Unknown screen`（本仓 `design-longfile-split-refactoring.md`）。
- Activity 侧 `by inject` 不要解析 Compose 层才初始化的类型（`AppScope` 早期解析抛 `NoDefinitionFound` → 进安全模式）（本仓 `design-plugin-dev-revision-channel.md`）。
- 第三方渲染器必须真机实测特性支持面：AndroidSVG 不支持 `<marker>`/`dominant-baseline`/`context-stroke`，按 SVG 规范写会「图形能出、箭头文本全挂」（本仓 TikZ 2026-08-14 多次返工，见 `tikz-rendering-tectonic-postmortem.md`）。

### G. 模型与生成
- 显式 `tool_choice:"auto"`（tools 非空必发）+ 零字流退回非流式重发一次（已有正文不重发）——**✅ 第一件已落地 `064a8b772`**（NMoi e3cbed8 / ddd2860，bigeye llm.py:983 同证）。
- usage 归一：Anthropic input_tokens 不含 cache 需加 cache_read+cache_creation；Gemini usageMetadata 用 max 合并；message_start 的 cache 计数不可信（NMoi 判据表）。
- 小模型结构化决策判不出 → **{Ok/Uncertain/Failed} 三态 + Uncertain 静默回退**要显式声明（huadeng §八.2）。
- 真实 0 与未知占位区分（BiliPai FormatUtils）。
- 记忆注入 = 打分校准 + **token 预算**（字符预算不可照搬：1800 字符砍 54→7 条）——**✅ 已落地 `91d88551`**（yuihub §4.2）。
- **错误字符串清单不可作重试判据**：网关换措辞即退化成 0 次重试；用状态码/异常类型分流，只对实测文案补清单，致命额度/鉴权先行拦截（bigeye 同坑三轮，2026-11-10）。
- 截断/预算恢复必须**改参数**（放大 max_tokens 或换缓存 key）并留结构化停因（`termination_kind`/`stop_reason`）；严格思考源续写须回传 reasoning_content（bigeye，2026-11-10）。
- Claude 流式签名是 **delta 累加**不是覆盖；非流式相邻 thinking 同签名才合并，否则保 metadata（upstream `e1667163c`，2026-11-10 候选 P2）。
- 内置搜索与外挂搜索必须去重：`enableWebSearch && BuiltInTools.Search !in model.tools`，否则原生搜索与客户端搜索同时下发（浪费 schema 预算 + 可能冲突）（本仓 `fb5254b9` / 2026-09-14）。
- 端点判定禁止 URL 子串 `contains`：`baseUrl.contains("x.ai")` 命中 `max.ai` 等中转域名 ⇒ 静默丢分辨率参数；必须按 host 边界解析（本仓 2026-10 changelog）。
- 记忆注入查询必须显式 `ORDER BY`：无排序 = SQLite rowid = 取最旧 60 条，最新记忆反而进不去（本仓 `0c3a6bbc` / 2026-09-14）。
- 落库前拦截空回复：空候选会让整条消息消失并丢失分支切换箭头，必须在写入前拒绝并保留占位（本仓 `75e669636` / 2026-11-15）。
- 供应商签名块容错：允许独立 `thoughtSignature` 等空 part，且**签名推理块禁止编辑回传**；验签失败显式降级（本仓 `d6f8140d11`）。
- 生图/媒体兜底：模型未显式选择时按助手/全局默认解析，禁止空 id 直发；`size`/`quality` 按端点能力过滤而非静默丢弃，MIME 判定需 `0xFF` 掩码（本仓 `5c0316b39f`/`9925b2e642` / 2026-11）。
- 大图解码两段式（先读 bounds 再采样），OOM 时暂停队列并给可读错误，而不是整批失败（本仓 `a49bea58c3` / 2026-11）。

### H. 评估与流程方法论
- 已吸收判定用**代码等价核对**，禁用 merge-base 判祖先（手工直套恒误报）；「判已被上游推翻」才是 merge-base 合法用法（upstream §注意点 1/12）。
- 吸收前必查上游是否自己 revert 过该 fix（`d3a53e0a` 事故）；批次「已吸收核心件」≠逐提交已核，重改文件上的 fix 须逐条 grep（`aac6e963` 漏吸收）。
- fetch 区间 ≠ 欠账量：欠账看文档同步点不看 ref；评估表预判 ≠ 动手前实核（11-07 批四条候选实核改判等价）。
- 补丁不可照搬时先找本仓同源写法——**吸收的是教训不是类**；护栏/熔断必须 fail-open；带签名模型产出块不得改写回传。
- 三档证据不混用：源码 / 远端 / 抽样，二手须显式标注；**评估缺点比优点有用**；自述 ≠ 事实先核验再记账，凡要移植的先 grep 消费方；同名不同物拆开算（PB §4.2）。
- 「不做」清单本身就是资产（PB §4.3 含 10 条已明确不做方向）。
- 大改挂「观察期触发点」：语义接受 / 实测症状出现才升级，不预先动手。
- **静态红线脚本必须接进 CI 才算门禁**（AGENTS.md 写了跑法但没人跑 = 不存在）；测试按目录自动 marker、挂起用例带任务号且总数设上限；功能下线同一次改动删净（代码+用例+fixture+spec+文档）（purrcat `6a95539`，2026-11-10 候选 P1）。
- 「文档标已落地」≠ 承诺项全做到：收尾要逐条比对设计稿的明细承诺，不能只看提交存在与状态行（本仓 2026-09-16 changelog）。
- 逻辑单测全绿 ≠ 功能可用：新 UI 必须真机点开「只在特定数据形态下才渲染」的分支（`prompt_debug_diverged_at` 少传一个实参真机崩，2026-10-04）。
- JVM 测试全绿也不能替代真实样本：PPTX 纯图片/空页这类结论取决于「真机抽出来是什么」（本仓 2026-10 changelog）。
- 注释声明的行为必须用测试钉住：`filter + when` 组合最易产生三处同款死代码（本仓 `b5b57c41` / 2026-10-05）。
- 排障先怀疑插桩本身：诊断日志 `json.encodeToString(body)` 曾是真凶，R8 keep 与 `-dontobfuscate` 两次误诊均已回退（本仓 2026-10 changelog）。
- 度量结论必须带产生条件：先问「这批数据在什么状态下产生」，结论写成「样本内成立」并标条件（本仓 2026-10-17）。
- 用户给的复现假设要验证不能照着改：先取原始数据逐字节 `repr` 再定因，用合成字符串复现会自坑（本仓 2026-10-05）。
- 恢复路径上的 `require()` 不变量会被历史坏状态反复触发——清洗 saved state 比加断言更对（本仓 2026-10-04 nav3 补投返回）。
- 守卫脚本必须先剥注释再断言，否则被自身注释里的关键字误红（本仓 2026-10-15）。
- 发布链的坑都是「顺序/身份」：draft 一律 `--target <40 位 SHA>`（分支名 target 会解析成 `untagged-…`）；改 notes 会重置 `tag_name`，固定「资产 → notes → PATCH tag_name+target」；`gh` 不带 `--repo` 会猜成上游（本仓 2026-09-17 / 10-04 / 10-21）。
- 构建产物必须先清 outputs 再打，否则同一 versionCode 出现两份内容（本仓 2026-10-06）。
- 脚本化改代码的边界：用 python 拼多行 Kotlin 字符串会展开 `\n`（三次命中），多行/注解敏感文件一律用编辑工具（本仓 2026-10 changelog）。
- 上游构建环境修复不是「改配置即可」：换 JVM 会翻出被钉死环境掩盖的测试不稳（本仓 2026-10-13）。

- 绝不把非 `AndroidClipboard` 实例塞进 `LocalClipboard`（如为拦截 ActionMode 自写 `Clipboard` 包装类）：系统浮动选择工具栏强转 `AndroidClipboard`，用户一选中文字就抛 `Extracting native reference...`（上游 `090f23017` 写法 + issue `#2518` 实证，本仓 12-30 不跟 `090f23017` 因此免疫）（2026-12-31 新）。
- sealed class 的 `companion object` 枚举自身子类单例列表必须 `by lazy`：若外部先加载子类（如默认值引用 `TimeInfo`），JVM 先初始化父类 `<clinit>` 去读尚未赋值的子类 `INSTANCE`，列表里会静默混入 `null`（L3Hub `328a27822`，独立 ClassLoader 测试复现）（2026-12-31 新）。
- Room 新增可空/默认值列在 Entity 里一律声明在**末尾**：`ALTER TABLE ADD COLUMN` 把新列追加到表尾，Entity 插中间会导致新建库与迁移库列序不一致，按位置合并/备份校验错位（L3Hub `1ca52633f`；Room `@Query` 映射 data class 按列名不受影响，手工位置型 `INSERT`/`SELECT *` 按下标读才中招）（2026-12-31 新）。
- 大小写不敏感高亮/片段匹配用 `text.indexOf(term, startIndex = from, ignoreCase = true)`，**不要**先 `text.lowercase()` 再 `indexOf`：Unicode 扩展映射（如 `İ`.lowercase() 变 2 码元）会改变长度，使副本下标截错原文或越界；空 `term` 需提前跳过防死循环（L3Hub `6ede7c324`）（2026-12-31 新）。
- 内置 provider 默认 `baseUrl` 换域名时保留旧默认 URL 的识别别名：上游换域名后明言「已保存 baseUrl 不随升级更新」，老用户请求与按 URL 反查 provider 仍走旧地址；RP-Hub 同日换 `sta1n.ai` 时额外加了旧 URL → 原 provider id 别名映射（上游 `7e8ec7057` vs RP-Hub `1a51cdb`）（2026-12-31 新）。
- 插件/桥接异步 handler 与 render 的 `await` 必须设超时上界，迟到挂载按版本丢弃：无界 await 会把宿主渲染永久挂起，迟到回调会污染已切换会话（Cuplivo `caedb1606`/`dd539e518`/`7e537c4fa`，本仓 plugin-api 异步扩展可对照）（2026-12-31 新）。

## 三、历史教训与负面样本（每家一条承重的）

> 外部项目各一条见下表；本仓自证教训见 §三.1（2026-12-05 从 changelog / 设计稿 / 验证记录 / 提交信息提炼）。

| 项目 | 教训 |
|---|---|
| agentd | 评测数字出自合成噪声模型，勿当真 |
| archify | Node CLI 装成 Android 技能跑不通——**抄契约不抄运行时** |
| bigeye | 「不建议生产」的免费负面样本：服务模型当下关注 ≠ 上下文体积 |
| solab | native 挂死 = MCP 永久不可用（见 §D 串行门） |
| dsh-go | PRoot 放大 2.8 万次路径 syscall；39% 市场插件一处插槽接不到 → **市场不宜先做**；CI 绿 ≠ 手机 OK |
| huadeng | 主动消息连修四层 P0 → 形态级风险高；判借鉴关系先查上游 → 逐字 diff → 才看历史 |
| miffan | `Settings.init` 语义反转照抄守卫 → 拿 dummy providers 发车；Compose 输入框不聚合 PROCESS_TEXT，勿用自家 App 判入口缺失 |
| billion-context | 「5×」是反事实——证据须标 [V]/[A] 并钉 sha |
| billion-context（2） | v6 物化渲染面 11-04 落地 → 11-05 两次方向反转 → 11-07 整条 revert（HEAD 已无 `fastpath-v6*.ts`）：**物化渲染/身份面不借**，只留「只缓存 post-rewrite core，映射每轮现算」 |
| BiliPai（2） | 材质配方与采样源**同批改** → 当日互为逆提交整体回滚：同批改无法二分归因（判据见 §F） |
| yuihub | 复用 Conversation 表做子代理 = 静默泄漏 |
| sillytavern | 默认空 map + ignoreUnknownKeys = 任意 JSON 静默导入「0 条目」；remember 缓存闭包捕获 dummy → 传回调读取器（曾 14 条覆盖成 1 条） |
| purrcat | 文档先于实现（trigger 无消费方）→ 评估必须源码核验；「Docker 隔离」实为 SYS_ADMIN+seccomp=unconfined 非安全边界；iframe 无 sandbox 同源可取 parent.document |
| NMoi | 「写了没接线」前科模式（已收敛，残留 2 处）；容器 netshim 代理被证伪（bionic/glibc 不兼容）；per-conversation workspace 当天回退——老数据默认留共享、迁移须增量可回退 |
| BiliPai | 硬件位图坑族（判据见 §F，已转正）；敢全 App 铺玻璃是因为**先有门控层和测试才铺的，顺序不能反** |
| upstream | cherry-pick 硬阻塞族：宿主不同构不可移植（db4982283 TTS/eb530b0ff 公式走上游新 MarkdownParser；c9a159a5c DB 迁移撞号+回归存量）；本仓常已有更强修复（9cb72482f 双防线 vs 4af510624）——判定前先搜本仓历史 |

### 三.1 本仓自证教训（2026-08 ~ 2026-12，从 changelog / 设计稿 / 验证记录 / 提交提炼）

> 只收**同一坑踩过两次以上、或真机事故级**的条目；判据原文见 §二 对应分组。

| 主题 | 承重教训 |
|---|---|
| 输入与 Compose | 同一个坑连踩五次才收敛：宿主拓扑（稳定 key / 常驻宿主 / insets 顺序）全治完，真凶仍是「异步持久态回灌活跃编辑框」——**写盘频率无害，回灌才是病灶**（`1808d418f`，AGENTS.md 规则 4） |
| 输入与 Compose | `ListItem.supportingContent` 只渲染第一个直接子节点：条件行与主控件平级会被静默丢弃，多块内容必须 `Column {}`（`d3212c913`） |
| 输入与 Compose | 代码生成/截取必须按括号深度计数：错位会注册空表 → 启动即崩 `Unknown screen`（`design-longfile-split-refactoring.md`） |
| 数据与迁移 | 守护不变量不如清洗坏状态：恢复路径上的 `require(isNotEmpty())` 必被历史坏数据打中（nav3 补投返回，2026-10-04） |
| 数据与迁移 | 增量保存签名必须含内容（id + select_index + messages）：只比 id 会静默吞掉「编辑」（`8e629daa`） |
| 数据与迁移 | 恢复整库文件前必须关 Room 并删 `-wal/-shm`：残留 WAL 回放会把刚恢复的数据盖回旧库（`f320628a`） |
| 存储与设置 | Settings 三件套（key/读/写）漏一件 = UI 能选、重启即丢；dummy 期写入被 `if (settings.init) return` 静默吞掉（`settings-persistence-trio`；2026-12-02 语言包验收） |
| 备份与文件 | 「先删旧再写新」+ 无结果回调的分享 = 一次失败即消失、假成功；正解 = 原子写 + SAF 真实结果 + 「先续作后清场」顺序（`6160af12`） |
| 备份与文件 | 附件删除必须引用计数；导出 TTL 清理后必须对账 `managed_files`（`0e755fecc9` / `a98e8ad5a`） |
| 备份与文件 | 目录→前缀映射两侧不同源派生、单测只测业务不测产物 ⇒ `images/` 落进 `skills/`（2026-10-04） |
| 工具与运行时 | 后台冷启动读 `settingsFlow.value` 拿到 dummy → `findModelById ?: return` 静默返回且任务显示 OK；**成功必须有产出证据**（`design-scheduled-ai-tasks.md` rev3 / 2026-10-30） |
| 工具与运行时 | 取消生成不回收 taskId = 孤儿进程继续跑且用户无法终止（2026-10-18） |
| 工具与运行时 | 工具装配顺序是缓存契约（最后一个工具是 Claude 断点），重构必须保序（`4f7feea6`） |
| 审批与安全 | 审批预览要读**实际写入路径**的原文；风控 403 必须先于 key 轮换排除（`21b651f1e3` / `1853b349`） |
| 压缩与缓存 | 替换式压缩在压缩瞬间废掉整段前缀；没有「刚压过」闸门会连压两次——省 token 与保缓存是必须显式取舍的一对（`design-auto-compaction.md` 2026-10-17） |
| 压缩与缓存 | token/usage 口径必须声明且压缩感知：全分支求和是花费账本，压缩后旧 usage 是虚高（`d92ecb0e` / `5434b070`） |
| 生成与协议 | 端点判定禁止 URL 子串 `contains`；注入查询必须显式 `ORDER BY`；空回复必须落库前拦截（`x.ai` 事故 / `0c3a6bbc` / `75e669636`） |
| 测试与验收 | 逻辑单测全绿 ≠ 可用：新 UI 要在真机点开「特定数据形态才渲染」的分支；JVM 绿也不能替代真实样本（2026-10-04 / 10-13） |
| 测试与验收 | 注释声明的行为必须有测试钉住——三处同款死代码正是 `filter + when`（`b5b57c41`） |
| 流程与发布 | 发布链的坑都是「顺序/身份」：draft target 用完整 SHA、改 notes 重置 `tag_name`、同 versionCode 两份内容、`gh` 猜上游 repo（2026-09-17 ~ 10-21） |
| 流程与文档 | 「文档标已落地」≠ 承诺项全做到，收尾要逐条比对设计稿明细；排障先证伪观测手段（诊断日志自身曾是真凶）（2026-09-16 / 2026-10） |

## 四、当前挂账快照（2026-12-20 更新）

- upstream 同步点 `64452581d`（**3.2.0**，11-10/11-11/11-14 三轮评毕）；**#2271 Mistral 422 挂账正式关闭**（本仓独立修复与上游 d3ef8174b 语义一致）；上游侧未推送差 ≈1419+；**推送/发版等授权**。
- upstream 挂账：任务完成主动通知模型（Notice/收件箱协议，唯一实质缺口）· ~~#2271 Mistral 422~~（**2026-11-14 关闭**：本仓独立修复与上游 d3ef8174b 语义一致，见 §七）· #2304 SSH workspace 待复现 · `ae599e8d7` 磁盘编码缓存增强。
- peer 候选池见 §五；C1–C6 已在后续本地提交落地，C7 与备份自校验本轮（2026-11-08）已实现；内容级脱敏仍待语义边界拍板。
- BiliPai 门控层零改动；nmoi/BiliPai 本轮全部细节见 [nmoi-agent.md §13.4](../references/other-projects/nmoi-agent.md) / [bilipai.md](../references/other-projects/bilipai.md)。
- **2026-11-10 同步**：upstream 同步点 `8a837b27e`（issue 扫描到 #2310）；peer 侧 NMoi 到 `92585e8`、BiliPai 到 `05c4e2ac5`、PurrCat 到 `7cd7134`、Miffan 远端 `11b8fb55b`、billion-context `4dea18ea`、dsh-Go `8f31b2e`；仍然只评不施。**新增两个本仓实证项**：CI 零测试门禁（purrcat F1）、3 个 .so 未 16 KB 页对齐（dsh-Go 引出的静态核验）。候选池见 §六。
- **2026-11-14 晚全量克隆同步**：15 个来源全部复检（上游 0 新）；候选池刷新见 §八.1（5 条，P3 为主）；**「921427f95 lastUsage 旧账」销账**（本仓 `GenerationHandler` 双口径已覆盖）。
- **2026-11-17 全量克隆同步**：上游 14 提交（3.3.0，候选 5，见 upstream-analysis 11-17 节）；peer 侧 NMoi 24 / BiliPai ~50 / PurrCat ~36 / dsh-Go ~80（v1.1.0）/ 华灯 ~15 / SillyTavern ~30 / billion-context ~50（抽样）/ archify 7（GEO 营销线）；Miffan + bigeye/Yuihub/senera/SoLab/rikkahub-agent/agentd **零新增**。判决汇总见 §九。fetch 方式变更：https 代理全挂，本轮全部走 SSH。
- **2026-11-28 全量克隆同步**：上游 5 提交（候选 6：P2 悬浮球阴影缓存 OOM + P3×5）；16 来源复检，已有等价 ~10、销账 7；判决见 §十一。
- **2026-12-05 新增来源 #19 L3Hub + 上游同步**：L3Hub 764 提交全量面（候选 14 / 等价 10 类 / 不跟 9 类），其中大部分候选**当日落地**（见 §12.1 回写）；上游同步到 `496c6311d3`（3.3.4，19 提交，候选 4 只评不施）。挂账只剩：任务完成主动通知模型（Notice/收件箱协议）、#2304 SSH workspace 复现、`ae599e8d7` 磁盘编码缓存增强、11-28 P2 悬浮球阴影缓存 OOM，以及 L3Hub 未拍板小件。
- **2026-12-06 新增来源 #20 Eta（常设跟踪）**：Android 系统级 AI 助手 / 手机 Agent（GPL-3.0，HEAD `33be0314b`，579 提交 / 1010 个 `.kt`）。首轮文档全量 + `agent/` 源码抽样：候选 5（P2×3：中断工具批次补桩、签名工具回合禁止压缩、敏感工具身份级瞬态化；P2/P3×1：AlarmManager 单闹钟；P3×1：关闭思考后剥离 custom body 覆盖键）、设计参照 8 组（执行租约/停止队列、出站 tool_call ID 修复、MCP 目录冻结、压缩快照三量对账、摘要复用主调查前缀、GUI 控制权、终端三入口、Skills 恢复日志）、已有等价 20 类、不跟 8 类。**只评不施**，明细见 §十三与 [eta.md](../references/other-projects/eta.md)。
- **2026-12-06 全量克隆同步（20 来源复检）**：零新增 7 源（rikkahub-agent `a88f5854b`、SoLab `72d28b1`、Yuihub `08825f5a`、senera `614b1117`、agentd `eb554bf`、L3Hub `594e33367`、Eta `33be0314b`）；上游按**评估点口径** +9（`496c6311d3..8dd1d5824`，已在 12-06 同步轮逐条评估，见 [upstream-analysis](../planning/upstream-analysis.md)；此前记的「+204」是 fork 累计差异、非待评估量）。有增量 10 源（NMoi 60 / BiliPai 411 / Miffan 2 / dsh-Go 3907 / OpenHands 212 + SDK 163 / billion-context 160 / archify 7 / Cuplivo 116 / Kelivo 243 / bigeye 1 旧账）。总判决 **吸收 0 / 新候选 P3×5 / 判据 4 / 已有等价 ~10**，明细见 §十四。SillyTavern remote 失效（`Repository not found`）、华灯本地分支停在旧历史（远端停在 11-26，上轮已覆盖），两源标未复检/需重建。
- **2026-12-12 全量克隆同步（23 克隆复检）+ 上游同步**：上游到 `077924ae2c`（3.4.0，9 提交，issues 扫到 #2450）；peer 13 源有新增约 506 条、10 源零新增；SillyTavern 按 URL 直取成功、Cuplivo 锚点因历史重写失效后已重建。总判决 **评估时吸收 0 / 新候选 7（均 P3：上游 4 + peer 3）/ 需拍板 2 / 判据 16 / 已有等价 14**，明细见 §十五与 upstream-analysis 12-12 节。**当日拍板**：候选 1–6 已落地（`db397df2e4` / `fbfc325ad0` / `de138305a7` / `8d1ff646a7` / `14ef95ce4b` / `46a4f79ae3` / `72bcc2ee1b` 共 7 笔，已推送并随 `1.0.28-beta.29` 发布；待真机的四项见 upstream-analysis 12-12「落地回写」），候选 7（任务清单回执瘦身）暂缓，需拍板 2（ChatGPT 订阅登录迁移、IM 模式首页）搁置。**挂账清单以本条为准**：12-05 那条里的「任务完成主动通知模型」已由 `WorkspaceNoticeInbox` 覆盖，悬浮球阴影缓存 OOM 在 11-28 就已落地（`4f7e810a28`）；仍开的是 12-09 的思考链信息架构与依赖批、Thinking Machines 图标（用户要求跳过）、Eta #22–#24、L3Hub #10 SSH 凭据清理，加本轮暂缓的候选 7 与搁置的需拍板 2。
- **2026-12-20 全量克隆同步（23 克隆复检）+ 上游同步**：上游 `077924ae2c..5ba2690245`（10 提交，仍 3.4.0，未扫 issue）：候选 5（均 P3：强制 HTTP/1.1 开关、/tmp 粘滞位、proot 5.1.107.105、导出图片思考链字体缩放、Codex 0.177.4）/ 需拍板 1（自研悬浮窗替换 FloatingX，需 `:ui` 模块与 5 处调用面；**已于同日以 `61d87656e3` 落地销账**）/ 不跟 1（砂糖酒馆推荐提供商）；peer 13 源有新增合计约 1816 条（L3Hub 235、华灯 14、Eta 54、Cuplivo 23、Kelivo 45、NMoi 94、SillyTavern 131、SDK 85、OpenHands 119、billion-context 333、BiliPai 155、archify 441、dsh-Go 82、Miffan 5）+ 9 源零新增；候选 3（SavedState 闸门 P3、`usage.reasoning_tokens` P3、瞬态错误文案 P3）/ 需拍板 1（出站敏感过滤与明文凭据原地脱敏）；已有等价 9 类、判据 7 条；Cuplivo 锚点再次因历史重写失效（新链 `bbf714e47..64eb59606f`）。明细见 §十六与 upstream-analysis 12-20 节。本轮**只评不施**，评估时候选均未实施；随后同日落地自研悬浮窗替换（`61d87656e3`），其余候选仍未实施；旧挂账（12-09 思考链信息架构与依赖批、Eta #22–#24、L3Hub SSH 凭据清理、12-12 暂缓的候选 7 与搁置的需拍板 2）均未动。
- **2026-12-20 晚间 issue 补扫（#2451–#2478）+ 上游追加 2 提交**：上游同步点 `5ba2690245..7a8a55164`（`12d343db0` safe-mode 报错提示；`7a8a55164` 工作区文件页新建文件夹 + 多选导入，Fixes #2471）。issue 新增候选 6（**P2**：`#2464` Gemini 内置搜索 + MCP 并行调用回传 parts 重排/拆 model 消息，本仓 `GoogleProvider.addModelMessage` + `groupPartsByToolBoundary` + `parseMessageParts` 同构；**P3×5**：`7a8a55164` 工作区新建文件夹+多选导入、`#2460` 百炼 Fun-ASR 经典协议、`12d343db0` safe-mode 报错提示、`#2478` S3 前缀/设备标签、`#2463` 助手记忆导出/导入）+ 需拍板 1（`#2469` `.dat` 等未知扩展上传白名单）+ 已有等价 7（`#2452`/`#2456`/`#2468` 已落地提交、`#2470`/`#2474`/`#2477`/`#1805`）；其余不适用/不跟/观察。均未实施，明细见 [upstream-analysis「2026-12-20 issue 扫描」](../planning/upstream-analysis.md)。
- **2026-12-21 早间**：上游增 3 提交（`7a8a55164..00154fa00`，全文档：README 赞助商文案 + `docs/rust-server-migration/` 四篇 Rust 引擎迁移设计提案，列**观察/不跟**）；#2478 后无新 issue，候选池不变（P2 `#2464` + P3×5 + 需拍板 `#2469`）。本地 `origin/master` 已推进到 `b39e21b56d`（12-20 落地 11 笔与随后的 IM 模式阶段 1+2、性能批等 18 笔新提交均已推送；IM 模式即 12-12 搁置项，已由并行会话落地并升 DB v91；`7572e79410`/`997066840d` 补强 12-20 的签名锁与思考覆盖键剥离）；工作树仅两份评估文档未提交。明细见 [upstream-analysis「2026-12-21 早间增量」](../planning/upstream-analysis.md)。
- **2026-12-24 同步（上游 6 提交 3.4.1 + 23 克隆复检）**：上游同步点 `3a6ee1224`（tag `3.4.1` = `52656fa1f`）：候选 5（**P1** `a09e4dc54` 数据库损坏不删库 + FTS 仅损坏重建，本仓 requery 工厂仍默认删库；**P3×4** `8248807a0` S3 自定义 path（#2478）、`#2486` 透明度滑条小数逗号 locale、`#2484` Gemini schema 剥离 `deprecated`、`411cda2ca`+`52656fa1f` web 文件夹滚轮与发送后置顶（#2433））、已有等价 1（`3a6ee1224` OpenRouter admission 429 重试，Fixes #2477）、不适用 2；issue #2479–#2486（`#2482` 强化 P2 `#2464`；`#2480`/`#2481`/`#2483` 观察；`#2485` Ateve 搜索源不跟/待拍板）。peer 15 源约 510 条（437 非合并）、8 源零新增，无新 peer 候选（L3Hub `d2e70bd65` 为 DB 同族旁证）。明细见 §十七与 upstream-analysis 12-24 节。
- **2026-12-27 全量同步（上游 20 提交 + issue #2485–#2495 + 23 克隆复检）**：上游同步点 `ad431bc5b`（版本仍 `3.4.1`）：新候选 **5**（P2 `ded60289b` DiffView 超长行截断、P2 `#2494` Web 公式 `<` remend 截断（本仓实测复现，`remend@1.5.3` 实测已修）、P2 `0fd273067` 子集 MCP 改 URL 清 OAuth、P3 `b9d502933` 残件 Temperature/TopP 逗号输入、P3 `9c2afcaa0` AnySearch）；需拍板 **4**（ChatGPT SIWC 三包、`ad431bc5b` 多工作区绑定、MCP 技能 SEP-2640、`#2488` 工作区 API Key 保险库），`#2469` 白名单拍板项获 `#2492`（`.eml`）强化。peer 新候选 **0**；nmoi 历史重写已按新根重建锚点。本轮**只评不施**，明细见 §十八与 `upstream-analysis.md` 12-27 节。
- **2026-12-29 全量同步（上游 14 提交 + issue #2496–#2505 + 23 克隆复检）**：上游 `ad431bc5b..4da52bd79`（仍 `3.4.1`）。新候选 **6**：P2×4（`179cf36be`+`26c320077` 压缩流式化与失败错误卡常驻、`7b028a40c` 请求体流式 JSON 编码与节点分批写、`f9b7ba02c` 上传文件按内容嗅探（关闭 `#2469/#2492`）、`194e83f1b` 长附件 `read_document` 按需读取）；P3×2（`559c1dafc` Google 工具 schema 白名单、`db68fa6d4` 提供商列表类别筛选）。需拍板 **2**（`439e2fd5e`+`a8857476b` 云沙箱工作区、`4da52bd79` 快速模型自动审批）；不跟 1（`051cadede` 新希望商业推荐位）；已有等价 1（`4768fe365` skill-creator 远端规避）。peer 23 克隆 12 源有新增共 423 条（374 非合并）、11 源零新增：**peer 新候选 1**（Kelivo `59739c507` 并行工具调用共享 stream index 隔离 P2），已有等价/判据若干（Eta MCP 图片展示主体已有等价；NMoi D630/D631/D641/D642 本仓已有等价）；Cuplivo 锚点再次失效已重建。本轮**只评不施**，明细见 §十九与 `upstream-analysis.md` 12-29 节。
- **2026-12-31 晚 全量台账源码销账回写（以本条、各节回写块与 §二十一为当前状态口径，覆盖历史「未实施/只评不施/仍开」快照）**：12-31 四项候选（含上游 `#2522`/`#2517`）已全部实施并本地提交（`2ef669ff48`/`9773f8579d`/`9171484858`/`06f9678306`，文档归档 `5d090d8e5c`，均未 push）。历史 peer/上游已落地但台账未销的集中核销：12-29 peer 唯一新候选 Kelivo 共享 stream index 已由 `bd67c360d6`（+`f3ecc43817`）落地；12-20 与 12-27 上游侧候选及 12-20 peer P3 三件全部落地；L3Hub #10 SSH 凭据清理已由 `a67a95c89e`（`SshCredentialSanitizer`）落地；Eta 首轮 5 项中 #23/#25/#26 已落地（`9db3cceffb`/`a6ab803625`/`997066840d`）、#22 请求侧已有等价（`ToolResultBalancingTransformer` `506f869012`），**只剩 #24 敏感工具身份级瞬态化仍开**；§14.2 #1 代理字符已落地 `f232a63ed3`、#2 已有等价。上游侧 `#2497` 图片搜索（`c7bbbd7661`，更正原「未接」误判）、`#2469`/`#2492` 白名单（`c099d38624` 内容嗅探）、`#2464`/`#2482`（`6e5531d4b2`）亦均已落地销账（见 upstream-analysis 文首总回写）。peer 侧剩余真候选收敛为：Eta #24 敏感工具瞬态化（需拍板）与出站/落盘敏感过滤脱敏（需拍板）两项；明细见 §二十一。

## 五、本轮增量判决（2026-11-08：NMoi 173 提交 + BiliPai 108 提交）

总判决：**吸收 0 / 候选 7 / 其余记账或等价**。候选均未实施，按建议优先级：

| # | 来源 | 项 | 判决 | 依据（一行） | 落点 | 量级 |
|---|---|---|---|---|---|---|
| C1 | NMoi D248/269/270/272 | 上下文图片清单 + 淘汰 + View-Image 工具 | **P1** | 本仓历史图片无任何上下文管理，附件随消息永久重发 | 图片清单挂请求组装（input transformer）+ view_image 挂工具生态 | ~2 天 |
| C2 | NMoi D254 | 工具调用按车道并行 | **P1** | 本仓 `GenerationHandler.kt:804` 串行 forEach；判据见 §C | GenerationHandler 调度，注意与审批流交互 | ~1 天 |
| C3 | NMoi D185 | 任务锚点 | **P2** | 本仓 `CompressPrompt.kt` 无此字段；判据见 §A | CompressPrompt | ~0.5 天 |
| C4 | NMoi 65e13bf/D260 | DB 迁移前 .bak 快照 + 迁移幂等 | **P2** | 本仓降级有隔离重建、升级路径无快照；判据见 §E | Room 迁移包装层 | ~0.5 天 |
| C5 | BiliPai | 动效令牌收口 | **P3** | 本仓零中央动效令牌；判据见 §F | `ui/components/motion/MotionTokens.kt` | ~0.5 天 |
| C6 | BiliPai 0125561e6 | TextFieldState 单向同步纪律 | **P3**（规范件非代码） | 判据见 §F；本仓历史坑「丢字符/整对象写丢更新」同族病 | AGENTS.md TextField 规范扩展 | ~0.5 天 |
| C7 | NMoi 4a7d465 | 发图压缩 + 附件尺寸上限 | **已实现（2026-11-08）** | 纠正旧盘点：原已有 JPEG/采样；本轮收紧像素与字节预算，补附件流式上限与显式报错 | FileEncoder / FilesManager / providers | 见实施记录 |

**修正既有结论**：NMoi「stage 0」停用（原三大未动工项已落地，残留接线 2 处）；§13.1⑤ D46 彻底改判（「工具循环一律非流式」作废）；11-03 的「0.15ap/0.15aq/0.15an 未动工」记账作废。**已有等价勿立项**：世界书核心语义（**本仓是 NMoi 字段超集**——二次收窄/token 预算/多册绑定/ST 导入均我们有它没有，世界书不用跟）、只换一条 regen 与失败三选一（MessageNode 树天然支持）、六角色分模型（本仓 9 角色字段）、代理栈（本仓 per-provider 更细）、「正在生成」卡死修（本仓已根治）。

## 六、2026-11-10 同步轮判决（上游 16 提交 + 8 个来源）

> 范围：上游 `fe5a28f9a..8a837b27e`（16 提交）+ issue #2305–#2310；NMoi `d7fe1b0..92585e8`（32）；BiliPai `f87566b86..05c4e2ac5`（35）；PurrCat `adbba56..7cd7134`（61）；Miffan 远端 11-03→11-09（141）；bigeye 1；billion-context 11-03→11-10（671，抽样）；dsh-Go `cf2f7c86..8f31b2e`（542，抽样）；archify 3。Yuihub / senera / rikkahub-agent / agentd / SillyTavern 已核对为无新提交（senera 实际仓库是 `yuanplussfive/senera`，台账 URL 待改）。
> 本轮**只评不施**：未改任何源码、未提交。总判决：**吸收 0 / 候选 32（P2×11、P3×21）/ 其余已有等价或判据记账**。逐条明细回查各台账末节（[upstream-analysis.md](../planning/upstream-analysis.md)、[nmoi-agent.md §13.5](../references/other-projects/nmoi-agent.md)、[purrcat-analysis.md 附录 F](purrcat-analysis.md)、[miffan.md](../references/other-projects/miffan.md)、[bilipai.md](../references/other-projects/bilipai.md)、[bigeye.md §11.7](../references/other-projects/bigeye.md)、[billion-context.md](../references/other-projects/billion-context.md)、[dsh-go.md §七](../references/other-projects/dsh-go.md)、[archify.md](../references/other-projects/archify.md)）。

### 6.1 P2 候选池（11 条，按建议优先级）

| # | 来源 | 项 | 本仓落点 | 量级 |
|---|---|---|---|---|
| 1 | PurrCat `6a95539`+`bb33169` | **CI 门禁接线**：382 单测 + 100 androidTest + 9 个 audit/verify 脚本，CI 只 `assembleRelease`、零测试门禁（`daily-build.yml:132-133`、`release.yml:115-116`） | `.github/workflows/` | 0.5–1 天 |
| 2 | upstream `bcc649abc` | 一轮中途自动压缩（pause + 检查点 + 续跑提示）；本仓只有轮前压缩 + 工具循环优雅停止 | `GenerationHandler.kt:476` + ChatService 压缩线 | 1–2 天 |
| 3 | upstream `5b7ca774b` | 概览卡全文 `toText()` 交 `Text(maxLines=1)` 主线程测量 → 截 300 + 后台/conflate | `ChatList.kt:981/992` | 0.5 天 |
| 4 | upstream `921427f95` | web/App 输入 token 取最后一次 usage（旧账：`lastUsage`/`contextTokens` 从未落地） | `ai/ui/Message.kt:42` + `WebDto.kt:215` | 1 天 |
| 5 | upstream `e1667163c` | Claude 流式签名 delta 累加 + 非流式相邻 thinking 同签名才合并 | `ClaudeStreamDecoder.kt:164` + `ui/Message.kt:121` | 0.5–1 天 |
| 6 | NMoi `1dfda3c`（D296） | 压缩摘要机械携带本段工具/文件痕迹（12 条/600 字封顶，预算不够整节不接） | `ChatService.kt:2195` + `Message.kt:222-231` | 1–1.5 天 |
| 7 | billion-context `d126087ab` | 折叠区媒体句柄（URL/fileId/fileUri）机械随摘要携带，折叠后仍可回取 | 摘要输入 + 图片淘汰链 | 0.5 天 |
| 8 | Miffan `6efec385a` | `stripMarkdown()` 保留行内代码文本（现整段删 → TTS/VoiceMode 丢 code） | `MarkdownUtils.kt:48` | 0.5 小时 |
| 9 | Miffan `7b602f808`+`9f58005b9` | QuickJS 初始化移出启动主线程 + 使用点幂等 init | `RikkaHubApp.kt:148` | 0.5 天 |
| 10 | Miffan `7442ea738`×10 | 通用 Compose macrobenchmark 管线（fixture + 旅程 + runner + 汇总 + 全绘上报） | `app/baselineprofile` | 2–3 天 |
| 11 | dsh-Go（16 KB 适配引出） | **3 个 .so 4 KB 页对齐**（`libtex_poc` / `libpdf2svg_bridge` / `libgraphite2`）→ 16 KB 页设备 TikZ/PDF→SVG 链断 | `app/src/main/jniLibs/arm64-v8a/` | 0.5–1 天（需设备验证） |

### 6.2 P3 候选（21 条）

- **upstream（6）**：通知权限卡（~1h）· 信任用户 CA（需拍板）· 500k token 调试对话（~1h）· 压缩请求组装搬 IO（~0.5h）· 默认提供商全开（需拍板）· 地图搜索词变化回顶（一行）。
- **NMoi（4）**：世界书 4 个触发时序字段（`matchWholeWords`/`sticky`/`cooldown`/`delay`，~1d）· 世界书两级多选/批量导出（~1d）· 手动压缩切点预览（~0.5d）· 会话信息面板（~0.5d）。
- **BiliPai（5）**：弹窗/玻璃菜单预测返回（~1d）· 图片预览交接（~1d）· 规则插件编辑实时校验+试跑（~1d）· 视口可见性动效门控（0.5–1d）· 剪贴板读取兜底（~30m）。
- **PurrCat（2）**：测试卫生规范件（~0.5d）· 巨型文件拆分**观察期**（`ChatService.kt` 3262 行 / `GenerationHandler.kt` 1722 行，触发后 3–5d）。
- **Miffan（5）**：引用卡去 Markdown 标记（~0.5h）· 失败提示人话化（10 处直出 `e.message`，~1d）· 月日本地化 + 两个 Compose 小件（~0.5d）· 会话列表行 `contentType`（~0.5h）· DB 复合索引 + 收藏范围查询（~0.5d）。
- **bigeye（1）**：思考档位被 `mergeCustomBody` 静默覆盖 → 显式提示（~1h）。

### 6.3 本轮同构 bug / 风险（已在档，需拍板或单独立项）

- **#2306 多图上传跳过图片编辑（同构 bug 确认）**：本仓 `ChatFilesPickerSheet.kt:125` 仅 `selectedUris.size == 1` 才裁剪，多图直接跳过用户裁剪；上游也未修。修法 = 逐张裁剪队列（上游建议）。
- **3 个 .so 4 KB 对齐**：静态核验（未真机）；`useLegacyPackaging=true`、targetSdk 37，16 KB 页设备上三库无法加载。
- **Claude 签名残件**、**web/App 统计行仍显累计输入**、**`stripMarkdown` 删行内代码**：见 6.1 #5/#4/#8，均属「本仓自己也有」的旧账。
- **#2271 Mistral 422** 仍 open；**#2303 备份**、**#2305 提示词插入语义**（本仓已是追加语义）、**#2309 think 标签编辑后读不到**（待核，无关联 commit）为需求线/待核，不立项。

### 6.4 本轮修正的既有结论

- **NMoi §13.4 收窄**：本仓世界书仍是主键/次键/四逻辑/预算/扫描源/大小写/正则的超集，但**触发时序维度落后**（4 字段）；「NMoi 只有自有格式、ST 导入仅计划稿」作废（D309 已落且修真 bug）。
- **PurrCat**：附录七「`PARADIGM trigger` 无消费方」——上游 11-09 已自行删除该字段（`cb00658`），后续不再引用。
- **billion-context**：v6 物化渲染面整条 revert（反向证据进 §三）；既有「追加式布局/不可变头/breakeven/增量触发门」判据未被打翻。
- **dsh-Go**：架构结论不变，新增 16 KB 候选与 5 条账目（引擎更新保留用户环境、安装回执契约、命令通道权限边界、IME 证据纪律、未接收输入顺序恢复）。
- **NMoi「多 Key 领先」** 维持但补现状：`LruKeyRoulette` 仅搜索线接线，聊天侧全顺序模式（按请求轮询是可选策略非缺口）。

### 6.5 下一批建议（未获授权不实施）

- **P2 批次 A（~4–6 天，风险低收益高）**：6.1 #1 CI 门禁 + #8 MarkdownUtils + #9 QuickJS + #3 概览卡 + #5 Claude 签名；可一次落地并跑现有 382 单测。
- **P2 批次 B（需设备/拍板）**：#11 16 KB 重编（先模拟器验证）+ #2 轮中压缩 + #4 lastUsage + #6/#7 摘要媒体/工具清单。
- **拍板项**：信任用户 CA（降 MITM 防护）、默认提供商全开（首启 UX）、#2306 多图裁剪、通用 macrobenchmark 管线（2–3 天，需真机基线）。

### 6.6 2026-11-10 第二轮：落地执行（本地提交，未推送）

用户对上一轮「需拍板」项逐条答复后，本轮从「只评不施」转为实施。范围严格限定为
**信任用户 CA + #2306 多图裁剪 + P2 批次 A**；16 KB .so 重编、`bcc649abc` 轮中压缩、
`921427f95` lastUsage、`9bc0fd658` 默认提供商全开、macrobenchmark 管线均未动。

| 项 | 状态 | 落点 |
|---|---|---|
| 6.1 #1 CI 门禁 | **已落地** | `daily-build.yml` / `release.yml` 构建前新增「静态审计与单元测试」步：`audit_ime_trap.py` + `audit_app_skin.py` + `./gradlew test` |
| 6.1 #8 MarkdownUtils 行内代码 | **已落地** | 围栏块仍删、行内代码保留文本；并加私有区占位符保护，避免 `my_var_name`/`a*b` 被后续 `*`/`_` 规则二次清洗（`MarkdownUtilsTest` 10 例） |
| 6.1 #9 QuickJS 初始化 | **已落地** | `RikkaHubApp` 主线程 init 删除 → `postReadyInit` 后台预热；`JavascriptTool` 增 `QuickJsInit` 双检锁 + 工作线程兜底；`search/CustomJsSearchService` 使用点补 `QuickJSLoader.init()`（模块依赖方向无法共用 app 侧闸） |
| 6.1 #3 概览卡 | **已落地**（判据等价，结构不同） | 本仓概览是按节点气泡列表（无 `PreviewRound`/`toPreviewRounds`）：搜索过滤挪 `Dispatchers.Default + snapshotFlow.conflate()`、交给 `Text` 的串截 300 字符，匹配仍用全文；上游「按轮清洗」在本仓无对应物 |
| 6.1 #5 Claude 签名残件 | **已落地** | `signature_delta` 累加；流式 `redacted_thinking` 保存 `data`；`Message.mergeDelta` 非流式相邻 Reasoning 不再合并（流式按 block id 聚合本就正确）；新增 `ClaudeThinkingReplayTest`（5 例，断言下一次请求体） |
| 6.3 #2306 多图裁剪 | **已落地** | 新增 `useMultiCropLauncher` 逐张裁剪队列：每张确认即写成临时 JPEG 交调用方并删临时文件；中途取消时多图剩余原样加入（不丢已选）、单图取消仍不加、camera 路径不变 |
| 拍板：信任用户 CA | **已落地** | 新增 `app/src/main/res/xml/network_security_config.xml`（系统 + 用户 CA），manifest 挂载；`base-config cleartextTrafficPermitted="true"` 显式保留明文许可（声明后 manifest 的 `usesCleartextTraffic` 被忽略） |
| 6.1 #4 / #2 / #6 / #7 / #10 / #11 | 未动 | 仍待拍板或需设备验证 |
| 9bc0fd658 默认提供商全开 | **放弃** | 用户 2026-11-10 决定不采纳（首启 UX 策略，本仓出厂列表已自主分叉） |
| 6.1 #11 3 个 .so 16 KB 页对齐 | **暂缓（不做）** | 用户 2026-11-10 决定暂不实施；设备要求已核实并记入 dsh-go §7.1，随时可重启 |

验证：`:ai:compileDebugKotlin`、`:search:compileDebugKotlin`、`:app:compileDebugKotlin` 通过；
`:ai:testDebugUnitTest`、`:app:testDebugUnitTest` 通过；两条 audit 脚本 exit 0（IME 审计仅剩已存档告警）。

### 6.7 2026-11-10 第三轮：剩余候选落地（本地提交，未推送）

用户指定「继续」上一轮列出的剩余项：`bcc649abc` 轮中压缩、`921427f95` lastUsage、
摘要媒体/工具痕迹、macrobenchmark、P3 小件。本轮全部落地为本地提交（`b6488321e`、
`a2e9b3ef2`、`1248cf6af`、`19facb031`、`5c93457aa`），范围之外未动。

| 项 | 状态 | 落点 |
|---|---|---|
| 6.1 #4 lastUsage（#2307） | **已落地**（实际增量小于上游预期） | 本仓 `TokenUsage.accumulateRound()`（`06c506bde`）**已让 prompt/cached 取最新一步**、只对 completion 求和，上游 921427f95 的前提（`usage.sum()` 全字段累加）在本仓不存在。真正增量：① `UIMessage.lastUsage` 记录本步自己的 usage；② Web 补 `stepCount` + 步数徽标 + 累计输入 hover（Web 之前无步数徽标）；③ DTO/types/locales 与上游对齐；④ ai 序列化兼容测试 |
| 6.1 #6/#7 摘要痕迹 | **已落地** | `compression/CompressionTraces.kt`：确定性附录（工具名 ≤8、沙箱路径/文档/媒体句柄，12 条 / 600 字符 / 单句柄 ≤160；`data:` 只留 mime）；预算 > `targetTokens×0.25` 整节不接；注入模型的 prior 先剥旧附录、接力合并走代码；追加在覆盖率闸之后（闸分母不受污染）。20 例测试 |
| 6.1 #2 轮中压缩（`bcc649abc`） | **已落地**（适配本仓 GenerationHandler） | 工具批全部回填后回调暂停：压缩成功 → 检查点插当前回复之后、新开回复续写；失败报错继续原回复、同回复不重试；压缩后仍超阈值 → 本轮不再压缩（判据顺序阈值先于防抖）；重生成（`messageRange != null`）禁用；检查点后非用户消息加续跑提示（不落库）。占用取 `max(usage 锚点, 窗口本地估算+overhead)`；`compressToCheckpoint` 用 live 快照 + `NonCancellable` 提交。25 例测试 |
| 6.1 #10 macrobenchmark | **已落地（代码；未运行验证）** | `app/baselineprofile` 补齐管线：`PerfConfig`/`PerfMetrics`/`BenchmarkRunner`/`JourneyBenchmarks`（冷启动→聊天 / 长对话滚动 / 发送）+ fixtures 契约 + `perf/run_bench.sh` + `summarize.py` + README；Gradle 未改 |
| P3 地图搜索词变化回顶 | **已落地** | `ChatList` 加 `rememberLazyListState` + `LaunchedEffect(searchQuery)`（上游 5863c4e4c 残件） |
| P3 500k token 调试对话 | **已落地** | `DebugVM.createConversationWithTokens`（按 `estimateTokens` 累加、固定语料，供压缩/预算回归）+ 调试页按钮 + 三语 strings（上游 1c93ca72c 等价物） |
| P3 引用卡去 Markdown 标记 | **已落地** | `MessageQuoteCard` 展示层 `stripMarkdown()`，快照仍存原文（Miffan 9531ec767） |
| P3 会话列表行 `contentType` | **已落地** | `ConversationList` 的 `items` 补 `contentType`（日期头/置顶头/会话行分池，Miffan c558e5840 族） |
| 通知权限卡、压缩请求组装搬 IO、世界书时序字段、BiliPai/PurrCat/Miffan 其余项、C5/C6 规范件 | 未动 | 仍为 P3/观察期候选 |

验证：`:ai:compileDebugKotlin`、`:app:compileDebugKotlin` 通过（`-x :web:buildWebUi`，原因见下）；
`:app:testDebugUnitTest` 3344 例、`:ai:testDebugUnitTest` 527 例全绿；两条 audit 脚本 exit 0。

**两项未验证（已在交付说明中标明）**：
1. **web-ui 未构建/未类型检查**：本机 `web-ui/node_modules` 缺失、`pnpm` 不在 PATH，`pnpm install --offline`
   缺 `@babel/core` 元数据失败 → `:web:buildWebUi` 跑不了。Kotlin 侧与 JSON/类型改动只做了静态核对；
   打 APK 前需在有网环境跑 `pnpm -C web-ui build`（`pnpm -C web-ui typecheck` 更稳）。
2. **`:app:baselineprofile` 未编译**：`androidx.benchmark:benchmark-macro-junit4:1.4.1`、
   `androidx.test.uiautomator:2.4.0` 本机 Gradle 缓存没有，`--offline` 解析失败；且无设备 ⇒
   journey 指标未运行（README 已写「未运行验证」）。首次联网构建时需确认 API 兼容。

### 6.8 2026-11-11 第四轮：联网验证 + P3 收尾（本地提交，未推送）

| 项 | 状态 | 落点 |
|---|---|---|
| 第三轮遗留①：web-ui 构建 | **已验证** | 本机 pnpm 11.15.1 可用：`pnpm install` + `pnpm typecheck` + `pnpm build` 全过（lastUsage 的 DTO/types/locales 改动无回归）；`./gradlew :web:buildWebUi` 全链路通过，产物拷至 `web/src/main/resources/static` |
| P3 通知权限卡（`62d6acd31`） | **已落地+真机验证** | `NotificationPermissionCard.kt`（对齐 `LocalNetworkPermissionCard` 模式，`Lucide.BellRing`）+ `SettingPage` 条目（`SDK>=33 && 未授权` 才显示，复用 `rememberPermissionState`/`PermissionManager`）；字符串三语已有，零新增。真机：pm revoke → 卡片出现 → 说明弹窗 → 系统授权 → 卡片消失 |
| P3 压缩请求组装搬 IO（`0cd90ef12` 残件） | **已落地** | `ChatService.compressToCheckpoint` 四处纯 CPU 段包 `withContext(Dispatchers.IO)`：①会话快照+窗口切分+计划估算（midTurn 快照写回保持在 Main）；②`compressChunk` 提示词组装；③`sourceText` 拼接；④`attachTraceSection`。网络请求仍可取消在外。`CompressionTraceWiringTest` 守卫字面量随迁 |
| P3 世界书 4 个触发时序字段（NMoi D307-D308） | **已落地+真机验证** | ①`RegexInjection` 加 `matchWholeWords`/`sticky`/`cooldown`/`delay`（默认 0/false=关，存量零回归）；②新增 `isTriggered(messages, extraTexts)` 时序判定：delay=历史不足 N 条不激活（常驻同受控）、sticky=扫描窗口伸到 `scanDepth+sticky`、cooldown=「最近一次提到」落在最近 N 条内则抑制（零状态，不与归档/压缩打架；借判据不抄 NMoi 的恒假死代码）；③整词匹配 `\b` 包转义关键词（界面文案写明「对连续中文基本不生效」）；④`PromptInjectionTransformer` 改走消息列表判定；⑤ST 导入：独立文件顶层字段 + 卡内嵌 `extensions` 双路解析（可空缺省）；⑥编辑对话框 3 个数字框 + 1 个开关，三语字符串；⑦新增 `LorebookTimingTriggerTest` 9 例。真机：四控件上屏、文案正确、delay=2 编辑持久化后还原 |
| 第三轮遗留②：`:app:baselineprofile` 编译 | **已验证（2026-11-11 补）** | 直连 `google()`/`mavenCentral` 即完成解析下载（无需镜像）；模块用 `com.android.test` 插件（无 `compileDebugKotlin`，任务为 `compileBenchmarkReleaseKotlin`）；修 `BenchmarkRunner.kt` 的 `MacrobenchmarkRule` 导包（`androidx.benchmark.macro.junit4`，同 JourneyBenchmarks），两变体编译全过。运行验证（真机跑 journey 指标）仍开放 |

验证：`pnpm typecheck`/`build`、`:web:buildWebUi`、`:app:compileDebugKotlin` 通过；
`:app:testDebugUnitTest` 全绿（守卫测试随迁后）；两条 audit 脚本 exit 0；真机（6c841f95，
arm64 debug）走查通知权限卡与世界书编辑对话框，logcat 无新增崩溃。

## 七、2026-11-14 同步轮判决（上游 5 提交 + NMoi 69 + BiliPai 57）

> 范围：上游 `90269e39d..64452581d`（5，3.2.0 收口批——前 22 条已在 11-10/11-11 两轮评毕）；NMoi `d7fe1b0..a30d0cd`（69，D290–D329 + 0.17b 语音域）；BiliPai `f87566b86..bb8b97369`（57，beta.6→0.8.0）；bigeye 1（侧栏任务分类，域内不适用）；Yuihub/senera/rikkahub-agent/solab/SillyTavern 零新增。本轮**只评不施**。明细：[upstream-analysis.md 2026-11-14 节](../planning/upstream-analysis.md)、[nmoi-agent.md §13.5](../references/other-projects/nmoi-agent.md)、[bilipai.md 2026-11-14 节](../references/other-projects/bilipai.md)。

### 7.1 候选池（按建议优先级）

| # | 来源 | 项 | 判决 | 依据（一行） | 落点 | 量级 |
|---|---|---|---|---|---|---|
| D1 | 上游 `c1c3c4d12` | **message_node 复合索引** `(conversation_id, node_index)` | **✅ 已落地（2026-11-14，DB 68→69：实体复合索引 + 手写 Migration_68_69 + androidTest 两用例[含重复 node_index 容忍]，3449 单测全绿；androidTest 需真机跑）** | 本仓 `MessageNodeEntity.kt:19` 仍单列索引，`MessageNodeDAO.kt:31/36` 全量 ORDER BY + 分页，长会话平方级；纯索引迁移 DB 68→69 | Migration_68_69 + schema json + 护栏测试 | ~0.5 天 |
| D2 | NMoi D324–D327 | **压缩分界线可撤回**（删线即还原） | **P2** | 本仓 compression_checkpoint 追加式、UI 有 CompactionCheckpointRow 但无删除/还原入口——真实缺口；顺带可对齐「只认绝对线、只在轮末、armed 一次只压一次、percent 按窗口算」防反复触发判据 | CompactionCheckpointRow + ChatService | ~1 天 |
| D3 | NMoi D294–D296 | **会话私有 /tmp + 跨会话只读 Session-Files + 摘要带文件清单** | **P2** | 本仓 workspace 共享根、无会话私有暂存；NMoi 容器 `-b` 绑定同一份、目录先建否则静默失效、Session-Files 默认关不声明 | workspace 模块 | ~1–2 天 |
| D4 | NMoi D329 | **命令执行前内容级询问**（拆子命令→归一化剥 sudo/xargs/timeout→argv 匹配 -rf） | **P2** | 本仓审批是工具/子代理级，无命令内容级判定；79 条十组规则库是纯数据可整套移植 | shell 工具审批层 | ~1 天 |
| D5 | BiliPai `371166ba2` | **剪贴板 hasText 崩溃守卫**（Android 13+ 拒绝粘贴路径，崩在 Foundation 内部无法 try/catch） | **P2（先复现）** | 本仓聊天输入栏同样中招面；BiliPai 用 ASM 插桩让 hasText 被拒返回 false | 真机复现 → build-logic ASM ~100 行 | ~0.5 天 |
| D6 | NMoi D315 | Key 池 401/403 **持久标错预跳过** | **P3** | 本仓是请求内轮换重试，无持久 ERROR 标记；`markError` 只标一把 + `errorStatus()` 取 HTTP 状态 | GenerationErrorPolicy / KeyPool 形状 | ~0.5 天 |

### 7.2 已有等价（勿立项）

- **世界书线彻底收官**：NMoi D307–D309 的次级关键词/整词/粘性冷却延迟/ST 导入，本仓 `d2db4b0f7` 已同源落地（delay/sticky/cooldown 时序判定语义一致），且本仓 ST 导入更细（`/pattern/flags` 正则识别、selective=false 次键整体作废、六 match* 并列）；NMoi 独有判据两条已记 §二：冷却判「最近一次提到」非「上次生效」（零状态不与归档打架）、次级键只在正常窗口判。
- 多 Key 池轮换（本仓 rotateProviderKeys 偏强，仅缺 D6 的持久标错）、视觉覆盖转录（OcrTransformer 整链替换等价）、断流残文入库可续写、请求体日志门控（本仓摘要化更严）、自动压缩默认开（**有意不跟**：本仓默认关是净化观察期口径）。

### 7.3 判据记账（2026-11-14 新）

- **BiliPai `19d51d19d` 撤自研一镜到底**：471 行自研形变+窗口模糊+物理弹簧整删，收敛为「系统转场 + 普通转场兜底」——**验证 11-08 轮「不投自研位图/形变转场」方向判据正确**；转场位图坑族降级为备查。
- **LiquidLensEffectCache**（`082b4fb76`）：缓存 **RenderEffect 对象（参数化效果+合成链）不缓存像素**、按降采样档 6 槽、参数 FloatArray 全 NaN 才重建；多玻璃组件订阅同一设置项收敛为单一 CompositionLocal。
- **WebView 无条件不入玻璃采样集**（`52f0a87ef`）：含回归测试断言三风格×玻璃开关 captureRequests==0；**采样停止后 backdrop 必须置 null** 不持陈旧引用——对本仓 web 模块直接适用。
- 门控两新轴：`respectComponentMotion=false`（用户触发反馈无视组件级开关但仍守系统减弱动效）+ **骨架屏源头断供**（gate 关时动画 Flow 不启动，非冻结 modifier）。
- 玻璃弹窗预测返回：窗口级 `findViewTreeNavigationEventDispatcherOwner` + 只预览 25% 退出、取消从当前画面续接。
- 侧滑返回：系统取消触摸 =「已消费的抬起」，`forceCancel = change.isConsumed` 不得提交返回。
- NMoi D318 三层系统提示词拼接、D322 索引摘要批量补写——FFI/壳形态记账。

### 7.4 本轮修正的既有结论

- **11-11 节「仍未动 bcc649abc 轮中压缩」勘误**：已随第三轮落地（`GenerationHandler.kt:342/1377-1419`），§6.1 #2 行已过时，以 6.7 表为准。
- **NMoi 本地克隆检出分支已从 `toolchain/agp9-neomix` 换到 `master`**（用户操作），后续增量评估直接基于 master。
- **Phone Use 大特性观察定稿**：上游 github 渠道专属（source set 剔除 Play 构建），无障碍操作手机的安全边界克制（支付/银行/微信黑名单 + 本应用前台不操作 + 悬浮窗可见可停）——本仓不跟，做同域功能时参考其边界写法。

## 八、2026-11-14 晚全量克隆同步轮判决（全部 15 个来源复检）

> 同步方式：本地克隆 fetch（7890 代理挂，https 仓 `-c http.proxy=` 直连、SSH 仓直连均通）；无本地克隆的走 `gh api` 远端。上游无新提交，故本轮为纯 peer 轮。**总评：吸收 0 / 候选 5（P3×4 + 机制级 1）/ 已有等价 ~16 / 判据记账 ~14 / 不适用其余；销账 3 处。**

| 来源 | 锚点 → HEAD | 新增 | 判决摘要 | 明细 |
|---|---|---|---|---|
| 上游 rikkahub | `64452581d` → 同 | **0** | 无新提交，同步点不变 | — |
| NMoi | `a30d0cd` → `122fe5a` | 2 | 候选 0；Voice-Caps 工具本体不适用，**判据记账 3**（显式 `null` 表「没配」/能力声明两层制/`known_*` 非白名单） | [nmoi §13.6](../references/other-projects/nmoi-agent.md) |
| BiliPai | `bb8b97369` → `ad20fff82^` | 5 | 候选 0；判据记账 2（请求页大小跟随视口列数/前台服务同步必配双测试） | [bilipai 晚增量节](../references/other-projects/bilipai.md) |
| PurrCat | `7cd7134` → `67d33cc` | 24 | **候选 2**：AGENTS.md 重构纪律四条（文档级可直接抄）+ 文件权限 blocked-first 语义（P3）；9 连模块拆分与本仓 longfile 同题互证 | [purrcat F.8](purrcat-analysis.md) |
| 华灯 | `90a5da9c4` → `8107f093e` | 96 | **候选 1**：MCP 预请求 Hook（P3，request-only 管线可承载）；已有等价 9（含**销上游 lastUsage 挂账**：本仓 `GenerationHandler` 双口径已覆盖）；酒馆前端六连方向级不跟 | [huadeng §8.3](../references/other-projects/huadeng.md) |
| dsh-Go | `8f31b2ed8` → `e6dc475b` | fp 311（真增量 177） | **候选 2**：opt-in 自动诊断三段式（证据落盘→显式 opt-in→eligibility 后连接）+ context overflow 恢复动作（本仓 `GenerationErrorPolicy` 无此分支）；架构结论不变，产品分叉加速（新开诊断/语音 v2/Tavern/工坊/router 五线） | [dsh-go §八](../references/other-projects/dsh-go.md) |
| Miffan | `11b8fb55b` → 远端 | 82 | **候选 4（全 P3）**：聊天框凭证拦截（0.5h 级唯一无争议）/按帧合流（量测前置）/per-block graphicsLayer（低置信）/审批卡参数编辑（中型）；已有等价 7——性能簇与本仓 longtext p2 正面撞题且本仓更深；销上轮引用卡片候选（已落地） | [miffan 晚增量节](../references/other-projects/miffan.md) |
| billion-context | `4dea18ea` → 远端 | ≥400 | 候选 0；判据记账 2（具名不变量套件钉回归/wave 批次合流） | [billion-context 晚增量节](../references/other-projects/billion-context.md) |
| archify | 11-10 → `e37848822` | 1 | docs-only（赞助文案），不适用 | — |
| bigeye | `4f4c0cf` → 同 | **0** | 无新提交 | — |
| Yuihub | `08825f5a` → 同 | **0** | 无新提交 | — |
| senera | `614b1117` → 同 | **0** | 无新提交 | — |
| SoLab | `72d28b1` → 同 | **0** | 无新提交 | — |
| rikkahub-agent | `a88f5854b` → 同 | **0** | 无新提交 | — |
| agentd / SillyTavern | 远端 pushed_at / since 复查 | **0** | agentd pushed_at 2026-10-13；SillyTavern 11-10 后零提交 | — |

### 8.1 本轮候选池（按优先级）

1. **PurrCat AGENTS.md 重构纪律四条**（`af1cf4e`，文档级）：characterization 测试先行、顺序类断言优先于快照、重构不顺手改行为、按子包拆提交——可并入本仓 AGENTS.md 或 longfile 稿的常备规范。
2. **Miffan 聊天框凭证拦截**（`51c6b0f2`，0.5h 级）→ **已落地（2026-11-29 核实）**：`ComposerCredentialDetector.kt`（sk-/AIzaSy/Bearer 族+占位符过滤）。原判据：composer 发送前凭证正则提示。
3. **dsh-Go context overflow 恢复动作**（`823e477c`）→ **已落地（2026-11-29 核实，走 OpenHands 溢出恢复线且更强）**：`GenerationErrorPolicy` 超窗分类器（LONG_PROMPT_PATTERNS 全量移植）+ 两档置信度（DEFINITE/POSSIBLE，NMoi 11-17 判据）+ 恢复编排。
4. **华灯 MCP 预请求 Hook**（`48e98a622`）：InputMessageTransformer request-only 接线，P3。
5. **dsh-Go opt-in 自动诊断三段式**（`36903ae2`/`5033173a`）：机制级规格，做生成失败诊断时参考。
6. **PurrCat 文件权限 blocked-first**（`67576bc`）：若做工作区文件权限面照此语义。

### 8.2 本轮销账

- 上游 11-10 轮挂账「`921427f95` lastUsage 旧账」：本仓 `GenerationHandler.kt:1649-1690`（`accumulateRound` + `lastUsage = stepUsage`）已实现，销。
- archify 11-10 后唯一提交为 docs-only，无评估负担。
- agentd / SillyTavern / bigeye / Yuihub / senera / SoLab / rikkahub-agent 七源零新增，下轮可直接从本轮锚点起查。

> 同步细节与同步方式（代理/直连/SSH 哪条通）见各来源文件对应节。

## 九、2026-11-17 全量克隆同步轮判决（上游 14 提交 3.3.0 + 15 来源复检）

> 同步方式：本机 7890 代理挂，https remote 全部连不上（127.0.0.1 拒连）——**本轮起全部改走 SSH fetch**（`git fetch git@github.com:OWNER/REPO.git "+refs/heads/*:refs/remotes/ssh-up/*"`，不动各仓 remote 配置；SillyTavern 的 fork origin SSH 无权限，改 fetch 上游 `SillyTavern/SillyTavern`；无克隆四源用 Neomix 仓内浅 fetch `ro-*` refs）。总评：**吸收 0 / 候选 8（上游 5 + peer 3）/ 已有等价 ~10 / 判据记账 ~10 / 不适用其余**。上游逐条见 [upstream-analysis 11-17 节](../planning/upstream-analysis.md)；peer 本轮多为抽样判决（dsh-Go/BiliPai/PurrCat 量大），未逐条立台账节。

| 来源 | 锚点 → HEAD | 新增 | 判决摘要 |
|---|---|---|---|
| 上游 rikkahub | `64452581d` → `bfac2440c`（tag `3.3.0`） | 14 | 候选 5：共享存储挂载 P2（与本仓 `design-workspace-external-directories.md` 草稿同题）/ 安全模式清超大设置 P2 / DeepSeek TTS+ASR P3 / 段落拆多气泡 P3 / Gemini trace 回归 P3；已有等价 2（DeepSeek 导入本仓更强、thoughtSignature 兜底与 d6f8140d1 同日互证）；不同构免疫 1（弹窗宿主坑）；不适用 6 |
| NMoi | `122fe5a` → `cc9911a` | 24 | **候选 2**：超窗撤回最大工具结果重发（P2，与挂账「一轮中途压缩」互补）+ `tool_call_*` 世界书覆写工具定义（P3）；文件只存芯片（D337）观察；工具面板逐项开关待核本仓等价；Speak 合成/安全页规则组记账 |
| BiliPai | `ad20fff82^` → `1637adcbe`（v0.8.0–0.8.5） | ~50 | 候选 0；判据记账 3：被覆盖导航页停子树绘制+暂停采样（视口可见性判据落地延续）/玻璃预设默认值不变（配方采样不同批改的善后件）/后台图片加载双通道防预取被前台取消；其余播放器/首页域不适用 |
| PurrCat | `67d33cc` → `23f2c11` | ~36 | 候选 0；MCP Apps over HTTP + sidecar、GenUI 组件库——MCP host 未立项域不合；`f353325` killed task persist + 启动对账 = 已有等价（诚实终态判据）；覆盖写入带 undo 备份记账 |
| 华灯 | `8107f093e` → `93c4421e3` | ~15 | 候选 0；Phone Use 跟随上游 3.2.0（本仓不跟该线）；`f8cd873a6` datastore 未知开关只丢一项不崩启动——判据记账；压缩语境保留条数手动输入记账 |
| dsh-Go | `e6dc475b` → `b78c34093`（v1.1.0） | ~80 | **候选 1**：`617bbaa7b` 未发送消息回填输入框（P3，本仓发送失败路径待核）；DeepSeek「接回续聊」（酒馆线 `d2761ebe7`）= 已有等价（本仓导入线已落）；判据记账 3：字符上限按码点+组字不截断/换文件先存新再删旧/不确定重发沿用原 requestId（限同 Host）；酒馆阶段四（世界书/预设/正则/按钮/MVU）推进记账 |
| SillyTavern | 11-14 → `0a85854ee` | ~30 | 候选 0；extension-owned Custom provider 域不合；模型表/零散修复不适用，无新判据 |
| billion-context | 晚增量 → `301e1a545` | ~50（抽样） | 候选 0；判据记账 3：**dispatch purpose 声明**（每个辅助请求声明用途、主流量缓存键裸 session id——本仓压缩/标题等辅助请求编排相关，P2 级判据）/ model-facing 文本改动=最高优先级警告+回归推断 / 压缩回执回显 clamp 后实际范围；gate knobs 域外 |
| archify | `e37848822` → `a7ed6fd66` | 7 | GEO/website 营销线，不适用 |
| Miffan | `11b8fb55b` → 同 | **0** | 无新提交 |
| bigeye / Yuihub / senera / SoLab / rikkahub-agent / agentd | 同 | **0** | 无新提交 |

### 9.1 本轮候选池（按优先级）

1. ~~**上游 `fab0c077d` 工作区挂载共享存储**（P2）~~ ✅ **2026-11-17 已落地（fork `5c37aa595`）**：上游轻量方案原样吸收（`/storage` bind 进 Rootfs、写审批最长匹配 + `.`/`..` 规范化、挂载失效显式报错不静默回退；DB 74→75；无渠道隔离故 `MANAGE_EXTERNAL_STORAGE` 声明在主 manifest），安全细节三点全部采纳
2. ~~**上游 `27976e4da` 安全模式清超大设置**（P2，#2333）~~ ✅ **2026-11-17 已落地（fork `8a5d2f241`）**：本仓重写为白名单 + 原始长度检测不解码 + 删 key 恢复默认（decode `?: 默认值`），不走 update 整份写回
3. **NMoi 超窗撤回重发**（`096cbc1`+`9ef973c`+`58d17c4`+`677a50e`，P2）：超窗判定确定/也许两档、只对确定档摘最大工具结果、同轮重发、FFI 信封带 overflow/shrunk 让 UI 能说明「撤回过」；与挂账「一轮中途压缩」二选一或组合拍板。
4. **上游 `f361bbc11` DeepSeek TTS/ASR**（P3）：前置=确认接口对 API key 开放。
5. ~~**上游 `cfb7d9613` 段落拆多气泡**（P3）~~ ✅ **2026-11-17 已落地（fork `8a5d2f241`）**：拆分规则原样移植（`MarkdownParagraphs` + 8 条单测），接线在 `MessageTextContent`（仅气泡模式、切片/预渲染路径不参与，流式只最后一段 streaming）
6. **NMoi `tool_call_*` 世界书覆写工具定义**（`b2b38b9`，P3）。
7. **dsh-Go `617bbaa7b` 未发送消息回填**（P3，待核本仓发送失败路径）。
8. **上游 Gemini trace 回放补用例**（`14d60e44e`/`d3f128f34`，P3）：修复已落，只补回归。

### 9.2 本轮判据记账（进 §二 口径的增量）

- **辅助 dispatch 必须声明用途（purpose），主流量缓存键裸 session id**（billion-context `005ec647a`+`4662b074e`，P2 级）：本仓压缩/标题/摘要等辅助请求与主对话同 provider 时，缓存键是否被辅助流量污染需编排层核。
- **模型可见文本（prompt/错误文案/工具描述）改动 = 最高优先级，强制警告 + 回归推断**（billion-context §7.3 `889c8e189`）。
- **压缩回执回显 clamp 后实际生效范围，不回显请求范围**（billion-context `fe5c5f3f9`）。
- **字符上限一律按码点计数；组字（composing）中不截断、上屏后限长**（dsh-Go `42f933c65`+`85f1f8e1f`）。
- **换文件类设置先落新文件再删旧文件**（dsh-Go `9b38a0036`，与 managed_files 对账纪律同族）。
- **结果不确定的重发沿用原 requestId（幂等），且只在同一 Host 上沿用**（dsh-Go `74365e61a`/`98b8bbcf1`/`afc1c3896`）。
- **后台图片加载走独立通道，预取不被前台请求取消**（BiliPai `d44719af9`）。
- **被覆盖导航页停止子树绘制并暂停后台采样/图片加载**（BiliPai `ebcdd646d`，§F 视口可见性判据的落地延续）。
- **改玻璃预设机制时保持用户默认值不变**（BiliPai `1637adcbe`）。
- **DataStore 认不出的枚举只丢该字段不崩启动**（华灯 `f8cd873a6`，局部容错优先于整体拒绝）。

### 9.3 本轮销账/免疫确认

- 上游 `a75f3f9cd`（弹窗宿主坑）：本仓不同构已免疫（宿主在 CardGroup 常驻节点），无需动作。
- 上游 `8e2afbd3c`（后台任务滚动）：本仓自研任务中心，不适用。
- 上游 `f93764e6a`（DeepSeek 导入）：本仓 11-15/16 刚落地且更强（分支树/幂等/隔离/互斥锁全齐），判已有等价；可对照其 308 行测试补漏测。
- archify 本轮唯一实质线为 GEO 营销，下轮可直接跳过或继续零负担。

## 十、2026-11-18 增量同步轮判决（上游 2 提交 + 16 来源复检）

> 同步方式：本轮起网络工具链固化——github 来源一律 **SSH fetch**（`ssh-fresh/*` 临时 refs，不动 remote）；镜像仓（OpenHands/SDK/kelivo）走 gh-proxy.com 直连并 `-c http.proxy= -c https.proxy=` 绕本机死代理；无克隆源走 Neomix 仓内浅 fetch（gh-proxy）。**华灯远端 `huadeng` 分支被作者重建**（merge-base 退回 2026-07-14），锚点改钉重建后 `df96dff40`——方法论教训入 9.2 后新增：**rev-list 大数值先用 merge-base 核验祖先关系，历史重构 ≠ 新增工作量**；另 bigeye 一条 11-09 提交系前轮「零新增」漏检，本轮补评（教训：零新增判决也须报出比对锚点哈希）。总评：**吸收 0 / 候选 2（均上游 P3）/ 已有等价 2 / 判据记账 ~25 / 不适用其余**。本轮规模为历来最小，只评不施。

| 来源 | 锚点 → HEAD | 新增 | 判决摘要 |
|---|---|---|---|
| 上游 rikkahub | `bfac2440c` → `41d77f1ed` | 2 | **候选 2（均 P3）**：`63a5192d8` 消息概览标压缩点（本仓 `ChatListPreview` 同构宿主现成，缺口 = 摘要不可搜 + 无压缩点行）+ `41d77f1ed` 快速入门页（onboarding 线需拍板；通用 tab 思路可取、DeepSeek tab 不跟、`DeepSeekMigrator` 从重初始化 VM 剥离是判据）。见 [upstream-analysis 11-18 节](../planning/upstream-analysis.md) |
| NMoi | `cc9911a` → `a0c80bb` | 2 | 候选 0；判据记账 2：产物路径按域分离且「提示词路径 = 工具前缀 = 挂载」三者一致（D339，压缩摘要句柄判据同族）+ MIME 子类型当扩展名 |
| BiliPai | `1637adcbe` → `18c4d30ab`（v0.8.6） | 6 | 候选 0；判据记账 3：帧率投真实输出面 / **首帧前装饰性计算让路后台** / 预测返回与弹层统一收口（挂账观察） |
| PurrCat | `23f2c11` → `a085aad` | 14 | 候选 0；判据记账 5：**检索出口按置信截止**（不只按条数）/ 多路检索并行各路限额 / 记忆分数外显可解释 / **出厂托管资产只读 + 一键恢复默认** / 任务 token 用量实时可见；其余 note/timer 域外 |
| 华灯 | （分支重建）→ `df96dff40` | 实质 ~20 | 候选 0；上游 3.2.x/3.3.0 cherry-pick 搬运全部已评；自有件记账 2（枚举改名保留旧序列名兼容 / 默认语言缺失条目会破坏资源回退链） |
| dsh-Go | `b78c34093` → `01c2d6bab`（v1.2.0） | fp 51 / 非 merge 33 | 候选 0；长回复分块渲染 = 已有等价（本仓 ChatRenderIndex + 显示前截断更早切入）；**判据记账 ~8：根因分类不许拿高频解释兜底（`/bin/sh` 缺失 ≠ 被系统杀）· refusal/无名错误帧显式枚举不留未知态 · 确定性环境失败不消耗预算（DNS 失败不扣当日额度）· 列表限额按新鲜度不按字典序 · 跳过重绘 ≠ 跳过边界状态更新 · 跨语言桥只传 semver 三段 · url 缺失但内联数据在场不算空 · 50ms 重排节流（Miffan 按帧合流挂账同族）** |
| bigeye | `a67fab1` → `4f4c0cf` | 1（11-09 即存在，前轮漏检） | 候选 0；标题级记账：断流恢复与本仓半截保留同域互证 |
| OpenHands | `9590adf0a` → `6fa7686d3` | 1 | automations webhook 校验，域外不适用；SDK 仓零新增 |
| kelivo（SoLab 底座，非正式台账源） | `1e1c1d1a` → `a5a1c392` | 9 | 备注级：ASR 空结果保留系统转写（判据：空结果不覆盖已有文本）、备份保留设置两条（本仓备份线更强）、文本压缩可选注入（本仓已有等价）；SoLab 克隆本身零新增 |
| Miffan | 浅 fetch 核验 master `45dc6e9419`（11-13） | **0** | 与 11-14 已评 HEAD 一致 |
| SillyTavern | `0a85854ee`（staging） | **0** | 无新增 |
| billion-context / archify | Neomix 仓内浅 ref | **0** | 无新增 |
| Yuihub / senera / rikkahub-agent / solab | SSH 复检 | **0** | 无新增；agentd（无克隆远端源）本轮未复检，连续三轮零新增 |

### 10.1 本轮候选池（按优先级）

1. **上游 `63a5192d8` 消息概览标压缩点**（P3，~半天）：同构宿主现成，可与压缩域批次（一轮中途压缩等）同排。
2. **上游 `41d77f1ed` 快速入门页**（P3，需拍板）：若立项只取通用引导 tab 思路 + 未配置模型提示卡，UI 按本仓 CardGroup 自研；DeepSeek tab 不跟。

### 10.2 本轮判据记账（进 §二 口径的增量）

- **产物路径三处一致**：提示词里给模型的路径 = 工具可见前缀 = 容器/沙箱挂载，域分离（NMoi D339）。
- **首帧预算**：首帧前只做首帧必需工作，装饰性计算让路后台；帧率偏好投真实输出面（BiliPai `35ca60a83`）。
- **检索出口按置信截止**，多路并行各路限额，分数可外显（PurrCat `958c883`/`ba73906`）。
- **出厂托管资产只读 + 可一键恢复托管默认**（PurrCat `74bb374`/`f6cf69d`）。
- **根因分类不许拿高频解释兜底**——环境缺失归配置错误，不归 process_lost（dsh-Go `2bef78f2b`，诚实终态族）。
- **错误分类显式枚举 refusal 与无名错误帧**，不留未知态（dsh-Go `9e5476f9f`/`4b14f1b14`；与 #2317 拦截互证）。
- **确定性环境失败不消耗预算**（dsh-Go `c12043137`）。
- **列表限额按新鲜度不按字典序**（dsh-Go `d0cb2246a`）。
- **跳过重绘 ≠ 跳过边界状态可见性更新**（dsh-Go `78bdd63ec`）。
- **跨语言版本契约只传 semver 三段**（dsh-Go `b3bc64ee6`）。
- **空判定不能只看 url 字段**——内联数据在场不算空（dsh-Go `2e2786288`）。
- **ASR 空结果不覆盖已有系统转写**（kelivo `dd6c1de3`）。
- **枚举改名保留旧序列名兼容**（华灯 `f1b68b24c`，DataStore 局部容错族延伸）。

### 10.3 同步方法论教训（本轮新增两条）

- **rev-list 大数值先用 merge-base 核验祖先关系**：华灯分支重建使 `93c4421e3..ssh-fresh/huadeng` 报出 1360 条，实为历史重构噪音；无 clone 关系的远端（如 Miffan 浅 fetch）更要核对 HEAD 日期与上轮记录是否自洽。
- **「零新增」判决必须报出比对锚点哈希**：bigeye `4f4c0cf`（11-09）被 11-17 轮「零新增」漏检，本轮以 `a67fab1` 为锚重算才补上。

## 十一、2026-11-28 全量克隆同步轮判决（上游 5 提交 + 16 来源复检）

> 距 11-18 全量 10 天（期间 11-23/24/25 只追上游+BiliPai+kelivo）。fetch：github 来源 SSH（`ssh-fresh/*`），镜像仓走 origin，Miffan/agentd 走 gh api。**SillyTavern 本地 fork `Fantasycvh/SillyTavern` 已被作者删除**，改跟踪上游 staging（锚点 merge-base 核验通过）——教训：fork 源要在台账记上游正主，fork 生命周期不可控。总评：**吸收 0 / 候选 6（P2×1 + P3×5）/ 已有等价 ~10 / 销账 ~7 / 判据记账 ~30 / 不适用其余**。逐条见 [upstream-analysis 11-28 节](../planning/upstream-analysis.md)。

本轮两件最有价值：**悬浮球 dropShadow 阴影缓存 OOM 是本仓在场活 bug**（P2，上游逐字同构可移植）；**KB 嵌入模型切换静默错检是本仓数据正确性缺口**（P3，PurrCat 判据实锤同病）。已有等价面收获大：中途落库（本仓 2s 流式检查点强于上游 30s 工具边界）、loopback DNS rebinding 防护（WebRequestSecurity 已覆盖）、连接测试模型覆写、DB 原子升级、`#` 文件名导入。

### 11.1 本轮候选池（按优先级）

1. **悬浮球 dropShadow 缓存 OOM**（P2，在场活 bug，~半天）：上游 `b2b4eca6a`，本仓 `ChatFloatingContent.kt:160` 全仓唯一站点，逐字移植。
2. **KB 嵌入模型切换重建提示**（P3，~1 天）：PurrCat `5ca56af`/`fece8f7` 判据，本仓 `updateKnowledgeBase` 无过期标记无重建信号。
3. **workspace_shell description 参数**（P3，~半天）：上游 `55a0631fe`，审批可见性判据（标题换 description 后命令必须进摘要）。
4. **ANCHOR_START 末节点最小高度补白**（P3，~半天）：上游 `2afc907d2` 判据，短回复锚顶能力。
5. ~~workspace 会话文件变更摘要卡片~~ → **销账（已有等价）**：本仓 `EditedFilesList`（ChatMessage.kt:381）已覆盖工具调用聚合的芯片+展开+导出/分享详情形态；NMoi 超出部分仅 shell 侧扫描器归属，观察级。**11-28 初判「本仓无变更聚合展示」系漏检，勘误**。
6. **终端键盘重唤起+复制粘贴对照排查**（P3）：dsh-Go `a99b5e19`，先核对本仓是否同病。

### 11.2 本轮销账

- 上游 11-18 候选 2「快速入门页」→ `c08d72003` 上游自己撤了聊天页入口，销账。
- #2375/#2376/#2377/#2379 四项待复核 + `1fb091529` 连接测试 → 全部清完（等价/免疫/不适用，明细见 upstream-analysis 11-28 节）。

### 11.2.1 当日落地（2026-11-28，用户拍板「分批实现」，四批本地提交未推送）

候选 1/2/3/4 已实施：`4f7e810a28`（悬浮球 OOM）+ `81a8c7ed5e`（KB 嵌入变更作废）+ `8dc022d4b8`（shell description）+ `b6273c3d16`（锚定补白）；候选 5 落地核查已有等价销账。全模块 compile + app 单测绿；UI 类待真机验证。明细见 [upstream-analysis 11-28 节](../planning/upstream-analysis.md) 落地记录。

### 11.3 本轮判据记账（进 §二 口径的增量）

- **逐帧变形 Shape 不得走 `Modifier.dropShadow`**——ShadowContext 缓存按 Shape 只增不减，变形轮廓必须直接构造 `DropShadowPainter` 画完即弃（上游 `b2b4eca6a`，OOM 实锤）。
- **末节点最小高度补白**：锚定置顶类滚动必须处理「尾部内容不足一屏」钳制，加载行并入末条 item（上游 `2afc907d2`）。
- **嵌入模型与向量空间绑定**：模型可切换的向量索引必须带模型指纹，切换即标记过期+提示重建（PurrCat `5ca56af`/`fece8f7`）。
- **标题抽象出指令后，原信息必须降级到摘要**而非消失——审批/确认场景的可见性守恒（上游 `55a0631fe`）。
- **校验错误不拆散 tool-call 批次**（SDK `3f1ddad8f`，#2317 拦截族同域）。
- **锁不 settle 要有释放路径**（ST `ada8c4958` save lock / BC `ae9cfcb0d5` egress pin deadlock，互证两案）。
- **滑动期间请求高刷新率/帧率投真实输出面**（NMoi D360 + BiliPai `217c33726`，三源互证含 11-24 BiliPai 判据）。
- **图片解码缓存按内存压力释放、离开预览放掉整图解码**（dsh-Go `3fa1a5e3`）。
- **空检索返回最近缓存条目而非空手**（PurrCat `a277d2e`，诚实空态族反向：空≠零信息）。
- **回归修复的适用范围按开关收窄**（BC `571426984c`，regression-conservative scoping）。
- **删除差异要 occurrence-aware，不产生幽灵**（BC `7904d44c05`，节点差集钩子同族）。

## 十二、2026-12-05 新增来源 #19 L3Hub 全量面评估（只评不施）

> 对象：`AndyerNotFound/L3Hub-RikkaHub-Fork-WFadnf`（独立克隆 `<work>\projects\L3Hub-RikkaHub-Fork-WFadnf`，HEAD `594e33367`，2026-12-02）。范围：`e5f7e196..594e33367` 增量 764 提交 + 全部功能域；子代理线沿用 [design-agent-task-runtime §二](../design/in-progress/design-agent-task-runtime.md) 的 11-02 决议（只学投递协议，已落地，不变）。证据级别：文档全量（FORK.md 1736 行 + fork-features.md 906 行）+ **候选项逐一回 HEAD 源码** + 本仓 grep / 读文件取证；未合并的约 40 条分支未评，未装机。明细见 [l3hub.md](../references/other-projects/l3hub.md)。

总评：**候选 14（P2×2 + P3×12）/ 已有等价 10 类 / 不跟 9 类 / 判据 10 / 负面样本 6**。

### 12.1 候选池（按建议顺序，均未实施、待拍板）

> **2026-12-05 落地回写**：第 1/2/3/4/5 项、第 6 项的「轮中引导 / 截断超窗压缩重试 / 路径掩盖」、第 7 项的 `list_agents` / 应用锁 / UI 缩放 / 设置字段守卫 / Sheet 统一退场均已落地（`2defc143d1`、`80a7bf684b`、`c700abf3d4`、`77a460298c`、`e8724fb8db`、`b21e2fe7f1`、`101ea9cad1`）；**未做只剩联网隔离 seccomp**（产品决定）。下文保留评估当时的原始候选描述。
>
> **2026-12-31 晚补记销账**：第 3 项左半「SSH 凭据解不开时清理」（后续挂账代号「L3Hub #10 SSH 凭据清理」，12-05 回写仅覆盖了右半 SSH 写工具）已由 `a67a95c89e`（12-25）落地——新增 `SshCredentialSanitizer.dropUnreadable` 剔除当前设备 Keystore 解不开的 SSH 密文并标记需重输，接入备份恢复链与 `WorkspaceSshEditorPage` 引导。至此 L3Hub 首轮 SSH 凭据挂账关闭；联网隔离 seccomp 仍为产品决定未做。

1. **多态列表逐条宽容解码**（P2，~2–3 小时）：fork `SettingsFields.kt:82 decodeListLenient` + `SettingsLenientDecodeTest`；本仓 `PreferencesStore.kt:776` 整体解码，一条未知提供商 `type` 即整份设置解码失败、启动卡死。只取逐条解码，「失败退回默认值」不跟。
2. **Shell 命令分档免审批**（P2，~0.5–1 天）：fork `WorkspaceCommandPolicy`（167 行纯函数 + 单测）READ_ONLY 免审批 / DANGEROUS 强制确认 / 不确定一律审批；本仓只有布尔覆盖（`WorkspaceTools.kt:109`）。同时关掉 NMoi ③「命令内容级判定」与 PurrCat blocked-first 两条旧挂账的放行半边。
3. **SSH 凭据解不开时清理**（P3，~2–3 小时）→ **SSH 写工具 + 后台命令**（P3，~1–2 天；本仓 `Workspace.kt:33-42` 两位为 false，后端 `writeText` 已有）。
4. **工作区拦截命令规则**（glob/regex，P3，~0.5 天）。
5. **ProviderGuard 请求调度**（RPM/TPM/时间窗/定时锁定，P3）→ **费用估算 + 余额预警**（P3）。
6. 需拍板：**轮中引导**（合成工具调用注入，P3）、**截断被上下文挤占→压缩重试一次**（P3，先确认真实样本）、**工作区路径掩盖 `~/`**（P3）、**联网隔离 seccomp**（P3，产品决定）。
7. 小件：设置字段守卫测试（轻量版）、Sheet 统一退场、`list_agents`、应用内语言 / 应用锁 / 界面缩放 / 显示模式。

### 12.2 对照件（不是候选）

- **权限三档**：已落地并归档于 `design/completed/` 的 `design-session-permission-modes.md`（会话级 PLAN/GUARDED/FULL）可对照 fork 已上线的两层实现（助手级 `ExecutionPermission` + 工作区级每工具 `WorkspaceToolMode`）：FULL 不重新启用被关闭的工具；未知值解码为 DISABLED；三态复用 `tool_approvals` 列不升 DB。
- **备份互通**：fork 的原版兼容导出把库降到原版版本号；本仓 DB 85 对上游差距更大，只列观察。

### 12.3 本轮修正的既有结论

- 11-28 轮把「workspace 变更卡片」判为已有等价（本仓 `EditedFilesList`）——fork 自己在 11-23 把这张卡片连同撤销功能删了（`6a5b08a1d`）。本仓判定不变，但记一笔：同题实现方已放弃。
- 「恢复备份改写附件路径」初看像头号缺口（`resolveInFilesDir` 越界返回 null），回恢复链路核实后是**已有等价**（`LegacyBackupConverter.pathRewrites`）——再次印证「0 命中不等于缺口，先查换名实现」。

### 12.4 判据记账（进 §二 口径的增量）

- 权限放行不等于重新启用：全自动档只跳过审批，关闭项保持关闭；未知枚举值落到最严一档。
- 不确定即审批；危险项不受用户免审批设置影响。
- 合成载体不注册成真工具（声明了反而诱导调用）；短 id 规避 provider 长度上限；同一条消息里 id 不得重复。
- 隔离设施失败关闭：装不上、自检不过就拒绝启动。
- 未知数据不得判死刑：多态列表逐条解码。
- 合并恢复只动用户维护的集合；水位回退 2 秒宁多勿漏；同设备中转不压缩。
- 官方实现优先于自写（11-24 删自写按压形变插值，M3 对 `CornerBasedShape` 本就会做）。

### 12.5 负面样本与方法论教训

- UI 框架两周四换（Miuix → ImageToolbox → Kelivo 规格层 → SaltUI + Decompose）后「以上游为底本收口」回滚；文件行数闸门加入 CI 三天后移除（无提交说明）；本地推理提供商、本轮改动卡片加了又删；「修编译失败」提交密集。
- **文档先行 + 本机不编译的仓库，评估必须逐条回 HEAD 源码**：本轮又抓到一处漂移（FORK.md 11-16 的 `AnimatedModalBottomSheet` / `SheetMotion.kt` 已被 SaltUI 迁移替换，HEAD 无此文件）。
- 提交信息是 GBK 双重编码时，`git log` 直接读是乱码，用 `.encode('gbk').decode('utf-8')` 转码；`cut -c` 会截坏多字节字符导致整段输出被按 GBK 解码成乱码，截断用 awk `substr`。
- 上游提示：fork 12-02 合并的上游 3.3.3（`17739023e`）超出本仓同步点 `c08d72003` 共 12 个提交，需另起上游同步轮。

## 十三、2026-12-06 新增来源 #20 Eta 首轮评估（只评不施）

> 对象：`Mangi-11/Eta`（独立克隆 `<work>\projects\Eta`，HEAD `33be0314b`，2026-11-28，GPL-3.0；579 提交 / 1010 个 `.kt`）。范围：全量面首轮。证据级别：**文档全量**（`AGENT_RUNTIME.md` 86 KB、`TECHNICAL.md` 53 KB、`WHY_ETA.md`）+ `agent/` 目录抽样核对本文引用到的文件；**未装机、未运行**，运行期行为不背书。明细见 [eta.md](../references/other-projects/eta.md)。

总评：**候选 5（P2×3 + P2/P3×1 + P3×1）/ 设计参照 8 组 / 已有等价 20 类 / 不跟 8 类 / 判据 8 条**。产品轴相反（系统助手 + 设备 Agent vs 聊天工作台），可借的全部落在运行时纪律。

### 13.1 候选池（评估快照；实施状态见下方 12-31 回写，5 项中仅 #3 仍开）

> **2026-12-31 晚落地回写（回源码与提交核实）**：#1 中断补桩**请求侧已有等价**（`ToolResultBalancingTransformer` `506f869012` 合成 `do not re-run it automatically, ask the user first` 结果，差异仅在持久化落库）；#2 签名回合禁压缩**已落地 `9db3cceffb`**（加固 `7572e79410`）；**#3 敏感工具身份级瞬态化仍未实施（唯一仍开项，需拍板）**；#4 单闹钟调度**已落地 `a6ab803625`**（全局单 PendingIntent 最近到期点覆盖重排）；#5 关闭思考剥离覆盖键**已落地 `997066840d`**（`stripReasoningOverrides` + `CustomBodyReasoningStripTest`）。

1. **中断工具批次补桩**（P2，~半天，纯逻辑）：`model/AgentToolBatchRecovery.kt` 扫描 transcript，给「有 `tool_calls`、无对应 tool 结果」的调用补 `{ok:false, code:"TOOL_INTERRUPTED", 不要自动重放}`；本仓 `AgentRunReconciler` 只把 run 标 `INTERRUPTED`，会话里留断口。与 `ToolResultBalancingTransformer`（配平）不重叠。
2. **签名工具回合禁止压缩**（P2，~2–3 小时，纯逻辑）：`model/SignedToolContext.kt` + `AgentContextSession.compact()`——Anthropic/Gemini 签名未回传时自动压缩跳过、强制压缩抛 `*_THINKING_CONTEXT_LOCKED`；本仓现有守卫只保 tool call↔result 配对，不含签名时序。
3. **敏感工具身份级瞬态化**（P2，~1 天）：`model/AgentSensitiveToolPolicy.kt` 按工具名（含全部 `mcp_*`、个人数据检索、`memory_*`）声明原始参数/结果不入持久会话；本仓 `Redactor.kt` 是内容正则，只作用于压缩 prompt 与导出，落库不脱敏。与已实施的脱敏管线（#21）互补。
4. **AlarmManager 单闹钟调度**（P2/P3，~半天，视产品需求）：`scheduler/ScheduledTaskAlarmScheduler.kt` 只向系统注册最近一个到期点（避免多任务抢 Doze 配额，实测 Android 17 `allow_while_idle_quota=72/h`），精确权限缺失时降级；本仓 WorkManager 下限 15 分钟，分钟级 / 整点 cron 不可达。
5. **关闭思考后剥离 custom body 覆盖键**（P3，~2 小时）：`runtime/AgentRuntimePolicy.kt` 的 `stripThinkingOverrides` 递归清 `thinking/reasoning_*`；本仓有自定义 body 能力，无对应清理。入口权限裁决那半边（只能缩小不能授权）本仓单进程不适用。

### 13.2 设计参照（不是候选）

- **执行租约 / 停止队列**：`ExecutionLeaseRegistry` 通知停止只消费自己登记的任务、不接管 Root daemon；`ExecutionStopQueue` 服务销毁只封闭新提交、已接纳的停止回调必须执行完。对照本仓 `TaskCenter`：状态机已有，缺归属隔离层。
- **出站 tool_call ID 修复**：`ChatToolCallHistory` 只在请求副本修完整无歧义批次，歧义保持原样、不回写历史。核对本仓 `ToolCallCompat` 边界是否同样保守。
- **MCP 目录冻结**：每 run 冻结启用目录与 Bearer Token；游标不透明、重复即止；2048 工具 / 64 页 / 200 万字符预算 + 截断原因显式化。
- **压缩快照三量对账**：`AgentContextSnapshot` 的 `coveredUserTurns / consumedUserTurns / consumedTranscriptMessages`；快照先落盘成功才替换内存上下文，失败回滚。
- **摘要复用主调查前缀**：摘要沿主轮次系统约束 / 工具目录 / sessionId，`tool_choice=none` 禁工具；Anthropic 保持原 `tool_choice` 以免缓存失效。
- **GUI 控制权协调器**：`GuiControlCoordinator` FIFO + 取得后再查权限 + 用户暂停 = 整机交还且不自动恢复 + 控制权变化使旧观察失效。
- **终端三入口分层**：run 内 / 跨回复 job / 跨 run daemon；后台命令不占 run 回收范围，完成通知不带原始命令与日志。
- **Skills 安装恢复日志**：`SkillRecoveryJournal` 三段记录（备份完成 → 新目标提交 → 注册表快照），异常后下次变更前恢复；冲突替换绑定 repo+commit+path 可精确重试。

### 13.3 判据记账（进 §二 口径的增量）

- **执行状态未知必须显式声明**：中断的工具调用补「未知 / 先核实 / 不要自动重放」，不能静默丢弃也不能装作成功。
- **签名绑定的上下文在回传前不可改写**：压缩、目录刷新都算改写；强制压缩应明确报错而非降级。
- **敏感数据按工具身份默认不入库**，内容正则只能作兜底；两者是正交的两层。
- **多任务共享系统唤醒配额时，只注册最近一个到期点**（Doze 配额是全局稀缺资源，不是每任务一份）。
- **能力未知 ≠ 不支持**：Root 探测要区分「检测中 / 未知 / 无 su / 未确认 / 拒绝 / 超时 / 已授权」，不能把默认值解释成缺失。
- **失败尝试不提交 assistant history，也不执行其中的工具调用**；重试预算按回合重置，非暂时性失败不重试。
- **入口请求只能缩小权限，不能授权**；运行时每轮重读开关。
- **工具参数校验放在执行边界**，不做客户端 JSON Schema 预检；未使用的额外字段不应让整次调用失败（与本仓宽松修复方向一致）。

### 13.4 方法论教训（正面样本）

- **一不变量一测试**：180 个测试文件对约 200 个源文件，测试名即契约名（`ExecutionLeaseRegistryTest`、`AgentToolBatchRecovery` 配套、`TerminalExecutionContextTest`、`AgentSensitiveTranscriptTest`）。这是本轮最该抄的形状。
- **0.3–2 KB 的边界契约文件**：`ToolExecutionDecision.kt`（257 B）、`ObservationReferencePolicy.kt`（479 B）、`SignedToolContext.kt`（1.3 KB）、`AgentToolBatchRecovery.kt`（1.5 KB）。与 §十二 L3Hub 的「小件回滚」相反，它是**先定契约再长实现**的稳定形态。
- **文档与代码同步密度高**：`AGENT_RUNTIME.md` 86 KB 覆盖到「哪个失败码对应哪个恢复动作」；本轮抽样未发现漂移（与 L3Hub 文档漂移形成对照）。

## 十四、2026-12-06 全量克隆同步轮判决（20 来源复检）

> 范围：`<work>\projects` 本地克隆逐仓 `git fetch`（`-c http.proxy=` 直连）。计数一律取 `HEAD..<remote>` 的 **`--no-merges`** 值；大数字先看 merge-base（见 14.5）。证据级别：本轮为**标题级 + 分桶**，未逐条读 diff；因此候选一律 P3，落地前须回源码。

### 14.1 各源同步点与增量

| 来源 | 同步点 | 非合并新增 | 结论 |
|---|---|---|---|
| 上游 RikkaHub | `upstream/master` `8dd1d5824`（12-05） | **9**（`496c6311d3` 之后；`master..upstream/master` 的 204 是 fork 累计差异） | 已在 12-06 同步轮逐条评估：已落地 5（Kimi + 四修复）/ 等价 2 / 候选 1（Thinking Machines 图标，按用户要求跳过）/ 待对照 1，见 [upstream-analysis](../planning/upstream-analysis.md) |
| rikkahub-agent | `a88f5854b`（09-24） | 0 | 零新增（锚点） |
| SoLab | `72d28b1`（09-12） | 0 | 零新增（锚点） |
| Yuihub | `08825f5a`（10-26） | 0 | 零新增（锚点） |
| SillyTavern | `06bde939f`（09-14） | 未复检 | fetch 返回 `Repository not found`，需修 remote 或确认迁移 |
| senera | `614b1117`（11-02） | 0 | 零新增（锚点） |
| 华灯 | `origin/huadeng` `e5006f36c`（11-26） | 0（远端停在 11-26，上轮 11-28 已覆盖） | 本地分支停在旧历史 `a9b95d45c`（10-14），**需重建本地分支**；候选 0 |
| agentd | `eb554bf`（10-14） | 0 | 零新增（锚点） |
| bigeye | `4f4c0cf`（11-09） | 1 | 该提交已在 11-10 轮补评，无新料 |
| billion-context | `2e2b30a84`（12-05） | 160（feat 4 / fix 52） | 压缩中间件持续修 bug（index/VACUUM、envelope gate、fold 触发），**无新机制**；「单 checkpoint 替换式是结构性反模式」结论不变 |
| archify | `a6bc02e15`（12-05） | 7 | 官网/SEO/skill manifest，域外，候选 0 |
| NMoi | `f78719b`（12-06） | 60（feat 16 / fix 16） | 消息分叉/搜索/MCP 探活与 stdio 超时；多为本仓已有，候选 0、判据 1 |
| BiliPai | `e72b28feb`（12-06） | 411（feat 113 / fix 167） | 播放/液态玻璃/状态栏微调；候选 1（P3） |
| Miffan | `6d83ccfdf`（12-04） | 2（11-29 起） | IM 实时步骤进度/可恢复回合/后台保活；本仓任务三件套已有等价 |
| dsh-Go | `97f76d7c5`（12-06） | **3907** | 含主链重建 + phone batch 1–8；产品分叉加速、域外，结论不变 |
| OpenHands | `3f6610afca`（12-05） | 212 | 自动化多选/secrets/MCP 会话中增改/会话按 tag 分组；候选 0，一条设计参照 |
| software-agent-sdk | `c841dec02`（12-05） | 163 | 判据 3 条（见 14.3） |
| Cuplivo | `6ae01cfbd`（11-28） | 116 | 子会话/内联配图/远程 DSH 助手；已有等价或域外，候选 0 |
| Kelivo | `b5c1e85ad`（12-05） | 243（feat 77 / fix 147） | 候选 2（P3）；其余为收藏/记忆/IME/备份修复 |
| L3Hub | `594e33367`（12-02） | 0 | 零新增（锚点） |
| Eta | `33be0314b`（11-28） | 0 | 零新增（锚点，同日首评） |

**总评：吸收 0 / 新候选 5（均 P3）/ 判据 4 / 已有等价 ~10 / 零新增 7 源 / 未复检 1 源（SillyTavern）。**

### 14.2 候选池（P3，标题级证据，落地前回源码）

> **2026-12-31 晚核对**：#1 会话代理字符容错**已落地 `f232a63ed3`**（`SurrogateUtils` 编码清洗 + `decodeSqliteJson` 有界无歧义修复，会话解码已接入）；#2 Google 目录缺字段防御**已有等价**（`ModelCatalog.kt:212` `supportedGenerationMethods` 缺失时 `.orEmpty()` 不抛异常）。#3 状态栏回顶、#4 热力图按天筛选、#5 LaTeX 装饰表格源码核实仍未做，维持 P3 观察不列当前活跃候选。

1. **会话代理字符解码容错**：上游 `fix(db)`「落单代理字符导致会话打不开」——坏 UTF-16 代理项让整条会话反序列化失败。本仓会话解码是否有同族兜底待核；建议按「逐条宽容解码」思路只跳过坏字段，不丢整条会话（与 L3Hub #2 同族，可合并立项）。
2. **Google 模型目录缺字段防御**：上游 `fix(google)`「模型列表缺少 `supportedGenerationMethods` 时崩溃」。本仓 `GoogleProvider` 解析远端目录时可对照，缺字段降级为空能力而不是抛异常。
3. **状态栏回顶按前台页面接入**（BiliPai）：小米状态栏点击回顶按当前页面分派，而不是全局 toast/滚动。本仓 `GlassTopBarScaffold` 体系可对照，属 UI 细节，P3。
4. **用量热力图按天筛选**（Kelivo）：统计页热力图点选某天 → 过滤该天用量明细。本仓 `UsageRecorder` / 统计页数据面现成，缺交互。
5. **LaTeX 装饰表格 / 盒子渲染**（Kelivo）：带样式（合并单元格、边框、着色）的 LaTeX 表格与盒子。本仓 `bettertext-markdown` 的 LaTeX 渲染可对照，工作量在解析与排版，P3。

### 14.3 判据记账（进 §二 口径的增量）

- **压缩不得执行「等待确认」的动作**（SDK `#7161`）：condense 时若有 awaiting confirmation 的 action，跳过而不是替用户确认。
- **校验错误必须保留工具批次配对**（SDK `#7092`）：参数校验失败也要写回结构化错误结果，不能只丢调用留下孤立 `tool_calls`（与 Eta 的 `TOOL_INTERRUPTED` 同族）。
- **pause 落在 run 启动期必须保留**（SDK `#6849`）：启动与暂停竞争时，暂停意图不能被启动流程覆盖。
- **stdio 子进程 stderr 读取必须封顶**（NMoi D508/D509）：孙进程持有写端时读会一直等；本仓 MCP 走 HTTP/SSE 无此路径，记判据备用。

### 14.4 本轮落地回写

- **Kimi 搜索 provider（上游 `8dd1d5824`）已移植**：新增 `KimiSearchService`（`tools/search_pro` + `tools/fetch`、sites/time_window 映射、chunk 按 score 取正文、双 base URL）、`SearchServiceOptions.KimiOptions`、设置页编辑器（baseUrl 走 `rememberPersistedTextFieldState` 单向写）、4 个单测；本仓额外补齐 `getService` / `TYPES` / `withEnabled` / `withNextKey` 四处穷尽分支与多 key 语义。`:search` 单测与 `:app:compileDebugKotlin` 均通过。记账见 [peer-apps-benchmark §三 #26](peer-apps-benchmark.md)。模型侧（K2/K2.5/K2.6/K3 与 thinking 开关）本仓此前已覆盖，无需改动。

### 14.5 异常与方法论

- **大数字先看 merge-base**：华灯 4471 与 dsh-Go 3907 都是**历史重建**的表现，不是真实增量；本地分支不在新历史链上时必须先重建，否则所有比较无意义。
- **remote 会失效**：SillyTavern 的 GitHub 仓库返回 `Repository not found`，需确认为改名/转私有；在此之前该源标「未复检」，不写「零新增」。
- **零新增必须报锚点**：本轮 7 源均给出 commit 与日期，便于下轮核对是否真的没动。
- 各应用文件本轮**未逐篇追加增量节**，明细以本节为唯一口径（避免与 §十三 重复；下轮若某项进入实施再回写对应文件）。

## 十五、2026-12-12 全量克隆同步轮判决（23 克隆复检）

> 范围：`<work>\projects` 本地克隆逐仓就地 `git fetch`（`-c http.proxy=` 直连，全部一次通过）。计数取「旧锚点..<新 tip>」的总数，括号内是 `--no-merges` 值。证据级别分三档：L3Hub、华灯、Eta、NMoi 的相关提交读了 diff 或回本仓代码逐处核对；Cuplivo、Kelivo、SDK、dsh-Go、billion-context、BiliPai 为提交说明级；OpenHands、archify、SillyTavern 为标题级。上游 9 提交与 issues #2441–#2450 的逐条判定在 [upstream-analysis「2026-12-12 同步」](../planning/upstream-analysis.md)，本节不重复。本轮**只评不施**。

### 15.1 各源同步点与增量

| 来源 | 旧锚点 → 新 tip | 新增 | 结论 |
|---|---|---|---|
| 上游 RikkaHub | `619fe7c753` → `077924ae2c`（12-12） | 9 | 见 upstream-analysis 12-12 节：候选 4（P3）+ 需拍板 2 |
| L3Hub | `6253db9691` → `97dcb20b58`（12-10） | 74（72） | 含合并上游 3.3.4。候选 2（P3）；已有等价 7；负面样本 2 |
| 华灯 | `origin/huadeng` `e5006f36c` → `dc7d2ea2c`（12-12） | 5 | 合入上游 3.3.x 修复；逐项核对本仓都已有，候选 0 |
| Eta | `33be0314b1` → `3dc41f20b5`（12-11） | 33（30） | 候选 1（P3）；对照件 1；首轮候选 #22–#25 仍未动 |
| Cuplivo | 锚点失效 → `54df9e1866`（12-11） | 12-07 起 16 | 判据 3；负面样本 1；候选 0 |
| Kelivo | `956625953f` → `5275d06601`（12-11） | 9 | 观察 2；候选 0 |
| NMoi | `c39b0b0` → `9618fdf449`（12-12） | 55 | 判据 2；观察 3；候选 0 |
| SillyTavern | `staging` `c96a1d0c6a` → `1bcdeee8f1`（12-11） | 2（1） | #6323 客户端命名，不适用 |
| software-agent-sdk | `b2c30a3fb9` → `09115bcf24`（12-12） | 27 | 判据 2 |
| OpenHands | `576b3c77e1` → `81aeb84a75`（12-12） | 63 | Web 端、依赖、GitLab、自动化，不适用 |
| billion-context | `9e0e7afc21` → `935d3ae325`（12-10） | 87（75） | egress 默认开、server-issued identity；压缩结论不变 |
| BiliPai | `e73e989ef2` → `bc7031e1aa`（12-12） | 43（39） | 判据 1 |
| archify | `f128173388` → `e49d268e89`（12-12） | 14（11） | 官网与赞助商文档，不适用 |
| dsh-Go | `b8efca8311` → `5f8d072ea3`（12-12） | 78 | 判据 1；观察 2（proot 版本、精简模式与防投毒提示页） |
| 零新增 10 源 | 见 15.6 | 0 | — |

**总评：评估时吸收 0（当日拍板后落地 2，未提交）/ 新候选 3（均 P3，1 条暂缓）/ 判据 16 / 已有等价 14 / 零新增 10 源 / 锚点失效 1 源（Cuplivo，已按日期口径重建）。**

### 15.2 候选池（P3，落地前回源码；12-12 当日 1、2 已落地，3 暂缓）

1. **重复或复用的 `tool_call_id` 合并串扰**（L3Hub `341e077c5`，约 1 小时，需真实样本）。本仓 [Message.kt:169-181](../../ai/src/main/java/app/androidrik/ai/ui/Message.kt#L169) 按 id 找到已有 Tool 分片就 `merge`，[UIMessagePart.kt:208-229](../../ai/src/main/java/app/androidrik/ai/ui/UIMessagePart.kt#L208) 的 `merge` 把 `toolName` / `input` / `output` 直接拼接。L3Hub 新增 `requireProtocolToolCallId`、`requireUniqueToolCallIds`（唯一性覆盖整条消息，因为多轮调用共享一条 UI 消息）、流内「一个下文索引对一个协议 ID」的 `ChatCompletionsToolCallIds`，本地更新改按 `(messageId, partIndex)` 定位（`updateToolAt`），身份错误不带协议 ID、参数或输出。本仓兼容优先（[ChatCompletionsStreamDecoder.kt:252](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsStreamDecoder.kt#L252) 空 id 续接上一个工具），两种路线要先选。**已落地（12-12 当日，`14ef95ce4b` ai 模块 + `46a4f79ae3` app 模块）**：选了兼容优先的一侧——已执行的同 id 分片视为定稿，新调用另起一条，按 id 改写时只动尚未执行的那一条；没有引入 `requireUniqueToolCallIds`。文件与验证见 upstream-analysis 12-12「落地回写」。
2. **`BackupForegroundService` 的裸 `stopSelf()`**（Eta `da635d42`，约 10 行）。[BackupForegroundService.kt:98](../../app/src/main/java/app/androidrik/rikkahub/service/BackupForegroundService.kt#L98) / `:120` / `:130`。Eta 的说明：「启动请求可能在其他线程发出，服务退出前台后若已收到新的 startForegroundService，无条件 stopSelf 会在其调用 startForeground 之前销毁服务，触发 ForegroundServiceDidNotStartInTimeException」。本仓其余三个前台服务已是 `stopSelf(startId)`，`KeepAliveService.kt:111-122` 的注释写的正是同一条契约。**已落地（12-12 当日，`72bcc2ee1b`）**：三处都改完，待真机。
3. **任务清单回执瘦身**（L3Hub `5c3b6e339`，约半天）。L3Hub：工具移到 `tools/local`、由助手「本地工具」开关控制；回执固定 Succeed、不回传清单；`{content}` 新增、`{index, status}` 更新；提醒只含当前任务一行；清单改为追加独立的合成 user 消息（已有消息一字节不动）；规则抽成纯函数 `TodoListUpdate`，27 条用例。本仓 [TodoTools.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/local/TodoTools.kt) 已在 `tools/local`、提醒已是尾部合成消息，差的是回执与参数的 token 量；`next` 指引是治「建完清单不复更」的手段（Yuihub `ab107549`），要换成「当前任务一行」等价物再删。**暂缓（用户 12-12 拍板）。**

### 15.3 已有等价（勿立项）

- **L3Hub 后台结果收件箱**（`fa27af797`，把后台 shell 与子代理结果标记进会话收件箱、下次请求前注入）→ 本仓 [WorkspaceNoticeInbox.kt](../../app/src/main/java/app/androidrik/rikkahub/service/WorkspaceNoticeInbox.kt)，且是持久化的。
- **L3Hub `ToolOutbox`**（全局 FIFO 准入、只读并发、独占写；等待中的工具不占位）→ 本仓 [ToolResourceCoordinator.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/ToolResourceCoordinator.kt)，按 `ToolResourceAccess` 冲突关系准入，文件 IO 与等待不持锁。
- **L3Hub `result_selector`**（每次调用可选 `json_pointer` / `line_range` / `line_match` 窄化模型可见结果，全量留在本地历史）→ 本仓是另一种形态：`.tasks/` 落盘 + 8KB 尾部 + `ReadFile` 翻页 + `ToolOutputCompressor`，能力覆盖。
- **L3Hub 环境探针免审批**（`e2cee288f`：`date` / `whoami` / `id` / `uname` / `hostname` / `seq` 只读，`date -s` 与 `hostname <name>` 仍要审批）→ 本仓 [ShellCommandApproval.kt:100-101](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ShellCommandApproval.kt#L100) 与 `:233` 同语义。
- **L3Hub 后台回执带任务句柄**（`9c87c4eb7`）→ 本仓 [WorkspaceTools.kt:952](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/WorkspaceTools.kt#L952) 回执里有 `taskId`。
- **L3Hub「清单不并入最后一条真实 user 消息」** → 本仓 [PromptAssembly.kt:408](../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt#L408)。
- **L3Hub「停止掩盖 shell 自身输出」**（`7e9aa04b0`：它的 `~` 指工作区而 shell 的 `~` 是 HOME，`ls` 后 `cat ~/b` 必 ENOENT）→ 不同构。本仓 [WorkspacePathMasker.kt:13-17](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/WorkspacePathMasker.kt#L13) 的 `~` 就是 shell 的真实 HOME（PRoot `/root` 或 SSH `$HOME`），语义一致；宿主机私有前缀折叠为 `/workspace`。未真机复核。
- **Eta 局域网地址排除移动数据网卡并定时刷新**（`6dd8b1d5`）→ 本仓 [LanPairingService.kt:168-172](../../app/src/main/java/app/androidrik/rikkahub/data/sync/lan/LanPairingService.kt#L168) `findPrivateAddress()` 用接口名允许列表，本来就排除 `rmnet`；配对与同步是按需会话，不是常驻服务，不需要定时刷新。
- **Eta `press_key` 先校验按键名**（`4f3f188b`）→ 本仓 `pressKey(key: PhoneKey)` 是枚举入参，无效值在参数层就被拒。
- **Cuplivo 群聊 MCP 属主校验**（`95b3b33a9`：群话题没有属主，权限令牌却取自发言者，每个成员的调用都抛 `context_changed`）→ 不同构。本仓 [GroupMcpTools.kt:17-22](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/GroupMcpTools.kt#L17) 是「群授权 ∩ 成员授权」，调用时与发请求前各按实时配置复核一次。
- **华灯合入的上游修复**（`dc7d2ea2c`）→ 逐项核对：ASR 录音常亮（[ChatInputActionRow.kt:255-257](../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInputActionRow.kt#L255)）、安全模式超大字段扫描（[SafeModeActivity.kt:212](../../app/src/main/java/app/androidrik/rikkahub/ui/activity/SafeModeActivity.kt#L212)）、通知权限卡（[PermissionTypes.kt:72](../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/permission/PermissionTypes.kt#L72)）、Markdown 导出带每条消息时间（[ExportMarkdown.kt:59-66](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportMarkdown.kt#L59)）、技能按目录删除（[SkillDirectoryScan.kt:107](../../app/src/main/java/app/androidrik/rikkahub/data/files/SkillDirectoryScan.kt#L107)）。
- **NMoi `reasoning_content` 回传规则**（`2eddde2`，12-10 官方端点实测：末条是 assistant 或 tool 时缺字段就 400，空串可接受，不带 tools 或思考关闭时不检查）→ 本仓 [ToolReasoningBackfill.kt](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ToolReasoningBackfill.kt) 在 10 月已实测同一报错，口径更宽（思考模式下每条 assistant 都补）。
- **NMoi 文本协议收尾那一轮不认正文里的工具标记**（`794b74e`，否则再跑一轮工具永远收不了尾）→ 本仓 [GenerationHandler.kt:1087](../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationHandler.kt#L1087) 用 `toolsInternal.isNotEmpty()` 闸住，DSML 兜底只在带工具的步骤生效。
- **NMoi 附件按会话落盘**（`b121780`：已有会话的待发附件在进程被杀时整个丢掉）→ 按 12-05 台账，本仓 `ChatDraftStore` 的草稿带附件；本轮未重新核实。

### 15.4 判据记账（进 §二 口径的增量）

- **协议 ID 不是本地地址**（L3Hub `341e077c5`）：工具调用 ID 要校验非空与整条消息内唯一；本地状态更新按位置定位，不拿外部 ID 去匹配可能过期的消息。本仓 12-12 落地时没有引入唯一性校验（兼容优先，同 id 的后续调用另起一条），取的是后半句的精神：按 id 改写只动尚未执行的那一条，已执行的分片不再被外部 ID 命中。
- **结果选择器失败、未命中、非法时不得回退成未过滤全文**（L3Hub `14601b8cd`）。
- **前台服务一律按 startId 停**（Eta `da635d42`）：有更新的启动在排队时让位，由随后的 `onStartCommand` 重新进前台。
- **对外暴露设备工具的安全基线**（Eta `39f42ca2`）：校验 Origin / Host 与 Bearer，认证失败按来源限速，局域网模式只接受私有网段；敏感分级每次调用在手机通知里确认，无通知权限一律拦截；对外调用与自身任务共享同一份操作权，空闲自动释放。
- **主子会话请求前缀对齐以复用 KV Cache**（Eta `c623e39e`）：子会话用 fork 前缀派生加语义化命名，不改写历史。
- **一次性决策工具调用即终止请求**（Cuplivo `8002940e7`）：处理函数抛私有哨兵，循环不再多付一轮 completion；未知工具名照常继续。
- **权限令牌与检查所比较的取自同一来源**（Cuplivo `95b3b33a9`）：`null` 是真实的「无属主」，不是「未知」；为一个属主写的授权不能放行另一个属主的调用。
- **改名是成对的；说「被删了」之前先 `git merge-base --is-ancestor`**（Cuplivo `237a2a744` / `32a6c27b5`）：同一轮身份清扫三次只改了名字对的一侧；「丢了一节」的报告其实是查错了历史线。
- **「进行中」标记用令牌，不用布尔**（NMoi `65a9c49`）：先结束的一轮会把后一轮的标记清掉，后一轮真崩了盘上却是 false。
- **取走的队列不要再查第二次**（NMoi `65a9c49`）：`takeAll` 之后队列必然是 0，「用户优先」闸要把快照传下去；压缩纪元同理要按会话，不能全局单值。
- **子代理处于 WAITING_FOR_CONFIRMATION 而没有处理器时必须 fail closed**（SDK `9e141d8cb`）。
- **暂停不等正在运行的工具步骤**（SDK `3c82f44fa`）。
- **孤儿工具调用要合成结果**（billion-context `76c423c42` / `ce721e92a`，与 Eta #22 同族）：本仓这条仍挂账。
- **折叠点标记用灰色，不用红色**（billion-context `c85ac927c`）：红点读起来像报错。本仓概览里的压缩点标记可对照。
- **CI 加体积门禁**（BiliPai `27b316aa1` / `2009565ab`：Compose 与 DEX 方法数）。本仓已有长文件与硬编码中文的棘轮，体积这一维没有。
- **第三方运行时钉哈希，并盯上游源的存活**（dsh-Go `9b8313aeb`：`.104` 从 Termux 源下架后下载 404，改钉 `.105` 并复核了两个命名假设）。

### 15.5 负面样本

- **L3Hub 把子代理运行时搬进 Rust 内核又搬了回来**（`28b6f6834` / `8fdf580f2`）。FORK.md 原话：子代理能跑，但鉴权、传输和结果回传都得跨进程重做，而把主循环也搬过去的那一半没做完就停了；Rust 内核与交叉编译、校验步骤在 2026-12 移除，子代理回到 Kotlin 循环。这印证本仓 11-02「只学投递协议、不搬运行时」的决议。它的验证方式也变了：以前「本机不编译」，现在依赖 GitHub Actions 编译与单测（`fa27af797`：「compile verification is left to GitHub Actions」）。
- **L3Hub 12-09 上线的两项功能，12-10 连发修补**：`fa27af797`（outbox 与收件箱投递）与 `14601b8cd`（结果选择器）上线次日，跟进 `025967fca`（保留已完成回执与执行失败）、`f73571ca2`（选择器策略与 return-off 优先级）、`4b1c06cb9`（后台返回策略绑定任务属主）、`97dcb20b5`（归档取消时保留回执）等修复，与 12-05 记的「修编译失败提交密集」同一形态：功能先上，缺陷分批补。
- **Cuplivo 的身份清扫**（`237a2a744`）：改名三次只改一对里的一侧（Inno `AppId`、AppImage hook、iOS Live Activity 引用），每次都是失败构建才发现的。

### 15.6 零新增的锚点（下轮核对用）

purrcat `0f891251ee`（12-09）、Miffan `f4bbedf70d`（12-08）、MineChat `32d4b05962`（11-22）、RP-Hub `9124647ff4`（11-06）、bigeye `4f4c0cf71e`（11-09）、agentd `eb554bfa9b`（10-14）、senera `614b11176b`（11-02）、Yuihub `08825f5a74`（10-26）、rikkahub-agent `a88f5854b4`（09-24）、SoLab `72d28b149f`（09-12）。

### 15.7 落地回写与销账

评估当日（12-12）用户拍板后落地 2 条：候选 1（同 id `tool_call_id`，兼容优先的做法）与候选 2（`BackupForegroundService` 改 `stopSelf(startId)`）；候选 3（任务清单回执瘦身）暂缓。提交 `14ef95ce4b` + `46a4f79ae3`（候选 1）与 `72bcc2ee1b`（候选 2），已推送并随 `1.0.28-beta.29` 发布；验证记录见 upstream-analysis 12-12「落地回写」。核实到的旧挂账销账（ASR 录音常亮、后台任务完成通知模型、Web LaTeX、sandbox 链接、Phone Use 截图遮蔽、L3Hub 首轮 11 条）见 upstream-analysis 12-12 节「销账」。仍未动的旧候选：Eta 首轮 #22（中断工具批次补桩）/#23（签名工具回合禁止压缩）/#24（敏感工具身份级瞬态化）——本轮 grep 仍为 0 命中。#25（AlarmManager 单闹钟调度）基本已有：[ScheduledTaskAlarms.kt](../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledTaskAlarms.kt)（10-30 起的三档降级梯子，主档 `setAlarmClock` 不占 while-idle 配额）；与 Eta 的差别是本仓按任务各排一个闹钟，不是全应用只排最近一个，降级到 while-idle 档时多任务仍会抢配额，列观察。

> **2026-12-31 晚更正（覆盖上方旧述）**：上述 Eta 旧候选后续均已处理——#22 请求侧已由 `ToolResultBalancingTransformer`（`506f869012`）合成「不自动重跑」结果覆盖（持久化回写未做，降为可选差异）；#23 已由 `9db3cceffb` 落地；#25 已由 `a6ab803625` 改为**全局单一 PendingIntent**（`earliestArmTarget` 选最近到期点覆盖重排，不再是按任务各排一个）；另 §13.1 第 5 项思考覆盖键剥离已由 `997066840d` 落地。Eta 首轮真正仍开的只剩 #24 敏感工具身份级瞬态化。

### 15.8 异常与方法论

- **SillyTavern 克隆的 remote 名不是 `upstream`**：`git remote -v` 只有以 URL 命名的 remote 和已失效的 SSH `origin`，但 `refs/remotes/upstream/staging` 存在。按 ref 而不是按 remote 名取：`git -C SillyTavern -c http.proxy= -c https.proxy= fetch --no-tags https://github.com/SillyTavern/SillyTavern.git +refs/heads/staging:refs/remotes/upstream/staging`。
- **锚点先验祖先再信区间**：Cuplivo 的 `6ae01cfbd..origin/master` 报 155 条，看着像大增量，其实是 `git merge-base --is-ancestor` 判否——12-04 的历史重写让旧锚点脱离了 master。区间数字先过这一关。
- **GBK 双重编码的提交信息**：用一个小脚本逐行 `encode('gbk').decode('utf-8')`（失败保留原文）再读，比在 shell 里拼管道稳；脚本放仓库外的临时目录，`python -I` 执行。
- **工具调用被中断时先查文件再重试**：一次 Edit 在流式恢复里被打断，重试前先 grep 确认旧串还在、新串没进去，避免改两遍。

## 十六、2026-12-20 全量克隆同步轮判决（23 克隆复检）

> 范围：`<work>\projects` 本地克隆逐仓就地 `git fetch`（`-c http.proxy=` 直连，24 仓全部通过，异常见 16.8）。计数取「旧锚点..<新 tip>」的总数，括号内是 `--no-merges` 值。证据级别：上游 10 提交逐条读 diff 并回本仓代码核对；L3Hub、NMoi、Eta、华灯、Cuplivo 的相关提交读 diff、提交说明或回本仓代码；Kelivo 与 dsh-Go 为提交说明级；SillyTavern、SDK、OpenHands、billion-context、BiliPai、archify、Miffan 为标题级。上游 10 提交的逐条判定在 [upstream-analysis「2026-12-20 同步」](../planning/upstream-analysis.md)，本节不重复。本轮**只评不施**（未改源码、未提交）。

### 16.1 各源同步点与增量

| 来源 | 旧锚点 → 新 tip | 新增 | 结论 |
|---|---|---|---|
| 上游 RikkaHub | `077924ae2c` → `5ba2690245`（12-19） | 10 | 见 upstream-analysis 12-20 节：候选 5（P3）/ 需拍板 1 / 不跟 1 / 不适用 3 |
| L3Hub | `97dcb20b58` → `040208e1ae`（12-18） | 235（230） | 候选 1（SavedState 闸门，P3）；需拍板 1（出站敏感过滤）；已有等价 3；负面样本 1 |
| 华灯 | `dc7d2ea2c` → `0833c31821`（12-19） | 14（11） | 合入上游 3.3.2~3.4.0 修复（与本轮上游逐条对上）；主动消息/无头工具集（不同构）；候选 0 |
| Eta | `3dc41f20b5` → `87a9f5c12b`（12-17） | 54 | 候选 1（瞬态错误文案，P3）；已有等价 3；判据 2 |
| Cuplivo | 锚点失效（重写）→ `64eb59606f`（12-19） | 新链 `bbf714e47..` 23 | 6.2.0–6.4.0；LAN sync 大小写折叠路径（判据）；插件系统/群聊主题（观察） |
| Kelivo | `5275d06601` → `f4d25d0593`（12-15） | 45 | 自身产品线（模型/供应商、生图分层、语音克隆、子代理隔离）；观察 3；候选 0 |
| NMoi | `9618fdf449` → `abecca71e2`（12-20） | 94 | 候选 1（`usage.reasoning_tokens`，P3）；需拍板 1（明文凭据原地脱敏）；已有等价 1；观察 2 |
| SillyTavern | `1bcdeee8f1` → `8a0aec666a`（12-20） | 131（130） | 服务端多用户/安全加固为主，不适用；记账 2 |
| software-agent-sdk | `09115bcf24` → `e677905b39`（12-19） | 85 | 依赖 bump 与推理回放路由；判据 2 |
| OpenHands | `81aeb84a75` → `5bb24e7224`（12-19） | 119 | Web 端功能与 lint 重构，不适用 |
| billion-context | `935d3ae325` → `ccbe45e445`（12-19） | 333（246） | egress 平面/记录协议内部重构，不适用；判据 2 |
| BiliPai | `bc7031e1aa` → `e44cced2a4`（12-19） | 155（148） | B 站客户端与插件运行时 v2，不适用；观察 1 |
| archify | `e49d268e89` → `7b8bf79125`（12-20） | 441（320） | 官网/导出算法，不适用 |
| dsh-Go | `5f8d072ea3` → `64a9e4fd2b`（12-20） | 82（80） | v2.x 多 Agent 后端/蜂巢/插件插槽；已有等价 1（SSH 密钥不预填）；观察 1 |
| Miffan | `f4bbedf70d` → `702c19a835`（12-20） | 5 | desktop computer-use 驱动与信任授权，不适用 |
| 零新增 9 源 | 见 16.7 | 0 | — |

**总评：评估时吸收 0 / 候选 8（均 P3：上游 5 + L3Hub 1 + NMoi 1 + Eta 1）/ 需拍板 2（自研悬浮窗替换 FloatingX、出站/落盘敏感凭据处理）/ 已有等价 9 类 / 判据记账 7 条 / 不适用与观察若干 / 零新增 9 源 / 锚点失效 1 源（Cuplivo，已按新链重建）。**

### 16.2 候选池（均 P3，落地前回源码）

> **2026-12-31 晚销账回写：8 个候选全部已落地**——#1 HTTP/1.1 `6a4582876c`；#2 `/tmp` 1777 与 #3 proot `.105` 一并落地 `d8cd94848f`；#4 导出图思考链缩放 `e7b19646dc`；#5 Codex `0.177.4` `c2c3398256`；#6 SavedState 闸门 `8dad2e6c43`；#7 `reasoningTokens` `7530f0c06e`；#8 瞬态错误文案 `4ea122e441`。§16.3 需拍板中悬浮窗已落地 `61d87656e3`（已有内联销账）；**仅剩「出站敏感文本过滤 / 明文凭据原地脱敏」未拍板未实施**。

1. **强制 HTTP/1.1 开关**（上游 `a257c2561`，约 30 行 + 2 个字符串键×3 语）。[DataSourceModule.kt:288-300](../../app/src/main/java/app/androidrik/rikkahub/di/DataSourceModule.kt#L288) 的 `OkHttpClient.Builder` 链无 `protocols`，[SettingPreferencesNetworkPage.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesNetworkPage.kt) 无开关。上游键名 `network_force_http1`，存 SharedPreferences，client 启动即构建所以需重启生效。注意本仓该 builder 还挂了 `SettingsProxySelector` / 代理认证 / `SocksCredentialRegistry`（两层代理，见 [design-proxy-two-layer.md](../design/completed/design-proxy-two-layer.md)），开关只是追加 `.protocols(listOf(Protocol.HTTP_1_1))`，不动代理链；若仓库另有手写 `OkHttpClient`（WebDAV / TTS / MCP 等不挂 DI 的覆盖面在代理设计稿里列过）需一并核。动因 #2456 与本仓 12-12 已判的 #2450「IOException 重试」是同一代理 HTTP/2 大请求重置问题的兜底与根因两面。
2. **`/tmp` 粘滞位**（上游 `5ba269024`，约 15 行 + 2 个单测）。[RootfsPatcher.kt:249-262](../../workspace/src/main/java/app/androidrik/workspace/RootfsPatcher.kt#L249) `ensureTempDirs` 只设 `setReadable/setWritable/setExecutable(true, false)`，无粘滞位；上游对 `tmp` / `var/tmp` 设 `unix:mode = 0b001_111_111`（1777），`runCatching` 跳过宿主侧解析不到的绝对路径软链接。注释给的理由：无粘滞位的 `/tmp` 会被 Claude Code 等判为不安全而拒绝在里面建 socket。每次开终端/跑命令都会经过这里，已有工作区无需重装；`Files.setAttribute` 需 API 26+，本仓已满足。
3. **proot 升到 `5.1.107.105`**（上游 `7336c1857`，依赖升级）。本仓 [libproot_exec.so](../../workspace/src/main/jniLibs/arm64-v8a/libproot_exec.so) 为 `5.1.107.96`（274352 字节，10-17）；上游 `.105` 为 arm64 322720、x86_64 339504（loader 不变）。修复点：`/proc/self/uid_map` 读出不再为空、跨 PRoot 实例 socket 对端身份一致（根因治 Claude Code 跨会话消息 socket）、共享存储硬链失败不再把原文件改名成 `.l2s.*`、信号杀死命令退出码 128+N。so 由 `rikkahub/termux-packages@f43b50c5d1` 的 CI 构建——与 12-12 记的 dsh-Go 钉 `.105` 同一版本号，本轮首次有了可追溯的构建来源；落地前核 `.96→.105` 的 Termux 提交与 fork 的静态链接来源，并同步 [WorkspaceReminderTransformer.kt:248-251](../../app/src/main/java/app/androidrik/rikkahub/data/ai/transformers/WorkspaceReminderTransformer.kt#L248) 的旧提示文本（仍在说硬链失败会改名 `.l2s.*`）。
4. **导出图片思考链跟随聊天字体与字号缩放**（上游 `52c54de5d`，约 10 行）。本仓 [ExportImage.kt:381](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt#L381) 已取 `rememberChatFontFamily(settings.displaySetting)`，正文 `:463-464` 已 `fontSize * appearance.typography.sizeRatio`；缺口只在思考链 [ExportedReasoningStep](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt#L551)（调用点 `:424`）的 `MarkdownBlock(style = MaterialTheme.typography.bodySmall)` 未带 `fontFamily` 与缩放。
5. **Codex 客户端版本 `0.177.4`**（上游 `526cc33d9`，一行）。[CodexSupport.kt:24](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/CodexSupport.kt#L24) 为 `0.177.3`；`ChatGPTProvider.kt` 用它拼 `/models?client_version=`，同文件 `:19` 的注释一并更新。
6. **SavedState 体积闸门**（L3Hub `661a3bc07`，约 0.5 天）。L3Hub 新增 `SavedStateBudget.kt`（161 行）/`SavedStateText.kt`（53）/`SavedStateTrimPlan.kt`（40）+ 3 个单测，并在 `RouteActivity` 与 5 个页面把长文本 `rememberSaveable` 换成预算保存器（超限即丢、保留其余状态）。本仓 [RouteActivity.kt](../../app/src/main/java/app/androidrik/rikkahub/RouteActivity.kt) 没有 `onSaveInstanceState` 闸门，[SkillsPage.kt:685](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/skills/SkillsPage.kt#L685) 的 `content`、[QuickMessagesPage.kt:266](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/QuickMessagesPage.kt#L266) 的长文本、`SkillDetailPage.kt:374`、[ChatFloatingContent.kt:777](../../app/src/main/java/app/androidrik/rikkahub/ui/floating/ChatFloatingContent.kt) 的草稿都整段进 `Bundle`；`TransactionTooLargeException` 不可捕获，属同构缺口。
7. **`usage.reasoning_tokens` 落库**（NMoi `ba0f922`，约 30 行）。本仓 [Usage.kt:10-21](../../ai/src/main/java/app/androidrik/ai/core/Usage.kt#L10) 的 `TokenUsage` 有 `promptTokens`/`completionTokens`/`cachedTokens`/`totalTokens`/`toolSearch`/`toolFetch`/`toolImageSearch`，无 `reasoningTokens`。补字段要连着 provider 解析、旧消息宽容解码（默认 0）与统计页是否展示一起定。
8. **瞬态错误文案扩展**（Eta `20be6a88`，约 15 行，先观察）。本仓 [GenerationErrorPolicy.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationErrorPolicy.kt) 的限流/额度/内容风控/超窗标记都是锚定词组；Eta 针对无状态码的流内错误补了 transient 文案并给超窗判断加了排除（防止限流文案落进超窗）。本仓 `IOException` 已重试、SSE 流内无状态码错误只认 `RATE_LIMITED_MARKERS`，缺的是 `overloaded` / `upstream_stream_read_error` / `socket hang up` 这类；落地要逐词确认不会把 400 参数错误误重试，建议有报错样本再扩。

### 16.3 需拍板（本轮不立项）

- **自研悬浮窗替换 FloatingX**（上游 `dd4325200` + `f635764d4`，约 1–2 天）。上游根因：FloatingX 首次定位前把系统窗口设 `GONE`，Android 10 及以下 WMS 不给 GONE 窗口布局，内容量成 0×0。上游新增 `:ui` 模块（`OverlayWindow.kt` 449 行、`DraggableOverlay.kt` 60 行），删 `FloatingWindow.kt`，重写 `TTSController`/`ChatFloatingWindows`，Manifest 补 `SYSTEM_ALERT_WINDOW`。**评估时**本仓还没有 `:ui` 模块，FloatingX 被 `FloatingWindow.kt`（已随 `61d87656e3` 删除；历史版本：`git show 61d87656e3^:app/src/main/java/app/androidrik/rikkahub/ui/components/ui/FloatingWindow.kt`）、[TTSController.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/TTSController.kt)、[ChatFloatingWindows.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/floating/ChatFloatingWindows.kt)、`PerfFloatingWindows.kt`、Phone Use 的 `PhoneUseDisplayOverlay.kt`（fork 独有虚拟屏保活）与 `androidTest/.../FloatingWindowTest.kt` 使用，并有 fork 自己的权限降级（`Settings.canDrawOverlays`）。整体移植 ≈ 新模块 + 5 处调用面；不立项则 Android 10 机型仍有 #2466（不显示）。**落地回写（2026-12-20，`61d87656e3`，已销账）**：新增 `:ui` 模块（[OverlayWindow.kt](../../ui/src/main/java/app/androidrik/ui/overlay/OverlayWindow.kt)、[DraggableOverlay.kt](../../ui/src/main/java/app/androidrik/ui/overlay/DraggableOverlay.kt)），删除 `FloatingWindow.kt` 与 FloatingX 依赖；TTS 改为页面内 `DraggableOverlay`（移入 `RouteActivity` 主 Box），`ChatFloatingWindows` 气泡 `EdgeDocked` / 面板 `Free`，`PerfFloatingWindows` 改 `Fixed`，`PhoneUseDisplayOverlay` 改 `EdgeDocked`；新增 `OverlayWindowTest` 4 用例，真机同包宿主验证通过（提交信息）。
- **出站敏感文本过滤 / 明文凭据原地脱敏**（L3Hub `6fc592b62`、NMoi `64871d9`）。两者分别改「发给 provider 的请求内容」（opt-in provider 级过滤，`ContentFilteringProvider` + `SensitiveTextFilter`）与「落盘的明文凭据」（扫描 + 原地替换，闭环在 `f4bd550`）。本仓已有 [Redactor.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/Redactor.kt)（日志/展示脱敏）、[ComposerCredentialDetector.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/ComposerCredentialDetector.kt)（L1/L2/L3 检测）与 `CompressionTraces` 的脱敏计数，缺的是这两层；都会改用户数据，需先定策略（默认关 / 每提供商开关 / 命中后拦截还是替换 / 是否提示）。

### 16.4 已有等价（勿立项）

- **L3Hub 自动压缩与 MAX 门限改用 input tokens**（`6cf6ab549`）→ 本仓 [ContextBudgetPlanner.kt:88-89](../../app/src/main/java/app/androidrik/rikkahub/data/ai/ContextBudgetPlanner.kt#L88) 只取助手消息的 `usage.promptTokens`，不计 output。
- **L3Hub 大段 Custom JS 编辑卡死**（`1af0dbdb4`）→ 本仓 [HighlightCodeBlock.kt:681-685](../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/HighlightCodeBlock.kt#L681) `CODE_HIGHLIGHT_MAX_CHARS = 20_000` + `shouldHighlightCode`（`CodeHighlightGuardTest`），[SettingSearchDetailPage.kt:976/1012](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingSearchDetailPage.kt#L976) 两个 JS 编辑器走 `HighlightCodeVisualTransformation`，与上游同档 20k 上限。
- **L3Hub 原版 RikkaHub 备份按列名合并**（`1751f282b`）→ 本仓 [LegacyBackupConverter.kt](../../app/src/main/java/app/androidrik/rikkahub/data/sync/LegacyBackupConverter.kt) 按 `PRAGMA table_info` 列名映射共享列 `INSERT OR REPLACE`、缺必需列跳过，不按列序。
- **NMoi shellguard 换行绕过**（`f4bd550`）→ 本仓 [ShellCommandApproval.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ShellCommandApproval.kt) 已把 `\n` 当分段符（`| && || ; \n` 与子 shell / `eval` / `source` / `.` 递归）。
- **华灯合入上游 3.3.2~3.4.0 修复**（`4790cf091`）→ 逐项对上本轮与 12-12 的上游条目：Codex 0.177.4（候选 5）、强制 HTTP/1.1（候选 1）、落单代理字符（本仓 `SurrogateUtils.replaceLoneSurrogates` 已有）、大段 Custom JS（已有等价）、原版备份导入闪退（已有等价）、Web LaTeX（12-12 已落地 `ae9cb7ebfc`）。
- **dsh-Go 已存 SSH 密钥不预填表单**（`196493ec1`）→ 本仓 [WorkspaceSshEditorPage.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/workspace/WorkspaceSshEditorPage.kt) 的 `SshJumpDraft` 编辑已有工作区时密码/私钥/口令留空沿用已存密文（[SshWorkspaceSettings.kt](../../app/src/main/java/app/androidrik/rikkahub/data/model/SshWorkspaceSettings.kt) 的 `encryptedPassword`/`encryptedPrivateKey`/`encryptedPassphrase` 经 `SecretCipher` 加密），不把已存密钥读进明文草稿。
- **Eta Chat Completions 同源推理回放 + Mistral 兼容**（`df63c3f5`）→ 本仓 [ChatCompletionsAPI.kt:409/779](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsAPI.kt#L409) Mistral 不接受 `reasoning_content`（思考并入 content 的 thinking 块）、`:786-808` 回填，[ToolReasoningBackfill.kt](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ToolReasoningBackfill.kt) 记有 DeepSeek/GLM/Qwen/Kimi 实测；本仓按消息原样保留 reasoning 分片，不需要「跨模型切换剥离异源思考块」。
- **Eta MCP 工具超过 64 自动切换目录检索模式**（`c29df3a4`）→ 本仓 [DeferredToolCatalog.kt:60](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/DeferredToolCatalog.kt#L60) 含 `ask_user`，[ChatToolFactory.kt:498-655](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt#L498) 的 `nativeDeferredToolLoading` / `DeferredToolProtocol` 已是延迟加载目录；机制不同（本仓按开关挂目录工具），是否按 64 阈值自动切换未核。
- **Eta Gemini functionResponse 与 steering 用户回合隔离**（`6d293584`）→ 本仓 [GoogleProvider.kt](../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt) 逐条 `functionCall` / `functionResponse` 成对写 `model` / `user`，没有把用户 steering 与工具结果并成同一 turn 的扁平化路径。

### 16.5 判据记账（进 §二 口径的增量）

- **脱敏点分三层，别混为一谈**（L3Hub `6fc592b62` / NMoi `64871d9` / `f4bd550`）：显示与日志（本仓 `Redactor`）、出站请求（发 provider 前）、落盘（工作区/备份里的明文凭据）。每层威胁模型不同（provider 侧留痕 / 本机其他应用 / 备份外泄），开关与默认值必须各自决定。
- **导入/迁移一律按列名映射，不按列序**（L3Hub `1751f282b`）：旧版备份列序漂移会让会话错位——本仓 `LegacyBackupConverter` 的 `PRAGMA table_info` 正例记录；新增导出字段时保持该路径与单测。
- **大文本不进 Compose saved state**（L3Hub `661a3bc07`）：`rememberSaveable` 的 String 进 `Bundle`，`TransactionTooLargeException` 不可捕获；长文本编辑页要么自持状态、要么走体积预算保存器（超限丢正文、保留关键 UI 状态）。
- **导入/解压前先核尺寸与体积上限**（NMoi `1cb4ade` / `25bedf4`）：先 `stat`/查头再展开，写回前问磁盘余量；本仓导入线已有部分校验，待专项核对。
- **瞬态错误判定要有负向排除**（Eta `20be6a88`）：放宽 transient 文案时不能让限流/风控文案落进超窗分类。本仓 `CONTEXT_OVERFLOW_MARKERS` 全是明确词组、`POSSIBLE` 只认 payload 类，当前不会误判（正例记录）；扩文案时保持同一纪律。
- **usage 字段要可往返**（NMoi `ba0f922`）：`reasoning_tokens` 不落库的话写入后读回不一致；本仓 `TokenUsage` 无此字段（候选 7）。
- **profile / 名称类标识的大小写折叠去重**（SDK `a5d5a9794`）：仅大小写不同的名字保存前要拒；本仓助手/提供商重名规则待核，先记账。
- **跨 PRoot 实例的 socket 对端身份一致**（上游 `7336c1857` 的 `.105` 修复主题）：同一 workspace 下多个终端实例互连（Claude Code 跨会话消息）依赖它；本仓 `.96` 未含，随候选 3 一起核。

### 16.6 负面样本

- **L3Hub 多批提交自述未跑编译/单测**：`01e57617a` / `4546b79e1` / `01bc8140e`（todo 三条修复）等提交说明写明 Kotlin compilation/type checks/unit tests 没有运行，靠后续 CI 兜。与 12-12 记的「功能先上、缺陷分批补」同一形态：评估时只取判据与设计，不搬其实现。
- **Cuplivo 第二次继续在重写后的历史上推进**：12-04 的 `feat!: Cuplivo identity on the Kelivo v1.3.10 baseline`（`bbf714e47`）再次让旧锚点脱离 `origin/master`（merge-base `885be3b2e4`），这是继 12-06、12-12 之后第三轮遇到同一坑。结论固化：每个 peer 每轮先 `merge-base --is-ancestor`，失败后按自身新链重建锚点并在 16.1 注明。
- **FloatingX 的 GONE 优化在 Android 10 上反噬**（上游 #2466）：为省电/省布局把首次定位前的窗口设 `GONE`，恰恰让低版本 WMS 不再布局、永远等不到定位回调。本仓用同一库，属「第三方库版本行为随系统版本变」的样本：升级依赖或替换前要在最低支持版本真机过一遍。

### 16.7 零新增的锚点（下轮核对用）

purrcat `0f891251ee`（12-09）、MineChat `32d4b05962`（11-22）、RP-Hub `9124647ff4`（11-06）、bigeye `4f4c0cf71e`（11-09）、agentd `eb554bfa9b`（10-14）、senera `614b11176b`（11-02）、Yuihub `08825f5a74`（10-26）、rikkahub-agent `a88f5854b4`（09-24）、SoLab `72d28b149f`（09-12）。

### 16.8 异常与方法论

- **fetch 超时先换显式 refspec，不要急着换协议**：kelivo 与 software-agent-sdk 首次并行 fetch 报 `fetch-pack: invalid index-pack output` / 断连，单仓 `git fetch --no-tags <url> '+refs/heads/master:refs/remotes/origin/master'`（sdk 是 `main`）重试即成功。并行子 shell 的日志没落盘时，以 `git rev-parse` 已更新为准，别据日志缺失重跑。
- **remote URL 失效时临时改、用完恢复**：OpenHands 的 `origin` 配成 `https://ghfast.top/https://github.com/OpenHands/OpenHands.git`（镜像域名不可解析）且是 partial clone；临时 `remote set-url` 回 GitHub 官方地址，`fetch --no-tags --filter=blob:none origin '+refs/heads/main:refs/remotes/origin/main'`，随后立刻 `remote set-url` 恢复并 `git remote -v` 复核。不改 remote 配置的纪律本轮以「临时改 + 复原 + 复核」方式满足。
- **SillyTavern 仍按 ref 而不是 remote 名取**：克隆没有 `upstream` remote、默认分支是 `release`，按 12-12 做法直取 `+refs/heads/staging:refs/remotes/upstream/staging`。
- **Cuplivo 锚点失效第二次重建**：旧锚点 `54df9e1866` 非祖先，新链锚点取 `bbf714e47`（12-04 identity 提交），`bbf714e47..64eb59606f` 共 23 条（等于 `--no-merges`）。
- **只评不施**：本轮除本文件、`upstream-analysis.md`、`peer-apps-benchmark.md` 与 memory 外未改任何文件；候选落地、提交、推送均待用户拍板与授权。

## 十七、2026-12-24 同步轮判决（上游 6 提交 + 23 克隆复检）

> 范围：`<work>\projects` 本地克隆逐仓就地 `git fetch`（`-c http.proxy=` 直连，23 peer + 上游全部通过；异常见 17.6）。计数取「旧锚点..<新 tip>」的总数，括号内是 `--no-merges` 值。证据级别：上游 6 提交逐条读 diff 并回本仓代码核对；L3Hub、Eta、NMoi、Kelivo、Cuplivo 为提交标题级 + 关键提交回源码；其余为标题级。上游 6 提交与 issue #2479–#2486 的逐条判定在 [upstream-analysis「2026-12-24 同步」](../planning/upstream-analysis.md)，本节不重复。本轮**只评不施**（未改源码、未提交；后续吸收状态见 17.7）。

### 17.1 各源同步点与增量

| 来源 | 旧锚点 → 新 tip | 新增 | 结论 |
|---|---|---|---|
| 上游 RikkaHub | `00154fa00` → `3a6ee1224`（12-22；tag 3.4.1 = `52656fa1f`，12-21） | 6 | 见 upstream-analysis 12-24 节：**P1** `a09e4dc54` DB 损坏保护；**P3×4** `8248807a0` S3 path、`#2486` opacity locale、`#2484` `deprecated` schema、`411cda2ca`+`52656fa1f` web 滚轮/置顶；已有等价 1（`3a6ee1224` 429 重试）；不适用 2 |
| L3Hub | `040208e1ae` → `007cd3e4e`（12-23） | 46（45） | 含上游 6 提交（同哈希）；自家：Telegram 式助手会话栏（`c159bbe93` 等）、双翼 FAB（`184c6a458`/`ebde59d8f`/`ad1f36cf6` 等）、输入栏双菜单裁剪（`52cb9811a`）、上下文看板 Input 口径（`007cd3e4e`）、**DB 保留与索引自愈 `d2e70bd65`**（与 `a09e4dc54` 同族旁证）→ 观察，无新候选 |
| 华灯 | `0833c31821` → `257df9a35`（12-23） | 8 | 全部 README/Release 赞助商文案与链接样式 → 不适用 |
| Eta | `87a9f5c12b` → `043e9e95`（12-23） | 11（10） | AppFunctions 发现/执行工具（`7753bf28`/`f85af74d`）、Gemini Helium 适配去代际白名单（`888f1fa2`）、豆包语音 3.0 独立协议（`5b67d2d6`）、Nano Banana 3 预设 + 8K（`f2c57dc9`）、纯空白思考块过滤（`538d076c`）、长按用户气泡双菜单修复（`2a410ccd`）→ 观察（自家模型/语音线）；过滤与动画时钟判据记账 |
| Cuplivo | `64eb59606f` → `de1499c21`（12-23） | 9 | 插件系统：每页独立 WebView、替换目录进回收站、草稿重开、仅调用中显示工具卡、API 页路由收敛；设备名同步 → 不适用/观察 |
| Kelivo | `f4d25d0593` → `561fcd0f1`（12-23） | 13 | 全屏代码/表格阅读器（#1724）、独立终端字体（#1722）、分数缩放 + 独立代码字号（#1727）、HTTP 524 不重复提交（#1705）、用量详情对话 token 合计（#1730）、系统时钟格式 → 观察（自家产品线；524 判据记账） |
| NMoi | `abecca71e2` → `264d2e1`（12-23） | 10 | D594 压缩摘要改合成历史（`read_context` 工具调用+结果）、D595 补回工具输出、D596 备份恢复六条、D592/D593 加密思维链回传 + 发送历史思考开关 + 供应商启用搬配置页 → 观察（压缩/备份线对照） |
| SillyTavern | `8a0aec666a` → `b48ed9ad1`（12-23） | 13（12） | 服务端加固、TTS 段落过滤（#6509）、元数据写入纪律（#6506/#6530）→ 不适用 |
| software-agent-sdk | `e677905b39` → `e463c498d`（12-24） | 27 | agent-server `message_id` 去重（`e463c498d`）、补齐漏发远程审批通知（`d3362dab3`）、用户消息落进 tool batch 时结果仍成组（`f766ac46a`）→ 判据记账 |
| OpenHands | `5bb24e7224` → `c7815b7b0e`（12-24） | 38 | Web 部署/卡片/队列功能 → 不适用 |
| billion-context | `ccbe45e445` → `2c66a1811`（12-24） | 257（189） | egress 增量内核/记录协议重构 → 不适用 |
| BiliPai | `e44cced2a4` → `2f6f85de9`（12-23） | 44（42） | B 站客户端 0.15.x（播放/直播/导航）→ 不适用 |
| archify | `7b8bf79125` → `bca5338f3`（12-24） | 4 | 官网 SEO/mermaid（#2027 等）→ 不适用 |
| dsh-Go | `64a9e4fd2b` → `da15c4d81`（12-24） | 24 | 2.2.1–2.3.3 多端/蜂巢/Skydive → 不适用 |
| RP-Hub | `9124647ff4` → `639b130`（12-24） | 5 | 2.0.7 启动恢复生图密钥覆盖全局资料修复 + 公告 → 观察/不适用 |
| bigeye | `4f4c0cf71e` → `18382b0`（12-24） | 1 | 记忆召回与反思链路、思维导图/知识模板重构 → 观察 |
| 零新增 8 源 | 见 17.5 | 0 | — |

**总评：评估时吸收 0 / 新候选 5（P1×1 + P3×4，全在上游侧）/ 需拍板与观察 4（上游 issue）/ 已有等价 1 / 判据记账 4 / 不适用其余**。peer 侧本轮**无新候选**（L3Hub 的 DB 修复是上游 P1 的同族旁证）。

### 17.2 候选池（评估时均未实施；12-24 晚吸收 4/5 + web 部分，见 17.7）

1. **P1 数据库损坏不再删库 + FTS 仅损坏重建**（上游 `a09e4dc54`，~0.5 天）：本仓 `RequerySQLiteOpenHelperFactory` 无 `onCorruption` 包装、`MessageFtsManager` 无 `resetIfOnlyIndexCorrupt`、`ConversationRepository` 无 `withIndexRecovery`；详见 [upstream-analysis「2026-12-24 同步」](../planning/upstream-analysis.md) 与「DB 损坏候选落点」。L3Hub `d2e70bd65` 为同族旁证。
2. **P3 S3 备份自定义 `path`**（上游 `8248807a0`，~1 小时）：本仓 `S3Sync` 硬编码 `rikkahub_plus_backups/`、`S3Config` 无 `path`；默认保留本仓 `rikkahub_plus_backups`，加 `backupPrefix()` 与设置页输入框（复用 `backup_page_path`）。
3. **P3 透明度滑条小数逗号 locale**（#2486，~15 分钟 + 单测）：本仓 `AssistantBasicPage.kt:602` + `StringUtils.kt:56/120-121` 默认 Locale 格式化 + `toFloatOrNull` 回退 `1.0f` 同构。
4. **P3 Gemini function declarations 剥离 `deprecated`**（#2484，~10 分钟 + 单测）：本仓 `GoogleProvider` `removeElements` 清单与上游一致且缺 `deprecated`；同步 `ToolSchemaSize` 同源清单，顺带核 `InteractionsAPI.kt:395`。
5. **P3（web-ui 可选）文件夹栏滚轮横向滚动 + 发送后置顶**（`411cda2ca`+`52656fa1f`，#2433，~0.5 天 TS）：本仓 `web-ui` 无 `conversation-pin.tsx` / `use-horizontal-wheel-scroll.ts`，`dto.ts:67` 仍 `role: string`。

**既有未动候选**：12-20 issue 扫描 P2 `#2464`（被 12-23 `#2482` 强化）；P3×5：`7a8a55164`（工作区新建文件夹+多选导入）、`12d343db0`（safe-mode 提示）、`#2460`（百炼经典 ASR 协议）、`#2478`（已被 `8248807a0` 以上表候选承接）、`#2463`（记忆导出导入）；需拍板 `#2469`（未知扩展上传白名单）；旧挂账不变（12-09 思考链信息架构与依赖批、Thinking Machines 图标、L3Hub SSH 凭据清理、12-12 候选 7 暂缓、ChatGPT SIWC、出站敏感过滤/凭据脱敏、记账项）。

### 17.3 需拍板 / 观察

- **#2485 Ateve 搜索源**：Ateve 团队自荐的商业提案，上游未回应；本仓 `search` provider 列表是否新增属产品决定，不自动跟。
- **#2480 SSH 工作区 skill**：描述过少；本仓本地 proot 通过 `-b` 挂载 `skills`/`builtin_skills`，SSH 远端无此挂载，待复现样本。
- **#2483 `~` 渲染删除线**：本仓 `bettertext-markdown` 解析器未见单波浪号规则，待 issue 样本复现。
- **#2481 Codex 新版额度**：上游 3.4.1 未改客户端版本，本仓已对齐 `0.177.4`，等上游。
- **`3a6ee1224` 残件**：本仓无 `Retry-After` 解析，流式空响应/非 JSON 未回显状态码——观察，可选小件。

### 17.4 判据记账（进 §二 口径的增量）

- **用户消息插进 tool batch 时结果仍成组**（SDK `f766ac46a`）：与 12-12 同 id `tool_call_id` 隔离/成组输出同族；本仓已有等价纪律，记账。
- **HTTP 524 不重复提交生成请求**（Kelivo `4b639b718`）：媒体生成提交超时/网关 524 避免重复计费；本仓媒体生成任务簿记有事务化提交路径，作为判据备用。
- **纯空白思考块全链路过滤**（Eta `538d076c`）：Responses 槽位/多协议对仅空白 reasoning 的清理；本仓思考签名回放约束下需注意「不能误删带签名块」，记账。
- **加密思维链回传 + 发送历史思考开关**（NMoi `2786414`）：发送历史思考是否可配置属产品决定；本仓当前按原样回放，记为后续对照。

### 17.5 零新增的锚点（下轮核对用）

Miffan `702c19a8`（12-20）、purrcat `0f891251`（12-09）、MineChat `32d4b05`（11-22）、agentd `eb554bf`（10-14）、senera `614b1117`（11-02）、Yuihub `08825f5a`（10-26）、rikkahub-agent `a88f5854`（09-24）、solab `72d28b1`（09-12）。

### 17.6 异常与方法论

- **OpenHands 的 `origin` 又是不可解析镜像**：`https://ghfast.top/https://github.com/OpenHands/OpenHands.git` 仍不可解析且为 partial clone。做法同 12-20：临时 `remote set-url origin https://github.com/OpenHands/OpenHands.git` → `git -c http.proxy= -c https.proxy= fetch --no-tags --filter=blob:none origin '+refs/heads/main:refs/remotes/origin/main'` → 立刻恢复原 URL，结束核对 `remote get-url` 为原值。
- **其余 22 个 peer 的 `origin` 一次 fetch 通过**（`-c http.proxy= -c https.proxy=` 直连）；**SillyTavern 仍没有 `upstream` remote**，按 URL 直取 `+refs/heads/staging:refs/remotes/upstream/staging`。
- **华灯克隆目录是 `rikkahub-sillytavern-android`**（锚点 `0833c31821` 查得，默认跟踪 `origin/huadeng`），非独立命名目录；下轮按此核对。
- **本轮 23 个 peer 锚点全部仍为祖先**（`merge-base --is-ancestor` 逐一通过），无历史重写。

### 17.7 2026-12-24 晚吸收实施（工作树未提交）

- **P1 `a09e4dc54` 已落地**：`KeepFilesOnCorruption` 包装（onCorruption 保留库文件）+ `DataSourceModule` 主库工厂；`MessageFtsManager.resetIfOnlyIndexCorrupt()`；`ConversationRepository` `withIndexRecovery`/`rebuildIndexMutex`/`appScope` 包住保存/删除/搜索/前缀清理，`rebuildAllIndexes` 保留单事务并加互斥；JVM `KeepFilesOnCorruptionTest` 2 条通过，真机 `MessageIndexCorruptionTest` **OK (1 test)**。
- **P3 `8248807a0` 已落地**：`S3Config.path`（默认 `rikkahub_plus_backups`）+ `backupPrefix()`、`S3Sync` 前缀化、`S3Tab` Path 输入框、`S3ConfigTest` 4 条。
- **P3 `#2486` 已落地**：`roundToHundredths()` 替代 `toFixed(2).toFloatOrNull()`，`StringUtilsTest` +1。
- **P3 `#2484` 已落地**：`GoogleProvider` + `ToolSchemaSize` 清单补 `deprecated`，`GoogleProviderFunctionSchemaTest` + `ToolSchemaSizeTest` 用例。
- **P3 web（部分）**：仅移植文件夹栏滚轮横向滚动与 `MessageDtoRole` 收窄；`conversation-pin.tsx`/发送后置顶未移植（本仓无 `chatScrollMode`，且既有决策不移植用户消息置顶）。`pnpm run typecheck` 通过。
- 验证命令与细节见 [upstream-analysis「2026-12-24 晚吸收实施」](../planning/upstream-analysis.md)。
### 17.8 2026-12-24 晚 P2 吸收：NMoi D596 备份恢复六条（工作树未提交）

- 来源 NMoi `d190eb8`（`fix(backup): 备份恢复六条（#1）`，D596）；逐条处置与验证见 [backup-restore-six-2026-12-24.md](../design/verification/backup-restore-six-2026-12-24.md)。
- **实施**：② pending 载荷 SQLite 头校验 + fsync/原子换名后才写 marker；⑤ merge `baseDigest`（`VACUUM INTO` 摘要）+ 启动 `DatabaseFingerprint` 比对，变了清 pending 并弹「导入已过期」；⑥ 草稿仅文字 `drafts.json` 随 FILES/MISC 出入备份，覆盖清文字留附件，`RestoreOutcome.draftsRestored` 与 `ChatDraftStore.restoreTexts`。
- **已有等价**：① 本仓覆盖恢复不整目录清工作区；③ 换库前 A 档 `safety_backup`（VACUUM INTO）+ 旧库三件套 `restore_applied/` 回滚；④ `RikkaHubApp.doBoot` 仅在 Application 启动执行一次。
- 验证：JVM 相关 7 个测试类全绿；真机 `DatabaseFingerprintInstrumentedTest` **OK (1 test)**（摘要稳定/写入变化/与 merge 基准一致），回归 `MessageIndexCorruptionTest` **OK (1 test)**；普通 `:app:assembleDebug` 已重建。

> **2026-12-31 晚收尾销账**：17.2 候选 5 中「文件夹栏滚轮」已按 17.7 落地、「发送后置顶」维持拍板不移植；此前挂账的既有 P2 `#2464`（及 12-24 强化的 `#2482`）已于 12-25 由 `6e5531d4b2` 落地（附 `GoogleSearchTraceReplayTest`）；`#2478` S3 路径已由 `d0dd1bcdb3` 落地（每设备不同 `path` 即实现设备隔离）；`#2469`/`#2492` 已由 `c099d38624` 落地。12-24 轮上游侧候选全部闭环。

## 十八、2026-12-27 全量克隆同步轮判决（上游 20 提交 + 23 克隆复检）

> 范围：`<work>\projects` 本地克隆逐仓就地 `git fetch`（`-c http.proxy=` 直连；OpenHands 临时改官方 URL 后恢复、SillyTavern 直取官方 staging URL，见 18.4）。计数取「12-24 新 tip..当前 tip」总数，括号内 `--no-merges`。证据级别：上游 20 提交逐条读 diff/说明并回本仓代码核对；L3Hub、Eta、Kelivo 为标题级 + 关键提交 diff/stat 级并回本仓代码核对（Eta `9e87d42d`/`269500b0`、Kelivo `2c9c19d30`）；NMoi 因历史重写按新链提交说明与日期核对；其余为标题级。上游 20 提交与 issue #2485–#2495 明细见 [upstream-analysis「2026-12-27 同步」](../planning/upstream-analysis.md)，本节不重复。**本轮只评不施**（未改源码、未提交）。

### 18.1 各源同步点与增量

| 来源 | 12-24 tip → 新 tip | 新增（非 merge） | 结论 |
|---|---|---|---|
| 上游 RikkaHub | `3a6ee1224` → `ad431bc5b`（12-27；`versionName` 仍 `3.4.1`） | 20 | 新候选 5（P2×3 + P3×2）、需拍板 4（含 SIWC 完整三包）；Rust 设计文档迁至 `rikkahub-core`（观察） |
| L3Hub | `007cd3e4e` → `350226522b3f`（12-27） | 47（47） | 浮动 dock/输入栏几何、侧边栏直达一级页、LWA P0–P4 旧布局与旧图像生成清理；`bfa2bd631` ProviderGuard 时段锁定边界（本仓无时段锁定功能，不适用）；`379926a39` Nav3 `saveable navigation entry keys`（小判据）→ 无新候选 |
| Eta | `043e9e95` → `379d7f53a2ab`（12-27） | 29（29） | `9e87d42d` 认领时推进 `next_run_at`（**本仓已有等价**）；`269500b0` 损坏/不可读 SKILL.md 隔离（**本仓主体已有等价**）；`su -mm` root 命名空间与 DMP SQLite 快照（不适用）；Mind 多源记忆、Magpie 网关、悬浮语音线（观察/不适用）→ 无新候选 |
| Kelivo | `561fcd0f1` → `00870b93dde0`（12-27） | 31（31） | `2c9c19d30` 不完整/重复客户端工具调用拦截（**本仓已有等价 + 判据**）；`70b792638` Kimi 托管搜索占位符过滤（判据）；分时费率 `db6428125`、按协议/key 分组路由 `1e4316f4c`、视频参考/可灵协议、会话归档保留期（观察）→ 无新候选 |
| NMoi | `264d2e1`（**锚点失效·历史重写**）→ `ff30ccf56743`（12-27） | 新链自根 `a53697ba` 起 **14**（含根） | `merge-base` 为空、全新历史；新链含 D624–D628（句柄泄漏/主线程开库修复、历史版本切换不删后续轮次、流式 Markdown 后台解析+节流、live/draft 传 State 防整页重组、benchmark 包）→ 判据对照，无新候选（锚点已按新根重建） |
| software-agent-sdk | `e463c498d` → `29b3f1b7f596`（12-27） | 12（12） | `4e5990987` condensation 从 Agent 移到 conversation（内部归属重构）+ deps/docs/ts-client abort → 不适用/观察 |
| OpenHands | `c7815b7b0e` → `9e2b45125477`（12-27） | 26（26） | 大量 deps bump + factories 示例卡片 + Web Canvas composer 同步 → 不适用 |
| billion-context | `2c66a1811` → `a1ced1cce320`（12-27） | 551（418） | egress/fold-carrier 锚定 rid 单调性（消除 #9555 502）、LaneArgs 中立签名与去 double-booking（自研代理内核演进）→ 不适用 |
| BiliPai | `2f6f85de9` → `0343aa504136`（12-26） | 32（31） | v0.15.2–0.15.5 播放器/直播/皮肤中心；`0343aa504`+`79430c129` 升 R8 9.6.3 与拆导航侧栏消 Release `VerifyError`、`421ba4b67` 子模块 compileSdk 37.2 → 判据记账，其余不适用 |
| archify | `bca5338f3` → `877e195f61f4`（12-27） | 12（12） | 官网 SEO 落地页与赞助商横幅 → 不适用 |
| dsh-go | `da15c4d81` → `2fd1604f8494`（12-27） | 3（3） | 渠道归档旧 APK 清理与外部 issue 表单回滚 → 不适用 |
| 零新增 13 源 | 见 18.3 | 0 | — |

**总评**：上游侧新候选 **5**（P2 `ded60289b` DiffView 截断、P2 `#2494` Web `<` remend 截断、P2 `0fd273067` 子集 MCP 改 URL 清 OAuth；P3 Temperature/TopP 逗号输入、P3 AnySearch）+ 需拍板 **4**（SIWC 三包、多工作区、MCP 技能 SEP-2640、`#2488` 密钥保险库）+ `#2469` 拍板项获 `#2492` 强化；**peer 侧新候选 0**；已有等价/主体等价（peer 侧）3 类；判据记账 6 条；零新增 **13 源**；锚点失效重建 **1 源（nmoi）**。本轮**只评不施**。

### 18.2 peer 已有等价与判据核对（对照本仓最新 HEAD）

> **2026-12-31 晚回写**：本轮 peer 侧新候选为 **0**，无 peer 候选挂账；上游侧新候选 5 与需拍板中的 3 项后续均已落地（`ef5f82e0fe`/`28a0e14a9d`/`d9e8648a19`/`3e67c182b0`/`31df575925`；`1da6f23bd6`/`aba5430bcb`/`41900b8f47`+`70b33a25df`），`#2488` Key 保险库拍板不做。

- **Eta `9e87d42d`（启动认领时推进 `next_run_at` 消 5 秒重复触发）→ 已有等价**：本仓 `ScheduledTaskDAO.kt:82` 的 `claim(id, seen, advanced, claimedAt)` SQL 为 `WHERE id=:id AND enabled=1 AND next_run_at=:seen` 原子更新 `next_run_at`（ONCE 走 `claimOnce` 认领即 `enabled=0`，`:85-89`），`ScheduledTaskExecutor.kt:89-91` 先 `taskRepository.claim(task)` 未认领成功直接跳过——多入口并发触发只会执行一次，覆盖 Eta 修复语义。
- **Eta `269500b0`（损坏/不可读 SKILL.md 隔离不阻断对话）→ 主体已有等价**：本仓 `SkillDirectoryScan.kt` `parseSkillDir` 对 `readText()` 与解析包了 `try/catch(Exception)` 返回 `Result.failure(ReadFailed)` 并打 `Log.w`（`:80-86`），`listInvalidSkillDirsIn` 单独列出不可识别目录，单个坏 skill 不阻断扫描。小差异记判据：严格有界 UTF-8、符号链接拦截（`isSymbolicLink`）、内置 skill 损坏时 `unlink` 自愈与同名 ZIP 原位覆盖提示；本仓未做这几项强化，但无「阻断对话」缺陷，不单列候选。
- **Kelivo `2c9c19d30`（不完整/重复客户端工具调用拦截）→ 已有等价 + 判据**：本仓 `GenerationToolExecutor.kt:332-343` 在发起时经 `loopGuard.record(toolName, signature)` 判重，命中 `Verdict.Loop` 时标记 `ToolLoopStopped` 通知并「stop this turn after applying results」（保留已执行结果、不重放整轮），失败调用按约束 `forget` 撤回记录（与 Kelivo「保留已派发结果不重放」同口径）。判据补充：Kelivo 明确**执行前校验参数为完整 JSON 对象**、流式 Responses input 按 call identity 对账、熔断时**撤回 pending approvals**；本仓 `loopGuard` 阈值与 pending 审批撤回联动可作后续核对点，不单列候选。
- **判据记账（6 条）**：
  1. **Kimi 托管搜索占位符不进回复与历史**（Kelivo `70b792638`）：托管搜索 intermediate placeholder 若原样落历史会污染上下文；本仓如接 Moonshot/Kimi 内置搜索占位需过滤。
  2. **Nav3 使用 saveable 导航 entry keys**（L3Hub `379926a39`）：避免进程重建/状态恢复时 entry key 不可保存异常；本仓 `Screen` 序列化键已有基础，作为恢复回归测试判据。
  3. **R8 `VerifyError` 治理**（BiliPai `0343aa504`+`79430c129`）：升 R8 至 9.6.3 + 拆分导航侧栏与底部覆层 composable 树解决 Release 启动 `VerifyError`；本仓 beta.31 R8 正常，若后续依赖批升级遇 `VerifyError` 可参照「先拆重组树、再考虑显式升 R8」顺序。
  4. **子模块 `compileSdk` 统一 37.2**（BiliPai `421ba4b67`）：避免 Release AAR 元数据检查失败；本仓当前 release 已验证通过。
  5. **聊天页 live/draft 传 `State` 避免每 token 整页重组 + 流式 Markdown 后台解析节流**（NMoi `e9eff754`/`7d0c2bba`）：本仓 12-20 性能批已做平滑节奏与增量渲染，作为后续长会话帧率对照基准（NMoi 自带 benchmark 构建变体思路亦可参考）。
  6. **fold carrier rid 须高于 in-flight 请求 mint**（billion-context `89f960cd3`）：代理网关折叠续传锚点 ID 与在途请求 ID 撞车致 502 的教训——本仓无该代理架构，仅记「标识生成单调性与命名空间隔离」通用判据。
- **L3Hub 其余 45 条**：集中在浮动 dock 接管全局操作、compact composer 44dp 几何、侧边栏整栈替换推页、OpenAGW 卡片与定时锁定 UI；本仓已有自己的双主壳 / HUB_RING / 权限三档线，且 `bfa2bd631` 依赖 L3Hub 独有 `ProviderGuard` 时段锁定，均不适用。

### 18.3 零新增的 13 源锚点（下轮核对用）

| 来源 | 当前 tip（本轮复核仍零新增） | 默认跟踪 ref |
|---|---|---|
| 华灯（目录 `rikkahub-sillytavern-android`） | `257df9a359f8` | `origin/huadeng` |
| Cuplivo（`cuplivo`） | `de1499c214be` | `origin/master` |
| SillyTavern | `b48ed9ad108d` | `upstream/staging`（直取 URL） |
| Miffan | `702c19a83545` | `origin/master` |
| purrcat | `0f891251eee0` | `origin/main` |
| MineChat | `32d4b05962a1` | `origin/main` |
| RP-Hub | `639b1309a381` | `origin/main` |
| bigeye | `18382b0902a0` | `origin/main` |
| agentd | `eb554bfa9b04` | `origin/main` |
| senera | `614b11176b0e` | `origin/main` |
| Yuihub | `08825f5a74e1` | `origin/master` |
| rikkahub-agent（目录 `rikkahub-agent-src`） | `a88f5854b4d2` | `origin/master` |
| SoLab（目录 `solab-open-source-2.3`） | `72d28b149f7d` | `origin/master` |

### 18.4 异常与方法论

- **NMoi 第三次历史重写（本轮首次发现其旧锚点失效）**：旧锚点 `264d2e1`（12-23）`merge-base --is-ancestor` 为假，且与 `origin/main` **`merge-base` 为空**（完全无共同祖先的全新历史）。新链最老提交为根 `a53697ba version 1.0`（2026-12-27 05:04），其上共 14 条提交至 `ff30ccf5`（含 D624–D628）。本轮起 NMoi 下轮锚点取 **`ff30ccf56743`**（新链 `origin/main`）。教训：历史完全重写时连 merge-base 都为空，`rev-list --count` 会因非祖先直接返回 `?`，必须先看 `--max-parents=0` 找新根。
- **OpenHands `origin` 镜像域名第三次出现解析问题隐患**：`origin` 仍为 `https://ghfast.top/https://github.com/OpenHands/OpenHands.git`，本轮沿用既定方案临时 `remote set-url` 为官方 URL + `--filter=blob:none` fetch `main` 后**立即恢复原 URL**（已核对恢复结果一致）。SillyTavern 仍无 `upstream` remote，直取官方 `staging` 写入 `refs/remotes/upstream/staging`。
- **其余 22 个 peer 克隆就地 `fetch origin` 一次通过**，祖先核验除 NMoi 外全部 `anc=True`。
- **并行工作提示**：本轮回写时本仓 HEAD 为 `dccde53276`（README 已由并行会话提交、beta.31 发布文档已由 `545f432923` 回填），工作树干净；本轮仅改评估文档与 memory，未提交。

## 十九、2026-12-29 全量克隆同步轮判决（上游 14 提交 + issue #2496–#2505 + 23 克隆复检）

> 范围：`<work>\projects` 本地克隆逐仓就地 `git fetch`（`-c http.proxy=` 直连；OpenHands 临时改官方 URL 后恢复、SillyTavern 直取官方 staging，见 19.4）。计数取「12-27 锚点..当前 tip」总数，括号内 `--no-merges`。证据级别：上游 14 提交逐条读 diff/说明并回本仓代码核对；Eta、Kelivo、NMoi、Cuplivo 为关键提交 diff/说明/决策文档级并回本仓核对；其余为标题级。上游 14 提交与 issue #2496–#2505 明细见 [upstream-analysis「2026-12-29 同步」](../planning/upstream-analysis.md)，本节不重复。**本轮只评不施**（只写评估文档与 memory，未改源码、未提交；评估时本仓工作树含并行会话未提交改动）。

### 19.1 各源同步点与增量

| 来源 | 12-27 tip → 新 tip | 新增（非 merge） | 结论 |
|---|---|---|---|
| 上游 RikkaHub | `ad431bc5b` → `4da52bd79`（12-29；`versionName` 仍 `3.4.1`） | 14 | 新候选 6（P2×4 + P3×2）、需拍板 2（云沙箱、自动审批）、不跟 1（新希望）、已有等价 1（skill-creator） |
| L3Hub | `350226522b3f` | 0 | 零新增 |
| Eta | `379d7f53a2ab` → `28c4cdd5a7f1`（12-29） | 7（7） | v4.0.4；`8dee21e3` MCP 图片卡（**承载主体本仓已有等价**，细项判据）；`23fe1c48` 上翻加载跳顶（本仓显式按钮方案不直接适用）；`92147219` provider HTTP 收口（观察）；其余 Miuix/deps/Magpie 不适用 → 无新候选 |
| Kelivo | `00870b93dde0` → `3ef8fec56737`（12-28） | 16（15） | `59739c507` 并行工具调用共享 stream index 隔离（**新候选 P2**）；`08e28b7d4` reasoning off 时允许自定义 JSON（观察/不适用）；其余键组/移动端/Windows/Linux 修复不适用 → 新候选 1 |
| NMoi | `ff30ccf56743` → `7b05098695cb`（12-29） | 43（43） | D629–D643；D630/D631/D641/D642 本仓已有等价；D629 长消息块级虚拟化、D640 预设对话信息观察；判据（D632/D635/D643）；forge/语音/唱歌引擎不适用 → 无新候选 |
| software-agent-sdk | `29b3f1b7f596` → `de083aaac0ff`（12-28） | 1（1） | 维护映射文档 → 不适用 |
| OpenHands | `9e2b45125477` → `0451ea0a9d61`（12-28） | 3（3） | vite/i18next/postcss 依赖 bump → 不适用 |
| billion-context | `a1ced1cce320` → `8faf5d9ba6f6`（12-29） | 110（79） | egress-plane 账本/折叠载体/幂等重发/分叉继承等自研代理内核演进 → 不适用（仅延续“标识单调、账本幂等”判据） |
| BiliPai | `0343aa504136` → `c4e5bdbaa6ce`（12-29） | 46（40） | v0.15.6–v0.15.8：播放器/弹幕/直播/本地音乐/BPX/AI 助手；UI 性能与滑块取整记判据 → 不适用/判据 |
| archify | `877e195f61f4` → `4e9bcf344738`（12-29） | 152（145） | 官网/SEO/基准/MCP 模板/渲染器全为图生成与网站线 → 不适用 |
| dsh-go | `2fd1604f8494` → `8d197d8a9f0f`（12-28） | 1（1） | 移动端本机引擎重启修复（其桌面运行时专属）→ 不适用 |
| 华灯（`rikkahub-sillytavern-android`） | `257df9a359f8` → `7c55768aaf6a`（12-28） | 10（9） | PanelBridge 回调重绑、酒馆懒分发对齐、宏空闲时长冻结、语音降噪、Web SPA 路由 → 不适用（域外，宏冻结记判据） |
| Cuplivo | `de1499c214be`（**锚点失效·再次重写**）→ `59b564124b96`（12-29，`6.6.0`） | 新链自 12-27 后 **9** | WebView+JS 插件系统、同步协议 17（路由模型与 key 组）、远程 DeepSeek Harness 助手、备份按 reader 命名、markdown 图片等 → 不适用/观察（Flutter 形态） |
| SillyTavern | `b48ed9ad108d` → `6b64ca89ea8f`（12-29，`1.20.2`） | 25（22） | 酒馆 Web 服务修复；过期会话保存拒写、向量索引并发串行/进度、图片重定向逐跳校验记判据 → 不适用/判据 |
| 零新增 11 源 | 见 19.4 | 0 | — |

**总评**：上游侧新候选 **6**（P2×4 + P3×2）+ 需拍板 **2**（云沙箱、自动审批）+ 不跟 1 + 已有等价 1；peer 侧新候选 **1**（Kelivo 并行工具索引隔离 P2）；已有等价 4 类（Eta MCP 图片主体、NMoi D630/D631/D641/D642）+ 判据 ~9 条；零新增 **11 源**；锚点失效重建 **1 源（Cuplivo）**。本轮**只评不施**。

### 19.2 peer 新候选与判据核对（对照本仓最新 HEAD）

> **2026-12-31 晚回写**：下方唯一 peer 新候选 Kelivo `59739c507` 已于 12-29 落地 `bd67c360d6`（+ 加固 `f3ecc43817`）并销账；上游 6 候选 + 2 拍板亦当日全部落地（见 upstream-analysis 12-29 节回写）。同轮 issue `#2497` 图片搜索经核实已于 12-26 `c7bbbd7661` 落地（更正原「未接」误判），`#2469`/`#2492` 已由 `c099d38624` 落地关闭。

- **Kelivo `59739c507`（并行工具调用共享 stream index 隔离）→ 新候选 P2（✅ 已于 12-29 落地 `bd67c360d6` + 加固 `f3ecc43817`，销账）**
  - 上游问题：OpenAI 兼容网关可让并行工具调用共用同一个流式 `index`；后续参数分片不带 vendor id，只凭 index 归属。Kelivo 此前 `_toolIdsByIndex` 首见 id 即绑定 index，第二个调用复用同 index 后，前一个调用的后续参数会被拼到后一个调用上（或反），静默损坏工具参数。
  - Kelivo 修法：`_slotByWireIndex` 与 `_slotByVendorId` 双映射、本地 slot 编号与 wire index 脱钩；已知 vendor id 优先按 id 续接同名调用，处理 id 迟到/轮换（`firstVendorId` 保留与旧 id 清理）；完整快照（非流式/整包）对账冲突时抛 `ToolCallInterruption.invalidArguments()`；测试 176 行。
  - 本仓现状：`ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsStreamDecoder.kt:52-99` 仍 `toolIdsByIndex[index]` + `toolId = id ?: getOrPut(index)`，后续无 id 分片会落到最后一次写入 index 的 id；同一 index 被网关并行复用时参数错配。适配约 0.5 天（解码器改双映射 + 快照对账 + 单测）。

- **Eta `8dee21e3`（MCP 图片卡）→ 承载主体已有等价 + 判据**
  - 本仓 `McpManager.kt:130,155` 已把 MCP `ImageContent` 落盘并转 `UIMessagePart.Image`，`ui/components/message/tools/ToolUI.kt:269`（ZoomableAsyncImage）与 `ChatMessageTools.kt:283` 已能展示工具输出图片；Eta 的 814 行独立 `ToolMedia` 时间线卡片/多图拼图/导出脱 JSON 属体验增强。
  - 判据：MCP 工具返回图片属不可信输入，落盘前应校验魔数/像素面积/大小上限（Eta 已做），并放宽 `tools/call` 响应上限以防大图被通用响应上限截断；`EmbeddedResource` 内嵌图像本仓尚未处理。
- **Eta `23fe1c48`（长会话上翻加载历史视口跳顶）→ 不直接适用 / 判据**
  - 根因是历史加载占位胶囊作为 LazyColumn 首项抢占锚点 + 自动补页级联。本仓 `ChatList.kt:864-875` 采用显式“加载更早”按钮 + 稳定 key（无自动预取占位行），不在同构路径；若未来改为滚顶自动加载，需采用“顶部悬浮胶囊 + 限制单帧前插步长 + 补页期间抑制同向上翻预取”口径。
- **Eta `92147219`（provider HTTP 统一入口）→ 观察**：纯重构（把 Anthropic/Gemini/Vertex 收口到 `ProviderHttp.execute`），无行为修正；本仓 ai 层各 provider 结构不同，不跟。
- **NMoi 已有等价 4 类**：
  - **D630 覆盖导入先留回滚副本** → 本仓 D596 ③ 已有 `safety_backup`（VACUUM INTO）+ `restore_applied/` 旧库三件套回滚；差异是 NMoi 覆盖导入的**全部数据目录**先建回滚副本，本仓若未来有覆盖整目录恢复需对照。
  - **D631 自动压缩判据从已提交会话现算** → 本仓自动压缩在 `ChatCompressionController`（`ChatService` 会话状态，已提交节点）上判定，不读界面 meter 缓存（同口径）；记录判据：阈值判据不得依赖 UI 防抖缓存。
  - **D641 助手系统提示词变量表** → 本仓 `PlaceholderTransformer.kt:63-110` 已有 `cur_date`/`cur_datetime`/`model_id`/`model_name`/`locale`/`timezone`/`system_version`/`device_info`/`battery_level` 等占位符表，按需替换。
  - **D642 每条用户消息末尾带发送时间** → 本仓 `TemplateTransformer.kt:87` 已用消息自身发送时间渲染、保证多次请求稳定（不破坏 prompt 缓存）；无独立 `appendSendTime` 开关（属产品取舍，不单列候选）。
- **NMoi 其余判决**：D629 长消息按块拆行 + LazyColumn 块级虚拟化（观察，性能长线）；D640 预设对话信息（观察，产品特性）；D632 发送失败按请求 id 判用户消息是否落库、D635 release R8 JNI 整类保留、D643 多 key 连删被旧快照盖回（本仓 SettingsStore 单写者原子更新，不适用，记判据：“连点删除的最后一把 key 不能被旧快照写回”）各记判据；D633 forge 蜜罐、D634/636/637/638/639 本地推理/唱歌/Transcribe 语音线不适用。
- **其余 peer 判据**：
  1. **宏/模板变量在同一生成轮内冻结**（华灯 `605f61a32`）：空闲时长等易变变量须在轮次开始冻结，避免同轮不同请求漂移打断缓存（本仓 `TemplateTransformer` 已按消息时间渲染，口径一致）。
  2. **拒绝过期会话保存**（SillyTavern `60dc8a4bc`）：晚到的旧快照保存不得覆盖更新版本；本仓会话保存/同步需保持“因果序后写赢”。
  3. **长耗时索引操作串行且进度不虚报**（SillyTavern `45bfe1d9d`/`9f6b770e9`）：重叠索引操作串行化、运行中不报 100%；对应本仓消息 FTS 重建/备份进度。
  4. **图片外链逐跳校验重定向**（SillyTavern `4d0313c95`）：自定义图片 URL 跟随重定向时逐跳检查，防 SSRF/DNS rebinding；本仓图片加载链路可对照。
  5. **大容器形状命中容差、全局壳层/覆盖层消除逐帧重组、滑块刻度取整与确认值统一**（BiliPai `30a000bdf`/`d8b914b68`/`c9c635605`）：UI 设计与设置数值一致性参考。
- **BiliPai / billion-context / archify / OpenHands / SDK / dsh-go / Cuplivo**：均无与聊天客户端可移植的通用候选；billion-context 仅延续“标识单调、账本幂等”判据，Cuplivo 新链 9 条（WebView 插件、同步协议 17、远程 DeepSeek Harness 助手、按 reader 命名备份等）均 Flutter 产品线，作观察。

### 19.3 零新增的 11 源锚点（下轮核对用）

| 来源 | 当前 tip（本轮复核零新增） | 默认跟踪 ref |
|---|---|---|
| L3Hub（`L3Hub-RikkaHub-Fork-WFadnf`） | `350226522b3f` | `origin/master` |
| Miffan | `702c19a83545` | `origin/master` |
| purrcat | `0f891251eee0` | `origin/main` |
| MineChat | `32d4b05962a1` | `origin/main` |
| RP-Hub | `639b1309a381` | `origin/main` |
| bigeye | `18382b0902a0` | `origin/main` |
| agentd | `eb554bfa9b04` | `origin/main` |
| senera | `614b11176b0e` | `origin/main` |
| Yuihub | `08825f5a74e1` | `origin/master` |
| rikkahub-agent（`rikkahub-agent-src`） | `a88f5854b4d2` | `origin/master` |
| SoLab（`solab-open-source-2.3`） | `72d28b149f7d` | `origin/master` |

（华灯 `rikkahub-sillytavern-android`、Cuplivo、SillyTavern 本轮有增量；下轮起按本轮新 tip 核对。）

### 19.4 异常与方法论

- **Cuplivo 锚点再次失效（第 N 次，历史重写/基线重置）**：旧锚点 `de1499c214be` `merge-base --is-ancestor` 为假，与 `origin/master` 的 `merge-base` 为 `04979dbd`；12-29 发布 `6.6.0` 并合并 `feat!: Cuplivo identity on the Kelivo v1.3.11 baseline` 后历史再次改写。本轮按新 tip `59b564124b96` 重建锚点，并以 `git log --since=2026-12-26` 枚举新链 9 条提交（`79f83f40c`…`59b564124`）。教训不变：每轮先 `merge-base --is-ancestor`，失效后按 `--since` + 新 tip 重建。
- **OpenHands `origin` 仍为 `ghfast.top` 镜像**：沿用临时 `remote set-url` 为官方 URL + `--filter=blob:none` fetch `main`，随后立刻恢复原 URL（已核对恢复一致）。**SillyTavern** 仍无 `upstream` remote，按官方 `staging` URL 直取 `refs/remotes/upstream/staging`。
- **其余 21 个 peer 就地 `fetch origin` 一次通过**；除 Cuplivo 外，12-27 锚点全部仍为祖先。
- **并行工作提示**：本轮 fetch 期间本仓工作树已有并行会话大量未提交改动（29 个文件，涉及 `WorkspaceRepository`、`PreferencesStore`、`ChatService`、`ChatVM`、`ChatPage`、`CrashHandler` 等）；本轮仅追加评估文档与 memory，未触碰任何源码文件、未提交。

## 二十、2026-12-31 全量克隆同步轮判决（上游增量 + issue `#2506–#2522` + 24 个 peer 克隆复检）

> 范围：上游 `d5ff9163d..80c0440ae`（2 提交，代码候选 0）+ 上游 issue `#2506–#2522`（上游代码与 issue 明细见 [upstream-analysis 12-31 节](../planning/upstream-analysis.md)）；peer 常规 23 克隆 + `Rikkahub-DC`（#21 首轮后首纳入复检）共 **24 个 peer 克隆**就地 `git fetch`（只更新远端跟踪引用，不动任何本地分支/工作树）。计数括号内为 `--no-merges`；增量均先跑 `merge-base --is-ancestor` 校验。证据级别：上游 2 提交与 issue 全量读说明/正文并回本仓代码核对；华灯 4 条全读 diff 并回本仓同名文件核对；L3Hub 关键提交（`328a27822`/`6ede7c324`/`1ca52633f`）读 diff 核对；Eta/NMoi/BC/Cuplivo/BiliPai/dsh-go/RP-Hub 为关键提交标题+统计或 diff 抽样。**本轮只评不施**（未改源码、未提交文档；评估时本仓 HEAD `cc21a7f0fe` 工作树干净）。

### 20.1 各源同步点与增量

| 来源 | 上轮锚点 → 新 tip | 新增（非 merge） | 结论 |
|---|---|---|---|
| 上游 RikkaHub | 上轮评估点 `d5ff9163d`（本地 `upstream/master` 旧 ref `4da52bd79` 已同步推进）→ `80c0440ae`（12-31，`3.5.1`） | 2 | 代码新候选 0（STA1N 换域名与 README 横幅本仓均不适用）；issue `#2506–#2522` 侧 **P2×1（`#2522`）+ P3×1（`#2517`）** |
| L3Hub | `350226522b3f` → `1ca52633f1`（12-31） | 12（12） | `328a27822` 本地工具目录 lazy → 本仓不同构免疫 + 判据；`6ede7c324` Unicode 大小写偏移 → 判据；`1ca52633f` Room 新列声明末尾 → 判据；其余 per-conversation 文件夹绑定/子代理 turn-based 重构与任务树/注入控制/摘要搜索观察 → 无新候选 |
| Eta（链重排） | `28c4cdd5a7f1`（**锚点非祖先**，merge-base `ff71595cbd8e`）→ `fbeb93f09d`（12-31，`v4.0.5`） | 按 `ff71595c..origin/main` 13（13） | `228138f4` `show_image` 展示图与 `read_image` 读图职责分离（判据/观察，本仓工具输出图片已可卡片展示）；`50486a19` GUI Agent 跨轮视觉上下文缓存（判据：未变截图句柄复用省视觉 token）；其余模型预设精简/v4.0.4 重打/引导页/Miuix 与构建环境不适用 → 无新候选 |
| Kelivo | `3ef8fec56737` | 0 | 零新增 |
| NMoi | `7b05098695cb` → `aa1d6cec5c`（12-30） | 15（15） | D644 Vertex 多端点/API 路径/模型级覆盖、D646 服务账号换 token（PEM 先解 DER 本仓已有等价）、D645 子代理三工具与 job 表去冗余字段（判据）→ 无新候选 |
| software-agent-sdk | `de083aaac0ff` | 0 | 零新增 |
| OpenHands | `0451ea0a9d61` | 0 | 零新增 |
| billion-context | `8faf5d9ba6f6` → `a1e66d5a70`（12-31） | 129（110） | TurnStrategy 回合对齐折叠、移除最近消息保护 `cbd9a701d`（自研代理内核演进/激进折叠对照）；`878e7f235` 未变历史保持 wire 字节形状、`140234ca0` 压力分组按 token 非 chars、`4988b0a32` 已覆盖区间作 ref-map hole → 判据 3 条，不搬代码 |
| BiliPai | `c4e5bdbaa6ce` → `10742da314`（12-31，`v0.16.2`） | 46（46） | `ca64bd38c` 主线程阻塞看门狗、`f183450ce` WebView Cookie 刷盘与弹窗生命周期 → 判据 2 条；其余播放器/弹幕/直播/BPX/订阅分类/液态玻璃 Dock/AI 伴读不适用 → 无新候选 |
| archify | `4e9bcf344738` | 0 | 零新增 |
| dsh-go | `8d197d8a9f0f` → `f23b35dda1`（12-31） | 1（1） | 主机切换与会话恢复/设备操作与伙伴交互大合并 PR（Flutter 多端运行时专属）→ 不适用（主机切换需保留会话上下文判据） |
| 华灯（`rikkahub-sillytavern-android`） | `7c55768aaf6a` → `35bfcd6d16`（12-30） | 4（4） | **`b2dd7dea6` 流式未知/畸形 annotation 容错 → 新候选 P2（部分同构）**；`35bfcd6d1` PPTX 页码数值排序 → **本仓已有等价**；`950485999` 搜索随协程取消请求 → 核出本仓 `Call.await()` 缺取消联动，**新候选 P3**；`d9ec4ded1` 卡片 span 重叠观察 |
| Cuplivo | `59b564124b96` → `8a46981b53`（12-31） | 12（11） | 本轮祖先关系正常未再重写；WebView 插件 conversation slots、draft 挂载丢弃、render await 上界 → 异步桥接判据 1 条（已并入 §二）；其余 Flutter 插件产品特性/Windows 触控板修复不适用 |
| SillyTavern | `6b64ca89ea8f`（`staging`） | 0 | 零新增 |
| RP-Hub | `639b1309a381` → `1a51cdb061`（12-29） | 1（1） | STA1N 换 `cdn.sta1n.cn`（本仓无源不适用）+ 旧 URL 识别别名（判据已入 §二） |
| 零新增其余 13 源 | 见 20.3（连同 Kelivo/SDK/OpenHands/archify/ST 共 **15 源零新增**） | 0 | — |

**总评**：上游代码提交新候选 **0**；上游 issue 侧新候选 **2**（P2×1 `#2522`、P3×1 `#2517`，明细在 upstream-analysis §3）；peer 侧新候选 **2**（**华灯 `b2dd7dea6` 流式/非流式 annotation 畸形字段容错 P2**、**搜索 `Call.await()` 协程取消联动 `call.cancel()` P3**，均为 1 小时级小件，可打包半天内落地）；已有等价 **3 类**（华灯 PPTX 数值排序、NMoi PEM 解 DER、Eta 展示图承载）+ 不同构免疫 **1 类**（L3Hub `LocalToolOption.all`）+ 判据 **约 10 条**（核心 6 条已沉淀进 §二）；24 个 peer 克隆中有增量 **9 源**（约 243 非合并，含 Eta 重排后新段口径）、零新增 **15 源**；锚点失效重建 **1 源（Eta）**；Cuplivo 本轮锚点正常。

### 20.2 peer 新候选与重点核对（对照本仓 HEAD `cc21a7f0fe`）

- **新候选 P2-A：华灯 `b2dd7dea6` 流式 `parseAnnotations` 畸形字段容错（约 1 小时，可与下面 P3-B 打包半天）** ✅ **已实施 `9171484858`（12-31 本地提交，未 push）**
  - 华灯改动：`ChatCompletionsStreamDecoder.parseAnnotations` 对非 object 元素用 `jsonObjectOrNull ?: return@mapNotNull null`；`type` 改 `annotation["type"]?.jsonPrimitiveOrNull?.contentOrNull`；`title`/`url` 改 `jsonObjectOrNull`/`jsonPrimitiveOrNull`；未知或缺失 type 一律 `else -> null`，不再 `error(...)`。
  - **本仓现状（部分同构，未完全覆盖）**：
    - 流式 `ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsStreamDecoder.kt:265-280`：已对未知字符串 `type` 走 `else -> Log.w + null`（这一半已有），**但**第 266-267 行 `annotation = element.jsonObjectOrNull` 后未判空（元素为字符串/`null` 时 `annotation?.get("type")` 为 null 触发 `error("type is null")`），且 `type` 缺失/`null`/非 primitive（如 `"type":{}` 时 `.jsonPrimitive` 抛 `IllegalArgumentException`）都会直接炸掉整轮流；`annotation["url_citation"]?.jsonObject` 与 `title`/`url` 的 `.jsonPrimitive` 在字段类型漂移时同样抛异常。
    - 非流式 `ChatCompletionsAPI.kt:1040-1053` 有完全相同的 `element.jsonObjectOrNull`（已安全）后 `annotation["type"]?.jsonPrimitive?.contentOrNull ?: error("type is null")` 与 `title`/`url` `.jsonPrimitive` 裸取（非流式会抛异常导致整次非流式回复失败）。
  - **修法**：两处统一改全链 `jsonObjectOrNull` / `jsonPrimitiveOrNull`（`element.jsonObjectOrNull ?: return@mapNotNull null`、`type` 可空后 `when(type)` 未知/缺失走 `else -> null` 并保留日志，`url_citation` 内部字段全部 `OrNull` 兜底 `""`）；保留本仓 12-29 落地的并行工具槽位隔离逻辑不动。补测试：含 `{}`、`{"type":{}}`、`null`/字符串元素、`url_citation.title` 为数字/对象、正常 `url_citation` 混合的流式 delta 与非流式 message——断言文本与非 `stop` 结束原因不丢、合法引用保留、脏项跳过。现有测试目录尚无 `ChatCompletionsStreamDecoderNullTest.kt`（仅 `ImageTest`/`ToolSlotTest`），可新建独立测试类避免与并行改动冲突。

- **新候选 P3-B：搜索 `Call.await()` 补协程取消联动（华灯 `950485999` 触发核对，约 1 小时）** ✅ **已实施 `06f9678306`（12-31 本地提交，未 push；含 `common.http` 同根 `await` 与 Bocha/Zhipu/Exa/DeepSeek 阻塞 `.execute()` 一并改异步及取消异常透传）**
  - 华灯 `950485999 fix(search): cancel requests with their coroutine` 修复搜索请求不随协程取消的问题。
  - **本仓核对**：共享扩展 `Call.await()`（[SearchService.kt:520](../../search/src/main/java/app/androidrik/search/SearchService.kt)）用了 `suspendCancellableCoroutine` + `enqueue`，**未写 `continuation.invokeOnCancellation { cancel() }`**——协程取消时 HTTP 请求仍在后台继续跑完（占连接、带宽与配额）。该扩展被 Brave、Doubao、Firecrawl、Grok、Jina、Kimi、LinkUp、Metaso、Ollama、AnySearch 等十余个搜索服务共用，一处修复全部受益。
  - 另 Bocha、Zhipu、Exa、DeepSeek 等少数路径直接调阻塞 `newCall(request).execute()`（如 `BochaSearchService.kt:74`、`ZhipuSearchService.kt:73`），若处于 `withContext(Dispatchers.IO)` 中同样不会随取消中断阻塞 IO。
  - **修法**：`Call.await()` 第一行加 `continuation.invokeOnCancellation { cancel() }`（注意在 `enqueue` 前注册，防协程进入即已取消的竞态）；把阻塞 `.execute()` 的搜索源改为走统一 `Call.await()`（或至少包 `withContext` + 取消关 call）。补单测：取消 `launch { call.await() }` 后断言底层 OkHttp `Call.isCanceled()` 为 true。注意 okhttp MockWebServer 单测确认断开时取消语义。

- **本仓已有等价（peer 侧 3 类）**
  - **华灯 `35bfcd6d1` PPTX 页码数值排序**：本仓 `PptxParser.kt:488-492` `slideEntries` 已 `sortedBy { entry.name.substringAfterLast("slide").substringBefore(".xml").toIntOrNull() ?: Int.MAX_VALUE }`，并专门注释修复了 `substringAfter("slide")` 误命中目录名 `slides/` 的陷阱，比华灯 fallback 更完善。
  - **NMoi D646 Vertex PEM 先解 DER 再交密钥构造**：本仓 `ai/.../providers/vertex/ServiceAccountTokenProvider.kt:134-140` 已实现 PEM 去头尾换行后 `Base64.getDecoder().decode` 得 DER，再交 `PKCS8EncodedKeySpec(der)`，无 Rust `ring` 字节格式坑。
  - **Eta `228138f4` `show_image` 图片展示承载**：Eta 区分 `show_image`（把本地图片作为卡片展示给用户）与 `read_image`（把图片读入模型视觉上下文）。本仓没有 `read_image` 工具（模型看图走消息 Image 附件），且 MCP/工具输出图片已落盘并经 `ToolUI`/`ChatMessageTools` 卡片展示；独立的 `show_image` 小工具列为观察不列候选。

- **不同构免疫（L3Hub `328a27822`）**
  - L3Hub 的坑是 `sealed class LocalToolOption` 的 `companion object` 里直接 `val all = listOf(JavascriptEngine, TimeInfo, ...)`，外部先初始化子类（如 `Assistant` 默认参数引用 `TimeInfo`）时触发父类 `<clinit>` 提前执行 `all` 列表初始化，读到尚未赋值的子类 `INSTANCE` 从而混入 `null`。
  - **本仓不同构**：`app/.../data/ai/tools/local/LocalToolOption.kt` 是带 `@SerialName` 的 `@Serializable sealed class`，**没有 `companion object`、没有 `all` 字段**；UI 目录 `thinConfigurableTools` 是 `ChatConfigSheet.kt` 顶层私有 `val`（仅在界面组合初始化时求值），与 `Assistant` 默认列表之间不构成 `<clinit>` 环。仅记 §二 通用判据防未来新增 companion 目录时踩雷。

- **其余 peer 判据补充（已在 §二 或此处留痕）**
  - **BC `878e7f235`/`140234ca0`**：折叠重组后未变历史消息保持原 wire 字节形状（按消息 id 连续性分组 run），否则前缀缓存全废；折叠压力分组按 **token** 计量而非字符数（`140234ca0`）。BC `cbd9a701d` 直接移除最近消息保护区属其代理内核激进演进，本仓保留最近消息保护更稳，作对照观察。
  - **BiliPai `ca64bd38c`/`f183450ce`**：主线程阻塞看门狗（本仓有 PerfOverlay 指标面板但无独立主线程阻塞检测/反馈分享闭环，记设计参照）；WebView Cookie 同步写盘离主线程、弹窗 WebView 生命周期与宿主解绑（防泄漏与刷盘卡顿）。
  - **NMoi D645/D644**：子代理 job 表去掉无人读的字段（后台账本只存消费方实际读取字段，减少膨胀与旧快照误导）；Vertex 多端点/模型级 API 路径覆盖（本仓 Vertex 已支持服务账号与自定义 baseUrl，模型级路径覆盖属小配置项，观察）。
  - **L3Hub 子代理线与文件夹绑定**：`5f19b4199` turn-based 子代理工具替代 delegation + `300bd419c` 子代理任务树 + `1b5b58e7f` 会话级工作区文件夹绑定 + `7d7574190` 背景取色按 map 可见性——本仓子代理体系自研，均作观察不跟。
  - **Cuplivo / dsh-go / Eta 其余**：Cuplivo WebView 插件 `conversation slots` 与迟草稿挂载（核心判据「异步 await 设上界、迟到按版本丢弃」已入 §二）；dsh-go `f23b35dda` 主机切换恢复会话（多平台 Flutter 客户端专属，判据：切换后端/主机时显式校验会话所属 hostId 防串会话）；Eta `50486a19` 跨轮视觉上下文缓存（多轮 GUI 截图未变复用句柄，省视觉 token，`phone_use` 可对照观察）。

### 20.3 零新增的 15 源锚点（下轮核对用）

| 来源（本地目录名） | 当前 tip（本轮复核零新增） | 跟踪 ref |
|---|---|---|
| Kelivo（`kelivo`） | `3ef8fec56737` | `origin/master`（`gh-proxy.com` 镜像 URL 直连 fetch 通过） |
| software-agent-sdk（`software-agent-sdk`） | `de083aaac0ff` | `origin/main` |
| OpenHands（`OpenHands`） | `0451ea0a9d61` | `refs/remotes/origin/main`（origin 仍为 `ghfast.top`，本轮用官方 URL 显式 refspec 直写该 ref） |
| archify（`archify`） | `4e9bcf344738` | `origin/main` |
| SillyTavern（`SillyTavern`） | `6b64ca89ea8f` | `refs/remotes/upstream/staging`（官方 `staging` 直取） |
| Miffan（`Miffan`） | `702c19a83545` | `origin/master` |
| purrcat（`purrcat`） | `0f891251eee0` | `origin/main` |
| MineChat（`MineChat`） | `32d4b05962a1` | `origin/main` |
| bigeye（`bigeye`） | `18382b0902a0` | `origin/main` |
| agentd（`agentd`） | `eb554bfa9b04` | `origin/main` |
| senera（`senera`） | `614b11176b0e` | `origin/main` |
| Yuihub（`Yuihub`） | `08825f5a74e1` | `origin/master` |
| rikkahub-agent（`rikkahub-agent-src`） | `a88f5854b4d2` | `origin/master` |
| SoLab（`solab-open-source-2.3`） | `72d28b149f7d` | `origin/master` |
| Rikkahub-DC（`Rikkahub-DC`，#21，本轮新纳入常规复检） | `3a1dfbd99f` | `origin/master` |

（`L3Hub`、`Eta`、`NMoi`、`billion-context`、`BiliPai`、`dsh-go`、`华灯`、`Cuplivo`、`RP-Hub` 9 源本轮有增量，下轮按 20.1 新 tip 核对。）

### 20.4 异常与方法论

- **Eta 分支历史重排（锚点第 2 次异常，类型不同于 Cuplivo 清空重写）**：旧锚点 `28c4cdd5a7f1` 不再是 `origin/main`（`fbeb93f09d`）祖先，`merge-base` 为 `ff71595cbd8e`（2026-12-29 16:21 +0800）。12-29 已评的 `92147219`/`8dee21e3`/`23fe1c48` 在新链中仍位于 `ff71595c` **之前**（committer date 显示为重排提交日期），`ff71595c` 之后的首条为 12-29 20:44 的 `228138f4`（`show_image`）。故本轮增量取 `ff71595cbd8e..origin/main`（13 非合并）而非盲用旧锚点差集，避免把已评过的 `show_image` 之前内容重复计入。下轮锚点直接用新 tip `fbeb93f09d`，若再非祖先先 `merge-base` 定位最近已评提交。
- **BiliPai 直连 TLS 握手失败**：`git -c http.proxy= fetch origin` 报 `schannel: failed to receive handshake`，改 `git -c http.proxy= fetch https://gh-proxy.com/https://github.com/jay3-yy/BiliPai.git +refs/heads/main:refs/remotes/origin/main` 一次通过并更新 `origin/main`（**不改 `origin` URL 配置**）。
- **OpenHands / SillyTavern 免改 remote 配置**：本轮 OpenHands 用 `git fetch https://github.com/OpenHands/OpenHands.git +refs/heads/main:refs/remotes/origin/main --filter=blob:none`（官方 URL 直连成功），不再像前两轮临时 `remote set-url` 再恢复；SillyTavern 同样用官方 URL + `+refs/heads/staging:refs/remotes/upstream/staging` 显式 refspec，两个仓库的 `remote.origin.url` 均保持原值未动。
- **只 fetch 不动工作树**：所有 peer fetch 均用 `git -C <clone> fetch` 或显式远端 ref 更新 `refs/remotes/...`，未执行 `pull`/`merge`/`checkout`，未触碰各克隆当前检出的分支（例如 `nmoi` 本地检出 `toolchain/agp9-neomix` 保持不变）。

## 二十一、2026-12-31 晚 全量台账销账回写（源码 + git 历史逐项核对）

> 本轮只核源码与提交历史做台账销账，不改历史评估快照、不改业务源码。上游 issue 与 `upstream-analysis` 侧的逐项总表见 [upstream-analysis 文首「2026-12-31 晚 台账销账总回写」](../planning/upstream-analysis.md)；本节汇总 peer 侧与跨文档旧挂账的最终销账口径。

### 21.1 已落地 / 已有等价（销账）

| 旧挂账 / 原候选 | 当前核实结论与提交 |
|---|---|
| 12-31 peer 新候选 2（华灯 annotation 容错 P2、搜索 `Call.await()` 取消联动 P3）+ 上游 issue 候选 2（`#2522`、`#2517`） | **全部已实施并本地提交（未 push）**：`9171484858`（含非流式与流式两处、混合畸形测试）、`06f9678306`（另修 `common.http` 同根 `await` 与 Bocha/Zhipu/Exa/DeepSeek 阻塞 `.execute()`）、`2ef669ff48`、`9773f8579d`；评估文档归档 `5d090d8e5c` |
| 12-29 peer 唯一新候选：Kelivo `59739c507` 并行工具共享 stream index 隔离（§19.2 P2） | **已落地 `bd67c360d6`（12-29）**（槽位与 wire index 解耦），同日加固 `f3ecc43817`（连续匿名工具调用隔离与历史 ID 映射保留） |
| 12-20 peer P3 三件（§16.2 #6/#7/#8）与上游侧 5 个 P3 + 需拍板悬浮窗 | 全部已落地：SavedState `8dad2e6c43`、`reasoningTokens` `7530f0c06e`、瞬态文案 `4ea122e441`；上游侧 `6a4582876c` / `d8cd94848f` / `e7b19646dc` / `c2c3398256`、悬浮窗 `61d87656e3` |
| 12-27 上游侧 5 候选与 3 项拍板大特性（§十八） | 全部已落地（见 §18.2 回写块），peer 侧本轮新候选为 0；`#2488` Key 保险库拍板不做 |
| L3Hub #10「SSH 凭据解不开时清理」（§12.1 第 3 项左半，长期挂账） | **已落地 `a67a95c89e`（12-25）**：`SshCredentialSanitizer.dropUnreadable` 在备份恢复/Keystore 密钥失效解不开密文时剔除目标与跳板凭据并回报重输，`WorkspaceSshEditorPage` 提供重输引导 |
| Eta 首轮 §13.1 #2（即旧编号 #23）签名工具回合禁止压缩 | **已落地 `9db3cceffb`（12-20）**，后续 `7572e79410` 修复「签名工具与最终答复同消息」误锁 |
| Eta 首轮 §13.1 #4（旧编号 #25）AlarmManager 单闹钟调度 | **已落地 `a6ab803625`（12-20，提交说明即标注 Eta 首轮候选）**：全局单一 `PendingIntent`（固定 request code）+ `earliestArmTarget` 选最近到期点覆盖重排 + `setAlarmClock`/`setExactAndAllowWhileIdle`/`setAndAllowWhileIdle` 降级。§15.7 旧文「本仓按任务各排一个闹钟」系当日晚些时候提交前的快照，已更正 |
| Eta 首轮 §13.1 #5（思考关闭剥离 custom body 覆盖键） | **已落地 `997066840d`（12-20）**：`Request.kt` `stripReasoningOverrides` 递归清理 `thinking`/`thinking_budget`/`enable_thinking`/`reasoning_*` 等覆盖键并保留结构化输出与工具参数，附 `CustomBodyReasoningStripTest` |
| Eta 首轮 §13.1 #1（旧编号 #22）中断工具批次补桩 | **请求侧已有等价（核心风险销账）**：`ToolResultBalancingTransformer`（`506f869012`）对无结果调用合成 `"do not re-run it automatically, ask the user first"`（`_meta.synthesized=true`）防拒收与模型自动重跑副作用工具；差异仅在「不写回持久会话」，持久化补桩降为可选增强 |
| §14.2 #1 会话代理字符容错、#2 Google 目录缺 `supportedGenerationMethods` 防御 | #1 **已落地 `f232a63ed3`**（`SurrogateUtils` 写库前 `replaceLoneSurrogates` + `decodeSqliteJson` 有界无歧义修复，已接入会话节点/字段解码）；#2 **已有等价**（`ModelCatalog.kt:212` `(row["supportedGenerationMethods"] as? JsonArray).orEmpty()` 安全降级） |
| 12-12 搁置的需拍板「IM 模式首页」 | **已落地** `9d9d3f6892`（阶段 1，12-20）+ `6463d14820`（阶段 2 预览列与宽屏双栏，DB v91） |

### 21.2 核实后仍开（未实施 / 未拍板 / 暂缓 / P3 观察）

1. **敏感工具身份级瞬态化**（Eta 首轮 #24 / §13.1 #3，P2）：仍未实施，需拍板敏感工具清单与默认开关（这是 Eta 首轮 5 项里唯一仍开的正式候选）。
2. **出站敏感文本过滤 / 落盘明文凭据原地脱敏**（§16.3，L3Hub `6fc592b62` + NMoi `64871d9`）：仍未拍板未实施（改用户数据策略风险高）。
3. **百炼 `fun-asr-realtime` 经典 DashScope 协议**（上游 `#2460`）：未实施，需真实 API Key 联调（详见 upstream-analysis C 节）。
4. **大依赖批升级**：12-09 挂账未做，需按当前版本矩阵重评。
5. **用户拍板暂缓 / 产品决定不做（非默认待办）**：TodoWrite 回执瘦身（12-12 候选 7，暂缓）；L3Hub 联网隔离 seccomp（产品决定未做）；`#2488` API Key 保险库与 Thinking Machines 图标（已明确不做/跳过）。
6. **P3 观察小件（源码核实未做，不主动推）**：§14.2 #3 状态栏回顶按前台页分派、#4 用量热力图按天筛选、#5 LaTeX 装饰表格/盒子；以及 ~~MCP 自定义超时（`#2519`）~~（已于 12-31 晚落地 `085226dfb4`）、MCP 手动图标（`#2515`）、日历改/删（`#2512`）、端侧离线 TinyASR（`#2506`）、持久化版 `TOOL_INTERRUPTED` 补桩等。

## 二十二、2027-01-01 NMoi 专项增量判决（`aa1d6cec5c..901f3e65`，14 提交，D647/D648）

> 范围：NMoi `origin/main` 经 `ls-remote` 核对仍为 `901f3e65e9edccc7ccc389ce3c77ccde1c535390`；相对 12-30 已评估锚点 `aa1d6cec5c` 新增 14 提交（12-31 23:13 至 01-01 10:45）。逐文件评估见 [nmoi-agent.md §13.10](../references/other-projects/nmoi-agent.md)。**总评：新候选 2（P2×1、P3×1）；实施 0；其余为已有等价、不同构或文档/测试。**

### 22.1 本轮新候选

| 优先级 | 来源 | 候选 | 判据与落点 |
|---|---|---|---|
| **P2** | NMoi D648 `c0cb9a40` | **持久化报错块**：终态生成失败保留为可关闭的会话内提示，记录类别/状态码/错误文本，但不进入模型上下文 | NMoi `Part::Error` 由 `Storage::append_error_message` 追加、`wire.rs` 跳过、`dismiss_error` 已读；取消与主动停止不挂。本仓 [ChatErrorReporter.kt](../../app/src/main/java/app/androidrik/rikkahub/service/ChatErrorReporter.kt#L15-L16) 只存内存，[ErrorCard.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ErrorCard.kt#L116-L117) 默认约 5 秒消失；[UIMessagePart.kt](../../ai/src/main/java/app/androidrik/ai/ui/UIMessagePart.kt#L73-L181) 无持久化错误。可扩展现有 `uiNotice`（[UiNotice.kt](../../ai/src/main/java/app/androidrik/ai/ui/UiNotice.kt#L15-L87)）而非照搬 Rust 类型；红线是出向请求整条跳过「只剩报错」的消息，不能剥 part 后留下空 assistant；取消/停止不记失败。 |
| **P3** | NMoi D648 `c0cb9a40` | **子代理运行状态查询** `sub_agent_status {job_id}` → 终态/原因 | NMoi 的 `SubAgentHost::status` + FFI job 表 `reason` 支持按 job id 查询 `running/done/failed/cancelled`。本仓 [SubagentTools.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/SubagentTools.kt#L50-L110) 已有 `runId/status/summary/error`，[`list_agents`](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/SubagentTools.kt#L268) 只列预设；主路径由完成通知与 `await_background_tasks` 驱动。可选补只读查询，不改成轮询，优先级低于报错块。 |

### 22.2 已有等价 / 不吸收 / 不同构

- **D648 重试编排、流式重试、进度提示**——已有等价：本仓 [RetrySetting](../../ai/src/main/java/app/androidrik/ai/provider/ProviderSetting.kt#L21-L27) 的任意 `delaysSeconds` 阶梯支持全局/单提供商覆盖，并保留半截输出草稿；[withGenerationRetry](../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationRetryPolicy.kt#L27-L94) 已做重试预算、多 Key 转移、零输出重试、等待状态；[GenerationErrorPolicy.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationErrorPolicy.kt#L29-L92) 已处理可重试状态、`Retry-After`/准入限流、内容风控、鉴权与半截输出。公式/时刻表编辑器、独立网络开关收益低，不立项；并发抖动仅留作以后可选小增强。
- **D647 B1/B2 编辑与附件事务、幂等回执**——不同构：NMoi 就地改单元并提交后删文件；本仓是会话实体 + 消息版本树，旧分支仍引用附件。附件回收已有 [deleteFilesWithReferenceCheck](../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationRepository.kt#L1008-L1025) 保护消息与草稿引用，不按 NMoi 删文件模型改造。
- **D647 B3 定时任务串行/条件回执**——已有等价且约束更细：本仓 [ScheduledTaskDAO.kt](../../app/src/main/java/app/androidrik/rikkahub/data/db/dao/ScheduledTaskDAO.kt#L36-L96) 的 `claim`/`claimOnce` 以 `WHERE next_run_at = :seen` 乐观锁认领，另有单次快照校验及 `deferFollowUp` 防覆盖新重排。
- **D647 B4 恢复前核对**——已有等价：本仓 [PendingRestoreStore.kt](../../app/src/main/java/app/androidrik/rikkahub/data/sync/PendingRestoreStore.kt#L14-L50) 已由 D596 吸收 fail-closed、marker 最后写、头/大小校验、`baseDigest` 与回滚。
- **D647 B5 游标按单元**——不适用：本仓消息树/懒加载窗口无 unit `first_seq/MAX(seq)` 结构。
- **D647 S1 搜索下推**——已有等价：本仓 [MessageFtsManager.kt](../../app/src/main/java/app/androidrik/rikkahub/data/db/fts/MessageFtsManager.kt#L225-L254) 已在 `LIMIT 50` 前用 `assistantIds` 过滤。
- **D647 S3 世界书原子写 / S11 备份预检忙碌**——NMoi Android 本地状态机修复，本仓路径不同，本次未发现同构缺口，不立项。
- **D647 S4 工作区不数文件**——已有异步口径：本仓 [WorkspaceVM.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/workspace/WorkspaceVM.kt#L57-L72) 在 `viewModelScope` 后台补算 `diskSize`，列表不阻塞。
- **D647 S7 计量按内容指纹 + 锁不跨 IO + 代次收结果**——通用并发判据（旧异步结果不得覆盖新指纹、锁不跨 IO、失败不记指纹）；本仓顶栏用量走 `produceState`，未发现同构竞态，记账不立项。
- **测试/clippy/文档/发版**——`9481dd0d`、`ee4e9a99`、`d9561257`、`8850d130`、`3ed848a6` 为 D648 后续修复与测试；`80b70507`、`154f72f9`、`e9424269` 为验证与 v1.1 发版记录；无候选。

### 22.3 review-followups 是未做计划，不是新能力

`901f3e65` 的 `notes/design/review-followups.md` 明列上游尚未实施的 S2/S8/S11/S6/S5/S9/S10 及若干剩余项，不计入本轮功能增量。S2 本仓已有 `PersistedTextFieldState` 本地权威 + 离开页 flush；S8 的 `PageCache`、S11 的 `LogFile` 在本仓无同构对象；S5/S9/S10 强绑定 NMoi FFI/页面树/终端锁。**S6（D629 长消息块级虚拟化）仍为未实施性能观察项**，与既有长线判断一致，不升级为正式候选。

## 二十三、2027-01-01 NMoi 上下文管理、安全设计与隐私专项判决（基线 `901f3e65`）

> 范围：只读审查 NMoi 的 `crates/core/src/{budget,router,archive,compress,facts,images,view_media,overflow,degenerate,tokens,secrets,forge*,shell*,policy,proxy*,mcp,workspace}.rs`、Android `Vault.kt` / 备份加密 / Manifest / 网络安全配置及 `notes/`，对照本仓现有实现与既有用户决定。逐项证据见 [nmoi-agent.md §13.11](../references/other-projects/nmoi-agent.md)。**结论：本仓已有输出压缩、压缩覆盖阶梯、锚定文件访问、Shell 分档审批与图片淘汰；不重复立项。真正新增待拍板为 P2 校准项 1 个、P3 多模态 1 个；既有落盘凭据治理 P2 获得更强的参考实现。**

### 23.1 候选增量

| 优先级 | 候选 | 判据与边界 |
|---|---|---|
| **P2（并入既有）** | **工具输出落盘/归档写入时凭据脱敏**，补全既有「出站敏感文本过滤 / 落盘明文凭据治理」 | 本仓 [ToolOutputCompressor.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/ToolOutputCompressor.kt) 的分级降级/原输出回取已强，但组件本身未见凭据脱敏调用；先核对调用链，再前移到写原输出副本和送去总结之前。NMoi `ArchiveEntry::capture` 只在归档写入等窄路径调用 `redact`，普通正文/最新小输出仍原样；其 `validate.rs` + `heal.rs` 可作既有落盘修复候选的参考（深度检查四类文本保存面、手动原地脱敏、重建归档 ref/哈希/物化文件）。NMoi **没有现成通用出站 DLP**，策略仍需本仓拍板。 |
| **P2（校准项）** | **自动压缩先扣固定开销** | NMoi `Budget::with_reserve_fixed` 方向正确，但只在定义/测试；生产 `crates/ffi/src/turn.rs:731-745` 只传窗口与输出预留，固定成本为 0，缓存回本函数也未见生产调用。本仓应先复核聊天自动压缩比例是否计入系统提示、工具 Schema、常驻世界书；若是，先扣最坏固定占用 + 输出预留，再以真实 usage 验证，不照搬公式和阈值。 |
| **P3** | **媒体上下文扩到视频/音频/PDF，分类限额** | NMoi `images.rs` 已真实覆盖四种，默认 20/4/4/4、硬顶 100，同类淘汰、临时额度、`view_media` 按模型能力准入并给替代方案；清单纯进程内存是局限。本仓 [ContextImageEvictionTransformer.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/transformers/ContextImageEvictionTransformer.kt) 目前只处理 Image，可扩类并明确状态归属。 |
| **P3（观察）** | **流式退化早期止损** | NMoi `degenerate.rs` / `agent.rs` 实际只裁 reasoning 的 n-gram 重复段，不中止正文生成；n=5、连续 20 次、最少 2000 词门控，CJK 按字切词。可作本仓回合间 loop detector 的补充观察，不列大项。 |

### 23.2 已有等价 / 不立项（防重复）

- **上下文压缩/输出治理**：本仓 [ToolOutputCompressor.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/ToolOutputCompressor.kt) 已有四级降级、头尾保护、关键原子索引、`/tool_outputs` 原输出回提，且失败不改工具执行结论；[CompressionLadder.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/compression/CompressionLadder.kt) 已有硬事实覆盖闸、取消不降档、确定性兜底。NMoi R4 `prior_read` 生产未填（只路由普通工具结果），`reserve_fixed` 未接线，缓存回本模型未形成闭环；这些都是判据/方向，不是可宣称已验证的现成收益。
- **token 估算**：NMoi 仍存在校准估算器与字符近似多把尺子，L2 文档自标未真端点取样；本仓官方 DeepSeek 词表 + 磁盘计数缓存已足够，不移植其校准工程。
- **文件与命令审批**：NMoi `workspace.rs` 根 fd + `openat(O_NOFOLLOW)` 是好设计，但本仓 `AnchoredFileAccess` 同向；NMoi `shellask` 超时拒绝/会话内存规则值得肯定，但 `shellguard.ask=false` 连 deny 也放行，内置硬拒绝仅两条；本仓 [ShellCommandApproval.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ShellCommandApproval.kt) 的 DANGEROUS 强制确认 + 复合命令拆解不弱于它，不照搬黑名单模式。

### 23.3 安全与隐私判决

- **真实强项**：Android `Vault.kt` 的 Keystore AES-GCM、按文件独立密文、文件名 AAD、随机临时文件/串行、StrongBox 优先、旧格式升级后关闭回落；`SecretHandle` 不 Clone、日志不输出全文、Drop 清零（前 6 字符指纹与运行期内存残留边界另记）。Forge 网关仅回环 + 随机前缀 + 丢弃外部鉴权头 + 服务端注入 + 读写独立授权 + 不记令牌审计 + 诱饵蜜罐，是凭据不交给不可信进程的优秀范式。
- **真实隐私闭环**：归档写入时脱敏（12 类凭据、URL userinfo 先处理、报告只留类别/长度）；存储深度体检（`validate.rs`）发现明文只报 Warning、不回显片段，`heal.rs` 手动修复时重建归档 ref/哈希/引用与物化文件。可选整包备份加密用 PBKDF2-HMAC-SHA256 21 万轮 + AES-256-GCM、header AAD、流式、先认证后发布；默认不加密导出，默认包含 Vault 密文；安全开关不进备份，`allowBackup=false`。未发现 Sentry/Crashlytics/广告分析 SDK。
- **不能夸大为边界**：PRoot 与 App 同 UID，不是容器隔离；完整 secrets broker/sandbox/云同步设计稿未实现，`notes/secrets.md` 顶部状态已过时（以 Vault/Forge 代码为准）。NLog 无统一脱敏，错误消息可能带服务端回显。`contains_secret` 未接导出，脱敏不是 DLP：只覆盖归档 capture、手动 FFI、库修复等窄路径，不覆盖所有正文/最新小工具输出/日志/附件/PII；请求降级只改请求副本，原入库消息未全部重写。
- **网络/权限风险**：NMoi `network_security_config.xml` 全局 `cleartextTrafficPermitted=true`，并非只允许本地；Manifest 的 `MANAGE_EXTERNAL_STORAGE` 使获准的系统 shell/提示注入影响超工作区；Shell/MCP stdio 默认继承父环境，若凭据在环境变量会暴露。**本仓同样全局明文并信任用户 CA**，这是共同的加固机会，不是从 NMoi 可借鉴的已有优势，需另行最小范围评估。
- **不做/不重开**：`#2488` API Key 保险库已由用户拍板不做，NMoi Vault 仅作安全对标；Forge 网关仅作未来终端/Agent 使用 Git 凭据时的长期架构参考，不列当前小改项。

> 台账同步：[未决清单 §C](../planning/upstream-analysis.md) 更新为 9 项。
