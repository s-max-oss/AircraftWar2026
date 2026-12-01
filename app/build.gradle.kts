plugins {
    alias(libs.plugins.android.application)
}

android {
    // namespace 决定生成的 R / BuildConfig 所在包；它不等同于安装包身份，后者由 applicationId 决定。
    namespace = "edu.hitsz.aircraftwar"
    // compileSdk 只影响“编译时可见的 API”，不会抬高最低安装版本。
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // applicationId 是系统安装、升级与应用沙箱识别这个 App 的唯一标识。
        applicationId = "edu.hitsz.aircraftwar"
        // minSdk 控制最低可安装版本；targetSdk 控制系统采用哪一代兼容行为。
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // AGP 9 的 optimization DSL 会在 release 构建中启用代码与资源优化；debug 不受影响。
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        // 这里只指定 Java 源码/字节码级别；Gradle 自身仍由 wrapper 与运行 Gradle 的 JDK 决定。
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        // 三页布局全走 ViewBinding：XML 控件与 Fragment 字段一一对应，findViewById 一处不写
        viewBinding = true
    }
}

dependencies {
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    // 单 Activity + Navigation：三页流转与回退栈交给 NavController（AGENTS §2 决策 9）
    implementation(libs.navigation.fragment)
    // 实验四的存储用系统内置 SQLite（SQLiteOpenHelper），所以这里没有 Room 依赖；
    // 同一 GameRecordDao 接口另有文件实现，见 platform/storage/FileRecordDao.java。
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}
