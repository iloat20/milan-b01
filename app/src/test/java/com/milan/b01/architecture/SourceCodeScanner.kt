package com.milan.b01.architecture

/**
 * 架构门禁用的源码扫描器。
 *
 * 边界测试除了识别 `import` 行，还要能抓住"不写 import、直接写全限定名"的内联引用
 * （例如 `com.milan.b01.widget.Foo()`）。做包名匹配前必须先剥掉注释与字符串字面量，
 * 否则 KDoc/文案里出现的包名会被误报成越界。
 *
 * 剥噪是**文件级**的有状态扫描：[strip] 一次吃进整个文件，跨行的块注释（含 KDoc，
 * 以及单行写成一行的 KDoc）与三引号原始字符串都按状态机跨行处理。
 */
internal object SourceCodeScanner {

    /** 一行源码的两种视图：[raw] 原样（用来认 import/package 声明），[code] 剥掉注释与字符串后的纯代码。 */
    data class Line(val number: Int, val raw: String, val code: String)

    /** 逐行剥噪，保留原始行号（1 起）。块注释 / 原始字符串状态跨行延续。 */
    fun strip(lines: List<String>): List<Line> {
        var inBlock = false
        var inRaw = false
        val out = ArrayList<Line>(lines.size)
        for ((index, raw) in lines.withIndex()) {
            val code = StringBuilder(raw.length)
            var i = 0
            var inString = false
            var quote = ' '
            while (i < raw.length) {
                val c = raw[i]
                if (inBlock) {
                    if (c == '*' && i + 1 < raw.length && raw[i + 1] == '/') {
                        inBlock = false
                        i += 2
                    } else {
                        i++
                    }
                    continue
                }
                if (inRaw) {
                    if (raw.startsWith("\"\"\"", i)) {
                        inRaw = false
                        i += 3
                    } else {
                        i++
                    }
                    continue
                }
                if (inString) {
                    if (c == '\\') {
                        i += 2
                        continue
                    }
                    if (c == quote) inString = false
                    i++
                    continue
                }
                if (raw.startsWith("\"\"\"", i)) {
                    inRaw = true
                    i += 3
                    continue
                }
                if (c == '"' || c == '\'') {
                    inString = true
                    quote = c
                    i++
                    continue
                }
                if (c == '/' && i + 1 < raw.length && raw[i + 1] == '/') break
                if (c == '/' && i + 1 < raw.length && raw[i + 1] == '*') {
                    inBlock = true
                    i += 2
                    continue
                }
                code.append(c)
                i++
            }
            out.add(Line(index + 1, raw, code.toString()))
        }
        return out
    }

    /** 单行便捷版；跨行注释/原始字符串场景请用 [strip]。 */
    fun codeOf(line: String): String = strip(listOf(line)).single().code

    /** import/package 声明行：全限定名规则不把它当成内联引用。 */
    fun isDeclaration(line: String): Boolean {
        val trimmed = line.trimStart()
        return trimmed.startsWith("import ") || trimmed.startsWith("package ")
    }

    /** 在纯代码片段里返回第一个命中的禁用全限定名前缀；未命中返回 null。 */
    fun matchedPrefix(code: String, forbidden: List<String>): String? =
        forbidden.firstOrNull { code.contains(it) }
}