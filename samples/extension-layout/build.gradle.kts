// The Kotlin and Compose versions have to be the ones ReChord is built with.
plugins {
    id("com.android.application") version "8.10.1"
    id("org.jetbrains.kotlin.android") version "2.3.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.20"
}

android {
    // The package name is the extension's identity: keep it from version to version.
    namespace = "com.example.layout"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

// compileOnly throughout: all of this is in ReChord, and a copy in here would be ignored.
dependencies {
    // Made with `gradlew :app:extensionSdkJar`.
    compileOnly(files("../../app/build/outputs/extension-sdk/rechord-extension-sdk.jar"))
    compileOnly("org.jetbrains.kotlin:kotlin-stdlib:2.4.21")
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    compileOnly("androidx.compose.foundation:foundation:1.10.5")
}
