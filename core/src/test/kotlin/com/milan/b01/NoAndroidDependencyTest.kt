package com.milan.b01

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 守住 :core 的模块边界：**纯 Kotlin/JVM，不碰 Android**。
 *
 * 为什么写成测试而不是约定：这条例外只会被"临时引一下 androidx"破掉，
 * 而破掉之后的表现是编译能过、真机才炸（或者反过来拖慢单元测试）。
 * 放进 `check` 里失败即红，比写在 README 里可靠。
 */
class NoAndroidDependencyTest {

    @Test
    fun `运行期 classpath 不含 Android 构件`() {
        val entries = System.getProperty("java.class.path").orEmpty()
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
        val offenders = entries.filter { path ->
            val name = File(path).name
            name.startsWith("androidx") ||
                name.startsWith("com.android") ||
                name == "android.jar" ||
                name.startsWith("robolectric")
        }
        assertTrue(":core 的运行期 classpath 里出现了 Android 构件：$offenders", offenders.isEmpty())
    }

    @Test
    fun `源码不 import Android`() {
        // Gradle 的 Test 任务以模块目录为工作目录。
        val srcDir = File("src")
        assertTrue("找不到源码目录：${srcDir.absolutePath}", srcDir.isDirectory)
        val offenders = srcDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .mapNotNull { file ->
                val badLines = file.readLines().filter { line ->
                    val trimmed = line.trim()
                    trimmed.startsWith("import android.") || trimmed.startsWith("import androidx.")
                }
                if (badLines.isEmpty()) null else "${file.path}: ${badLines.first().trim()}"
            }
            .toList()
        assertTrue(":core 源码里出现了 Android import：$offenders", offenders.isEmpty())
    }
}
