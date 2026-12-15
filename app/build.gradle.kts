plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.eduport.storyloom"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.eduport.storyloom"
        minSdk = 30 // picture engine needs Android 11+
        targetSdk = 35
        ndk { abiFilters += setOf("arm64-v8a") }
        versionCode = 19
        versionName = "2.10.0"
    }

    // One fixed key for every build (kept in GitHub secrets, never in the repo), so each new APK
    // installs over the previous one and keeps chats and models. Falls back to the debug key
    // when the secret isn't set.
    val ksFile = System.getenv("STORYLOOM_KEYSTORE_FILE")?.let { file(it) }
    signingConfigs {
        create("release") {
            if (ksFile != null && ksFile.exists()) {
                storeFile = ksFile
                storePassword = System.getenv("STORYLOOM_KEY_PASSWORD")
                keyAlias = "storyloom"
                keyPassword = System.getenv("STORYLOOM_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (ksFile != null && ksFile.exists()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += setOf("**/libc++_shared.so", "**/libomp.so")
        }
        resources { excludes += setOf("META-INF/*.kotlin_module", "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES", "META-INF/io.netty.versions.properties") }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Google's on-device LLM runtime (successor to MediaPipe LLM Inference)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")

    // llmedge (Apache-2.0): pictures (stable-diffusion.cpp / FLUX.2 Klein), any GGUF chat model
    // (llama.cpp) and Whisper speech-to-text.
    implementation("io.github.aatricks:llmedge:latest.release")
}
