# 与上游的关系与差异

> 本文保留原根 README「与上游的关系」一节的全部说明；功能层面的差异见[本项目定制功能（明细）](customizations.md)与[继承自上游的核心功能（明细）](inherited.md)。

- **基线**：分叉自上游 `2c980642`（`2.4.5`）。本仓历史 = **上游真实提交（哈希未变）** + 本项目定制提交；上游主线已发布 `3.4.1`（2026-12-21；本仓同步台账已评估到 `ad431bc5b`，2026-12-27，上游版本仍 `3.4.1`），本仓不追上游版本号，只逐条评估吸收。
- **跟进方式**：不整体合并上游；按需人工评估后**选择性吸收**（关键修复 / 低成本高价值功能），提交信息中标注来源。
  逐条评估记录与「不吸收」的理由见 [`docs/planning/upstream-analysis.md`](../planning/upstream-analysis.md)。
- **发布前重写**：本项目在私有仓迭代，公开前对**包名**与**提交身份**做了重写，因此历史短哈希与私有仓不同——
  文档中出现的旧短哈希无法在本仓定位，请用提交信息关键词检索（见 [`docs/README.md`](../README.md)）。
- **不回推上游**：上游明确不接受 PR，故本项目改动不回推。
- **预编译包**：**自 `1.0.28-beta.7` 起**随 release 提供 arm64-v8a APK（见[版本状态与下载安装](../guides/download-install.md)与 [Releases](https://github.com/Fantasycvh/RikkaHub-Neomix/releases)）；更早版本只有 tag，需自行构建。签名为自签密钥，**换密钥会导致无法覆盖升级**。
- **反馈渠道**：本仓**有意不接 issue**（GitHub 里 issue 功能是关的）。使用问题、功能想法、以及「上游是否也有该问题」的确认，请到
  [💬 Discussions](https://github.com/Fantasycvh/RikkaHub-Neomix/discussions) 讨论。
  **属于上游 RikkaHub 本身的 bug / 功能，请提到 [上游仓库](https://github.com/rikkahub/rikkahub/issues)**——本项目是非官方 fork，与上游无从属关系，上游也不处理本仓的问题。
- **Pull Request**：本仓**不整体合并上游、也不回推上游**，PR 只接受「**小、可验证、带测试**」的改动。
  动手前请先读 [`CONTRIBUTING.md`](../../CONTRIBUTING.md)，PR 模板会自动带出自查清单。
