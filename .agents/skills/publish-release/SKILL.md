---
name: publish-release
description: Use this skill when users request to publish a release update for RikkaHub Neomix (write release notes, bump version, tag, and let CI build and publish).
---

# Publish Release

本仓库的发版流程：**本地只写发布说明存档、升版本号、打 tag**；构建、验签、发布、资产信息回填
全部由 `.github/workflows/release.yml` 在 CI 上完成，本地不需要构建 APK。

本地 `gh` 命令一律带 `-R Fantasycvh/RikkaHub-Neomix`；git 推送用 `origin`。
只有 arm64-v8a 一个 APK 资产（`Neomix-<版本>-arm64-v8a.apk`）加 `mapping.txt.gz`，没有 Play 渠道。

## 更新日志

- 查看从上一次 release tag 到当前 commit 的修改（`git log <上一个tag>..HEAD --oneline`）。
- 总结更新内容并生成发布说明，写入 `docs/releases/<versionName>.md` 存档。
- BUG 修复和 UI 调整尽可能合并，确保「更新内容」与「问题修复」条目总数各不超过 10 条。
- 日志中避免出现技术名词；每条只写一句话，说清核心功能即可，不要附带同一功能的次要行为、
  交互细节和提示类改动。
- 功能条目中文不超过 20 个字，英文同样简短；合并的 BUG 修复条目可以例外，但只列问题本身。
- 涉及数据库迁移的版本，必须写「升级 / Upgrade」章节说明迁移范围与备份提醒。
- 存档格式（CI 取 `tail -n +3` 作为 Release 正文，即跳过标题行和空行）：

```markdown
# RikkaHub Neomix — <version> (<versionCode>)

### 更新内容

- xxx

### 问题修复

- xxx

### Updates

- xxx

### Fixes

- xxx

### 升级 / Upgrade

（如有数据库迁移）

### 下载 / Download

| 文件 / File | 大小 / Size | SHA-256 |
| --- | --- | --- |
| `Neomix-<version>-arm64-v8a.apk` | 待 CI 构建后回填 | 待 CI 构建后回填 |
```

「下载」表中恰好保留两个「待 CI 构建后回填」占位符（第一个是大小、第二个是 SHA-256），
CI 发布后会自动回填并把提交推回 master；占位符必须原样照抄，写错会被 CI 的断言拦下。

更新日志写完后，请求用户确认是否合理，等到用户确认后再继续。

## 流程

1. **检查版本号**：读取 `app/build.gradle.kts` 里的 `versionName` 和 `versionCode`。
   新 `versionName` 不能和已有 tag 重复，`versionCode` 必须比上一个版本大。
   用户没给新版本号时按现有序列递推（当前为 `1.0.28-beta.N` 系列），向用户复述确认后再改。
2. **写发布说明存档** `docs/releases/<versionName>.md`（按上面的格式），并在
   `docs/releases/README.md` 的登记表顶部加一行（版本、日期、资产列先留空）。
3. **bump 并提交**：改 `app/build.gradle.kts` 的 `versionName`/`versionCode`，
   提交信息用 `chore(release): bump <version> (<versionCode>) + 发布说明归档`。
4. **检查代码已推送**：工作区干净，且当前 HEAD 已在 `origin/master` 上
   （`git fetch origin` 后 `git status` 不显示 ahead）。tag 打在未推送的提交上，
   CI 构建出来的就不是用户以为的那份代码。
5. **打 tag 并推送**（推送前向用户确认）。tag 用**不带 v 前缀**的版本名，如 `1.0.28-beta.28`：

   ```bash
   git tag <版本名>
   git push origin <版本名>
   ```

   CI 会校验 tag 与 `versionName` 一致（带或不带 `v` 前缀均可，但必须与 versionName 匹配），
   不一致直接失败。
6. **等待 CI**：`gh run list -R Fantasycvh/RikkaHub-Neomix --workflow release.yml` 找到这次运行，
   再 `gh run watch <run-id> -R Fantasycvh/RikkaHub-Neomix --exit-status` 等它结束。
   - 失败时用 `gh run view <run-id> -R Fantasycvh/RikkaHub-Neomix --log-failed` 查原因并告诉用户；
     修好后用 `gh run rerun <run-id> -R Fantasycvh/RikkaHub-Neomix --failed` 重跑，不要删 tag 重打。
   - 流水线含验签闸（release keystore 固定指纹）和包名/启动入口对账，失败多与
     secrets 配置或 manifest 变更有关。
7. **核对发布结果**：确认 Release 已发布（版本含 beta/exp/alpha/rc 时 CI 自动标 prerelease），
   资产为 `Neomix-<版本>-arm64-v8a.apk` 和 `mapping.txt.gz`，正文取自仓内存档。
   CI 会尝试把回填提交推回 master；**推送被拒时（master 已前移）需要本地手工对齐**：
   拉取后在 `docs/releases/<version>.md` 里填上资产大小与 SHA-256（`gh release view <版本名>
   -R Fantasycvh/RikkaHub-Neomix --json assets` 可查），再补提交推送。
8. **同步登记表**：确认 `docs/releases/README.md` 里该版本一行已含资产大小，缺失则补上。

## Constraints

- 推送 tag 即触发正式发版（Release 直接发布，不是草稿），推送前必须得到用户确认。
- 不要在本地构建或上传 APK，一切产物以 CI 为准。
- 不要修改 `docs/releases/` 里历史版本的存档。
- 不要提交 secrets 或 API keys。
