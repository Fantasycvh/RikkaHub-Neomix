plugins {
    id("rikkahub.android.library.compose")
}

android {
    namespace = "app.androidrik.ui"
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation("androidx.compose.foundation:foundation")
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}
