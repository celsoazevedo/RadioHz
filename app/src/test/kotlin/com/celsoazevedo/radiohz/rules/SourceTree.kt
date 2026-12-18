package com.celsoazevedo.radiohz.rules

import java.io.File
import java.util.concurrent.TimeUnit

/** The repository's files, as the static rule tests see them. */
object SourceTree {
    /** The app's base package. The package rules are written relative to it. */
    const val BASE_PACKAGE = "com.celsoazevedo.radiohz"

    /**
     * The repository root: the nearest folder above the test's working folder with
     * settings.gradle.kts.
     */
    val root: File by lazy {
        val start = File(checkNotNull(System.getProperty("user.dir"))).absoluteFile
        generateSequence(start) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: error("No settings.gradle.kts in $start or above")
    }

    /**
     * Every file Git would commit: tracked files plus untracked files that are not ignored. Paths
     * are relative to [root] and use "/".
     */
    val files: List<String> by lazy {
        val process =
            ProcessBuilder("git", "ls-files", "-z", "--cached", "--others", "--exclude-standard")
                .directory(root)
                .redirectErrorStream(true)
                .start()
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        check(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0) {
            "The static rules need Git to list the repository's files. git ls-files said: $output"
        }
        output.split('\u0000').filter { it.isNotEmpty() && File(root, it).isFile }.distinct()
    }

    /** Kotlin and Java sources that ship in the app: everything under app/src except tests. */
    val mainSources: List<String> by lazy {
        files.filter {
            it.startsWith("app/src/") &&
                !it.startsWith("app/src/test/") &&
                !it.startsWith("app/src/androidTest/") &&
                (it.endsWith(".kt") || it.endsWith(".java"))
        }
    }

    fun read(path: String): String = File(root, path).readText()

    /** The text of the Kotlin or Java source at [path], comments blanked out by [codeOf]. */
    fun code(path: String): String = codeOf(read(path))

    /** The package a Kotlin or Java source declares, or null if it declares none. */
    fun packageOf(path: String): String? =
        Regex("""^\s*package\s+([\w.]+)""", RegexOption.MULTILINE)
            .find(read(path))
            ?.groupValues
            ?.get(1)
}

/** One broken rule, reported as path:line with the offending text. */
data class Violation(val path: String, val line: Int, val text: String) {
    override fun toString() = "$path:$line: ${text.trim()}"
}

/** Returns each line of [path] that [predicate] accepts. */
fun linesMatching(path: String, predicate: (String) -> Boolean): List<Violation> =
    SourceTree.read(path).lines().mapIndexedNotNull { index, line ->
        if (predicate(line)) Violation(path, index + 1, line) else null
    }

/** The violation at character [offset] of [text], the contents of [path]: its line, numbered. */
fun violationAt(path: String, text: String, offset: Int): Violation {
    val start = text.lastIndexOf('\n', offset - 1) + 1
    val end = text.indexOf('\n', offset).let { if (it < 0) text.length else it }
    val line = text.substring(0, offset).count { it == '\n' } + 1
    return Violation(path, line, text.substring(start, end))
}

/**
 * [source], a Kotlin or Java file, with every comment replaced by spaces. Line breaks, string
 * literals and code stay where they were, so offsets and line numbers still match the file. Rules
 * that look for code use this, so that a name in a comment neither breaks nor satisfies a rule.
 * With [blankStrings], the text inside string literals is blanked too (templates' code is kept).
 */
fun codeOf(source: String, blankStrings: Boolean = false): String {
    val out = source.toCharArray()
    var i = 0

    fun blank(from: Int, to: Int) {
        for (k in from until minOf(to, out.size)) if (out[k] != '\n') out[k] = ' '
    }

    /** Moves past [count] characters of a string literal's text. */
    fun literal(count: Int) {
        if (blankStrings) blank(i, i + count)
        i += count
    }

    // Each function starts after an opening token and returns the index after its closing one.
    lateinit var code: (Boolean) -> Unit

    fun string() {
        while (i < source.length) {
            when {
                source[i] == '\\' -> literal(2)
                source.startsWith("\${", i) -> {
                    i += 2
                    code(true)
                }
                source[i] == '"' || source[i] == '\n' -> {
                    i++
                    return
                }
                else -> literal(1)
            }
        }
    }

    fun rawString() {
        while (i < source.length) {
            when {
                source.startsWith("\${", i) -> {
                    i += 2
                    code(true)
                }
                source.startsWith("\"\"\"", i) -> {
                    // A raw string may end in more than three quotes; the last three close it.
                    while (source.startsWith("\"\"\"\"", i)) i++
                    i += 3
                    return
                }
                else -> literal(1)
            }
        }
    }

    code = { inTemplate ->
        var braces = 0
        while (i < source.length) {
            val c = source[i]
            when {
                source.startsWith("//", i) -> {
                    val end = source.indexOf('\n', i).let { if (it < 0) source.length else it }
                    blank(i, end)
                    i = end
                }
                source.startsWith("/*", i) -> {
                    // Kotlin block comments nest.
                    val start = i
                    var depth = 0
                    while (i < source.length) {
                        if (source.startsWith("/*", i)) {
                            depth++
                            i += 2
                        } else if (source.startsWith("*/", i)) {
                            depth--
                            i += 2
                            if (depth == 0) break
                        } else {
                            i++
                        }
                    }
                    blank(start, i)
                }
                source.startsWith("\"\"\"", i) -> {
                    i += 3
                    rawString()
                }
                c == '"' -> {
                    i++
                    string()
                }
                c == '\'' -> {
                    // A character literal: '"', '\'' or 'x'.
                    i += if (source.getOrNull(i + 1) == '\\') 4 else 3
                    while (i < source.length && source[i - 1] != '\'') i++
                }
                c == '{' -> {
                    braces++
                    i++
                }
                c == '}' -> {
                    i++
                    if (inTemplate && braces == 0) break
                    braces--
                }
                else -> i++
            }
        }
    }

    code(false)
    return String(out)
}

/** One argument of a call: its text, trimmed, and where that text starts in the source. */
data class Argument(val text: String, val start: Int)

/**
 * The arguments of the call whose opening parenthesis is at [open] in [code] (comments already
 * blanked), split at the commas that are not inside brackets or string literals. A trailing lambda
 * after the closing parenthesis is not included.
 */
fun callArguments(code: String, open: Int): List<Argument> {
    require(code[open] == '(') { "No call at $open" }
    val arguments = mutableListOf<Argument>()
    var depth = 0
    var start = open + 1
    var i = open + 1

    fun add(end: Int) {
        val raw = code.substring(start, end)
        val text = raw.trim()
        if (text.isNotEmpty()) arguments += Argument(text, start + raw.indexOf(text))
    }

    while (i < code.length) {
        when (code[i]) {
            '(',
            '[',
            '{' -> depth++
            ')',
            ']',
            '}' -> {
                if (depth == 0) {
                    add(i)
                    return arguments
                }
                depth--
            }
            ',' ->
                if (depth == 0) {
                    add(i)
                    start = i + 1
                }
            '"' -> {
                i = skipStringLiteral(code, i)
                continue
            }
        }
        i++
    }
    return arguments
}

/** The index just after the string literal that starts at [start] in [code]. */
private fun skipStringLiteral(code: String, start: Int): Int {
    if (code.startsWith("\"\"\"", start)) {
        val end = code.indexOf("\"\"\"", start + 3)
        return if (end < 0) code.length else end + 3
    }
    var i = start + 1
    while (i < code.length && code[i] != '"' && code[i] != '\n') {
        i += if (code[i] == '\\') 2 else 1
    }
    return i + 1
}

/** Fails with [rule], [fix] and every violation, one per line. */
fun assertNoViolations(rule: String, fix: String, violations: List<Violation>) {
    if (violations.isNotEmpty()) {
        throw AssertionError(
            buildString {
                appendLine(rule)
                appendLine(fix)
                violations.forEach { appendLine("  $it") }
            },
        )
    }
}
