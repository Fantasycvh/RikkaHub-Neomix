# 卡片备份、表格与图表修复验收（2026-12-27）

审查基线为 `3f816d76e1`，最近发布标签为 `1.0.28-beta.30`。以下数据来自本次工作区与 PJX110 隔离包。未向远端推送或发布。

## 回归与处理

| 路径 | 修复及验收 |
| --- | --- |
| 交互卡片 | 修复前写入 files 根目录，备份只扫描 card_states 子目录。统一写入子目录，仅迁移 UUID 命名、符合原写入器完整 v1 格式的旧文件。读取和全量、增量备份均可触发迁移。已有目标优先，备份时将旧副本留作 .legacy。救援导出只读，正常备份跳过 .tmp。JVM 覆盖迁移、冲突、损坏回退、ZIP 解包读回、增量范围和删除。 |
| 固定表头 | 原先将完整表格宽度传给 Compose 固定约束，3 倍密度下 452 列放大到 220% 会产生 262,612 px。改为视口宽度的背景，随横向滚动平移，保留纵向固定表头。 |
| 图表数据 | 异常历史的预览最多 12 个系列、200 行、800 个数据单元格，超出列预算保留原始参数入口。正常原生表格按 50 行分页，JVM 核对三类图表分页拼接与完整 HTML 表格数据一致。未启用 Web 默认批次。 |
| 坐标轴 | 单侧边界完全排除数据时明确拒绝，恰好相等时仅扩展未指定端。用 java.util.Random(20261227) 重放 10,000 组，原先接受 7,016 组，其中 247 组范围异常。本次接受 6,173 组，范围异常和未捕获异常均为 0。拒绝数量增加还包括排除全部数据但原先仍可算出正跨度的输入。 |
| 工具输出 | 路径识别单遍扫描，保留退出码、路径及行号等提取优先级。同机 JVM 连续单行文本 16 KiB 单次复测从约 1,785 ms 降至 1.6 ms，40 KiB 约 3.6 ms。该测量用于定位算法开销，不代表 Android 端到端耗时。 |
| 皮肤与存储 | 迁移卡片、读图、搜索等控件。启动恢复阶段继续只依赖 GateTheme，核对 4 个原生文字按钮。TikZ 删除确认明确说明历史预览不可重新生成，旧设置字段保留用于备份兼容。 |

## 自动化验证

- `:app:testDebugUnitTest`、`:ai:testDebugUnitTest`、`:bettertext-markdown:testDebugUnitTest` 共 5,956 项，5,954 项通过，2 项条件跳过。跳过项为外部模型实验和当前 Windows 环境的符号链接测试。
- `python -B -m unittest discover -s scripts -p "test_audit*.py"` 共 55 项通过。皮肤审计通过，文档审计 L/P/N 均为零，IME 审计 A 与 A' 均为零，仍有 53 项非阻断告警。长文件审计 59 项中仍有 47 项待裁决，未批量豁免。
- PJX110 运行隔离包 `app.androidrik.rikkahub.nativeverification.debug`，卡片旧文件进入 ZIP、452 列缩放及双轴滚动、51 行图表翻页往返，连续两轮各 3 项通过。宽表用例验证 DataTable 与末行、末列表头的实际可见性，未覆盖完整聊天导出或帧率。

## 复现真机验收

独立测试 APK 在该机型启动时报告找不到 instrumentation。以下命令使用仓库的同包宿主。安装前核对 APK 的 applicationId，确保为上述隔离包。每次修改测试源码后重新构建，避免沿用旧副本。

```powershell
python -B -c "import sys; sys.path.insert(0,'scripts/verification'); from build_group_chat_g01_host import build_host; build_host('review-dec27', ('ui/components/table/WideTableDeviceTest.kt','data/cards/CardBackupDeviceTest.kt'))"
$apk = "app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
$id = (Get-Content -Raw app/build/outputs/apk/debug/output-metadata.json | ConvertFrom-Json).applicationId
if ($id -ne "app.androidrik.rikkahub.nativeverification.debug") { throw "Unexpected applicationId" }
adb install -r -t $apk
if ($LASTEXITCODE) { throw "Install failed" }
adb shell am instrument -w -e class app.androidrik.rikkahub.data.cards.CardBackupDeviceTest,app.androidrik.rikkahub.ui.components.table.WideTableDeviceTest app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
```

## 本地 Release

使用 `:app:assembleRelease --offline --max-workers=2` 构建完整应用，未调整版本号或发布。arm64 APK 为 31,792,773 B（30.32 MiB），SHA-256 为 `01b2c2acfef6c53b280b782fba247a832f1de0202bca8c3b54d82b2043129751`。相较 [beta.30 登记资产](../../releases/legacy/1.0.28-beta.30.md) 的 78,988,223 B 下降约 59.75%，主要来自此前 T1 移除的 TeX/ICU 资源及库，不能将差值归因于本轮修复。

arm64 包内 DEX、原生库、Web 静态文件分别占 12,241,898、7,490,398、3,236,698 B。未发现压缩后大于 50 KiB 且内容相同的重复条目。arm64 的 apksigner 验签、R8 必需类检查（609 项）、DEX 方法大小检查均通过。arm64、x86_64 及 universal 三个 APK 的 16 KB 原生库检查均通过。本轮未把正式包安装到日常使用环境。
