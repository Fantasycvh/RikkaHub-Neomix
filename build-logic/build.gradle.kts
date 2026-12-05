plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.android.gradle.plugin)
    implementation(libs.kotlin.compose.gradle.plugin)
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.asm)
}

gradlePlugin {
    plugins {
        register("androidLibrary") {
            id = "rikkahub.android.library"
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("androidLibraryCompose") {
            id = "rikkahub.android.library.compose"
            implementationClass = "AndroidLibraryComposeConventionPlugin"
        }
        register("clipboardReadGuard") {
            id = "rikkahub.clipboard.guard"
            implementationClass = "ClipboardReadGuardPlugin"
        }
    }
}
