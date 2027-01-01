# 版本状态与下载安装

> 本文汇总版本现状、发布节奏与预编译 APK 的下载安装说明；根 README 只保留简短版本指引与链接。

## 版本现状

- **发布**：正式版 **`v1.0.27`**（`1.0.27 (294)`）；最新预发布 **`1.1.0-beta1.2`**（`1.1.0-beta1.2 (339)`，2027-01-01，tag 与 arm64 APK 已上架，说明见 [`docs/releases/1.1.0-beta1.2.md`](../releases/1.1.0-beta1.2.md) 与 [Releases](https://github.com/Fantasycvh/RikkaHub-Neomix/releases)）。
- **beta1.2 要点**：沉浸模式（舞台背景、正文拆泡与内心独白）、提示词编辑界面重构、会话标题跑马灯、MCP 按服务器自定义工具调用超时、长文档按需读取可关闭、流式与滚动更流畅；无数据库结构变更，设置数据自动升级到新格式。
- **Nightly**：滚动预发布 **`Nightly Build`**（`nightly` 标签随构建移动，最近构建 2026-12-30）承接尚未进版本号的 `master` 提交；IM 模式与可切换 UI 设计语言随 beta.30、交互卡片与本地绘图库随 beta.31、数据可视化与多工作区随 beta1 / beta1.1、沉浸模式随 beta1.2 发布。
- **APK**：**自 `1.0.28-beta.7` 起随 release 提供预编译 APK**（仅 arm64-v8a，见下方「预编译 APK 下载与安装」）；更早的 `1.0.28-beta.1`…`beta.6` 与 `v1.0.27` 仅 tag、无资产。
- **tag 前缀**：`v1.0.0`–`v1.0.27` 带 `v`，**自 `1.0.28-beta.1` 起不再带 `v`**。

## 预编译 APK 下载与安装

自 **`1.0.28-beta.7`** 起，[Releases](https://github.com/Fantasycvh/RikkaHub-Neomix/releases) 附带 arm64-v8a APK（**只有这一个架构**）；此前的 `v1.0.27` 与 `1.0.28-beta.1`…`beta.6` 仅 tag、无资产。

| 项 | 值 |
|---|---|
| 文件 | `Neomix-<versionName>-arm64-v8a.apk`（如 `Neomix-1.1.0-beta1.2-arm64-v8a.apk`） |
| 架构 | **仅 arm64-v8a**（真机；x86_64 模拟器请自编） |
| 签名 | 自签密钥 `CN=neomix`，证书 SHA-256 `D1:5B:69:3A:20:10:B2:EE:5F:78:F3:A6:EE:D0:A1:57:E0:74:B4:B2:0F:47:6E:C3:1F:5C:91:74:D9:4E:EC:78` |
| 安装 | `adb install -r Neomix-<version>.apk`；或手机端打开安装（需允许「安装未知来源」） |
| 校验 | `sha256sum <apk>`（Windows：`certutil -hashfile <apk> SHA256`）；每次的 SHA-256 写在对应 release 说明里 |
| 升级 | `beta.1` 起所有版本均为同一把密钥 ⇒ 可直接覆盖升级、本地数据保留；**换密钥或装其他签名的包必须先卸载（会丢数据）** |

> 本仓不提供 Google Play / 上游官方签名，安装前请核对签名与 SHA-256。发布说明原文存档在 [`docs/releases/`](../releases)。
> 最新预发布为 **`1.1.0-beta1.2`**（2027-01-01；精确 APK 大小与 SHA-256 见[发布说明](../releases/1.1.0-beta1.2.md)及 Release 资产）；`nightly` 标签随每次构建移动，属于滚动预发布。
> 只想自己构建：见[构建指南](build.md)；构建产物包含 `arm64-v8a` / `universal` / `x86_64` 三个 APK。
