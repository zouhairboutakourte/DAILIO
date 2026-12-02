plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.dailio.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.dailio.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "2.1.3-r1"
    }
    // Fixed DEBUG key, DAILIO only, dev/test builds only (NOT a release key). Same key for every build so updates install over each other.
    signingConfigs {
        create("dailioDebug") {
            storeFile = file("keystore/dailio-debug.jks")
            storePassword = "REDACTED-SET-LOCALLY"
            keyAlias = "dailiodebug"
            keyPassword = "REDACTED-SET-LOCALLY"
        }
    }
    buildTypes { getByName("debug") { signingConfig = signingConfigs.getByName("dailioDebug") } }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}
dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
