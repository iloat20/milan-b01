plugins {
    alias(libs.plugins.kotlin.jvm)
}

/**
 * 纯 Kotlin/JVM 模块：协议与统计逻辑。
 *
 * 约束（改这个文件前先想清楚）：
 * - 不许出现 `android.*` / `androidx.*` / Compose 依赖。需要 Context 或 Log 时，
 *   在本模块定义最小接口（如 `ProtocolEnvironment`），由 :app 提供实现并注入。
 * - `org.json` 是 **compileOnly + testImplementation**：真机运行时用 Android 框架自带的实现，
 *   JVM 单测用 Maven 上的真实实现。这样 APK 里不会多出一份重复的 org.json 类，
 *   又能在纯 JVM 下跑解析测试（这也是 EnergyParser 能离开 Robolectric 的原因）。
 */
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    compileOnly(libs.json)
    testImplementation(libs.json)
    testImplementation(libs.junit)
}

tasks.withType<Test>().configureEach {
    useJUnit()
}

// "不许粘 Android" 由 src/test 的 NoAndroidDependencyTest 机器校验：
// 它同时检查运行期 classpath 与源码 import，比写在文档里的约定更难绕过。
