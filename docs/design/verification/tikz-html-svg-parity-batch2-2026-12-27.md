# 历史 TikZ 重绘与离线卡片第二批验证

2026-12-27 · 依据[混合复用计划](../drafts/plan-tikz-html-svg-parity-2026-12-27.md)，设计基线 `4dbe966fb7`，承接[第一批验证记录](tikz-html-svg-parity-batch1-2026-12-27.md)。本批覆盖第 2 级专用图库 `RikkaDiag`（`rikka-diag.min.js`，含电路原理图、交换图与量子线路）。

## 交付范围与上游来源

- 单一离线脚本 `app/src/main/assets/cards/rikka-diag.min.js` 暴露全局 `RikkaDiag.{circuit, cd, quantum, destroy}`，已登记至 `CardLocalAssets.ALLOWED_ASSET_PATHS`（白名单由 29 项增至 30 项）。
- **电路（`RikkaDiag.circuit`）**：构建时由 `scripts/card-libs/extract-symbols.mjs` 从 `schematic-symbols@0.0.252`（MIT）提取并归一化常用元件，在构包阶段校验极性并处理上游缺陷（跳过错名 2 脚 `potentiometer_horz`，改用 `potentiometer3_right` 与 IEC 方框滑臂；由 `battery_right` 旋转校正 `battery_up` 正负极板方向；剥离 `capacitor_polarized_right` 零半径透明哑圆；抽稀 `inductor_right` 240+ 线圈采样点；对齐并翻转 `pnp` / `pmos` 与对称运放三角形；改以独立正向字体绘制 `+`/`−`/`~`/`V`/`A`）。锁定“先镜像后旋转”变换顺序、正交折线与 T 形节点自动打点、非连接交叉跳弧分离表达。
- **交换图（`RikkaDiag.cd`）**：自研网格排版、箭头端点按节点矩形边界裁剪、平行偏移、二次贝塞尔弯箭头与双线/勾尾/虚线样式，KaTeX 标签沿同一坐标映射到覆盖层渲染并在缺库时回退转义文本。
- **量子线路（`RikkaDiag.quantum`）**：打包 `@microsoft/quantum-viz.js@1.0.5`（MIT）核心模块，补齐显式时间列 `t` 对齐及同列冲突校验、`viewBox`、窄屏横向自适应、可定制右对齐初态标签、按实例 `data-qviz` 隔离的 `<style>` 作用域，以及 `rikka-theme-change` 同明暗/明暗原地样式更新（不增长 DOM 节点）。
- 上游分布文件 SHA-256 校验与 MIT 许可证随 `rikka-diag.min.js` 嵌入（导出 HTML 内联时一并保留）：
  - `schematic-symbols@0.0.252` (`dist/index.js`)：`33ee9e660104a350c346befc06bc765641fbcbf6f9359ecd05d8e58644931d5e`
  - `@microsoft/quantum-viz.js@1.0.5` (`dist/qviz.min.js`)：`cc99aaeacfc152c0d5965b7097f06a55fffb90f0556ca98341c5a8809ae932c3`
  - `@microsoft/quantum-viz.js@1.0.5` (`lib/index.js`)：`141e315c25b5b99a66c19b5bb3edca4795f5bd3303db33b9cc4d839cc2f9cc84`
- 保留原有卡片池、CSP 与默认图表后端，未向模型发送会话内容，未修改历史消息。

## 提示词计量

用同一分词器测量常驻层 `VISUAL_CARD_HINT` 与按需层 `TIKZ_REDRAW_GUIDE`（不含源码与三语外壳）：

| 分词器 | 基线 `4dbe966fb7` | 第一批 | 本批 | 累计常驻增量（目标 ≤500） | 按需转换说明总量 |
| --- | ---: | ---: | ---: | ---: | ---: |
| `cl100k_base` | 400 | 560 | 613 | +213 | 1,082 |
| 仓内 DeepSeek API | 411 | 595 | 650 | +239 | 1,160 |

## 自动检查

- **Node 构建与单测（16/16 通过）**：`npm run build && npm test`（含 `build.mjs --check` 产物字节一致、禁止 `</script`/`fetch`/`XMLHttpRequest`/`Worker` 扫描、Batch 1 10 项与 Batch 2 6 项测试），核对符号极性/去重、四方向×镜像变换顺序、T 形打点与交叉跳弧分离、2×3 交换图弯箭头与端点裁剪、Bell/QFT 显式时间列与冲突拦截及构建产物隔离全局导出。Batch 1 三份脚本与仓库原文件逐字节一致未改动。
- **定向 JVM 与 IME 审计**：运行 `CardLocalAssetsTest`（30 项白名单全在磁盘）、`PromptAssemblyTest`、`ExportHtmlTest`、`CardDocumentBuilderTest`、`TikzCardConversionTest`、`ChartDisplayToolTest` 等全通过（293 tasks, `BUILD SUCCESSFUL`）。`python scripts/audit_ime_trap.py` 报告 `A=0 A'=0`。
- **离线 Chromium 校验（320 与 800 px 通过）**：由 `ExportHtmlTest` 生成真实内联沙箱画廊，Playwright 断网校验无外网请求、无未捕获异常、无 `NaN`/`Infinity`、CSS 作用域隔离（`qviz` 未污染电路 SVG）、`bell`/`qft` 列序递增、`cd` 缺 KaTeX 文本安全回退（防 HTML 注入）以及同明暗/明暗切换后量子 SVG 零节点增长。并对 800 px 与 320 px 明暗全部 6 组第二批 PNG 逐张人工视觉核对（核查中修正了 `qviz` CSS 覆盖量子标签 `text-anchor` 导致的起点碰撞、扩大了桥式整流器内部 `+`/`−`/`~` 间距，并为 `circuit`/`cd` 容器补充自然 `max-width` 居中约束）。

## 隔离 Release（PJX110）

设备 PJX110（`6c841f95`），WebView `130.0.6723.58`（`com.google.android.webview`）。安装前核对隔离包名 `app.androidrik.rikkahub.chartverification`、非 `DEBUGGABLE`、无 `android.permission.INTERNET` 权限，并逐字节核对 arm64 APK 中的四份脚本与工作区一致：

| 资源 | 原始字节 | APK 内压缩字节 |
| --- | ---: | ---: |
| `rikka-geo.min.js` | 103,484 | 28,364 |
| `smiles-drawer.min.js` | 212,246 | 64,685 |
| `rikka-chem.min.js` | 2,175 | 1,163 |
| `rikka-diag.min.js` | 69,301 | 21,755 |
| 四脚本累计 | 387,206 | 115,967（约 113.25 KiB） |

运行 16 组样例（Batch 1 10 组 + Batch 2 6 组）× 明暗双色共 32 次离屏快照（960 px），全部返回 `dom=true` 与有效非背景墨迹像素（范围 200–291 ms，中位数 239.5 ms，p95 为 283 ms），并校验 `lifecycle sameMode=true remount=true`。完整 logcat 无 JS 控制台异常或资源加载失败。

| 样例（第二批） | 浅色 ms（ink） | 深色 ms（ink） |
| --- | ---: | ---: |
| 共射极放大电路 | 242（1,278） | 232（1,106） |
| 桥式整流电路（含交叉跳弧） | 256（919） | 229（893） |
| 反相运放电路 | 268（742） | 216（743） |
| 两行三列交换图（KaTeX） | 246（1,080） | 258（1,084） |
| Bell 态量子线路 | 241（1,191） | 238（1,110） |
| QFT 前两步（含 SWAP 与自定义标签） | 200（672） | 215（617） |

验收后已在设备卸载 `app.androidrik.rikkahub.chartverification`，`pm list packages` 输出为空。构建与 API 说明见[工具说明](../../../scripts/card-libs/README.md)。

## 验收边界

两批均基于确定性合成输入完成离线渲染、导出内联与隔离宿主快照验证；真实聊天场景下的历史 TikZ AI 重绘抽测（8–10 段真实样本的可回填率、首次可渲染率、重试成功率及拓扑数值复核）与原位替换交互流转需单独在获准联网环境中继续验证。
