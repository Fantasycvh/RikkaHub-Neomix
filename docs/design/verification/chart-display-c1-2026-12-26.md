# chart_display C1 实施与验收记录

2026-12-26，基线 `5bc4d23752`。对应[分阶段设计 §11](../drafts/design-interactive-cards-and-selection-quote-2026-12-26.md) 的 C-B。C1 的生产入口为 HTML 导出，聊天和 PNG 保留原生，未引入渲染偏好、双渲染、聊天桥或持久化数据。C2–C5 尚未实施。

## 实现与边界

- 与消息分组共用 `isSuccessfulChartDisplay()`，只有已执行且成功的工具调用才替换为一个交付槽位。待执行、失败和其他工具保持原来的导出路径。
- [ChartWebDocument.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartWebDocument.kt) 只消费 C0 模型，复用原生轴范围、刻度、格式化、调色板和表格。原生刻度计算也修正了极小正数使步长下溢为零的死循环。类别标签可重复。标题、图例与表格转义，数据用惰性 JSON 脚本块传递，固定模板读取，模型不能提供回调或脚本。
- [ExportChart.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportChart.kt) 使用现有卡片 CSP、资产白名单与仅允许脚本的沙箱 iframe，内联随包 Chart.js 4.4.8。普通导出跟随现有浅色主题。语言和默认系列名取自 Android 资源。每帧独立内联，代价是单文件体积随图数增长。
- 静态 HTML 数据表先于脚本生成，绘制通过后才切换到图表。初始尺寸为零时等待布局。资产缺失、脚本异常、禁用 JavaScript 时仍可读表格。关闭 HTML 卡片时直接导出表格，不创建 iframe。损坏历史显示错误和转义原文。有效图表另附原始参数，避免数字格式舍入丢失精度。Markdown 保留损坏参数并选取足够长的代码围栏。
- 导出组装移到 IO 调度器。生成图表不启用外部资源或交互桥。测试版宿主只有一个图表挂载位，不进入正常 APK。

## 结果

| 检查 | 实测 |
|---|---|
| JVM | 14 个测试类共 130 项通过。覆盖三种图型、颜色、轴范围、刻度、表格、12 × 2000 数据、超小数、注入字符串、损坏历史、缺资产、关闭卡片、Markdown、消息折叠与导出回归 |
| 浏览器 | 本地 Edge 无头离线，280 / 800 CSS px × 脚本启用 / 禁用。每组 10 个导出槽位，均通过，未观察到 HTTP(S) 请求。覆盖明暗主题、15 / 20 px 字体、图表和表格切换、画布像素、数据顺序、注入、坏脚本和缺资产 |
| Android | PJX110，Android 15 / API 35，WebView 130.0.6723.58，密度 560 dpi。独立 Release 宿主通过 R8 与 Lint，测试签名，不含 INTERNET 权限。两轮 96 次挂载均完成，结束后已卸载 |
| 静态 | IME 审计 A 和 A′ 均为 0，git diff --check 通过 |

每轮从新宿主进程启动，第二轮交换先后顺序。每个后端每轮 24 次，折线、分组柱、对数散点 × 明暗 × 980 / 1264 物理像素宽各两遍。计时从解析参数前到提交首帧回调，Web 另等模板报告绘制完成、无交互桥且 WebView 可视状态回调完成。5 秒超时。日志只保留合成样例类型、尺寸、主题、序号、后端、耗时和结果。曾因设备环形缓冲轮转丢失第一条日志，已改为按序号合并增量采样，废弃该轮结果并完整重测。

| 后端 | 每轮第一次挂载（ms） | 余下 46 次中位数 | 余下 46 次 p95（最近秩） |
|---|---|---|---|
| Compose Canvas | 90、78 | 28.5 ms | 39 ms |
| WebView | 254、237 | 200.5 ms | 253 ms |

这些数值是小图独立挂载的对照。两次首次挂载不能估计冷启动 p95。宿主未测普通聊天列表的滑动、IME、池竞争、进程恢复、峰值内存、ANR 或正式发布失败率。浏览器使用由生产渲染函数生成的固定样例，未在手机中走完整的会话另存与分享链。未重新验收 PNG 像素。

## 后续放行口径

本轮按 §11.6.4 固定以下工程验收值，供 C2 对照，不能用本轮 96 次替代正式样本。性能和样本数为本轮选定的预算。

- 参考机为上述 PJX110，升级系统或 WebView 后两后端同轮重测。保留本文 2 × 48 次对照，Web 后续挂载 p95 上限 300 ms。进入 C3 前另测每后端至少 30 次独立冷启动，Web 首帧 p95 相对原生增量不超过 300 ms。
- C2 同设备、同会话与同滚动轨迹各测至少 20 轮。快速滚动慢帧占比相对原生增量不超过 2 个百分点。应用与关联渲染进程合计峰值 PSS 增量不超过 128 MiB。活跃卡片总数不得突破共享池限额，重复退出重进后渲染进程数不得持续增长。任何新增崩溃、ANR、错绘、数据泄露或非授权联网均阻断放行。
- C2 覆盖至少一个受控发布周期及至少 2000 次有效 Web 图表挂载。休眠排除在故障分母外，误计须为零。原生兜底率上限 0.5%，终端不可读率上限 0.1%。离线 HTML 与 PNG 固定样例必须全部可读，不得出现空白成功。没有遥测时只依据实际可核对的本地记录，样本不足保持原生默认。
- C3 后原生实现至少保留一个完整稳定发布周期，C4 验证实际回滚后再单独决定 C5。

## 复现

在仓库根目录运行以下命令。测试画廊写入 `app/build/reports/chart-c1/gallery.html`。浏览器脚本依赖 Python Playwright 与本机 Edge。设备脚本只安装 `app.androidrik.rikkahub.chartverification`，日志位于 `build/chart-c1/mount-*.log`。宿主使用 API 29 起提供的帧提交回调，仅用于支持该能力的设备。

```powershell
.\gradlew.bat --offline -PnativeIsolatedTests=true :app:testDebugUnitTest --tests '*ChartWebExportTest'
python -B scripts/verification/chart_c1/verify_offline.py
.\gradlew.bat --offline --no-configuration-cache -PnativeIsolatedTests=true --init-script scripts/verification/chart_c1/host.init.gradle :app:assembleRelease
python -B scripts/verification/chart_c1/run_device.py --serial <serial>
```
