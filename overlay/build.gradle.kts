// :overlay = cửa sổ nổi trên mọi ứng dụng: service nền, nhân vật, bong bóng, ô chat, hiệu ứng, thông báo.
// Logic thuần (máy trạng thái cảm ứng, toán vị trí, bong bóng, chuỗi chữ, điều phối effect) không đụng android.* nên có JVM unit test.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.moemoesecretary.overlay"
    compileSdk = 35

    defaultConfig {
        minSdk = 28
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
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                showStandardStreams = false
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":data"))
    implementation(libs.androidx.core.ktx)

    testImplementation(kotlin("test"))
}
