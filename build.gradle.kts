buildscript {
    dependencies {
        // AGP 9 内置 Kotlin，默认锁 KGP 2.2.10；这里显式提到与版本目录一致的 KGP/KSP。
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0-RC2")
        classpath("com.google.devtools.ksp:symbol-processing-gradle-plugin:2.3.14")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

// ktlint 用固定版本的 standalone CLI，不引 Gradle 插件：
// 插件与 Gradle/AGP 的兼容性由插件方决定，CLI 只依赖 JDK，升级边界更清楚。
val ktlintClasspath = configurations.create("ktlintClasspath")
dependencies {
    add(ktlintClasspath.name, "com.pinterest.ktlint:ktlint-cli:1.8.0") {
        isTransitive = false
        artifact {
            type = "jar"
            classifier = "all"
        }
    }
}

val ktlintTargets = listOf(
    "app/src/**/*.kt",
    "core/src/**/*.kt",
    "benchmark/src/**/*.kt",
    "*.kts",
    "app/*.kts",
    "core/*.kts",
    "benchmark/*.kts",
)

tasks.register<JavaExec>("ktlintCheck") {
    group = "verification"
    description = "Ktlint 检查源码、测试与 Gradle 脚本"
    classpath = ktlintClasspath
    mainClass.set("com.pinterest.ktlint.Main")
    args = ktlintTargets + listOf("--reporter=plain", "--relative")
    workingDir = rootDir
}

tasks.register<JavaExec>("ktlintFormat") {
    group = "verification"
    description = "Ktlint 自动修正可修的格式问题"
    classpath = ktlintClasspath
    mainClass.set("com.pinterest.ktlint.Main")
    args = listOf("-F") + ktlintTargets + listOf("--reporter=plain", "--relative")
    workingDir = rootDir
}
