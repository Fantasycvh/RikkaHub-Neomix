# BetterText 迁出主仓并接入 Neomix fork（2027-01-01）

## 结论

本仓不再内嵌或编译 `bettertext-text` / `bettertext-markdown` 源码。BetterText 的源码、测试与 Neomix 定制由独立 fork [`Fantasycvh/bettertext`](https://github.com/Fantasycvh/bettertext) 维护；本仓通过 JitPack 的 `com.github.Fantasycvh.bettertext` 坐标消费五个公开产物：`bom`、`text`、`markdown`、`latex`、`highlight`。

**发布版本为 `0.1.6-neomix.1`（不带前导 `v`）**。Git tag 是 `v0.1.6-neomix.1`，JitPack 会去掉 tag 的前导 `v` 规范化 Maven 版本；实测带 `v` 的产物路径 404，不带 `v` 的五个 POM 均为 200。

## Fork 克隆与提交

- 本地克隆：`F:/build/projects/bettertext`，`origin` 指向 `git@github.com:Fantasycvh/bettertext.git`，`upstream` 指向 `https://github.com/re-ovo/bettertext.git`。
- `main` 以快进到上游 `v0.1.6`（`679d0c1`）后迁入三个定制提交；未改写任何上游历史。
- `c5d6879` `feat(text): port Neomix brush drawing and shared selection extensions`：迁入笔刷绘制、共享选区容器与引用动作测试；上游 `InlineExpansionTest` 保留。
- `9dc7ab1` `feat(markdown): port Neomix render document and rich Markdown extensions`：迁入渲染文档/流式单元、引用定义失效、丰富 Markdown 容器、剧透、脚注等主仓定制及测试。
- `deb43d3` `build: publish Neomix fork coordinates and document customizations`：发布组改为 `com.github.Fantasycvh.bettertext`，本地默认版本 `v0.1.6-neomix.1`，README/AGENTS/定制说明随之更新。
- 定制细节见 fork 的 [Neomix 定制说明](https://github.com/Fantasycvh/bettertext/blob/deb43d3b5e7f1517d9c4732c0803654516046291/docs/neomix-customizations.md)。`:latex`、`:highlight`、`:bom` 保持上游 `v0.1.6`。

## JitPack 发布（用户授权后执行）

- 推送 `origin main`：`6f073e0..deb43d3`。
- 创建并推送 annotated tag `v0.1.6-neomix.1`：tag 对象 `2d2c14db19b7545705557132904bd52ce5a4d1b5`，指向提交 `deb43d3b5e7f1517d9c4732c0803654516046291`。
- JitPack 状态 API：`https://jitpack.io/api/builds/com.github.Fantasycvh/bettertext/0.1.6-neomix.1/log` 返回 `status=ok`、`isTag=true`、`private=false`、`commit=deb43d3...`、`jdk=25`，模块为 `bom/highlight/latex/markdown/text`；构建约 68 秒完成。
- 产物仓库：`https://jitpack.io`；构建页 `https://jitpack.io/#Fantasycvh/bettertext`；产物路径为 `https://jitpack.io/com/github/Fantasycvh/bettertext/<module>/0.1.6-neomix.1/`。

## 本仓切换

- `gradle/libs.versions.toml`：BOM 与四个模块的 group 从 `com.github.re-ovo.bettertext` 改为 `com.github.Fantasycvh.bettertext`；版本采用 JitPack 的公开版本号 `0.1.6-neomix.1`（不带 `v`）。
- `settings.gradle.kts`：移除 `:bettertext-text`、`:bettertext-markdown` 两个内嵌项目；JitPack 仓库此前已在 `dependencyResolutionManagement` 中配置。
- `app/build.gradle.kts`：移除把官方 `text`/`markdown` 替换为本地项目的 `dependencySubstitution`；四个模块统一由 fork 的 BOM 约束。
- 删除内嵌的 `bettertext-text/`、`bettertext-markdown/` 全部跟踪文件；其历史仍可从 `git show <本次切换提交>^:bettertext-markdown/...` 取回，完整迁移后的版本在 fork 中维护。
- 同步更新 `AGENTS.md`、`docs/README.md`、`docs/troubleshooting/q03-upstream-ask-user-clipboard-crash.md`、历史设计文档的源码链接以及 `scripts/audit_docs_status.py` 的模块目录清单。

## 本地产物与 CI 的边界

迁移验证阶段执行过 fork 的 `./gradlew.bat publishToMavenLocal --no-configuration-cache`。由于当时默认版本是 `v0.1.6-neomix.1`，产物只在本机 `~/.m2/repository/com/github/Fantasycvh/bettertext/<module>/v0.1.6-neomix.1/`，不是公开来源。

现在主仓固定版本“0.1.6-neomix.1”（无前导 v），Maven Local 中不存在该版本目录；Gradle 缓存从 JitPack 下载了该版本的 `bom.pom`、四个模块的 `.module/.pom/.aar`。因此干净机器或 CI 只要可访问 `https://jitpack.io` 即可解析，不再依赖本机 Maven Local。fork 的本地 `publishToMavenLocal` 仅作为 fork 侧临时开发手段，发布正式版本仍以推送 tag + JitPack 构建为准。

首次带 configuration cache 的本地发布在拉取 Android Lint 依赖时遇到 TLS 握手失败；关闭 configuration cache 并降低并发后成功。主仓验证时一次 `--refresh-dependencies` 刷新全部插件遇到网络失败，改为正常解析新增版本（未刷新无关插件）后成功；用 `--rerun` 强制 `:app:testDebugUnitTest` 真正执行并确认使用公开版本。

## 验证

- fork：`./gradlew :text:testDebugUnitTest --rerun :markdown:testDebugUnitTest --rerun --no-configuration-cache` 通过。`:text` 两个测试类共 6 项；`:markdown` 六个测试类共 65 项；0 失败、0 跳过。
- fork：`publishToMavenLocal` 成功构建并发布 `bom/text/latex/markdown/highlight`；POM 中 `markdown` 仍带 `com.github.rikkahub:markdown:25d181c` 与 `jsoup:1.23.2`，`markdown` 对 `text` 的依赖解析到同一 fork 版本。
- JitPack：五个模块的 POM 在版本 `0.1.6-neomix.1` 下均返回 HTTP 200；构建 API 为 `ok`。
- 本仓：`:app:dependencyInsight --dependency com.github.Fantasycvh.bettertext --configuration debugRuntimeClasspath` 确认 `bom/highlight/latex/markdown/text` 全部解析为 `com.github.Fantasycvh.bettertext:*:0.1.6-neomix.1`，无旧 `re-ovo` 或 `:bettertext-*` 项目。
- 本仓：`:app:testDebugUnitTest --rerun -x :web:buildWebUi` 通过（`BUILD SUCCESSFUL`；767 个测试套件、5735 项测试、2 项跳过、0 失败、0 错误）。
- 文档：`python scripts/audit_docs_status.py` 输出 `L=0 P=0 N=0`；`python -B scripts/test_audit_docs_status.py` 30 项通过。

## 剩余边界

- fork 的 `main` 与 tag `v0.1.6-neomix.1` 已推送并公开可解析；本仓的切换提交仍是本地提交，未推送 `origin/master`（本轮授权只覆盖 fork 推送、打 tag 与 JitPack 发布）。
- 后续更新流程：fork 改代码并测试 → 推送 → 打新 tag（例如 `v0.1.6-neomix.2`）→ 等 JitPack 构建成功 → 本仓版本目录写去掉前导 `v` 的版本号。
