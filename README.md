<div align="center">
  <img src="docs/icon.png" alt="App Icon" width="100" />
  <h1>RikkaHub Neomix</h1>

基于 [RikkaHub](https://github.com/rikkahub/rikkahub) 的**非官方**定制版 —— 原生 Android LLM 聊天客户端（多提供商 / Agent 工作区 / 群聊与 IM 模式 / UI 设计语言 / HTML·SVG 交互卡片 / 三类记忆 / 实验性插件）

[English (上游原版 README)](README-en-origin.md)
</div>

> ⚠️ **非官方 fork**：与上游 [rikkahub/rikkahub](https://github.com/rikkahub/rikkahub) **无从属关系**，上游不处理本项目的问题；
> 本项目由个人维护，代理、S3、MLTS等部分功能未经测试，**不承诺及时响应**。AGPL-3.0 许可，保留上游 `LICENSE` 与出处。
> **本仓有意不接 issue**，反馈请走 [💬 Discussions](https://github.com/Fantasycvh/RikkaHub-Neomix/discussions)（详见下方「与上游的关系 → 反馈渠道」）。
> 应用显示名 **Neomix**（仓库名 `RikkaHub-Neomix`），包名 `app.androidrik.rikkahub`。
> **发布**：正式版 **`v1.0.27`**（`1.0.27 (294)`）；最新预发布 **`1.0.28-beta.31`**（`1.0.28-beta.31 (336)`，2026-12-27，tag 与 arm64 APK 已上架，说明见 [`docs/releases/1.0.28-beta.31.md`](docs/releases/1.0.28-beta.31.md) 与 [Releases](https://github.com/Fantasycvh/RikkaHub-Neomix/releases)）。
> **beta.31 要点**：HTML/SVG 统一交互卡片与随包本地绘图库（RikkaGeo 几何 / RikkaChem 化学 / RikkaDiag 电路·交换图·量子线路），**移除 TikZ 原生编译链**（历史 TikZ 保留只读 SVG 回放与固化回填）；划选引用追问、SSH 工作区文件卡片与技能、中心圆环输入与权限三档 / 会话级配置覆写（DB 91 → 92，**迁移后不支持降级回旧版**）、精简设置层级、导出防截断 / 防 OOM 与统一命名、DeepSeek 图片搜索。
> **Nightly**：滚动预发布 **`Nightly Build`**（`nightly` 标签随构建移动，最近构建 2026-12-27）承接尚未进版本号的 `master` 提交；IM 模式、可切换 UI 设计语言与悬浮窗层等已随 beta.30 发布，交互卡片与本地绘图库等已随 beta.31 发布。
> **APK**：**自 `1.0.28-beta.7` 起随 release 提供预编译 APK**（仅 arm64-v8a，见下方「下载与安装」）；更早的 `1.0.28-beta.1`…`beta.6` 与 `v1.0.27` 仅 tag、无资产。
> **tag 前缀**：`v1.0.0`–`v1.0.27` 带 `v`，**自 `1.0.28-beta.1` 起不再带 `v`**。

## 📌 与上游的关系

- **基线**：分叉自上游 `2c980642`（`2.4.5`）。本仓历史 = **上游真实提交（哈希未变）** + 本项目定制提交；上游主线已发布 `3.4.1`（2026-12-21；本仓同步台账已评估到 `ad431bc5b`，2026-12-27，上游版本仍 `3.4.1`），本仓不追上游版本号，只逐条评估吸收。
- **跟进方式**：不整体合并上游；按需人工评估后**选择性吸收**（关键修复 / 低成本高价值功能），提交信息中标注来源。
  逐条评估记录与「不吸收」的理由见 [`docs/upstream-analysis.md`](docs/upstream-analysis.md)。
- **发布前重写**：本项目在私有仓迭代，公开前对**包名**与**提交身份**做了重写，因此历史短哈希与私有仓不同——
  文档中出现的旧短哈希无法在本仓定位，请用提交信息关键词检索（见 [`docs/README.md`](docs/README.md)）。
- **不回推上游**：上游明确不接受 PR，故本项目改动不回推。
- **预编译包**：**自 `1.0.28-beta.7` 起**随 release 提供 arm64-v8a APK（见下方「下载与安装」与 [Releases](https://github.com/Fantasycvh/RikkaHub-Neomix/releases)）；更早版本只有 tag，需自行构建。签名为自签密钥，**换密钥会导致无法覆盖升级**。
- **反馈渠道**：本仓**有意不接 issue**（GitHub 里 issue 功能是关的）。使用问题、功能想法、以及「上游是否也有该问题」的确认，请到
  [💬 Discussions](https://github.com/Fantasycvh/RikkaHub-Neomix/discussions) 讨论。
  **属于上游 RikkaHub 本身的 bug / 功能，请提到 [上游仓库](https://github.com/rikkahub/rikkahub/issues)**——本项目是非官方 fork，与上游无从属关系，上游也不处理本仓的问题。
- **Pull Request**：本仓**不整体合并上游、也不回推上游**，PR 只接受「**小、可验证、带测试**」的改动。
  动手前请先读 [`CONTRIBUTING.md`](CONTRIBUTING.md)，PR 模板会自动带出自查清单。

## ✨ 本项目定制功能

外置语言包的制作与导入示例见 [语言包目录与文件结构](docs/samples/language-packs/README.md)（[English](docs/samples/language-packs/README.en.md)）。

在继承上游全部能力的基础上，本项目做了以下定制。

> 不在下表的两类：①**吸收自上游**的修复与功能；②**上游同样具备**、只是实现来源不同的能力。两者都归入下面「核心功能（继承上游）」。

> **版本标注**：下表条目均已包含在最新预发布 `1.0.28-beta.31`（或更早版本）中；`master` 上的后续提交会进入滚动预发布 `Nightly Build`。

**对话与生成**

| 功能 | 说明 |
|---|---|
| 🩹 **半截回复保留与重试分流** | 弱网/断流失败时保留已有内容为可编辑草稿（阈值可配）；按失败类型分流（仅零输出失败换 key / 重试），有 fallback 时压缩主模型重试预算以快速切换 |
| 🧠 **自动上下文压缩** | harness 式检查点压缩：轨迹只追加、可展开回看可编辑、编辑自动失效、参数可配置档 |
| 👥 **多助手群聊** | 2–8 位助手同群，侧栏「聊天｜群聊」并排页签；成员身份隔离（各自人设 + 群内公开正文），支持点名 / 依次 / 邀请发言 / 多成员点名，群级模型与思考档位可覆盖；群级 × 成员级双层工具授权、主持人模式与发言次数 / 请求数 / 总 Token / 活跃时长四维预算；群公开记忆独立库（64 条上限）；群聊可安全删除并管理群内图片（beta.27–28） |
| 🎯 **主动执行** | goal 连跑（`goal_set` / `goal_complete` + 轮末自唤醒 + 轮次上限）、定时任务 CRON 触发与任务级模型绑定；跟进议程与跨夜调度、记忆卡片时间线与一次性主动跟进（beta.27–28） |
| 🎬 **媒体生成扩展** | 新增 Google、OpenRouter、阿里云、火山、MiniMax、APIMart 提供方，支持 MiniMax-H3 视频模型；会话内连续创作与可恢复任务（beta.26 / 29） |
| ⌨️ **斜杠命令与流式滚动** | 分组补全弹窗与 11 个高频斜杠命令（发送时盲打解析、多 Skill 叠加，定时任务支持 `/skill`）；流式滚动三态：跟随底部 / 锚定回复开头 / 不滚动（beta.26） |
| 💾 **会话草稿持久化** | 输入草稿按会话持久化，切走再回来不丢；IM 首页显示草稿徽标与预览；草稿文字纳入备份（`drafts.json`，仅文字不含附件，覆盖模式清文字留附件，beta.31） |
| 📊 **上下文容量面板** | 剩余/占用/上限 + 预计可容纳轮数 + 上下文组成明细 + 一键压缩；标题旁占用读数；输入栏指示器细条/圆环可切换 |
| 🧮 **真 tokenizer** | cl100k BPE 精确 token 计数（估算、统计、预算判定同源），后台预热 + 启发式兜底 |
| 🧷 **消息引用** | QQ 式引用（快照 + ID 双存、输入框预览卡、点击跳转、队列携带）——对应上游 issue #1906，**上游 2026-10-01 以「AI 看不到引用、本质都是文本」为由 closed as wontfix，未实现** |
| 🖼️ **会话内生图工具** | 模型可在对话里直接生图（`generate_image`），**结果渲染在工具卡里**、不进消息上下文（下一轮不会被当输入图再发一遍）；默认零审批 + 单次 ≤4 张 / 每轮 ≤2 次硬上限（失败不计「花钱次数」但计入尝试上限），助手级审批可选；没配生图模型就不注册该工具——对应上游 issue #2123，本仓自行实现 |
| 🏷️ **生成来源标注** | 每条回复末尾可选显示实际「路由 · 模型」（默认关，多中转核对/成本归因）——对应上游 issue #1805，上游尚未实现 |
| 🔍 **拼装预览与缓存诊断** | 发送前提示词逐段归因（Tier 1–4，可点注入段跳到产出条目、工具 schema 独立成段）；缓存稳定性三档分组；**前缀分叉诊断**（对比上次/本次请求，定位缓存断点并估算可命中前缀） |
| 🖱️ **划选引用追问** | 选中回复中的任意文字即可引用并追问（上游 issue #2255，本仓自行实现；beta.31） |
| 🧼 **纯净请求** | 请求级助手/模型收敛、工具覆写剔除、Transformer 白名单与纯历史投影，可选保留最小工具集（默认关；beta.30） |
| 🎛️ **权限档位与会话级覆写** | 权限三档「只读 / 常规 / 全放行」（只读不注册写入、命令、设备控制与任务变更工具；常规按既有审批逐项判定；全放行跳过动态审批但仍守工作区可写边界与预算）；会话级模型/思考等配置真覆写（独立思考按钮只改当前会话）、运行态控制台（beta.31） |
| 🖼️ **图片搜索扩展** | 适配 DeepSeek Search API 图片搜索：以文搜图、以图搜图与区域框选（实验性；beta.31） |
| 🧩 **HTML / SVG 交互卡片引擎** | 沙箱隔离渲染消息内 HTML / SVG 可视化（`html-card` 与 `svg` 围栏，助手级四档模式：跟随全局 / 渲染全部 / 仅显式卡片与 SVG / 禁用仅源码）；视口同时活跃卡片上限 1–4（超出自动休眠）；外部资源仅代理公网 HTTPS 图片/字体/样式表（拦截外部脚本并防内网探测）；卡片交互桥与状态持久化；`chart_display` 可选离线 Web 图表（Chart.js）+ 原生图表故障回退（beta.31，接替 TikZ 链路） |
| 📐 **本地绘图库（替代 TikZ）** | 随包提供纯本地 **RikkaGeo**（几何）、**RikkaChem**（化学）、**RikkaDiag**（电路、交换图、量子线路）绘图库，离线 HTML/SVG 渲染、不依赖 TeX 编译；可视化卡片引导开关替代原 TikZ 提示引导；历史 TikZ 改为只读 SVG 回放与源码卡，支持一键「重绘回填 / 原位卡片固化」与默认开启的预览归档保护（beta.31；原 `libtex_poc` / Tectonic 原生编译链已移除） |

**Agent / 工作区**

| 功能 | 说明 |
|---|---|
| 🤖 **子代理系统** | 独立上下文（信封隔离父对话注入）+ 对话内派发 + 升级到人审批 + 并行上限 + 上下文预算 |
| ⚙️ **工作区后台任务** | `run_background / status / kill` 三工具 + 完整输出落盘 `.tasks/` + 30 分钟时长上限 + 可见性 UI |
| 🧯 **护栏与预算** | LoopGuard 三档制（严格/标准/宽松）+ rootfs 单轮字符/步数预算 + 子代理并行上限——全部可配 |
| 🖥️ **SSH 工作区增强** | SSH 文件卡片支持打开、分享与导出（按需 SFTP 下载 + 元数据校验，#2470）；SSH 工作区按需调用手机端技能并经 SFTP 传送依赖文件（#2480）；工作区文件页支持新建目录与多选导入（beta.31） |

**知识与提示词**

| 功能 | 说明 |
|---|---|
| 📚 **RAG 知识库** | 跨库向量检索工具 `search_knowledge_base`（per-KB 嵌入模型、导入即解析入库） |
| 🧾 **正则与世界书增强** | 兼容 SillyTavern 正则，可从角色卡、预设与 JSON 导入；世界书粘滞 / 冷却状态按会话保存，审批续跑时序修正（beta.29 / 29.1） |
| 🎭 **SillyTavern 深化** | 官方语义的世界书（多源扫描 / token 预算 / 次要关键词）、ST 预设导入、角色卡 V1 兼容、注入位置批量迁移（缓存友好）、世界书种子三重迁移 |
| 🧬 **三类记忆（画像 / 话题 / 事务）** | **借鉴**业界「按用途给记忆分型」的思路（Claude 式文件记忆的分层做法；本仓不采用其文件形态，只借「按用途分三类」这个维度），把它作为记录上的第二维度加在现有单表与四层注入框架上：`PROFILE` / `TOPIC` / `TASK` 分型，画像与话题按打分注入，事务有 open / done / dropped 生命周期；整理器按类型校准并支持 `complete` / `drop` 提案，记忆页可按类型筛选、查看容量与恢复元数据；助手级「整理时可调整类型」默认关，开启后仅凭新轮次用户证据改类，未完成事务仍不可改 |
| 🗂️ **文件记忆** | 助手级记忆文件库：空闲整理范围可配、可参考历史聊天记录、时间提醒；可将选定文件固化到当前会话或该助手的全部会话（见「备份与数据」及「借鉴」的思路说明） |
| 🤝 **共享记忆库与取证** | 记忆库支持按条目授权、按助手共享（现有记忆不会自动共享）；带来源的记忆取证视图；记忆工具审批显示修改前后对比；别名召回、记忆星图与容量 / 恢复元数据（beta.27 / 29.1） |
| 📥 **助手记忆导入导出** | 助手记忆支持导出与导入；导入前按预览版本校验、解析移出主线程，避免大库卡 UI（beta.31） |

**扩展（实验性）**

| 功能 | 说明 |
|---|---|
| 🧩 **插件系统（实验性）** | 借鉴 BiliPai 的能力声明 + 授权模型：**JSON 规则插件**（宿主规则引擎解释执行，按条件做输入/输出改写）与 **JS 单文件插件**（QuickJS 沙箱，单次调用超时、日志截断、跑完即销毁）；导入支持「链接」或「粘贴源码」，安装前逐项确认能力（网络 / 历史读取 / 会话写入 / 注册工具 / 输入改写 / 输出改写 / 插件存储），装后可在详情页撤销；JS 出站网络只走受控网关——清单声明 `networkHosts` 作正向白名单，内网/环回/保留地址一律硬拦截；插件页可启用/停用/卸载，插件可注册自己的工具调用 UI 渲染器。**实验性**：插件 API 与 manifest 字段可能变动，不保证向后兼容 |

**网络与提供商**

| 功能 | 说明 |
|---|---|
| 🔑 **提供商多 Key** | 每 key 独立输入框 + 启用开关 + 拖拽排序（列表顺序=优先级，首个=首选）；失败转移覆盖 401/403/429、余额耗尽、TPM/RPM 限流（含中转站 SSE 流内错误无状态码形态）——仅零输出失败换 key（半截保留草稿不换）；搜索侧同套结构 |
| 🛟 **备用模型链（fallback）** | 主模型整轮失败自动切备用重跑；助手级 > 全局默认两级，引用失效自动回退 |
| 🏷️ **启停与真删除** | 提供商/模型/助手/ASR/TTS 均可停用（不阻断既有使用）与真删除（悬空引用保护 + 迁移兼容） |
| 🔄 **模型拉取反馈增强** | 自动拉取模型列表、失败显示错误卡 + 重试、候选模型搜索/全选添加 |
| 🗑️ **提供商模型批量管理** | 模型列表支持多选批量删除与一键清空（含确认弹窗，保护悬空引用同单删） |

**备份与数据**

| 功能 | 说明 |
|---|---|
| 💾 **备份加固** | 兼容上游原版包名（`me.rerere.`）备份自动迁移；大文件加固（STORED 采样 + S3 分片 8MB + 单遍哈希 + 空间预检/字节级进度 + 换库前完整性校验）；生成的图片纳入备份；待恢复库校验 SQLite 完整头并 fsync 持久化后才写 marker，合并导入记录基准摘要（期间本机库变更则作废本次换库并提示「导入已过期」，beta.31）；覆盖恢复先合并暂存 WAL 再清理 SSH 凭据（beta.31） |
| 📦 **对话导入导出** | 自家格式 zip + 附件原字节往返（导入即换新 id）+ 统一导入器 + 导出留存区（TTL 自动清理）；支持导入 **DeepSeek 官方导出包**（前置判重：重复导入跳过已有会话、不重复落盘附件）与 **Chatbox v2 ZIP 备份** |
| ⭐ **收藏管理增强** | 基础收藏继承上游，本项目增量：标签筛选/管理页、排序切换、双向侧滑撤销 |
| 📡 **局域网双向同步** | 两台设备同一局域网配对后双向收敛：自签证书 SHA-256 指纹即设备身份、PIN + 二维码配对；内容寻址差量传输（只传变了的会话与附件、分段续传）；`updateTime` 新者胜、并列按哈希定序防震荡，败者留冲突分支不丢内容；会话删除经墓碑传播（保留 30 天），附件删除仍走引用计数保护。两台 Android 15 实体设备验收（借鉴 Cuplivo，见「借鉴」） |
| 🗄️ **本地自动备份** | 加密 zip 快照写入用户选定的 SAF 目录（卸载不丢）：冷启/resume 延迟检查、按天频率、保留 N 份 + 上周/上月各留一份、容量上限、内容无变化指纹跳过、失败指数退避（成功才提示）；「管理副本」页可恢复 / 删除 / 导出（借鉴 Kelivo，见「借鉴」） |

**稳定性与安全**

| 功能 | 说明 |
|---|---|
| 📝 **日志落盘** | 请求日志可落盘 `files/logs`，敏感请求头双重脱敏 |
| 🛡️ **协议与限流纪律** | Gemini 内置搜索与客户端工具混合调用保持轮次、顺序与思考签名（对应上游 #2464/#2482）；HTTP 429 按 `Retry-After` 等待、流式错误保留 HTTP 状态码与限流来源；HTTP 524 后不再自动重发；安全模式崩溃报告补复制反馈引导（beta.31） |

**界面**

| 功能 | 说明 |
|---|---|
| 🎨 **自定义主题增强** | 三件：① 主题内核——`CustomTheme` 支持调色风格（9 种 MCU Variant）与对比度级别（0/0.5/1.0），取色器支持 HEX 直输；② **角色覆写（全局层）**——浅色/深色各五槽位（背景/主文字/次文字/控件强调/用户气泡），叠加在动态取色/预设/自定义**任意基底**之上，强调色作新 seed 重生成 12 个配色角色，WCAG 对比度 <4.5 预警；③ **外观快照导入导出**——主题 + 外观设置一体化，兼容旧版裸主题 JSON（实现参照 BiliPai，见「借鉴」） |
| 🪞 **轻量个性化（聊天页）** | ① **头像框**：六档 Canvas 预设（无/单环/渐变环/双环/虚线环/光晕）+ 两档自定义（正方形透明中框 PNG 素材导入 / JSON 参数框实时预览）；② **输入栏背景图**：选图自由裁剪 + 透明度可调，与玻璃/模糊互斥；③ **思维链样式**：三档预设（卡片/引用条/极简）+ JSON 自定义（容器/强调/圆角/时间线）；④ **方案分立保存**：头像框方案、思维链方案各自存档 |
| 🧩 **代码块一键设为助手** | 会话内 JSON 助手卡即点即用 |
| 🔎 **设置全局搜索** | 全量设置项索引 + 独立搜索页、双入口；入口为「设置」大标题下的**正文搜索框**。匹配逻辑（含别名/关键词）抽成纯函数并单测覆盖 |
| 🧹 **移除上游营销** | 移除应用内更新检查、赞助入口/捐赠页/启动次数赞助弹窗、导出图片中的 `rikka-ai.com` 品牌水印 |
| 🌐 **外置社区语言包** | ZIP 导入 / 导出、预览、占位符与未知键校验、缺词回退，应用与 Web UI 动态生效，安全模式可重置（beta.27） |
| 🎨 **可切换 UI 设计语言（beta.30）** | 统一组件样式层（进度 / 加载 / 悬浮工具栏 / 开关 / 卡片 / 弹层 / 输入栏 / 头像等）：Material You Classic、MD3 Expressive、Minimal、HyperOS、iOS、Engineering 六套风格，聊天、抽屉、设置与预览一致；跨风格个性化覆写按字段继承。 |
| 🎯 **中心圆环输入与双主壳** | 输入交互支持标准底部动作行与「中心圆环」（HUB_RING 手势底栏）切换，切换保留草稿与焦点，支持双击圆环返回；主壳模式支持「IM 工作台 / 经典抽屉」与统一空间转场（beta.31） |
| 🔠 **代码/终端字号与全屏阅读器** | 代码与终端字号独立调节（修复倍率跳变竞态）；新增全屏代码与表格阅读器；设置页与经典抽屉可查看并编辑用户资料；设置与助手详情层级精简、超长设置页拆解（beta.31） |

## 🧪 未在设备上验证（从上方清单移出）

以下功能**已实现**，但在本项目的开发记录里**没有真机 / 端到端验证**（或明确标注待验证），故不计入上方「定制功能」。
补验清单与逐条状态见 [`docs/handoff-2026-09-04.md`](docs/handoff-2026-09-04.md) §三.6「验证债」（**该节最后刷新 2026-10-12**）。

| 功能 | 状态 | 为什么单列 |
|---|---|---|
| 🛟 **会话加载守卫** | 已实现 | 属防护性改动，真机未复现触发场景，无验证条目 |
| 🌐 **两层代理** | 已实现 | 设计文档明确「**待用户真机验证**」（需真实 SOCKS5 / HTTP 代理） |
| 🛡️ **MCP 加固**（mTLS 客户端证书） | 已实现 | 无验证条目（连接错误三分类另有真机通过） |
| 🐕 **后台保活**（KeepAlive / WifiLock） | 已实现 | 开发记录中无验证条目 |

**部分未验证**（主体已真机验证、个别子项有缺口）：

- **子代理系统**：Phase 1 真机验证通过；**并行上限拒绝、预算耗尽优雅停仅单测**，真机待验。
- **备份加固与互通**：备份体系重构 / 空间预检已真机验证；**S3 远端同步部分未经验证**（含大文件 8MB 分片）。
- **TTS 朗读浮窗**：权限声明与非 Activity 宿主崩溃已修，**实播未测**。

## 🎨 核心功能（继承上游）

- 🎨 Material You 设计 + 🌙 深色模式
- 📦 Workspace：基于 proot 的 Linux Agent 运行环境
- 🖥️ 终端多 Tab（会话管理 + PTY 动态标题）
- 🔄 多 AI 提供商：自定义 API / URL / 模型（OpenAI、Google、Anthropic 兼容接口）
- 🖼️ 多模态输入（图片、文本、PDF、Docx）
- 🖼️ 输入区图片预览：输入框里的图片点开即可全屏查看，多图左右滑动切换，预览内可进画板在当前图上绘制（2026-10-20 吸收上游 `bc4a6f47e`）
- 🎨 图像生成（Imggen）
- 🎙️ 语音（TTS / ASR）
- ⏯️ 消息队列（生成中连发自动入队）
- 🖥️ Web 访问，多平台使用
- 🛠️ MCP 支持（含 OAuth 授权、工具 schema `$defs` 内联展开）
- 📝 Markdown 渲染（代码高亮、LaTeX 公式、表格、Mermaid）
- 📊 图表工具（`chart_display`：折线 / 柱状 / 散点；本仓已扩展可选离线 Web 图表与原生故障回退，见上方「定制功能」）
- ✨ ExpressivePopup（Material Expressive 动效弹层）
- 🗂️ 模型列表折叠（按供应商分组）
- 🧭 模型元数据自动补全
- 🪾 消息分支 / 🔍 搜索能力（Exa、Tavily、智谱、豆包、LinkUp、Brave、Perplexity 等）
- 🧩 提示词变量 / 🤖 Agent 自定义
- 🧠 类 ChatGPT 记忆功能 / 📝 AI 翻译 / 🌐 自定义 HTTP 请求头与请求体
- 🔌 强制 HTTP/1.1 开关（2026-12 吸收上游 `a257c2561e`）
- 🪟 悬浮窗层（`:ui` 模块 `OverlayWindow` / `DraggableOverlay`，2026-12 借鉴上游实现）
- 📦 内置技能（skill-creator 等随包内置）
- ☁️ 备份与恢复（S3 / WebDAV / 本地）/ ⭐ 消息收藏 / 📤 分享 / 📊 统计
- 💌 SillyTavern 角色卡导入

## 🙏 借鉴与参考的应用 / 项目

本仓的功能大量吸收了同类优秀项目的做法。**只在「核实过源码或文档、并确实据其改进自己实现」时才列在这里**；
每条都注明「借鉴了什么」，评估过程与逐条结论见 [`docs/peer-apps-benchmark.md`](docs/peer-apps-benchmark.md)。
致谢以下项目及其作者（排名大致按借鉴程度）。

| 项目 | 来源 | 借鉴了什么 |
|---|---|---|
| **RikkaHub** | [rikkahub/rikkahub](https://github.com/rikkahub/rikkahub) | 本仓的上游基线；上游修复与功能按需**人工逐条评估后选择性吸收**（不做 ff-only 同步，改动不回推上游） |
| **Yuihub** | [xiaoyuili/Yuihub](https://github.com/xiaoyuili/Yuihub) | 借鉴最多的一家：记忆打分校准 + 字符预算、被动提取管道的组织方式、整理器（先落库再删源 / 幂等）、工具结果投影无损回环校验。**其「记忆语义检索上线一天即整套删除」也被本仓引为「不做语义检索」的独立佐证**。另有一处**逐文件移植**（2026-10-31）：工作区镜像站两件套——rootfs 下载测速 + 包管理器一键换源（`PackageMirrors.kt` 系，仅改包名、品牌串与标记文件名；DB/Repository/UI/提示词接线为本仓适配），见 [`docs/references/other projects/yuihub.md`](docs/references/other%20projects/yuihub.md) §四.9 |
| **SillyTavern** | [SillyTavern/SillyTavern](https://github.com/SillyTavern/SillyTavern) | 世界书/提示词注入与预设体系（Tier A/B 系列落地）、ST 宏运行时移植；其余按需 |
| **bigeye**（Aria-EQ） | [suanrongqieqiezi/bigeye](https://github.com/suanrongqieqiezi/bigeye) | **记忆分层注入的原型**：`_anchors` 的「身份锚点、极小配额、恒在场」是 **L1 的原型**，`recall()` 的五因子工作集（relevance 作乘数）是 **L2 的由来**——本仓把「天生恒在场 / 天生每轮变」这套分层**显式映射到注入位置**；`recall_guaranteed` 的**确定性通道 + 禁 AI 自填**被照抄为锚点的入选与提拔纪律（`MemoryRepository` / `MemoryEntity` 内注明了出处行号）；免衰减免淘汰对应其 `IMPORTANCE_PIN_THRESHOLD`。**反面教训**：其 `MAX_OBS_PER_PAGE` 配置项零引用、与注释矛盾，被本仓引为「配置项必须有测试钉住」的对照。另有一条**已落地**（2026-10-16）：其「探索/落地二分」的循环守卫 —— 补的正是本仓 `ToolCallLoopGuard` 抓不到的那个维度（「重复 ≠ 无进展」）。落成「规则提醒」：三条规则（打转自查 / 缺计划催规划 / 预算 ≥80% 催收尾）在**对话尾部**注入提醒（默认开、三档可配、不落库）。设计与取舍见 [`docs/design/completed/design-rule-engine.md`](docs/design/completed/design-rule-engine.md) |
| **华灯**（rikkahub-sillytavern-android） | [MiaoWuNYA/rikkahub-sillytavern-android](https://github.com/MiaoWuNYA/rikkahub-sillytavern-android) | 工具输出「投影无损回环校验」原则、R8 序列化 keep 纪律等（另有一项 Jev 契约仍待评估） |
| **SoLab** | [MT 论坛开源帖](https://bbs.binmt.cc/forum.php?mod=viewthread&tid=171659)（基于 Kelivo 二次开发；仓库地址见该帖） | 世界书 seed 三重迁移、工具调用失控护栏（LoopGuard + forget）的理念 |
| **Cuplivo** | [cuplivo/cuplivo](https://github.com/cuplivo/cuplivo)（Kelivo 社区 fork） | **局域网同步的整套协议形态**（2026-11-25 落地）：自签证书 SHA-256 指纹即设备身份、PIN/二维码配对 + token 头、双方用同一套确定性规则各自算合并计划（无方向性、可收敛）、内容寻址 blob 只传差集、单次预算与断点续传、阶段化进度与同步报告。本仓落成 `data/sync/lan/`（AndroidKeyStore 自签证书 + JSSE 双向 TLS 服务端只绑局域网私有地址 + OkHttp 只 pin 证书指纹 + 纯函数 `planLanMerge`），并按本仓数据模型补了会话墓碑与冲突分支 |
| **Kelivo** | [Chevey339/kelivo](https://github.com/Chevey339/kelivo) | **本地副本的产品口径**（2026-11-25 落地）：应用启动/恢复后延迟检查、按天频率、保留 N 份 + 上周/上月各留一份、容量上限、「成功不必打扰、失败必须告知」，以及「备份包 = 数据库快照 + 设置 + 资产目录」的整包模型。本仓按 Android 平台改写为 SAF 目录 + 加密 zip（留存槽位算法见 `LocalSnapshotRetentionPolicy`）。注：SoLab 亦为其二次开发 |
| **senera** | [yuanplussfive/senera](https://github.com/yuanplussfive/senera) | MCP 工具 schema 动态分层加载（元工具桥、内容寻址缓存）的成熟参考实现 |
| **MineChat** | [Mr060805/MineChat](https://github.com/Mr060805/MineChat) | RAG-as-tool 知识库检索移植、输入侧正则与动态宏（st 宏运行时） |
| **agentd** | [hue913/agentd](https://github.com/hue913/agentd) | 经验记忆 + 信用记账（已接进记忆打分） |
| **rikkahub-pro**（Turbo） | [dcs666/rikkahub-pro](https://github.com/dcs666/rikkahub-pro) | R3.2 块级流式渲染、`setJob` 修复；其 80+ bug 清单被本仓用作 bug 审计对照表 |
| **RikkaHub Math+** | [test27818/rikkahub-math-plus](https://github.com/test27818/rikkahub-math-plus) | 早期 TikZ 渲染管线架构（检测 → preamble 生成 → 编译 → 三层缓存）与 `standalone[border]` 裁剪留白的作法（**原生 TikZ 链已于 beta.31 整体移除**，现由本地 HTML/SVG 绘图库接替） |
| **rikkahub-agent** | [ExTV/rikkahub-agent](https://github.com/ExTV/rikkahub-agent) | Agent 化的同类探索（与上游 `3a533a6a` 一并做过终端/工具链分析） |
| **BiliPai** | [jay3-yy/BiliPai](https://github.com/jay3-yy/BiliPai) | 主题引擎工程化的**实现参照**（源码级调研在档，见 [`docs/references/other projects/bilipai.md`](docs/references/other%20projects/bilipai.md)）：seed 优先管线、**角色覆写全局层**（覆写作用于任意色源基底 + 对比度预警）、主题 = 设置快照——对应本仓自定义主题增强三项（`userBubbleHex` 为本 fork 特有第五槽位，槽位空值语义更轻）；**液态玻璃**的「门控层 + 可读性 + 回归测试」防线参照；**插件体系仅借思路**（见下） |
| **Eta** | [Mangi-11/Eta](https://github.com/Mangi-11/Eta) | **运行时纪律**（2026-12 落地）：签名思考工具回合在签名上下文锁定期间禁止压缩（手动提示、自动静默跳过；后补强工具与最终答复同条合并时解锁）、定时任务改全局单一 PendingIntent 闹钟（按最早到期任务排程，避免请求数随任务线性增长）、关闭思考时剥离 custom body 思考覆盖键（后补强仅清理请求配置，保留结构化输出与工具参数）。产品轴相反，只借运行时纪律 |

**仅作设计参考、未采用其实现细节的**：`opencode` / `codex` / `Cherry Studio` —— 子代理与独立上下文设计稿只借其**思路**，
其实现细节本仓**未核实、也未抄**（见 [`docs/design/in-progress/design-subagent-context.md`](docs/design/in-progress/design-subagent-context.md)）。
**Claude 式文件记忆（Anthropic）** 同样是只借思路的一类：三类记忆只借「按用途分型」这个**维度**，
不借其文件形态（设计口径见 [`docs/design/completed/design-memory-kinds.md`](docs/design/completed/design-memory-kinds.md) §0.3）。
**BiliPai** 的**插件体系**仍属只借思路的一类：能力声明 + 授权
（声明 ∩ 用户批准、记录绑定插件 id）、「只做会真跑的东西」的取舍；本仓不做其「能解析能授权但不执行」的外部 Dex 形态
（见 [`docs/PLUGIN_SYSTEM_DESIGN_DRAFT.md`](docs/PLUGIN_SYSTEM_DESIGN_DRAFT.md)）——主题/液态玻璃部分则为源码级参照，见上表。
**橘瓣 OrangeChat**（[watermio123-droid/orangechat](https://github.com/watermio123-droid/orangechat) 的 `liquid-glass-ui` 分支）同样只借思路：
轻量个性化只借「用户想直接改哪几个颜色位」（背景/气泡/重点色）的需求洞察，实现不照抄，由自定义主题的角色覆写全量承接；
两者是**不同应用**（橘瓣 ≠ BiliPai，见 [`docs/design/completed/design-custom-theme.md`](docs/design/completed/design-custom-theme.md) §2.2）。
**Eta**（上表已列）自 2026-12-06 起作为常设跟踪源：首轮 5 项候选中 3 项已吸收（见上表），中断工具批次补桩本仓已有 `ToolResultBalancingTransformer` 等价，「敏感工具身份级瞬态化」经评估决定**跳过**；后续各轮判决见 [`docs/references/other projects/eta.md`](docs/references/other%20projects/eta.md)。

> **备注**：`SoLab` 的源码在 **MT 论坛**开源（上表已给帖链接），**没有 GitHub 仓库**，故不伪造 GitHub 链接。
> 若作者愿意提供正式仓库地址，欢迎提 issue 或 PR 补上。
>
> 以上项目各有其许可与版权；除 **Yuihub 的工作区镜像站两件套为逐文件移植**（同为 AGPL-3.0，出处与提交已注明）外，本仓仅在**思路与实现参考**层面借鉴并自行重写，未直接复制其代码；对上游 RikkaHub 则保留原
> `LICENSE` 与出处（见下方 License）。

## 🧱 原生库

分两类：**Gradle 参与编译的**（`:workspace` 与 `:terminal` 模块，CMake + NDK）与**预编译签入的**（其余全部，放进各模块 `jniLibs/`）。
自 **`1.0.28-beta.31`**（#2475 包 5 T1）起，**`app` 模块已不含任何 `src/main/cpp`、`externalNativeBuild` 或原生 TeX/TikZ 编译链**（无 CMake 任务、无 `:texcompile` 服务、无 `libtex_poc` / `libicu*` / `pdf2svg_bridge`）。

### 1. 构建时编译（不进版本库）

- `workspace/src/main/cpp/`（`CMakeLists.txt` + `workspace.cpp`）→ CMake **3.22.1** + NDK 产出 **`libworkspace.so`**（工作区沙箱辅助库）。
- `terminal/src/main/cpp/`（`CMakeLists.txt` + `termux_pty.cpp`）→ 产出 **`libtermux.so`**（终端 PTY；随 `:terminal` 模块独立构建，源文件已从 `workspace` 迁入）。

这两个是唯一由 Gradle/CMake 编译的原生库。

### 2. 预编译签入（Gradle 不参与编译）

| 库 | 位置 / ABI | 体积 | 用途 | 来源与版本 | 依赖 |
|---|---|---|---|---|---|
| `libmupdf_java.so` | `document/src/main/jniLibs/`，arm64 + x86_64 | 9.4 / 9.8 MB | PDF 解析（现网引擎；另有纯 Kotlin 分块惰性流解析 `PdfPureKotlinPreview` 在并行验证中，尚未替换现网调用链） | Artifex **MuPDF 1.26.8**（上游 RikkaHub 引入的官方 Android SDK 产物） | `libz` / `libstdc++` / `libjnigraphics` |
| `libsimple.so` | `app/src/main/jniLibs/`，arm64 + x86_64 | 7.6 / 7.3 MB | SQLite **FTS5 `simple` 分词扩展**（消息全文搜索：中文单字 `NEAR`、英文/数字走 `simple_query`），经 Requery `customExtensions` 注册 | 上游按 [wangfenjin/simple](https://github.com/wangfenjin/simple) **v0.6.1** 的 Android 参数加 `-DSIMPLE_WITH_JIEBA=OFF` 重编（NDK 29 / android-21 / 静态 libc++）：不含 jieba 代码，`simple` 分词器与 `simple_query` 不变，**已有索引无需重建**；14MB `simple_dict` 已不再使用 | 仅系统库 |
| `libproot_exec.so` | `workspace/src/main/jniLibs/`，arm64 + x86_64 | 323 / 340 KB | 工作区沙箱的 proot 可执行体（root-id），静态链接 | 上游静态链接二进制，**proot 5.1.107.105**（2026-12-20 随上游 #2468 升级，sha256 与上游一致；`/tmp` 粘滞位 1777 由 `RootfsPatcher` 补齐） | 仅 `libc` / `liblog`（无 talloc/shmem 动态依赖） |
| `libproot_loader.so` | 同上 | 18 KB | proot 的 loader 垫片（与上一条成对使用，`PROOT_LOADER` 指向它） | 同上 | — |

原 TikZ 时代的 `libtex_poc`（Tectonic）、`libpdf2svg_bridge` 及 `libicuuc78`/`libicudata78` 已随 T1 从仓库与 APK 中删除，本地可视化改走纯本地 HTML/SVG 卡片与随包绘图库（见「定制功能」）。

打包体积（`assembleRelease` 后的实际 APK，arm64-v8a）：
- beta.7 为 **59.7 MiB**；移除 TikZ 原生链之前的 beta.30 为 **75.3 MiB**（78,988,223 B，见[发布说明](docs/releases/1.0.28-beta.30.md)）。
- **beta.31**（移除 TikZ 原生链后）为 **30.6 MiB**（32,083,747 B，较 beta.30 大幅缩小，见[发布说明](docs/releases/1.0.28-beta.31.md)）。
- 另：`libquickjs-android-wrapper.so` 来自 JS 插件沙箱的 Maven 依赖 `wang.harlon.quickjs`（`wrapper-android` 3.2.3），不属签入库。

注意事项：

- 三种预编译签入库（`libmupdf_java`、`libsimple`、`libproot_*`）均同时带 **arm64-v8a 与 x86_64**，两个 CMake 模块随 `abiFilters` 同编 arm64 / x86_64；此前 TikZ 时代「部分原生库仅 arm64、x86_64 模拟器 TikZ 不可用」的限制已随 TikZ 链移除而消失。`libproot_*` / `libmupdf_java` / `libsimple` 的 x86_64 版本做过 ELF 解析，但仍未在 x86_64 真机实跑。
- 预编译签入库**不需要你重编**：仓库已带 `.so` 产物，`assembleRelease` 直接打包；只有 `workspace` 与 `terminal` 两个 CMake 目标由本机 NDK 正常编译。
- 许可证各自沿上游：**MuPDF 为 AGPL-3.0（或商业授权）**、proot 为 GPLv2+；本仓整体 AGPL-3.0，随包分发时请自行核对。

## 📦 下载与安装（预编译 APK）

自 **`1.0.28-beta.7`** 起，[Releases](https://github.com/Fantasycvh/RikkaHub-Neomix/releases) 附带 arm64-v8a APK（**只有这一个架构**）；此前的 `v1.0.27` 与 `1.0.28-beta.1`…`beta.6` 仅 tag、无资产。

| 项 | 值 |
|---|---|
| 文件 | `Neomix-<versionName>-arm64-v8a.apk`（如 `Neomix-1.0.28-beta.31-arm64-v8a.apk`） |
| 架构 | **仅 arm64-v8a**（真机；x86_64 模拟器请自编） |
| 签名 | 自签密钥 `CN=neomix`，证书 SHA-256 `D1:5B:69:3A:20:10:B2:EE:5F:78:F3:A6:EE:D0:A1:57:E0:74:B4:B2:0F:47:6E:C3:1F:5C:91:74:D9:4E:EC:78` |
| 安装 | `adb install -r Neomix-<version>.apk`；或手机端打开安装（需允许「安装未知来源」） |
| 校验 | `sha256sum <apk>`（Windows：`certutil -hashfile <apk> SHA256`）；每次的 SHA-256 写在对应 release 说明里 |
| 升级 | `beta.1` 起所有版本均为同一把密钥 ⇒ 可直接覆盖升级、本地数据保留；**换密钥或装其他签名的包必须先卸载（会丢数据）** |

> 本仓不提供 Google Play / 上游官方签名，安装前请核对签名与 SHA-256。发布说明原文存档在 [`docs/releases/`](docs/releases/)。
> 最新预发布为 **`1.0.28-beta.31`**（2026-12-27；精确 APK 大小与 SHA-256 见[发布说明](docs/releases/1.0.28-beta.31.md)及 Release 资产）；`nightly` 标签随每次构建移动，属于滚动预发布。
> 只想自己构建：见下方「构建指南」；构建产物包含 `arm64-v8a` / `universal` / `x86_64` 三个 APK。

## 🛠️ 构建指南

环境要求(见ci)：

- **JDK 21+**
- **AGP 9.4.0** / **Gradle 9.6.0** / **Kotlin 2.4.20**（版本目录见 [`gradle/libs.versions.toml`](gradle/libs.versions.toml)；wrapper 已入库，`gradlew` 自带）
- **Android SDK Platform 37.2** + **Build-Tools 37.0.0**（`compileSdk` = 37.2、`targetSdk` = 37、`minSdk` = 26；平台 37 需在 `sdkmanager` 里勾选，可能与稳定通道不同步）
- **Android NDK + CMake 3.22.1**（`workspace` 与 `terminal` 模块用 CMake 编 `libworkspace.so` / `libtermux.so`；NDK 未指定版本，用 AGP 默认版本即可）
- Android SDK（release 走 R8 混淆，**必须配签名**，见步骤 1）
- `web` 模块在 `preBuild` 阶段构建 `web-ui/`，需要 **Node 22** + **pnpm 11**（CI 用 Node 22 / pnpm 11）

步骤：

0. **初始化子模块**（首次克隆必须）：`git submodule update --init --recursive`
   —— `material3` 模块依赖 `material-color-utilities`，不初始化会报 `Unresolved reference 'dynamiccolor'`
0b. **安装 web-ui 依赖**（首次）：`cd web-ui && pnpm install`
   —— 构建时 `:web:buildWebUi` 会执行 `pnpm run build` 并把产物写进 `web/src/main/resources/static`（约 13 MB，已 gitignore）。
   只想快速验证编译可加 `-x :web:buildWebUi` 跳过；此时 APK 内不含 Web 访问静态资源。
1. `local.properties`（**仓库根目录**，不入版本控制）：
   ```properties
   sdk.dir=<Android SDK 路径>
   # 仅 assembleRelease 需要（assembleDebug 不需要）：
   #   不配会直接失败:Keystore file not set for signing config release
   storeFile=<keystore 路径>
   storePassword=***
   keyAlias=***
   keyPassword=***
   ```
   没有 keystore 就先自签一个（自签包**无法覆盖安装**官方签名版本，需先卸载、会丢本地数据）：
   ```bash
   keytool -genkeypair -v -keystore neomix-release.jks -alias neomix \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -storepass <密码> -keypass <密码> -dname "CN=Neomix"
   ```
2. Debug：`bash scripts/build.sh :app:assembleDebug`；Release：`bash scripts/build.sh release`
3. 产物：`app/build/outputs/apk/release/app-{arm64-v8a,universal,x86_64}-release.apk`（本项目只发 arm64-v8a）
4. 测试：`bash scripts/build.sh :app:testDebugUnitTest`

> **CI 现状**：`release.yml` 由版本 tag 自动触发发版（构建签名 release APK、创建 GitHub Release 并上传 arm64 资产）；`daily-build.yml` 的定时触发已停用，只能在 Actions 页面手动 `workflow_dispatch`，构建成功会更新滚动预发布 `Nightly Build`（最近更新 2026-12-27）。
> 只想快速验证编译：`./gradlew :app:compileDebugKotlin -x :web:buildWebUi -q`（跳过 web-ui 构建）。
> Gradle wrapper 下载可能超时，可改用本地已缓存的 Gradle 9.6.0 发行版（wrapper 配置为 `gradle-9.6.0-bin.zip`）。

## ⚠️ 已知问题与排查记录

### 公式里的中文显示成红色 `\`

- **现象**：模型输出类似 `\(\质能方程: E = mc^2\)` 的公式时，公式前出现红色反斜杠，后面文字仍正常显示
- **根因**：`\` 后直接跟中文不是合法 LaTeX，会被当成未定义命令标红（渲染器容错继续排版，并非渲染 bug）
- **处理**：让模型改用 `\(\text{质能方程}: E = mc^2\)`，或把中文放在公式外（`质能方程：\(E = mc^2\)`）。本仓的公式提示词已内置这条规则；历史消息需编辑或重新生成后才会修正

### 中转站模型报「no effective pricing」

- **现象**：通过中转站（new-api / one-api 类网关）调用部分模型时返回 `Current group has no effective pricing for model <模型名>`
- **根因**：该模型在中转站已被撤下/失效，或当前 API key 所属**用户组**未为该模型配置**有效定价**——**与客户端无关**
- **处理**：在中转站后台确认模型是否仍上架；换用仍有效的模型 id；或为该 key 组绑定模型定价

## 🧱 技术栈

- [Kotlin](https://kotlinlang.org/)（2.4.20）/ [Jetpack Compose](https://developer.android.com/jetpack/compose)
- [Koin](https://insert-koin.io/) / [Room](https://developer.android.com/training/data-storage/room) / [OkHttp](https://square.github.io/okhttp/)
- [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) / [Material You](https://m3.material.io/) / [Navigation 3](https://developer.android.com/guide/navigation/navigation-3)

## 📄 License

[GNU Affero General Public License v3.0](LICENSE)（AGPL-3.0）。
本项目基于 [RikkaHub](https://github.com/rikkahub/rikkahub)（AGPL-3.0），上游原版 README 见 [`README-en-origin.md`](README-en-origin.md)。
