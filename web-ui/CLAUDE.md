# web-ui 开发指南

本文件是 `web-ui/` 子项目的开发说明与 AI 代理指南；仓库中的 `web-ui/AGENTS.md` 是指向本文件的符号链接，二者内容始终一致，修改时只需维护本文件。

## 项目概览与职责边界

`web-ui/` 是 Neomix 内嵌 Web 前端的 React 单页应用，**使用 SPA 模式（`ssr: false`，见 `react-router.config.ts`）**。构建产物经 `copy.ts` 复制到 `../web/src/main/resources/static/`，由 Android `:web` 模块打包，并由 App 内的 Ktor 服务提供静态文件。

- `web/`（Gradle `:web`）是 Android library 模块，只负责构建/打包静态资源并包含 `Entry.kt` 等少量类，**不存在可独立启动服务器的 `:web:run` Gradle 任务**。
- Web 服务端实现（路由、鉴权、SSE、静态资源服务）位于主应用 `:app` 的 `app/src/main/java/app/androidrik/rikkahub/web/`（如 `WebServerManager.kt`、`WebApiModule.kt`、`routes/*Routes.kt`）。本地联调需让 App 内的 Web 服务在设备/模拟器上运行（默认端口 `8080`），必要时用 `adb forward tcp:8080 tcp:8080` 映射到开发机。

## 技术栈与命令

- React Router 7（SPA 模式）+ Vite、React 19、TypeScript、Tailwind CSS v4、Radix UI、Zustand、ky、i18next。
- Markdown 渲染基于 **Streamdown**（`app/components/markdown/markdown.tsx`，配合 `@streamdown/cjk`、KaTeX 等插件），不要沿用旧文档里裸 `react-markdown` 的假设。
- 包管理器为 **pnpm**（CI 用 Node 22 + pnpm 11，锁文件为 `pnpm-lock.yaml`）。

在 `web-ui/` 目录执行（脚本以 `package.json` 的 `scripts` 为准）：

```bash
pnpm install --frozen-lockfile   # 安装依赖（Gradle 任务不会自动执行 install）
pnpm run dev                     # 本地开发服务器（/api 代理到 http://localhost:8080）
pnpm run build                   # react-router build && tsx copy.ts
pnpm run typecheck               # react-router typegen && tsc

pnpm run lint                    # oxlint app --fix
pnpm run fmt                     # oxfmt app
pnpm run fmt:check

# 针对特定模块的 Node 测试
pnpm run test:latex
pnpm run test:markdown
pnpm run test:web-auth
pnpm run test:web-files
pnpm run test:web-export
pnpm run test:i18n
```

`pnpm run start` 只是本地预览 `build/server/index.js`，不是正式移动端运行方式。

### 与 Gradle / Android 构建的关系

- `web/build.gradle.kts` 定义 `:web:buildWebUi` 并挂到 `preBuild`，执行 `pnpm run build` 把 `build/client` 复制到 `web/src/main/resources/static/`（该目录不入 Git）。
- 只想快速验证 Kotlin 编译、不重建前端时可加 `-x :web:buildWebUi`；若本地从未构建过 `web-ui`，跳过该任务打出的 APK 将缺少 Web 静态资源。

## 目录结构要点

按职责定位文件，不在本文档维护易过期的行数/组件计数：

- `app/routes.ts`：声明 `/`（`routes/home.tsx`）与 `/c/:id`（`routes/c.$id.tsx`），两个页面模块都复用 `routes/conversations.tsx`。
- `app/components/`：`ui/`（基础组件）、`message/`、`markdown/`、`input/`、`workbench/`、`extended/`。
- `app/stores/`：Zustand 状态管理，`slices/` 下含 `settings-slice.ts`、`chat-input-slice.ts`、`clock-slice.ts` 等。
- `app/hooks/`：会话列表、当前助手/模型、设置订阅等 hooks。
- `app/services/`：`api.ts`（REST/SSE）、`events.ts`、`web-auth.ts`（Web 鉴权）。
- `app/types/`：TS 类型与类型守卫（`parts.ts`、`message.ts`、`conversation.ts`、`dto.ts`、`settings.ts` 等），应与后端 DTO 对齐。
- `app/i18n.ts` 与 `app/locales/`：国际化配置与词条文件。

## 国际化

以 `app/i18n.ts` 与 `app/locales/` 为准：

- 内置语言 **3 种**：`zh-CN`（默认）、`zh-TW`、`en-US`。
- 内置命名空间 **5 个**：`common`、`input`、`markdown`、`message`、`page`（见 `KNOWN_NAMESPACES`）。
- 支持外置社区语言包（语言 key 为 `pack:<id>`），语言包目录结构与打包规则见 [`docs/samples/language-packs/README.md`](../docs/samples/language-packs/README.md)。
- 新增内置文案时同步补齐 `zh-CN`、`zh-TW`、`en-US` 三套 JSON；新增 namespace 需同步修改 `app/i18n.ts`。

## 前后端类型映射参考

修改共享消息/会话/设置结构或 SSE 事件契约时，同步检查以下文件并运行 `pnpm run typecheck`：

| TypeScript 类型 | Kotlin 类型 | 仓库路径 |
| --- | --- | --- |
| `MessageRole` | `MessageRole` | `ai/src/main/java/app/androidrik/ai/core/MessageRole.kt` |
| `TokenUsage` | `Usage` | `ai/src/main/java/app/androidrik/ai/core/Usage.kt` |
| `UIMessage` / `UIMessagePart` | `UIMessage` / `UIMessagePart` | `ai/src/main/java/app/androidrik/ai/ui/Message.kt` |
| `MessageNode` / `Conversation` | 同名模型 | `app/src/main/java/app/androidrik/rikkahub/data/model/Conversation.kt` |
| `ConversationDto` 等 DTO | 同名 DTO | `app/src/main/java/app/androidrik/rikkahub/web/dto/WebDto.kt`、`WebSettingsDto.kt` |
| `Settings` 持久化字段 | `Settings` | `app/src/main/java/app/androidrik/rikkahub/data/datastore/Settings.kt`（存储 key 与读写逻辑在 `PreferencesStore.kt`） |

Ktor 后端路由与鉴权修改位置：

- 路由：`app/src/main/java/app/androidrik/rikkahub/web/routes/`（`ConversationRoutes.kt`、`SettingsRoutes.kt`、`FilesRoutes.kt`、`LocaleRoutes.kt` 等）
- 服务装配与安全：`app/src/main/java/app/androidrik/rikkahub/web/WebServerManager.kt`、`WebApiModule.kt`、`WebAuthentication.kt`，以及 `web/src/main/java/app/androidrik/rikkahub/web/WebRequestSecurity.kt`

## 开发约定

1. 优先复用 `app/components/ui/` 与现有 Zustand slice；不要为单一页面复制一套全局状态。
2. 修改消息 Part 类型时，同时检查 `app/types/parts.ts`、对应渲染组件、`ai/src/main/java/app/androidrik/ai/ui/Message.kt` 与消息分发 UI。
3. 用户可见文案走 i18next key，不要硬编码单语言字符串；涉及中文语境换行/LaTeX 时跑对应 `test:*` 脚本。
4. 不在文档中写入机器本地绝对路径或未经验证的 Gradle 任务。
