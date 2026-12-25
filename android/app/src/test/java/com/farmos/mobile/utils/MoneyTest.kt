package com.farmos.mobile.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MoneyTest {

    @Test
    fun formatsBahtWithGroupingAndOptionalSatang() {
        assertEquals("THB", THB)
        assertEquals("฿1,250", formatMoney(1250.0))
        assertEquals("฿1,250.50", formatMoney(1250.5))
        assertEquals("฿0", formatMoney(0.0))
        assertEquals("฿12", formatMoney(12.0))
        assertEquals("฿1,000,000", formatMoney(1_000_000.0))
        assertEquals("฿1,234,567.89", formatMoney(1234567.89))
        assertEquals("-฿1,250", formatMoney(-1250.0))
        assertEquals("฿1,250.05", formatMoney(1250.049999))
    }

    @Test
    fun satangStringsMatchHubHalfUpRule() {
        assertEquals("1250.50", formatSatang(1250.5))
        assertEquals("12.35", formatSatang(12.345))
        assertEquals("0.01", formatSatang(0.005))
        assertEquals(1250.5, parseMoneyToSatang("1250.50")!!, 0.0)
        assertEquals(12.35, parseMoneyToSatang("12.345")!!, 0.0)
        assertEquals(null, parseMoneyToSatang(""))
        assertEquals(null, parseMoneyToSatang("abc"))
        assertEquals(null, parseMoneyToSatang("0"))
        assertEquals(null, parseMoneyToSatang("0.001"))
    }

    @Test
    fun noMoneyStringsBuiltOutsideTheHelper() {
        val appDir = File(System.getProperty("user.dir") ?: ".").let {
            if (File(it, "src/main/java").isDirectory) it else File(it, "app")
        }
        val roots = listOf(File(appDir, "src/main/java")).filter { it.isDirectory }
        assertTrue("source roots missing", roots.isNotEmpty())
        val forbidden = listOf(
            Regex("""\bTHB\b"""),
            Regex("""\\u0e3f|฿""")
        )
        val hits = mutableListOf<String>()
        roots.forEach { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                if (file.name == "Money.kt") return@forEach
                val lines = file.readLines()
                lines.forEachIndexed { index, raw ->
                    val line = raw.trim()
                    if (line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")) return@forEachIndexed
                    forbidden.forEach { regex ->
                        regex.findAll(line).forEach { match ->
                            hits += "${file.name}:${index + 1} ${match.value} in $line"
                        }
                    }
                }
            }
        }
        assertEquals("money formatting must go through Money.kt: $hits", emptyList<String>(), hits)
    }
}
