# DeepSeek Search API 图片搜索完整适配设计

2026-12-26 · **已实施**（提交 `c7bbbd7661`，含 JVM 单测与 `DeepSeekImageSearchDeviceAcceptanceTest` 仪器测试）· 原设计基线 `be1e45e651`

## 1. 背景与目标

DeepSeek Search API（`POST https://api.deepseek.com/v1/tools/search`）新增图片搜索能力，支持**以文搜图**（`text_to_image`）与**以图搜图**（`image_to_image`，支持附带辅助描述词 `query` 与归一化裁剪区域 `region`）。本仓现有的 [DeepSeekSearchService](../../../search/src/main/java/app/androidrik/search/DeepSeekSearchService.kt) 仅覆盖默认文本搜索（`type = "text"`）且 `DeepSeekSearchResultDto.content` 按 `String` 反序列化，无法处理图片搜索返回的数组型 `content` 与 `image` 对象。

本设计的目标是完成端到端适配，覆盖四条链路：

1. **`:search` 协议层**：扩展 [SearchService](../../../search/src/main/java/app/androidrik/search/SearchService.kt) 可选搜图能力，并在 [DeepSeekSearchService](../../../search/src/main/java/app/androidrik/search/DeepSeekSearchService.kt) 实现 `text_to_image` / `image_to_image` 校验、重试与响应映射。
2. **AI 工具调用**：仅在当前选中搜索服务支持搜图时注册独立 `search_image` 工具，支持以文搜图与以图搜图（通过会话分支不透明 `image_id` 或公网 `image_url`，附带可选 `region`）；模型侧仅接收结构化图文 JSON。
3. **工具与设置页展示**：新增 `search_image` 专用卡片与图文详情预览；在搜索设置页展示「图片搜索」能力标签、DeepSeek 本地图片缓存开关及搜图测试能力。
4. **聊天区手动以图搜图与区域框选**：只要配置列表存在已启用且配了有效 Key 的 DeepSeek 搜索服务，即可在全屏看图器（覆盖消息图、Markdown 内嵌图、输入区附件图）唤起「以图搜图」弹层，支持交互式框选 `region`、补充描述词、实时看图/保存/跳源站，以及一键带入当前对话继续分析。

### 非目标（Non-goals）

- 不修改 DeepSeek 模型服务端内置联网工具（`BuiltInTools.DeepSeekWebSearch`，继续与客户端外挂搜索互斥）。
- 不为其他 19 个搜索服务强行扩展搜图实现。
- 不将 `need_content = true` 的整页正文塞入搜图结果（网页正文抓取仍由 `scrape_web` 承担）。
- 本次暂不为客户端 Search API 新增 `usage_record` 本地流水落账（与现有文本 Search / Fetch 保持一致，仅更新设置页价格与 100 QPS 说明；`usage_record` 仍统计服务端 `server_tool_use` 见 [DeepSeekToolPricing](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/DeepSeekToolPricing.kt)）。

---

## 2. 接口规范核对（DeepSeek Search API）

基于官方文档（[网页搜索指南](https://api-docs.deepseek.com/zh-cn/guides/search) 与 [Search API Reference](https://api-docs.deepseek.com/api/search/)）：

- **端点与鉴权**：`POST https://api.deepseek.com/v1/tools/search`，`Authorization: Bearer <DeepSeek API Key>`。
- **搜索类型（`type`）**：
  - `text_to_image`：`query` 必填（1–10000 Unicode 字符，不能全空白），**禁止传入 `image`**（传则 400）。
  - `image_to_image`：`image` 必填，`query` 可选辅助检索文本（提供时 1–10000 字符、不能全空白）。
- **查询图片（`image`）**：`url` 与 `base64` 必须且只能传一个。
  - `image.url`：http/https URL、含 host、无用户名密码、≤ 8192 字符。
  - `image.base64`：纯标准 Base64（禁止 `data:` 前缀），解码后 ≤ 32 MiB；支持 JPEG、PNG、GIF（首帧）、WebP，单边 10–8192 像素；请求体总大小 ≤ 48 MiB。
  - `image.region`：可选相对坐标 `{x_min, y_min, x_max, y_max}`，范围 `[0, 1]`，默认 `0, 0, 1, 1`，要求 `x_max > x_min` 且 `y_max > y_min`。
- **响应结构**：
  - `type` 回显搜索类型；`results[]` 含 `title`、`url`（来源网页）、`snippet`、`summary`、`date`（`+08:00` RFC 3339）、`site_name`、`site_icon`、`authority`、`rerank_score`、`content`（文本搜索为字符串，图片搜索为图文分段数组；`need_content = false` 时为 `[]`）以及 `image`（`originurl`、`image_alt`、7 天有效临时原图 `url`、7 天有效临时 `thumbnail_url`）。
- **限流、计费与错误**：
  - 文本与图片搜索共用账号级 **100 QPS**（超限 HTTP 429，换 Key 无效）；HTTP 200 且 `results` 非空按 ¥5 / 千次计费；
  - 新增 400 `Content Exists Risk`（内容审核拦截）与 503（图片预处理繁忙，按 `5xx` 退避重试）；402 余额不足绝不重试。

---

## 3. 备选方案与架构取舍

| 方案 | 说明 | 决策 |
|---|---|---|
| **方案一：可选能力扩展 + 独立 `search_image` 工具 + 复用裁剪/看图组件的弹层** | 在 `SearchService` 增加可选搜图能力；AI 侧注册独立 `search_image` 工具；手动入口通过 `LocalChatImageSearch` 挂载到 [ImagePreviewDialog](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ImagePreviewDialog.kt)，复用 [ImageCropState](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/crop/ImageCropState.kt) 做区域框选 | **采用**：对标现有 `scrapingParameters → scrape_web` 模式；避免参数互斥错传；对现有 19 个搜索服务与 `search_web` 零干扰 |
| **方案二：把 `type`/`image`/`region` 全合进单一 `search_web`** | 由 `DeepSeekSearchService.parameters()` 动态暴露多模式参数 | **放弃**：3 种模式的互斥参数混合在同一 Schema 易导致模型误传 `text_to_image + image` 报错，且增加纯文本检索 Schema 体积 |
| **方案三：独立全屏搜图页面与独立历史数据库表** | 新建导航路由、Room 实体表与页面 ViewModel | **放弃**：当前仅 DeepSeek 一家支持搜图，自建路由与历史表属于过度设计 |

### 模块边界

- **`:search` 模块**：保持纯 HTTP 协议与数据模型，不引入 `:app` 文件管理、裁剪 UI 或 Compose 弹层依赖。
- **`:app` 模块**：负责本地图片读取/EXIF 摆正合规编码、可选结果图缓存、共享搜图执行器、`search_image` 工具装配以及工具预览/聊天手动弹层/设置测试页 UI。

---

## 4. 详细设计

### 4.1 `:search` 协议与数据模型

1. **[SearchService.kt](../../../search/src/main/java/app/androidrik/search/SearchService.kt)**：
   - 新增 `ImageSearchType`（`TEXT_TO_IMAGE` / `IMAGE_TO_IMAGE`）、`ImageSearchRegion`、`ImageSearchInput`（`Url` / `Base64`）、`ImageSearchRequest`、`SearchResultImage`。
   - `SearchResult.SearchResultItem` 新增默认空字段 `val image: SearchResultImage? = null`，确保旧 JSON 反序列化零迁移；同步填充顶层 `SearchResult.images` 保持向后兼容。
   - `SearchService<T>` 新增带默认实现的 `supportsImageSearch(options: T): Boolean = false` 与 `searchImages(request, commonOptions, serviceOptions)`。
   - `SearchServiceOptions.DeepSeekOptions` 新增 `val cacheResultImages: Boolean = false`（默认关闭）。
   - 提供纯函数 `List<SearchServiceOptions>.findUsableDeepSeekImageSearch()`，用于判断手动搜图入口可见性（列表中存在已启用且有效 Key 非空的 DeepSeek 配置即可用，不受当前默认文本搜索切换影响）。
2. **[DeepSeekSearchService.kt](../../../search/src/main/java/app/androidrik/search/DeepSeekSearchService.kt)**：
   - `DeepSeekSearchResultDto.content` 改为 `JsonElement? = null`，兼容文本 `""` 与图片 `[]` 两种响应形态；补充 `DeepSeekSearchImageDto` 映射四字段。
   - 实现 `supportsImageSearch` 与 `searchImages`：发请求前严格校验参数互斥、query 长度、http/https URL、纯 Base64（无 `data:` 前缀、解码 ≤ 32 MiB）、region 区间与 `48 MiB` 请求体上限；失败前置拦截以节省 QPS 与费用。
   - 细分 400 `Content Exists Risk` 与 503 图片预处理提示，更新 100 QPS 注释与提示。

### 4.2 `:app` 图片编码、可选本地缓存与共享执行器

1. **合规编码（`ImageSearchEncoder`，`app/src/main/java/app/androidrik/rikkahub/data/search/ImageSearchEncoder.kt`）**：
   - 将本地 `file://` / `content://` 图片编码为纯标准 Base64（`Base64.NO_WRAP`，无 `data:` 前缀）。
   - **关键约束：EXIF 方向归一化**。若手机竖拍图在选区画布中按摆正视图框选 `region`，而请求上传了未旋转原字节，服务端裁剪框会与视觉区域错位。因此凡带 EXIF 旋转标记、非原生支持格式（如 HEIC/AVIF）、超长边（> 2048 px）或大体积（> 4 MiB）图片，一律经由摆正解码、缩放（保证单边 ≥ 10 px 且 ≤ 2048 px）并压成标准 JPEG 再编码；合规小图直接流式编码；单边 `< 10 px` 本地拒发。
2. **可选本地结果图缓存（`SearchImageCache`，`app/src/main/java/app/androidrik/rikkahub/data/search/SearchImageCache.kt`）**：
   - 仅当 `DeepSeekOptions.cacheResultImages == true` 时在后台并发（限流 4）缓存结果图到 `filesDir/search_image_cache/`，文件名由 `sha256(url)` 决定，优先下载 `image.url`、失败回退 `image.thumbnailUrl`，单张限制 12 MiB，LRU 上限 400 个文件 / 150 MiB（不进入聊天备份媒体目录）。
   - 进程内维护内存哈希索引；UI 渲染端（工具预览、手动搜图弹层、[ZoomableAsyncImage](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/ZoomableAsyncImage.kt)、[ImagePreviewDialog](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ImagePreviewDialog.kt)）通过 `resolveCachedSearchImage(context, url)` 透明命中本地文件——**不向模型 JSON 写入任何本地路径**，既保护隐私与 Token，又让 7 天外链过期后历史图片仍可读。
   - 另提供 `getOrDownloadTempFile(url)` 下载远端图片到临时缓存，供用户在聊天消息图上对公网图框选 `region`。
3. **共享执行器与 DI**：
   - `SearchImageExecutor`（`app/src/main/java/app/androidrik/rikkahub/data/search/SearchImageExecutor.kt`）统一封装本地图转码、搜索服务调用（DeepSeek 429 不切 Key）与条件缓存触发，供 AI 工具、手动弹层与设置测试页共用，并在 [AppModule](../../../app/src/main/java/app/androidrik/rikkahub/di/AppModule.kt) 注册注入。

### 4.3 AI 工具层接线

- **[SearchTools.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/SearchTools.kt)** & **[ChatToolFactory.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt)**：
  - 当选中服务 `supportsImageSearch(options) == true` 且允许使用外挂搜索（`shouldUseExternalWebSearch`）时，在 `ToolSource.Search` 段追加免审批、可并发的 `search_image` 工具。
  - 参数设计：`mode`（`text_to_image` / `image_to_image`）、`query`、`image_id`（仅允许来自 [ChatMediaGeneration](../../../app/src/main/java/app/androidrik/rikkahub/data/media/ChatMediaGeneration.kt) 解析出的当前分支 ID 或 `"latest"`，严禁直传路径）、`image_url`（与 `image_id` 互斥）、`region`（`x_min/y_min/x_max/y_max`）。
  - 输出：仅返回结构化图文 JSON 文本；同时将 `"search_image"` 加入 [ToolOutputCompressor](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/ToolOutputCompressor.kt) 的基础档豁免列表与 [ToolDisplayName](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/tools/ToolDisplayName.kt)。
  - 多 Key 故障转移：显式跳过 DeepSeek 账号级 429 QPS 限流，避免无效切 Key。

### 4.4 UI 交互与设置页适配

1. **工具渲染器**：新建 `SearchImageToolUI`（`app/src/main/java/app/androidrik/rikkahub/ui/components/message/tools/SearchImageToolUI.kt`）并注册到 [ToolUI](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/tools/ToolUI.kt)，折叠摘要显示命中条数与紧凑缩略图条，详情页按图文卡片流展示图片（点开走 `ImagePreviewDialog` 缩放/保存）与来源网页（点击跳转）。
2. **全屏看图器与区域框选器**：
   - 在 [ImagePreviewDialog](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ImagePreviewDialog.kt) 增加 `LocalChatImageSearch`；[ChatPage](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt) 检测到可用 DeepSeek 搜索配置时提供该回调，自动覆盖消息列表图、Markdown 内嵌图与输入区附件图。
   - 在 [ImageCropState](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/crop/ImageCropState.kt) 抽出纯函数 `computeNormalizedRegion(...)` 产出 `ImageSearchRegion`，并封装复用 `ImageCropper` 与 [ImageCropImage](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/crop/ImageCropImage.kt) 的 `ImageRegionPickerDialog`（禁用旋转，确保坐标严格对应原图方向）。
3. **手动搜图弹层（`ImageSearchSheet`，`app/src/main/java/app/androidrik/rikkahub/ui/components/search/ImageSearchSheet.kt`）**：
   - 使用 `ModalBottomSheet`（严格满足 `imePadding()` 位于滚动容器之前，不放多字段输入进 `LazyColumn`）。
   - 支持预览待搜图片、打开/重置框选区域、输入可选辅助描述词、发起搜图并展示图文结果卡片（支持大图预览与保存、跳转来源页），以及点击「带入对话」将结果追加至 [ChatInputState](../../../app/src/main/java/app/androidrik/rikkahub/ui/hooks/ChatInputState.kt)。
4. **设置页**：
   - [SettingSearchPage](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingSearchPage.kt)：能力标签栏追加「图片搜索」标签。
   - [SettingSearchDetailPage](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingSearchDetailPage.kt)：`DeepSeekOptions` 增加 `cacheResultImages` 开关、缓存状态展示/清理按钮及 100 QPS/价格提示；`SearchTestSection` 扩展模式切换（文本 / 以文搜图 / 以图搜图选图）与结果缩略图展示。

---

## 5. 风险控制与验证计划

- **风险**：EXIF 方向错位（以 `ImageSearchEncoder` 统一摆正 + 单测 `computeNormalizedRegion` 对冲）；IME 输入抖动/遮挡（保持 `ModalBottomSheet` 拓扑并用 `scripts/audit_ime_trap.py` 门禁检查）；7 天外链 HTTP 410（未缓存平滑占位、开启缓存本地透传命中）。
- **验证**：
  - `:search:testDebugUnitTest`（DeepSeek 图片搜索请求/响应/校验/错误码/配置等值全覆盖）；
  - `:app:testDebugUnitTest`（`search_image` 工具注册与 `image_id` 安全隔离、`SearchImageCache` 哈希与 LRU、`computeNormalizedRegion` 几何换算、`ToolDisplayName` / `ToolOutputCompressor`）；
  - `:app:compileDebugKotlin`、`python scripts/audit_ime_trap.py`、`python scripts/audit_docs_status.py`。

---

## 6. 决策日志（Decision Log）

| 决策项 | 决定 | 备选 | 理由 |
|---|---|---|---|
| 适配范围 | 完整端到端（服务 + 工具 + 预览/设置 + 聊天手动搜图/选区） | 仅 AI 工具；AI 工具 + 设置页 | 完整释放以图搜图与 `region` 选区价值并最大化复用既有组件 |
| 工具命名 | 独立 `search_image` 工具（按 `supportsImageSearch` 注册） | 复用 `search_web` 混入多模式参数 | 对标 `scrape_web`；消除参数互斥错传与纯文本 Schema 膨胀 |
| 手动搜图闭环 | 看图器入口 → 弹层即时出结果 + 一键带入对话 | 纯弹层不回填；发消息让 AI 调工具 | 兼顾即时查图和后续 AI 分析，且无需新建路由/数据库表 |
| 模型模态与外链 | 模型仅收 JSON；默认 7 天外链直显按需保存 + 可选本地缓存开关 | 回传缩略图字节给模型；全量强制落盘 | 零额外图片 Token、兼容三家 Provider，兼顾存储可控与长期保活 |
| 本地缓存寻址 | `SearchImageCache` URL 哈希查表，JSON 不暴露本地路径 | 把 `file://` 路径塞进工具结果 | 避免私有路径泄漏，同时透明保活工具卡片与 Markdown 历史图 |
| 手动入口可见性 | 列表中存在已启用且配了 Key 的 DeepSeek 配置即显示 | 仅全局选中 DeepSeek 时显示 | 默认文本搜索切到他家时仍可手动以图搜图 |
| 客户端计费统计 | 暂保持不写入 `usage_record`（同现有 `DeepSeekSearchService`） | 新增独立客户端 Search API 账本 | 避免与既有文本搜/抓割裂，后续统一评估本地统计口径 |
