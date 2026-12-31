# 增强型 Markdown 与原生可视化 · 第十批流向、层级和关系

2026-12-30 · 首轮已实施、验收并分批提交。后续差距及修正见[第十批复核记录](../verification/markdown-batch10-review-2026-12-30.md)。承接[第九批统计图和评分](plan-enhanced-markdown-batch9-2026-12-30.md)。本批对应原蓝图 P3 的桑基图、树状矩形图和关系网络。现有 `RikkaEdu.graph` 负责有向图布局、点击与邻居突出显示，`mindmap` 负责树形知识展开。复用这两条路径的命中标识、主题和阅读器，避免再开独立 WebView。

## 10A　共同数据约束和可读回退

建议先在 `scripts/card-libs/edu-core.js` 完成纯数据校验和确定性布局，在 `edu.js` 用本地 SVG 呈现，供能力库离线示例与现有 HTML 卡片调用。沿用本地资源白名单和无脚本表格回退。`chart_display` 目前只传数值系列和坐标轴。节点与边需要独立结构，首版不向该工具宣告尚未支持的类型。

- 节点必须有稳定字符串 ID、纯文本名称，边用 ID 明确引用端点。图中同名不同 ID 保持独立。拒绝空 ID、重复 ID、缺失端点、非有限值和不同单位的权重合并。
- 初始预算建议每图最多 100 个节点、200 条边、树深 12 层。在布局前校验总量、循环和深度。超限展示说明与完整可滚动数据表，不静默截取一部分图。标签使用文本节点、长标签省略并可展开。数据不得进入脚本、事件属性、任意 CSS 或外部资源 URL。
- 表格入口仅在用户主动指定列角色后转换。保留原行顺序和行号，显示无效行及原因。原始 CSV 不受节点折叠或高亮影响。HTML 导出保留本地资源，PNG 和 SVG 不包含工具按钮、搜索框及准星。
- 所有图使用 `data-rikka-node`、`data-rikka-from`、`data-rikka-to` 和 `data-rikka-bounds`。同页多图隔离节点 ID。视口保持、搜索、小地图和键盘焦点沿用现有策略。默认不添加模型提示，不改变既有卡片执行权限。

## 10B　桑基图

表格最少映射来源、去向和权重三列，支持可选单位。按显式 ID 合并平行边并保留组成行，权重必须非负。零权边保留在表格中。首版只渲染有向无环图，回边或自环提供关系图入口。

采用稳定拓扑分层、同层按输入顺序打破平局，带宽按同一比例映射。节点高度按流入和流出较大者计算，差额直接显示，禁止自动补出不存在的来源或去向。点击一条带展示两端、权重、占来源输出比例和原始行。无法保证最小间距时扩大阅读画布，禁止人为加粗小权重造成比例误判。

用 `A→B 6、A→C 4、B→D 5` 验证来源占比 60% 和 40%，B 的差额为 1。再覆盖零权、平行边、环、同名节点、混合单位和长中文标签。

## 10C　树状矩形图

映射节点 ID、父 ID、名称与叶子权重，或由用户选择有序层级列及一个权重列。除根节点外每个节点只有一个父节点，检测孤儿和循环。权重按叶子向上求和，父行的显式总计仅作核对，禁止双重累加。有多个根时展示不计入数据的总览层。

按面积表达比例，颜色按顶层分组。同权值稳定排序，小区块可在图外列表查看，零权项留在表格。支持进入子层、面包屑返回和重置。导出明确标注当前路径及总量。验收样例为根下 A、B 两支，A 的叶子值 2 和 3，B 为 5，两个顶层区块面积应相同。

## 10D　关系网络与已有交互教学能力整合

保留 `RikkaEdu.graph` 现有用法。新增显式有向/无向关系、可选边标签、分组筛选和邻接表。图中的循环是合法关系。现有布局不适用有环输入时，优先提供稳定分组或环形排布，禁止无上限的持续模拟。概念关系图不推断因果方向，多重边不擅自求和。

用双向边、孤立节点、重名异 ID、循环、折叠分组和同屏两张图验证查找与一跳高亮。回放旧的 `graph`、`mindmap`、`gantt` 和 Mermaid，确认选择、折叠、搜索、触控仲裁、后台暂停和卡片池上限均无回归。

## 验收和提交边界

先验证数据校验与几何，再逐图加入展示、表格映射、截图和能力库示例。每一类单独留可回退边界。离线 Node 校验与打包、Gradle 全量 JVM 和测试编译严格串行。隔离真机分别验收窄屏、暗色、横屏、回到会话、导出和无网络回放。同步核对 HTML 在关闭脚本时能读表、绘图使用本地资源、超限数据不会挂死页面。未实测的平台和系统选择器操作单列记录。

## 首轮实施与验收记录

本节保留首次验收时的实现、测试计数和设备取证，便于对照复核前后的差异。当前实现和验收结论以[复核记录](../verification/markdown-batch10-review-2026-12-30.md)为准。

### 实现清单

| 范围 | 文件与职责 |
| --- | --- |
| 10A 数据校验与确定性几何 | `scripts/card-libs/relation-core.js`：统一预检（非空字符串 ID、重复 ID、缺失端点、有限非负权重、单位一致、节点 ≤100、边 ≤200、树深 ≤12），全部在布局前完成；超限或校验失败抛带原因码错误，由宿主渲染说明与完整可滚动数据表，绝不静默画部分图。`scripts/card-libs/edu-core.js`：`mindmap` 增加布局前迭代式预算、深度与显式 ID 查重预检。 |
| 10B 桑基图 | `scripts/card-libs/sankey-ui.js`：稳定拓扑分层、同层按输入顺序打破平局，带宽与节点高度统一比例（节点高度取流入/流出较大者），最小间距不足时扩大画布而不加粗小权重；平行边按显式端点 ID 合并并保留组成行与源行号，零权边留在表内不画带；差额 `inflow − outflow` 以短后缀、琥珀色虚线框和点击详情直接展示；有环或自环时给说明并提供跳转关系图入口。验收样例 `A→B 6、A→C 4、B→D 5` 实测来源占比 60%/40%、B 差额为 1。 |
| 10C 树状矩形图 | `scripts/card-libs/treemap-core.js`、`scripts/card-libs/treemap-ui.js`：叶子权重向上求和，父行显式总计只核对不累加；孤儿、循环、多父、负权重拒绝；多根加不计入数据的总览层；按面积表达比例、按顶层分组着色、同权值稳定排序；支持进入子层、面包屑返回与重置，零权与小项可在表/列表查看；导出 SVG 顶部独立 caption 标注当前路径与总量。 |
| 10D 关系网络与共享交互 | `scripts/card-libs/graph-ui.js`、`scripts/card-libs/ui-shared.js`：显式 `directed`/边级 `directed`、边标签、分组筛选、邻接表、键盘焦点（Enter/空格）与一跳高亮、搜索、同页多图节点 ID 与 marker ID 隔离；`RikkaEdu.sankey`/`treemap`/`graph`/`exportSvg` 统一出口在 `scripts/card-libs/edu.js`，样式与干净 SVG 克隆在 `ui-shared.js`；产物 `app/src/main/assets/cards/rikka-edu.min.js` 已重新生成。 |
| 表格映射与入口 | `app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableRelationMapping.kt`：显式列角色映射（桑基三列、树状矩形图 ID/父 ID 或有序层级列 + 权重列、关系网络源/目标 + 可选标签/分组/方向），保留原行号与行序，逐行给出 `ok` 或原因码（如 `zero_weight`、混单位、非有限数），原始 CSV 不变；`TableRelationHtml.kt`：静态表先写入普通文档流，再引本地白名单脚本与 `application/json`（转义 `<`/`>`/`&`/`U+2028`/`U+2029`）调 `RikkaEdu`；`TableRelationSheet.kt`：`ModalBottomSheet`（`Hidden`/`Expanded`）+ `imePadding` 在 `verticalScroll` 之前 + 未点转换不出图 + 显式转换预览 + 导出菜单；`BetterMarkdown.kt`：仅非流式且列数 ≥2 的表格显示 `table-relation-entry`；`VisualBlockToolbar.kt`：SVG 菜单接入干净 `exportCleanSvg`。 |
| 导出与干净捕获 | `app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardImageExporter.kt`：干净捕获注入隐藏 `.re-no-print`、搜索框、准星/十字线及桑基悬浮提示层的样式，强制 reflow 并等非阻塞帧延时后绘制，退出时恢复原样式；`ui-shared.js` 的干净 SVG 克隆去掉交互 class、script 与工具节点，归一化搜索/选中残留的半透明。 |
| 能力库与多语言 | `app/src/main/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalog.kt` 新增 `edu_sankey`、`edu_treemap`、`edu_relation_network`，目录由 35 项增至 38 项；`app/src/main/res/values/strings.xml`、`app/src/main/res/values-zh/strings.xml`、`app/src/main/res/values-zh-rTW/strings.xml` 各增 73 个本批 key；`scripts/card-libs/README.md` 同步桑基标签、导出归一化与帧等待说明。 |
| 测试 | Node：`scripts/card-libs/relation.test.js`（8 项）与扩充后的 `scripts/card-libs/edu.test.js`（含旧 graph 预算收紧断言）；JVM：`app/src/test/java/app/androidrik/rikkahub/ui/components/richtext/TableRelationMappingTest.kt`（10 项）与 `VisualCapabilityCatalogTest.kt`（更新目录计数与新增三项断言）；真机：新增 `app/src/androidTest/java/app/androidrik/rikkahub/ui/components/cards/RelationFlowDeviceTest.kt`（7 项）。 |

### 旧 graph / mindmap 行为变化与兼容边界

- `RikkaEdu.graph` 入口、`data-rikka-node`/`data-rikka-from`/`data-rikka-to`/`data-rikka-bounds`、点击节点突出一跳邻居并显示 `.re-note`、`direction`（`TB`/`LR`）、`tier`、`sub`、`dashed`、`bidirectional`、`groups` 以及省略 `id` 时按序号派生 ID 均保留；`directed` 默认 `true`，与旧版有向箭头一致（注意旧版同时给所有边画 `marker-end` 且 `bidirectional` 加 `marker-start`，新版无向图不加箭头）。
- 收紧项（有意改变）：旧版 `>150` 节点抛错、`>400` 边经 `slice(0, 400)` 静默截断、缺失端点边与自环静默丢弃；现统一为布局前严格 `≤100` 节点、`≤200` 边预算，缺失端点拒绝，自环显式保留为合法关系并走稳定路由。无向或存在有向环的 `layout: auto` 不再走旧的 Kahn 分层硬排，而按有无分组稳定选 `group` 或 `circular`；显式 `layout: "tiered"` 仍走确定性分层，全程无持续物理模拟。
- `mindmap`：预算收紧为 ≤100 节点、深度 ≤12，显式给出的 `id` 非空且不得重复；预算内省略 `id` 的旧写法保留原有派生规则，折叠交互、默认配色与 `right`/`balanced` 布局不变。

### 离线 Node、JVM 与静态审计

Node 与 Gradle 全程严格串行执行（Node 跑完才跑 Gradle，Gradle 全结束后复跑 Node 核对最终产物）：

- `scripts/card-libs` 下 `npm run build` 与 `npm test`（含 `node build.mjs --check` 产物一致性检查）通过，Node 测试 **35/35 通过、0 失败、0 跳过**。`rikka-edu.min.js` 为 **91,947 字节**（deflate 30,044 字节）；bundle 及源码禁用字面量检查通过（无 `</script`（任意大小写）、`fetch(`、`XMLHttpRequest(`、`Worker(`、`eval(`、`new Function`）。
- 常规 `:app:compileDebugAndroidTestKotlin`（不带 init 脚本、不带隔离参数）`BUILD SUCCESSFUL`，包含新增 `RelationFlowDeviceTest.kt`。
- 离线 JVM 全量单测按模块分两次串行执行 `:bettertext-markdown:testDebugUnitTest`、`:app:testDebugUnitTest`，均 `BUILD SUCCESSFUL`。按最终 JUnit XML 汇总（无 0 测试占位 suite）：

| 模块 | 总项数 | 通过 | 跳过 | 失败 | 错误 |
| --- | ---: | ---: | ---: | ---: | ---: |
| app | 5,546 | 5,544 | 2 | 0 | 0 |
| bettertext-markdown | 65 | 65 | 0 | 0 | 0 |

  - `app` 较第九批基线 5,536 项恰增本批 `TableRelationMappingTest` 10 项；2 个跳过为既有条件跳过：`PurgeCausalityExperimentTest.threeArmCausalityExperiment`（缺 `PURGE_EXP_BASE_URL`）与 `StorageUsageManagerTest`（当前平台/权限不能建符号链接）。重点相关套件实测：`TableRelationMappingTest` 10/10、`VisualCapabilityCatalogTest` 3/3、`CardPoolAndScrollZonesTest` 6/6、`CardTouchGestureDeciderTest` 4/4。
  - `bettertext-markdown` 本批未改代码或测试；当前源码 6 个测试类共 65 个 `@Test`（第三批验收记录写 63，之后 metrics/progress/ranking/sparkline 批次扩充了 2 项），本次 65 项全部执行通过。
- 静态审计复跑：`audit_ime_trap.py` 为 `A=0 A'=0 B=1 C=23 D=0 E=29 F=0 G=1`（B/C/E/G 均为既有非阻断告警，无一落在本批文件；`TableRelationSheet` 满足 `imePadding` 在 `verticalScroll` 前且在 `ModalBottomSheet` 内）；`audit_hardcoded_zh.py --strict` 门禁通过（`ui/pages/setting` 0 处）；`audit_docs_status.py` 为 `L=0 P=0 N=0`；`git diff --check` 通过。
- `audit_longfile.py` 普通模式退出码 0（`hit=65 pending=53 kept=12`）。本批新增非测试源码全部 <800 行（最大 `TableRelationMapping.kt` 744 行、`relation-core.js` 703 行、`TableRelationSheet.kt` 717 行）；`edu.js` 因抽出模块由 1,322 行降至 1,243 行（仍为既有待裁决项）；**`VisualCapabilityCatalog.kt` 因本批新增 3 个能力示例由 767 行增至 869 行，成为新的 >800 行待裁决项**。按纪律未自行修改 `scripts/longfile_decisions.json` 掩盖，是否拆出关系/桑基/树状矩形图示例或裁决保留，留待用户裁决。`--fail-on-new` 因基线 53 个 `[待裁决]` 项非零退出属已知现状。

### 隔离真机验收

- 设备：`23076RA4BC`（序列号 `b311c10e1a7d`，Android 15，arm64-v8a）。该 MIUI 设备不支持跨包 instrumentation 绑定（测试进程内 PMS 查目标包 instrumentation 返回 null，报 `Unable to find instrumentation info`），故采用单包隔离宿主：`-PbackupIsolatedTests=true` 加临时 Gradle init 脚本（位于 gitignored 的 `build/batch10-host/`）把测试源码与 `MemoryIsolationTestRunner.kt` 编入 `debug` sourceSet、manifest 插入同包 `<instrumentation>`，**只安装主 APK** `app.androidrik.rikkahub.backupverification.debug`，使用合成数据。`MemoryIsolationTestRunner` 用普通 `Application`（不启 Koin），仅拦截 `RouteActivity` 到测试宿主 Activity。
- `ChatCardDeviceTest.kt` 第 69 行在仓内写死断言包名为 `app.androidrik.rikkahub.nativeverification.debug`。为绝不安装或触碰历史隔离包，仅在 `build/` 下的临时 scratch 副本把该整串包名替换为 `backupverification.debug` 后运行；仓内 `ChatCardDeviceTest.kt` 未做任何修改（`git status` 已核实）。
- 串行 `am instrument` 运行结果（均核对到 `OK (N tests)`；成功时 `INSTRUMENTATION_CODE: -1` 为 `Activity.RESULT_OK` 正常值），共 **35/35 通过**：

| 测试类 | 项数 | 结果 | 覆盖要点 |
| --- | ---: | --- | --- |
| `RelationFlowDeviceTest` | 7 | 全过 | 桑基几何/平行合并/零权/环回退入口与邻接表；Treemap 面积比/下钻/面包屑/干净 SVG 与 PNG；同页 G1（有向环+平行+自环+同名异 ID+孤立+分组）与 G2（无向无箭头）隔离、分组筛选、键盘 Enter、搜索、思维导图折叠、甘特、101 节点预算回退及能力库示例离线渲染；no-JS 静态表与单文件内联离线 HTML；表格入口显式选列与转换、环检测跳网络图、无效行全量状态表（0 个 SVG、0 个业务 script、`window.RikkaEdu` 未加载）；260dp 窄屏暗色、640×420 横屏暗色与 Activity recreate 后恢复 |
| `ChatCardDeviceTest`（scratch 副本） | 4 | 全过 | 动态高度与超大卡封顶、卡片池 WebView 上限与休眠唤醒、Scheme C 本地库离线渲染与外链拦截、SVG 源码/主题切换 |
| `InteractiveEducationDeviceTest` | 3 | 全过 | 既有教学组件离线交互、离线导出与 PNG 快照、能力目录弹窗筛选/预览/复制回放 |
| `VisualizationDeviceTest` | 11 | 全过 | Mermaid 搜索/全屏/恢复、干净导出无控件、透明像素保护、表格切换图形保留原表、混单位/百分堆叠说明、metrics 闭合与静态导出、离线图表与指标 |
| `StatisticalChartsDeviceTest` | 10 | 全过 | 第九批直方图/热力图/箱线/气泡/瀑布/评分条在窄屏、暗色、横屏与干净导出下回放 |

- 无脚本与离线验证：测试 4 在禁用 JS 的 WebView 中（拦截器放行 `data:`/`blob:` 主文档、其余网络请求返回本地阻断响应）对静态表截图，并用像素判据（深色文字像素 ≥40 且浅色背景像素 > 5 倍深色像素）与 DOM 查找（含 `Source`、不含 `ERR_HTTP`）双重确认读到真表而非系统错误页；同测试后段把本地 `rikka-edu.min.js` 内联成单文件 HTML，在拦截全部外链的条件下渲染出 3 条 `.re-sankey-link` 桑基带。
- 设备清理：验收后已 `uninstall app.androidrik.rikkahub.backupverification.debug`（返回 `Success`），复查无 `backupverification` 残留；设备上 `rikkahub` 相关包精确为原有 8 个基线包（日用正式包、日用 debug 包及 6 个历史包，`nativeverification.debug` 全程未安装未改动）。注：`app/build/outputs/apk/debug/app-arm64-v8a-debug.apk` 在构建隔离宿主后被覆盖为隔离宿主 APK，下次常规打包会重新生成。

### 真机发现并修复的问题

1. **Sheet 预览切换后不刷新（真实生产 bug）**：`TableRelationSheet.kt` 原先给预览 `CardPreview` 外层套了 `key(fragmentHtml)`，每次转换都销毁并重建卡片节点，触发池内 slot 注销/休眠重注册，切换“环 → 关系图”后预览卡住不重载，且原 WebView 引用失效。修复为去掉外层 `key`，通过 `AndroidView.update` 在原 WebView 上原地 `loadCard`，由 `onPreviewWebViewChanged` 稳定拿到导出引用；真机测试 5 已验证点击“打开关系图”后原预览原地重载出 `data-kind="graph"` 的 SVG。
2. **干净 PNG 偶发带工具栏/搜索残留半透明（真实生产 bug）**：`CardImageExporter.withCleanCapture` 单屏路径注入隐藏样式后立即 `draw`，画到尚未提交隐藏样式的旧合成帧，且节点/边保留了搜索调暗后的 `opacity`。修复为注入样式后强制 DOM reflow、`invalidate()` 并挂起 `delay(120L)` 再绘制，CSS 与 SVG 克隆同时把 `data-rikka-node` 归一化为 `opacity=1`、`data-rikka-from` 归一化为 1（桑基带 `.re-sankey-link` 归一化为 0.85）。
3. **桑基标签横向碰撞与末列裁切（真实视觉缺陷）**：原标签可达约 180px 宽，超过 126px 列距互相压字，末列文字向右超出右缘被裁断。现改为紧凑标签预算（差额短后缀如 ` (+1)`/` (−100)`，中文按宽字符计宽），非末列左对齐放节点上方、末列右对齐收在节点右缘内，差额详情仍在虚线框与 `.re-note` 中完整展示。
4. **Treemap 文字过小与 caption 挤压（真实视觉缺陷）**：原 `viewW=960/viewH=300` 级画布在手机宽度下把文字缩到约 4px。现改为 `480×300` 视图坐标、独立顶部路径 caption 区（`TOP_CAPTION_H = 38`）及块内自适应 13px 标签省略规则；块高/宽不足时只回退到短标签或留到表格查看。
5. **测试侧修正（非生产缺陷）**：no-JS 拦截器原先把 `data:` 主文档也拦成 403 导致截到 `ERR_HTTP_RESPONSE_CODE_FAILURE` 错误页（仅靠 `distinctColors > 4` 会误判通过），已放行 `data:` 并加 DOM+像素双判据；无 JS 静态页首帧未及时落到软件 Canvas，已加超时内循环 `draw` 等待；测试主题的暗色原本只 `copy(dark=true)` 未换色板导致白底白字胶囊，已补全深色 CSS 变量；`findAllAsync` 留下的橙色搜索高亮移到截图之后执行。

### 截图复核结论

以下 7 张真机截图已逐张人工查看确认（临时存于本机 Temp 目录，未入仓）：

- `batch10-sankey-light.png`：60%/40% 带宽比例、平行合并、B 的 `Inflow 6 kg / Outflow 5 kg / Difference 1 kg` 与短差额后缀、环回退关系图与邻接表、混单位与重复 ID 的完整说明表；无工具按钮、搜索框或准星。
- `batch10-treemap-drill-clean.png`、`batch10-treemap-reader-view.png`：下钻后顶部独立 caption `全部产品 / 产品线 A… · Total: 5` 清晰不压字，块内 `专业版 60%`/`基础版 40%` 可读；工具栏、搜索框、Reset、面包屑按钮与侧栏均未出现在导出图中（阅读器帧捕获与全图导出复用同一干净捕获路径，两文件字节数相同）。
- `batch10-no-js-static-table.png`：纯净静态表 `# | Source | Target | Flow | 状态` 与三行数据完整清晰，无橙色搜索高亮残留，无错误页文字。
- `batch10-narrow-dark.png`（260dp 暗色）：深底浅字胶囊 `4 nodes · 千瓦时`、`Total 10` 可读，标签紧凑无裁切，无横向溢出，无工具按钮。
- `batch10-landscape-dark.png`（640×420 暗色）：深底浅字，`超长… (−100)`、`特高压… (+5)` 等紧凑标签与琥珀虚线差额框清晰，Treemap `根 · Total: 10` 与 70%/30% 标签清晰。
- `batch10-restored-markdown-entry.png`：`scenario.recreate()` 后表格正常渲染且关系图入口图标仍在。
- 截图中中英文呈手写风格来自设备用户设置的系统字体，不是本批代码问题。

### 与第九批及模型侧契约的兼容性

`chart_display`、`ChartModel`/`ChartStyle`、`ChartArguments`、`ChartDisplayTool`、`app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt`、本地资源白名单、模型提示文本与卡片权限均未修改（`git status`/`git diff` 已核实不在改动列表内）。本批节点与边数据只作为纯数据经卡片 `textContent` 或 `application/json` 文本传递；不向 `chart_display` 宣告新类型，不新增模型提示，不放宽卡片 CSP 或脚本/网络权限；能力库目录由 35 项增至 38 项。

### 未实测项（单列）

1. **系统 SAF 文件选择器真实落盘**：`ActivityResultContracts.CreateDocument` 弹出的系统文件选择器选择目录并真实写入用户存储未走系统 UI（SVG 保存与表格导出回调逻辑未在真机点击系统选择器）；导出的干净 SVG 也未人工在第三方 SVG 编辑器/外部浏览器逐一打开核对（已在真机校验 SVG 字符串结构、不含脚本/工具节点并核对导出前 PNG 位图）。
2. **系统分享面板交接**：`shareTextFile`/`sharePng`/`shareBitmap` 唤起的系统分享面板未真实交接给第三方接收应用（测试直接调 `CardImageExporter` 内部捕获与 `exportCleanSvg` 断言内容，未走完系统分享 UI）。
3. **在线模型提示核对**：未用在线真实模型验证 `chart_display` 提示或模型对本批 HTML 卡片的实际生成效果；仅离线核实 `PromptAssembly.kt` 与 `ChartDisplayTool.kt` 等工具链零改动、默认提示未变。
4. **Release 构建与签名包**：仅验证 Debug 变体与隔离 Debug 宿主，未构建或安装 Release/签名包。
5. **真手指触控物理体验**：未用人工手指在日用包内做双指缩放/长按/拖动手势体验；触控与滚动仲裁逻辑由 JVM `CardTouchGestureDeciderTest`（4 项）和 `CardPoolAndScrollZonesTest`（6 项）覆盖。
6. **原始包名下的 `ChatCardDeviceTest`**：未在仓内写死的 `app.androidrik.rikkahub.nativeverification.debug` 包名断言下直接运行（为不触碰该历史隔离包，改在临时 scratch 副本中仅替换包名断言运行，4 项全过）。

### 提交边界

首轮已按图形与交互（`796f9fd92c`）、表格映射与导出（`0aea0bb510`）、示例与测试（`25d014eb5c`）、实施记录（`0a52c737b4`）分批提交。
