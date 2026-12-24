import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.detekt)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun localProperty(key: String): String = localProperties.getProperty(key).orEmpty()

/**
 * 是否让 assemble 顺带生成 baseline profile。
 *
 * 这里的取舍是实测出来的，不是猜的：`automaticGenerationDuringBuild = true` 会让
 * `:app:assembleRelease` 依赖 `:benchmark:collectNonMinifiedReleaseBaselineProfile`，
 * 而采集要在设备上跑插桩测试——本机没有设备时构建直接失败（`No connected devices!`）。
 * 采集本身无法脱离设备，所以"默认打开 + 离线可构建"这两个要求在本机不可兼得。
 *
 * 方案：默认关闭，插上设备后用 `-PbpAuto=true` 打开，一次 assemble 就会生成并回写 profile。
 */
val bpAutoGenerationEnabled: Boolean = providers.gradleProperty("bpAuto")
    .map { it.toBoolean() }
    .getOrElse(false)

android {
    namespace = "com.milan.b01"
    compileSdk = 37
    // Compose 1.13（BOM 2026.12.00）要求 compileSdk ≥ 37.1；平台 37.2 已装，
    // 这里只抬"编译期可用 API"，targetSdk 仍是 37，不改变运行时行为。
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.milan.b01"
        minSdk = 26
        targetSdk = 37
        versionCode = 177
        versionName = "0.4.74"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 只出 64 位包：这辆车机的账号体系只跑 arm64（smsdk 也只提供 arm64），
        // 32 位和 x86 的 .so 是依赖自带的，留着只会白白增大体积、还会让模拟器误判可装。
        ndk {
            abiFilters += "arm64-v8a"
        }
        buildConfigField(
            "String",
            "PROTOCOL_APP_VERSION",
            "\"${localProperty("protocol.appVersion")}\"",
        )
        buildConfigField(
            "String",
            "PROTOCOL_RSA_PUBLIC_KEY",
            "\"${localProperty("protocol.rsaPublicKey")}\"",
        )
        // 高德 Web 服务 Key（静态图 / 逆地理编码）。缺失时位置卡只显示坐标与导航，
        // 不会因为一张地图把首页拖成错误页。
        buildConfigField(
            "String",
            "AMAP_WEB_KEY",
            "\"${localProperty("map.amapKey")}\"",
        )
    }

    // 正式签名参数放在 local.properties（不进仓库）；缺失时 release 构建保持未签名，不影响 debug。
    // release.storeFile 支持绝对路径，也支持相对仓库根目录的路径（如 keystore/milan-release.jks）。
    val releaseStoreFile = localProperty("release.storeFile")

    signingConfigs {
        if (releaseStoreFile.isNotBlank()) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = localProperty("release.storePassword")
                keyAlias = localProperty("release.keyAlias")
                keyPassword = localProperty("release.keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (releaseStoreFile.isNotBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }

        // Macrobenchmark / baseline profile 专用变体：压缩与 release 一致，但用 debug 签名以便安装。
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // AGP 9：resourceConfigurations 已弃用，语言过滤走 androidResources.localeFilters。
    androidResources {
        localeFilters += listOf("zh-rCN")
        // OkHttp 的 PublicSuffixDatabase.list 只服务 HttpUrl.topDomain() 与 Cookie 域校验；
        // 本项目不读 topDomain、也不用 OkHttp 的 CookieJar，排除后省 129 KB 原始 / 约 41 KB 压缩。
        ignoreAssetsPatterns += "PublicSuffixDatabase.list"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // 数美 SDK 依赖 DexClassLoader 按 nativeLibraryDir 路径加载 so，必须安装时解压。
        jniLibs.useLegacyPackaging = true
    }

    // release 的 lintVital 随构建执行；本地 SDK 37.x 版本号解析问题已在当前工具链验证通过。
    // abortOnError 打开，真实问题不再静默通过。
    lint {
        checkReleaseBuilds = true
        abortOnError = true
        disable += "GradleDependency"
        disable += "NewerVersionAvailable"
        // 版本可用性检查依赖远端仓库元数据，同一提交在不同机器/不同时刻结果会变；
        // 门禁只认代码问题，升级版本由人工决定。AGP 当前有意停在 alpha07。
        disable += "AndroidGradlePluginVersion"
        // local.properties 是机器本地的 SDK 路径（已被 gitignore），不属于可发布配置。
        disable += "PropertyEscape"
        // 只出 arm64 包是明确取舍（车机/手机都是 arm64），不是漏了 x86_64。
        disable += "ChromeOsAbiSupport"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

/*
 * Room schema 导出：`exportSchema = true` 后由 KSP 写到这里，发版前可 diff 迁移文件。
 */
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

/*
 * Baseline Profile：采集在设备上跑 Macrobenchmark，产物回写源码集后参与打包。
 *
 * - `automaticGenerationDuringBuild` 由 `-PbpAuto` 控制（默认关，原因见 [bpAutoGenerationEnabled]）。
 * - `saveInSrc = true`：结果写到 `app/src/<variant>/generated/baselineProfiles/baseline-prof.txt`，
 *   这样它会被当成普通源集资源打进 APK；只留在 `build/` 里等于没生成。
 * - `dexLayoutOptimization`：把启动热点方法排到 dex 前部，减少冷启动时的页缺页。
 *
 * ⚠️ 实测（插件 1.5.0 + AGP 9.6.0-alpha04）：插件只给 **release 变体**接线，
 * `:app:tasks` 里只有 `generateReleaseBaselineProfile` / `copyReleaseBaselineProfileIntoSrc`，
 * 没有 benchmark 变体的对应任务。所以 `assembleBenchmark` 不会触发采集，离线也就不会因此失败；
 * profile 属于 release 产物，benchmark 只负责测量。
 */
baselineProfile {
    automaticGenerationDuringBuild = bpAutoGenerationEnabled
    saveInSrc = true
    dexLayoutOptimization = true
}

detekt {
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    buildUponDefaultConfig = false
}

// detekt 的 classpath 会读 KSP 生成的 Room/Glance 符号，显式声明顺序依赖，
// 避免 Gradle 报 implicit dependency（detekt 插件尚未自动接线）。
tasks.configureEach {
    if (this is dev.detekt.gradle.Detekt && name == "detektDebug") {
        dependsOn("kspDebugKotlin")
        // E-01 观察：把 javac 产物（BuildConfig.class）补进 detekt 的 libraries 能消掉 13 个
        // “BuildConfig 无法解析”的编译器错误，但会让 detekt 2.0.0-alpha.7 的类型解析真正生效，
        // 其 UnreachableCode 规则随即把 `if (cond) return` / `?: throw` 之后的正常代码误报为
        // 不可达（实测 23 处误报 + 1 处误报 UnusedVariable，横跨 7 个既有文件），warningsAsErrors
        // 会直接打断门禁。故本轮回退，等 detekt 稳定版或规则修复后再接。
    }
}

dependencies {
    // 纯 Kotlin/JVM 模块：协议与统计逻辑（无 Android 依赖，可独立跑单测）
    implementation(project(":core"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)
    implementation(libs.glance.appwidget)
    // baseline profile 的运行时安装（API 28+ 由系统处理，24–27 与 Play 投递路径走它）
    implementation(libs.androidx.profileinstaller)
    // 数据页分段计时（TraceSectionMetric 依赖自定义 section 名）
    implementation(libs.androidx.tracing)

    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.room.testing)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.robolectric)
    // 布局级验证：用 Robolectric 跑 Compose UI 测试，直接断言网格在 360dp / 700dp 的列数与间距
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.compose.ui.test.manifest)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    // 生成器模块：Baseline Profile 插件从这里取"采集脚本"（:benchmark 是 com.android.test，不进包）
    baselineProfile(project(":benchmark"))
}
