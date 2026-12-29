# 继承自上游的核心功能（明细）

> 以下为原根 README「核心功能（继承上游）」的完整清单，保留逐项说明；合并后的简表见根 README 的「主要能力」。

- 🎨 Material You 设计 + 🌙 深色模式
- 📦 Workspace：基于 proot 的 Linux Agent 运行环境
- 🖥️ 终端多 Tab（会话管理 + PTY 动态标题）
- 🔄 多 AI 提供商：自定义 API / URL / 模型（OpenAI、Google、Anthropic 兼容接口）
- 🖼️ 多模态输入（图片、文本、PDF、Docx）
- 🖼️ 输入区图片预览：输入框里的图片点开即可全屏查看，多图左右滑动切换，预览内可进画板在当前图上绘制（2026-10-20 吸收上游 `bc4a6f47e`）
- 🎨 图像生成（Imggen）
- 🎙️ 语音（TTS / ASR）
- ⏯️ 消息队列（生成中连发自动入队）
- 🖥️ Web 访问，多平台使用
- 🛠️ MCP 支持（含 OAuth 授权、工具 schema `$defs` 内联展开）
- 📝 Markdown 渲染（代码高亮、LaTeX 公式、表格、Mermaid）
- 📊 图表工具（`chart_display`：折线 / 柱状 / 散点；本仓已扩展可选离线 Web 图表与原生故障回退，见[本项目定制功能](customizations.md)）
- ✨ ExpressivePopup（Material Expressive 动效弹层）
- 🗂️ 模型列表折叠（按供应商分组）
- 🧭 模型元数据自动补全
- 🪾 消息分支 / 🔍 搜索能力（Exa、Tavily、智谱、豆包、LinkUp、Brave、Perplexity 等）
- 🧩 提示词变量 / 🤖 Agent 自定义
- 🧠 类 ChatGPT 记忆功能 / 📝 AI 翻译 / 🌐 自定义 HTTP 请求头与请求体
- 🔌 强制 HTTP/1.1 开关（2026-12 吸收上游 `a257c2561e`）
- 🪟 悬浮窗层（`:ui` 模块 `OverlayWindow` / `DraggableOverlay`，2026-12 借鉴上游实现）
- 📦 内置技能（skill-creator 等随包内置）
- ☁️ 备份与恢复（S3 / WebDAV / 本地）/ ⭐ 消息收藏 / 📤 分享 / 📊 统计
- 💌 SillyTavern 角色卡导入
