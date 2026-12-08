package com.happypuppy.neonbreaker

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EnginePurityGuardTest {
    private val forbiddenImportRegex = Regex("""^\s*import\s+(android|androidx|com\.badlogic\.gdx)\.""")
    private val forbiddenReferenceRegex = Regex("""\b(android|androidx|com\.badlogic\.gdx)\.""")

    private val pureKotlinSourceFiles = listOf(
        "NeonBreakerEngine.kt",
        "StartupSplashController.kt",
        "MenuUiController.kt",
        "ScreenLayout.kt",
        "NeonBreakerPalette.kt",
        "NeonBreakerSaveCodec.kt",
        "AppBuildInfo.kt",
        "NeonBreakerAudioController.kt",
    )

    private fun resolveMainSourceDir(): File {
        val candidates = listOf(
            File("src/main/java/com/happypuppy/neonbreaker"),
            File("app/src/main/java/com/happypuppy/neonbreaker"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate main source directory from ${System.getProperty("user.dir")}")
    }

    private fun stripKotlinComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        val n = source.length
        var blockCommentDepth = 0
        var inLineComment = false
        var inString = false
        var inRawString = false
        var inChar = false

        while (i < n) {
            val ch = source[i]
            val next = if (i + 1 < n) source[i + 1] else '\u0000'

            when {
                inLineComment -> {
                    if (ch == '\n') {
                        inLineComment = false
                        out.append(ch)
                    }
                    i++
                }
                blockCommentDepth > 0 -> {
                    if (ch == '/' && next == '*') {
                        blockCommentDepth++
                        i += 2
                    } else if (ch == '*' && next == '/') {
                        blockCommentDepth--
                        i += 2
                    } else {
                        if (ch == '\n') out.append(ch)
                        i++
                    }
                }
                inRawString -> {
                    if (ch == '"' && next == '"' && i + 2 < n && source[i + 2] == '"') {
                        out.append("\"\"\"")
                        inRawString = false
                        i += 3
                    } else {
                        out.append(ch)
                        i++
                    }
                }
                inString -> {
                    out.append(ch)
                    if (ch == '\\' && i + 1 < n) {
                        out.append(next)
                        i += 2
                    } else {
                        if (ch == '"') inString = false
                        i++
                    }
                }
                inChar -> {
                    out.append(ch)
                    if (ch == '\\' && i + 1 < n) {
                        out.append(next)
                        i += 2
                    } else {
                        if (ch == '\'') inChar = false
                        i++
                    }
                }
                ch == '/' && next == '/' -> {
                    inLineComment = true
                    i += 2
                }
                ch == '/' && next == '*' -> {
                    blockCommentDepth = 1
                    i += 2
                }
                ch == '"' && next == '"' && i + 2 < n && source[i + 2] == '"' -> {
                    out.append("\"\"\"")
                    inRawString = true
                    i += 3
                }
                ch == '"' -> {
                    out.append(ch)
                    inString = true
                    i++
                }
                ch == '\'' -> {
                    out.append(ch)
                    inChar = true
                    i++
                }
                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun assertFileIsPureKotlin(file: File) {
        assertTrue("Expected pure-Kotlin source file to exist: ${file.path}", file.isFile)
        val stripped = stripKotlinComments(file.readText())
        val violations = mutableListOf<String>()

        stripped.lines().forEachIndexed { index, line ->
            val lineNumber = index + 1
            if (forbiddenImportRegex.containsMatchIn(line)) {
                violations.add("${file.name}:$lineNumber forbidden import: ${line.trim()}")
            } else if (forbiddenReferenceRegex.containsMatchIn(line)) {
                violations.add("${file.name}:$lineNumber forbidden reference: ${line.trim()}")
            }
        }

        assertTrue(
            "Found Android or libGDX dependencies in pure-Kotlin file ${file.name}:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun neonBreakerEngineHasNoAndroidOrLibGdxDependencies() {
        val engineFile = File(resolveMainSourceDir(), "NeonBreakerEngine.kt")
        assertFileIsPureKotlin(engineFile)
    }

    @Test
    fun allJvmTestedPureKotlinFilesHaveNoAndroidOrLibGdxDependencies() {
        val sourceDir = resolveMainSourceDir()
        for (fileName in pureKotlinSourceFiles) {
            assertFileIsPureKotlin(File(sourceDir, fileName))
        }
    }
}
