import com.android.build.api.dsl.Packaging
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    // Compose 库内的剪贴板读取不兜底，被系统拒绝时会崩在输入框上，打包阶段织入降级处理。
    id("rikkahub.clipboard.guard")
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "app.androidrik.rikkahub"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        // Synthetic backup acceptance must never install over an existing user/debug profile.
        val backupIsolatedTests = providers.gradleProperty("backupIsolatedTests").orNull == "true"
        val nativeIsolatedTests = providers.gradleProperty("nativeIsolatedTests").orNull == "true"
        val longTextBaseline = providers.gradleProperty("longTextBaseline").orNull
        applicationId = when {
            longTextBaseline == "true" -> "app.androidrik.rikkahub.longtextbaseline"
            backupIsolatedTests -> "app.androidrik.rikkahub.backupverification"
            nativeIsolatedTests -> "app.androidrik.rikkahub.nativeverification"
            else -> "app.androidrik.rikkahub"
        }
        minSdk = 26
        targetSdk = 37
        versionCode = 336
        versionName = "1.0.28-beta.31"

        // C3 is rehearsed with an isolated application ID until the controlled release gate passes.
        // A rollback changes only the build default. Never migrate users' saved preferences.
        val chartRollout = providers.gradleProperty("chartRollout").orElse("native").get()
        require(chartRollout == "native" || chartRollout == "web") { "Expected -PchartRollout=native or web" }
        require(chartRollout != "web" || nativeIsolatedTests) {
            "Web chart rollout is limited to isolated builds pending C2 acceptance"
        }
        buildConfigField("boolean", "WEB_CHARTS_BY_DEFAULT", (chartRollout == "web").toString())

        // Database/storage tests can opt out of production Application/DI/background initialization.
        // The regular UI test runner remains the default.
        testInstrumentationRunner = if (longTextBaseline in listOf("true", "shared")) {
            "app.androidrik.rikkahub.perf.LongTextBaselineRunner"
        } else if (backupIsolatedTests || providers.gradleProperty("memoryIsolatedTests").orNull == "true") {
            "app.androidrik.rikkahub.data.repository.MemoryIsolationTestRunner"
        } else {
            "androidx.test.runner.AndroidJUnitRunner"
        }

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    // JVM 单测中 android.util.Log 等存桩方法返回默认值（避免
    // "路径/边界校验逼辑类逻辑因打日志而无法单测" / "not mocked" 异常）
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    splits {
        abi {
            // AppBundle tasks usually contain "bundle" in their name
            //noinspection WrongGradleMethod
            val isBuildingBundle = gradle.startParameter.taskNames.any { it.lowercase().contains("bundle") }
            isEnable = !isBuildingBundle
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    signingConfigs {
        create("release") {
            val localProperties = Properties()
            val localPropertiesFile = rootProject.file("local.properties")

            if (localPropertiesFile.exists()) {
                localProperties.load(FileInputStream(localPropertiesFile))

                val storeFilePath = localProperties.getProperty("storeFile")
                val storePasswordValue = localProperties.getProperty("storePassword")
                val keyAliasValue = localProperties.getProperty("keyAlias")
                val keyPasswordValue = localProperties.getProperty("keyPassword")

                if (storeFilePath != null && storePasswordValue != null &&
                    keyAliasValue != null && keyPasswordValue != null
                ) {
                    storeFile = file(storeFilePath)
                    storePassword = storePasswordValue
                    keyAlias = keyAliasValue
                    keyPassword = keyPasswordValue
                }
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // R8 keep 规则统一收口在 `src/main/keepRules/*.keep`（AGP 9 自动发现合并，见 SerializationKeepTest）
            optimization {
                enable = true
            }
            buildConfigField("String", "VERSION_NAME", "\"${android.defaultConfig.versionName}\"")
            buildConfigField("String", "VERSION_CODE", "\"${android.defaultConfig.versionCode}\"")
        }
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "VERSION_NAME", "\"${android.defaultConfig.versionName}\"")
            buildConfigField("String", "VERSION_CODE", "\"${android.defaultConfig.versionCode}\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        aidl = true
        compose = true
        buildConfig = true
    }
    sourceSets {
        getByName("androidTest").assets.srcDirs("$projectDir/schemas", "$rootDir/common/src/test/resources")
    }
    androidResources {
        generateLocaleConfig = true
        // 只保留本仓自己翻译过的语言，依赖库（AndroidX 等）带的其他语言资源不打包
        // （对齐上游 a5db9c9b7 的 localeFilters 手法；本仓语言集合只有 en/zh/zh-rTW）。
        // 必须带上 zh-rCN：Material3 / Compose 等库的简体中文放在 values-zh-rCN，只写 zh 会把它们
        // 整个滤掉，简体中文系统上 TalkBack 读到的是英文（上游 af8901eef1 / #2447）
        localeFilters += listOf("en", "zh", "zh-rCN", "zh-rTW")
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions.optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
        compilerOptions.optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
        compilerOptions.optIn.add("androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi")
        compilerOptions.optIn.add("androidx.compose.animation.ExperimentalAnimationApi")
        compilerOptions.optIn.add("androidx.compose.animation.ExperimentalSharedTransitionApi")
        compilerOptions.optIn.add("androidx.compose.foundation.ExperimentalFoundationApi")
        compilerOptions.optIn.add("androidx.compose.foundation.layout.ExperimentalLayoutApi")
        compilerOptions.optIn.add("kotlin.uuid.ExperimentalUuidApi")
        compilerOptions.optIn.add("kotlin.time.ExperimentalTime")
        compilerOptions.optIn.add("kotlinx.coroutines.ExperimentalCoroutinesApi")
        compilerOptions.optIn.add("androidx.navigation3.runtime.ExperimentalNavigation3Api")
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(
        project.layout.projectDirectory.file("compose_compiler_config.conf")
    )
}

baselineProfile {
    filter {
        exclude("androidx.tracing.**")
        exclude("androidx.compose.runtime.tracing.**")
        exclude("androidx.profileinstaller.ProfileInstallerInitializer")
    }
}

tasks.register("buildAll") {
    dependsOn("assembleRelease", "bundleRelease")
    description = "Build both APK and AAB"
}

@CacheableTask
abstract class GenerateI18nBaselineTask : DefaultTask() {
    @get:Input
    abstract val appVersionName: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val appValuesFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val searchValuesFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val oauthValuesFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val webLocaleFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val modules = linkedMapOf(
            "app" to parseModuleStrings(appValuesFiles.files.sortedBy { it.name }),
            "search" to parseModuleStrings(searchValuesFiles.files.sortedBy { it.name }),
            "oauth" to parseModuleStrings(oauthValuesFiles.files.sortedBy { it.name }),
        )

        val seenKeys = mutableMapOf<String, String>()
        for ((moduleName, entries) in modules) {
            for (key in entries.keys) {
                val previous = seenKeys.put(key, moduleName)
                require(previous == null) {
                    "Duplicate translatable string key '$key' found in both '$previous' and '$moduleName'"
                }
            }
        }

        val canonicalForHash = StringBuilder()
        for ((moduleName, entries) in modules) {
            for ((key, value) in entries) {
                canonicalForHash.append(moduleName).append('/').append(key).append('=').append(value).append('\n')
            }
        }
        val baselineHash = "sha256:" + sha256Hex(canonicalForHash.toString())

        val sb = StringBuilder(256 * 1024)
        sb.append("{\n")
        sb.append("  \"formatVersion\": 1,\n")
        sb.append("  \"product\": \"rikkahub-neomix\",\n")
        sb.append("  \"appVersionName\": ").append(jsonString(appVersionName.get())).append(",\n")
        sb.append("  \"baselineHash\": ").append(jsonString(baselineHash)).append(",\n")
        sb.append("  \"android\": {\n")
        val moduleEntries = modules.entries.toList()
        moduleEntries.forEachIndexed { mIdx, (moduleName, entries) ->
            sb.append("    ").append(jsonString(moduleName)).append(": {\n")
            val items = entries.entries.toList()
            items.forEachIndexed { iIdx, (key, value) ->
                val hash8 = sha256Hex(value).substring(0, 8)
                sb.append("      ").append(jsonString(key)).append(": {\"text\": ")
                    .append(jsonString(value)).append(", \"hash\": ").append(jsonString(hash8)).append("}")
                if (iIdx < items.lastIndex) sb.append(',')
                sb.append('\n')
            }
            sb.append("    }")
            if (mIdx < moduleEntries.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  },\n")
        sb.append("  \"web\": {\n")
        val webFiles = webLocaleFiles.files.filter { it.isFile && it.extension == "json" }.sortedBy { it.name }
        webFiles.forEachIndexed { wIdx, file ->
            val ns = file.nameWithoutExtension
            sb.append("    ").append(jsonString(ns)).append(": ").append(file.readText(Charsets.UTF_8).trim())
            if (wIdx < webFiles.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  }\n")
        sb.append("}\n")

        val outFile = outputDir.get().asFile.resolve("i18n/baseline-en.json")
        outFile.parentFile.mkdirs()
        outFile.writeText(sb.toString(), Charsets.UTF_8)
    }

    private fun parseModuleStrings(files: List<File>): Map<String, String> {
        val result = sortedMapOf<String, String>()
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
        }
        for (file in files) {
            if (!file.isFile || file.extension != "xml") continue
            val doc = factory.newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as? Element ?: continue
                if (el.getAttribute("translatable").equals("false", ignoreCase = true)) continue
                val name = el.getAttribute("name").trim()
                if (name.isEmpty()) continue
                result[name] = unescapeAndroidXmlString(el.textContent ?: "")
            }
        }
        return result
    }

    private fun unescapeAndroidXmlString(raw: String): String {
        val trimmed = raw.trim()
        val unwrapped = if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            raw
        }
        val out = StringBuilder(unwrapped.length)
        var i = 0
        while (i < unwrapped.length) {
            val ch = unwrapped[i]
            if (ch == '\\' && i + 1 < unwrapped.length) {
                when (val next = unwrapped[i + 1]) {
                    'n' -> { out.append('\n'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    '\'', '"', '\\', '@', '?' -> { out.append(next); i += 2 }
                    'u' -> {
                        if (i + 5 < unwrapped.length) {
                            val code = unwrapped.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                out.append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        out.append(ch)
                        i++
                    }
                    else -> { out.append(next); i += 2 }
                }
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun jsonString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }
}

// Resource XML cannot expand the manifest applicationId placeholder.
@CacheableTask
abstract class GenerateShortcutPackageTask : DefaultTask() {
    @get:Input abstract val packageName: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val file = outputDir.file("values/shortcut_package.xml").get().asFile
        file.parentFile.mkdirs()
        file.writeText("""<resources><string name="shortcut_target_package" translatable="false">${packageName.get()}</string></resources>""")
    }
}

androidComponents {
    onVariants { variant ->
        val capName = variant.name.replaceFirstChar { it.uppercaseChar() }
        val shortcutPackage = tasks.register<GenerateShortcutPackageTask>("generate${capName}ShortcutPackage") {
            packageName.set(variant.applicationId)
            outputDir.set(layout.buildDirectory.dir("generated/shortcutPackage/${variant.name}"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(shortcutPackage, GenerateShortcutPackageTask::outputDir)
        val baselineTask = tasks.register<GenerateI18nBaselineTask>("generate${capName}I18nBaseline") {
            appVersionName.set(android.defaultConfig.versionName ?: "0.0.0")
            appValuesFiles.from(fileTree("src/main/res/values") { include("*.xml") })
            searchValuesFiles.from(fileTree(rootProject.file("search/src/main/res/values")) { include("*.xml") })
            oauthValuesFiles.from(fileTree(rootProject.file("oauth/src/main/res/values")) { include("*.xml") })
            webLocaleFiles.from(fileTree(rootProject.file("web-ui/app/locales/en-US")) { include("*.json") })
            outputDir.set(layout.buildDirectory.dir("generated/i18nBaseline/${variant.name}"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(
            baselineTask,
            GenerateI18nBaselineTask::outputDir,
        )
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Keep BetterText v0.1.5 APIs while extending brush drawing and Markdown render projections.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("com.github.re-ovo.bettertext:text")).using(project(":bettertext-text"))
        substitute(module("com.github.re-ovo.bettertext:markdown")).using(project(":bettertext-markdown"))
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.termux.terminal.view) {
        // terminal-emulator 由仓库内的 :terminal 模块提供, 不再引入上游 aar
        exclude(group = "com.termux.termux-app", module = "terminal-emulator")
    }
    implementation(libs.guava.listenablefuture)
    implementation("androidx.javascriptengine:javascriptengine:1.1.1")

    // Compose
    implementation(libs.androidx.activity.compose)
    // SAF 目录授权导出（tree URI → 建子目录/写文件）需要它；手写 DocumentsContract 等价逻辑
    // 在各家 provider 上更容易出静默错误（设计 §6.1）
    implementation(libs.androidx.documentfile)
    implementation(platform(libs.androidx.compose.bom))
    // Align the Compose Multiplatform modules brought in by Haze.
    constraints {
        implementation(libs.compose.multiplatform.runtime)
        implementation(libs.compose.multiplatform.foundation)
        implementation(libs.compose.multiplatform.ui)
        implementation(libs.compose.multiplatform.ui.backhandler)
        implementation(libs.compose.multiplatform.ui.tooling.preview)
    }
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material3.adaptive)
    implementation(libs.androidx.material3.adaptive.layout)

    // Navigation 3
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.material3.adaptive.navigation3)

    // DataStore
    implementation(libs.androidx.datastore.preferences)

    // Sketch canvas: upstream Android Ink renderer and EXIF-aware photo loading.
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.ink.authoring.compose)
    implementation(libs.androidx.ink.brush)
    implementation(libs.androidx.ink.geometry)
    implementation(libs.androidx.ink.rendering)
    implementation(libs.androidx.ink.strokes)

    // Image metadata extractor
    // https://github.com/drewnoakes/metadata-extractor
    implementation(libs.metadata.extractor)

    // Haze (background blur / liquid glass)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.blur.material3)
    implementation(libs.haze.glass)
    implementation(libs.haze.glass.material3)

    // koin
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.compose)
    implementation(libs.koin.androidx.workmanager)

    // jetbrains markdown parser
    implementation(libs.jetbrains.markdown)

    // okhttp
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.zxing.core)
    implementation(libs.zip4j)
    implementation(libs.retrofit)
    implementation(libs.retrofit.serialization.json)

    // ktor client
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)

    // pebble (template engine)
    implementation(libs.pebble)

    // java-diff-utils (unified diff)
    implementation(libs.diffutils)

    // coil
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.okhttp)
    implementation(libs.coil.svg) {
        // coil-svg 传递依赖 androidsvg-aar，与显式 androidsvg jar 变体重复类；排除整个 caverock group
        exclude(group = "com.caverock")
    }
    implementation(libs.androidsvg)
    implementation(libs.coil.cache.control)

    // serialization
    implementation(libs.kotlinx.serialization.json)

    // YAML front matter（Skill frontmatter 解析，对齐上游 54030ec4）
    implementation(libs.snakeyaml)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    baselineProfile(project(":app:baselineprofile"))
    ksp(libs.androidx.room.compiler)

    // Paging3
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    // Apache Commons Text
    implementation(libs.commons.text)

    // Toast (Sonner)
    implementation(libs.sonner)

    // Reorderable (https://github.com/Calvin-LL/Reorderable/)
    implementation(libs.reorderable)

    // lucide icons
    implementation(libs.lucide.icons)
    implementation(libs.huge.icons)

    // image viewer
    implementation(libs.image.viewer)

    // BetterText（富文本排版 + KaTeX Kotlin 移植 + 行内选择）
    // https://github.com/re-ovo/bettertext
    implementation(platform(libs.bettertext.bom))
    implementation(libs.bettertext.text)
    implementation(libs.bettertext.markdown)
    implementation(libs.bettertext.latex)
    implementation(libs.bettertext.highlight)

    // HTML fragment balancing / sanitization (also transitively provided by :search)
    implementation(libs.jsoup)

    // mcp
    implementation(libs.modelcontextprotocol.kotlin.sdk)

    // jmDNS (mDNS/Bonjour for .local hostname)
    implementation(libs.jmdns)

    // SLF4J Android binding — routes Ktor/SLF4J logs to logcat
    implementation(libs.slf4j.api)
    implementation(libs.slf4j.android)

    // sqlite-android (requery SQLite for Android)
    implementation(libs.sqlite.android)

    // modules
    implementation(project(":ai"))
    implementation(project(":web"))
    implementation(project(":document"))
    implementation(project(":search"))
    implementation(project(":speech"))
    implementation(project(":common"))
    implementation(project(":material3"))
    implementation(project(":ui"))
    implementation(project(":plugin-api"))
    implementation(project(":plugin-manager"))
    implementation(project(":workspace"))
    implementation(project(":terminal"))
    implementation(project(":mediagen"))
    implementation(project(":oauth"))
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))
    implementation(kotlin("reflect"))

    // Leak Canary
    // debugImplementation(libs.leakcanary.android)

    // tests
    testImplementation(libs.junit)
    testImplementation("io.ktor:ktor-server-test-host:${libs.versions.ktor.get()}")
    // 虚拟时间测试（调度器的空闲计时/取消/保活，见 MemoryConsolidationSchedulerTest）：
    // 用真实时间测定时器既慢又不稳，runTest 的 advanceTimeBy 可以精确推到「2 分钟之后」
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.room.testing)
    debugImplementation(libs.salt.ui)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    // Phone Use 虚拟屏（Shizuku UserService）：release 也提供，见 src/main/keepRules/ipc-and-reflection.keep 的 keep 约束
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
