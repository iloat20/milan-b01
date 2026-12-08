plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.detekt)
}

/*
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

detekt {
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    buildUponDefaultConfig = false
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

/**
 * 变异测试只覆盖三个“快、纯 JVM”的核心目标：
 * - ControlEffectArbitration：控车 effect 仲裁
 * - ControlTimeline：控车时间线
 * - CommandKey：指令身份
 *
 * 不把 ControlPhaseMachine 的模型穷举 / 属性测试塞进来：PITest 每个 mutant 都会重跑
 * 目标测试，6.6M 次转移那条会把一次变异跑到小时级。这里只配对应的定向单测。
 */
val pitest = configurations.create("pitest")

dependencies {
    pitest("org.pitest:pitest-command-line:1.30.2")
}

tasks.register<JavaExec>("pitest") {
    group = "verification"
    description = "Run PITest mutation testing on the fast, pure-JVM control core."
    dependsOn(tasks.named("testClasses"))

    val testRuntime = sourceSets["test"].runtimeClasspath
    classpath = pitest + testRuntime
    mainClass.set("org.pitest.mutationtest.commandline.MutationCoverageReport")

    args(
        "--reportDir", layout.buildDirectory.dir("reports/pitest").get().asFile.absolutePath,
        "--targetClasses", "com.milan.b01.control.ControlEffectArbitration*,com.milan.b01.control.ControlTimeline*,com.milan.b01.protocol.CommandKey*",
        "--excludedClasses", "*Test",
        "--targetTests", "com.milan.b01.control.ControlEffectArbitrationTest,com.milan.b01.control.ControlTimelineTest,com.milan.b01.protocol.CommandKeyTest",
        "--sourceDirs", "src/main/kotlin",
        "--classPath", testRuntime.asPath,
        "--outputFormats", "HTML,XML",
        "--timestampedReports=false",
        "--excludedMethods", "equals,hashCode,toString,getWireLabel",
        // 不用默认全集：Kotlin 编译器会插入大量 Intrinsics.checkNotNullParameter /
        // checkNotNullExpressionValue 调用，VoidMethodCallMutator 把它们删掉也会被算作
        // 存活 mutant，分数被稀释成噪声。这里只保留会改变业务判断的 mutator。
        "--mutators", "CONDITIONALS_BOUNDARY,NEGATE_CONDITIONALS,INCREMENTS,INVERT_NEGS,MATH,TRUE_RETURNS,FALSE_RETURNS,EMPTY_RETURNS,NULL_RETURNS,PRIMITIVE_RETURNS",
        "--mutationThreshold", "90",
        "--coverageThreshold", "80",
    )
}
