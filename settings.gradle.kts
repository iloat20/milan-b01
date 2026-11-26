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
// 纯 Kotlin/JVM 模块：协议与统计逻辑不依赖 Android，可独立编译与测试
include(":core")
// 性能基线：Macrobenchmark + baseline profile 生成器（需真机/模拟器才会真正执行）
include(":benchmark")
// AppState（Alpha）可行性验证；:app 不依赖它，验证结论写在 docs/review
include(":spike-appstate")
