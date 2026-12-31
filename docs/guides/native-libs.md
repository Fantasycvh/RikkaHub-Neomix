# 原生库说明

分两类：**Gradle 参与编译的**（`:workspace` 与 `:terminal` 模块，CMake + NDK）与**预编译签入的**（其余全部，放进各模块 `jniLibs/`）。
自 **`1.0.28-beta.31`**（#2475 包 5 T1）起，**`app` 模块已不含任何 `src/main/cpp`、`externalNativeBuild` 或原生 TeX/TikZ 编译链**（无 CMake 任务、无 `:texcompile` 服务、无 `libtex_poc` / `libicu*` / `pdf2svg_bridge`）。

### 1. 构建时编译（不进版本库）

- `workspace/src/main/cpp/`（`CMakeLists.txt` + `workspace.cpp`）→ CMake **3.22.1** + NDK 产出 **`libworkspace.so`**（工作区沙箱辅助库）。
- `terminal/src/main/cpp/`（`CMakeLists.txt` + `termux_pty.cpp`）→ 产出 **`libtermux.so`**（终端 PTY；随 `:terminal` 模块独立构建，源文件已从 `workspace` 迁入）。

这两个是唯一由 Gradle/CMake 编译的原生库。

### 2. 预编译签入（Gradle 不参与编译）

| 库 | 位置 / ABI | 体积 | 用途 | 来源与版本 | 依赖 |
|---|---|---|---|---|---|
| `libmupdf_java.so` | `document/src/main/jniLibs/`，arm64 + x86_64 | 9.4 / 9.8 MB | PDF 解析（现网引擎；另有纯 Kotlin 分块惰性流解析 `PdfPureKotlinPreview` 在并行验证中，尚未替换现网调用链） | Artifex **MuPDF 1.26.8**（上游 RikkaHub 引入的官方 Android SDK 产物） | `libz` / `libstdc++` / `libjnigraphics` |
| `libsimple.so` | `app/src/main/jniLibs/`，arm64 + x86_64 | 7.6 / 7.3 MB | SQLite **FTS5 `simple` 分词扩展**（消息全文搜索：中文单字 `NEAR`、英文/数字走 `simple_query`），经 Requery `customExtensions` 注册 | 上游按 [wangfenjin/simple](https://github.com/wangfenjin/simple) **v0.6.1** 的 Android 参数加 `-DSIMPLE_WITH_JIEBA=OFF` 重编（NDK 29 / android-21 / 静态 libc++）：不含 jieba 代码，`simple` 分词器与 `simple_query` 不变，**已有索引无需重建**；14MB `simple_dict` 已不再使用 | 仅系统库 |
| `libproot_exec.so` | `workspace/src/main/jniLibs/`，arm64 + x86_64 | 323 / 340 KB | 工作区沙箱的 proot 可执行体（root-id），静态链接 | 上游静态链接二进制，**proot 5.1.107.105**（2026-12-20 随上游 #2468 升级，sha256 与上游一致；`/tmp` 粘滞位 1777 由 `RootfsPatcher` 补齐） | 仅 `libc` / `liblog`（无 talloc/shmem 动态依赖） |
| `libproot_loader.so` | 同上 | 18 KB | proot 的 loader 垫片（与上一条成对使用，`PROOT_LOADER` 指向它） | 同上 | — |

原 TikZ 时代的 `libtex_poc`（Tectonic）、`libpdf2svg_bridge` 及 `libicuuc78`/`libicudata78` 已随 T1 从仓库与 APK 中删除，本地可视化改走纯本地 HTML/SVG 卡片与随包绘图库（见[本项目定制功能](../features/customizations.md)）。

打包体积（`assembleRelease` 后的实际 APK，arm64-v8a）：
- beta.7 为 **59.7 MiB**；移除 TikZ 原生链之前的 beta.30 为 **75.3 MiB**（78,988,223 B，见[发布说明](../releases/legacy/1.0.28-beta.30.md)）。
- **beta.31**（移除 TikZ 原生链后）为 **30.6 MiB**（32,083,747 B，较 beta.30 大幅缩小，见[发布说明](../releases/legacy/1.0.28-beta.31.md)）。
- 另：`libquickjs-android-wrapper.so` 来自 JS 插件沙箱的 Maven 依赖 `wang.harlon.quickjs`（`wrapper-android` 3.2.3），不属签入库。

注意事项：

- 三种预编译签入库（`libmupdf_java`、`libsimple`、`libproot_*`）均同时带 **arm64-v8a 与 x86_64**，两个 CMake 模块随 `abiFilters` 同编 arm64 / x86_64；此前 TikZ 时代「部分原生库仅 arm64、x86_64 模拟器 TikZ 不可用」的限制已随 TikZ 链移除而消失。`libproot_*` / `libmupdf_java` / `libsimple` 的 x86_64 版本做过 ELF 解析，但仍未在 x86_64 真机实跑。
- 预编译签入库**不需要你重编**：仓库已带 `.so` 产物，`assembleRelease` 直接打包；只有 `workspace` 与 `terminal` 两个 CMake 目标由本机 NDK 正常编译。
- 许可证各自沿上游：**MuPDF 为 AGPL-3.0（或商业授权）**、proot 为 GPLv2+；本仓整体 AGPL-3.0，随包分发时请自行核对。
