package com.milan.b01.architecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
            findForbiddenLines(file, listOf("android."))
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
                        (
                            forbiddenImports.any { prefix -> line.startsWith("import $prefix") } ||
                                forbiddenCode.containsMatchIn(line)
                            )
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

    /**
     * 2026-12-04 目标架构的门禁：把"Kernel / Store / Surface"三条不变量变成测试。
     *
     * 这些规则现在全部通过，作用不是抓现行，而是**锁住方向**：
     * 以后想把业务判断塞回小组件、在页面里直接起 Worker、或在 ui 里另开一份
     * SharedPreferences，会先在 CI 里失败，而不是等到线上出现"两个入口各写一份状态"。
     */
    @Test
    fun `ui 不依赖后台调度实现`() {
        val forbidden = listOf("com.milan.b01.work.", "androidx.work.")
        val offenders = ktFiles("ui").flatMap { file -> findForbiddenLines(file, forbidden) }
        assertTrue(
            "ui 直接依赖了 Worker/WorkManager；页面只发事件，调度归 app/work：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `domain 不依赖 UI 与调度框架`() {
        // 只拦 UI/调度这一类；androidx.tracing 是可在纯 JVM 上空跑的诊断门面，不算平台依赖。
        val forbidden = listOf(
            "androidx.compose.",
            "androidx.activity.",
            "androidx.lifecycle.",
            "androidx.work.",
            "androidx.glance.",
            "androidx.navigation.",
        )
        val offenders = ktFiles("domain").flatMap { file -> findForbiddenLines(file, forbidden) }
        assertTrue(
            "domain 依赖了 UI/调度框架，UseCase 将无法在纯 JVM 上验证：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `桌面入口只读状态镜像`() {
        val call = Regex("""\bStatusMirror\s*\.\s*(\w+)\s*\(""")
        val readOnly = setOf("peek", "peekObserved", "activeEffect")
        val offenders = (ktFiles("widget") + ktFiles("tile")).flatMap { file ->
            file.readLines().withIndex()
                .filter { (_, line) -> !line.trimStart().let { it.startsWith("*") || it.startsWith("//") } }
                .mapNotNull { (index, line) ->
                    val name = call.find(line)?.groupValues?.get(1) ?: return@mapNotNull null
                    if (name in readOnly) null else "${rel(file)}:${index + 1}: $name"
                }
        }
        assertTrue(
            "小组件/磁贴写了状态镜像；桌面入口只能读投影，写必须回到 Store：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `状态镜像的写入口只在 data 与组合根`() {
        val call = Regex("""\bStatusMirror\s*\.\s*(\w+)\s*\(""")
        val readOnly = setOf("peek", "peekObserved", "activeEffect")
        val offenders = allKtFiles().flatMap { file ->
            val path = rel(file)
            if (path.startsWith("data/") || path.startsWith("app/")) {
                emptyList()
            } else {
                file.readLines().withIndex()
                    .filter { (_, line) -> !line.trimStart().let { it.startsWith("*") || it.startsWith("//") } }
                    .mapNotNull { (index, line) ->
                        val name = call.find(line)?.groupValues?.get(1) ?: return@mapNotNull null
                        if (name in readOnly) null else "$path:${index + 1}: $name"
                    }
            }
        }
        assertTrue(
            "data/ 与 app/（组合根）之外出现了状态写入，单写者被绕过：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `只有 data 层能拿镜像 SharedPreferences`() {
        val offenders = allKtFiles().flatMap { file ->
            val path = rel(file)
            if (path.startsWith("data/")) {
                emptyList()
            } else {
                file.readLines().withIndex()
                    .filter { (_, line) -> "StatusMirrorKeys.prefs(" in line }
                    .map { (index, line) -> "$path:${index + 1}: ${line.trim()}" }
            }
        }
        assertTrue(
            "data/ 之外直接打开了镜像 SharedPreferences；持久化细节只能留在 Store：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `UI 与桌面入口不直接下发协议指令`() {
        val call = Regex("""\b\w+\.sendControl\s*\(""")
        val offenders = (ktFiles("ui") + ktFiles("widget") + ktFiles("tile") + ktFiles("app")).flatMap { file ->
            file.readLines().withIndex()
                .filter { (_, line) -> !line.trimStart().let { it.startsWith("*") || it.startsWith("//") } }
                .filter { (_, line) -> call.containsMatchIn(line) }
                .map { (index, line) -> "${rel(file)}:${index + 1}: ${line.trim()}" }
        }
        assertTrue(
            "UI/桌面入口绕过了 ExecuteControlCommandUseCase 直接下发：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `core 保持纯 JVM`() {
        val dir = File("../core/src")
        assertTrue("找不到 core 源码目录：${dir.absolutePath}", dir.isDirectory)
        val offenders = dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                SourceCodeScanner.strip(file.readLines())
                    .filter { line ->
                        if (SourceCodeScanner.isDeclaration(line.raw)) {
                            line.raw.contains("android")
                        } else {
                            SourceCodeScanner.matchedPrefix(line.code, listOf("android.")) != null
                        }
                    }
                    .map { line ->
                        "${file.relativeTo(dir).path.replace('\\', '/')}:${line.number}: ${line.raw.trim()}"
                    }
            }
            .toList()
        assertTrue(
            "core 出现 Android 依赖，纯 JVM 协议/统计层被污染：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    private fun ktFiles(packageDir: String): List<File> {
        val dir = File(sourceRoot, packageDir)
        assertTrue("找不到源码目录：${dir.absolutePath}", dir.isDirectory)
        return dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun allKtFiles(): List<File> = sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun rel(file: File): String = file.relativeTo(sourceRoot).path.replace('\\', '/')

    /**
     * 命中禁用法则的行：import/package 行按 contains 匹配；其余代码行剥掉注释与字符串后，
     * 再按全限定名前缀匹配内联引用。
     */
    private fun findForbiddenLines(file: File, forbidden: List<String>): List<String> =
        SourceCodeScanner.strip(file.readLines())
            .filter { line ->
                if (SourceCodeScanner.isDeclaration(line.raw)) {
                    forbidden.any { line.raw.contains(it) }
                } else {
                    SourceCodeScanner.matchedPrefix(line.code, forbidden) != null
                }
            }
            .map { line -> "${rel(file)}:${line.number}: ${line.raw.trim()}" }

    @Test
    fun `scanner excludes comments strings declarations but catches inline fqn`() {
        val forbidden = listOf("com.milan.b01.widget.")
        val src = listOf(
            "// com.milan.b01.widget.Foo",
            "/** 由 [com.milan.b01.widget.Foo] 注入 */",
            "/*",
            " * com.milan.b01.widget.Bar",
            " */",
            "val x = \"com.milan.b01.widget.Foo\"",
            "val y = \"\"\"com.milan.b01.widget.Baz\"\"\"",
            "package com.milan.b01.widget",
            "val z = com.milan.b01.widget.Foo()",
        )
        val stripped = SourceCodeScanner.strip(src)
        assertEquals(src.size, stripped.size)
        for (i in 0..6) {
            assertNull("应剥掉注释/字符串：${src[i]}", SourceCodeScanner.matchedPrefix(stripped[i].code, forbidden))
        }
        assertTrue(SourceCodeScanner.isDeclaration(stripped[7].raw))
        assertNotNull(SourceCodeScanner.matchedPrefix(stripped[8].code, forbidden))
        // 跨行原始字符串里的"伪代码"同样不报。
        val raw = SourceCodeScanner.strip(listOf("val s = \"\"\"", "com.milan.b01.widget.Qux", "\"\"\""))
        assertNull(SourceCodeScanner.matchedPrefix(raw[1].code, forbidden))
        // 单行便捷版与原语义一致。
        assertNull(SourceCodeScanner.matchedPrefix(SourceCodeScanner.codeOf("// com.milan.b01.widget.Foo"), forbidden))
        assertNotNull(SourceCodeScanner.matchedPrefix(SourceCodeScanner.codeOf("val x = com.milan.b01.widget.Foo()"), forbidden))
    }
}
