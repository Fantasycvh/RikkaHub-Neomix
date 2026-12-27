# TikZ → HTML/SVG 替代与补全能力全量扩展评估（0+1+2+3）

- 日期：2026-12-27
- 状态：**仅评估，未实施（等待人工审批门禁）**；本批不修改生产源码、不新增 APK 资产。
- 评估目标：评估通过「第 0 级提示词与范式补全 + 第 1 级自研几何内核 `rikka-geo` + 第 2 级电路/交换图/量子线路库 `rikka-diag` + 第 3 级 SmilesDrawer 化学键线式与反应式」四档扩展，HTML/SVG 卡片能在多大程度上替代原 TikZ 绘图能力，以及能否补全历史未缓存 TikZ 的缺口。
- 关联文档：[design-interactive-cards-and-selection-quote-2026-12-26.md](design-interactive-cards-and-selection-quote-2026-12-26.md) §8.4；[tikz-to-card-conversion-2026-12-27.md](../verification/tikz-to-card-conversion-2026-12-27.md)。

## 1. 结论摘要

1. **替代新生成/AI 重绘的绘图能力**：0+1+2+3 全量落地后，日常数学、物理、电路、交换图、量子线路、化学结构与数据可视化场景合计可覆盖原 TikZ 使用量的 **约 90–95%（语义清晰可用且多数更直观）**，且交互、明暗主题自适应、渲染速度与导出能力优于静态 TikZ。
2. **离线补全未缓存的历史 TikZ 源码**：**做不到**。不重引 TeX 引擎的前提下，未命中 `TikzSvgCache` 的源码无法在本地离线编译；唯一现实路径是 AI 借助本地库重绘。扩展 HTML/SVG 的作用是显著提高 AI 重绘的保真度与成功率。
3. **包体积完全不是瓶颈**：四级全量的 APK 净增量实测与估算合计 **约 76–80 KB**（当前 arm64 Release APK 约 31.8 MB，占比约 **0.24%**）。真正成本在自研几何/电路符号的领域正确性、以及模型能否按约束写对代码。

## 2. 现有基线与实测硬数据（2026-12-27 本仓库实测）

### 2.1 本地可视化资产与 APK 体积实测

从 `app/build/outputs/apk/release/app-arm64-v8a-release.apk` 读取 zip 条目实测：

| 资产（`app/src/main/assets/cards/`） | 原始大小 | APK 内 Deflate 大小 |
|---|---:|---:|
| `chart.umd.min.js`（Chart.js，全局 `Chart`） | 206,553 B | 70,108 B（约 68.5 KiB） |
| `katex.min.js` | 270,325 B | 75,582 B |
| `katex.min.css` | 21,671 B | 3,410 B（20 个 KaTeX woff2 字体已预压缩，各 3–28 KiB） |
| `katex-auto-render.min.js` / `mhchem.min.js` | 3,486 / 33,706 B | 1,547 / 8,393 B |
| `rikka-plot.min.js`（自研，全局 `RikkaPlot`） | 21,458 B | **5,729 B（约 5.6 KiB）** |

关键比例：**minify 后的 JS 在 APK 里经 Deflate 后约为原体积的 26%–35%**，评估体积应以 Deflate 后为准。

### 2.2 `RikkaPlot` 已支持但提示词未教的能力

`rikka-plot.min.js` 源码核验：

- 已支持 `series` 类型 `fn` / `parametric` / `polar` / `points`，`xDomain` / `yDomain` / `tDomain` / `thetaDomain`、`xLabel` / `yLabel`、`title`、`grid`、`axes`。
- **已实现但 `VISUAL_CARD_HINT` 未提及**：
  - `shadeTo` + `shadeDomain` + `shadeOpacity`（曲线下方/指定区间填充，适合定积分面积与不等式可行域阴影）；
  - `annotations: [{x, y, text, align, color}]`（在数据坐标点绘制圆点与文字标注，适合极值点/交点/特殊点标注）；
  - `dashed`（虚线曲线）、`interactive`（默认非 false 即开启悬停十字线）。
- 边界：`log10` 仅是刻度 nice-number 取整计算（`Math.log10`），**当前不支持对数坐标轴**。

### 2.3 卡片沙箱 CSP、导出与截图约束

- CSP（`CardDocumentBuilder`）：
  - `script-src 'unsafe-inline' https://cards.rikkahub.invalid`（自研与本地库均可经 `<script src>` 或内联 script 加载）；
  - `style-src 'unsafe-inline' https://cards.rikkahub.invalid ...`，`font-src data: https://cards.rikkahub.invalid ...`；
  - **`connect-src 'none'`**：禁止任何运行时 `fetch` / XHR / WebSocket，**连本地 `/assets/` 数据文件也不能 fetch**。所有符号库、元件表必须内嵌为 JS 字面量；
  - `worker-src 'none'`、`img-src data: blob: ...`（外部图片不允许，SVG 矢量内嵌无影响）。
- 导出 HTML（`ExportTikz.kt` `inlineCardLocalAssets`）：
  - 自动把 `<script src="https://cards.rikkahub.invalid/assets/X">` 和 `<link ... href="...css">` 替换为内联内容，并把 CSS 里的 `fonts/*.woff2` 转成 base64 `data:` URI；判定基于同一 `CardLocalAssets.ALLOWED_ASSET_PATHS` 白名单；
  - 内联 `<script>` 时不做额外转义 → **新库 JS 文件绝不能包含字面量 `</script`**，否则导出后提前闭合 `<script>` 导致整段脚本损坏。现有 `chart.umd.min.js`、`katex.min.js`、`rikka-plot.min.js` 实测均无 `</script`。
- PNG 导出（`CardSnapshotRenderer`）：
  - 单卡片离屏预算 `CARD_SNAPSHOT_TIMEOUT_MS = 3_000L`；等待 `onPageFinished` + 首次高度上报后再等 `150ms` settle 截图（Mermaid/Chart 有专用就绪信号，普通 `html-card` 走 `ResizeObserver` 高度上报）；
  - **推论**：在 `<script>` 内同步完成 SVG/Canvas 绘制的卡片最稳妥；依赖长延时 `setTimeout` 或外部异步加载后才绘制的库在快照预算内可能截到半成品。

## 3. 四级扩展详细评估

### 3.1 第 0 级：提示词参数补全与标准范式（零 APK 资产增量）

内容：
1. 在 `VISUAL_CARD_HINT` 补全 `RikkaPlot` 的 `shadeTo` / `shadeDomain` / `shadeOpacity`、`annotations`、`dashed` 签名与简例。
2. 给出「`html-card` 内嵌 SVG 画布 + HTML 覆盖层放 `katex.render` 数学标签」的标准范式（要求覆盖层 `position:relative`，SVG `display:block;width:100%`，标签容器 `pointer-events:none`，颜色用 `var(--md-on-surface)`）。相比 `<foreignObject>`，HTML 覆盖层在导出到桌面浏览器 iframe `srcdoc` 时兼容性更稳。
3. `tikz_convert_prompt` 同步引用同一核心规则——建议把公共片段抽成共享常量拼接（避免 `PromptAssembly` 与 `strings.xml` 两份文字各自漂移；注意资源字符串改动需保持三语同步）。

收益与成本：
- 零资产体积、零额外库维护，立刻补上积分阴影、极值标注、数学标签排版能力；
- `VISUAL_CARD_HINT` 当前实测 **1,689 字符（约 444 tokens）**，第 0 级预计净增 **150–250 tokens/轮**（仅在可视化引导开启且非 pureRequest 时注入）。

### 3.2 第 1 级：自研 `rikka-geo` 几何与坐标内核

解决的核心痛点：模型手写 SVG 时**坐标单位换算错、SVG y 轴向下导致几何上下颠倒、手算交点数值误差、标签压线**。

建议 API（UMD，全局 `RikkaGeo`，纯函数几何核与 DOM 渲染分层）：
- `RikkaGeo.board(el, {viewBox: [xmin, ymin, xmax, ymax], width, axes, grid, unit})`
  - `viewBox` 用**数学坐标（y 向上）**声明，内部计算 `toPx(x, y)` 映射函数，SVG 本身保持正常屏幕坐标（**禁用对整块 group 使用 `scale(1,-1)` 翻转的技巧，否则 `<text>` 文字会倒立**——这是几何库首要实现约束）；
  - 返回句柄 `{svg, layer(name), toPx, fromPx, addLabel}`。
- 几何原语（全部接收数学坐标点 `{x, y}` 或 `[x, y]`）：
  - `point` / `points`、`segment(A,B)` / `line(A,B)` / `ray`、`circle(c,r)` / `circle3(a,b,c)`、`polygon(pts, {fillOpacity})`；
  - `arrow(A,B,{label,dashed,head})`、`vector(O, v, {label})`（物理受力图专用）；
  - 角度与标记：`angleArc(O, A, B, {r, label, tex})`、`rightAngle(A, O, B, {size})`、`tickMarks(seg, count)`。
- 几何求解纯函数（可直接 Node 单测数值精度）：
  - `midpoint(A,B)`、`foot(P, line)`（垂足）、`perpendicularLine(P, line)`、`parallelLine(P, line)`、`bisector(O, A, B)`；
  - `intersectLL(l1, l2)`（单点或平行 null）、`intersectLC(line, circle)`（0/1/2 解数组）、`intersectCC(c1, c2)`（0/1/2 解数组）、`tangentPoints(P, circle)`（圆外一点引圆的两切点——几何题高频且手写容易错）。
- 标注 `label(anchor, textOrTex, {dx, dy, align, color, tex})`：
  - `tex: true` 时调用已加载的全局 `katex.render(text, span, {throwOnError: false})` 渲染成 HTML 标签放到覆盖层（若页面未加载 `katex.min.js` 则回退普通文字并给出提示，不抛未捕获异常）；
  - 标签支持 `dx/dy`（像素偏移微调）与 `anchor` 方位（`n/s/e/w/ne/...`），减少压线。

体积预估：约 450–600 行源码，minify 后 **16–22 KB raw**，Deflate 进 APK **约 5–7 KB**（对齐 `rikka-plot` 21.4KB → 5.7KB 的压缩比）。

### 3.3 第 2 级：自研 `rikka-diag` 电路 / 交换图 / 量子线路库

建议打包为**单个 `rikka-diag.min.js`**（全局 `RikkaDiag`），避免模型漏引多文件脚本。

子模块 A：电路 `RikkaDiag.circuit(el, spec)`
- 元件库：所有符号以**内嵌 SVG path 字面量**保存（禁止 fetch）。内置 IEC 默认、ANSI 可选（`style: "iec" | "ansi"`）：
  - 电阻（方框/锯齿）、电位器、电容、极性电容、电感、二极管、LED、稳压二极管、桥式整流封装；
  - 直流电源、交流电源、电池组、受控源/独立源圆圈（`+`/`-` 或箭头）、接地 `gnd`、开关 `switch`（常开/常闭）、节点实心点与跨线跳弧；
  - NPN / PNP 三极管、N-MOS / P-MOS、理想运放（含 `+` / `-` 输入脚与电源脚标识）、电压表 / 电流表、灯泡。
- 引脚与变换：每种元件声明标准局部坐标 `pins`（如 `p1: [-1,0], p2: [1,0]` 或网格单位 `[-2,0]/[2,0]`）与标签偏移；支持 `at: [gx, gy]`、`rotate: 0|90|180|270`、`mirror: true`。注意旋转/镜像只变换符号图形，**文字标签不旋转或自动保持正向可读**。
- 接线方式（两种都支持，降低模型出错率）：
  - 网表引脚连接 `wires: [["R1.p1", "V1.p2"], ...]` 或 `[["V1.p1", "SW.p1"], "SW.p2", "R1.p2"]` 链式连接，采用正交曼哈顿布线（优先沿给定网格折点，未给折点时用简单横平竖直路由并报告交叉）；
  - 显式坐标折线 `wires: [[[0,0],[0,3],[2,3]], ...]`（坐标直接给，不依赖器件命名）——模型画复杂拓扑时后者往往更稳，建议提示词优先教**显式网格坐标 + 引脚连接结合**。

子模块 B：交换图 `RikkaDiag.cd(el, spec)`
- `columns` / `rows`、`cells: [{c, r, tex?}]`、`arrows: [{from:[c,r], to:[c,r], label?, pos?:0.5, bend?:0.25, dashed?, hook?:'tail'|'head', shape?:'two'|'equal'}]`。
- 布局用安全固定最小行列间距 + 按 `tex` 长度估算的列宽，不为测文字宽度引入异步排版依赖（同步首屏绘制）。

子模块 C：量子线路 `RikkaDiag.quantum(el, spec)`
- `qubits`（行数，自动生成 `|0⟩` 或给定初态标签）、`ops` 按时间列 `t` 排列：单比特门 `gate`（H/X/Y/Z/S/T/Rx/Ry/Rz 带角度参数）、控制门 `ctrl` + `target`（实心控制点 + 竖连线 + 靶 `⊕`）、`swap`（× 符号与竖线）、测量 `measure`（方框+指针弧线）。布局高度规则，约 120–180 行代码即可画出规整的量子线路，性价比极高。

体积预估：三块合计 minify 后 **28–38 KB raw**，Deflate 进 APK **约 8–12 KB**。
主要风险：元件引脚极性、运放 `+/-` 方向、旋转后标签可读性都需要真机样例逐个调准，工作量明显大于第 1 级。

### 3.4 第 3 级：化学键线式与反应式（集成 SmilesDrawer）

对 `smiles-drawer@2.4.2` 官方 `dist/smiles-drawer.min.js` 做了下载实测与静态扫描：

| 检查项 | 实测结果 | 评估结论 |
|---|---|---|
| 许可证（SmilesDrawer） | MIT | 与项目 AGPL-3.0 兼容（单向兼容） |
| 打包依赖与许可证 | 依赖 `chroma-js` ^2.4.2 已打包进官方 dist；其许可为 `BSD-3-Clause AND Apache-2.0` | 均与 AGPL-3.0 兼容；**需保留版权与许可证注释** |
| 原始体积 | **197,349 B（192.7 KiB）** | 小于最初预估的 250KB 原始体积 |
| Deflate 后体积（模拟 APK 压缩） | **约 60 KB（约 58.6 KiB）** | 比现有 Chart.js 在 APK 里的 68.5 KiB 还小！ |
| 全局变量 | 同时暴露 `window.SmilesDrawer` 与 `window.SmiDrawer` | 无需额外包装脚本也能直接用 |
| 额外能力 | 内含 `ReactionDrawer`、`ReactionParser`、`SvgDrawer` | **化学反应式（SMILES `A>B>C` 箭头流程）也能画**；支持 SVG 矢量输出 |
| `</script` 字面量 | **无** | 导出 HTML 内联 `<script>` 安全 |
| `fetch(` / `XMLHttpRequest` / `Worker(` | **均无** | 符合 `connect-src 'none'` 与 `worker-src 'none'` CSP |
| `setTimeout(` / `requestAnimationFrame` | **均为 0**（`parse` 回调同步触发） | **100% 同步渲染**，完美匹配 3s 离屏截图预算 |

接入要点：
1. 输出形态优先用 **`SvgDrawer` 输出 SVG**（而非默认 `canvas[data-smiles]`），矢量清晰且随卡片缩放不模糊。
2. 主题色适配：SmilesDrawer 默认按 `theme`（`light`/`dark`）传固定色板，与 App 动态主题色不完全一致。建议配一个 **约 1–2 KB 的自研薄封装 `rikka-chem.min.js`**（或写进提示词模板）：
   - 从 `getComputedStyle(document.body).color` 读取当前 `--md-on-surface` 颜色作为键线与文字主色、背景透明（不画背景矩形），自动与卡片明暗主题一致；
   - 用 `MutationObserver` 监听根元素 `class` / `data-theme` 变化（`CardDocumentBuilder` 主题切换时更新的属性），变化时自动重新绘制——无需改原生桥接口；
   - 固定宽度 `100%` 容器、同步绘制完成后再结束脚本。
3. 模型提示策略：不让模型学复杂 JS 调用，而是教它**把 `chemfig` 或名称结构翻译成 SMILES 字符串**（模型对 SMILES 的训练语料远多于 chemfig），再由固定几行模板渲染。典型覆盖：链状/支链烷烃醇酸、苯环与芳香杂环、卤代物、简单手性 `@`、桥环示意，以及 `A>B>C` 反应式。
4. 保真边界：大型稠环（如多环甾体复杂立体化学）的二维自动坐标排布可能出现局部重叠，定位是「清晰的结构示意图」而非 ChemDraw 级出版排版。
5. 合规落点：保留 bundle 末尾的 `Bundled license information` 注释不删；在 `assets/cards/` 附一份第三方声明文本（记录 SmilesDrawer MIT、chroma-js BSD-3-Clause / Apache-2.0 的版权与许可证全文），并在关于页或文档中给出入口（当前 `SettingAboutPage` 的许可项只是打开远程 GitHub `LICENSE` 链接，本地 assets 声明文本不依赖外网可达）。

## 4. 提示词 token 预算与缓存稳定性（重要的架构权衡）

- `VISUAL_CARD_HINT` 作为系统提示块 `SystemBlockSource.VISUAL_CARD_HINT` 注入，位置固定在 `MATH_HINT` 之后；仅当非 `pureRequest`、启用了卡片渲染且 `visualCardGuidanceMode` 允许时注入。
- 系统提示块文本是**前缀缓存的稳定键**：修改一次 `VISUAL_CARD_HINT` 只会在下一轮改变一次前缀（之后的新文本继续命中前缀缓存），这是可接受的；真正要控制的是**每轮常驻 token 数**。
- 如果把 rikka-geo 全部方法 + rikka-diag 全部元件名 + SmilesDrawer 全部参数都写进 `VISUAL_CARD_HINT`，估计会新增 **1,000–1,500 tokens/轮**，对日常闲聊和文本写作属于明显浪费。
- **推荐双层结构**：
  - 常驻层（`VISUAL_CARD_HINT`）：只写全局变量名、核心入口函数的最精简签名和 1 行极简示例（四级合计控制在新增 **350–500 tokens/轮**以内）；
  - 按需层：`tikz_convert_prompt`（用户主动点转换才发一次）写**较完整**的 API 参数与约束（这是单次请求成本，多 600–900 tokens 完全值得，能直接提升转换成功率）。详细元件速查也可放到仓库文档或按需读取的内置参考资料中，不常驻闲聊。

## 5. 工程接入清单（漏一项就会出错）

新增任何库都要同步以下位置（当前 `PromptAssembly` 注释已强调此约束）：
1. 自研库：源码放仓库可审阅位置并跑 Node 测试，minify 产物放入 `app/src/main/assets/cards/`；第三方库下载锁定精确版本并核对哈希与许可证注释。
2. `CardLocalAssets.ALLOWED_ASSET_PATHS` 加入文件名（新库都是 `.js`，现有 `mimeTypeOf` 已覆盖 `text/javascript`，无需改 MIME）。
3. `CardLocalAssets` 对应 JVM 测试与 `inlineCardLocalAssets` 测试更新（确保导出 HTML 内联后无 `cards.rikkahub.invalid` 外链残留、无 `</script` 截断）。
4. `PromptAssembly.VISUAL_CARD_HINT` 与 `tikz_convert_prompt` 三语资源同步；构建产物（minify JS）跑脚本断言**不含 `</script`、不含 `fetch(`**。
5. 不改 CSP（`script-src` / `font-src` / `connect-src 'none'` / `worker-src 'none'` 均按原样即可兼容上述全部设计）。
6. 关于页或 `assets` 声明文件补第三方许可证说明。

## 6. 测试与验收计划（后续实施阶段执行，本评估阶段不跑生产改造）

1. **纯 JS 层（Node 单测，毫秒级）**：
   - `rikka-geo`：中点/垂足/平行线/角平分线、线线/线圆/圆圆交点（0/1/2 解与相切容差）、圆外切点、任意 `viewBox` 下 `toPx`/`fromPx` 往返误差 `< 1e-9`，验证文字元素的 SVG 坐标 y 不翻转。
   - `rikka-diag`：旋转/镜像后 `pins` 坐标正确、引脚连接解析正确、SVG 输出不含外部引用。
2. **JVM 单测**：
   - 白名单放行新库、拒绝 `..`/非白名单文件；`inlineCardLocalAssets` 内联新库后不含外部资源引用；`PromptAssembly` 注入文本与库全局变量名一致；`tikz` 相关既有测试不回退。
3. **PJX110 真机隔离验收**（复用 `scripts/verification/chart_c1/` 的隔离 Release 宿主与 `HtmlCardHost` / `CardSnapshotRenderer` 链路，不进普通包）：
   - 样例矩阵（≥10 组）：圆切线与切点几何题、斜面受力分析图、含积分阴影与交点标注的三角函数图、分压偏置共射极放大电路（含运放或三极管）、桥式整流电路、`tikzcd` 两行三列复合交换图（含弯箭头与虚线）、`quantikz` Bell 态与 QFT 前两步线路、苯环/手性乳酸/桥环 SMILES、`乙醇 + 乙酸 > 乙酸乙酯` 反应式。
   - 每项断言：`allowExternalResources=false` 下零外网加载失败；浅色与暗色主题截图均有足够非背景墨水像素且颜色对比可读；`CardSnapshotRenderer` 在 3s 预算内产出非空白位图；导出 HTML 字符串无残留卡片域名脚本/样式链接。
4. **端到端 AI 重绘保真抽测（最终判据）**：
   - 选 8–10 段真实未缓存历史 TikZ 源码（含 `tikzpicture` 几何、`pgfplots`、`circuitikz`、`tikzcd`、`chemfig`），在隔离真实 `ChatPage` 或日常会话中用常用模型执行转换提示词，统计：首次生成可渲染卡片的比例（目标 ≥85%，重试后 ≥95%）、无脚本报错比例、以及人眼对比原图拓扑/数值的保真度。
   - 若模型在某类库（如交换图弯箭头参数）上频繁写错参数，优先简化 API 或补 1 个完整可复制示例，而不是无限加文字说明。

## 7. 分期实施建议与总体预算

建议分两个批次推进（每批独立测试、提交与验证）：

| 批次 | 内容 | APK 净增量（估算/实测） | 常驻提示词增量 | 主要工作 |
|---|---|---:|---:|---|
| 批次 1 | 第 0 级 + 第 1 级 `rikka-geo` + 第 3 级 SmilesDrawer（含薄封装与合规声明） | **约 +66 KB** | 约 +200–300 tokens/轮 | 提示词补全、自研几何核与 Node 单测、化学薄封装主题自适配、白名单与导出内联接线 |
| 批次 2 | 第 2 级 `rikka-diag`（电路 + 交换图 + 量子线路） | **约 +8–12 KB** | 约 +180–250 tokens/轮（累计约 400–550） | 元件 SVG 符号库与引脚坐标、正交布线、电路/交换图/量子样例真机逐张调准 |

合计 APK 净增量 **约 74–78 KB**（与 §1 摘要同一量级，以最终构建产物 zip 条目实测为准）。

仍未改变的三条硬边界：
1. 不恢复任何 TeX 编译引擎，不承诺未缓存历史 TikZ 在**无 AI、纯离线**条件下自动恢复图形；
2. 复杂长尾巴（费曼图专用宏、超复杂宏展开）只能做到语义示意图重绘，不承诺像素级等同；
3. 卡片仍占用统一 WebView 卡片池（池争用时后台卡片可休眠，恢复后重新渲染；同步绘制的库在重载时也可快速恢复）。
