plugins {
    alias(libs.plugins.android.test)
    // 生成器模块：Baseline Profile 插件在这里提供"采集并回写"的接线
    alias(libs.plugins.androidx.baselineprofile)
}

// Macrobenchmark 模块：对 :app 的 benchmark 变体做冷启动与帧耗时测量，并生成 baseline profile。
// 只测量、不参与 app 打包；没有连接设备时 `assemble` 可跑，测量任务不会执行。
android {
    namespace = "com.milan.b01.benchmark"
    compileSdk = 37
    // 与 :app 保持同一编译平台（Compose 1.13 要求 37.1+）。
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 26
        targetSdk = 37
        // 注意：Macrobenchmark（及 BaselineProfileRule）用的是标准的 AndroidJUnitRunner。
        // 换成 androidx.benchmark.junit4.AndroidBenchmarkRunner 会在 test 模块启动时直接
        // ClassNotFoundException（那个 runner 属于 benchmark-junit4 的微基准模块，不在这里）。
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation(libs.androidx.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
