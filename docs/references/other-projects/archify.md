# archify（tt-a1i/archify）借鉴评估

> 评估：**2026-10-16**（原 §十二，**仅远端元数据 + README 调研**）。许可证 MIT。
> 定位：**不是同类 app**，而是「会话内产出可视产物」这条线的成熟参考实现（同批 #2123 专项评估见 `docs/planning/upstream-analysis.md`）。结论：**抄契约、不抄运行时**（Node CLI 在 Android 宿主上跑不了）。
> 返回 [索引](../../research/peer-apps-benchmark.md)。

## 十二、archify（tt-a1i/archify）评估（2026-10-16，仅远端元数据 + README 调研）

> 定位不是"同类 app"，而是本仓正在评估的「会话内产出可视产物」那条线上的**成熟参考实现**
> （同批的 #2123 专项评估见 `docs/planning/upstream-analysis.md`）——所以放这里对照。

**事实**（GitHub API 实取，2026-10-16）：MIT；**84.1k stars / 5.7k forks / 234 watchers**；284 open issues；
仓库体积约 **712MB**；JavaScript；2026-04-15 建、**10-16 当天仍在推**；当前稳定版 **v3.1.0**
（changelog 2026-10-14）；站点 archify.si；宣称 GitHub Trending 周榜全语言第一（2026-09-01）。

**它是什么**：把一段描述/计划/代码库变成**一个自包含的交互式 HTML** 图表产物。10 种图
（Architecture / Workflow / Sequence / Data Flow / Lifecycle / ERD / Class / Tree / Timeline / Waterfall）。

**真正值得记的是它的工程契约，不是"能画图"**：

| 机制 | 内容 | 为什么值得记 |
|---|---|---|
| **typed JSON IR** | 每个渲染模式都有 schema + 可复现源 | 把"模型画图"从"祈祷它输出对"变成有类型的中间表示 |
| **交付前原子校验** | schema / layout / HTML-SVG / 路由 / 标签-路由间隙全过，候选才**替换**上一版好产物 | 「失败不留半成品」——与本仓检查点/压缩同款取向 |
| **失败带修复清单** | `--json` 返回稳定规则码 + `supportedFixes`，只允许按清单修 | 让模型**能自修**，而不是重掷 |
| **产物自包含** | 一个 HTML 文件，拿到就能开、能分享 | 交付面最小 |
| **明确排除** | 不解析 Mermaid、不做通用自动布局、不做托管分享、不做 WYSIWYG | 反面同样有用：它把自己框死在「沟通产物」上 |

**它目标宿主是 DSH，不是 RikkaHub**：README 安装表里有 **DeepSeek Harness** 一栏
`dsh plugin --profile web add @tt-a1i/archify-dsh@1.0.0`（面向 `@deepseek-ai/dsh@0.1.2-rc.1` 开发者预览；
要求 **Node `^22.19.0 || >=24`**；无遥测，更新检查可 `ARCHIFY_UPDATE_CHECK_DISABLED=1` 关闭；
自称 "not an official DeepSeek product"）。topics 含 `deepseek-harness`、`dsh-plugin`。

**对本仓的可移植性：一半能借、一半借不动**

| 部分 | 能否进 Neomix | 依据 |
|---|---|---|
| 交付形态（自包含 HTML → 在聊天里显示） | ✅ **骨架已通** | 我们**已经在 WebView 里渲染 Mermaid**（`ui/components/richtext/Mermaid.kt:114`），且有**全屏 `Screen.WebView(contentId=…)`** 路由（`HighlightCodeBlock.kt:556`、`ChatMessage.kt:312`）。缺的是"通用产物渲染面"（高度/沙箱/全屏） |
| IR + 校验 + 原子替换 + 修复清单 | ✅ **抄契约** | 与本仓"可复现、可证伪、失败要能自修"完全同向 |
| **Node CLI**（`node archify/bin/archify.mjs validate/preview/deliver`） | ❌ **跑不了** | Neomix 工作区没有 Node 运行时（`data/model/Favorite.kt:12` 那个 `NODE` 枚举与此无关）⇒ **原样装成技能会得到一个"命令跑不通"的技能** |
| 全量 vendor | ❌ | 712MB + 284 open issues；只取 SKILL 规格 + schema 才合理 |

**结论：archify 对本仓的价值是"契约与参考"，不是"可安装的技能"。** Node 那半在 Android 宿主上是死的；
但 JSON IR + 校验 + 原子替换 + 自包含 HTML 这套，正是 #2123 评论串里所有人共同卡住的**交付**那一半的成熟答案。
若要吸收：**抄契约、不抄运行时** —— 模型直接产 HTML/IR，宿主负责校验、存、显示，失败给修复清单。

## 2026-10-16 → 10-31 增量评估（2026-11-03，210 提交）

约 155 条为站点/explainer 版式/截图证据/发行与 pages 上传（与契约无关）；许可证 MIT → **Apache-2.0**（保留历史 MIT 授权；本仓不摘代码，仅记账）。契约层实质变化 2 条：

- **C1 第二产物族落到同一契约**（`272ab1108`）：`archify/explainer/validate.mjs` + `explainer.schema.json`（793 行）+ `explainer/check.mjs`，诊断仍带稳定 code `explainer/*` 与 `supportedFixes`；新增**受限 Markdown 草稿 → parser 归一化到同一 typed IR**（收敛模型直写 JSON 的失败面）。
- **C2 嵌套产物用子收据递归校验**（`272ab1108`）：内嵌原生图走自己的 checker，父收据只认子收据的 `sha256/bytes` 与 composition；`finalize` 默认串 `validate → deliver → check`，浏览器检查 opt-in。「schema → 生成 validator」这条链基线前已存在，本轮增量只是第二产物族接入同一生成链。

**结论**：「抄契约、不抄运行时」不变，补两点操作经验（允许受限 Markdown 输入层；嵌套产物只用子收据核对哈希与字节，不重跑子校验）。Node 运行时在 Android 仍不可用。

## 2026-11-03 → 11-10 增量评估（2026-11-10，3 提交）

> 远端实取（2026-11-10）：`tt-a1i/archify` pushed `2026-11-10T09:01:28Z`，默认分支 main；**95,258 stars**（10-16 时为 84.1k）。11-03 之后默认分支仅 **3 条**（11-08 两条、11-10 一条），11-03→11-08 为空窗；**IR / 校验 / 产物族 / 原子替换 无结构变化**。
> 证据级别：**远端：3 条 commit 全量 message + stats**（`gh api repos/tt-a1i/archify/commits/<sha>`），无源码级。

| sha | 日期 | 内容（message 摘要） | 判决 |
|---|---|---|---|
| `11b0d6031` | 11-08 | `docs(dsh)`: 记录 `@tt-a1i/archify-dsh@1.1.0` 已发布（2026-11-08，tarball SHA256 `e65d77e4…`，打包 Archify **3.2.0** from `edf158c4`；三平台 tag gate 通过）；同步 4 个 README 安装命令、`community/packages/archify-dsh.json`、adapter CHANGELOG；docs contract 改钉「已发布」三元组 1.1.0 / 3.2.0 / 0.2.1-rc.2（不再检查 pending-candidate）。顺带加 npm **Trusted Publishing**（GitHub OIDC 换短时凭证、无 token、fail-closed）与发布徽章修正（adapter release `--latest=false`）。 | **不适用**（发行工程；本仓无 npm / 多平台 tag gate 面）。记账一行：「已发布版本 → 文档契约 → CI 断言」的链可防文档漂移，但本仓同类守卫是 `scripts/audit_*`，暂不引入。 |
| `cfca6b601` | 11-08 | `fix(dsh)`: README quick-start 安装命令换成已验证的 `npx -y skills@latest add https://archify.si …` 后，docs contract 仍断言旧 `npx skills add … -g`，自 11-02 起 DSH 契约测试全红、阻塞 1.1.0 发布门；改为逐字断言当前围栏命令（三语言）。 | **不适用**（安装命令面）。记账：文档里的**命令值**必须有单一事实源 + 测试逐字断言；本仓无对外安装契约，不做。 |
| `7e45f36c6` | 11-10 | `fix(check)`: macOS 下 `process.stdout` 为**管道**时是异步的——Explainer 分支 `console.log` 收据后紧接 `process.exit()`，**超过一个管道块（~8 KiB）的收据 JSON 被截断** → `deliver`/`finalize` 报 `Could not parse the successful artifact-check receipt: Unterminated fractional number in JSON`（产物其实已通过）。修：收据改 `process.stdout.write` 并在 write 回调里退出（旧图路径用 `process.exitCode` 自然 drain），carry #1131 的管道回归测试；复现例 = 7 panel / 4 diagram、receipt **21,289 B**（截到 8192）。**stable 回迁**（cherry-pick + 重建 `archify.zip`）。 | **记账级（收据契约增量）**：机器可读收据经**进程管道**交付时，完整性要求 =「退出前必须 flush，且与大小无关」；>8 KiB 截断是实测值。本仓若吸收「交付前原子校验 + 修复清单」，宿主是 Android 进程内（Compose/WebView 进程内调用），**不经过 OS 管道、不踩此坑**，故**不做候选**；将来若出现 CLI / 桌面侧 stdout 交付面再启用此条。 |

**结论**：「抄契约、不抄运行时」不变。3 条里 2 条是发行 / 安装文档，1 条是收据交付的 flush 细节（记账级）；IR / 校验 / 原子替换 / 修复清单四件套无变化，C1（第二产物族同一契约）与 C2（嵌套产物只用子收据核对哈希与字节）仍是 10-31 时的状态。Node 运行时在 Android 仍不可用，故仍不装技能。

## 2026-11-28 增量（`7bd5526e1..b42e7d7fd7`，857 提交抽样）

> fetch：SSH（main）。本轮主体是 GEO/SEO 营销线 v5/v6（比较精度/中文流程图 H1/llms.txt）、发版 manifest 与 CI、lifecycle legend 修复。总评：**候选 0 / 不适用其余**——营销线与发版工程无本仓对应面；`1dc4c0255c` Viewer header 内嵌更新通知 dock 与本仓更新弹窗（已有）同域不立项。
