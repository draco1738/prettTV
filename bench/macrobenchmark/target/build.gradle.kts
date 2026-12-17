import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Share source, never the launcher manifest, user data, signing files or Gradle build.
val app = rootProject.file("../../launcher/app")

android {
    namespace = "fi.jommi.rivi"
    compileSdk = 34
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "dev.zane.pretttv.perf"
        minSdk = 26
        targetSdk = 34
    }
    sourceSets.named("main") {
        java.srcDir(app.resolve("src/main/kotlin"))
        res.srcDir(app.resolve("src/main/res"))
        assets.srcDir(app.resolve("src/main/assets"))
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), app.resolve("proguard-rules.pro"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
