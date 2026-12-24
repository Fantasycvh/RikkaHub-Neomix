# 备份恢复六条吸收验证（NMoi D596 `d190eb8`，2026-12-24）

> 来源：NMoi `d190eb8`（`fix(backup): 备份恢复六条（#1）——工作区、pending 库、快照、进程级、基准摘要、草稿（D596）`）。本仓按自身备份架构逐条对照吸收；**工作树未提交、未推送**。

## 逐条对照

| # | NMoi 原条 | 本仓处置 |
|---|---|---|
| ① | 覆盖只清包里真收了的工作区 | **已有等价 / 无此缺陷**：本仓覆盖恢复从不整目录清理工作区文件，`WorkspaceBackupHelper.restoreEntry` 只按 zip 条目写入目标文件（`resolveRestoreTarget` 防 zip-slip），未收录的工作区原样保留；不新增清理逻辑。 |
| ② | pending 库 `.tmp` + fsync + 原子换名，启动只认完整文件 | **已实施**：`PendingRestoreStore.stage` 先校验 SQLite 文件头（`SQLite format 3\0` + ≥100 字节），`moveDurably` 对源/目标 fsync 后再换位、目录 fsync 后才写 marker；`applyIfPending` 再验头，残缺 payload 不入换库流程。 |
| ③ | 换库前对旧库做一致快照（含 WAL），失败不换 | **已有等价**：换库前有 A 档 `safety_backup`（`BackupArchiveWriter` 用 `VACUUM INTO` 一致性快照）；`PendingRestoreStore` 将旧库 `db/-wal/-shm` 三件套完整移入 `restore_applied/`，Room 打开成功才 `confirmApplied`，打开失败由 `rollbackIfUnconfirmed` 原样放回；不少 WAL、不直接 rename 单文件。 |
| ④ | 换库只在进程级做一次 | **已有等价**：`RikkaHubApp.doBoot` 在 Application 启动、startKoin 之前执行 `applyIfPending`，`startupRunning` CAS + pending/applied 状态消费；Activity 重建不会触发换库。 |
| ⑤ | 合并导入记基准摘要，换库前发现本机库变了就中止并提示 | **已实施**：`MergeDatabaseOutcome.baseDigest` 在 `VACUUM main INTO base` 后、清理世界书状态及合并前取 `sha256Of(base)`，随 `PendingRestoreStore.stage(baseDigest=…)` 写入 `pending.marker`；启动时 `DatabaseFingerprint.digest` 对当前库做同样 `VACUUM INTO` 后比对，不一致则清 pending、抛 `PendingRestoreExpiredException`，`doBoot` 捕获后继续用旧库启动并置 `restoreExpiredNotice` 弹窗「导入已过期，请重新导入」。 |
| ⑥ | 草稿进备份（仅文字、覆盖清文字留附件、报告条数） | **已实施**：新增 `DraftBackup`。`FILES` 且 `MISC` 分组在范围内时写入 `drafts.json`（仅 `chat_drafts.json` 里的非空 `text`，无草稿也写空清单）；`classifyBackupEntry` 归 `FILES` section；恢复时 OVERWRITE 覆盖/补入并把备份外草稿文字清空（附件等字段保留、空壳对象移除），MERGE 覆盖/补齐、保留本机其它草稿；非法 payload 抛错不误清；`RestoreOutcome.draftsRestored` + 三语 Toast；`BackupVM` 在 WebDAV/本地/S3/快照恢复后调用 `ChatDraftStore.reloadFromDisk()` 取消旧去抖并重读文件。 |

## 关键实现

- `PendingRestoreStore`：`isCompleteSqliteFile`、`moveDurably`/`syncFile`/`syncDirectory`、`PendingManifest.baseDigest`、`PendingRestoreExpiredException`；保留原 `applyIfPending(filesDir, dbFile, validate)` 重载，新逻辑在带 `fingerprint` 的 4 参版本。
- `DatabaseFingerprint.digest(dbFile, workDir)`：打开 **requery 内置 SQLite**（与 Room `RequerySQLiteOpenHelperFactory` 同一引擎，旧 Android 也支持 `VACUUM INTO`）做 `VACUUM INTO` 逻辑一致快照（含已提交 WAL 页）→ `sha256Of`；`merge` 基准与启动校验同一生成方式，不受系统 SQLite 版本影响。
- `DraftBackup`：`exportTexts/encode/importBytes`、`ZIP_ENTRY = "drafts.json"`；writer 在 `FILES` 分支写入、collect inputs 计入空间估算；restorer 在第二遍 `restoreUserFileEntry` 应用（受 `MISC` 排除约束）。
- `BackupVM`：新增 `ChatDraftStore` 构造注入与 `reloadDraftsAfterRestore()`（四个整库/快照恢复路径）。
- 文案：`startup_restore_expired_title/message`、`backup_page_restore_drafts_restored`（en / zh / zh-TW）。

## 验证

- JVM：`PendingRestoreStoreTest`（含新增 SQLite 头拒绝、残缺头拒绝、基准摘要匹配/过期 4 条；旧少量测试的假库补 100 字节 SQLite 头）、`DowngradeQuarantineStoreTest`、`DraftBackupTest`（7 条）、`ChatDraftStoreTest`（含重载取消旧去抖 1 条）、`BackupScopeRestoreTest`、`BackupCoverageTest`、`BackupManifestTest` 全绿；`:app:compileDebugKotlin`、`:app:compileDebugAndroidTestKotlin` 通过。
- 真机 `DatabaseFingerprintInstrumentedTest`（b311c10e1a7d，同包宿主 `build/verify-host/`，测试与摘要均走 requery SQLite 引擎）：**OK (1 test)，0.21s**——WAL 未 checkpoint 时连续摘要一致、写入后变化、与 merge 基准 `VACUUM INTO` 摘要一致、关库重开后摘要稳定；证据 `build/verify-host/db-fingerprint-result.txt`。回归 `MessageIndexCorruptionTest` **OK (1 test)**。
- 测试后已重建普通 `:app:assembleDebug`（package=`app.androidrik.rikkahub.debug`、无 instrumentation）。

## 未覆盖 / 边界

- ①、③、④为本仓原有设计等价项，未写新代码；③ 的快照失败阻断语义由原 A 档 `runCatching` fail-open 保留（本仓恢复前安全备份失败不阻断恢复，与 NMoi「快照没成不换库」语义不同但已有「换库失败自动回滚旧库三件套」兜底）。
- ⑤ 的基准生成依赖 SQLite `VACUUM INTO`，走 requery 内置 SQLite（与现有 Room/merge 路径同一引擎，不受系统版本限制）。
- 真机只验证了摘要算法与旧索引损坏回归，未做整机四步手工流程（导出→合并导入→期间写库→重启过期弹窗）；`BackupVM` 的草稿重载与弹窗为编译/JVM 覆盖。
