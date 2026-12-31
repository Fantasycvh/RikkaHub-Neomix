# Neomix Web UI（`web-ui/`）

Neomix 内嵌 Web 访问界面的前端工程，基于 React Router 7（**SPA 模式，`ssr: false`**）与 Vite 构建，使用 **pnpm** 管理依赖。

构建产物通过 `pnpm run build` 末尾的 `tsx copy.ts` 复制到 `../web/src/main/resources/static/`，打包进 Android APK，由 App 内置的 Ktor 服务提供访问。

## 环境要求

- Node.js 22（与仓库 CI 对齐）
- pnpm 11（仓库含 `pnpm-lock.yaml`）

## 快速开始

```bash
pnpm install --frozen-lockfile
pnpm run dev        # 开发服务器，/api 代理到 http://localhost:8080
pnpm run typecheck  # 类型生成 + TypeScript 检查
pnpm run build      # 生产构建并复制静态资源到 :web 模块
```

本地开发联调前，请先在 Android 设备/模拟器中启动 Neomix 的 Web 服务（默认端口 `8080`），必要时执行 `adb forward tcp:8080 tcp:8080`。本工程没有独立的 Gradle 后端启动命令。

## 常用脚本

| 命令 | 作用 |
| --- | --- |
| `pnpm run build` | 构建并复制静态资源到 `../web/src/main/resources/static/` |
| `pnpm run typecheck` | `react-router typegen` + `tsc` |
| `pnpm run lint` | `oxlint app --fix` |
| `pnpm run fmt` / `fmt:check` | `oxfmt` 格式化 / 检查 |
| `pnpm run test:latex` / `test:markdown` / `test:i18n` | 公式、Markdown 清理、国际化测试 |
| `pnpm run test:web-auth` / `test:web-files` / `test:web-export` | 鉴权、文件 URL、导出逻辑测试 |

## 更多说明

- 面向 AI 代理与贡献者的架构、路径映射与开发约定：[`AGENTS.md`](AGENTS.md)
- Android 整体构建与 Web 打包流程：[`docs/guides/build.md`](../docs/guides/build.md)
