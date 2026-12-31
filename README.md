<div align="center">
  <img src="docs/icon.png" alt="App Icon" width="100" />
  <h1>RikkaHub Neomix</h1>

基于 [RikkaHub](https://github.com/rikkahub/rikkahub) 的**非官方**定制版，原生 Android LLM 聊天客户端。

[Upstream RikkaHub (English)](https://github.com/rikkahub/rikkahub)
</div>

> ⚠️ **非官方 fork**：与上游 [rikkahub/rikkahub](https://github.com/rikkahub/rikkahub) **无从属关系**，上游不处理本项目的问题；本项目由个人维护，部分功能未经测试，**不承诺及时响应**。AGPL-3.0 许可，保留上游 `LICENSE` 与出处。
> 本仓**有意不接 issue**，反馈请走 [💬 Discussions](https://github.com/Fantasycvh/RikkaHub-Neomix/discussions)；应用显示名 **Neomix**（仓库名 `RikkaHub-Neomix`），包名 `app.androidrik.rikkahub`。
> 当前正式版 `v1.0.27`，最新预发布 `1.1.0-beta1.1`（升级前请阅读版本说明），另有滚动预发布 `Nightly Build`；自 `1.0.28-beta.7` 起 [Releases](https://github.com/Fantasycvh/RikkaHub-Neomix/releases) 提供 arm64-v8a APK。

## 主要能力

- **多提供商对话**：OpenAI、Google、Anthropic 等兼容接口，自定义 API / URL / 模型、请求头与请求体
- **多模态与媒体**：图片、文本、PDF、DOCX 输入，输入区图片预览与画板，图像生成，语音（TTS / ASR）
- **对话体验**：消息队列、消息分支、搜索、收藏、分享、统计、AI 翻译
- **内容渲染**：Markdown（代码高亮、LaTeX 公式、表格、Mermaid）、图表工具
- **工具与扩展**：MCP（含 OAuth）、多搜索提供商、Skills、提示词变量、自定义 Agent
- **Agent 与终端**：基于 proot 的 Linux 工作区、多 Tab 终端、内置技能
- **记忆与角色**：类 ChatGPT 记忆、SillyTavern 角色卡导入
- **数据与多端**：S3 / WebDAV / 本地备份恢复、Web 访问
- **界面**：Material You、深色模式、ExpressivePopup、悬浮窗层、模型列表折叠与元数据补全

## 本项目定制概览

- **对话与生成**：断流草稿保留与重试分流、自动上下文压缩、消息引用与划选追问、斜杠命令与流式滚动、会话草稿持久化、上下文容量面板、真 tokenizer、生成来源标注、拼装预览与缓存诊断
- **群聊与自动化**：多助手群聊、目标连跑、定时任务、跟进议程与主动跟进
- **Agent / 工作区**：子代理、工作区后台任务、护栏与预算、SSH 工作区增强
- **知识与提示词**：RAG 知识库、正则与世界书增强、SillyTavern 深化、三类记忆（画像 / 话题 / 事务）、文件记忆、共享记忆库与取证、助手记忆导入导出
- **插件扩展（实验性）**：JSON 规则插件、JS 单文件插件、能力声明与逐项授权
- **网络与提供商**：提供商多 Key 与故障转移、备用模型链、启停与真删除、模型拉取反馈、模型批量管理
- **备份与数据**：备份加固、对话导入导出（含 DeepSeek 官方导出包 / Chatbox v2）、收藏管理增强、局域网双向同步、本地自动备份
- **媒体与可视化**：媒体生成扩展、会话内生图、图片搜索、HTML / SVG 交互卡片、本地绘图库（RikkaGeo / RikkaChem / RikkaDiag）
- **稳定性与安全**：日志落盘与脱敏、协议与限流纪律、纯净请求、权限档位与会话级覆写
- **界面与个性化**：自定义主题、聊天页轻量个性化、可切换 UI 设计语言、中心圆环输入与双主壳、代码 / 终端字号与全屏阅读器、代码块一键设为助手、设置全局搜索、外置社区语言包、移除上游营销

## 文档

| 文档 | 内容 |
|---|---|
| [功能与差异](docs/features/README.md) | 定制功能明细、继承上游清单、与上游的关系、未验证项 |
| [版本状态与下载安装](docs/guides/download-install.md) | 正式版 / 预发布 / Nightly、APK 下载、安装、校验与升级 |
| [构建指南](docs/guides/build.md) | 环境要求、构建与测试 |
| [原生库说明](docs/guides/native-libs.md) | 构建时编译与预编译签入的原生库 |
| [致谢](docs/acknowledgements/README.md) | 借鉴项目、作者与出处明细 |
| [排查 Q/A](docs/troubleshooting/README.md) | 已知问题与排查（逐条 Q/A） |
| [完整文档索引](docs/README.md) | 全部设计、调研、发布与参考文档 |

## 致谢

| 项目 | 链接 |
|---|---|
| RikkaHub | [rikkahub/rikkahub](https://github.com/rikkahub/rikkahub) |
| Yuihub | [xiaoyuili/Yuihub](https://github.com/xiaoyuili/Yuihub) |
| SillyTavern | [SillyTavern/SillyTavern](https://github.com/SillyTavern/SillyTavern) |
| bigeye（Aria-EQ） | [suanrongqieqiezi/bigeye](https://github.com/suanrongqieqiezi/bigeye) |
| 华灯 | [MiaoWuNYA/rikkahub-sillytavern-android](https://github.com/MiaoWuNYA/rikkahub-sillytavern-android) |
| SoLab | [MT 论坛开源帖](https://bbs.binmt.cc/forum.php?mod=viewthread&tid=171659) |
| Cuplivo | [cuplivo/cuplivo](https://github.com/cuplivo/cuplivo) |
| Kelivo | [Chevey339/kelivo](https://github.com/Chevey339/kelivo) |
| senera | [yuanplussfive/senera](https://github.com/yuanplussfive/senera) |
| MineChat | [Mr060805/MineChat](https://github.com/Mr060805/MineChat) |
| agentd | [hue913/agentd](https://github.com/hue913/agentd) |
| rikkahub-pro（Turbo） | [dcs666/rikkahub-pro](https://github.com/dcs666/rikkahub-pro) |
| RikkaHub Math+ | [test27818/rikkahub-math-plus](https://github.com/test27818/rikkahub-math-plus) |
| rikkahub-agent | [ExTV/rikkahub-agent](https://github.com/ExTV/rikkahub-agent) |
| BiliPai | [jay3-yy/BiliPai](https://github.com/jay3-yy/BiliPai) |
| Eta | [Mangi-11/Eta](https://github.com/Mangi-11/Eta) |

仅作设计参考：[opencode](https://github.com/anomalyco/opencode) · [Codex](https://github.com/openai/codex) · [Cherry Studio](https://github.com/CherryHQ/cherry-studio) · [Claude（Anthropic）](https://claude.com/product/overview) · [橘瓣 OrangeChat](https://github.com/watermio123-droid/orangechat)

## 技术栈

- [Kotlin](https://kotlinlang.org/)（2.4.20）/ [Jetpack Compose](https://developer.android.com/jetpack/compose)
- [Koin](https://insert-koin.io/) / [Room](https://developer.android.com/training/data-storage/room) / [OkHttp](https://square.github.io/okhttp/)
- [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) / [Material You](https://m3.material.io/) / [Navigation 3](https://developer.android.com/guide/navigation/navigation-3)

## License

[GNU Affero General Public License v3.0](LICENSE)（AGPL-3.0）。
本项目基于 [RikkaHub](https://github.com/rikkahub/rikkahub)（AGPL-3.0）。上游原版说明请直接查阅[上游仓库](https://github.com/rikkahub/rikkahub)，本仓不再单独维护含上游赞助、Play 渠道与旧构建前置条件的 README 快照副本。
