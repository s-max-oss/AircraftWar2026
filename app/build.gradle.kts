import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// S6：Release 签名材料只放本机 local.properties（该文件与 *.jks 都不入库，见 AGENTS §9）。
// 新机器上没有这段配置时 assembleDebug 照常，assembleRelease 只会产出 unsigned 包。
val releaseSigning = Properties().apply {
    rootProject.file("local.properties")
        .takeIf { it.exists() }
        ?.inputStream()
        ?.use { load(it) }
}

android {
    namespace = "edu.hitsz.aircraftwar"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "edu.hitsz.aircraftwar"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // S4：默认连本机（模拟器/真机都先 adb reverse，见 docs/20 操作手册）。
        buildConfigField("String", "BATTLE_HOST", "\"127.0.0.1\"")
        buildConfigField("int", "BATTLE_PORT", "8888")
        buildConfigField("String", "RANKING_BASE_URL", "\"http://127.0.0.1:8080\"")
    }

    // S6：签名配置从 local.properties 读，缺配置时 release 仍可构建为 unsigned（便于 CI/换机）。
    signingConfigs {
        create("release") {
            val storePath = releaseSigning.getProperty("RELEASE_STORE_FILE")
            if (storePath != null) {
                storeFile = rootProject.file(storePath)
                storePassword = releaseSigning.getProperty("RELEASE_STORE_PASSWORD")
                keyAlias = releaseSigning.getProperty("RELEASE_KEY_ALIAS")
                keyPassword = releaseSigning.getProperty("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // AGP 9 的 packageScope 是实验特性：本工程把优化限定在 androidx/kotlin 包后，
            // 真机 release 启动报 `IllegalAccessError: kotlin.sequences.d ...`（部分优化导致
            // 包内可见性不一致）。这里改回全量 R8，等 S7 再评估是否值得引入 packageScope。
            optimization {
                enable = true
            }
            // Gson DTO 的字段名是协议的一部分，见 proguard-rules.pro
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (releaseSigning.getProperty("RELEASE_STORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        // 三页布局全走 ViewBinding：XML 控件与 Fragment 字段一一对应，findViewById 一处不写
        viewBinding = true
        // S4：baseUrl / 端口放 BuildConfig，禁止写死（AGENTS §9）
        buildConfig = true
    }
}

dependencies {
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    // 单 Activity + Navigation：三页流转与回退栈交给 NavController（AGENTS §2 决策 9）
    implementation(libs.navigation.fragment)
    // S4 网络：对战走 TCP Socket（JDK 自带），云榜走 OkHttp + Gson（实验5_V3 p16–p18）
    implementation(libs.okhttp)
    implementation(libs.gson)
    // 实验四的存储用系统内置 SQLite（SQLiteOpenHelper），所以这里没有 Room 依赖；
    // 同一 GameRecordDao 接口另有文件实现，见 platform/storage/FileRecordDao.java。
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}