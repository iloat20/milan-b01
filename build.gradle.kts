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
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
