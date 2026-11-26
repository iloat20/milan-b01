package com.milan.b01.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第二轮边界门禁：补上 [ArchitectureBoundaryTest] 放过的三类越界。
 *
 * 上一版只检查了 `domain/data/protocol` 不 import `ui/widget/work/app`，
 * 于是"domain 直接 import android.content.Context"和"domain 直接摸
 * StatusMirror 静态单例"都合法。这里把这两条堵上，并给 ui 加一条
 * "不直接构造仓储"的规则。
 *
 * 超长文件用"基线棘轮"而不是硬阈值：存量文件登记在 `tools/long-file-baseline.txt`，
 * 只允许变短，不允许变长，也不允许出现新的超长文件。
 */
class ArchitectureRulesTest {

    private val sourceRoot = File("src/main/java/com/milan/b01")
    private val baselineFile = File("../tools/long-file-baseline.txt")

    @Test
    fun `domain 不依赖 Android 平台`() {
        val offenders = ktFiles("domain").flatMap { file ->
            file.readLines()
                .map(String::trim)
                .filter { it.startsWith("import android.") }
                .map { "${rel(file)}: $it" }
        }
        assertTrue(
            "domain 出现 Android 依赖，UseCase 将无法在纯 JVM 上测试：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `domain 不碰 data 层的静态镜像`() {
        val offenders = ktFiles("domain").flatMap { file ->
            file.readLines()
                .withIndex()
                // 注释里可以解释"为什么不这么写"，只检查真正的代码行。
                .filter { (_, line) -> !line.trimStart().let { it.startsWith("*") || it.startsWith("//") } }
                .filter { (_, line) ->
                    Regex("""(\bStatusMirror\s*\.|^import\s+.*\.StatusMirror\b)""").containsMatchIn(line)
                }
                .map { (index, line) -> "${rel(file)}:${index + 1}: ${line.trim()}" }
        }
        assertTrue(
            "domain 直接调用了 StatusMirror，应当改走 ControlMirror 端口：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `ui 不直接构造仓储`() {
        val pattern = Regex(
            """\b(SessionRepository|VehicleRepository|HistoryRepository|StatusCache|ControlQueue)\s*\(""",
        )
        val offenders = ktFiles("ui").flatMap { file ->
            file.readLines()
                .withIndex()
                .filter { (_, line) -> pattern.containsMatchIn(line) }
                .map { (index, line) -> "${rel(file)}:${index + 1}: ${line.trim()}" }
        }
        assertTrue(
            "ui 直接构造了仓储/缓存，实例语义会被绕开；请从 AppUseCases 取：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `登录 UI 不直接依赖 SDK 协议实现与 AndroidViewModel`() {
        val forbiddenImports = listOf(
            "com.milan.b01.security.",
            "com.milan.b01.protocol.AuthApi",
            "com.milan.b01.data.SessionRepository",
            "androidx.lifecycle.AndroidViewModel",
        )
        val forbiddenCode = Regex("""\b(ShumeiSecurityManager|AuthApi|SessionRepository)\b""")
        val offenders = ktFiles("ui/login").flatMap { file ->
            file.readLines()
                .withIndex()
                .filter { (_, line) -> !line.trimStart().let { it.startsWith("*") || it.startsWith("//") } }
                .filter { (_, line) ->
                    line.trimStart().startsWith("import ") &&
                        forbiddenImports.any { prefix -> line.startsWith("import $prefix") } ||
                        forbiddenCode.containsMatchIn(line)
                }
                .map { (index, line) -> "${rel(file)}:${index + 1}: ${line.trim()}" }
        }
        assertTrue(
            "登录 UI 又直接摸到 SDK/协议/AndroidVM；应只依赖 AuthRepository：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `超长文件只减不增`() {
        val limit = 400
        val baseline = if (baselineFile.isFile) {
            baselineFile.readLines()
                .map(String::trim)
                .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains('|') }
                .associate { it.substringBefore('|').trim() to it.substringAfter('|').trim().toInt() }
        } else {
            emptyMap()
        }
        val offenders = mutableListOf<String>()
        listOf("ui", "protocol", "data", "widget").forEach { dir ->
            ktFiles(dir).forEach { file ->
                val lines = file.readLines().size
                if (lines > limit) {
                    val key = rel(file)
                    val allowed = baseline[key]
                    when {
                        allowed == null -> offenders += "$key: $lines 行（未登记，超过 $limit）"
                        lines > allowed -> offenders += "$key: $lines 行（基线 $allowed，只允许变短）"
                    }
                }
            }
        }
        assertTrue(
            "出现新的超长文件或存量文件变长：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    private fun ktFiles(packageDir: String): List<File> {
        val dir = File(sourceRoot, packageDir)
        assertTrue("找不到源码目录：${dir.absolutePath}", dir.isDirectory)
        return dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun rel(file: File): String =
        file.relativeTo(sourceRoot).path.replace('\\', '/')
}
