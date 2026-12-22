package com.milan.b01.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 依赖方向门禁：谁可以 import 谁。
 *
 * 这不是“洁癖”：`domain` 一旦直接 import `widget`/`work`，UseCase 的单测就必须
 * 拉起 Glance/WorkManager；`data` 一旦 import `domain`，就会出现反向依赖和循环。
 * 用测试把它钉住，比写在 README 里更难绕过。
 */
class ArchitectureBoundaryTest {

    private val sourceRoot = File("src/main/java/com/milan/b01")

    @Test
    fun `domain 不依赖外层 ui widget work app`() {
        assertNoImports(
            packageDir = "domain",
            forbiddenPrefixes = listOf(
                "com.milan.b01.ui.",
                "com.milan.b01.widget.",
                "com.milan.b01.work.",
                "com.milan.b01.app.",
            ),
        )
    }

    @Test
    fun `data 不依赖 domain 或外层`() {
        assertNoImports(
            packageDir = "data",
            forbiddenPrefixes = listOf(
                "com.milan.b01.domain.",
                "com.milan.b01.ui.",
                "com.milan.b01.widget.",
                "com.milan.b01.work.",
                "com.milan.b01.app.",
            ),
        )
    }

    @Test
    fun `protocol 不依赖存储 domain 与系统入口`() {
        assertNoImports(
            packageDir = "protocol",
            forbiddenPrefixes = listOf(
                "com.milan.b01.data.",
                "com.milan.b01.domain.",
                "com.milan.b01.ui.",
                "com.milan.b01.widget.",
                "com.milan.b01.work.",
                "com.milan.b01.app.",
            ),
        )
    }

    private fun assertNoImports(packageDir: String, forbiddenPrefixes: List<String>) {
        val dir = File(sourceRoot, packageDir)
        assertTrue("找不到源码目录：${dir.absolutePath}", dir.isDirectory)
        val offenders = dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                SourceCodeScanner.strip(file.readLines())
                    .filter { line ->
                        if (SourceCodeScanner.isDeclaration(line.raw)) {
                            // import/package 行：按原有"import 前缀"规则匹配。
                            forbiddenPrefixes.any { line.raw.trimStart().startsWith("import $it") }
                        } else {
                            // 内联全限定名引用：剥掉注释/字符串后再匹配。
                            SourceCodeScanner.matchedPrefix(line.code, forbiddenPrefixes) != null
                        }
                    }
                    .map { line -> "${file.relativeTo(sourceRoot).path}: ${line.raw.trim()}" }
            }
            .toList()
        assertTrue("依赖方向越界：\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }
}
