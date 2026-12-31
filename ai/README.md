# ai — 模型接入与协议抽象层

提供各 AI 供应商（OpenAI 兼容、Google/Gemini、Anthropic/Claude，以及 ChatGPT、Grok 等账号类订阅 provider）的请求构建、流式/非流式解码、工具定义与消息抽象。纯 Kotlin/JVM 库模块，不包含原生 CMake/MNN 构建（旧 `src/main/cpp` MNN 链已于上游提交 `e6d52ede90` 移除）。

## 目录结构

源码根包为 `app.androidrik.ai`，对应目录 `ai/src/main/java/app/androidrik/ai/`：

| 目录 | 职责 |
| --- | --- |
| `core/` | 基础类型与常量（如 `MessageRole`、`Usage`、`InputSchema`） |
| `ui/` | 平台无关消息模型 `UIMessage` / `UIMessagePart`（`Message.kt`）与流式分块接口 `StreamChunk.kt` |
| `provider/` | Provider 接口、配置与实现；供应商代码位于 `provider/providers/`（`openai/`、`google/`、`claude/`、`chatgpt/`、`grok/`、`vertex` 目录、`AccountAuth.kt` 等） |

## 移植说明（fork 与上游的关系）

本模块的 provider / 流式层最初移植自上游 RikkaHub 并长期分叉维护，同时按需吸收上游改动。主要参考节点：

| 上游 | 内容 | 本仓落点（相对 `ai/src/main/java/app/androidrik/ai/`） |
| --- | --- | --- |
| `#1648`（`4b9ff1a99`） | `StreamChunk` 接口 + 流式解码器重构 | `ui/StreamChunk.kt`、各 provider 的流式解析实现 |
| `#1648` 后续 | `ResponsesEndpoint` / Responses API 抽象 | `provider/providers/openai/ResponseAPI.kt`（ChatGPT、Grok 账号 provider 复用） |
| `#2186`（`318cffef6`） | ChatGPT 账号类 provider、Codex 后端能力集、账号鉴权 | `provider/providers/chatgpt/`、`provider/providers/grok/`、`provider/providers/AccountAuth.kt` |

**刻意偏离上游**（完整设计决策见已归档的 OAuth 移植设计稿）：

- OAuth 凭据由 app 层加密落盘（带 `v1:` 前缀的密文格式），ai 层只接收明文令牌；
- 会话级参数（如 `TextGenerationParams.sessionId`）由 app 层显式传入对话 id，不沿用上游默认随机值；
- Codex SSE 宽容解码只作用于 Codex 端点，不扩大到全局 SSE 解析；
- 账号类 provider（ChatGPT / Grok）使用各自固定端点，不接收用户自定义的 `baseUrl` / `apiKey`。

**历史形态**：早期曾采用「OpenAI 设备码登录 + `codexAccount`」方案，该链路已在后续迁移中删除，旧数据由数据库迁移一次性转成账号类 provider。现行方案见 [上游 OAuth 订阅登录移植设计](../docs/design/completed/design-upstream-oauth-port.md)；旧方案存档见 [Codex 订阅登录设计](../docs/design/completed/design-codex-subscription-login.md)（已标注为被取代的历史存档）。
