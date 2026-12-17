plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.mxodk.weibosaver"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.mxodk.weibosaver"
        // Android 12 是最低支持目标，不能随编译 SDK 升级而提高。
        minSdk = 31
        targetSdk = 36
        versionCode = 22
        versionName = "1.2.0"
        manifestPlaceholders["appLabel"] = "@string/app_name"
    }
    buildTypes {
        debug {
            // 独立测试包使用单独的应用 ID，避免与正式签名版本冲突。
            if (providers.gradleProperty("m003TestApk").orNull == "true") {
                applicationIdSuffix = ".m003test"
                versionNameSuffix = "-m003-test"
                manifestPlaceholders["appLabel"] = "微博下载器 M-003 测试"
            } else if (providers.gradleProperty("p12TestApk").orNull == "true") {
                applicationIdSuffix = ".p12test"
                versionNameSuffix = "-p12-test-r5"
                manifestPlaceholders["appLabel"] = "微博下载器 P12 测试"
            } else if (providers.gradleProperty("p11TestApk").orNull == "true") {
                applicationIdSuffix = ".p11test"
                versionNameSuffix = "-p11-test-r2"
                manifestPlaceholders["appLabel"] = "微博下载器 P11 测试"
            } else if (providers.gradleProperty("p10TestApk").orNull == "true") {
                applicationIdSuffix = ".p10test"
                versionNameSuffix = "-p10-test-r4"
                manifestPlaceholders["appLabel"] = "微博下载器 P10 测试"
            } else if (providers.gradleProperty("p9TestApk").orNull == "true") {
                applicationIdSuffix = ".p9test"
                versionNameSuffix = "-p9-test-r5"
                manifestPlaceholders["appLabel"] = "微博下载器 P9 测试"
            } else if (providers.gradleProperty("p8TestApk").orNull == "true") {
                applicationIdSuffix = ".p8test"
                versionNameSuffix = "-p8-test-r5"
                manifestPlaceholders["appLabel"] = "微博下载器 P8 测试"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests.all { test ->
            // JVM 测试只读取本地清单，不访问设备或真实微博。
            test.systemProperty("app.manifest", file("src/main/AndroidManifest.xml").absolutePath)
        }
    }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("org.jsoup:jsoup:1.22.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("androidx.media3:media3-exoplayer:1.9.4")
    implementation("androidx.media3:media3-ui:1.9.4")
    implementation("androidx.media3:media3-datasource-okhttp:1.9.4")
    testImplementation("junit:junit:4.13.2")
}
