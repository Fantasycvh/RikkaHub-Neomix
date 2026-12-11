# 媒体生成提供商扩展：盘点与实施计划

> 状态：**阶段 0–3a/3b 已落地，3c 暂缓**。阶段 0/1 收敛接线判据并开放 Google / OpenRouter；
> 阶段 2 补齐 Aliyun / Volcengine / MiniMax 适配器；阶段 3a 新增 ApiMart，阶段 3b 补齐 OpenRouter 视频。
> 阶段 3c（厂商直连）按用户决定暂缓。
> 盘点时间：2026-12-11。上游参照：`upstream/master`（`619fe7c753`，2026-12-08）。

## 1. 结论摘要

- 本仓库的媒体生成链路（mediagen）已经接入 **OpenAI / Google / OpenRouter（图片 + 视频）/ SiliconFlow / Aliyun / Volcengine / MiniMax / APIMart** 八类配置。
- Aliyun / Volcengine / MiniMax 三类在阶段 2 补上了适配器（图像同步 + 视频异步 / 仅视频），此前只有设置类、能力常量与默认模型；OpenRouter 视频在阶段 3b 接入，APIMart（图片 + 视频统一异步）在阶段 3a 新增。
- Google / OpenRouter 阶段 1 起进入新建菜单；Google 的 Vertex 仍需从聊天供应商导入。

- 上游同模块已有 Aliyun / Volcengine / MiniMax / OpenRouter（图片+视频）/ ApiMart 的完整适配器与测试，可直接作为移植蓝本；差异集中在包名、代理/多 key、模型级 customHeaders/customBodies、以及本仓库多出的查询/对账接口。

因此，扩展工作 = **把「已声明未接线」的厂商接通 + 开放「已移植未上架」的类型 + 按需新增第三方**，不需要重新设计能力模型。

## 2. 现状盘点

| 类型 | 图片 | 视频 | Manager 路由 | 新建菜单 | 目录收录 | 备注 |
| --- | --- | --- | --- | --- | --- | --- |
| OpenAI | 已接 | — | 是 | 是 | 是 | 基准实现 |
| SiliconFlow | — | 已接 | 是 | 是 | 是 | 含按请求 ID 对账 |
| Google | 已接 | — | 是 | **否** | 是 | 媒体表单无 Vertex 字段，Vertex 目前只能从聊天供应商导入 |
| OpenRouter | 已接 | 已接 | 是 | 是 | 是 | 图片走 `/images/generations`（OpenAI 同形），视频走 `/videos` + `/videos/{id}`，同源下载带 bearer |
| Aliyun 百炼 | 已接 | 已接 | 是 | 是 | 是 | 图像同步、视频异步按 task_id 续查 |
| Volcengine 火山 | 已接 | 已接 | 是 | 是 | 是 | 图像同步、视频异步按任务 ID 续查 |
| MiniMax | — | 已接 | 是 | 是 | 是 | 同源下载带 bearer（#2177） |
| APIMart | 已接 | 已接 | 是 | 是 | 是 | 图片/视频统一异步，按 `/tasks/{id}` 轮询；结果 CDN 直链 |

接线判据（阶段 0 起）：

1. `MediaGenerationManager.supportsProvider(setting)` 是唯一判据：`provider()`、`Settings.mediaModelCatalog()`、设置页新建菜单共用它。
2. 新增适配器时把对应类型加入该判据与 `provider()` 的 `when`；未接入的类型只保留设置类用于反序列化旧配置。
3. 单测 `supportsProviderMatchesRegisteredAdapter` 防止 guard 与路由漂移。

新增任何厂商都必须同时改这两处，否则会出现「能反序列化但选不到」或「选得到但运行时报 Provider not ported yet」的半接线状态。

## 3. 上游可复用资产

上游包名为 `me.rerere.mediagen`，本仓库为 `app.androidrik.mediagen`；适配器按「Provider 门面 + Image/Video 分文件」组织。

| 厂商 | 上游文件 | 协议要点 | 下载鉴权 | 上游测试 |
| --- | --- | --- | --- | --- |
| Aliyun | `aliyun/AliyunMediaGenerationProvider.kt`、`AliyunImageGeneration.kt`、`AliyunVideoGeneration.kt` | 图片同步 `multimodal-generation/generation`；视频异步 `video-synthesis` + `X-DashScope-Async`，GET `/tasks/{id}`，结果 `output.video_url` | 无（CDN 直链） | 9 例 |
| Volcengine | `volcengine/VolcengineMediaGenerationProvider.kt`、`VolcengineImageGeneration.kt`、`VolcengineVideoGeneration.kt` | 图片同步 `/images/generations`；视频异步 `/contents/generations/tasks`，结果 `content.video_url`（含尾帧） | 无 | 6 例 |
| MiniMax | `minimax/MiniMaxMediaGenerationProvider.kt`（单文件） | `/video_generation` 提交，`/query/video_generation/{id}` 轮询，结果 `task.content.url` | 同源 bearer | 3 例 |
| OpenRouter | `openrouter/OpenRouterMediaGenerationProvider.kt`、`OpenRouterImageGeneration.kt`、`OpenRouterVideoGeneration.kt` | 图片 `/images`（`input_references` + `b64_json`）；视频 `/videos` 异步 + `/videos/{id}`，结果 `unsigned_urls[]` | 同源 bearer | 10 例 |
| ApiMart | `apimart/ApiMartMediaGenerationProvider.kt`、`ApiMartImageGeneration.kt`、`ApiMartVideoGeneration.kt` | 图片 `/images/generations`、视频 `/videos/generations`，统一异步轮询 `/tasks/{id}` | 无 | 7 例 |

上游 `MediaGenerationCapabilities.kt` 与 `MediaGenerationProviderSetting.kt` 中的能力常量与默认模型，本仓库已同步到 Aliyun / Volcengine / MiniMax（含 `ALIYUN_*`、`VOLCENGINE_*`、`MINIMAX_VIDEO`）与 ApiMart（阶段 3a 新增 `APIMART_IMAGE` / `APIMART_VIDEO` 与设置类型）；OpenRouter 的 `OPENROUTER_VIDEO` 能力常量此前已声明，阶段 3b 才接上适配器。

移植时不可直接复制的差异：

- 包名与 `me.rerere.common.http.await` → `app.androidrik.common.http.await`。
- 本仓库 `executeJson(request, provider)` 只有两参，没有上游的 `setting.customHeaders` 注入；自定义头按本仓库既有口径走**模型级** `model.customHeaders`。
- 本仓库适配器统一使用 `KeyRoulette` + `effectiveMediaApiKeys` + `configureClientWithProxy(setting.proxy)`；上游直接读 `setting.apiKey`。
- 每个请求体末尾需要 `.mergeCustomBody(model.customBodies)`；对账键 `requestId` 只在支持对账的适配器上追加。
- 本仓库 `MediaGenerationProvider` 多出 `supportsQuery` / `supportsReconciliation` / `queryByRequestId` / `MediaModelLister`；异步视频必须显式声明可查询，否则上层会按同步结果处理。
- 设置类在本仓库多 `proxy`、`apiKeys`、`credentialRef`、`copyProvider(proxy, apiKeys)`；新增类型必须补齐，否则代理/多 key 在 UI 上不可用。

## 4. 实施顺序

按「先消除接线漂移，再开放低风险项，最后补适配器与新增厂商」推进；每个阶段独立可验收、可回滚。

### 阶段 0：接线判据收敛（S）

- 把「哪些类型已接入适配器」收敛为单一判据，供 Manager、目录、设置页三处共用，消除 `when` 与白名单漂移。
- 明确异步契约：`supportedKinds` 必须与适配器真实能力一致；异步视频覆写 `supportsQuery(kind = VIDEO) = true`；没有请求 ID 语义的厂商不声明 `supportsReconciliation`。
- 统一新适配器的接入点：`KeyRoulette` + `withProxy` + 模型级 `customHeaders` / `customBodies`。
- 不改任何现有 OpenAI / SiliconFlow 的请求体、能力声明与授权指纹。

验收：新增一个「未接适配器」的类型时，`supportsProvider`、`provider()` 与菜单/目录同时显示不可用；现有目录顺序与指纹不变。

### 阶段 1：开放已移植未上架类型（S）

- 设置页新建菜单加入 **Google** 与 **OpenRouter**。
- Google：AI Studio key 可直接新建；Vertex 的 project/location/服务账号字段不在媒体表单内，文案明确「Vertex 请从聊天供应商导入」。
- OpenRouter：先只开放现有**图片**适配器；视频留到阶段 3 单独接入，避免改动现有 `/images/generations` 请求路径。
- 目录收录随阶段 0 的判据自动生效；补充设置页新建、目录收录、执行路由的回归用例。

验收：不导入聊天供应商也能新建 Google / OpenRouter 媒体配置；各自生成一张图片并落盘成功；SiliconFlow 与 OpenAI 回归不回归。

### 阶段 2：补全已有配置类型（M）

顺序：**Aliyun → Volcengine → MiniMax**。理由：Aliyun/Volcengine 的图片是同步接口，先把同步链路打通；再接各自的视频异步；MiniMax 只有单文件视频，最后做。

每个厂商的固定动作：

1. 按上游文件移植适配器到 `providers/<vendor>/`，完成包名、代理、多 key、模型级定制的改造。
2. 在 `MediaGenerationManager` 注册；在设置页新建菜单开放；目录收录随阶段 0 判据生效。
3. 视频覆写 `supportsQuery = true`；不声明对账（除厂商真的接受请求 ID）。
4. 补齐 `downloadHeaders`：MiniMax 同源 bearer（#2177），Aliyun/Volcengine 为空。
5. 移植上游测试（9 / 6 / 3 例），并补本仓库的代理、多 key、customBody 用例。

验收：三类厂商各跑一轮文生图（Aliyun/Volcengine）与文生视频；轮询、取消、重启续查、结果下载均可用；设置页无「Provider not ported yet」。

### 阶段 3：新增第三方（M/L）

**3a. ApiMart（已落地，S/M）**

- 新增设置类型、能力常量、默认模型（图片两款 + `MiniMax-H3` 视频）、Manager/菜单/目录/预设接入。
- 异步任务统一走 `/tasks/{id}`；图片与视频共用轮询；移植 7 例测试。
- 价值：一个适配器即可覆盖多模型（图片 + MiniMax-H3 视频），适合作为「新增第三方」的第一站。

**3b. OpenRouter 视频（已落地，S）**

- 移植上游 `/videos` + `/videos/{id}` 适配器，`supportedKinds` 扩为 IMAGE+VIDEO；与现有图片适配器共存。
- 已有同源 bearer 下载逻辑，复用即可。

**3c. 厂商直连（需产品决策，L，暂缓）**

候选：Kling 可灵、Vidu、Runway、Luma、Google Veo（走现有 Google 类型补视频）、OpenAI Sora。每个都需要新设置类型 + 提交/轮询协议 + 下载鉴权 + UI + 测试。建议在 ApiMart 落地、确认真实需求后再选 1–2 家，避免并行铺开。

## 5. 契约红线

- **既有适配器零行为变更**：OpenAI / SiliconFlow 的请求体、模型能力、授权指纹逐字节不变；阶段 1 不切换 OpenRouter 现有图片协议。
- **目录顺序**：媒体供应商按已存顺序、模型按配置顺序输出；新增厂商只追加，不重排既有条目。
- **能力单一入口**：模型级差异继续只经 `modelCapabilities(model)`；不在适配器、目录、UI 各自做模型 ID 字符串判断。
- **异步语义**：`supportedKinds` 与真实能力一致；异步视频必须 `supportsQuery = true`；未声明对账的厂商不得写 `requestId`。
- **下载鉴权**：只有 MiniMax / OpenRouter 的同源地址带 bearer；CDN 直链不得带密钥。
- **失败语义**：未接入的厂商/类型继续返回显式 `UnsupportedOperationException`，不静默降级。
- **无 DB 迁移**：新增设置类型只影响设置 JSON；默认模型只对新建配置生效，不迁移存量。
- **文案**：新增厂商展示名与表单文案若进入 UI，同步 en / zh / zh-rTW 三份资源。

## 6. 验收标准

- 单元测试：每个移植厂商的请求体/状态映射/结果解析用例；`MediaGenerationCapabilitiesTest`、`MediaGenerationManagerTest`、模型目录与设置页新建的回归用例。
- 构建：`:app:compileDebugKotlin`、`:mediagen:testDebugUnitTest`、媒体创作与定时任务相关测试通过。
- 真机：新建每个厂商配置 → 填写 key →（有列表接口的）拉取模型 → 生成一张图/一段视频 → 结果落盘、画廊/历史可见；视频中断重启可续查。
- 回归：OpenAI / SiliconFlow 既有用例与真机路径不变。

## 7. 待确认决策

| # | 决策 | 结论 |
| --- | --- | --- |
| 1 | 阶段 1 是否立即向用户开放 Google / OpenRouter 新建入口 | 已开放；Vertex 用导入路径兜底 |
| 2 | OpenRouter 图片是否切换为上游 `/images` 协议 | 否；保留现有 `/images/generations`，只增视频（阶段 3b 已落地） |
| 3 | 新厂商是否需要「供应商级」自定义请求头 | 先只做模型级，复用现有 UI 与序列化 |
| 4 | 3c 直连厂商先选哪家 | 先 ApiMart + OpenRouter 视频（均已落地）；直连等真实需求，暂缓 |

## 8. 落地记录

### 2026-12-11：阶段 0 + 阶段 1

- `MediaGenerationManager.supportsProvider(setting)` 成为「是否已接入适配器」的唯一判据；`provider()`、`Settings.mediaModelCatalog()`、设置页新建菜单全部改用它。新增 `supportsProviderMatchesRegisteredAdapter` 单测，防止 guard 与路由漂移。
- 新建菜单开放 **Google / OpenRouter**。该阶段 OpenRouter 仍只提供图片（`supportedKinds` 保持 IMAGE，`google/veo-3.1` 模型保留在配置里但不进目录）；阶段 3b 已扩为 IMAGE+VIDEO。
- Google 新建配置走 AI Studio API Key；配置面板新增说明：Vertex AI（服务账号）请从聊天供应商导入（en / zh / zh-rTW）。
- 验证：`python scripts/audit_docs_status.py`（L/P/N = 0）、`:mediagen:testDebugUnitTest`、`:app:testDebugUnitTest --tests "app.androidrik.rikkahub.data.media.*"`、`:app:compileDebugKotlin` 均通过。
- 阶段 2（Aliyun / Volcengine / MiniMax 适配器）与阶段 3 尚未开始。

### 2026-12-11：阶段 2（Aliyun / Volcengine / MiniMax）

- 按上游 `provider/providers/<vendor>/` 结构移植三个适配器，完成本仓库口径改造：包名 `app.androidrik.mediagen`、`KeyRoulette` + `effectiveMediaApiKeys` 多 key（列表顺序即优先级）、`configureClientWithProxy(setting.proxy)`、模型级 `customHeaders` / `customBodies`（custom 覆盖公共字段）、`executeJson(request, provider)` 两参签名。
- Aliyun：图片同步 `multimodal-generation/generation`，视频异步 `video-synthesis` + `X-DashScope-Async` 并按 `GET /tasks/{id}` 续查；`UNKNOWN` 任务状态映射为 `EXPIRED`；`{WorkspaceId}` 占位符由 `workspaceId` 解析，缺失时本地报错不发请求。
- Volcengine：图片同步 `/images/generations`，视频异步 `/contents/generations/tasks` 并按任务 ID 续查；支持尾帧地址 `last_frame_url`。
- MiniMax：`/video_generation` 提交、`/query/video_generation/{id}` 轮询；`MediaGenerationProviderSetting.MiniMax` 新增 `downloadHeaders`，仅对与 `baseUrl` 同源的地址带 bearer（官方 CDN 直链不带密钥）。
- 三个视频适配器都覆写 `supportsQuery(VIDEO) = true`；均不声明 `supportsReconciliation`（接口没有请求 ID 语义，`queryByRequestId` 显式失败）。
- 接线：`MediaGenerationManager` 注册三类适配器并更新 `supportsProvider`；设置页新建菜单开放 **Aliyun / Volcengine / MiniMax**；目录收录随 `supportsProvider` 自动生效，无需改 `MediaModelCatalog`。
- 测试：移植上游 9 / 6 / 3 例，并补本仓库的多 key、模型级请求头、`customBody` 用例；Manager 测试改为「全部现有类型已接入」并断言无对账能力的厂商按请求 ID 查询显式失败。
- 验证：`:mediagen:testDebugUnitTest`（96 例）、`:app:compileDebugKotlin`、`:app:testDebugUnitTest --tests "app.androidrik.rikkahub.data.media.*"` 均通过。
- 阶段 3（ApiMart / OpenRouter 视频 / 直连厂商）尚未开始；直连按用户决定暂缓。

### 2026-12-11：阶段 3a（APIMart）+ 阶段 3b（OpenRouter 视频）

- APIMart：新增 `MediaGenerationProviderSetting.ApiMart`（`proxy` / `apiKeys` / 默认图片两款 + `MiniMax-H3` 视频），移植 `apimart/` 三个适配器。图片 `POST /images/generations`、视频 `POST /videos/generations`，统一按 `GET /tasks/{id}` 轮询；结果从 `result.images[].url[]` / `result.videos[].url` 解析，CDN 直链下载不带密钥。图像与视频都声明 `supportsQuery = true`，不声明对账（接口没有请求 ID 语义）。
- 接线：`MediaGenerationManager` 注册 `ApiMartMediaGenerationProvider` 并加入 `supportsProvider` / `provider()`；设置页新建菜单开放 **APIMart**；`providerTypeDisplayName` 与配置面板类型名补 `APIMart`；`MediaCreationCommon.presets()` 补图片（1K/2K/4K + 比例 + 数量）与视频快捷值。默认 `MiniMax-H3` 的分辨率使用 `768P / 2K`，其它视频模型保留通用快捷值。
- OpenRouter 视频：新增 `OpenRouterVideoGeneration`（`POST /videos` 提交、`GET /videos/{id}` 轮询，`unsigned_urls[]` 按 `baseUrl` 解析成绝对地址，同源下载沿用 `downloadHeaders` 的 bearer）。`OpenRouterMediaGenerationProvider` 按 kind 路由图像/视频，视频覆写 `supportsQuery = true`；`supportedKinds` 扩为 IMAGE+VIDEO。图片仍走现有 `/images/generations`，请求体与行为不变（红线 2）。
- 口径：两个适配器都走 `KeyRoulette` + `effectiveMediaApiKeys`、`configureClientWithProxy(setting.proxy)`、模型级 `customHeaders` / `customBodies`（custom 覆盖公共字段）、`executeJson(request, provider)` 两参签名。
- 测试：移植上游 ApiMart 7 例 + OpenRouter 视频用例，并补本仓库多 key、模型级请求头、`customBody` 用例；Manager 测试补 APIMart 的 `supportsQuery`（图像/视频）与无对账声明断言。
- 验证：`:mediagen:testDebugUnitTest`（107 例）、`:app:compileDebugKotlin`、`:app:testDebugUnitTest --tests "app.androidrik.rikkahub.data.media.*"` 均通过。
- 审查修复：Aliyun / APIMart / OpenRouter 的轮询请求补齐模型级自定义请求头；APIMart 默认 H3 不再使用不受支持的分辨率预设。回归测试先复现 4 项失败，修复后 mediagen 107 项和 app 媒体相关 7 项全部通过；未执行真实付费请求或真机验收。
- 阶段 3c（厂商直连）按用户决定暂缓。
