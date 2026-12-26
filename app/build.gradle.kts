
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.monoplayer"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.monoplayer"
        minSdk = 26
        targetSdk = 36
        // Номер версии задаёт сборка на сервере, чтобы приложение видело обновления.
        versionCode = System.getenv("VERSION_CODE")?.toInt() ?: 3
        versionName = "1.3." + (System.getenv("VERSION_CODE") ?: "0")
        buildConfigField(
            "String", "UPDATE_URL",
            "\"" + (System.getenv("UPDATE_URL")
                ?: "https://api.github.com/repos/DonaldHelpers/-_-/releases/latest") + "\""
        )
    }

    // Постоянный ключ: без него Android не ставит обновление поверх старой версии.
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
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")

    implementation("com.squareup.okhttp3:okhttp:5.3.0")
    // Телефон раздаёт файлы и обложки ТВ по HTTP.
    implementation("io.ktor:ktor-server-cio:3.1.3")
    implementation("io.ktor:ktor-server-partial-content:3.1.3")
    // Сканер QR-кода с ТВ.
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
