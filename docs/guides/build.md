# 构建指南

环境要求(见ci)：

- **JDK 21+**
- **AGP 9.4.0** / **Gradle 9.6.0** / **Kotlin 2.4.20**（版本目录见 [`gradle/libs.versions.toml`](../../gradle/libs.versions.toml)；wrapper 已入库，`gradlew` 自带）
- **Android SDK Platform 37.2** + **Build-Tools 37.0.0**（`compileSdk` = 37.2、`targetSdk` = 37、`minSdk` = 26；平台 37 需在 `sdkmanager` 里勾选，可能与稳定通道不同步）
- **Android NDK + CMake 3.22.1**（`workspace` 与 `terminal` 模块用 CMake 编 `libworkspace.so` / `libtermux.so`；NDK 未指定版本，用 AGP 默认版本即可）
- Android SDK（release 走 R8 混淆，**必须配签名**，见步骤 1）
- `web` 模块在 `preBuild` 阶段构建 `web-ui/`，需要 **Node 22** + **pnpm 11**（CI 用 Node 22 / pnpm 11）

步骤：

0. **初始化子模块**（首次克隆必须）：`git submodule update --init --recursive`
   —— `material3` 模块依赖 `material-color-utilities`，不初始化会报 `Unresolved reference 'dynamiccolor'`
0b. **安装 web-ui 依赖**（首次）：`cd web-ui && pnpm install`
   —— 构建时 `:web:buildWebUi` 会执行 `pnpm run build` 并把产物写进 `web/src/main/resources/static`（约 13 MB，已 gitignore）。
   只想快速验证编译可加 `-x :web:buildWebUi` 跳过；此时 APK 内不含 Web 访问静态资源。
1. `local.properties`（**仓库根目录**，不入版本控制）：
   ```properties
   sdk.dir=<Android SDK 路径>
   # 仅 assembleRelease 需要（assembleDebug 不需要）：
   #   不配会直接失败:Keystore file not set for signing config release
   storeFile=<keystore 路径>
   storePassword=***
   keyAlias=***
   keyPassword=***
   ```
   没有 keystore 就先自签一个（自签包**无法覆盖安装**官方签名版本，需先卸载、会丢本地数据）：
   ```bash
   keytool -genkeypair -v -keystore neomix-release.jks -alias neomix \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -storepass <密码> -keypass <密码> -dname "CN=Neomix"
   ```
2. Debug：`bash scripts/build.sh :app:assembleDebug`；Release：`bash scripts/build.sh release`
3. 产物：`app/build/outputs/apk/release/app-{arm64-v8a,universal,x86_64}-release.apk`（本项目只发 arm64-v8a）
4. 测试：`bash scripts/build.sh :app:testDebugUnitTest`

> **CI 现状**：`release.yml` 由版本 tag 自动触发发版（构建签名 release APK、创建 GitHub Release 并上传 arm64 资产）；`daily-build.yml` 的定时触发已停用，只能在 Actions 页面手动 `workflow_dispatch`，构建成功会更新滚动预发布 `Nightly Build`（最近更新 2026-12-27）。
> 只想快速验证编译：`./gradlew :app:compileDebugKotlin -x :web:buildWebUi -q`（跳过 web-ui 构建）。
> Gradle wrapper 下载可能超时，可改用本地已缓存的 Gradle 9.6.0 发行版（wrapper 配置为 `gradle-9.6.0-bin.zip`）。
