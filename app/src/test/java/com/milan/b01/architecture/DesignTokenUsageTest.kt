package com.milan.b01.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 设计令牌门禁：`ui/theme` 之外不许直接写颜色构造和裸字号。
 *
 * 这是“业务页禁止硬编码颜色与字号”的可执行版本：新增页面如果写 `Color(0xFF...)`
 * 或 `fontSize = 17.sp`，本测试直接失败，而不是等视觉评审时靠人眼发现。
 *
 * 颜色字面量包括 `Color.White` / `Color.Black` / `Color(0x...)`；字号只检查
 * `fontSize = <数字>.sp`。`letterSpacing` 仍允许按排版需要临时写，避免把
 * 字距也做成没有语义的令牌。
 */
class DesignTokenUsageTest {

    private val uiRoot = File("src/main/java/com/milan/b01/ui")

    @Test
    fun `ui theme 之外不写颜色字面量`() {
        val offenders = ktFiles()
            .flatMap { file ->
                codeLines(file)
                    .filter { (_, line) ->
                        Regex("""Color\(0x|Color\.White|Color\.Black""").containsMatchIn(line)
                    }
                    .map { (number, line) -> "${rel(file)}:$number: ${line.trim()}" }
            }
            .toList()
        assertTrue(
            "业务/组件层出现颜色字面量，改用 MilanTheme 的语义色：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `ui theme 之外不写裸字号`() {
        val offenders = ktFiles()
            .flatMap { file ->
                codeLines(file)
                    .filter { (_, line) -> Regex("""fontSize\s*=\s*\d+(\.\d+)?\.sp""").containsMatchIn(line) }
                    .map { (number, line) -> "${rel(file)}:$number: ${line.trim()}" }
            }
            .toList()
        assertTrue(
            "业务/组件层出现裸字号，改用 MilanTextSize：\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    private fun ktFiles(): Sequence<File> =
        uiRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.relativeTo(uiRoot).invariantSeparatorsPath.split('/').firstOrNull() != "theme" }

    private fun codeLines(file: File): Sequence<Pair<Int, String>> =
        file.readLines().asSequence().mapIndexed { index, line ->
            (index + 1) to line
        }.filter { (_, line) ->
            val trimmed = line.trimStart()
            !trimmed.startsWith("//") && !trimmed.startsWith("*")
        }

    private fun rel(file: File): String = file.relativeTo(uiRoot).invariantSeparatorsPath
}
