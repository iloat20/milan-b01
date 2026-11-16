# MILAN 第一期：M0 登录门禁 + M1 基础/登录/首页 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 先验证零跑短信登录是否可行，再交付一个可安装的 MILAN Android App：短信登录、车辆列表、实时车况首页、离线快照与会话续期。

**Architecture:** 单模块 Android App（`com.milan.b01`），按 `app / core / data / ui` 分层；`core` 放协议、签名、加密、存储与领域模型，`data` 放仓库，`ui` 只依赖仓库接口。独立的 JVM 探针工程 `spike/auth-probe` 先验证短信登录与网关交换，验证通过后正式代码才依赖这些协议结论。Room 是车况的离线真源，OkHttp 负责签名与请求，手动 DI 通过 `AppContainer` 完成。

**Tech Stack:** Kotlin 2.0.21、Jetpack Compose（BOM 2024.12.01）、Material 3、Navigation Compose、OkHttp 4.12.0、kotlinx.serialization 1.7.3、Room 2.6.1（KSP 2.0.21-1.0.28）、DataStore 1.1.1、WorkManager 2.9.1、JUnit4、MockWebServer、Robolectric、kotlinx-coroutines-test。minSdk 26、compileSdk/targetSdk 35、JDK 17。

**Spec:** `docs/superpowers/specs/2026-11-16-milan-b01-app-design.md`

## 本计划范围

本期只实现规格中的 M0 与 M1：

- 包含：工程骨架、登录可行性探针、短信登录、网关凭证交换、Token 续期与单飞刷新、车辆列表与选择、车况拉取、Room 离线快照、首页五种状态、退出登录、基础“我的”页。
- 不包含：远程控制（M2）、数据看板（M3）、小组件/磁贴（M4）、真车 Release 签名（M5）。这些各自使用后续独立计划。
- 首页先展示车况与刷新；控制按钮、数据页在后续计划加入，避免本期出现“点了没反应”的半成品。

## 阶段门禁

**Tasks 1–5 是 M0 门禁。** 只有 Task 5 记录为 `GO` 时，才执行 Tasks 6–15。

- `GO`：按本计划继续 M1。
- `LIMITED`（只有会话导入可用）：停止本计划，改为“会话导入 + 只读车况 + 数据看板”的新计划；不实现短信登录。
- `NO-GO`：停止开发，向用户报告失败点（HTTP 状态、业务码、脱敏消息），不进入 M1。

M0 涉及用户本人的手机号与短信验证码。**探针必须由用户本人在交互终端运行**；执行代理只准备命令、检查脱敏输出，不读取、不记录、不转述手机号或验证码。

## Global Constraints

- 包名 `com.milan.b01`，应用名 `MILAN`；仅简体中文，`resourceConfigurations = ["zh-CN"]`。
- `minSdk 26`、`compileSdk 35`、`targetSdk 35`、JDK 17。
- 固定深色，不做主题切换。背景 `#0B0C0E`、卡片 `#15171A`、边框 `#262A30`、主文字 `#F5F7FA`、次文字 `#9AA3AF`、激活色 `#4C8DFF`、成功/充电 `#3DDC97`、告警 `#F5A524`、错误 `#FF5A5F`。
- 不复制参考仓库的源码、图片、图标、文案、主题资源；车图使用自绘中性侧影。
- Token、控车密码、手机号、VIN、位置只存本机；Token 与会话使用 Android Keystore AES-GCM 加密后写入 DataStore，不写明文 SharedPreferences。
- 日志与导出脱敏：手机号中间四位掩码、VIN 只保留后四位、位置默认不记录。Release 不输出请求体。
- 明文网络禁止：`android:usesCleartextTraffic="false"`。
- 控车 POST 绝不自动重试（M2 执行）；后台 Worker 不参与 Token 刷新（后续计划执行）。
- 每个 Task 先写失败测试，再实现，再跑测试，再提交；提交信息使用 `feat:` / `test:` / `docs:` 前缀。
- 所有协议常量集中在 `core/network/Protocol.kt`；所有车况信号 ID 集中在 `data/vehicle/SignalTable.kt`。
- 官方 RSA 公钥与官方 App 版本号不写入本计划或仓库：本机 `local.properties` 的 `protocol.rsaPublicKey`、`protocol.appVersion` 由用户在 M0 前填入，Gradle 通过 `BuildConfig` 注入；探针从 `spike/auth-probe/local.properties` 读取。缺失时构建可继续，但登录会明确报“缺少本机协议配置”。

## 文件结构

```text
.
├── .gitignore
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── local.properties                  # 本机 SDK 路径，gitignore
├── gradle/libs.versions.toml
├── gradlew / gradlew.bat / gradle/wrapper/
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── res/values/{strings,themes,colors}.xml
│       │   ├── res/drawable/ic_launcher_foreground.xml
│       │   ├── res/mipmap-anydpi-v26/ic_launcher.xml
│       │   └── java/com/milan/b01/
│       │       ├── app/
│       │       │   ├── MainActivity.kt          # 入口，装配 Compose
│       │       │   ├── MilanApp.kt              # Application，持有 AppContainer
│       │       │   ├── AppContainer.kt          # 手动 DI
│       │       │   └── MilanRoot.kt             # 登录态路由、首页/我的脚手架
│       │       ├── core/
│       │       │   ├── crypto/{Hex,OldSigner,PhoneCipher,GatewaySigner}.kt
│       │       │   ├── network/{Protocol,JsonExt,ApiClient}.kt
│       │       │   ├── network/dto/{AuthDtos,VehicleDtos,SignalDtos}.kt
│       │       │   ├── storage/{SecretStore,KeystoreSecretStore,MilanDatabase,VehicleEntity,StatusSnapshotEntity,VehicleDao,StatusDao}.kt
│       │       │   ├── model/{Vehicle,VehicleStatus,ApiError}.kt
│       │       │   └── util/{Clock,Redactor,Formatters}.kt
│       │       ├── data/
│       │       │   ├── auth/{Session,SessionStore,SessionManager,DeviceIdentity,SmDeviceIdProvider,AuthRepository}.kt
│       │       │   └── vehicle/{SignalTable,StatusMapper,RouteResolver,VehicleRepository,StatusRepository}.kt
│       │       └── ui/
│       │           ├── theme/{Color,Type,Shape,MilanTheme}.kt
│       │           ├── components/{StateView,BatteryRing,StatusCard,QuickAction,CarHero}.kt
│       │           ├── auth/{AuthUiState,AuthViewModel,AuthScreen}.kt
│       │           ├── home/{HomeUiState,HomeViewModel,HomeScreen}.kt
│       │           └── settings/SettingsScreen.kt
│       ├── test/java/com/milan/b01/...           # JVM 单测 + Robolectric
│       └── androidTest/java/com/milan/b01/...    # Keystore、Compose UI（需真机/模拟器）
└── spike/auth-probe/
    ├── settings.gradle.kts
    ├── build.gradle.kts
    ├── RESULT.md                     # M0 结论，只写脱敏信息
    └── src/{main,test}/kotlin/probe/{Protocol,OldSigner,PhoneCipher,DeviceIdentity,JsonRedactor,AuthProbe,GatewaySigner,GatewayAuth,Main,AuthProbeTest,GatewayAuthTest,OldSignerTest,PhoneCipherTest,JsonRedactorTest}.kt
```

---

### Task 1: 工程骨架与可安装的空 App

**Files:**
- Create: `.gitignore`
- Create: `settings.gradle.kts`
- Create: `build.gradle.kts`
- Create: `gradle.properties`
- Create: `local.properties`
- Create: `gradle/libs.versions.toml`
- Create: `app/build.gradle.kts`
- Create: `app/proguard-rules.pro`
- Create: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/res/values/strings.xml`
- Create: `app/src/main/res/values/themes.xml`
- Create: `app/src/main/res/values/colors.xml`
- Create: `app/src/main/res/drawable/ic_launcher_foreground.xml`
- Create: `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- Create: `app/src/main/java/com/milan/b01/ui/theme/MilanTheme.kt`
- Create: `app/src/main/java/com/milan/b01/app/MainActivity.kt`

**Interfaces:**
- Consumes: 无。
- Produces: 可执行 `./gradlew :app:assembleDebug`；`MilanTheme(content: @Composable () -> Unit)`；`MainActivity` 作为启动入口。

- [ ] **Step 1: 写 `.gitignore`**

```gitignore
.gradle/
build/
local.properties
.idea/
*.iml
.DS_Store
captures/
.externalNativeBuild/
.cxx/
spike/auth-probe/.gradle/
spike/auth-probe/build/
spike/auth-probe/local.properties
spike/auth-probe/.probe-session.json
spike/auth-probe/.probe-device.ids
```

- [ ] **Step 2: 写 Gradle 版本目录 `gradle/libs.versions.toml`**

```toml
[versions]
agp = "8.7.3"
kotlin = "2.0.21"
ksp = "2.0.21-1.0.28"
coreKtx = "1.15.0"
lifecycle = "2.8.7"
activityCompose = "1.9.3"
composeBom = "2024.12.01"
navigation = "2.8.5"
okhttp = "4.12.0"
serialization = "1.7.3"
coroutines = "1.9.0"
room = "2.6.1"
datastore = "1.1.1"
work = "2.9.1"
glance = "1.1.1"
biometric = "1.1.0"
junit = "4.13.2"
androidxJunit = "1.2.1"
espresso = "3.6.1"
testRunner = "1.6.2"
testCore = "1.6.1"
robolectric = "4.14.1"

[libraries]
androidx-core-ktx = { module = "androidx.core:core-ktx", version.ref = "coreKtx" }
androidx-lifecycle-runtime-ktx = { module = "androidx.lifecycle:lifecycle-runtime-ktx", version.ref = "lifecycle" }
androidx-lifecycle-viewmodel-compose = { module = "androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "lifecycle" }
androidx-lifecycle-runtime-compose = { module = "androidx.lifecycle:lifecycle-runtime-compose", version.ref = "lifecycle" }
androidx-activity-compose = { module = "androidx.activity:activity-compose", version.ref = "activityCompose" }
androidx-compose-bom = { module = "androidx.compose:compose-bom", version.ref = "composeBom" }
androidx-compose-ui = { module = "androidx.compose.ui:ui" }
androidx-compose-ui-graphics = { module = "androidx.compose.ui:ui-graphics" }
androidx-compose-ui-tooling-preview = { module = "androidx.compose.ui:ui-tooling-preview" }
androidx-compose-ui-tooling = { module = "androidx.compose.ui:ui-tooling" }
androidx-compose-material3 = { module = "androidx.compose.material3:material3" }
androidx-compose-ui-test-junit4 = { module = "androidx.compose.ui:ui-test-junit4" }
androidx-compose-ui-test-manifest = { module = "androidx.compose.ui:ui-test-manifest" }
androidx-navigation-compose = { module = "androidx.navigation:navigation-compose", version.ref = "navigation" }
okhttp = { module = "com.squareup.okhttp3:okhttp", version.ref = "okhttp" }
okhttp-mockwebserver = { module = "com.squareup.okhttp3:mockwebserver", version.ref = "okhttp" }
kotlinx-serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "serialization" }
kotlinx-coroutines-android = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-android", version.ref = "coroutines" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }
room-runtime = { module = "androidx.room:room-runtime", version.ref = "room" }
room-ktx = { module = "androidx.room:room-ktx", version.ref = "room" }
room-compiler = { module = "androidx.room:room-compiler", version.ref = "room" }
room-testing = { module = "androidx.room:room-testing", version.ref = "room" }
datastore-preferences = { module = "androidx.datastore:datastore-preferences", version.ref = "datastore" }
work-runtime-ktx = { module = "androidx.work:work-runtime-ktx", version.ref = "work" }
glance-appwidget = { module = "androidx.glance:glance-appwidget", version.ref = "glance" }
biometric = { module = "androidx.biometric:biometric", version.ref = "biometric" }
junit = { module = "junit:junit", version.ref = "junit" }
androidx-junit = { module = "androidx.test.ext:junit", version.ref = "androidxJunit" }
androidx-espresso-core = { module = "androidx.test.espresso:espresso-core", version.ref = "espresso" }
androidx-test-runner = { module = "androidx.test:runner", version.ref = "testRunner" }
androidx-test-core-ktx = { module = "androidx.test:core-ktx", version.ref = "testCore" }
robolectric = { module = "org.robolectric:robolectric", version.ref = "robolectric" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
```

- [ ] **Step 3: 写根构建文件**

`settings.gradle.kts`：

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "MILAN"
include(":app")
```

`build.gradle.kts`：

```kotlin
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
```

`gradle.properties`：

```properties
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
android.nonTransitiveRClass=true
kotlin.code.style=official
```

`local.properties`（本机文件，不提交；协议值在 M0 前由用户填入）：

```properties
sdk.dir=C:/tools/android-sdk
protocol.appVersion=
protocol.rsaPublicKey=
```

- [ ] **Step 4: 写 `app/build.gradle.kts` 与 `app/proguard-rules.pro`**

```kotlin
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun localProperty(key: String): String = localProperties.getProperty(key).orEmpty()

android {
    namespace = "com.milan.b01"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.milan.b01"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resourceConfigurations += "zh-rCN"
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
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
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

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)
    implementation(libs.glance.appwidget)
    implementation(libs.biometric)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.room.testing)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.robolectric)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
```

`app/proguard-rules.pro`：

```proguard
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keep class com.milan.b01.core.model.** { *; }
-keep class com.milan.b01.core.network.dto.** { *; }
```

- [ ] **Step 5: 写清单、资源与启动页**

`app/src/main/AndroidManifest.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

    <application
        android:allowBackup="false"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@mipmap/ic_launcher"
        android:supportsRtl="true"
        android:theme="@style/Theme.Milan"
        android:usesCleartextTraffic="false">

        <activity
            android:name=".app.MainActivity"
            android:exported="true"
            android:theme="@style/Theme.Milan">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
```

`app/src/main/res/values/strings.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">MILAN</string>
</resources>
```

`app/src/main/res/values/colors.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">#0B0C0E</color>
    <color name="milan_background">#0B0C0E</color>
</resources>
```

`app/src/main/res/values/themes.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.Milan" parent="android:style/Theme.Material.NoActionBar">
        <item name="android:fontFamily">sans</item>
        <item name="android:windowBackground">@color/milan_background</item>
        <item name="android:statusBarColor">@color/milan_background</item>
        <item name="android:navigationBarColor">@color/milan_background</item>
        <item name="android:windowLightStatusBar">false</item>
        <item name="android:windowLightNavigationBar">false</item>
    </style>
</resources>
```

`app/src/main/res/drawable/ic_launcher_foreground.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#4C8DFF"
        android:pathData="M30,74 L30,34 L40,34 L54,58 L68,34 L78,34 L78,74 L68,74 L68,50 L56,70 L52,70 L40,50 L40,74 Z" />
</vector>
```

`app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
```

- [ ] **Step 6: 写最小主题与入口**

`app/src/main/java/com/milan/b01/ui/theme/MilanTheme.kt`：

```kotlin
package com.milan.b01.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val MilanBackground = Color(0xFF0B0C0E)
val MilanSurface = Color(0xFF15171A)
val MilanBorder = Color(0xFF262A30)
val MilanPrimary = Color(0xFF4C8DFF)
val MilanSuccess = Color(0xFF3DDC97)
val MilanWarning = Color(0xFFF5A524)
val MilanError = Color(0xFFFF5A5F)
val MilanText = Color(0xFFF5F7FA)
val MilanSecondary = Color(0xFF9AA3AF)

private val MilanColors = darkColorScheme(
    primary = MilanPrimary,
    onPrimary = Color.White,
    background = MilanBackground,
    onBackground = MilanText,
    surface = MilanSurface,
    onSurface = MilanText,
    error = MilanError,
    onError = Color.White,
)

@Composable
fun MilanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = MilanColors, content = content)
}
```

`app/src/main/java/com/milan/b01/app/MainActivity.kt`：

```kotlin
package com.milan.b01.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MilanTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MilanBackground) {
                    Text("MILAN")
                }
            }
        }
    }
}
```

- [ ] **Step 7: 生成 Gradle Wrapper 并验证构建**

```bash
gradle wrapper --gradle-version 8.9 --distribution-type bin
./gradlew --version
./gradlew :app:assembleDebug --stacktrace
```

Expected: `BUILD SUCCESSFUL`，产物在 `app/build/outputs/apk/debug/app-debug.apk`。

- [ ] **Step 8: 提交**

```bash
git add .gitignore settings.gradle.kts build.gradle.kts gradle.properties gradle gradlew gradlew.bat app
git commit -m "feat: bootstrap MILAN Android skeleton"
```

---

### Task 2: M0 探针工程与签名/加密黄金向量

**Files:**
- Create: `spike/auth-probe/settings.gradle.kts`
- Create: `spike/auth-probe/build.gradle.kts`
- Create: `spike/auth-probe/src/main/kotlin/probe/Protocol.kt`
- Create: `spike/auth-probe/src/main/kotlin/probe/LocalProtocolConfig.kt`
- Create: `spike/auth-probe/src/main/kotlin/probe/OldSigner.kt`
- Create: `spike/auth-probe/src/main/kotlin/probe/PhoneCipher.kt`
- Test: `spike/auth-probe/src/test/kotlin/probe/OldSignerTest.kt`
- Test: `spike/auth-probe/src/test/kotlin/probe/PhoneCipherTest.kt`

**Interfaces:**
- Consumes: 无。
- Produces: `OldSigner.sign(Map<String,String>): String`（MD5 大写十六进制截取 `[8,24)`）；`OldSigner.md5Hex(String): String`；`PhoneCipher.encrypt(String, String): String`（RSA/ECB/PKCS1Padding + URL-Safe Base64 去填充）；`LocalProtocolConfig.appVersion/rsaPublicKey`；`Protocol` 路径与旧链路请求头。

- [ ] **Step 1: 写探针构建文件**

`spike/auth-probe/settings.gradle.kts`：

```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "auth-probe"
```

`spike/auth-probe/build.gradle.kts`：

```kotlin
plugins {
    kotlin("jvm") version "2.0.21"
    kotlin("plugin.serialization") version "2.0.21"
    application
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("probe.MainKt")
}
```

在本机创建 `spike/auth-probe/local.properties`（已被 `.gitignore` 排除，不提交）：

```properties
protocol.appVersion=
protocol.rsaPublicKey=
```

这两个值由用户在 M0 前从官方客户端/公开协议文档填入；计划与仓库中不保存官方常量。探针读取不到时会报“缺少 local.properties: protocol.appVersion”或“缺少 local.properties: protocol.rsaPublicKey”。

- [ ] **Step 2: 写失败测试**

`OldSignerTest.kt`：

```kotlin
package probe

import org.junit.Assert.assertEquals
import org.junit.Test

class OldSignerTest {
    @Test
    fun `md5 slice matches golden vector`() {
        val params = mapOf("a" to "1", "b" to "2", "c" to "")
        assertEquals("00155FF7297C6234", OldSigner.sign(params))
    }

    @Test
    fun `md5 hex is uppercase`() {
        assertEquals("4E139FF700155FF7297C623482B6564C", OldSigner.md5Hex("a1b2c"))
    }
}
```

`PhoneCipherTest.kt`：

```kotlin
package probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64

class PhoneCipherTest {
    private val publicKey: String = KeyPairGenerator.getInstance("RSA").run {
        initialize(1024)
        Base64.getEncoder().encodeToString(generateKeyPair().public.encoded)
    }

    @Test
    fun `rsa output is url safe and unpadded`() {
        val cipher = PhoneCipher.encrypt("13800138000", publicKey)
        assertTrue(cipher.matches(Regex("^[A-Za-z0-9_-]+$")))
        assertEquals(171, cipher.length)
    }

    @Test
    fun `pkcs1 padding produces different ciphertext`() {
        assertNotEquals(
            PhoneCipher.encrypt("13800138000", publicKey),
            PhoneCipher.encrypt("13800138000", publicKey),
        )
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

```bash
cd spike/auth-probe
../../gradlew test --stacktrace
```

Expected: 编译失败，提示 `OldSigner`、`PhoneCipher`、`Protocol` 未定义。

- [ ] **Step 4: 实现协议常量、签名与加密**

`Protocol.kt`：

```kotlin
package probe

object Protocol {
    const val APP_USER_HOST = "https://appuser.leapmotor.cn"
    const val GLOBAL_HOST = "https://app-gw-global-master.leapmotor.com"

    const val SMS_PATH = "/app-user/applogin/compliance/sendmessagecode"
    const val LOGIN_PATH = "/app-user/applogin/check_login_with_phone"
    const val GATEWAY_LOGIN_PATH = "/base/base-user/account/v1/login"
    const val VEHICLE_LIST_PATH = "/app/app-global-service/v1/vehicle/list"

    fun appUserHeaders(
        deviceId: String,
        appVersion: String = LocalProtocolConfig.appVersion,
    ): Map<String, String> = mapOf(
        "User-Agent" to "okhttp/4.9.3",
        "APPPlatform" to "Android",
        "APPVersion" to appVersion,
        "APPImei" to deviceId,
        "C-VERSIONS" to "APP",
        "XFX-CDN-VRS" to "v4",
    )
}
```

`LocalProtocolConfig.kt`：

```kotlin
package probe

import java.nio.file.Paths
import java.util.Properties

object LocalProtocolConfig {
    private val properties: Properties = Properties().apply {
        val file = Paths.get("local.properties").toFile()
        if (file.exists()) file.inputStream().use { load(it) }
    }

    val appVersion: String
        get() = properties.getProperty("protocol.appVersion")
            ?.takeIf(String::isNotBlank)
            ?: error("缺少 local.properties: protocol.appVersion")

    val rsaPublicKey: String
        get() = properties.getProperty("protocol.rsaPublicKey")
            ?.takeIf(String::isNotBlank)
            ?: error("缺少 local.properties: protocol.rsaPublicKey")
}
```

`OldSigner.kt`：

```kotlin
package probe

import java.security.MessageDigest

object OldSigner {
    fun sign(params: Map<String, String>): String =
        md5Hex(signBase(params)).substring(8, 24)

    fun signBase(params: Map<String, String>): String =
        params.toSortedMap().entries.joinToString("") { (key, value) -> key + value }

    fun md5Hex(value: String): String =
        MessageDigest.getInstance("MD5")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
}
```

`PhoneCipher.kt`：

```kotlin
package probe

import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

object PhoneCipher {
    fun encrypt(phone: String, publicKeyBase64: String): String {
        require(publicKeyBase64.isNotBlank()) { "缺少本机 RSA 公钥配置" }
        val keyBytes = Base64.getDecoder().decode(publicKeyBase64)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val encrypted = cipher.doFinal(phone.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(encrypted)
    }
}
```

- [ ] **Step 5: 运行测试确认通过**

```bash
cd spike/auth-probe
../../gradlew test --stacktrace
```

Expected: `BUILD SUCCESSFUL`，两个测试类全部通过。

- [ ] **Step 6: 提交**

```bash
git add spike/auth-probe
git commit -m "test: add auth spike signing and phone cipher vectors"
```

---

### Task 3: M0 短信发送与登录探针（含 smDeviceId 策略 1）

**Files:**
- Create: `spike/auth-probe/src/main/kotlin/probe/DeviceIdentity.kt`
- Create: `spike/auth-probe/src/main/kotlin/probe/JsonRedactor.kt`
- Create: `spike/auth-probe/src/main/kotlin/probe/AuthProbe.kt`
- Create: `spike/auth-probe/src/main/kotlin/probe/Main.kt`
- Test: `spike/auth-probe/src/test/kotlin/probe/AuthProbeTest.kt`
- Test: `spike/auth-probe/src/test/kotlin/probe/JsonRedactorTest.kt`

**Interfaces:**
- Consumes: `Protocol`、`PhoneCipher`、`OldSigner`。
- Produces: `AuthProbe.sendSms(phone, deviceId): ProbeEnvelope`；`AuthProbe.login(phoneCipher, smsCode, deviceId, smDeviceId): ProbeEnvelope`；`ProbeEnvelope(code, result, message, data: JsonElement?)`；本地 `.probe-device.ids` 与 `.probe-session.json`（均 gitignore）。

- [ ] **Step 1: 写失败测试**

`AuthProbeTest.kt`：

```kotlin
package probe

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthProbeTest {
    private lateinit var server: MockWebServer
    private lateinit var probe: AuthProbe

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        probe = AuthProbe(
            baseUrl = server.url("/").toString().trimEnd('/'),
            appVersion = "test-version",
            encryptPhone = { "cipher" },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `send sms puts rsa phone in query`() {
        server.enqueue(MockResponse().setBody("""{"code":0,"result":0,"message":"ok"}"""))
        probe.sendSms("13800138000", "d".repeat(32))

        val request = server.takeRequest()
        assertEquals(Protocol.SMS_PATH, request.requestUrl!!.encodedPath)
        val phoneNo = request.requestUrl!!.queryParameter("phoneNo")!!
        assertTrue(phoneNo.matches(Regex("^[A-Za-z0-9_-]+$")))
        assertEquals("Android", request.getHeader("APPPlatform"))
    }

    @Test
    fun `login sends smDeviceId and os`() {
        server.enqueue(MockResponse().setBody("""{"code":0,"result":0,"message":"ok"}"""))
        probe.login("cipher", "123456", "d".repeat(32), "s".repeat(32))

        val request = server.takeRequest()
        assertEquals(Protocol.LOGIN_PATH, request.requestUrl!!.encodedPath)
        assertEquals("123456", request.requestUrl!!.queryParameter("smsCode"))
        assertEquals("s".repeat(32), request.requestUrl!!.queryParameter("smDeviceId"))
        assertEquals("android", request.requestUrl!!.queryParameter("os"))
    }
}
```

`JsonRedactorTest.kt`：

```kotlin
package probe

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class JsonRedactorTest {
    @Test
    fun `redacts sensitive values but keeps field names`() {
        val input = Json.parseToJsonElement(
            """{"token":"abc","phone":"13800138000","vin":"L123456789","nested":{"refreshToken":"r"}}"""
        ).jsonObject

        val redacted = redact(input) as JsonObject
        assertEquals("***", redacted["token"]!!.toString().trim('"'))
        assertEquals("***", redacted["phone"]!!.toString().trim('"'))
        assertEquals("***", redacted["vin"]!!.toString().trim('"'))
        assertEquals(
            "***",
            redacted["nested"]!!.jsonObject["refreshToken"]!!.toString().trim('"'),
        )
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
cd spike/auth-probe
../../gradlew test --stacktrace
```

Expected: 编译失败，提示 `AuthProbe`、`redact`、`DeviceIdentity` 未定义。

- [ ] **Step 3: 实现设备身份与脱敏**

`DeviceIdentity.kt`：

```kotlin
package probe

import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom

data class ProbeIdentity(val deviceId: String, val smDeviceId: String)

object DeviceIdentity {
    fun loadOrCreate(dir: Path): ProbeIdentity {
        val file = dir.resolve(".probe-device.ids")
        if (Files.exists(file)) {
            val lines = Files.readAllLines(file).map(String::trim).filter(String::isNotEmpty)
            if (lines.size >= 2 && lines[0].matches(HEX_32) && lines[1].matches(HEX_32)) {
                return ProbeIdentity(lines[0], lines[1])
            }
        }
        val created = ProbeIdentity(randomHex32(), randomHex32())
        Files.write(file, listOf(created.deviceId, created.smDeviceId))
        return created
    }

    private fun randomHex32(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private val HEX_32 = Regex("^[0-9a-f]{32}$")
}
```

`JsonRedactor.kt`：

```kotlin
package probe

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val sensitiveKeys = listOf(
    "token", "phone", "mobile", "vin", "account", "security", "password", "oppwd", "device",
)

fun redact(element: JsonElement): JsonElement = when (element) {
    is JsonObject -> JsonObject(
        element.mapValues { (key, value) ->
            if (sensitiveKeys.any { key.contains(it, ignoreCase = true) }) {
                JsonPrimitive("***")
            } else {
                redact(value)
            }
        }
    )
    is JsonArray -> JsonArray(element.map(::redact))
    else -> element
}
```

- [ ] **Step 4: 实现短信与登录探针**

`AuthProbe.kt`：

```kotlin
package probe

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class ProbeEnvelope(
    val code: Int? = null,
    val result: Int? = null,
    val message: String? = null,
    val data: JsonElement? = null,
)

class AuthProbe(
    private val baseUrl: String = Protocol.APP_USER_HOST,
    private val appVersion: String = LocalProtocolConfig.appVersion,
    private val encryptPhone: (String) -> String = {
        PhoneCipher.encrypt(it, LocalProtocolConfig.rsaPublicKey)
    },
    private val client: OkHttpClient = OkHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) {
    fun sendSms(phone: String, deviceId: String): ProbeEnvelope {
        val url = "$baseUrl${Protocol.SMS_PATH}".toHttpUrl().newBuilder()
            .addQueryParameter("phoneNo", encryptPhone(phone))
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .headers(Protocol.appUserHeaders(deviceId, appVersion).toHeaders())
            .build()
        return execute(request)
    }

    fun login(
        phoneCipher: String,
        smsCode: String,
        deviceId: String,
        smDeviceId: String,
    ): ProbeEnvelope {
        val url = "$baseUrl${Protocol.LOGIN_PATH}".toHttpUrl().newBuilder()
            .addQueryParameter("phoneNoCiphertext", phoneCipher)
            .addQueryParameter("smsCode", smsCode)
            .addQueryParameter("deviceID", deviceId)
            .addQueryParameter("smDeviceId", smDeviceId)
            .addQueryParameter("os", "android")
            .addQueryParameter("pageUrl", "")
            .build()
        val request = Request.Builder()
            .url(url)
            .post("".toRequestBody(null))
            .headers(Protocol.appUserHeaders(deviceId, appVersion).toHeaders())
            .build()
        return execute(request)
    }

    private fun execute(request: Request): ProbeEnvelope {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) {
                error("HTTP ${response.code}: empty body")
            }
            val envelope = json.decodeFromString<ProbeEnvelope>(body)
            return envelope.copy(message = envelope.message ?: "HTTP ${response.code}")
        }
    }
}
```

- [ ] **Step 5: 实现交互式入口（保存会话，不打印敏感值）**

`Main.kt`：

```kotlin
package probe

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

@Serializable
data class ProbeSession(
    val oldToken: String,
    val refreshToken: String,
    val accountId: String,
    val deviceId: String,
    val smDeviceId: String,
)

internal val probeJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    isLenient = true
}

fun main() {
    val dir = Paths.get(".")
    val identity = DeviceIdentity.loadOrCreate(dir)
    val sessionFile = dir.resolve(".probe-session.json")
    loginFlow(identity, sessionFile)
    println("下一步：Task 4 运行网关交换与车辆列表探针。")
}

private fun loginFlow(identity: ProbeIdentity, sessionFile: Path): ProbeSession {
    print("手机号: ")
    val phone = readLine()?.trim().orEmpty()
    require(phone.matches(Regex("^1\\d{10}$"))) { "手机号格式不正确" }

    val probe = AuthProbe()
    val sms = probe.sendSms(phone, identity.deviceId)
    println("发送验证码: code=${sms.code} result=${sms.result} message=${sms.message}")
    println("响应字段（值已脱敏）:")
    println(probeJson.encodeToString(JsonElement.serializer(), redact(sms.data ?: JsonNull)))

    print("短信验证码: ")
    val code = readLine()?.trim().orEmpty()
    require(code.matches(Regex("^\\d{4,8}$"))) { "验证码格式不正确" }

    val phoneCipher = PhoneCipher.encrypt(phone, LocalProtocolConfig.rsaPublicKey)
    val login = probe.login(phoneCipher, code, identity.deviceId, identity.smDeviceId)
    println("登录: code=${login.code} result=${login.result} message=${login.message}")
    println("响应字段（值已脱敏）:")
    println(probeJson.encodeToString(JsonElement.serializer(), redact(login.data ?: JsonNull)))

    val token = extractString(login.data, "token", "accessToken", "access_token")
    if (token == null) {
        System.err.println("登录响应没有 token；根据上方字段名调整提取键后重试，禁止继续。")
        kotlin.system.exitProcess(2)
    }

    val session = ProbeSession(
        oldToken = token,
        refreshToken = extractString(login.data, "refreshToken", "refresh_token").orEmpty(),
        accountId = extractString(login.data, "accountId", "account_id", "userId", "uid").orEmpty(),
        deviceId = identity.deviceId,
        smDeviceId = identity.smDeviceId,
    )
    Files.writeString(sessionFile, probeJson.encodeToString(session))
    println("旧 Token 已保存到 .probe-session.json（gitignore，不打印）。")
    return session
}

internal fun extractString(data: JsonElement?, vararg keys: String): String? {
    if (data is JsonPrimitive) return data.contentOrNull
    val obj = data as? JsonObject ?: return null
    return keys.firstNotNullOfOrNull { key ->
        (obj[key] as? JsonPrimitive)?.contentOrNull
    }
}
```

- [ ] **Step 6: 运行测试确认通过**

```bash
cd spike/auth-probe
../../gradlew test --stacktrace
```

Expected: `BUILD SUCCESSFUL`，`AuthProbeTest` 与 `JsonRedactorTest` 通过。

- [ ] **Step 7: 用户本人运行短信登录探针**

由用户在自己的终端执行：

```bash
cd spike/auth-probe
../../gradlew run
```

按提示输入本人手机号与收到的验证码。执行代理只检查输出中的 `code/result/message` 与脱敏字段名，不记录手机号、验证码、Token。若登录返回风控/验证码错误，停止，进入 Task 5 的策略决策。

- [ ] **Step 8: 提交（不包含 `.probe-session.json` 与 `.probe-device.ids`）**

```bash
git status --short
git add spike/auth-probe/src
git commit -m "feat: add SMS login probe with redacted diagnostics"
```

---

### Task 4: M0 网关交换与车辆列表探针

**Files:**
- Create: `spike/auth-probe/src/main/kotlin/probe/GatewaySigner.kt`
- Create: `spike/auth-probe/src/main/kotlin/probe/GatewayAuth.kt`
- Modify: `spike/auth-probe/src/main/kotlin/probe/Protocol.kt`（追加网关路径）
- Modify: `spike/auth-probe/src/main/kotlin/probe/Main.kt`（替换为完整网关入口）
- Test: `spike/auth-probe/src/test/kotlin/probe/GatewayAuthTest.kt`
- Test: `spike/auth-probe/src/test/kotlin/probe/GatewaySignerTest.kt`

**Interfaces:**
- Consumes: `ProbeSession`、`redact`、`extractString`、`probeJson`。
- Produces: `GatewaySigner.deriveSignKey(accessToken, r2, r3): ByteArray`；`GatewaySigner.headers(...)`；`GatewayAuth.exchange(phone, oldToken, deviceId): ProbeEnvelope`；`GatewayAuth.listVehicles(accessToken, signKey, deviceId): ProbeEnvelope`；`parseGatewaySession(data): GatewayProbeSession?`；`summarizeVehicles(data): List<String>`（只在探针内使用）。

- [ ] **Step 1: 追加协议常量**

在 `Protocol.kt` 的 `VEHICLE_LIST_PATH` 下方追加：

```kotlin
    const val GATEWAY_REFRESH_PATH = "/base/base-user/token/v1/refresh"
```

- [ ] **Step 2: 写失败测试**

`GatewayAuthTest.kt`：

```kotlin
package probe

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class GatewayAuthTest {
    private lateinit var server: MockWebServer
    private lateinit var gateway: GatewayAuth

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        gateway = GatewayAuth(
            baseUrl = server.url("/").toString().trimEnd('/'),
            appVersion = "test-version",
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `exchange sends signed json without token`() {
        server.enqueue(MockResponse().setBody("""{"code":0,"result":0,"data":{}}"""))
        gateway.exchange("13800138000", "old-token", "d".repeat(32))

        val request = server.takeRequest()
        assertEquals(Protocol.GATEWAY_LOGIN_PATH, request.requestUrl!!.encodedPath)
        assertTrue(request.body.readUtf8().contains("\"identifier\":\"13800138000\""))
        assertEquals(64, request.getHeader("sign")!!.length)
        assertNull(request.getHeader("token"))
    }

    @Test
    fun `list vehicles sends token and hmac signature`() {
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"result":0,"data":[{"vin":"L1234567890123456","carType":"B01","vehicleName":"我的 B01"}]}"""
            )
        )
        val key = ByteArray(8) { it.toByte() }
        gateway.listVehicles("jwt-token", key, "d".repeat(32))

        val request = server.takeRequest()
        assertEquals(Protocol.VEHICLE_LIST_PATH, request.requestUrl!!.encodedPath)
        assertEquals("jwt-token", request.getHeader("token"))
        assertEquals(64, request.getHeader("sign")!!.length)
        assertEquals("zh-CN", request.getHeader("acceptLanguage"))
    }

    @Test
    fun `parse gateway session derives sign key`() {
        val tail = ByteArray(8) { it.toByte() }
        val jwtTail = Base64.getUrlEncoder().withoutPadding().encodeToString(tail)
        val jwt = "e30.${Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(0))}.$jwtTail"
        val r2 = Base64.getEncoder().encodeToString(ByteArray(8) { (it * 2).toByte() })
        val r3 = Base64.getEncoder().encodeToString(ByteArray(8) { (it * 3).toByte() })
        val data = probeJson.parseToJsonElement(
            """{"accessToken":"$jwt","refreshToken":"r","signParam":{"r2":"$r2","r3":"$r3"}}"""
        )

        val session = parseGatewaySession(data)
        assertNotNull(session)
        assertEquals("r", session!!.refreshToken)
        assertEquals(8, Base64.getDecoder().decode(session.signKey).size)
    }
}
```

`GatewaySignerTest.kt`：

```kotlin
package probe

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

class GatewaySignerTest {
    @Test
    fun `hmac matches golden vector`() {
        assertEquals(
            "6df93054bbd23ca335fd35a085e35c00de04792ca0e21a946906a02a8236bcf3",
            GatewaySigner.hmacSha256Hex("secret".toByteArray(), "a1b2c"),
        )
    }

    @Test
    fun `sha256 matches golden vector`() {
        assertEquals(
            "e7489f5af82950b53d050cfa2e7f3b5e1c157b261576ebce9fd42f26dff0fc67",
            GatewaySigner.sha256Hex("a1b2c"),
        )
    }

    @Test
    fun `sign key xors jwt tail and sign params`() {
        val tail = ByteArray(8) { it.toByte() }
        val jwt = "e30.${Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(0))}." +
            Base64.getUrlEncoder().withoutPadding().encodeToString(tail)
        val r2 = Base64.getEncoder().encodeToString(ByteArray(8) { (it * 2).toByte() })
        val r3 = Base64.getEncoder().encodeToString(ByteArray(8) { (it * 3).toByte() })

        val key = GatewaySigner.deriveSignKey(jwt, r2, r3)
        val expected = ByteArray(8) { i -> (i xor (i * 2) xor (i * 3)).toByte() }
        assertArrayEquals(expected, key)
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

```bash
cd spike/auth-probe
../../gradlew test --stacktrace
```

Expected: 编译失败，提示 `GatewaySigner`、`GatewayAuth`、`parseGatewaySession` 未定义。

- [ ] **Step 4: 实现网关签名**

`GatewaySigner.kt`：

```kotlin
package probe

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object GatewaySigner {
    fun deriveSignKey(accessToken: String, r2: String, r3: String): ByteArray {
        val tail = decodeBase64Any(
            accessToken.split('.').getOrNull(2) ?: error("accessToken 不是 JWT")
        )
        val a = decodeBase64Any(r2)
        val b = decodeBase64Any(r3)
        val size = minOf(tail.size, a.size, b.size)
        return ByteArray(size) { index ->
            (tail[index].toInt() xor a[index].toInt() xor b[index].toInt()).toByte()
        }
    }

    fun signBase(params: Map<String, String>): String =
        params.toSortedMap().entries.joinToString("") { (key, value) -> key + value }

    fun sha256Hex(base: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(base.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun hmacSha256Hex(key: ByteArray, base: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(base.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun headers(
        deviceId: String,
        accessToken: String?,
        signKey: ByteArray?,
        businessParams: Map<String, String>,
        appVersion: String,
    ): Map<String, String> {
        val nonce = (10_000_000..99_999_999).random().toString()
        val timestamp = System.currentTimeMillis().toString()
        val fixed = linkedMapOf(
            "acceptLanguage" to "zh-CN",
            "channel" to "1",
            "deviceId" to deviceId,
            "deviceType" to "android",
            "nonce" to nonce,
            "source" to "leapmotor",
            "timestamp" to timestamp,
            "version" to appVersion,
        )
        val signBase = signBase(fixed + businessParams)
        val sign = if (accessToken != null && signKey != null) {
            hmacSha256Hex(signKey, signBase)
        } else {
            sha256Hex(signBase)
        }
        return fixed + mapOf(
            "sign" to sign,
            "x-api-signature-version" to "2.0",
        ) + if (accessToken != null) mapOf("token" to accessToken) else emptyMap()
    }

    private fun decodeBase64Any(value: String): ByteArray =
        runCatching { Base64.getUrlDecoder().decode(value) }
            .getOrElse { Base64.getDecoder().decode(value) }
}
```

- [ ] **Step 5: 实现网关交换与车辆列表**

`GatewayAuth.kt`：

```kotlin
package probe

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private val jsonMediaType = "application/json".toMediaType()

data class GatewayProbeSession(
    val accessToken: String,
    val refreshToken: String,
    val signKey: ByteArray,
)

class GatewayAuth(
    private val baseUrl: String = Protocol.GLOBAL_HOST,
    private val appVersion: String = LocalProtocolConfig.appVersion,
    private val client: OkHttpClient = OkHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) {
    fun exchange(phone: String, oldToken: String, deviceId: String): ProbeEnvelope {
        val business = linkedMapOf(
            "identifier" to phone,
            "identifierType" to "1",
            "security" to oldToken,
        )
        val body = """
            {"identifier":"$phone","identifierType":"1","security":${quote(oldToken)}}
        """.trimIndent()
        val headers = GatewaySigner.headers(
            deviceId = deviceId,
            accessToken = null,
            signKey = null,
            businessParams = business,
            appVersion = appVersion,
        )
        val request = Request.Builder()
            .url("$baseUrl${Protocol.GATEWAY_LOGIN_PATH}")
            .post(body.toRequestBody(jsonMediaType))
            .headers(headers.toHeaders())
            .build()
        return execute(request)
    }

    fun listVehicles(accessToken: String, signKey: ByteArray, deviceId: String): ProbeEnvelope {
        val headers = GatewaySigner.headers(
            deviceId = deviceId,
            accessToken = accessToken,
            signKey = signKey,
            businessParams = emptyMap(),
            appVersion = appVersion,
        )
        val request = Request.Builder()
            .url("$baseUrl${Protocol.VEHICLE_LIST_PATH}".toHttpUrl())
            .get()
            .headers(headers.toHeaders())
            .build()
        return execute(request)
    }

    private fun execute(request: Request): ProbeEnvelope {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            require(body.isNotBlank()) { "HTTP ${response.code}: empty body" }
            val envelope = json.decodeFromString<ProbeEnvelope>(body)
            return envelope.copy(message = envelope.message ?: "HTTP ${response.code}")
        }
    }

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

fun parseGatewaySession(data: JsonElement?): GatewayProbeSession? {
    val obj = data as? JsonObject ?: return null
    val accessToken = (obj["accessToken"] ?: obj["token"] ?: obj["access_token"])
        .asStringOrNull() ?: return null
    val refreshToken = (obj["refreshToken"] ?: obj["refresh_token"]).asStringOrNull().orEmpty()
    val signParam = obj["signParam"] as? JsonObject
    val r2 = (signParam?.get("r2") ?: obj["r2"]).asStringOrNull() ?: return null
    val r3 = (signParam?.get("r3") ?: obj["r3"]).asStringOrNull() ?: return null
    val signKey = GatewaySigner.deriveSignKey(accessToken, r2, r3)
    return GatewayProbeSession(accessToken, refreshToken, signKey)
}

private fun JsonElement?.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.contentOrNull
```

> 说明：`exchange` 的 JSON 用字符串拼接是为了不引入额外的序列化依赖；`quote` 处理了引号与反斜杠。生产代码使用 `buildJsonObject`，见 Task 7。

- [ ] **Step 6: 替换 `Main.kt` 为完整网关入口**

`Main.kt`（完整替换；保留 Task 3 的登录流程并追加网关流程）：

```kotlin
package probe

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

@Serializable
data class ProbeSession(
    val oldToken: String,
    val refreshToken: String,
    val accountId: String,
    val deviceId: String,
    val smDeviceId: String,
)

internal val probeJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    isLenient = true
}

fun main(args: Array<String>) {
    val dir = Paths.get(".")
    val identity = DeviceIdentity.loadOrCreate(dir)
    val sessionFile = dir.resolve(".probe-session.json")

    val session = if (args.contains("--use-session")) {
        require(Files.exists(sessionFile)) { "缺少 .probe-session.json" }
        probeJson.decodeFromString<ProbeSession>(Files.readString(sessionFile))
    } else {
        loginFlow(identity, sessionFile)
    }

    print("手机号（仅本次网关交换使用，不写入文件）: ")
    val phone = readLine()?.trim().orEmpty()
    require(phone.matches(Regex("^1\\d{10}$"))) { "手机号格式不正确" }

    gatewayFlow(phone, session)
}

private fun loginFlow(identity: ProbeIdentity, sessionFile: Path): ProbeSession {
    print("手机号: ")
    val phone = readLine()?.trim().orEmpty()
    require(phone.matches(Regex("^1\\d{10}$"))) { "手机号格式不正确" }

    val probe = AuthProbe()
    val sms = probe.sendSms(phone, identity.deviceId)
    println("发送验证码: code=${sms.code} result=${sms.result} message=${sms.message}")
    println("响应字段（值已脱敏）:")
    println(probeJson.encodeToString(JsonElement.serializer(), redact(sms.data ?: JsonNull)))

    print("短信验证码: ")
    val code = readLine()?.trim().orEmpty()
    require(code.matches(Regex("^\\d{4,8}$"))) { "验证码格式不正确" }

    val phoneCipher = PhoneCipher.encrypt(phone, LocalProtocolConfig.rsaPublicKey)
    val login = probe.login(phoneCipher, code, identity.deviceId, identity.smDeviceId)
    println("登录: code=${login.code} result=${login.result} message=${login.message}")
    println("响应字段（值已脱敏）:")
    println(probeJson.encodeToString(JsonElement.serializer(), redact(login.data ?: JsonNull)))

    val token = extractString(login.data, "token", "accessToken", "access_token")
    if (token == null) {
        System.err.println("登录响应没有 token；根据上方字段名调整提取键后重试，禁止继续。")
        kotlin.system.exitProcess(2)
    }

    val session = ProbeSession(
        oldToken = token,
        refreshToken = extractString(login.data, "refreshToken", "refresh_token").orEmpty(),
        accountId = extractString(login.data, "accountId", "account_id", "userId", "uid").orEmpty(),
        deviceId = identity.deviceId,
        smDeviceId = identity.smDeviceId,
    )
    Files.writeString(sessionFile, probeJson.encodeToString(session))
    println("旧 Token 已保存到 .probe-session.json（gitignore，不打印）。")
    return session
}

private fun gatewayFlow(phone: String, session: ProbeSession) {
    val gateway = GatewayAuth()
    val exchange = gateway.exchange(phone, session.oldToken, session.deviceId)
    println("网关交换: code=${exchange.code} result=${exchange.result} message=${exchange.message}")
    println("响应字段（值已脱敏）:")
    println(probeJson.encodeToString(JsonElement.serializer(), redact(exchange.data ?: JsonNull)))

    val gatewaySession = parseGatewaySession(exchange.data)
    if (gatewaySession == null) {
        System.err.println("网关响应缺少 accessToken / signParam；禁止继续。")
        kotlin.system.exitProcess(3)
    }

    val vehicles = gateway.listVehicles(
        gatewaySession.accessToken,
        gatewaySession.signKey,
        session.deviceId,
    )
    println("车辆列表: code=${vehicles.code} result=${vehicles.result} message=${vehicles.message}")
    println("响应字段（值已脱敏）:")
    println(probeJson.encodeToString(JsonElement.serializer(), redact(vehicles.data ?: JsonNull)))
    println("车辆摘要:")
    summarizeVehicles(vehicles.data).forEach { println("  $it") }
    println("M0 探针完成。把上面的 code/result/message、车辆数量与 carType 填入 RESULT.md。")
}

internal fun extractString(data: JsonElement?, vararg keys: String): String? {
    if (data is JsonPrimitive) return data.contentOrNull
    val obj = data as? JsonObject ?: return null
    return keys.firstNotNullOfOrNull { key ->
        (obj[key] as? JsonPrimitive)?.contentOrNull
    }
}

internal fun summarizeVehicles(data: JsonElement?): List<String> {
    val array = when (data) {
        is JsonArray -> data
        is JsonObject -> (
            data["list"] ?: data["vehicles"] ?: data["records"]
            ) as? JsonArray ?: JsonArray(emptyList())
        else -> JsonArray(emptyList())
    }
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val vin = extractString(obj, "vin").orEmpty()
        val carType = extractString(obj, "carType", "vehicleType").orEmpty()
        val name = extractString(obj, "vehicleName", "name").orEmpty()
        "carType=$carType name=$name vin=****${vin.takeLast(4)}"
    }
}
```

> `gatewaySession.signKey` 是 `ByteArray`，直接传给 `listVehicles`；后者不再做 Base64 转换。

- [ ] **Step 7: 运行测试确认通过**

```bash
cd spike/auth-probe
../../gradlew test --stacktrace
```

Expected: `BUILD SUCCESSFUL`，`GatewaySignerTest` 与 `GatewayAuthTest` 通过。

- [ ] **Step 8: 用户本人运行网关与车辆列表探针**

```bash
cd spike/auth-probe
../../gradlew run
```

若已有 `.probe-session.json` 且只想验证网关，可使用：

```bash
../../gradlew run --args="--use-session"
```

Expected: 网关交换 `code=0`，车辆列表能看到 `carType=B01`，VIN 只显示后四位。记录脱敏结果到 Task 5 的 `RESULT.md`。

- [ ] **Step 9: 提交**

```bash
git add spike/auth-probe/src spike/auth-probe/build.gradle.kts
git commit -m "feat: add gateway exchange and vehicle list probe"
```

---

### Task 5: M0 结论与 go/no-go 门禁

**Files:**
- Create: `spike/auth-probe/RESULT.md`

**Interfaces:**
- Consumes: Task 3/4 的脱敏输出。
- Produces: `RESULT.md` 中的 `GO` / `LIMITED` / `NO-GO` 结论；后续 Tasks 6–15 只允许在 `GO` 下执行。

- [ ] **Step 1: 写结论模板并填入实跑结果**

`spike/auth-probe/RESULT.md`：

```markdown
# M0 Login Feasibility Result

- Date: 2026-11-16
- Strategy: 1 / 2 / 3
- SMS send: HTTP ___ / code ___ / result ___ / message ___
- Login: HTTP ___ / code ___ / result ___ / message ___
- Gateway exchange: HTTP ___ / code ___ / result ___ / message ___
- Vehicle list: ___ 辆 / carType ___ / VIN 后四位 ___
- Decision: GO / LIMITED / NO-GO

## 脱敏字段名

- 旧 Token 字段:
- refreshToken 字段:
- accountId 字段:
- signParam 字段:
- 车辆列表容器（数组 / list / vehicles / records）:

## 备注

- 风控或验证码情况：
- 车辆休眠或接口限流情况：
- 需要调整的常量（只写字段名与 ID，不写 Token/手机号/VIN）：
```

只允许写入脱敏信息：不得写入手机号、验证码、Token、完整 VIN、坐标、请求体原文。

- [ ] **Step 2: 判断门禁**

- 所有链路 `code=0` 且车辆列表可见 B01：`Decision: GO`。
- 短信登录失败，但通过官方 App 导入的一次性 Token 能拉到车辆列表：`Decision: LIMITED`。
- 连车辆列表都无法拉取：`Decision: NO-GO`。

- [ ] **Step 3: 提交并报告**

```bash
git add spike/auth-probe/RESULT.md
git commit -m "docs: record M0 login feasibility result"
```

向用户报告：结论、失败所处阶段、下一步。若结论不是 `GO`，**停止**，不要执行 Tasks 6–15。

---

### Task 6: 领域模型、协议常量、签名与脱敏

**Files:**
- Create: `app/src/main/java/com/milan/b01/core/model/Vehicle.kt`
- Create: `app/src/main/java/com/milan/b01/core/model/VehicleStatus.kt`
- Create: `app/src/main/java/com/milan/b01/core/model/ApiError.kt`
- Create: `app/src/main/java/com/milan/b01/core/network/Protocol.kt`
- Create: `app/src/main/java/com/milan/b01/core/crypto/Hex.kt`
- Create: `app/src/main/java/com/milan/b01/core/crypto/OldSigner.kt`
- Create: `app/src/main/java/com/milan/b01/core/crypto/PhoneCipher.kt`
- Create: `app/src/main/java/com/milan/b01/core/crypto/GatewaySigner.kt`
- Create: `app/src/main/java/com/milan/b01/core/util/Clock.kt`
- Create: `app/src/main/java/com/milan/b01/core/util/Redactor.kt`
- Test: `app/src/test/java/com/milan/b01/core/crypto/OldSignerTest.kt`
- Test: `app/src/test/java/com/milan/b01/core/crypto/PhoneCipherTest.kt`
- Test: `app/src/test/java/com/milan/b01/core/crypto/GatewaySignerTest.kt`
- Test: `app/src/test/java/com/milan/b01/core/util/RedactorTest.kt`

**Interfaces:**
- Consumes: 无（只依赖 JDK 加密 API）。
- Produces:
  - `Vehicle(vin, carType, name, licensePlate, isOwner, capabilities)`
  - `VehicleStatus(vin, capturedAt, soc, rangeKm, odometerKm, insideTempC, outsideTempC, locked, gear, chargeState, chargePowerKw, chargeRemainMinutes, tirePressuresBar, latitude, longitude, raw)`
  - `ChargeState { IDLE, CHARGING, FINISHED, FAULT, SCHEDULED, PAUSED, UNKNOWN }`
  - `ApiError`、`ApiException(kind, httpStatus, businessCode, message)`
  - `OldSigner.sign/md5Hex`、`PhoneCipher.encrypt`、`GatewaySigner.deriveSignKey/signBase/sha256Hex/hmacSha256Hex/headers`
  - `Clock.nowMs()`、`RealClock`
  - `Redactor.maskPhone/maskVin`

- [ ] **Step 1: 写失败测试**

`OldSignerTest.kt`：

```kotlin
package com.milan.b01.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Test

class OldSignerTest {
    @Test
    fun `md5 slice matches golden vector`() {
        assertEquals(
            "00155FF7297C6234",
            OldSigner.sign(mapOf("a" to "1", "b" to "2", "c" to "")),
        )
    }

    @Test
    fun `md5 hex is uppercase`() {
        assertEquals("4E139FF700155FF7297C623482B6564C", OldSigner.md5Hex("a1b2c"))
    }
}
```

`PhoneCipherTest.kt`：

```kotlin
package com.milan.b01.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64

class PhoneCipherTest {
    private val publicKey: String = KeyPairGenerator.getInstance("RSA").run {
        initialize(1024)
        Base64.getEncoder().encodeToString(generateKeyPair().public.encoded)
    }

    @Test
    fun `rsa output is url safe unpadded 171 chars`() {
        val cipher = PhoneCipher.encrypt("13800138000", publicKey)
        assertTrue(cipher.matches(Regex("^[A-Za-z0-9_-]+$")))
        assertEquals(171, cipher.length)
    }

    @Test
    fun `pkcs1 padding is randomized`() {
        assertNotEquals(
            PhoneCipher.encrypt("13800138000", publicKey),
            PhoneCipher.encrypt("13800138000", publicKey),
        )
    }
}
```

`GatewaySignerTest.kt`：

```kotlin
package com.milan.b01.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

class GatewaySignerTest {
    @Test
    fun `hmac matches golden vector`() {
        assertEquals(
            "6df93054bbd23ca335fd35a085e35c00de04792ca0e21a946906a02a8236bcf3",
            GatewaySigner.hmacSha256Hex("secret".toByteArray(), "a1b2c"),
        )
    }

    @Test
    fun `sha256 matches golden vector`() {
        assertEquals(
            "e7489f5af82950b53d050cfa2e7f3b5e1c157b261576ebce9fd42f26dff0fc67",
            GatewaySigner.sha256Hex("a1b2c"),
        )
    }

    @Test
    fun `sign key xors jwt tail and sign params`() {
        val tail = ByteArray(8) { it.toByte() }
        val jwt = "e30.${Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(0))}." +
            Base64.getUrlEncoder().withoutPadding().encodeToString(tail)
        val r2 = Base64.getEncoder().encodeToString(ByteArray(8) { (it * 2).toByte() })
        val r3 = Base64.getEncoder().encodeToString(ByteArray(8) { (it * 3).toByte() })

        val key = GatewaySigner.deriveSignKey(jwt, r2, r3)
        assertArrayEquals(ByteArray(8) { i -> (i xor (i * 2) xor (i * 3)).toByte() }, key)
    }
}
```

`RedactorTest.kt`：

```kotlin
package com.milan.b01.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class RedactorTest {
    @Test
    fun `masks phone middle four`() {
        assertEquals("138****8000", Redactor.maskPhone("13800138000"))
    }

    @Test
    fun `keeps only last four vin chars`() {
        assertEquals("****3456", Redactor.maskVin("L1234567890123456"))
    }

    @Test
    fun `masks short values entirely`() {
        assertEquals("***", Redactor.maskPhone("123"))
        assertEquals("***", Redactor.maskVin("12"))
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.milan.b01.core.crypto.OldSignerTest" \
  --tests "com.milan.b01.core.crypto.PhoneCipherTest" \
  --tests "com.milan.b01.core.crypto.GatewaySignerTest" \
  --tests "com.milan.b01.core.util.RedactorTest" \
  --stacktrace
```

Expected: 编译失败，提示相关类不存在。

- [ ] **Step 3: 写领域模型**

`Vehicle.kt`：

```kotlin
package com.milan.b01.core.model

data class Vehicle(
    val vin: String,
    val carType: String,
    val name: String,
    val licensePlate: String?,
    val isOwner: Boolean,
    val capabilities: VehicleCapabilities,
)

data class VehicleCapabilities(
    val seatHeating: Boolean = false,
    val seatVentilation: Boolean = false,
    val sentry: Boolean = false,
    val frunk: Boolean = false,
    val powerTrunk: Boolean = false,
)
```

`VehicleStatus.kt`：

```kotlin
package com.milan.b01.core.model

data class VehicleStatus(
    val vin: String,
    val capturedAt: Long,
    val soc: Int?,
    val rangeKm: Int?,
    val odometerKm: Double?,
    val insideTempC: Double?,
    val outsideTempC: Double?,
    val locked: Boolean?,
    val gear: String?,
    val chargeState: ChargeState,
    val chargePowerKw: Double?,
    val chargeRemainMinutes: Int?,
    val tirePressuresBar: List<Double>,
    val latitude: Double?,
    val longitude: Double?,
    val raw: Map<String, String>,
)

enum class ChargeState {
    IDLE,
    CHARGING,
    FINISHED,
    FAULT,
    SCHEDULED,
    PAUSED,
    UNKNOWN,
}
```

`ApiError.kt`：

```kotlin
package com.milan.b01.core.model

enum class ApiError {
    Network,
    AuthExpired,
    RiskControl,
    PinInvalid,
    CommandRejected,
    CommandTimeout,
    VehicleAsleep,
    RateLimited,
    Server,
    Parse,
}

class ApiException(
    val kind: ApiError,
    val httpStatus: Int? = null,
    val businessCode: Int? = null,
    override val message: String,
) : Exception(message)
```

- [ ] **Step 4: 写协议常量与签名/加密**

`core/network/Protocol.kt`：

```kotlin
package com.milan.b01.core.network

import com.milan.b01.BuildConfig

object Protocol {
    const val APP_USER = "https://appuser.leapmotor.cn"
    const val GATEWAY = "https://app-gw-global-master.leapmotor.com"
    const val OLD_BUSINESS = "https://appgateway.leapmotor.com"

    const val SMS_PATH = "/app-user/applogin/compliance/sendmessagecode"
    const val LOGIN_PATH = "/app-user/applogin/check_login_with_phone"
    const val OLD_REFRESH_PATH = "/app-user/appuseroperate/getnewtoken"
    const val GATEWAY_LOGIN_PATH = "/base/base-user/account/v1/login"
    const val GATEWAY_REFRESH_PATH = "/base/base-user/token/v1/refresh"
    const val VEHICLE_LIST_PATH = "/app/app-global-service/v1/vehicle/list"
    const val ROUTE_PATH = "/app/app-global-service/v1/vehicle/getCarRoute"
    const val STATUS_PATH = "/app/app-signal-service/signal/info/query"

    val APP_VERSION: String = BuildConfig.PROTOCOL_APP_VERSION
    val RSA_PUBLIC_KEY: String = BuildConfig.PROTOCOL_RSA_PUBLIC_KEY

    fun oldHeaders(deviceId: String): Map<String, String> = mapOf(
        "User-Agent" to "okhttp/4.9.3",
        "APPPlatform" to "Android",
        "APPVersion" to APP_VERSION,
        "APPImei" to deviceId,
        "C-VERSIONS" to "APP",
        "XFX-CDN-VRS" to "v4",
    )
}
```

`core/crypto/Hex.kt`：

```kotlin
package com.milan.b01.core.crypto

internal fun ByteArray.toLowerHex(): String =
    joinToString("") { "%02x".format(it) }

internal fun ByteArray.toUpperHex(): String =
    joinToString("") { "%02X".format(it) }
```

`OldSigner.kt`：

```kotlin
package com.milan.b01.core.crypto

import java.security.MessageDigest

object OldSigner {
    fun sign(params: Map<String, String>): String =
        md5Hex(signBase(params)).substring(8, 24)

    fun signBase(params: Map<String, String>): String =
        params.toSortedMap().entries.joinToString("") { (key, value) -> key + value }

    fun md5Hex(value: String): String =
        MessageDigest.getInstance("MD5")
            .digest(value.toByteArray(Charsets.UTF_8))
            .toUpperHex()
}
```

`PhoneCipher.kt`：

```kotlin
package com.milan.b01.core.crypto

import com.milan.b01.core.network.Protocol
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

object PhoneCipher {
    fun encrypt(phone: String, publicKeyBase64: String): String {
        require(publicKeyBase64.isNotBlank()) { "缺少本机 RSA 公钥配置" }
        val keyBytes = Base64.getDecoder().decode(publicKeyBase64)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val encrypted = cipher.doFinal(phone.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(encrypted)
    }
}
```

`GatewaySigner.kt`：

```kotlin
package com.milan.b01.core.crypto

import com.milan.b01.core.network.Protocol
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object GatewaySigner {
    fun deriveSignKey(accessToken: String, r2: String, r3: String): ByteArray {
        val tail = decodeBase64Any(
            accessToken.split('.').getOrNull(2) ?: error("accessToken 不是 JWT")
        )
        val a = decodeBase64Any(r2)
        val b = decodeBase64Any(r3)
        val size = minOf(tail.size, a.size, b.size)
        return ByteArray(size) { index ->
            (tail[index].toInt() xor a[index].toInt() xor b[index].toInt()).toByte()
        }
    }

    fun signBase(params: Map<String, String>): String =
        params.toSortedMap().entries.joinToString("") { (key, value) -> key + value }

    fun sha256Hex(base: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(base.toByteArray(Charsets.UTF_8))
            .toLowerHex()

    fun hmacSha256Hex(key: ByteArray, base: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(base.toByteArray(Charsets.UTF_8)).toLowerHex()
    }

    fun headers(
        deviceId: String,
        accessToken: String?,
        signKey: ByteArray?,
        businessParams: Map<String, String>,
        appVersion: String,
    ): Map<String, String> {
        val nonce = (10_000_000..99_999_999).random().toString()
        val timestamp = System.currentTimeMillis().toString()
        val fixed = linkedMapOf(
            "acceptLanguage" to "zh-CN",
            "channel" to "1",
            "deviceId" to deviceId,
            "deviceType" to "android",
            "nonce" to nonce,
            "source" to "leapmotor",
            "timestamp" to timestamp,
            "version" to appVersion,
        )
        val base = signBase(fixed + businessParams)
        val sign = if (accessToken != null && signKey != null) {
            hmacSha256Hex(signKey, base)
        } else {
            sha256Hex(base)
        }
        return fixed + mapOf(
            "sign" to sign,
            "x-api-signature-version" to "2.0",
        ) + if (accessToken != null) mapOf("token" to accessToken) else emptyMap()
    }

    private fun decodeBase64Any(value: String): ByteArray =
        runCatching { Base64.getUrlDecoder().decode(value) }
            .getOrElse { Base64.getDecoder().decode(value) }
}
```

`core/util/Clock.kt`：

```kotlin
package com.milan.b01.core.util

fun interface Clock {
    fun nowMs(): Long
}

object RealClock : Clock {
    override fun nowMs(): Long = System.currentTimeMillis()
}
```

`core/util/Redactor.kt`：

```kotlin
package com.milan.b01.core.util

object Redactor {
    fun maskPhone(phone: String): String =
        if (phone.length >= 11) phone.replaceRange(3, 7, "****") else "***"

    fun maskVin(vin: String): String =
        if (vin.length >= 4) "****" + vin.takeLast(4) else "***"
}
```

- [ ] **Step 5: 运行测试确认通过**

```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.milan.b01.core.crypto.OldSignerTest" \
  --tests "com.milan.b01.core.crypto.PhoneCipherTest" \
  --tests "com.milan.b01.core.crypto.GatewaySignerTest" \
  --tests "com.milan.b01.core.util.RedactorTest" \
  --stacktrace
```

Expected: `BUILD SUCCESSFUL`。

- [ ] **Step 6: 提交**

```bash
git add app/src/main/java/com/milan/b01/core app/src/test/java/com/milan/b01/core
git commit -m "feat: add core models, protocol constants and signing"
```

---

### Task 7: 网络层与 API 客户端

**Files:**
- Create: `app/src/main/java/com/milan/b01/core/network/JsonExt.kt`
- Create: `app/src/main/java/com/milan/b01/core/network/dto/AuthDtos.kt`
- Create: `app/src/main/java/com/milan/b01/core/network/dto/VehicleDtos.kt`
- Create: `app/src/main/java/com/milan/b01/core/network/dto/SignalDtos.kt`
- Create: `app/src/main/java/com/milan/b01/core/network/ApiClient.kt`
- Test: `app/src/test/java/com/milan/b01/core/network/ApiClientTest.kt`

**Interfaces:**
- Consumes: `Protocol`、`OldSigner`、`GatewaySigner`、`ApiError`、`ApiException`。
- Produces:
  - `interface MilanApi`，方法：`sendSms`、`login`、`refreshOldToken`、`exchangeGateway`、`refreshGateway`、`listVehicles`、`getRoute`、`getStatus`。
  - `OldLoginResult(token, refreshToken, accountId, expiresInSeconds)`、`GatewayLoginResult(accessToken, refreshToken, signKeyBase64, expiresInSeconds)`、`VehicleDto`、`RouteDto(appRegion, appCenter)`、`SignalResponse(signalMap, serverTimeMs)`。
  - `ApiClient(oldBaseUrl, gatewayBaseUrl, client, json) : MilanApi`。

- [ ] **Step 1: 写失败测试**

`ApiClientTest.kt`：

```kotlin
package com.milan.b01.core.network

import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class ApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        api = ApiClient(
            oldBaseUrl = base,
            gatewayBaseUrl = base,
            client = OkHttpClient(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `send sms sends rsa phone and app headers`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":0,"result":0}"""))
        api.sendSms("cipher-value", "d".repeat(32))

        val request = server.takeRequest()
        assertEquals(Protocol.SMS_PATH, request.requestUrl!!.encodedPath)
        assertEquals("cipher-value", request.requestUrl!!.queryParameter("phoneNo"))
        assertEquals("Android", request.getHeader("APPPlatform"))
    }

    @Test
    fun `login parses token and account`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"result":0,"data":{"token":"old-token","refreshToken":"old-refresh","accountId":"acc-1","expiresIn":3600}}"""
            )
        )
        val result = api.login("cipher", "123456", "d".repeat(32), "s".repeat(32))

        assertEquals("old-token", result.token)
        assertEquals("acc-1", result.accountId)
        assertEquals(3600L, result.expiresInSeconds)
        val request = server.takeRequest()
        assertEquals("s".repeat(32), request.requestUrl!!.queryParameter("smDeviceId"))
    }

    @Test
    fun `gateway exchange sends sha256 signature without token`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":0,"result":0,"data":{}}"""))
        api.exchangeGateway("13800138000", "old-token", "d".repeat(32))

        val request = server.takeRequest()
        assertEquals(Protocol.GATEWAY_LOGIN_PATH, request.requestUrl!!.encodedPath)
        assertTrue(request.body.readUtf8().contains("\"security\":\"old-token\""))
        assertEquals(64, request.getHeader("sign")!!.length)
        assertEquals(null, request.getHeader("token"))
    }

    @Test
    fun `vehicle list parses nested list and sends token`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"result":0,"data":{"list":[{"vin":"L1234567890123456","carType":"B01","vehicleName":"我的 B01"}]}}"""
            )
        )
        val key = Base64.getEncoder().encodeToString(ByteArray(8))
        val vehicles = api.listVehicles("jwt", key, "d".repeat(32))

        assertEquals(1, vehicles.size)
        assertEquals("B01", vehicles.first().carType)
        val request = server.takeRequest()
        assertEquals("jwt", request.getHeader("token"))
    }

    @Test
    fun `status parses signal map`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"result":0,"data":{"signalMap":{"1204":82,"1298":"1","1149":1}}}"""
            )
        )
        val key = Base64.getEncoder().encodeToString(ByteArray(8))
        val status = api.getStatus("https://region.example.com", "jwt", key, "d".repeat(32), "VIN")

        assertEquals("82", status.signalMap["1204"])
        assertEquals("1", status.signalMap["1298"])
    }

    @Test
    fun `http 401 maps to auth expired`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401,"message":"unauthorized"}"""))
        val error = runCatching { api.sendSms("cipher", "d".repeat(32)) }.exceptionOrNull()

        assertTrue(error is ApiException)
        assertEquals(ApiError.AuthExpired, (error as ApiException).kind)
    }

    @Test
    fun `business 100117 maps to rate limited`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":100117,"message":"操作频繁"}"""))
        val error = runCatching { api.sendSms("cipher", "d".repeat(32)) }.exceptionOrNull()

        assertTrue(error is ApiException)
        assertEquals(ApiError.RateLimited, (error as ApiException).kind)
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.core.network.ApiClientTest" --stacktrace
```

Expected: 编译失败，`MilanApi`、`ApiClient`、DTO 不存在。

- [ ] **Step 3: 写 JSON 辅助与 DTO**

`JsonExt.kt`：

```kotlin
package com.milan.b01.core.network

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

internal fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull

internal fun JsonObject.bool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

internal fun JsonElement?.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.contentOrNull

internal fun JsonElement?.asLongOrNull(): Long? =
    (this as? JsonPrimitive)?.longOrNull
```

`AuthDtos.kt`：

```kotlin
package com.milan.b01.core.network.dto

data class OldLoginResult(
    val token: String,
    val refreshToken: String,
    val accountId: String,
    val expiresInSeconds: Long?,
)

data class GatewayLoginResult(
    val accessToken: String,
    val refreshToken: String,
    val signKeyBase64: String,
    val expiresInSeconds: Long?,
)
```

`VehicleDtos.kt`：

```kotlin
package com.milan.b01.core.network.dto

import com.milan.b01.core.network.bool
import com.milan.b01.core.network.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class VehicleDto(
    val vin: String,
    val carType: String,
    val name: String,
    val licensePlate: String?,
    val isOwner: Boolean,
    val funcConfig: JsonElement?,
) {
    companion object {
        fun from(obj: JsonObject): VehicleDto? {
            val vin = obj.string("vin") ?: return null
            return VehicleDto(
                vin = vin,
                carType = obj.string("carType") ?: obj.string("vehicleType").orEmpty(),
                name = obj.string("vehicleName") ?: obj.string("name").orEmpty(),
                licensePlate = obj.string("licensePlate") ?: obj.string("plateNo"),
                isOwner = obj.bool("isOwner") ?: obj.bool("owner") ?: true,
                funcConfig = obj["funcConfig"] ?: obj["funcConfigs"],
            )
        }
    }
}

data class RouteDto(
    val appRegion: String,
    val appCenter: String?,
) {
    companion object {
        fun from(obj: JsonObject): RouteDto = RouteDto(
            appRegion = obj.string("appRegion")
                ?: error("车辆路由缺少 appRegion"),
            appCenter = obj.string("appCenter"),
        )
    }
}
```

`SignalDtos.kt`：

```kotlin
package com.milan.b01.core.network.dto

data class SignalResponse(
    val signalMap: Map<String, String>,
    val serverTimeMs: Long?,
)
```

- [ ] **Step 4: 实现 `ApiClient`**

`ApiClient.kt`：

```kotlin
package com.milan.b01.core.network

import com.milan.b01.core.crypto.GatewaySigner
import com.milan.b01.core.crypto.OldSigner
import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.core.network.dto.GatewayLoginResult
import com.milan.b01.core.network.dto.OldLoginResult
import com.milan.b01.core.network.dto.RouteDto
import com.milan.b01.core.network.dto.SignalResponse
import com.milan.b01.core.network.dto.VehicleDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64

private val JsonMediaType = "application/json".toMediaType()

interface MilanApi {
    suspend fun sendSms(phoneCipher: String, deviceId: String)

    suspend fun login(
        phoneCipher: String,
        smsCode: String,
        deviceId: String,
        smDeviceId: String,
    ): OldLoginResult

    suspend fun refreshOldToken(
        accountId: String,
        phoneCipher: String,
        refreshToken: String,
        oldToken: String,
        deviceId: String,
    ): OldLoginResult

    suspend fun exchangeGateway(
        phone: String,
        oldToken: String,
        deviceId: String,
    ): GatewayLoginResult

    suspend fun refreshGateway(
        accessToken: String,
        refreshToken: String,
        signKeyBase64: String,
        deviceId: String,
    ): GatewayLoginResult

    suspend fun listVehicles(
        accessToken: String,
        signKeyBase64: String,
        deviceId: String,
    ): List<VehicleDto>

    suspend fun getRoute(
        accessToken: String,
        signKeyBase64: String,
        deviceId: String,
        vin: String,
    ): RouteDto

    suspend fun getStatus(
        baseUrl: String,
        accessToken: String,
        signKeyBase64: String,
        deviceId: String,
        vin: String,
    ): SignalResponse
}

class ApiClient(
    private val oldBaseUrl: String = Protocol.APP_USER,
    private val gatewayBaseUrl: String = Protocol.GATEWAY,
    private val client: OkHttpClient = OkHttpClient(),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    },
) : MilanApi {

    override suspend fun sendSms(phoneCipher: String, deviceId: String) {
        val url = "$oldBaseUrl${Protocol.SMS_PATH}".toHttpUrl().newBuilder()
            .addQueryParameter("phoneNo", phoneCipher)
            .build()
        execute(
            Request.Builder()
                .url(url)
                .get()
                .headers(Protocol.oldHeaders(deviceId).toHeaders())
                .build()
        )
    }

    override suspend fun login(
        phoneCipher: String,
        smsCode: String,
        deviceId: String,
        smDeviceId: String,
    ): OldLoginResult {
        val url = "$oldBaseUrl${Protocol.LOGIN_PATH}".toHttpUrl().newBuilder()
            .addQueryParameter("phoneNoCiphertext", phoneCipher)
            .addQueryParameter("smsCode", smsCode)
            .addQueryParameter("deviceID", deviceId)
            .addQueryParameter("smDeviceId", smDeviceId)
            .addQueryParameter("os", "android")
            .addQueryParameter("pageUrl", "")
            .build()
        val data = execute(
            Request.Builder()
                .url(url)
                .post("".toRequestBody(null))
                .headers(Protocol.oldHeaders(deviceId).toHeaders())
                .build()
        )
        return parseOldLogin(data)
    }

    override suspend fun refreshOldToken(
        accountId: String,
        phoneCipher: String,
        refreshToken: String,
        oldToken: String,
        deviceId: String,
    ): OldLoginResult {
        val params = linkedMapOf(
            "accountId" to accountId,
            "accountNumber" to phoneCipher,
            "deviceID" to deviceId,
            "refreshtoken" to refreshToken,
            "nonce" to nonce(),
            "timespan" to System.currentTimeMillis().toString(),
        )
        params["signStr"] = OldSigner.sign(params)
        val url = "$oldBaseUrl${Protocol.OLD_REFRESH_PATH}".toHttpUrl().newBuilder()
            .apply { params.forEach { (key, value) -> addQueryParameter(key, value) } }
            .build()
        val headers = Protocol.oldHeaders(deviceId) + mapOf(
            "XFX-CDN-CROSS-NODE" to oldToken,
            "XFX-CDN-CROSS-REFRESH-NODE" to refreshToken,
        )
        val data = execute(
            Request.Builder().url(url).get().headers(headers.toHeaders()).build()
        )
        return parseOldLogin(data)
    }

    override suspend fun exchangeGateway(
        phone: String,
        oldToken: String,
        deviceId: String,
    ): GatewayLoginResult {
        val fields = linkedMapOf(
            "identifier" to phone,
            "identifierType" to "1",
            "security" to oldToken,
        )
        val body = buildJsonObject {
            put("identifier", phone)
            put("identifierType", "1")
            put("security", oldToken)
        }
        val headers = GatewaySigner.headers(deviceId, null, null, fields, Protocol.APP_VERSION)
        val data = execute(
            Request.Builder()
                .url("$gatewayBaseUrl${Protocol.GATEWAY_LOGIN_PATH}")
                .post(body.toString().toRequestBody(JsonMediaType))
                .headers(headers.toHeaders())
                .build()
        )
        return parseGatewayLogin(data)
    }

    override suspend fun refreshGateway(
        accessToken: String,
        refreshToken: String,
        signKeyBase64: String,
        deviceId: String,
    ): GatewayLoginResult {
        val body = buildJsonObject { put("refreshToken", refreshToken) }
        val signKey = Base64.getDecoder().decode(signKeyBase64)
        val headers = GatewaySigner.headers(
            deviceId = deviceId,
            accessToken = accessToken,
            signKey = signKey,
            businessParams = mapOf("refreshToken" to refreshToken),
            appVersion = Protocol.APP_VERSION,
        )
        val data = execute(
            Request.Builder()
                .url("$gatewayBaseUrl${Protocol.GATEWAY_REFRESH_PATH}")
                .post(body.toString().toRequestBody(JsonMediaType))
                .headers(headers.toHeaders())
                .build()
        )
        return parseGatewayLogin(data)
    }

    override suspend fun listVehicles(
        accessToken: String,
        signKeyBase64: String,
        deviceId: String,
    ): List<VehicleDto> {
        val headers = GatewaySigner.headers(
            deviceId = deviceId,
            accessToken = accessToken,
            signKey = Base64.getDecoder().decode(signKeyBase64),
            businessParams = emptyMap(),
            appVersion = Protocol.APP_VERSION,
        )
        val data = execute(
            Request.Builder()
                .url("$gatewayBaseUrl${Protocol.VEHICLE_LIST_PATH}".toHttpUrl())
                .get()
                .headers(headers.toHeaders())
                .build()
        )
        return parseVehicles(data)
    }

    override suspend fun getRoute(
        accessToken: String,
        signKeyBase64: String,
        deviceId: String,
        vin: String,
    ): RouteDto {
        val headers = GatewaySigner.headers(
            deviceId = deviceId,
            accessToken = accessToken,
            signKey = Base64.getDecoder().decode(signKeyBase64),
            businessParams = mapOf("vin" to vin),
            appVersion = Protocol.APP_VERSION,
        )
        val url = "$gatewayBaseUrl${Protocol.ROUTE_PATH}".toHttpUrl().newBuilder()
            .addQueryParameter("vin", vin)
            .build()
        val data = execute(
            Request.Builder().url(url).get().headers(headers.toHeaders()).build()
        )
        val obj = data as? JsonObject
            ?: throw ApiException(ApiError.Parse, null, null, "车辆路由响应格式错误")
        return RouteDto.from(obj)
    }

    override suspend fun getStatus(
        baseUrl: String,
        accessToken: String,
        signKeyBase64: String,
        deviceId: String,
        vin: String,
    ): SignalResponse {
        val headers = GatewaySigner.headers(
            deviceId = deviceId,
            accessToken = accessToken,
            signKey = Base64.getDecoder().decode(signKeyBase64),
            businessParams = mapOf("vin" to vin),
            appVersion = Protocol.APP_VERSION,
        )
        val body = buildJsonObject { put("vin", vin) }
        val data = execute(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}${Protocol.STATUS_PATH}")
                .post(body.toString().toRequestBody(JsonMediaType))
                .headers(headers.toHeaders())
                .build()
        )
        return parseSignal(data)
    }

    private suspend fun execute(request: Request): JsonElement = withContext(Dispatchers.IO) {
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw ApiException(ApiError.Network, null, null, "网络连接失败")
        }
        response.use { res ->
            val text = res.body?.string().orEmpty()
            val root = runCatching { json.parseToJsonElement(text) }.getOrNull()
            val obj = root as? JsonObject
            val code = obj?.int("code")
            val result = obj?.int("result")
            val message = obj?.string("message")
            if (!res.isSuccessful) throw httpError(res.code, code, message)
            if (root == null) {
                throw ApiException(ApiError.Parse, res.code, null, "响应不是有效 JSON")
            }
            if (code != null && code != 0) throw businessError(code, result, message)
            if (result != null && result != 0) throw businessError(code, result, message)
            obj?.get("data") ?: JsonNull
        }
    }

    private fun parseOldLogin(data: JsonElement?): OldLoginResult {
        val token = extractString(data, "token", "accessToken", "access_token")
            ?: throw ApiException(ApiError.Parse, null, null, "登录响应缺少 token")
        return OldLoginResult(
            token = token,
            refreshToken = extractString(data, "refreshToken", "refresh_token").orEmpty(),
            accountId = extractString(data, "accountId", "account_id", "userId", "uid").orEmpty(),
            expiresInSeconds = extractLong(data, "expiresIn", "expires_in", "expire"),
        )
    }

    private fun parseGatewayLogin(data: JsonElement?): GatewayLoginResult {
        val obj = data as? JsonObject
            ?: throw ApiException(ApiError.Parse, null, null, "网关响应格式错误")
        val accessToken = (obj["accessToken"] ?: obj["token"] ?: obj["access_token"])
            .asStringOrNull()
            ?: throw ApiException(ApiError.Parse, null, null, "网关响应缺少 accessToken")
        val refreshToken = (obj["refreshToken"] ?: obj["refresh_token"])
            .asStringOrNull().orEmpty()
        val signParam = obj["signParam"] as? JsonObject
        val r2 = (signParam?.get("r2") ?: obj["r2"]).asStringOrNull()
            ?: throw ApiException(ApiError.Parse, null, null, "网关响应缺少 signParam.r2")
        val r3 = (signParam?.get("r3") ?: obj["r3"]).asStringOrNull()
            ?: throw ApiException(ApiError.Parse, null, null, "网关响应缺少 signParam.r3")
        val signKey = GatewaySigner.deriveSignKey(accessToken, r2, r3)
        return GatewayLoginResult(
            accessToken = accessToken,
            refreshToken = refreshToken,
            signKeyBase64 = Base64.getEncoder().encodeToString(signKey),
            expiresInSeconds = (obj["expiresIn"] ?: obj["expires_in"]).asLongOrNull(),
        )
    }

    private fun parseVehicles(data: JsonElement?): List<VehicleDto> {
        val array = when (data) {
            is JsonArray -> data
            is JsonObject -> (
                data["list"] ?: data["vehicles"] ?: data["records"]
                ) as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return array.mapNotNull { (it as? JsonObject)?.let(VehicleDto::from) }
    }

    private fun parseSignal(data: JsonElement?): SignalResponse {
        val obj = data as? JsonObject ?: return SignalResponse(emptyMap(), null)
        val map = (obj["signalMap"] as? JsonObject ?: obj)
            .mapValues { (_, value) ->
                if (value is JsonPrimitive) value.content else value.toString()
            }
            .filterKeys { it != "timestamp" && it != "collectTime" }
        val time = (obj["timestamp"] ?: obj["collectTime"]).asLongOrNull()
        return SignalResponse(map, time)
    }

    private fun extractString(data: JsonElement?, vararg keys: String): String? {
        if (data is JsonPrimitive) return data.contentOrNull
        val obj = data as? JsonObject ?: return null
        return keys.firstNotNullOfOrNull { obj.string(it) }
    }

    private fun extractLong(data: JsonElement?, vararg keys: String): Long? {
        val obj = data as? JsonObject ?: return null
        return keys.firstNotNullOfOrNull { (obj[it] as? JsonPrimitive)?.longOrNull }
    }

    private fun httpError(
        httpStatus: Int,
        code: Int?,
        message: String?,
    ): ApiException = if (httpStatus == 401 || httpStatus == 403) {
        ApiException(ApiError.AuthExpired, httpStatus, code, message ?: "登录已过期")
    } else {
        ApiException(ApiError.Server, httpStatus, code, message ?: "服务异常（HTTP $httpStatus）")
    }

    private fun businessError(
        code: Int?,
        result: Int?,
        message: String?,
    ): ApiException = when {
        code == 100115 -> ApiException(ApiError.RiskControl, null, code, message ?: "触发安全验证")
        code == 100117 || message?.contains("频繁") == true ->
            ApiException(ApiError.RateLimited, null, code, message ?: "操作过于频繁")
        result == 39 -> ApiException(ApiError.AuthExpired, null, code, message ?: "登录已过期")
        else -> ApiException(ApiError.Server, null, code, message ?: "服务返回错误")
    }

    private fun nonce(): String = (10_000_000..99_999_999).random().toString()
}
```

- [ ] **Step 5: 运行测试确认通过**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.core.network.ApiClientTest" --stacktrace
```

Expected: 全部通过。若 M0 发现的字段名与候选键不同，只调整 `parseOldLogin` / `parseGatewayLogin` 的候选键，不改调用方。

- [ ] **Step 6: 提交**

```bash
git add app/src/main/java/com/milan/b01/core/network app/src/test/java/com/milan/b01/core/network
git commit -m "feat: add signed API client for auth, vehicles and status"
```

---

### Task 8: Keystore 密钥存储、会话存储与单飞续期

**Files:**
- Create: `app/src/main/java/com/milan/b01/core/storage/SecretStore.kt`
- Create: `app/src/main/java/com/milan/b01/core/storage/KeystoreSecretStore.kt`
- Create: `app/src/main/java/com/milan/b01/data/auth/Session.kt`
- Create: `app/src/main/java/com/milan/b01/data/auth/SessionStore.kt`
- Create: `app/src/main/java/com/milan/b01/data/auth/SessionManager.kt`
- Test: `app/src/test/java/com/milan/b01/data/auth/SessionManagerTest.kt`
- Test: `app/src/test/java/com/milan/b01/data/auth/SessionStoreImplTest.kt`
- Test: `app/src/test/java/com/milan/b01/testing/Fakes.kt`
- Test: `app/src/androidTest/java/com/milan/b01/core/storage/KeystoreSecretStoreTest.kt`

**Interfaces:**
- Consumes: `MilanApi`、`PhoneCipher`、`ApiError`、`ApiException`、`Clock`、`Redactor`。
- Produces:
  - `interface SecretStore { suspend fun put(key, value); suspend fun get(key): String?; suspend fun remove(key) }`
  - `KeystoreSecretStore(context)`、`SecretStore`
  - `@Serializable data class Session(phone, accountId, deviceId, oldToken, oldRefreshToken, oldExpiresAtMs, accessToken, gatewayRefreshToken, gatewayExpiresAtMs, signKeyBase64)`，`maskedPhone`
  - `interface SessionStore { load/save/clear }`、`SessionStoreImpl(secretStore, json)`
  - `SessionManager(store, api, clock, refreshMarginMs)`，方法 `load`、`current`、`save`、`clear`、`ensureFresh`、`refresh(force)`、`withSession(allowRefresh, block)`

- [ ] **Step 1: 写失败测试**

`app/src/test/java/com/milan/b01/testing/Fakes.kt`：

```kotlin
package com.milan.b01.testing

import com.milan.b01.core.network.MilanApi
import com.milan.b01.core.network.dto.GatewayLoginResult
import com.milan.b01.core.network.dto.OldLoginResult
import com.milan.b01.core.network.dto.RouteDto
import com.milan.b01.core.network.dto.SignalResponse
import com.milan.b01.core.network.dto.VehicleDto
import com.milan.b01.core.storage.SecretStore
import com.milan.b01.core.util.Clock
import com.milan.b01.data.auth.Session
import com.milan.b01.data.auth.SessionStore
import java.util.Base64

class FakeClock(var now: Long = 1_000_000L) : Clock {
    override fun nowMs(): Long = now
}

class InMemorySecretStore : SecretStore {
    private val values = mutableMapOf<String, String>()
    override suspend fun put(key: String, value: String) { values[key] = value }
    override suspend fun get(key: String): String? = values[key]
    override suspend fun remove(key: String) { values.remove(key) }
}

class InMemorySessionStore(var session: Session? = null) : SessionStore {
    override suspend fun load(): Session? = session
    override suspend fun save(session: Session) { this.session = session }
    override suspend fun clear() { session = null }
}

open class FakeMilanApi : MilanApi {
    var gatewayRefreshCount: Int = 0
    var oldRefreshCount: Int = 0
    var lastSmsPhoneCipher: String? = null
    var lastDeviceId: String? = null

    override suspend fun sendSms(phoneCipher: String, deviceId: String) {
        lastSmsPhoneCipher = phoneCipher
        lastDeviceId = deviceId
    }

    override suspend fun login(
        phoneCipher: String,
        smsCode: String,
        deviceId: String,
        smDeviceId: String,
    ): OldLoginResult = OldLoginResult("old-token", "old-refresh", "acc-1", 3600)

    override suspend fun refreshOldToken(
        accountId: String,
        phoneCipher: String,
        refreshToken: String,
        oldToken: String,
        deviceId: String,
    ): OldLoginResult {
        oldRefreshCount++
        return OldLoginResult("new-old-token", "new-old-refresh", accountId, 3600)
    }

    override suspend fun exchangeGateway(
        phone: String,
        oldToken: String,
        deviceId: String,
    ): GatewayLoginResult = GatewayLoginResult(
        accessToken = "new-access-token",
        refreshToken = "new-gateway-refresh",
        signKeyBase64 = Base64.getEncoder().encodeToString(ByteArray(8)),
        expiresInSeconds = 7200,
    )

    override suspend fun refreshGateway(
        accessToken: String,
        refreshToken: String,
        signKeyBase64: String,
        deviceId: String,
    ): GatewayLoginResult {
        gatewayRefreshCount++
        return GatewayLoginResult(
            accessToken = "refreshed-access-$gatewayRefreshCount",
            refreshToken = "refreshed-gateway-$gatewayRefreshCount",
            signKeyBase64 = Base64.getEncoder().encodeToString(ByteArray(8) { it.toByte() }),
            expiresInSeconds = 7200,
        )
    }

    override suspend fun listVehicles(
        accessToken: String,
        signKeyBase64: String,
        deviceId: String,
    ): List<VehicleDto> = error("not used")

    override suspend fun getRoute(
        accessToken: String,
        signKeyBase64: String,
        deviceId: String,
        vin: String,
    ): RouteDto = error("not used")

    override suspend fun getStatus(
        baseUrl: String,
        accessToken: String,
        signKeyBase64: String,
        deviceId: String,
        vin: String,
    ): SignalResponse = error("not used")
}

fun testSession(
    now: Long = 1_000_000L,
    gatewayExpiresInMs: Long = 60 * 60_000L,
    accessToken: String = "old-access",
): Session = Session(
    phone = "13800138000",
    accountId = "acc-1",
    deviceId = "d".repeat(32),
    oldToken = "old-token",
    oldRefreshToken = "old-refresh",
    oldExpiresAtMs = now + 60 * 60_000L,
    accessToken = accessToken,
    gatewayRefreshToken = "gateway-refresh",
    gatewayExpiresAtMs = now + gatewayExpiresInMs,
    signKeyBase64 = Base64.getEncoder().encodeToString(ByteArray(8)),
)
```

`SessionManagerTest.kt`：

```kotlin
package com.milan.b01.data.auth

import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.testing.FakeClock
import com.milan.b01.testing.FakeMilanApi
import com.milan.b01.testing.InMemorySessionStore
import com.milan.b01.testing.testSession
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionManagerTest {
    @Test
    fun `does not refresh when far from expiry`() = runTest {
        val clock = FakeClock()
        val api = FakeMilanApi()
        val store = InMemorySessionStore(testSession(now = clock.now))
        val manager = SessionManager(store, api, clock, encryptPhone = { "cipher" })

        val session = manager.ensureFresh()

        assertEquals("old-access", session!!.accessToken)
        assertEquals(0, api.gatewayRefreshCount)
    }

    @Test
    fun `refreshes when within five minute margin`() = runTest {
        val clock = FakeClock()
        val api = FakeMilanApi()
        val store = InMemorySessionStore(testSession(now = clock.now, gatewayExpiresInMs = 60_000L))
        val manager = SessionManager(store, api, clock, encryptPhone = { "cipher" })

        val session = manager.ensureFresh()

        assertEquals("refreshed-access-1", session!!.accessToken)
        assertEquals(1, api.gatewayRefreshCount)
        assertEquals(1, api.oldRefreshCount)
    }

    @Test
    fun `concurrent ensureFresh performs one refresh`() = runTest {
        val clock = FakeClock()
        val api = FakeMilanApi()
        val store = InMemorySessionStore(testSession(now = clock.now, gatewayExpiresInMs = 60_000L))
        val manager = SessionManager(store, api, clock, encryptPhone = { "cipher" })

        (1..10).map { async { manager.ensureFresh() } }.awaitAll()

        assertEquals(1, api.gatewayRefreshCount)
    }

    @Test
    fun `auth expired refreshes once and retries`() = runTest {
        val clock = FakeClock()
        val api = FakeMilanApi()
        val store = InMemorySessionStore(testSession(now = clock.now))
        val manager = SessionManager(store, api, clock, encryptPhone = { "cipher" })
        var attempts = 0

        val result = manager.withSession {
            attempts++
            if (attempts == 1) {
                throw ApiException(ApiError.AuthExpired, 401, null, "expired")
            }
            "ok"
        }

        assertEquals("ok", result)
        assertEquals(2, attempts)
        assertEquals(1, api.gatewayRefreshCount)
    }

    @Test
    fun `second auth expired clears session`() = runTest {
        val clock = FakeClock()
        val api = FakeMilanApi()
        val store = InMemorySessionStore(testSession(now = clock.now))
        val manager = SessionManager(store, api, clock, encryptPhone = { "cipher" })

        val error = runCatching {
            manager.withSession {
                throw ApiException(ApiError.AuthExpired, 401, null, "expired")
            }
        }.exceptionOrNull()

        assertTrue(error is ApiException)
        assertNull(store.session)
    }

    @Test
    fun `background call does not refresh`() = runTest {
        val clock = FakeClock()
        val api = FakeMilanApi()
        val store = InMemorySessionStore(testSession(now = clock.now, gatewayExpiresInMs = 60_000L))
        val manager = SessionManager(store, api, clock, encryptPhone = { "cipher" })

        val result = manager.withSession(allowRefresh = false) { it.accessToken }

        assertEquals("old-access", result)
        assertEquals(0, api.gatewayRefreshCount)
    }
}
```

`SessionStoreImplTest.kt`：

```kotlin
package com.milan.b01.data.auth

import com.milan.b01.testing.InMemorySecretStore
import com.milan.b01.testing.testSession
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionStoreImplTest {
    private val store = SessionStoreImpl(
        secrets = InMemorySecretStore(),
        json = Json { ignoreUnknownKeys = true },
    )

    @Test
    fun `round trips session`() = runTest {
        val session = testSession()
        store.save(session)
        assertEquals(session, store.load())
    }

    @Test
    fun `clear removes session`() = runTest {
        store.save(testSession())
        store.clear()
        assertNull(store.load())
    }
}
```

`KeystoreSecretStoreTest.kt`（androidTest，需真机/模拟器）：

```kotlin
package com.milan.b01.core.storage

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeystoreSecretStoreTest {
    @Test
    fun `encrypts stores and removes`() = runBlocking {
        val store = KeystoreSecretStore(ApplicationProvider.getApplicationContext())
        store.put("test-key", "secret-value")
        assertEquals("secret-value", store.get("test-key"))
        store.remove("test-key")
        assertNull(store.get("test-key"))
    }
}
```

- [ ] **Step 2: 运行 JVM 测试确认失败**

```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.milan.b01.data.auth.SessionManagerTest" \
  --tests "com.milan.b01.data.auth.SessionStoreImplTest" \
  --stacktrace
```

Expected: 编译失败，提示 `SessionManager`、`SessionStoreImpl`、`SecretStore` 不存在。

- [ ] **Step 3: 实现 `SecretStore` 与 Keystore**

`core/storage/SecretStore.kt`：

```kotlin
package com.milan.b01.core.storage

interface SecretStore {
    suspend fun put(key: String, value: String)
    suspend fun get(key: String): String?
    suspend fun remove(key: String)
}
```

`core/storage/KeystoreSecretStore.kt`：

```kotlin
package com.milan.b01.core.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.secretDataStore by preferencesDataStore(name = "milan.secrets")

class KeystoreSecretStore(private val context: Context) : SecretStore {
    override suspend fun put(key: String, value: String) {
        context.secretDataStore.edit { prefs ->
            prefs[stringPreferencesKey(key)] = encrypt(value)
        }
    }

    override suspend fun get(key: String): String? {
        val stored = context.secretDataStore.data.first()[stringPreferencesKey(key)]
            ?: return null
        return runCatching { decrypt(stored) }.getOrNull()
    }

    override suspend fun remove(key: String) {
        context.secretDataStore.edit { prefs ->
            prefs.remove(stringPreferencesKey(key))
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore",
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteBuffer.allocate(1 + iv.size + ciphertext.size)
            .put(iv.size.toByte())
            .put(iv)
            .put(ciphertext)
            .array()
        return Base64.getEncoder().encodeToString(combined)
    }

    private fun decrypt(stored: String): String {
        val combined = Base64.getDecoder().decode(stored)
        val ivSize = combined[0].toInt()
        val iv = combined.copyOfRange(1, 1 + ivSize)
        val ciphertext = combined.copyOfRange(1 + ivSize, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private companion object {
        const val ALIAS = "milan.secret.v1"
    }
}
```

- [ ] **Step 4: 实现会话模型、存储与单飞续期**

`data/auth/Session.kt`：

```kotlin
package com.milan.b01.data.auth

import com.milan.b01.core.util.Redactor
import kotlinx.serialization.Serializable

@Serializable
data class Session(
    val phone: String,
    val accountId: String,
    val deviceId: String,
    val oldToken: String,
    val oldRefreshToken: String,
    val oldExpiresAtMs: Long,
    val accessToken: String,
    val gatewayRefreshToken: String,
    val gatewayExpiresAtMs: Long,
    val signKeyBase64: String,
) {
    val maskedPhone: String get() = Redactor.maskPhone(phone)
}
```

`data/auth/SessionStore.kt`：

```kotlin
package com.milan.b01.data.auth

import com.milan.b01.core.storage.SecretStore
import kotlinx.serialization.json.Json

interface SessionStore {
    suspend fun load(): Session?
    suspend fun save(session: Session)
    suspend fun clear()
}

class SessionStoreImpl(
    private val secrets: SecretStore,
    private val json: Json,
) : SessionStore {
    override suspend fun load(): Session? =
        secrets.get(KEY)?.let { raw ->
            runCatching { json.decodeFromString<Session>(raw) }.getOrNull()
        }

    override suspend fun save(session: Session) {
        secrets.put(KEY, json.encodeToString(Session.serializer(), session))
    }

    override suspend fun clear() {
        secrets.remove(KEY)
    }

    private companion object {
        const val KEY = "session.v1"
    }
}
```

`data/auth/SessionManager.kt`：

```kotlin
package com.milan.b01.data.auth

import com.milan.b01.core.crypto.PhoneCipher
import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.core.network.MilanApi
import com.milan.b01.core.network.Protocol
import com.milan.b01.core.util.Clock
import com.milan.b01.core.util.RealClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SessionManager(
    private val store: SessionStore,
    private val api: MilanApi,
    private val clock: Clock = RealClock,
    private val refreshMarginMs: Long = 5 * 60_000L,
    private val encryptPhone: (String) -> String = {
        PhoneCipher.encrypt(it, Protocol.RSA_PUBLIC_KEY)
    },
) {
    private val mutex = Mutex()

    @Volatile
    private var cached: Session? = null

    suspend fun load(): Session? =
        store.load().also { cached = it }

    suspend fun current(): Session? = cached ?: load()

    suspend fun save(session: Session) = mutex.withLock {
        store.save(session)
        cached = session
    }

    suspend fun clear() = mutex.withLock {
        store.clear()
        cached = null
    }

    suspend fun ensureFresh(): Session? {
        val session = current() ?: return null
        return if (session.gatewayExpiresAtMs - clock.nowMs() <= refreshMarginMs) {
            refresh() ?: session
        } else {
            session
        }
    }

    suspend fun refresh(force: Boolean = false): Session? = mutex.withLock {
        val current = store.load() ?: return@withLock null
        if (!force && current.gatewayExpiresAtMs - clock.nowMs() > refreshMarginMs) {
            cached = current
            return@withLock current
        }

        val gateway = api.refreshGateway(
            accessToken = current.accessToken,
            refreshToken = current.gatewayRefreshToken,
            signKeyBase64 = current.signKeyBase64,
            deviceId = current.deviceId,
        )
        val old = if (current.accountId.isNotBlank()) {
            runCatching {
                api.refreshOldToken(
                    accountId = current.accountId,
                    phoneCipher = encryptPhone(current.phone),
                    refreshToken = current.oldRefreshToken,
                    oldToken = current.oldToken,
                    deviceId = current.deviceId,
                )
            }.getOrNull()
        } else {
            null
        }

        val updated = current.copy(
            oldToken = old?.token ?: current.oldToken,
            oldRefreshToken = old?.refreshToken ?: current.oldRefreshToken,
            oldExpiresAtMs = old?.let {
                clock.nowMs() + (it.expiresInSeconds ?: 86_400L) * 1000
            } ?: current.oldExpiresAtMs,
            accessToken = gateway.accessToken,
            gatewayRefreshToken = gateway.refreshToken,
            gatewayExpiresAtMs = clock.nowMs() + (gateway.expiresInSeconds ?: 7_200L) * 1000,
            signKeyBase64 = gateway.signKeyBase64,
        )
        store.save(updated)
        cached = updated
        updated
    }

    suspend fun <T> withSession(
        allowRefresh: Boolean = true,
        block: suspend (Session) -> T,
    ): T {
        if (!allowRefresh) {
            val session = current()
                ?: throw ApiException(ApiError.AuthExpired, null, null, "登录已过期，请打开 App")
            return block(session)
        }

        val session = ensureFresh()
            ?: throw ApiException(ApiError.AuthExpired, null, null, "登录已过期，请重新登录")
        return try {
            block(session)
        } catch (first: ApiException) {
            if (first.kind != ApiError.AuthExpired) throw first
            val refreshed = refresh(force = true) ?: run {
                clear()
                throw first
            }
            try {
                block(refreshed)
            } catch (second: ApiException) {
                if (second.kind == ApiError.AuthExpired) clear()
                throw second
            }
        }
    }
}
```

- [ ] **Step 5: 运行 JVM 测试确认通过**

```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.milan.b01.data.auth.SessionManagerTest" \
  --tests "com.milan.b01.data.auth.SessionStoreImplTest" \
  --stacktrace
```

Expected: 全部通过。`second auth expired clears session` 用 `runCatching` 捕获异常，不嵌套 `runTest`。

- [ ] **Step 6: 连接真机后跑 Keystore 测试（可选，但 M1 验收必跑）**

```bash
adb devices
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.milan.b01.core.storage.KeystoreSecretStoreTest
```

Expected: 1 test passed。若无设备，记录“待真机验证”，不要声称已通过。

- [ ] **Step 7: 提交**

```bash
git add app/src/main/java/com/milan/b01/core/storage app/src/main/java/com/milan/b01/data/auth app/src/test/java/com/milan/b01 app/src/androidTest/java/com/milan/b01
git commit -m "feat: add keystore secret storage and single-flight session refresh"
```

---

### Task 9: 设备身份、登录仓库与短信登录

**Files:**
- Create: `app/src/main/java/com/milan/b01/data/auth/DeviceIdentity.kt`
- Create: `app/src/main/java/com/milan/b01/data/auth/SmDeviceIdProvider.kt`
- Create: `app/src/main/java/com/milan/b01/data/auth/AuthRepository.kt`
- Test: `app/src/test/java/com/milan/b01/data/auth/AuthRepositoryTest.kt`

**Interfaces:**
- Consumes: `MilanApi`、`SessionManager`、`PhoneCipher`、`Clock`、`Session`。
- Produces:
  - `DataStore<Preferences>` 扩展 `Context.deviceDataStore`
  - `DeviceIds(deviceId, smDeviceId)`、`interface DeviceIdsProvider { suspend fun ids(): DeviceIds }`
  - `DeviceIdentity : DeviceIdsProvider`
  - `fun interface SmDeviceIdProvider { suspend fun get(): String }`、`StoredSmDeviceIdProvider`
  - `interface AuthRepository { sendSms(phone): Result<Unit>; login(phone, code): Result<Session>; restore(): Session?; logout() }`
  - `DefaultAuthRepository(api, sessionManager, deviceIdsProvider, smDeviceIdProvider, clock)`

- [ ] **Step 1: 写失败测试**

`AuthRepositoryTest.kt`：

```kotlin
package com.milan.b01.data.auth

import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.core.network.dto.GatewayLoginResult
import com.milan.b01.testing.FakeClock
import com.milan.b01.testing.FakeMilanApi
import com.milan.b01.testing.InMemorySessionStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthRepositoryTest {
    private val clock = FakeClock()
    private val api = FakeMilanApi()
    private val sessionStore = InMemorySessionStore()
    private val sessionManager = SessionManager(sessionStore, api, clock)
    private val repository = DefaultAuthRepository(
        api = api,
        sessionManager = sessionManager,
        deviceIdsProvider = { DeviceIds("d".repeat(32), "s".repeat(32)) },
        smDeviceIdProvider = SmDeviceIdProvider { "s".repeat(32) },
        clock = clock,
        encryptPhone = { "cipher" },
    )

    @Test
    fun `send sms encrypts phone and uses device id`() = runTest {
        val result = repository.sendSms("13800138000")

        assertTrue(result.isSuccess)
        assertNotNull(api.lastSmsPhoneCipher)
        assertTrue(api.lastSmsPhoneCipher!!.matches(Regex("^[A-Za-z0-9_-]+$")))
        assertEquals("d".repeat(32), api.lastDeviceId)
    }

    @Test
    fun `login stores gateway session`() = runTest {
        val result = repository.login("13800138000", "123456")

        assertTrue(result.isSuccess)
        val session = result.getOrThrow()
        assertEquals("new-access-token", session.accessToken)
        assertEquals("old-token", session.oldToken)
        assertEquals(clock.now + 7_200_000L, session.gatewayExpiresAtMs)
        assertEquals(session, sessionStore.session)
    }

    @Test
    fun `gateway failure does not save session`() = runTest {
        val failingApi = object : FakeMilanApi() {
            override suspend fun exchangeGateway(
                phone: String,
                oldToken: String,
                deviceId: String,
            ): GatewayLoginResult = throw ApiException(ApiError.Server, 500, null, "boom")
        }
        val manager = SessionManager(sessionStore, failingApi, clock)
        val repo = DefaultAuthRepository(
            api = failingApi,
            sessionManager = manager,
            deviceIdsProvider = { DeviceIds("d".repeat(32), "s".repeat(32)) },
            smDeviceIdProvider = SmDeviceIdProvider { "s".repeat(32) },
            clock = clock,
            encryptPhone = { "cipher" },
        )

        val result = repo.login("13800138000", "123456")

        assertTrue(result.isFailure)
        assertNull(sessionStore.session)
    }

    @Test
    fun `logout clears session`() = runTest {
        repository.login("13800138000", "123456")
        repository.logout()
        assertNull(sessionStore.session)
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.data.auth.AuthRepositoryTest" --stacktrace
```

Expected: 编译失败，`DeviceIdentity`、`DefaultAuthRepository` 等不存在。

- [ ] **Step 3: 实现设备身份**

`DeviceIdentity.kt`：

```kotlin
package com.milan.b01.data.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.security.SecureRandom

val Context.deviceDataStore: DataStore<Preferences> by preferencesDataStore(name = "milan.device")

data class DeviceIds(
    val deviceId: String,
    val smDeviceId: String,
)

fun interface DeviceIdsProvider {
    suspend fun ids(): DeviceIds
}

class DeviceIdentity(
    private val dataStore: DataStore<Preferences>,
) : DeviceIdsProvider {
    override suspend fun ids(): DeviceIds {
        val prefs = dataStore.data.first()
        val deviceId = prefs[DEVICE_ID]
        val smDeviceId = prefs[SM_DEVICE_ID]
        if (deviceId != null && smDeviceId != null) {
            return DeviceIds(deviceId, smDeviceId)
        }
        val created = DeviceIds(randomHex32(), randomHex32())
        dataStore.edit { prefs ->
            prefs[DEVICE_ID] = created.deviceId
            prefs[SM_DEVICE_ID] = created.smDeviceId
        }
        return created
    }

    private fun randomHex32(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        val DEVICE_ID = stringPreferencesKey("device_id")
        val SM_DEVICE_ID = stringPreferencesKey("sm_device_id")
    }
}
```

`SmDeviceIdProvider.kt`：

```kotlin
package com.milan.b01.data.auth

fun interface SmDeviceIdProvider {
    suspend fun get(): String
}

class StoredSmDeviceIdProvider(
    private val deviceIds: DeviceIdsProvider,
) : SmDeviceIdProvider {
    override suspend fun get(): String = deviceIds.ids().smDeviceId
}
```

- [ ] **Step 4: 实现登录仓库**

`AuthRepository.kt`：

```kotlin
package com.milan.b01.data.auth

import com.milan.b01.core.crypto.PhoneCipher
import com.milan.b01.core.network.MilanApi
import com.milan.b01.core.network.Protocol
import com.milan.b01.core.util.Clock
import com.milan.b01.core.util.RealClock

interface AuthRepository {
    suspend fun sendSms(phone: String): Result<Unit>
    suspend fun login(phone: String, code: String): Result<Session>
    suspend fun restore(): Session?
    suspend fun logout()
}

class DefaultAuthRepository(
    private val api: MilanApi,
    private val sessionManager: SessionManager,
    private val deviceIdsProvider: DeviceIdsProvider,
    private val smDeviceIdProvider: SmDeviceIdProvider,
    private val clock: Clock = RealClock,
    private val encryptPhone: (String) -> String = {
        PhoneCipher.encrypt(it, Protocol.RSA_PUBLIC_KEY)
    },
) : AuthRepository {

    override suspend fun sendSms(phone: String): Result<Unit> = runCatching {
        val ids = deviceIdsProvider.ids()
        api.sendSms(encryptPhone(phone), ids.deviceId)
    }

    override suspend fun login(phone: String, code: String): Result<Session> = runCatching {
        val ids = deviceIdsProvider.ids()
        val old = api.login(
            phoneCipher = encryptPhone(phone),
            smsCode = code,
            deviceId = ids.deviceId,
            smDeviceId = smDeviceIdProvider.get(),
        )
        val gateway = api.exchangeGateway(
            phone = phone,
            oldToken = old.token,
            deviceId = ids.deviceId,
        )
        val now = clock.nowMs()
        val session = Session(
            phone = phone,
            accountId = old.accountId,
            deviceId = ids.deviceId,
            oldToken = old.token,
            oldRefreshToken = old.refreshToken,
            oldExpiresAtMs = now + (old.expiresInSeconds ?: 86_400L) * 1000,
            accessToken = gateway.accessToken,
            gatewayRefreshToken = gateway.refreshToken,
            gatewayExpiresAtMs = now + (gateway.expiresInSeconds ?: 7_200L) * 1000,
            signKeyBase64 = gateway.signKeyBase64,
        )
        sessionManager.save(session)
        session
    }

    override suspend fun restore(): Session? = sessionManager.load()

    override suspend fun logout() = sessionManager.clear()
}
```

- [ ] **Step 5: 运行测试确认通过**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.data.auth.AuthRepositoryTest" --stacktrace
```

Expected: 全部通过。

- [ ] **Step 6: 提交**

```bash
git add app/src/main/java/com/milan/b01/data/auth app/src/test/java/com/milan/b01/data/auth
git commit -m "feat: add device identity and SMS login repository"
```

---

### Task 10: Room 离线快照、信号映射、车辆与车况仓库

**Files:**
- Create: `app/src/main/java/com/milan/b01/core/storage/VehicleEntity.kt`
- Create: `app/src/main/java/com/milan/b01/core/storage/StatusSnapshotEntity.kt`
- Create: `app/src/main/java/com/milan/b01/core/storage/VehicleDao.kt`
- Create: `app/src/main/java/com/milan/b01/core/storage/StatusDao.kt`
- Create: `app/src/main/java/com/milan/b01/core/storage/MilanDatabase.kt`
- Create: `app/src/main/java/com/milan/b01/data/vehicle/SignalTable.kt`
- Create: `app/src/main/java/com/milan/b01/data/vehicle/StatusMapper.kt`
- Create: `app/src/main/java/com/milan/b01/data/vehicle/RouteResolver.kt`
- Create: `app/src/main/java/com/milan/b01/data/vehicle/VehicleRepository.kt`
- Create: `app/src/main/java/com/milan/b01/data/vehicle/StatusRepository.kt`
- Test: `app/src/test/java/com/milan/b01/data/vehicle/StatusMapperTest.kt`
- Test: `app/src/test/java/com/milan/b01/data/vehicle/VehicleRepositoryTest.kt`
- Test: `app/src/test/java/com/milan/b01/data/vehicle/StatusRepositoryTest.kt`
- Test: `app/src/test/java/com/milan/b01/core/storage/MilanDatabaseTest.kt`

**Interfaces:**
- Consumes: `MilanApi`、`SessionManager`、`VehicleStatus`、`ChargeState`、`ApiException`、`Clock`、`VehicleDto`。
- Produces:
  - `MilanDatabase`、`vehicleDao()`、`statusDao()`
  - `SignalTable`（已核实的信号 ID）
  - `StatusMapper.map(vin, capturedAt, signalMap): VehicleStatus`
  - `RouteResolver.resolve(session, vin): String`
  - `interface VehicleRepository { observe(): Flow<List<Vehicle>>; refresh(): Result<List<Vehicle>>; select(vin); selected(): Vehicle?; clearLocalData() }`、`DefaultVehicleRepository`
  - `interface StatusRepository { observe(vin): Flow<VehicleStatus?>; refresh(vin): Result<VehicleStatus>; clearCache() }`、`DefaultStatusRepository`

- [ ] **Step 1: 写失败测试**

`StatusMapperTest.kt`：

```kotlin
package com.milan.b01.data.vehicle

import com.milan.b01.core.model.ChargeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatusMapperTest {
    @Test
    fun `maps verified signals`() {
        val raw = mapOf(
            "1204" to "82",
            "3257" to "410",
            "3260" to "390",
            "1318" to "12345.6",
            "1010" to "P",
            "1349" to "23.5",
            "1298" to "1",
            "1149" to "1",
            "1177" to "380.0",
            "1178" to "-20.0",
            "1200" to "45",
            "2646" to "2.4",
            "2653" to "2.5",
            "2660" to "2.3",
            "2667" to "2.6",
            "3636" to "1",
            "3724" to "120.1",
            "3725" to "30.2",
            "9999" to "unknown-signal",
        )

        val status = StatusMapper.map("VIN", 1_000L, raw)

        assertEquals(82, status.soc)
        assertEquals(390, status.rangeKm)
        assertEquals(12345.6, status.odometerKm!!, 0.001)
        assertEquals("P", status.gear)
        assertEquals(23.5, status.insideTempC!!, 0.001)
        assertEquals(true, status.locked)
        assertEquals(ChargeState.CHARGING, status.chargeState)
        assertEquals(7.6, status.chargePowerKw!!, 0.001)
        assertEquals(45, status.chargeRemainMinutes)
        assertEquals(listOf(2.4, 2.5, 2.3, 2.6), status.tirePressuresBar)
        assertEquals(120.1, status.longitude!!, 0.001)
        assertEquals(30.2, status.latitude!!, 0.001)
        assertEquals("unknown-signal", status.raw["9999"])
    }

    @Test
    fun `missing signals stay null or unknown`() {
        val status = StatusMapper.map("VIN", 1_000L, emptyMap())

        assertNull(status.soc)
        assertNull(status.rangeKm)
        assertNull(status.locked)
        assertNull(status.chargePowerKw)
        assertEquals(ChargeState.UNKNOWN, status.chargeState)
        assertEquals(emptyList<Double>(), status.tirePressuresBar)
    }

    @Test
    fun `charge state covers pause scheduled and fault`() {
        assertEquals(ChargeState.PAUSED, StatusMapper.map("V", 0, mapOf("1149" to "6")).chargeState)
        assertEquals(ChargeState.SCHEDULED, StatusMapper.map("V", 0, mapOf("1149" to "4")).chargeState)
        assertEquals(ChargeState.FAULT, StatusMapper.map("V", 0, mapOf("1149" to "3")).chargeState)
        assertEquals(ChargeState.FINISHED, StatusMapper.map("V", 0, mapOf("1149" to "2")).chargeState)
    }
}
```

`VehicleRepositoryTest.kt`：

```kotlin
package com.milan.b01.data.vehicle

import com.milan.b01.core.network.dto.VehicleDto
import com.milan.b01.core.storage.VehicleDao
import com.milan.b01.core.storage.VehicleEntity
import com.milan.b01.testing.FakeClock
import com.milan.b01.testing.FakeMilanApi
import com.milan.b01.testing.InMemorySessionStore
import com.milan.b01.testing.testSession
import com.milan.b01.data.auth.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeVehicleDao : VehicleDao {
    val items = mutableMapOf<String, VehicleEntity>()
    var selectedVin: String? = null

    override fun observeAll(): Flow<List<VehicleEntity>> = flowOf(items.values.toList())

    override suspend fun upsertAll(items: List<VehicleEntity>) {
        items.forEach { this.items[it.vin] = it }
    }

    override suspend fun select(vin: String) {
        selectedVin = vin
        val updated = items.mapValues { (_, value) -> value.copy(lastSelected = value.vin == vin) }
        items.clear()
        items.putAll(updated)
    }

    override suspend fun selected(): VehicleEntity? = items[selectedVin]

    override suspend fun clear() {
        items.clear()
        selectedVin = null
    }
}

class VehicleRepositoryTest {
    @Test
    fun `refresh stores vehicles and selects first`() = runTest {
        val clock = FakeClock()
        val api = object : FakeMilanApi() {
            override suspend fun listVehicles(
                accessToken: String,
                signKeyBase64: String,
                deviceId: String,
            ): List<VehicleDto> = listOf(
                VehicleDto("L1234567890123456", "B01", "我的 B01", null, true, null),
                VehicleDto("L9876543210987654", "C11", "家里的 C11", null, true, null),
            )
        }
        val dao = FakeVehicleDao()
        val manager = SessionManager(InMemorySessionStore(testSession(now = clock.now)), api, clock)
        val repository = DefaultVehicleRepository(api, manager, dao, clock)

        val result = repository.refresh()

        assertTrue(result.isSuccess)
        assertEquals(2, result.getOrThrow().size)
        assertEquals("L1234567890123456", repository.selected()!!.vin)
        assertEquals("L1234567890123456", dao.selectedVin)
    }

    @Test
    fun `observe maps entities`() = runTest {
        val dao = FakeVehicleDao()
        dao.upsertAll(
            listOf(
                VehicleEntity(
                    vin = "VIN1",
                    carType = "B01",
                    name = "B01",
                    licensePlate = null,
                    isOwner = true,
                    funcConfigJson = "{}",
                    lastSelected = true,
                    updatedAt = 1,
                )
            )
        )
        val repository = DefaultVehicleRepository(FakeMilanApi(), SessionManager(InMemorySessionStore(), FakeMilanApi()), dao)

        val vehicles = repository.observe()
        assertEquals("B01", vehicles.first().first().carType)
    }
}
```

`StatusRepositoryTest.kt`：

```kotlin
package com.milan.b01.data.vehicle

import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.core.network.dto.RouteDto
import com.milan.b01.core.network.dto.SignalResponse
import com.milan.b01.core.storage.StatusDao
import com.milan.b01.core.storage.StatusSnapshotEntity
import com.milan.b01.testing.FakeClock
import com.milan.b01.testing.FakeMilanApi
import com.milan.b01.testing.InMemorySessionStore
import com.milan.b01.testing.testSession
import com.milan.b01.data.auth.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeStatusDao : StatusDao {
    var latest: StatusSnapshotEntity? = null
    val inserted = mutableListOf<StatusSnapshotEntity>()
    var prunedBefore: Long? = null

    override fun observeLatest(vin: String): Flow<StatusSnapshotEntity?> = flowOf(latest)
    override suspend fun latest(vin: String): StatusSnapshotEntity? = latest
    override suspend fun insert(snapshot: StatusSnapshotEntity): Long {
        inserted += snapshot
        latest = snapshot
        return snapshot.id
    }
    override suspend fun prune(cutoff: Long) { prunedBefore = cutoff }
    override suspend fun clear() {
        inserted.clear()
        latest = null
    }
}

class StatusRepositoryTest {
    @Test
    fun `refresh stores snapshot`() = runTest {
        val clock = FakeClock()
        val api = object : FakeMilanApi() {
            override suspend fun getRoute(
                accessToken: String,
                signKeyBase64: String,
                deviceId: String,
                vin: String,
            ): RouteDto = RouteDto("https://region.example.com", null)

            override suspend fun getStatus(
                baseUrl: String,
                accessToken: String,
                signKeyBase64: String,
                deviceId: String,
                vin: String,
            ): SignalResponse = SignalResponse(mapOf("1204" to "55", "1298" to "0"), null)
        }
        val dao = FakeStatusDao()
        val manager = SessionManager(InMemorySessionStore(testSession(now = clock.now)), api, clock)
        val repository = DefaultStatusRepository(api, manager, RouteResolver(api, clock), dao, clock)

        val result = repository.refresh("VIN")

        assertTrue(result.isSuccess)
        assertEquals(55, result.getOrThrow().soc)
        assertEquals(false, result.getOrThrow().locked)
        assertEquals(1, dao.inserted.size)
        assertEquals(clock.now, dao.inserted.first().capturedAt)
    }

    @Test
    fun `empty signal map is asleep and does not overwrite`() = runTest {
        val clock = FakeClock()
        val api = object : FakeMilanApi() {
            override suspend fun getRoute(
                accessToken: String,
                signKeyBase64: String,
                deviceId: String,
                vin: String,
            ): RouteDto = RouteDto("https://region.example.com", null)

            override suspend fun getStatus(
                baseUrl: String,
                accessToken: String,
                signKeyBase64: String,
                deviceId: String,
                vin: String,
            ): SignalResponse = SignalResponse(emptyMap(), null)
        }
        val dao = FakeStatusDao()
        val manager = SessionManager(InMemorySessionStore(testSession(now = clock.now)), api, clock)
        val repository = DefaultStatusRepository(api, manager, RouteResolver(api, clock), dao, clock)

        val result = repository.refresh("VIN")

        assertTrue(result.isFailure)
        assertEquals(ApiError.VehicleAsleep, (result.exceptionOrNull() as ApiException).kind)
        assertEquals(0, dao.inserted.size)
    }
}
```

`MilanDatabaseTest.kt`：

```kotlin
package com.milan.b01.core.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MilanDatabaseTest {
    private lateinit var database: MilanDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, MilanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `inserts and observes latest snapshot`() = runTest {
        val dao = database.statusDao()
        dao.insert(snapshot(capturedAt = 100, soc = 40))
        dao.insert(snapshot(capturedAt = 200, soc = 50))

        assertEquals(50, dao.observeLatest("VIN").first()!!.soc)
        assertEquals(200L, dao.latest("VIN")!!.capturedAt)
    }

    @Test
    fun `prunes old snapshots`() = runTest {
        val dao = database.statusDao()
        dao.insert(snapshot(capturedAt = 100, soc = 40))
        dao.insert(snapshot(capturedAt = 300, soc = 50))
        dao.prune(200)

        assertEquals(300, dao.latest("VIN")!!.capturedAt)
    }

    private fun snapshot(capturedAt: Long, soc: Int) = StatusSnapshotEntity(
        vin = "VIN",
        capturedAt = capturedAt,
        soc = soc,
        rangeKm = 300,
        odometerKm = 1000.0,
        insideTempC = 20.0,
        outsideTempC = null,
        locked = true,
        gear = "P",
        chargeState = "IDLE",
        chargePowerKw = null,
        chargeRemainMinutes = null,
        tiresJson = "[]",
        latitude = null,
        longitude = null,
        rawJson = "{}",
    )
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.milan.b01.data.vehicle.StatusMapperTest" \
  --tests "com.milan.b01.data.vehicle.VehicleRepositoryTest" \
  --tests "com.milan.b01.data.vehicle.StatusRepositoryTest" \
  --tests "com.milan.b01.core.storage.MilanDatabaseTest" \
  --stacktrace
```

Expected: 编译失败，Entity/DAO/Repository 不存在。

- [ ] **Step 3: 实现 Room 实体、DAO 与数据库**

`VehicleEntity.kt`：

```kotlin
package com.milan.b01.core.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "vehicles")
data class VehicleEntity(
    @PrimaryKey val vin: String,
    val carType: String,
    val name: String,
    val licensePlate: String?,
    val isOwner: Boolean,
    val funcConfigJson: String,
    val lastSelected: Boolean,
    val updatedAt: Long,
)
```

`StatusSnapshotEntity.kt`：

```kotlin
package com.milan.b01.core.storage

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "status_snapshots",
    indices = [Index(value = ["vin", "capturedAt"])],
)
data class StatusSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vin: String,
    val capturedAt: Long,
    val soc: Int?,
    val rangeKm: Int?,
    val odometerKm: Double?,
    val insideTempC: Double?,
    val outsideTempC: Double?,
    val locked: Boolean?,
    val gear: String?,
    val chargeState: String,
    val chargePowerKw: Double?,
    val chargeRemainMinutes: Int?,
    val tiresJson: String,
    val latitude: Double?,
    val longitude: Double?,
    val rawJson: String,
)
```

`VehicleDao.kt`：

```kotlin
package com.milan.b01.core.storage

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles ORDER BY lastSelected DESC, updatedAt DESC")
    fun observeAll(): Flow<List<VehicleEntity>>

    @Upsert
    suspend fun upsertAll(items: List<VehicleEntity>)

    @Query("UPDATE vehicles SET lastSelected = CASE WHEN vin = :vin THEN 1 ELSE 0 END")
    suspend fun select(vin: String)

    @Query("SELECT * FROM vehicles WHERE lastSelected = 1 LIMIT 1")
    suspend fun selected(): VehicleEntity?

    @Query("DELETE FROM vehicles")
    suspend fun clear()
}
```

`StatusDao.kt`：

```kotlin
package com.milan.b01.core.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface StatusDao {
    @Query("SELECT * FROM status_snapshots WHERE vin = :vin ORDER BY capturedAt DESC LIMIT 1")
    fun observeLatest(vin: String): Flow<StatusSnapshotEntity?>

    @Query("SELECT * FROM status_snapshots WHERE vin = :vin ORDER BY capturedAt DESC LIMIT 1")
    suspend fun latest(vin: String): StatusSnapshotEntity?

    @Insert
    suspend fun insert(snapshot: StatusSnapshotEntity): Long

    @Query("DELETE FROM status_snapshots WHERE capturedAt < :cutoff")
    suspend fun prune(cutoff: Long)

    @Query("DELETE FROM status_snapshots")
    suspend fun clear()
}
```

`MilanDatabase.kt`：

```kotlin
package com.milan.b01.core.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [VehicleEntity::class, StatusSnapshotEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class MilanDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao
    abstract fun statusDao(): StatusDao

    companion object {
        fun create(context: Context): MilanDatabase =
            Room.databaseBuilder(context, MilanDatabase::class.java, "milan.db")
                .build()
    }
}
```

- [ ] **Step 4: 实现信号表与映射**

`SignalTable.kt`（ID 来自公开协议文档，已核对）：

```kotlin
package com.milan.b01.data.vehicle

object SignalTable {
    const val SOC = "1204"
    const val PRECISE_SOC = "100003"
    const val RANGE_CLTC = "3257"
    const val RANGE_DYNAMIC = "3260"
    const val ODOMETER = "1318"
    const val GEAR = "1010"
    const val INSIDE_TEMP = "1349"

    const val LOCK = "1298"
    const val CHARGE_STATE = "1149"
    const val CHARGE_REMAIN_MINUTES = "1200"
    const val BATTERY_VOLTAGE = "1177"
    const val BATTERY_CURRENT = "1178"
    const val SENTRY = "3636"

    const val TIRE_FL = "2646"
    const val TIRE_FR = "2653"
    const val TIRE_RL = "2660"
    const val TIRE_RR = "2667"

    const val LONGITUDE = "3724"
    const val LATITUDE = "3725"

    const val AC_SWITCH = "1938"
    const val AC_SET_TEMP = "2183"
    const val AC_SET_TEMP_RIGHT = "2184"
    const val DRIVER_SEAT_HEAT = "2100"
    const val DRIVER_SEAT_VENT = "2101"
    const val PASSENGER_SEAT_HEAT = "2118"
    const val PASSENGER_SEAT_VENT = "2119"
    const val STEERING_WHEEL_HEAT = "1816"

    const val WINDOW_FL = "1693"
    const val WINDOW_FR = "1694"
    const val WINDOW_RL = "1695"
    const val WINDOW_RR = "1696"
}
```

`StatusMapper.kt`：

```kotlin
package com.milan.b01.data.vehicle

import com.milan.b01.core.model.ChargeState
import com.milan.b01.core.model.VehicleStatus
import kotlin.math.abs

object StatusMapper {
    fun map(vin: String, capturedAt: Long, signalMap: Map<String, String>): VehicleStatus {
        val chargeState = parseChargeState(value(signalMap, SignalTable.CHARGE_STATE))
        val voltage = double(signalMap, SignalTable.BATTERY_VOLTAGE)
        val current = double(signalMap, SignalTable.BATTERY_CURRENT)
        val power = if (
            chargeState == ChargeState.CHARGING &&
            voltage != null &&
            current != null
        ) {
            abs(voltage * current) / 1000.0
        } else {
            null
        }

        return VehicleStatus(
            vin = vin,
            capturedAt = capturedAt,
            soc = int(signalMap, SignalTable.SOC),
            rangeKm = int(signalMap, SignalTable.RANGE_DYNAMIC)
                ?: int(signalMap, SignalTable.RANGE_CLTC),
            odometerKm = double(signalMap, SignalTable.ODOMETER),
            insideTempC = double(signalMap, SignalTable.INSIDE_TEMP),
            outsideTempC = null,
            locked = bool01(value(signalMap, SignalTable.LOCK)),
            gear = value(signalMap, SignalTable.GEAR),
            chargeState = chargeState,
            chargePowerKw = power,
            chargeRemainMinutes = int(signalMap, SignalTable.CHARGE_REMAIN_MINUTES),
            tirePressuresBar = listOf(
                SignalTable.TIRE_FL,
                SignalTable.TIRE_FR,
                SignalTable.TIRE_RL,
                SignalTable.TIRE_RR,
            ).mapNotNull { double(signalMap, it) },
            latitude = double(signalMap, SignalTable.LATITUDE),
            longitude = double(signalMap, SignalTable.LONGITUDE),
            raw = signalMap,
        )
    }

    private fun value(map: Map<String, String>, key: String): String? =
        map[key]?.trim()?.takeIf(String::isNotEmpty)

    private fun int(map: Map<String, String>, key: String): Int? =
        value(map, key)?.toDoubleOrNull()?.toInt()

    private fun double(map: Map<String, String>, key: String): Double? =
        value(map, key)?.toDoubleOrNull()

    private fun bool01(raw: String?): Boolean? = when (raw) {
        "1", "true" -> true
        "0", "false" -> false
        else -> null
    }

    private fun parseChargeState(raw: String?): ChargeState = when (raw?.toIntOrNull()) {
        0 -> ChargeState.IDLE
        1 -> ChargeState.CHARGING
        2 -> ChargeState.FINISHED
        3 -> ChargeState.FAULT
        4 -> ChargeState.SCHEDULED
        6 -> ChargeState.PAUSED
        else -> ChargeState.UNKNOWN
    }
}
```

- [ ] **Step 5: 实现路由解析与两个仓库**

`RouteResolver.kt`：

```kotlin
package com.milan.b01.data.vehicle

import com.milan.b01.core.network.MilanApi
import com.milan.b01.core.util.Clock
import com.milan.b01.data.auth.Session
import java.util.concurrent.ConcurrentHashMap

class RouteResolver(
    private val api: MilanApi,
    private val clock: Clock,
) {
    private data class Cached(val baseUrl: String, val atMs: Long)

    private val cache = ConcurrentHashMap<String, Cached>()

    suspend fun resolve(session: Session, vin: String): String {
        val cached = cache[vin]
        if (cached != null && clock.nowMs() - cached.atMs < 30 * 60_000L) {
            return cached.baseUrl
        }
        val route = api.getRoute(
            accessToken = session.accessToken,
            signKeyBase64 = session.signKeyBase64,
            deviceId = session.deviceId,
            vin = vin,
        )
        val baseUrl = route.appRegion
            .let { if (it.startsWith("http")) it else "https://$it" }
            .trimEnd('/')
        cache[vin] = Cached(baseUrl, clock.nowMs())
        return baseUrl
    }
}
```

`VehicleRepository.kt`：

```kotlin
package com.milan.b01.data.vehicle

import com.milan.b01.core.model.Vehicle
import com.milan.b01.core.model.VehicleCapabilities
import com.milan.b01.core.network.MilanApi
import com.milan.b01.core.network.dto.VehicleDto
import com.milan.b01.core.storage.VehicleDao
import com.milan.b01.core.storage.VehicleEntity
import com.milan.b01.core.util.Clock
import com.milan.b01.core.util.RealClock
import com.milan.b01.data.auth.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface VehicleRepository {
    fun observe(): Flow<List<Vehicle>>
    suspend fun refresh(): Result<List<Vehicle>>
    suspend fun select(vin: String)
    suspend fun selected(): Vehicle?
    suspend fun clearLocalData()
}

class DefaultVehicleRepository(
    private val api: MilanApi,
    private val sessionManager: SessionManager,
    private val dao: VehicleDao,
    private val clock: Clock = RealClock,
) : VehicleRepository {

    override fun observe(): Flow<List<Vehicle>> =
        dao.observeAll().map { entities -> entities.map(VehicleEntity::toDomain) }

    override suspend fun refresh(): Result<List<Vehicle>> = runCatching {
        sessionManager.withSession { session ->
            val dtos = api.listVehicles(
                accessToken = session.accessToken,
                signKeyBase64 = session.signKeyBase64,
                deviceId = session.deviceId,
            )
            val selectedVin = dao.selected()?.vin
            val entities = dtos.map {
                it.toEntity(clock.nowMs(), lastSelected = it.vin == selectedVin)
            }
            dao.upsertAll(entities)
            val target = selectedVin?.takeIf { vin -> entities.any { it.vin == vin } }
                ?: entities.firstOrNull()?.vin
            if (target != null) dao.select(target)
            entities.map(VehicleEntity::toDomain)
        }
    }

    override suspend fun select(vin: String) = dao.select(vin)

    override suspend fun selected(): Vehicle? = dao.selected()?.toDomain()

    override suspend fun clearLocalData() = dao.clear()
}

private fun VehicleDto.toEntity(now: Long, lastSelected: Boolean): VehicleEntity = VehicleEntity(
    vin = vin,
    carType = carType,
    name = name.ifBlank { carType.ifBlank { "我的车辆" } },
    licensePlate = licensePlate,
    isOwner = isOwner,
    funcConfigJson = funcConfig?.toString() ?: "{}",
    lastSelected = lastSelected,
    updatedAt = now,
)

private fun VehicleEntity.toDomain(): Vehicle = Vehicle(
    vin = vin,
    carType = carType,
    name = name,
    licensePlate = licensePlate,
    isOwner = isOwner,
    capabilities = CapabilityParser.parse(funcConfigJson),
)

private object CapabilityParser {
    fun parse(raw: String): VehicleCapabilities {
        if (raw.isBlank()) return VehicleCapabilities()
        val text = raw.lowercase()
        return VehicleCapabilities(
            seatHeating = "seatheat" in text || "seat_heat" in text,
            seatVentilation = "seatvent" in text || "seat_vent" in text,
            sentry = "sentry" in text || "guard" in text,
            frunk = "frunk" in text || "fronttrunk" in text || "front_trunk" in text,
            powerTrunk = "powertrunk" in text || "electrictrunk" in text,
        )
    }
}
```

`StatusRepository.kt`：

```kotlin
package com.milan.b01.data.vehicle

import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.core.model.ChargeState
import com.milan.b01.core.model.VehicleStatus
import com.milan.b01.core.network.MilanApi
import com.milan.b01.core.storage.StatusDao
import com.milan.b01.core.storage.StatusSnapshotEntity
import com.milan.b01.core.util.Clock
import com.milan.b01.core.util.RealClock
import com.milan.b01.data.auth.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface StatusRepository {
    fun observe(vin: String): Flow<VehicleStatus?>
    suspend fun refresh(vin: String): Result<VehicleStatus>
    suspend fun clearCache()
}

private val statusJson = Json { ignoreUnknownKeys = true; isLenient = true }

class DefaultStatusRepository(
    private val api: MilanApi,
    private val sessionManager: SessionManager,
    private val routeResolver: RouteResolver,
    private val dao: StatusDao,
    private val clock: Clock = RealClock,
) : StatusRepository {

    override fun observe(vin: String): Flow<VehicleStatus?> =
        dao.observeLatest(vin).map { it?.toDomain() }

    override suspend fun refresh(vin: String): Result<VehicleStatus> = runCatching {
        sessionManager.withSession { session ->
            val baseUrl = routeResolver.resolve(session, vin)
            val response = api.getStatus(
                baseUrl = baseUrl,
                accessToken = session.accessToken,
                signKeyBase64 = session.signKeyBase64,
                deviceId = session.deviceId,
                vin = vin,
            )
            if (response.signalMap.isEmpty()) {
                throw ApiException(
                    ApiError.VehicleAsleep,
                    null,
                    null,
                    "车辆可能处于休眠状态，请稍后刷新",
                )
            }
            val status = StatusMapper.map(vin, clock.nowMs(), response.signalMap)
            dao.insert(status.toEntity())
            dao.prune(clock.nowMs() - 30L * 24 * 60 * 60 * 1000)
            status
        }
    }

    override suspend fun clearCache() = dao.clear()
}

private fun VehicleStatus.toEntity(): StatusSnapshotEntity = StatusSnapshotEntity(
    vin = vin,
    capturedAt = capturedAt,
    soc = soc,
    rangeKm = rangeKm,
    odometerKm = odometerKm,
    insideTempC = insideTempC,
    outsideTempC = outsideTempC,
    locked = locked,
    gear = gear,
    chargeState = chargeState.name,
    chargePowerKw = chargePowerKw,
    chargeRemainMinutes = chargeRemainMinutes,
    tiresJson = statusJson.encodeToString(tirePressuresBar),
    latitude = latitude,
    longitude = longitude,
    rawJson = statusJson.encodeToString(raw),
)

private fun StatusSnapshotEntity.toDomain(): VehicleStatus = VehicleStatus(
    vin = vin,
    capturedAt = capturedAt,
    soc = soc,
    rangeKm = rangeKm,
    odometerKm = odometerKm,
    insideTempC = insideTempC,
    outsideTempC = outsideTempC,
    locked = locked,
    gear = gear,
    chargeState = runCatching { ChargeState.valueOf(chargeState) }
        .getOrDefault(ChargeState.UNKNOWN),
    chargePowerKw = chargePowerKw,
    chargeRemainMinutes = chargeRemainMinutes,
    tirePressuresBar = runCatching {
        statusJson.decodeFromString<List<Double>>(tiresJson)
    }.getOrDefault(emptyList()),
    latitude = latitude,
    longitude = longitude,
    raw = runCatching {
        statusJson.decodeFromString<Map<String, String>>(rawJson)
    }.getOrDefault(emptyMap()),
)
```

- [ ] **Step 6: 运行测试确认通过**

```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.milan.b01.data.vehicle.StatusMapperTest" \
  --tests "com.milan.b01.data.vehicle.VehicleRepositoryTest" \
  --tests "com.milan.b01.data.vehicle.StatusRepositoryTest" \
  --tests "com.milan.b01.core.storage.MilanDatabaseTest" \
  --stacktrace
```

Expected: 全部通过。若 Robolectric 首次运行下载 android-all 依赖，耐心等待；不得把下载缓存提交到仓库。

- [ ] **Step 7: 提交**

```bash
git add app/src/main/java/com/milan/b01/core/storage app/src/main/java/com/milan/b01/data/vehicle app/src/test/java/com/milan/b01/core/storage app/src/test/java/com/milan/b01/data/vehicle
git commit -m "feat: add offline status snapshots and vehicle repositories"
```

### Task 11: 主题扩展与基础组件

**Files:**
- Create: `app/src/main/java/com/milan/b01/ui/theme/Color.kt`
- Create: `app/src/main/java/com/milan/b01/ui/theme/Type.kt`
- Create: `app/src/main/java/com/milan/b01/ui/theme/Shape.kt`
- Modify: `app/src/main/java/com/milan/b01/ui/theme/MilanTheme.kt`
- Create: `app/src/main/java/com/milan/b01/core/util/Formatters.kt`
- Create: `app/src/main/java/com/milan/b01/ui/components/StateView.kt`
- Create: `app/src/main/java/com/milan/b01/ui/components/BatteryRing.kt`
- Create: `app/src/main/java/com/milan/b01/ui/components/StatusCard.kt`
- Create: `app/src/main/java/com/milan/b01/ui/components/QuickAction.kt`
- Create: `app/src/main/java/com/milan/b01/ui/components/CarHero.kt`
- Test: `app/src/test/java/com/milan/b01/core/util/FormattersTest.kt`
- Test: `app/src/androidTest/java/com/milan/b01/ui/components/ComponentTest.kt`

**Interfaces:**
- Consumes: `VehicleStatus`、`ChargeState`（Task 6）；`MilanBackground` 等颜色（Task 1）。
- Produces:
  - `MilanTypography`、`MilanShapes`、`CardShape`、`ButtonShape`、`MilanTheme`
  - `Formatters.soc(Int?)`、`range(Int?)`、`temp(Double?)`、`tire(Double)`、`odometer(Double?)`、`updatedAt(Long?, Long)`、`chargeLabel(ChargeState, Double?, Int?)`
  - `LoadingView()`、`ErrorView(message, actionLabel, onAction)`、`StatusBadge(text, color)`
  - `BatteryRing(percent, rangeKm)`、`StatusCard(title, value, detail)`、`QuickAction(label, enabled, loading, onClick)`、`CarHero(locked)`

- [ ] **Step 1: 写失败测试**

`FormattersTest.kt`：

```kotlin
package com.milan.b01.core.util

import com.milan.b01.core.model.ChargeState
import org.junit.Assert.assertEquals
import org.junit.Test

class FormattersTest {
    @Test
    fun `soc and range`() {
        assertEquals("83%", Formatters.soc(83))
        assertEquals("—", Formatters.soc(null))
        assertEquals("512 km", Formatters.range(512))
        assertEquals("—", Formatters.range(null))
    }

    @Test
    fun `temperature and tire use one decimal`() {
        assertEquals("21.0°C", Formatters.temp(21.04))
        assertEquals("21.1°C", Formatters.temp(21.06))
        assertEquals("—", Formatters.temp(null))
        assertEquals("2.4", Formatters.tire(2.44))
        assertEquals("12345.6 km", Formatters.odometer(12345.6))
    }

    @Test
    fun `updatedAt describes recency`() {
        val now = 10_000_000L
        assertEquals("刚刚更新", Formatters.updatedAt(now - 30_000, now))
        assertEquals("5 分钟前", Formatters.updatedAt(now - 5 * 60_000, now))
        assertEquals("2 小时前", Formatters.updatedAt(now - 2 * 60 * 60_000, now))
        assertEquals("1 天前", Formatters.updatedAt(now - 24 * 60 * 60_000, now))
        assertEquals("—", Formatters.updatedAt(null, now))
    }

    @Test
    fun `charge label covers states`() {
        assertEquals(
            "充电中 · 7.6 kW · 45 分钟",
            Formatters.chargeLabel(ChargeState.CHARGING, 7.6, 45),
        )
        assertEquals(
            "充电中 · 7.6 kW",
            Formatters.chargeLabel(ChargeState.CHARGING, 7.6, null),
        )
        assertEquals("充电完成", Formatters.chargeLabel(ChargeState.FINISHED, null, null))
        assertEquals("充电暂停", Formatters.chargeLabel(ChargeState.PAUSED, null, null))
        assertEquals("预约充电", Formatters.chargeLabel(ChargeState.SCHEDULED, null, null))
        assertEquals("充电故障", Formatters.chargeLabel(ChargeState.FAULT, null, null))
        assertEquals("未充电", Formatters.chargeLabel(ChargeState.IDLE, null, null))
        assertEquals("—", Formatters.chargeLabel(ChargeState.UNKNOWN, null, null))
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.core.util.FormattersTest" --stacktrace
```

Expected: 编译失败，`Formatters` 未定义。

- [ ] **Step 3: 实现主题令牌与格式化**

`Color.kt`：

```kotlin
package com.milan.b01.ui.theme

import androidx.compose.ui.graphics.Color

val MilanBackground = Color(0xFF0B0C0E)
val MilanSurface = Color(0xFF15171A)
val MilanCard = Color(0xFF1A1D21)
val MilanBorder = Color(0xFF262A30)
val MilanPrimary = Color(0xFF4C8DFF)
val MilanSuccess = Color(0xFF3DDC97)
val MilanWarning = Color(0xFFF5A524)
val MilanError = Color(0xFFFF5A5F)
val MilanText = Color(0xFFF5F7FA)
val MilanSecondary = Color(0xFF9AA3AF)
```

`Type.kt`：

```kotlin
package com.milan.b01.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val MilanTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 48.sp,
        lineHeight = 52.sp,
        letterSpacing = (-1).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 40.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.5).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp,
    ),
)
```

`Shape.kt`：

```kotlin
package com.milan.b01.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val MilanShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

val CardShape = RoundedCornerShape(20.dp)
val ButtonShape = RoundedCornerShape(16.dp)
```

`MilanTheme.kt`（完整替换）：

```kotlin
package com.milan.b01.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val MilanColors = darkColorScheme(
    primary = MilanPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF10233F),
    onPrimaryContainer = MilanText,
    secondary = MilanSecondary,
    background = MilanBackground,
    onBackground = MilanText,
    surface = MilanSurface,
    onSurface = MilanText,
    surfaceVariant = MilanCard,
    onSurfaceVariant = MilanSecondary,
    outline = MilanBorder,
    error = MilanError,
    onError = Color.White,
)

@Composable
fun MilanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MilanColors,
        typography = MilanTypography,
        shapes = MilanShapes,
        content = content,
    )
}
```

`Formatters.kt`：

```kotlin
package com.milan.b01.core.util

import com.milan.b01.core.model.ChargeState
import java.util.Locale

object Formatters {
    fun soc(percent: Int?): String = percent?.let { "$it%" } ?: "—"

    fun range(km: Int?): String = km?.let { "$it km" } ?: "—"

    fun temp(celsius: Double?): String =
        celsius?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—"

    fun tire(bar: Double): String = String.format(Locale.US, "%.1f", bar)

    fun odometer(km: Double?): String =
        km?.let { String.format(Locale.US, "%.1f km", it) } ?: "—"

    fun updatedAt(capturedAt: Long?, nowMs: Long): String {
        if (capturedAt == null) return "—"
        val minutes = (nowMs - capturedAt).coerceAtLeast(0L) / 60_000L
        return when {
            minutes < 1 -> "刚刚更新"
            minutes < 60 -> "$minutes 分钟前"
            minutes < 24 * 60 -> "${minutes / 60} 小时前"
            else -> "${minutes / (24 * 60)} 天前"
        }
    }

    fun chargeLabel(state: ChargeState, powerKw: Double?, remainMinutes: Int?): String {
        val power = powerKw?.let { String.format(Locale.US, "%.1f kW", it) }
        val remain = remainMinutes?.takeIf { it > 0 }?.let { "$it 分钟" }
        return when (state) {
            ChargeState.CHARGING -> listOfNotNull("充电中", power, remain).joinToString(" · ")
            ChargeState.FINISHED -> "充电完成"
            ChargeState.PAUSED -> "充电暂停"
            ChargeState.SCHEDULED -> "预约充电"
            ChargeState.FAULT -> "充电故障"
            ChargeState.IDLE -> "未充电"
            ChargeState.UNKNOWN -> "—"
        }
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.core.util.FormattersTest" --stacktrace
```

Expected: `BUILD SUCCESSFUL`，4 个测试通过。

- [ ] **Step 5: 实现基础组件**

`StateView.kt`：

```kotlin
package com.milan.b01.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanText

@Composable
fun LoadingView(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = MilanPrimary)
    }
}

@Composable
fun ErrorView(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            color = MilanText,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = onAction,
            modifier = Modifier.padding(top = 16.dp),
        ) {
            Text(actionLabel)
        }
    }
}

@Composable
fun StatusBadge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
```

`BatteryRing.kt`：

```kotlin
package com.milan.b01.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milan.b01.core.util.Formatters
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanWarning

@Composable
fun BatteryRing(
    percent: Int?,
    rangeKm: Int?,
    modifier: Modifier = Modifier,
    diameter: Dp = 220.dp,
) {
    val safePercent = (percent ?: 0).coerceIn(0, 100)
    val color = when {
        percent == null -> MilanBorder
        safePercent <= 20 -> MilanWarning
        else -> MilanSuccess
    }

    Box(modifier = modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(
                color = MilanBorder,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (percent != null) {
                drawArc(
                    color = color,
                    startAngle = 135f,
                    sweepAngle = 270f * (safePercent / 100f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = Formatters.soc(percent),
                color = MilanText,
                style = MaterialTheme.typography.displayMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
            )
            Text(
                text = Formatters.range(rangeKm),
                color = MilanSecondary,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}
```

`StatusCard.kt`：

```kotlin
package com.milan.b01.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.theme.CardShape
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanText

@Composable
fun StatusCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    Column(
        modifier = modifier
            .clip(CardShape)
            .background(MilanSurface)
            .border(1.dp, MilanBorder, CardShape)
            .padding(16.dp),
    ) {
        Text(
            text = title,
            color = MilanSecondary,
            style = MaterialTheme.typography.labelMedium,
        )
        Text(
            text = value,
            color = MilanText,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(top = 6.dp),
        )
        if (detail != null) {
            Text(
                text = detail,
                color = MilanSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
```

`QuickAction.kt`：

```kotlin
package com.milan.b01.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.theme.ButtonShape
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanText

@Composable
fun QuickAction(
    label: String,
    enabled: Boolean,
    loading: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit = {
        Box(
            Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(if (enabled) MilanPrimary else MilanSecondary),
        )
    },
) {
    Column(
        modifier = modifier
            .clip(ButtonShape)
            .background(MilanSurface)
            .border(1.dp, MilanBorder, ButtonShape)
            .clickable(enabled = enabled && !loading, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MilanPrimary,
            )
        } else {
            icon()
        }
        Text(
            text = label,
            color = if (enabled) MilanText else MilanSecondary,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
```

`CarHero.kt`：

```kotlin
package com.milan.b01.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanWarning

@Composable
fun CarHero(locked: Boolean?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().height(180.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            val w = size.width
            val h = size.height
            val body = Path().apply {
                moveTo(w * 0.08f, h * 0.72f)
                cubicTo(w * 0.12f, h * 0.42f, w * 0.30f, h * 0.28f, w * 0.50f, h * 0.28f)
                cubicTo(w * 0.70f, h * 0.28f, w * 0.88f, h * 0.42f, w * 0.92f, h * 0.72f)
                close()
            }
            drawPath(body, color = Color(0xFF1D2025))
            drawLine(
                color = Color(0xFF2A2E34),
                start = Offset(w * 0.28f, h * 0.58f),
                end = Offset(w * 0.72f, h * 0.58f),
                strokeWidth = 2.dp.toPx(),
            )
            drawCircle(
                color = Color(0xFF0B0C0E),
                radius = h * 0.14f,
                center = Offset(w * 0.26f, h * 0.72f),
            )
            drawCircle(
                color = Color(0xFF0B0C0E),
                radius = h * 0.14f,
                center = Offset(w * 0.74f, h * 0.72f),
            )
        }
        if (locked != null) {
            StatusBadge(
                text = if (locked) "已锁车" else "未锁车",
                color = if (locked) MilanSuccess else MilanWarning,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}
```

- [ ] **Step 6: 编译并运行组件测试**

```bash
./gradlew :app:compileDebugKotlin --stacktrace
```

Expected: `BUILD SUCCESSFUL`。

`ComponentTest.kt`（androidTest，需真机/模拟器）：

```kotlin
package com.milan.b01.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.milan.b01.ui.theme.MilanTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComponentTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun quick_action_click_invokes_callback() {
        var clicked = false
        compose.setContent {
            MilanTheme {
                QuickAction(
                    label = "锁车",
                    enabled = true,
                    onClick = { clicked = true },
                    modifier = Modifier.testTag("lock"),
                )
            }
        }

        compose.onNodeWithTag("lock").performClick()
        compose.runOnIdle { assertTrue(clicked) }
    }

    @Test
    fun disabled_quick_action_is_not_enabled() {
        compose.setContent {
            MilanTheme {
                QuickAction(
                    label = "锁车",
                    enabled = false,
                    onClick = { },
                    modifier = Modifier.testTag("lock"),
                )
            }
        }

        compose.onNodeWithTag("lock").assertIsNotEnabled()
    }

    @Test
    fun error_view_shows_message_and_action() {
        compose.setContent {
            MilanTheme {
                ErrorView(
                    message = "网络不可用",
                    actionLabel = "重试",
                    onAction = { },
                )
            }
        }

        compose.onNodeWithText("网络不可用").assertIsDisplayed()
        compose.onNodeWithText("重试").assertIsDisplayed()
    }
}
```

运行（有设备时）：

```bash
./gradlew :app:connectedDebugAndroidTest --stacktrace
```

Expected: 3 个测试通过。没有设备时跳过，在 Task 15 记录“instrumented tests 未执行”。

- [ ] **Step 7: 提交**

```bash
git add app/src/main/java/com/milan/b01/ui/theme app/src/main/java/com/milan/b01/ui/components app/src/main/java/com/milan/b01/core/util/Formatters.kt app/src/test/java/com/milan/b01/core/util/FormattersTest.kt app/src/androidTest/java/com/milan/b01/ui/components/ComponentTest.kt
git commit -m "feat: add Milan theme tokens and base UI components"
```

---

### Task 12: 登录界面与 ViewModel

**Files:**
- Create: `app/src/main/java/com/milan/b01/core/util/ErrorMessages.kt`
- Create: `app/src/main/java/com/milan/b01/ui/auth/AuthUiState.kt`
- Create: `app/src/main/java/com/milan/b01/ui/auth/AuthViewModel.kt`
- Create: `app/src/main/java/com/milan/b01/ui/auth/AuthScreen.kt`
- Create: `app/src/test/java/com/milan/b01/testing/MainDispatcherRule.kt`
- Test: `app/src/test/java/com/milan/b01/ui/auth/AuthViewModelTest.kt`

**Interfaces:**
- Consumes: `AuthRepository`（Task 9）、`Session`、`ApiException`（Task 6）。
- Produces:
  - `AuthStep { PHONE, SMS, DONE }`
  - `AuthUiState(phone, code, step, loading, error, cooldownSeconds)`
  - `AuthViewModel(authRepository)`，`state: StateFlow<AuthUiState>`，`onPhoneChanged`、`onCodeChanged`、`sendSms`、`login`
  - `AuthScreen(viewModel, onLoggedIn)`
  - `Throwable.toUserMessage(): String`

- [ ] **Step 1: 写失败测试**

`MainDispatcherRule.kt`：

```kotlin
package com.milan.b01.testing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

class MainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
```

`AuthViewModelTest.kt`：

```kotlin
package com.milan.b01.ui.auth

import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.data.auth.AuthRepository
import com.milan.b01.data.auth.Session
import com.milan.b01.testing.MainDispatcherRule
import com.milan.b01.testing.testSession
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private class FakeAuthRepository(
    var sendSmsResult: Result<Unit> = Result.success(Unit),
    var loginResult: Result<Session> = Result.success(testSession()),
) : AuthRepository {
    var sentPhone: String? = null
    var loginArgs: Pair<String, String>? = null

    override suspend fun sendSms(phone: String): Result<Unit> {
        sentPhone = phone
        return sendSmsResult
    }

    override suspend fun login(phone: String, code: String): Result<Session> {
        loginArgs = phone to code
        return loginResult
    }

    override suspend fun restore(): Session? = null

    override suspend fun logout() = Unit
}

class AuthViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `invalid phone shows error`() = runTest {
        val viewModel = AuthViewModel(FakeAuthRepository())

        viewModel.onPhoneChanged("123")
        viewModel.sendSms()
        runCurrent()

        assertEquals("请输入 11 位手机号", viewModel.state.value.error)
    }

    @Test
    fun `send sms moves to sms step with cooldown`() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = AuthViewModel(repository)

        viewModel.onPhoneChanged("13800138000")
        viewModel.sendSms()
        runCurrent()

        assertEquals(AuthStep.SMS, viewModel.state.value.step)
        assertEquals(60, viewModel.state.value.cooldownSeconds)
        assertEquals("13800138000", repository.sentPhone)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(59, viewModel.state.value.cooldownSeconds)
    }

    @Test
    fun `login success reaches done`() = runTest {
        val repository = FakeAuthRepository()
        val viewModel = AuthViewModel(repository)

        viewModel.onPhoneChanged("13800138000")
        viewModel.sendSms()
        runCurrent()
        viewModel.onCodeChanged("123456")
        viewModel.login()
        runCurrent()

        assertEquals(AuthStep.DONE, viewModel.state.value.step)
        assertEquals("13800138000" to "123456", repository.loginArgs)
    }

    @Test
    fun `login failure keeps sms step and shows message`() = runTest {
        val repository = FakeAuthRepository(
            loginResult = Result.failure(
                ApiException(ApiError.RateLimited, 429, 100117, "频繁"),
            ),
        )
        val viewModel = AuthViewModel(repository)

        viewModel.onPhoneChanged("13800138000")
        viewModel.sendSms()
        runCurrent()
        viewModel.onCodeChanged("123456")
        viewModel.login()
        runCurrent()

        assertEquals(AuthStep.SMS, viewModel.state.value.step)
        assertEquals("操作过于频繁，请稍后再试", viewModel.state.value.error)
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.ui.auth.AuthViewModelTest" --stacktrace
```

Expected: 编译失败，`AuthViewModel`、`AuthStep` 未定义。

- [ ] **Step 3: 实现错误文案、状态与 ViewModel**

`ErrorMessages.kt`：

```kotlin
package com.milan.b01.core.util

import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException

fun Throwable.toUserMessage(): String = when (this) {
    is ApiException -> when (kind) {
        ApiError.Network -> "网络不可用，显示上次数据"
        ApiError.AuthExpired -> "登录已过期，请重新登录"
        ApiError.RiskControl -> "账号触发风控，请先在官方 App 完成验证"
        ApiError.PinInvalid -> "操作密码不正确"
        ApiError.CommandRejected -> message.ifBlank { "车辆拒绝了这次操作" }
        ApiError.CommandTimeout -> "车辆未在规定时间内响应"
        ApiError.VehicleAsleep -> "车辆可能处于休眠状态，请稍后再试"
        ApiError.RateLimited -> "操作过于频繁，请稍后再试"
        ApiError.Server -> "服务暂时不可用，请稍后重试"
        ApiError.Parse -> "数据格式异常，请更新 App 或稍后重试"
    }
    else -> message ?: "发生未知错误"
}
```

`AuthUiState.kt`：

```kotlin
package com.milan.b01.ui.auth

enum class AuthStep {
    PHONE,
    SMS,
    DONE,
}

data class AuthUiState(
    val phone: String = "",
    val code: String = "",
    val step: AuthStep = AuthStep.PHONE,
    val loading: Boolean = false,
    val error: String? = null,
    val cooldownSeconds: Int = 0,
)
```

`AuthViewModel.kt`：

```kotlin
package com.milan.b01.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.milan.b01.core.util.toUserMessage
import com.milan.b01.data.auth.AuthRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AuthViewModel(
    private val authRepository: AuthRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    private var countdownJob: Job? = null

    fun onPhoneChanged(value: String) {
        _state.update {
            it.copy(phone = value.filter(Char::isDigit).take(11), error = null)
        }
    }

    fun onCodeChanged(value: String) {
        _state.update {
            it.copy(code = value.filter(Char::isDigit).take(8), error = null)
        }
    }

    fun sendSms() {
        val current = _state.value
        if (!current.phone.matches(Regex("^1\\d{10}$"))) {
            _state.update { it.copy(error = "请输入 11 位手机号") }
            return
        }
        if (current.loading || current.cooldownSeconds > 0) return

        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            authRepository.sendSms(current.phone)
                .onSuccess {
                    _state.update {
                        it.copy(
                            loading = false,
                            step = AuthStep.SMS,
                            error = null,
                            cooldownSeconds = 60,
                        )
                    }
                    startCountdown()
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(loading = false, error = error.toUserMessage())
                    }
                }
        }
    }

    fun login() {
        val current = _state.value
        if (!current.code.matches(Regex("^\\d{4,8}$"))) {
            _state.update { it.copy(error = "请输入短信验证码") }
            return
        }
        if (current.loading) return

        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            authRepository.login(current.phone, current.code)
                .onSuccess {
                    countdownJob?.cancel()
                    _state.update {
                        it.copy(
                            loading = false,
                            step = AuthStep.DONE,
                            error = null,
                            cooldownSeconds = 0,
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(loading = false, error = error.toUserMessage())
                    }
                }
        }
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (isActive && _state.value.cooldownSeconds > 0) {
                delay(1_000)
                _state.update {
                    it.copy(cooldownSeconds = (it.cooldownSeconds - 1).coerceAtLeast(0))
                }
            }
        }
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.ui.auth.AuthViewModelTest" --stacktrace
```

Expected: `BUILD SUCCESSFUL`，4 个测试通过。

- [ ] **Step 5: 实现登录界面**

`AuthScreen.kt`：

```kotlin
package com.milan.b01.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milan.b01.ui.theme.MilanError
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanText

@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    onLoggedIn: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.step) {
        if (state.step == AuthStep.DONE) onLoggedIn()
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = "MILAN",
            color = MilanPrimary,
            style = MaterialTheme.typography.labelMedium,
        )
        Text(
            text = "连接你的\n零跑 B01",
            color = MilanText,
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            text = "使用零跑账号登录；验证码由你本人输入。",
            color = MilanSecondary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp, bottom = 32.dp),
        )

        OutlinedTextField(
            value = state.phone,
            onValueChange = viewModel::onPhoneChanged,
            label = { Text("手机号") },
            singleLine = true,
            enabled = state.step == AuthStep.PHONE,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )

        if (state.step != AuthStep.PHONE) {
            OutlinedTextField(
                value = state.code,
                onValueChange = viewModel::onCodeChanged,
                label = { Text("短信验证码") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }

        state.error?.let { message ->
            Text(
                text = message,
                color = MilanError,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Button(
            onClick = viewModel::sendSms,
            enabled = state.step == AuthStep.PHONE &&
                !state.loading &&
                state.cooldownSeconds == 0,
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
        ) {
            if (state.loading && state.step == AuthStep.PHONE) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MilanText,
                )
            } else {
                Text(
                    if (state.cooldownSeconds > 0) {
                        "重新获取（${state.cooldownSeconds}s）"
                    } else {
                        "获取验证码"
                    }
                )
            }
        }

        if (state.step != AuthStep.PHONE) {
            Button(
                onClick = viewModel::login,
                enabled = !state.loading,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                if (state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MilanText,
                    )
                } else {
                    Text("登录")
                }
            }
        }
    }
}
```

- [ ] **Step 6: 编译并提交**

```bash
./gradlew :app:compileDebugKotlin --stacktrace
git add app/src/main/java/com/milan/b01/core/util/ErrorMessages.kt app/src/main/java/com/milan/b01/ui/auth app/src/test/java/com/milan/b01/testing/MainDispatcherRule.kt app/src/test/java/com/milan/b01/ui/auth
git commit -m "feat: add SMS login screen and view model"
```

Expected: `BUILD SUCCESSFUL`，提交完成。

---

### Task 13: 首页界面与轮询 ViewModel

**Files:**
- Create: `app/src/main/java/com/milan/b01/ui/home/HomeUiState.kt`
- Create: `app/src/main/java/com/milan/b01/ui/home/HomeViewModel.kt`
- Create: `app/src/main/java/com/milan/b01/ui/home/HomeScreen.kt`
- Test: `app/src/test/java/com/milan/b01/ui/home/HomeViewModelTest.kt`

**Interfaces:**
- Consumes: `StatusRepository`（Task 10）、`Vehicle`、`VehicleStatus`、`Clock`（Task 6）、`Formatters`、`BatteryRing`、`StatusCard`、`CarHero`、`ErrorView`（Task 11）。
- Produces:
  - `HomeUiState(status, capturedAt, nowMs, isRefreshing, error, isOffline, isStale)`
  - `HomeViewModel(vin, statusRepository, clock)`，`state`、`start()`、`stop()`、`refresh()`
  - `HomeScreen(vehicle, state, onRefresh)`

- [ ] **Step 1: 写失败测试**

`HomeViewModelTest.kt`：

```kotlin
package com.milan.b01.ui.home

import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.core.model.ChargeState
import com.milan.b01.core.model.VehicleStatus
import com.milan.b01.data.vehicle.StatusRepository
import com.milan.b01.testing.FakeClock
import com.milan.b01.testing.MainDispatcherRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private class FakeStatusRepository : StatusRepository {
    val statusFlow = MutableStateFlow<VehicleStatus?>(null)
    var refreshCount = 0
    var nextStatus: VehicleStatus? = null

    override fun observe(vin: String): Flow<VehicleStatus?> = statusFlow

    override suspend fun refresh(vin: String): Result<VehicleStatus> {
        refreshCount++
        val status = nextStatus
            ?: return Result.failure(ApiException(ApiError.Network, null, null, "offline"))
        statusFlow.value = status
        return Result.success(status)
    }

    override suspend fun clearCache() = Unit
}

private fun status(
    soc: Int = 80,
    capturedAt: Long = 1_000_000L,
    locked: Boolean = true,
) = VehicleStatus(
    vin = "VIN",
    capturedAt = capturedAt,
    soc = soc,
    rangeKm = 420,
    odometerKm = 1234.5,
    insideTempC = 22.0,
    outsideTempC = null,
    locked = locked,
    gear = "P",
    chargeState = ChargeState.IDLE,
    chargePowerKw = null,
    chargeRemainMinutes = null,
    tirePressuresBar = listOf(2.4, 2.4, 2.3, 2.3),
    latitude = null,
    longitude = null,
    raw = emptyMap(),
)

class HomeViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `start loads latest status`() = runTest {
        val repository = FakeStatusRepository().apply { nextStatus = status() }
        val viewModel = HomeViewModel("VIN", repository, FakeClock())

        viewModel.start()
        runCurrent()

        assertEquals(80, viewModel.state.value.status?.soc)
        assertEquals(1, repository.refreshCount)
        viewModel.stop()
    }

    @Test
    fun `stop cancels polling`() = runTest {
        val repository = FakeStatusRepository().apply { nextStatus = status() }
        val viewModel = HomeViewModel("VIN", repository, FakeClock())

        viewModel.start()
        runCurrent()
        viewModel.stop()
        advanceTimeBy(90_000)
        runCurrent()

        assertEquals(1, repository.refreshCount)
    }

    @Test
    fun `polls every forty five seconds`() = runTest {
        val repository = FakeStatusRepository().apply { nextStatus = status() }
        val viewModel = HomeViewModel("VIN", repository, FakeClock())

        viewModel.start()
        runCurrent()
        advanceTimeBy(45_000)
        runCurrent()

        assertEquals(2, repository.refreshCount)
        viewModel.stop()
    }

    @Test
    fun `manual refresh is throttled`() = runTest {
        val clock = FakeClock()
        val repository = FakeStatusRepository().apply { nextStatus = status() }
        val viewModel = HomeViewModel("VIN", repository, clock)

        viewModel.start()
        runCurrent()
        assertEquals(1, repository.refreshCount)

        clock.now += 5_000
        viewModel.refresh()
        runCurrent()
        assertEquals(1, repository.refreshCount)

        clock.now += 6_000
        viewModel.refresh()
        runCurrent()
        assertEquals(2, repository.refreshCount)
        viewModel.stop()
    }

    @Test
    fun `marks status stale after two minutes`() = runTest {
        val clock = FakeClock()
        val repository = FakeStatusRepository().apply { nextStatus = status(capturedAt = clock.now) }
        val viewModel = HomeViewModel("VIN", repository, clock)

        viewModel.start()
        runCurrent()
        assertFalse(viewModel.state.value.isStale)

        clock.now += 3 * 60_000
        advanceTimeBy(45_000)
        runCurrent()

        assertTrue(viewModel.state.value.isStale)
        viewModel.stop()
    }

    @Test
    fun `failure keeps cached status and marks offline`() = runTest {
        val clock = FakeClock()
        val repository = FakeStatusRepository().apply { nextStatus = status(capturedAt = clock.now) }
        val viewModel = HomeViewModel("VIN", repository, clock)

        viewModel.start()
        runCurrent()
        repository.nextStatus = null
        advanceTimeBy(45_000)
        runCurrent()

        assertNotNull(viewModel.state.value.status)
        assertTrue(viewModel.state.value.isOffline)
        assertEquals("网络不可用，显示上次数据", viewModel.state.value.error)
        viewModel.stop()
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.ui.home.HomeViewModelTest" --stacktrace
```

Expected: 编译失败，`HomeViewModel`、`HomeUiState` 未定义。

- [ ] **Step 3: 实现状态与 ViewModel**

`HomeUiState.kt`：

```kotlin
package com.milan.b01.ui.home

import com.milan.b01.core.model.VehicleStatus

data class HomeUiState(
    val status: VehicleStatus? = null,
    val capturedAt: Long? = null,
    val nowMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val isOffline: Boolean = false,
    val isStale: Boolean = false,
)
```

`HomeViewModel.kt`：

```kotlin
package com.milan.b01.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.core.util.Clock
import com.milan.b01.core.util.toUserMessage
import com.milan.b01.data.vehicle.StatusRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class HomeViewModel(
    private val vin: String,
    private val statusRepository: StatusRepository,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState(nowMs = clock.nowMs()))
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var pollJob: Job? = null
    private var lastManualRefreshAt = clock.nowMs()

    init {
        viewModelScope.launch {
            statusRepository.observe(vin).collect { status ->
                if (status != null) {
                    _state.update {
                        it.copy(
                            status = status,
                            capturedAt = status.capturedAt,
                            nowMs = clock.nowMs(),
                        )
                    }
                    recomputeStale()
                }
            }
        }
    }

    fun start() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            doRefresh()
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                doRefresh()
                recomputeStale()
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    fun refresh() {
        val now = clock.nowMs()
        if (now - lastManualRefreshAt < MANUAL_THROTTLE_MS) return
        lastManualRefreshAt = now
        doRefresh()
    }

    private fun doRefresh() {
        if (_state.value.isRefreshing) return
        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true, error = null) }
            statusRepository.refresh(vin)
                .onSuccess { status ->
                    _state.update {
                        it.copy(
                            status = status,
                            capturedAt = status.capturedAt,
                            nowMs = clock.nowMs(),
                            isRefreshing = false,
                            isOffline = false,
                            error = null,
                        )
                    }
                    recomputeStale()
                }
                .onFailure { error ->
                    val now = clock.nowMs()
                    val isNetwork = (error as? ApiException)?.kind == ApiError.Network
                    _state.update {
                        val captured = it.capturedAt
                        it.copy(
                            nowMs = now,
                            isRefreshing = false,
                            isOffline = isNetwork && it.status != null,
                            isStale = captured != null && now - captured > STALE_AFTER_MS,
                            error = error.toUserMessage(),
                        )
                    }
                }
        }
    }

    private fun recomputeStale() {
        val now = clock.nowMs()
        val captured = _state.value.capturedAt
        _state.update {
            it.copy(
                nowMs = now,
                isStale = captured != null && now - captured > STALE_AFTER_MS,
            )
        }
    }

    override fun onCleared() {
        stop()
        super.onCleared()
    }

    companion object {
        const val POLL_INTERVAL_MS = 45_000L
        const val MANUAL_THROTTLE_MS = 10_000L
        const val STALE_AFTER_MS = 2 * 60_000L
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.ui.home.HomeViewModelTest" --stacktrace
```

Expected: `BUILD SUCCESSFUL`，6 个测试通过。

- [ ] **Step 5: 实现首页**

`HomeScreen.kt`：

```kotlin
package com.milan.b01.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.milan.b01.core.model.Vehicle
import com.milan.b01.core.util.Formatters
import com.milan.b01.ui.components.BatteryRing
import com.milan.b01.ui.components.CarHero
import com.milan.b01.ui.components.ErrorView
import com.milan.b01.ui.components.StatusBadge
import com.milan.b01.ui.components.StatusCard
import com.milan.b01.ui.theme.CardShape
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanWarning

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vehicle: Vehicle,
    state: HomeUiState,
    onRefresh: () -> Unit,
) {
    val status = state.status
    if (status == null) {
        if (state.error != null) {
            ErrorView(
                message = state.error,
                actionLabel = "重试",
                onAction = onRefresh,
            )
        } else {
            HomeSkeleton()
        }
        return
    }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = vehicle.name,
                        color = MilanText,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = vehicle.carType,
                        color = MilanSecondary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                TextButton(
                    onClick = onRefresh,
                    enabled = !state.isRefreshing,
                ) {
                    Text(
                        text = if (state.isRefreshing) "刷新中" else "刷新",
                        color = MilanPrimary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            if (state.isOffline) {
                StatusBadge(
                    text = "离线 · 显示上次数据",
                    color = MilanWarning,
                    modifier = Modifier.padding(top = 12.dp),
                )
            } else if (state.isStale) {
                StatusBadge(
                    text = "数据可能已过期",
                    color = MilanWarning,
                    modifier = Modifier.padding(top = 12.dp),
                )
            } else if (state.error != null) {
                StatusBadge(
                    text = "刷新失败",
                    color = MilanWarning,
                    modifier = Modifier.padding(top = 12.dp),
                )
            } else {
                StatusBadge(
                    text = "在线",
                    color = MilanSuccess,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }

            CarHero(
                locked = status.locked,
                modifier = Modifier.padding(top = 8.dp),
            )

            BatteryRing(
                percent = status.soc,
                rangeKm = status.rangeKm,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )

            Text(
                text = Formatters.updatedAt(state.capturedAt, state.nowMs),
                color = MilanSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 8.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatusCard(
                    title = "座舱温度",
                    value = Formatters.temp(status.insideTempC),
                    modifier = Modifier.weight(1f),
                )
                StatusCard(
                    title = "充电",
                    value = Formatters.chargeLabel(
                        state = status.chargeState,
                        powerKw = status.chargePowerKw,
                        remainMinutes = status.chargeRemainMinutes,
                    ),
                    detail = status.chargeRemainMinutes?.let { "剩余 $it 分钟" },
                    modifier = Modifier.weight(1f),
                )
            }

            val tires = status.tirePressuresBar
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatusCard(
                    title = "胎压",
                    value = if (tires.isEmpty()) {
                        "—"
                    } else {
                        tires.joinToString(" / ") { Formatters.tire(it) }
                    },
                    detail = if (tires.isEmpty()) null else "bar",
                    modifier = Modifier.weight(1f),
                )
                StatusCard(
                    title = "总里程",
                    value = Formatters.odometer(status.odometerKm),
                    modifier = Modifier.weight(1f),
                )
            }

            if (state.error != null) {
                Text(
                    text = state.error,
                    color = MilanWarning,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun HomeSkeleton() {
    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth(0.5f)
                .height(28.dp)
                .clip(CardShape)
                .background(MilanSurface)
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(CardShape)
                .background(MilanSurface)
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(CardShape)
                .background(MilanSurface)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .weight(1f)
                    .height(90.dp)
                    .clip(CardShape)
                    .background(MilanSurface)
            )
            Box(
                Modifier
                    .weight(1f)
                    .height(90.dp)
                    .clip(CardShape)
                    .background(MilanSurface)
            )
        }
    }
}
```

`ChargeState` 在 `HomeScreen.kt` 中不直接引用，已不导入。

- [ ] **Step 6: 编译、运行测试并提交**

```bash
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --tests "com.milan.b01.ui.home.HomeViewModelTest" --stacktrace
git add app/src/main/java/com/milan/b01/ui/home app/src/test/java/com/milan/b01/ui/home
git commit -m "feat: add live home screen with polling and stale cache states"
```

Expected: `BUILD SUCCESSFUL`，6 个测试通过。

---

### Task 14: 应用装配、根导航与设置页

**Files:**
- Create: `app/src/main/java/com/milan/b01/app/AppContainer.kt`
- Create: `app/src/main/java/com/milan/b01/app/MilanApp.kt`
- Create: `app/src/main/java/com/milan/b01/app/MilanRoot.kt`
- Modify: `app/src/main/java/com/milan/b01/app/MainActivity.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/com/milan/b01/ui/settings/SettingsScreen.kt`
- Test: `app/src/test/java/com/milan/b01/app/RootLoaderTest.kt`

**Interfaces:**
- Consumes: Tasks 7–10 的 API、存储与仓库；Tasks 11–13 的界面。
- Produces:
  - `AppContainer(context)`，暴露 `clock`、`sessionManager`、`authRepository`、`vehicleRepository`、`statusRepository`
  - `MilanApp`（Application）
  - `RootState { Loading, LoggedOut, Ready(vehicle, session), Error(message) }`
  - `RootLoader(loadSession, vehicleRepository, clearSession).load()`
  - `MilanRoot(container)`
  - `SettingsScreen(maskedPhone, vehicleName, onLogout)`

- [ ] **Step 1: 写失败测试**

`RootLoaderTest.kt`：

```kotlin
package com.milan.b01.app

import com.milan.b01.core.model.Vehicle
import com.milan.b01.core.model.VehicleCapabilities
import com.milan.b01.data.vehicle.VehicleRepository
import com.milan.b01.testing.testSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeVehicleRepository(
    private val vehicles: List<Vehicle> = emptyList(),
) : VehicleRepository {
    private val flow = MutableStateFlow(vehicles)

    override fun observe(): Flow<List<Vehicle>> = flow

    override suspend fun refresh(): Result<List<Vehicle>> = Result.success(vehicles)

    override suspend fun select(vin: String) = Unit

    override suspend fun selected(): Vehicle? = vehicles.firstOrNull()

    override suspend fun clearLocalData() = Unit
}

private val testVehicle = Vehicle(
    vin = "VIN",
    carType = "B01",
    name = "我的 B01",
    licensePlate = null,
    isOwner = true,
    capabilities = VehicleCapabilities(),
)

class RootLoaderTest {
    @Test
    fun `no session logs out`() = runTest {
        val loader = RootLoader(
            loadSession = { null },
            vehicleRepository = FakeVehicleRepository(),
            clearSession = { },
        )

        assertEquals(RootState.LoggedOut, loader.load())
    }

    @Test
    fun `session with vehicle is ready`() = runTest {
        val loader = RootLoader(
            loadSession = { testSession() },
            vehicleRepository = FakeVehicleRepository(listOf(testVehicle)),
            clearSession = { },
        )

        val state = loader.load()

        assertTrue(state is RootState.Ready)
        assertEquals("VIN", (state as RootState.Ready).vehicle.vin)
    }

    @Test
    fun `session without vehicle is error`() = runTest {
        val loader = RootLoader(
            loadSession = { testSession() },
            vehicleRepository = FakeVehicleRepository(),
            clearSession = { },
        )

        assertTrue(loader.load() is RootState.Error)
    }
}
```

`Session` import 未直接使用，执行时删除。

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.app.RootLoaderTest" --stacktrace
```

Expected: 编译失败，`RootLoader`、`RootState` 未定义。

- [ ] **Step 3: 实现依赖容器与 Application**

`AppContainer.kt`：

```kotlin
package com.milan.b01.app

import android.content.Context
import com.milan.b01.core.network.ApiClient
import com.milan.b01.core.network.MilanApi
import com.milan.b01.core.storage.KeystoreSecretStore
import com.milan.b01.core.storage.MilanDatabase
import com.milan.b01.core.storage.SecretStore
import com.milan.b01.core.util.Clock
import com.milan.b01.core.util.RealClock
import com.milan.b01.data.auth.AuthRepository
import com.milan.b01.data.auth.DefaultAuthRepository
import com.milan.b01.data.auth.DeviceIdentity
import com.milan.b01.data.auth.SessionManager
import com.milan.b01.data.auth.SessionStoreImpl
import com.milan.b01.data.auth.StoredSmDeviceIdProvider
import com.milan.b01.data.auth.deviceDataStore
import com.milan.b01.data.vehicle.DefaultStatusRepository
import com.milan.b01.data.vehicle.DefaultVehicleRepository
import com.milan.b01.data.vehicle.RouteResolver
import com.milan.b01.data.vehicle.StatusRepository
import com.milan.b01.data.vehicle.VehicleRepository
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val clock: Clock = RealClock

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val secretStore: SecretStore = KeystoreSecretStore(appContext)
    private val sessionStore = SessionStoreImpl(secretStore, json)
    private val api: MilanApi = ApiClient(client = okHttp, json = json)

    val sessionManager = SessionManager(sessionStore, api, clock)

    private val deviceIdentity = DeviceIdentity(appContext.deviceDataStore)

    val authRepository: AuthRepository = DefaultAuthRepository(
        api = api,
        sessionManager = sessionManager,
        deviceIdsProvider = deviceIdentity,
        smDeviceIdProvider = StoredSmDeviceIdProvider(deviceIdentity),
        clock = clock,
    )

    private val database = MilanDatabase.create(appContext)
    private val routeResolver = RouteResolver(api, clock)

    val vehicleRepository: VehicleRepository = DefaultVehicleRepository(
        api = api,
        sessionManager = sessionManager,
        dao = database.vehicleDao(),
        clock = clock,
    )

    val statusRepository: StatusRepository = DefaultStatusRepository(
        api = api,
        sessionManager = sessionManager,
        routeResolver = routeResolver,
        dao = database.statusDao(),
        clock = clock,
    )
}
```

`MilanApp.kt`：

```kotlin
package com.milan.b01.app

import android.app.Application

class MilanApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
```

- [ ] **Step 4: 实现根导航**

`MilanRoot.kt`：

```kotlin
package com.milan.b01.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.milan.b01.core.model.ApiError
import com.milan.b01.core.model.ApiException
import com.milan.b01.core.model.Vehicle
import com.milan.b01.core.util.Redactor
import com.milan.b01.core.util.toUserMessage
import com.milan.b01.data.auth.Session
import com.milan.b01.data.vehicle.VehicleRepository
import com.milan.b01.ui.auth.AuthScreen
import com.milan.b01.ui.auth.AuthViewModel
import com.milan.b01.ui.components.ErrorView
import com.milan.b01.ui.components.LoadingView
import com.milan.b01.ui.home.HomeScreen
import com.milan.b01.ui.home.HomeViewModel
import com.milan.b01.ui.settings.SettingsScreen
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import kotlinx.coroutines.launch

sealed interface RootState {
    data object Loading : RootState
    data object LoggedOut : RootState
    data class Ready(val vehicle: Vehicle, val session: Session) : RootState
    data class Error(val message: String) : RootState
}

class RootLoader(
    private val loadSession: suspend () -> Session?,
    private val vehicleRepository: VehicleRepository,
    private val clearSession: suspend () -> Unit,
) {
    suspend fun load(): RootState {
        val session = loadSession() ?: return RootState.LoggedOut
        val vehicles = vehicleRepository.refresh().getOrElse { error ->
            if (error is ApiException && error.kind == ApiError.AuthExpired) {
                clearSession()
                return RootState.LoggedOut
            }
            return RootState.Error(error.toUserMessage())
        }
        val selected = vehicleRepository.selected() ?: vehicles.firstOrNull()
            ?: return RootState.Error("账号下没有车辆")
        return RootState.Ready(selected, session)
    }
}

@Composable
fun MilanRoot(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<RootState>(RootState.Loading) }
    var reloadToken by remember { mutableIntStateOf(0) }

    val loader = remember(container) {
        RootLoader(
            loadSession = container.authRepository::restore,
            vehicleRepository = container.vehicleRepository,
            clearSession = container.sessionManager::clear,
        )
    }

    LaunchedEffect(reloadToken) {
        state = RootState.Loading
        state = loader.load()
    }

    when (val current = state) {
        RootState.Loading -> LoadingView()
        RootState.LoggedOut -> AuthRoute(
            container = container,
            authKey = reloadToken,
            onLoggedIn = { reloadToken++ },
        )
        is RootState.Ready -> MainScaffold(
            container = container,
            root = current,
            sessionKey = reloadToken,
            onLogout = {
                scope.launch {
                    container.statusRepository.clearCache()
                    container.vehicleRepository.clearLocalData()
                    container.authRepository.logout()
                    reloadToken++
                }
            },
        )
        is RootState.Error -> ErrorView(
            message = current.message,
            actionLabel = "重试",
            onAction = { reloadToken++ },
        )
    }
}

@Composable
private fun AuthRoute(
    container: AppContainer,
    authKey: Int,
    onLoggedIn: () -> Unit,
) {
    val authViewModel: AuthViewModel = viewModel(
        key = "auth-$authKey",
        factory = viewModelFactory {
            initializer { AuthViewModel(container.authRepository) }
        },
    )
    AuthScreen(viewModel = authViewModel, onLoggedIn = onLoggedIn)
}

@Composable
private fun MainScaffold(
    container: AppContainer,
    root: RootState.Ready,
    sessionKey: Int,
    onLogout: () -> Unit,
) {
    var tab by remember { mutableStateOf(MainTab.HOME) }

    Scaffold(
        containerColor = MilanBackground,
        bottomBar = {
            NavigationBar(containerColor = MilanSurface) {
                MainTab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .background(
                                        if (tab == item) MilanPrimary else MilanSecondary,
                                        CircleShape,
                                    )
                            )
                        },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                MainTab.HOME -> HomeRoute(container, root.vehicle, sessionKey)
                MainTab.SETTINGS -> SettingsScreen(
                    maskedPhone = Redactor.maskPhone(root.session.phone),
                    vehicleName = root.vehicle.name,
                    onLogout = onLogout,
                )
            }
        }
    }
}

@Composable
private fun HomeRoute(
    container: AppContainer,
    vehicle: Vehicle,
    sessionKey: Int,
) {
    val homeViewModel: HomeViewModel = viewModel(
        key = "home-${vehicle.vin}-$sessionKey",
        factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    vin = vehicle.vin,
                    statusRepository = container.statusRepository,
                    clock = container.clock,
                )
            }
        },
    )

    LifecycleStartEffect(homeViewModel) {
        homeViewModel.start()
        onStopOrDispose { homeViewModel.stop() }
    }

    val state by homeViewModel.state.collectAsStateWithLifecycle()
    HomeScreen(
        vehicle = vehicle,
        state = state,
        onRefresh = homeViewModel::refresh,
    )
}

private enum class MainTab(val label: String) {
    HOME("首页"),
    SETTINGS("我的"),
}
```

- [ ] **Step 5: 实现设置页并接入 Activity**

`SettingsScreen.kt`：

```kotlin
package com.milan.b01.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.milan.b01.BuildConfig
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanText

@Composable
fun SettingsScreen(
    maskedPhone: String,
    vehicleName: String,
    onLogout: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Text(
            text = "我的",
            color = MilanText,
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = "账户",
            color = MilanSecondary,
            style = MaterialTheme.typography.labelMedium,
        )
        Text(
            text = maskedPhone,
            color = MilanText,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = "当前车辆",
            color = MilanSecondary,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 24.dp),
        )
        Text(
            text = vehicleName,
            color = MilanText,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        OutlinedButton(
            onClick = onLogout,
            modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
        ) {
            Text("退出登录")
        }
        Spacer(Modifier.height(40.dp))
        Text(
            text = "MILAN 为非官方个人项目，仅用于本人车辆。车况与控制依赖官方服务，可能受网络、车辆休眠与限流影响。",
            color = MilanSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = "版本 ${BuildConfig.VERSION_NAME}",
            color = MilanSecondary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 12.dp),
        )
        Spacer(Modifier.height(24.dp))
    }
}
```

`MainActivity.kt`（完整替换）：

```kotlin
package com.milan.b01.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as MilanApp).container
        setContent {
            MilanTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MilanBackground,
                ) {
                    MilanRoot(container)
                }
            }
        }
    }
}
```

`AndroidManifest.xml`：在 `<application>` 上增加 `android:name=".app.MilanApp"`：

```xml
<application
    android:name=".app.MilanApp"
    android:allowBackup="false"
    android:icon="@mipmap/ic_launcher"
    android:label="@string/app_name"
    android:supportsRtl="true"
    android:theme="@style/Theme.Milan"
    android:usesCleartextTraffic="false">
```

- [ ] **Step 6: 运行测试与构建**

```bash
./gradlew :app:testDebugUnitTest --tests "com.milan.b01.app.RootLoaderTest" --stacktrace
./gradlew :app:assembleDebug --stacktrace
```

Expected: `RootLoaderTest` 3 个测试通过；`assembleDebug` 成功生成 `app/build/outputs/apk/debug/app-debug.apk`。

- [ ] **Step 7: 真机冒烟测试**

有设备时：

```bash
./gradlew :app:installDebug
adb shell am start -n com.milan.b01/.app.MainActivity
```

按顺序检查：

1. 首次启动显示登录页；手机号少于 11 位时提示“请输入 11 位手机号”。
2. 输入本人手机号，收到验证码；按钮进入 60 秒倒计时。
3. 输入验证码登录；登录成功后进入首页，标题显示车辆名称。
4. 首页显示 SOC、续航、座舱温度、充电状态、四轮胎压、总里程、锁车状态。
5. 下拉刷新与右上角“刷新”均能更新；10 秒内重复点击不重复请求。
6. 首页前台停留 45 秒，状态自动刷新。
7. 打开飞行模式后切到后台 2 分钟再回来，显示离线标记；关闭飞行模式并刷新后恢复“在线”。
8. 打开飞行模式后下拉刷新，显示“离线 · 显示上次数据”，数据仍可见。
9. 关闭飞行模式后刷新，离线提示消失。
10. 切到“我的”，显示脱敏手机号；退出登录回到登录页。

没有设备时：在 Task 15 记录“真机冒烟未执行”，不得声称已验证。

- [ ] **Step 8: 提交**

```bash
git add app/src/main/java/com/milan/b01/app app/src/main/java/com/milan/b01/ui/settings app/src/main/AndroidManifest.xml app/src/test/java/com/milan/b01/app
git commit -m "feat: wire app container root navigation and settings"
```

---

### Task 15: 全量验证与 M1 收尾

**Files:**
- Modify: `spike/auth-probe/RESULT.md`（如 M0 结果有更新）
- No production files.

**Interfaces:**
- Consumes: Tasks 1–14。
- Produces: 通过验证的 M1 构建、`m1-foundation` 标签、执行报告。

- [ ] **Step 1: 运行全部 JVM 单元测试**

```bash
./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`。至少覆盖：

- `OldSignerTest`、`PhoneCipherTest`、`GatewaySignerTest`
- `RedactorTest`、`FormattersTest`
- `ApiClientTest`
- `SessionManagerTest`、`SessionStoreImplTest`
- `AuthRepositoryTest`、`AuthViewModelTest`
- `StatusMapperTest`、`VehicleRepositoryTest`、`StatusRepositoryTest`
- `MilanDatabaseTest`
- `HomeViewModelTest`
- `RootLoaderTest`

若失败，先修代码，不允许用 `--continue` 或忽略测试的方式收尾。

- [ ] **Step 2: 运行 lint**

```bash
./gradlew :app:lintDebug --stacktrace
```

Expected: `BUILD SUCCESSFUL`，无 error。允许 warning；把新增 warning 数量记录到最终报告。

- [ ] **Step 3: 构建 debug APK**

```bash
./gradlew :app:assembleDebug --stacktrace
ls -lh app/build/outputs/apk/debug/app-debug.apk
```

Expected: APK 存在且非空。

- [ ] **Step 4: 运行探针测试**

```bash
cd spike/auth-probe
../../gradlew test --stacktrace
```

Expected: `BUILD SUCCESSFUL`，`AuthProbeTest`、`JsonRedactorTest`、`GatewaySignerTest`、`GatewayAuthTest` 通过。

- [ ] **Step 5: 有设备时运行 instrumented tests**

```bash
./gradlew :app:connectedDebugAndroidTest --stacktrace
```

Expected: `ComponentTest` 3 个测试通过。没有设备时记录“未执行”。

- [ ] **Step 6: 复核 M0 结论**

打开 `spike/auth-probe/RESULT.md`，确认：

- `Decision: GO`；否则后续功能不得继续扩展。
- 没有手机号、验证码、Token、完整 VIN、坐标或请求体原文。
- 若 M0 为 `LIMITED`，确认 App 只保留只读/导入 token 路径，且已在报告中说明限制。

- [ ] **Step 7: 打标签并提交收尾**

```bash
git status --short
git add -A
git commit -m "chore: finalize M1 foundation verification"
git tag -a m1-foundation -m "M1: auth, vehicle list, offline status home"
git tag --list "m1-*"
```

若 `git status --short` 为空，跳过 commit，直接打标签。

注意：`git add -A` 前确认 `.probe-session.json`、`.probe-device.ids`、`local.properties`、`*.keystore`、`*.jks` 没有被加入；如果 `git status` 出现这些文件，先修正 `.gitignore`，不要提交。

- [ ] **Step 8: 写最终报告**

报告必须包含：

```markdown
# M1 完成报告

- M0 结论: GO / LIMITED / NO-GO
- 单元测试: 通过数量 / 失败数量
- Lint: error 数量 / warning 数量
- Debug APK: 路径与大小
- Instrumented tests: 通过 / 未执行（原因）
- 真机冒烟: 通过 / 未执行（原因）
- 未完成项: PIN、控制、历史分析、小组件/磁贴、发布签名
- 已知风险: 风控、车辆休眠、限流、协议变更
```

不得把手机号、验证码、Token、完整 VIN、坐标写入报告。

---

## 规格覆盖与自审

### FR 覆盖

| 规格 | 实现任务 | 说明 |
|---|---|---|
| FR-1.1 短信登录 | Task 3、9、12 | 手机号 + 短信验证码；用户本人输入 |
| FR-1.2 设备标识 | Task 3、9 | 稳定 32 位十六进制 deviceId / smDeviceId |
| FR-1.3 PIN 与生物识别 | 延后到 Plan 2 | M1 不含控制，首次控车前再实现 |
| FR-1.4 会话刷新 | Task 8 | 单飞刷新、5 分钟余量、401 重试一次 |
| FR-1.5 退出登录 | Task 9、10、14 | 清除 Keystore 会话、车辆列表与车况快照；偏好后续实现 |
| FR-1.6 多车选择 | Task 10、14 | 拉取车辆列表，默认选第一辆；选择 UI 在 Plan 2 |
| FR-2.1 实时车况 | Task 10、13 | SOC、续航、里程、座舱温度、锁车、挡位、充电、胎压 |
| FR-2.2 充电与胎压 | Task 10、13 | 充电功率由电压×电流计算；四轮胎压 bar |
| FR-2.3 缓存与离线 | Task 10、13 | Room 快照、离线标记、2 分钟过期标记 |
| FR-2.4 手动刷新 | Task 13 | 下拉刷新 + 按钮；10 秒节流 |
| FR-2.5 前台轮询 | Task 13 | 45 秒；生命周期停止即停 |
| FR-2.6 地图与位置 | 延后到 Plan 2 | 信号已保留经纬度，但 M1 不展示地图 |
| FR-7.1 离线优先 | Task 10、13 | 先展示 Room 最新快照，再刷新 |
| FR-7.2 错误分类 | Task 7、12 | Network/AuthExpired/RateLimited/VehicleAsleep 等 |
| FR-7.3 无静默重试 | Task 7、8 | 控制 POST 不在本期；状态查询仅在 401 时刷新重试一次 |
| FR-7.4 本地数据保留 | Task 8、10 | 退出只清会话；30 天快照裁剪；历史数据后续使用 |
| NFR 安全 | Task 8 | Keystore AES-GCM；日志脱敏；禁止明文流量 |
| NFR 深色主题 | Task 11 | 固定深色；特斯拉风格令牌 |
| NFR 中文本地化 | Task 1、11–14 | 仅中文；`resourceConfigurations += "zh-rCN"` |

### 明确延后

- PIN 校验、生物识别：Plan 2（控制功能前置）。
- 远程控制、控制结果轮询、控制历史：Plan 2。
- 历史驾驶/充电分析、图表、导出：Plan 3。
- 4×2 小组件、两个快捷设置磁贴：Plan 4。
- 地图、位置隐私开关、地理围栏：Plan 2/3。
- 空调状态卡、充电电压/电流明细、胎温展示：Plan 3（数据已保留在 `VehicleStatus.raw`）。
- 发布签名、混淆、隐私政策、开源许可证、应用商店材料：Plan 5。
- BLE 数字钥匙、家庭共享、3D 展车、OTA、推送、iOS/Web/watch：不在当前路线图。

### 已知限制

- 官方协议文档中没有已核实的车外温度信号，M1 的 `outsideTempC` 为 `null`，首页不展示外温；M0 若确认信号再补。
- 车辆列表的 `funcConfig` 能力解析是启发式字符串匹配，B01 实际字段需在 M0/M1 真车数据中复核；能力缺失时 UI 不展示对应控制。
- 车型名称、协议路径与签名常量可能随官方 App 更新变化；所有常量集中在 `Protocol` 与 `SignalTable`，便于修正。
- M1 不包含 PIN，因此登录成功后直接进入首页；在 Plan 2 加入控制前必须补上 PIN 校验。

### 计划自审记录

- M0 的 Task 3 只做短信登录，Task 4 才引入网关，二者可独立编译与测试。
- 所有跨任务类型已对齐：`Session`、`VehicleStatus`、`AuthRepository`、`StatusRepository`、`VehicleRepository`。
- 测试中的协程用法已改为 `runTest` + `runCurrent`/`advanceTimeBy`，不嵌套 `runTest`。
- `FakeVehicleDao.select` 使用显式复制，不依赖 `MutableMap.replaceAll`。
- `MilanDatabaseTest` 直接断言 `capturedAt = 200L`。
- 未使用占位符；所有代码步骤均可直接执行。


