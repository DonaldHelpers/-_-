plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.monoplayer.tv"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.monoplayer.tv"
        minSdk = 26
        targetSdk = 36
        // Номер версии общий с телефоном, его задаёт сборка на сервере.
        versionCode = System.getenv("VERSION_CODE")?.toInt() ?: 3
        versionName = "1.3." + (System.getenv("VERSION_CODE") ?: "0")
        buildConfigField(
            "String", "UPDATE_URL",
            "\"https://api.github.com/repos/DonaldHelpers/-_-/releases/latest\""
        )
    }

    // Тот же постоянный ключ, что и у телефона: без него обновление не ставится поверх.
    val keyFile = System.getenv("SIGNING_KEY_FILE")
    if (keyFile != null) {
        signingConfigs {
            create("updates") {
                storeFile = file(keyFile)
                storePassword = "monoplayer"
                keyAlias = "monoplayer"
                keyPassword = "monoplayer"
            }
        }
        buildTypes {
            getByName("release") { signingConfig = signingConfigs.getByName("updates") }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget("17")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.media3:media3-exoplayer:1.11.1")

    // ТВ принимает подключение телефона по HTTP.
    implementation("io.ktor:ktor-server-cio:3.1.3")

    // QR-код для подключения.
    implementation("com.google.zxing:core:3.5.3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
