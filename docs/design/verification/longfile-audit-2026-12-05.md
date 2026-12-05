# 超长文件周度盘点 · 首次基线（2026-12-05）

> 性质：**只读盘点**。本文不含拆分方案，也不改任何源码；凡未裁决项一律回到人工闸门。  
> 口径：`python scripts/audit_longfile.py`（阈值 800 行，排除 vendored / 生成物 / 测试 / 构建产物）。  
> 台账：`scripts/longfile_decisions.json`（`keep` 需写理由 + 日期；未登记即「待裁决」）。  
> 上游台账：[`design-longfile-split-refactoring.md`](../completed/design-longfile-split-refactoring.md)（2026-11-07 批次 1–11d 的拆分记录）。

## 0. 一句话结论

拆分成果**保住了大部分**（8 个头部文件仍低于拆分后水位），但**6 个头部文件回涨**，其中 `ChatService.kt`  
（3518 → **5719**）已反超拆分前的基线；另有 **14 个 11-07 台账未覆盖的新达标文件**（含 3 个 `web-ui/` 的 tsx）。  
说明「拆一次就一劳永逸」不成立——这正是把盘点从一次性台账升级为**周度体检**的直接依据。

## 1. 台账对照（§1 头部 15 个文件）

| 文件                                                    | 台账（11-07 基线） | 现状                    | 差                 |
| ----------------------------------------------------- | ------------ | --------------------- | ----------------- |
| `service/ChatService.kt`                              | 3518         | **5719**              | **+2201（已超过拆分前）** |
| `data/ai/GenerationHandler.kt`                        | 2084         | 2804                  | +720              |
| `ui/pages/chat/ChatPage.kt`                           | 1370         | 1878                  | +508              |
| `ui/pages/setting/SettingMcpPage.kt`                  | 1331         | 1407                  | +76               |
| `ui/pages/mediacreation/MediaCreationComposer.kt`     | 1241         | 1341                  | +100              |
| `ui/pages/setting/components/TTSProviderConfigure.kt` | 1204         | 1307                  | +103              |
| 其余 8 个                                                | ≥800         | 与台账持平或更小              | 拆分成果仍在            |
| `ui/pages/chat/Export.kt` 等                           | —            | 已不存在（拆成 `Export*.kt`） | 拆分完成              |

> 回涨的共同形态：**拆分留下的是"编排壳"，新功能持续往壳里堆**。`ChatService` 是最典型的——它每次新增一条  
> 会话级能力（护栏、通知、任务、审批）都往同一个类里加方法，没有对应的「新能力 → 新伴生文件」纪律。

## 2. 11-07 台账完全未提及的 14 个新达标文件

| 行数   | 文件                                                  | 备注                           |
| ---- | --------------------------------------------------- | ---------------------------- |
| 1332 | `ui/pages/setting/SettingModelPage.kt`              | 设置页                          |
| 1283 | `web-ui/app/components/conversation-sidebar.tsx`    | 11-07 台账只盘 Kotlin，Web 前端从未纳入 |
| 1228 | `web-ui/app/routes/conversations.tsx`               | 同上                           |
| 1118 | `ui/pages/setting/search/SettingSearchIndex.kt`     | 设置搜索索引                       |
| 1070 | `ui/pages/chat/ChatVM.kt`                           | 台账 §8.2 记 694 行，现 +376       |
| 888  | `ui/pages/backup/BackupVM.kt`                       | 台账 §8.2 记 670 行，现 +218       |
| 837  | `web-ui/app/components/input/chat-input.tsx`        | 同上，Web 前端                    |
| 828  | `data/ai/tools/ShellCommandApproval.kt`             | 工具域                          |
| 824  | `ui/components/message/ChatMessageTools.kt`         | 消息渲染                         |
| 818  | `service/ScheduledTaskRunner.kt`                    | 定时任务                         |
| 818  | `workspace/.../WorkspaceBackgroundTasks.kt`         | 工作区后台任务                      |
| 808  | `data/ai/tools/local/PhoneUseTool.kt`               | 工具域                          |
| 807  | `ui/pages/mediacreation/MediaCreationRecordItem.kt` | 媒体创作                         |
| 806  | `ui/pages/extensions/skills/SkillsPage.kt`          | 技能页                          |

**结论**：`web-ui/` 需要纳入盘点口径（本次已纳入扫描范围，但 11-07 台账从未评估过它）。

## 3. 待裁决清单（53 项）

完整清单不在此重复——跑脚本即得，且**行号/行数会随演进漂移**，以开工时的实时输出为准：

```bash
python scripts/audit_longfile.py                  # 全量清单（待裁决/不拆 混排）
python scripts/audit_longfile.py --format md      # 可直接贴进台账的表格
python scripts/audit_longfile.py --fail-on-new    # CI 棘轮：出现未裁决项即 exit 1
```

**处置流程**（人工闸门在前，规划稿在中间）：

1. 逐条裁决 `split` / `keep`；`keep` 必须写理由（契约注释、纯数据表、死代码待处置…），写入  
   `scripts/longfile_decisions.json`，此后该条不再出现在「待裁决」里；
2. 裁决为 `split` 的，按「一个子包一次」排序 → 出**规划稿**（拆分表 + 契约红线 + 验收方式）→ 人工确认；
3. 实施阶段遵守 AGENTS.md「重构与架构维护」的执行纪律（characterization 测试先行、顺序断言、纯搬运）；
4. 拆完复跑本脚本，行数下降即为验收证据之一（另加单测 + `scripts/audit_ime_trap.py`）。

## 4. 本次已登记的「不拆」（6 项，理由摘要）

`RikkaHubApp.kt`（postReadyInit 三类反直觉契约属注释级资产）· `WorkspaceRepository.kt`（可中断读/不可中断写成对骨架）·  
`ModelRegistry.kt`（纯数据表 + R8 keep + 聚合顺序参与平局）· `ChatCompletionsAPI.kt`（streamText 是历史修复现场）·  
`FilesManager.kt`（AppScope 吞异常是特性）· `GoogleSans.kt`（死代码，处置是删除或压缩，与拆分无关）。

## 5. 排除项（不参与盘点，均为「按设计不该拆」）

`material3/material-color-utilities/`（vendored 上游）· `terminal/.../com.termux.terminal/`（vendored termux）·  
`app/src/main/assets/html/`（第三方 minified 资源）· `_measure/`（量测沙箱 + vendored 副本）·  
`scripts/verification/`（验收 harness）· `src/test`、`src/androidTest`、`src/testFixtures`（测试内聚是优点）。

## 6. 复现

```bash
python scripts/audit_longfile.py --threshold 800 --format md
python -B scripts/test_audit_longfile.py     # 脚本自测（13 例）
```

脚本为纯只读：不写文件、不生成时间戳，报告落点由调用方决定。
