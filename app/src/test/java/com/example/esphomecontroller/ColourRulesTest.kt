package com.example.esphomecontroller

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the colour rules in docs/DESIGN_RULES.md: colours are defined only in Palette.kt (palette roles, component
 * styles and PhysicalColors), and screens never configure Material components' colours inline. A line that must use a
 * raw colour for a non-visual reason (e.g. an alpha mask) says why with a `// raw colour: ...` comment.
 */
class ColourRulesTest {
    private val sourceRoot = File("src/main/java/com/example/esphomecontroller")

    private fun offenders(pattern: Regex): List<String> {
        assertTrue("Source root not found from ${File(".").absolutePath}", sourceRoot.isDirectory)
        return sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "Palette.kt" }.flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                if (pattern.containsMatchIn(line.substringBefore("//")) && "// raw colour:" !in line) "${file.relativeTo(sourceRoot).path}:${i + 1}: ${line.trim()}" else null
            }
        }.toList()
    }

    private fun assertNone(rule: String, found: List<String>) = assertTrue("$rule\n" + found.joinToString("\n"), found.isEmpty())

    @Test
    fun rawColoursOnlyInPalette() = assertNone(
        "Raw colours belong in Palette.kt: use a palette role (MaterialTheme.colorScheme, LocalAppColors) or PhysicalColors; " +
            "add a role there if none fits (docs/DESIGN_RULES.md › Changing the system).",
        offenders(Regex("""Color\(0x|Color\.(Red|Green|Blue|Gray|Grey|LightGray|DarkGray|Black|White|Yellow|Cyan|Magenta)\b|colorResource\(""")),
    )

    @Test
    fun componentColoursComeFromPaletteHelpers() = assertNone(
        "Component colours come from the helpers in Palette.kt (appCardColors, appNavBarItemColors, ...), not inline " +
            "*Defaults.*colors(...) calls in screens.",
        offenders(Regex("""Defaults\.\w*[cC]olors\(""")),
    )
}
