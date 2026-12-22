package com.farmos.mobile.ui.design5

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R2 source rules for design 5: no emoji in core app screens, and
 * no literal fontSize outside Typography.kt (Theme.kt scaling helper aside).
 */
class D5SourceRulesTest {
    // Core sources only; optional extension sources follow the same rules in their own tests.
    private val roots = listOf(File("src/main/java"))

    private fun kotlinFiles(): List<File> = roots.filter { it.exists() }.flatMap { root ->
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun hasEmoji(line: String): Boolean =
        line.codePoints().anyMatch { cp ->
            (cp in 0x1F300..0x1FAFF) || (cp in 0x2600..0x27BF) || cp == 0xFE0F
        }

    @Test
    fun noEmojiInCoreSources() {
        val hits = kotlinFiles().flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                if (hasEmoji(line)) "${file.name}:${i + 1}: ${line.trim().take(80)}" else null
            }
        }
        assertTrue("emoji found:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test
    fun fontSizeOnlyInTypographyAndThemeScaling() {
        val allowed = setOf("Typography.kt", "Theme.kt")
        val hits = kotlinFiles().flatMap { file ->
            if (file.name in allowed) emptyList() else file.readLines().mapIndexedNotNull { i, line ->
                if (Regex("\\bfontSize\\s*=\\s*[0-9]").containsMatchIn(line)) {
                    "${file.name}:${i + 1}: ${line.trim()}"
                } else null
            }
        }
        assertTrue("literal fontSize outside Typography.kt:\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}
