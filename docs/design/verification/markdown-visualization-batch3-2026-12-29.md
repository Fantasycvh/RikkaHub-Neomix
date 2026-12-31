# 增强型 Markdown 第三批验收

2026-12-29 · [第三批规划](../completed/plan-enhanced-markdown-batch3-2026-12-29.md) · [第二批验收](markdown-structured-batch2-2026-12-29.md)

## 使用方式和降级规则

- 普通表格在流式生成结束后显示绘图按钮。点击后在本机提取数值，首列按原顺序作类目，其余列可单选。完整数值列有 2 至 12 列且百分号用法一致时可合绘。百分数 12% 仍按 12 绘制，纵轴标 %。没有百分号的列无法自动推断单位，合绘前应核实单位一致。
- 表格最多 2,000 行、64 列和 24,000 个正文单元格，单元格提取文本最多 100 个字符。缺失、格式错误、量级越界或包含剧透的数值列跳过，类目不完整、超限或没有可用列时给出说明。关闭面板仍可查看、复制和导出原表，图形选择只在本次面板内有效。
- `chart_display` 增加 `area`、`step` 和 `stacked_bar`，沿用原始序列。面积与堆叠柱要求线性自动值域，堆叠柱要求各系列等长，正负数分别累计。表格面板提供柱、线、面积、阶梯和多列堆叠柱。工具原有的散点图仍需成对坐标。
- 指标容器只接受一张已闭合的两列或三列表格，最多 12 行。名称和值必填，第三列可写变化或说明。保留格式和正负号，未闭合、超限或混排时保留普通内容。只在 `RICH` 引导里增加写法，默认 `OFF`。

```markdown
::: metrics 本月
| 指标 | 数值 | 变化 |
| --- | --- | --- |
| 销量 | **1,200** | +12% |
| 退款 | 76 | −4% |
:::
```

## PJX110 实体机

Android 15，arm64 Debug。沿用第二批的隔离宿主方式，`-PbackupIsolatedTests=true` 配合本地临时 Gradle init 脚本把 `VisualizationDeviceTest` 和测试宿主编入同一 APK，使用 `MemoryIsolationTestRunner`。安装前核验设备、包名和包不存在。仅使用 `app.androidrik.rikkahub.backupverification.debug` 与合成数据。

| 场景 | 实测 |
| --- | --- |
| 表格绘图 | 流式隐藏入口，结束后点击，依次显示五种图，切换单列后隐藏堆叠，关闭面板确认原文与全屏入口 |
| 非数值表 | 说明可见，面板可关闭 |
| 指标卡 | 未闭合时无卡片，闭合后渲染单元 ID 保持，核对暗色卡片和 340 dp 浅色 BitmapComposer 位图 |
| 离线页面 | 禁用 WebView 网络与文件访问，内联本地 Chart.js，检查三种新图形配置、堆叠上下界、切表及会话 HTML 中的指标网格和原表 |

三轮实体机运行均为 4 项通过。首轮后收紧密集柱的间距，限制类目宽度估算的抽样数量，切换选项时重置图表内部状态。复核第二轮截图时发现，面积和阶梯图的极值点恰好位于刻度边界时被裁去一部分。自动边界现按完整圆点半径预留空间，手动边界保留原裁剪。最后一轮重装后核对截图，确认上下边界圆点完整。已卸载隔离包并复查包列表，未操作日用包。

## 回归与边界

离线执行 `:app:compileDebugAndroidTestKotlin`、`:app:testDebugUnitTest` 和 `:bettertext-markdown:testDebugUnitTest` 成功。最终 JUnit XML 汇总如下。

| 模块 | 通过 | 跳过 | 失败或错误 |
| --- | ---: | ---: | ---: |
| app | 5,387 | 2 | 0 |
| bettertext-markdown | 63 | 0 | 0 |

`PurgeCausalityExperimentTest` 缺少 `PURGE_EXP_BASE_URL`，`StorageUsageManagerTest` 在当前平台或权限下无法建立符号链接，两项按原有条件跳过。回归覆盖图表参数与累计值域、密集柱间距、表格数值和单位、指标闭合与降级、三档引导、离线图表和会话 Markdown 原文导出。

`audit_ime_trap.py` 的 A 和 A′ 均为 0，既有非阻断告警 B 1、C 23、E 29、G 1。`audit_hardcoded_zh.py --strict` 设置页门禁通过，`audit_docs_status.py` 的 L、P、N 均为 0，`git diff --check` 通过。

未覆盖真实模型在线调用、日用包、外部浏览器与系统打印、Release 帧率和极端字号。位图测试针对组件导出，未操作完整分享流程。
