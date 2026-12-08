plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.macrolock"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.macrolock"
        minSdk = 26
        targetSdk = 34
        // 빌드 번호가 올라갈 때마다 versionCode도 올라가야 업데이트로 설치됩니다
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }
    signingConfigs {
        create("fixed") {
            storeFile = file("macrolock.p12")
            storePassword = "macrolock"
            keyAlias = "macrolock"
            keyPassword = "macrolock"
            storeType = "pkcs12"
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("fixed")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
