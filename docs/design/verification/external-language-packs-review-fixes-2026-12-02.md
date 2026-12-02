# 外置语言包审查问题修复（2026-12-02）

本轮修复针对 `175a8ac30d` 及关联语言包实现审查中的五项问题。

## 行为变更

- SAF 导入从首次读取即限制大小：ZIP 8 MiB、独立 XML 4 MiB；不依赖文件提供器报告大小，最多额外读取一个字节判定超限。
- 新导出的补丁标记 `isPatch: true`，使用 `formatVersion: 2`。导入必须已有同 ID 原包，按键合并 Android 词条，递归合并 Web 命名空间；未包含的内容保留。普通完整包仍使用格式 1，维持替换语义。旧客户端因格式不支持而拒收新补丁，避免误覆盖。
- 安装时将逐键源文 hash 写入同目录的 `source_hashes_<id>.json`，随语言包一起备份、恢复和删除。运行时重新加载时，按当前 APK 基线重算覆盖率、过期词条和占位符有效性；不兼容词条不参与资源覆盖，并进入补译模板。过期键不再截断到 500 个。
- 历史安装包没有 hash 文件时，只有基线一致且原来未标过期的键能够恢复可信 hash；其余保守标记待复核。此前已导出的无标记格式 1 补丁无法可靠区别于完整包，应重新导出补丁，格式 1 仍遵循完整包替换语义。
- ZIP 和 XML 导入校验并规范化语言标签。Web 日期展示另外进行合法标签回退，兼容历史坏元数据；译文本身仍可使用。
- 配置矩阵保存并恢复 `yes/no/auto/custom_schedule/custom_bedtime` 原模式；无法识别原状态时拒绝修改，恢复失败会使验收失败。

## 回归入口

```powershell
$env:GRADLE_USER_HOME = 'F:/build/gradle-home'
.\gradlew.bat :app:testDebugUnitTest --tests '*LanguagePackTest' --tests '*LanguagePackSettingsTest' --tests '*BackupCoverageTest' --tests '*SerializationKeepTest' --offline --max-workers=2 --console=plain

cd web-ui
pnpm run test:i18n
pnpm exec tsc --noEmit
```

真机专用隔离包（不安装到正常包名）：

```powershell
python scripts/verification/build_language_pack_host.py
python scripts/verification/run_language_pack_extended.py --serial 6c841f95 --reset-profile --only all
python scripts/verification/run_language_pack_device.py --serial 6c841f95 --skip-install --reset-profile
```

`--only review-fixes` 可单独验证补丁回导保留 Android/Web、模拟跨基线升级并重开存储、非法 locale 拒收及首次读取限额。

## 最终验证结果

- JVM：33 项全部通过（`LanguagePackTest` 15、`LanguagePackSettingsTest` 3、`BackupCoverageTest` 10、`SerializationKeepTest` 5）。
- Web：`test:i18n` 与 `tsc --noEmit` 通过；覆盖历史非法语言标签回退、日期格式化不抛异常、有效标签规范化及译文继续可用。
- IME 审计：A/A' 均为 0；`git diff --check` 通过。
- 真机：PJX110 / Android 15 / API 35，隔离 Debug 包 `app.androidrik.rikkahub.languageverification.debug`，最终安装 APK SHA-256 为 `4793e467804ae7d0da24d5c3fa42b27fb974f5918a87b3ae832108b7bad07662`，与本地产物一致。
- 设备检查合计 **61 项全部通过**：原矩阵 32 + 独立冷启动 1；安全模式逃生 4、XML/SAF 导出删除 5、配置矩阵 4、新增审查回归 4、损坏/备份/OAuth 10、备份后冷启动 1。
- 另以系统自动深色模式作为配置矩阵起点，确认整套扩展测试后仍为 `auto`；外层清理最终恢复测试前的 `no`。字体缩放、屏幕旋转设置前后一致。正常 Release/Debug 应用安装路径均未变化。
- 本轮未重跑 Release/R8、其他 Android 版本/OEM 或真实第三方账号授权；既往验收记录不计入本轮结果。

证据：`build/language-pack-review/` 下的 `fix-jvm-final.log`、`fix-device.log`、`night-mode-restoration.json`、`fix-ime.log`；`build/language-pack-acceptance/` 下的 `review-fixes.json`、各 `extended-*.json`、`results.json`、`cold-start.json`、`normal-profiles.json` 和 `extended-installation.json`。
