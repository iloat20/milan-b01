plugins {
    // AGP 已由根 buildscript 声明在 classpath 上，这里不能再带版本号
    // （否则 Gradle 报 "already on the classpath with an unknown version"）。
    id("com.android.library")
    // StateStoreKey 的值必须可被 kotlinx.serialization 序列化（持久化按 JSON 存）
    alias(libs.plugins.kotlin.serialization)
}

/**
 * AppState 可行性的**一次性验证模块**，不属于生产路径。
 *
 * 规则（这个模块存在的全部意义）：
 * - `:app` / `:core` **不许**依赖本模块，`:app` 也不许引用 AppState 的类；
 *   因此 AppState 处于 Alpha 时，它只可能出现在这里与这里自己的单测里。
 * - 验证结束后要么删除本模块（结论写入 docs/review），要么在 AppState 转 Stable
 *   之前保持"只读验证"状态。
 * - 依赖通过 `libs.versions.toml` 的 `appstate` 版本号单点控制，升级只需要改一行。
 *
 * 为什么不用 Git 分支：本机没有 git（`Get-Command git` 为空）。
 * 独立模块比分支更硬——分支可以被 `git checkout` 带走，模块不会被误引用，
 * 因为 `:app` 的依赖列表里根本没有它。
 */
android {
    namespace = "com.milan.b01.spike.appstate"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(libs.appstate.statestore)
    implementation(libs.appstate.statestore.datastore)
    implementation(libs.appstate.transform)
    implementation(libs.kotlinx.coroutines.android)
    // 与 :core/:app 的 json 约定一致：只用于验证快照的序列化路径
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
}
