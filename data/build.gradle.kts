// :data = lớp dữ liệu (Android library): Wiki scraper, cache, lưu cài đặt / lịch sử chat, gọi API chat.
// Phần logic KHÔNG đụng android.* nên chạy được JVM unit test (MockWebServer, thư mục tạm).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.moemoesecretary.data"
    compileSdk = 35

    defaultConfig {
        minSdk = 28
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL // in nguyên thông báo + stack trace
                showStandardStreams = false
            }
        }
    }

    sourceSets {
        // dùng chung golden_vectors.json sinh từ Python (nằm ở :core)
        getByName("test").resources.srcDir("../core/src/test/resources")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":core"))
    api(libs.kotlinx.coroutines.android)
    api(libs.okhttp) // OkHttpClient nằm trong API công khai (WikiScraper, ChatbotClient)
    implementation(libs.jsoup)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.work.runtime)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
}
