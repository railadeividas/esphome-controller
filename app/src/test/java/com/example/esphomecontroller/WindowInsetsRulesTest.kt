package com.example.esphomecontroller

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the window-inset rules in AGENTS.md ("System bars, keyboard and windows") and AppWindows.kt. Content hid
 * behind the phone's navigation buttons several times because screens padded for system bars on their own, opened
 * full-screen Compose Dialogs or Material ModalBottomSheets, or had lists without the shared bottom padding. These
 * checks read the app sources and fail the build when such code comes back.
 */
class WindowInsetsRulesTest {
    private val sourceRoot = File("src/main/java/com/example/esphomecontroller")
    private val sources: Map<String, List<String>> by lazy {
        assertTrue("Source root not found from ${File(".").absolutePath}", sourceRoot.isDirectory)
        sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .associate { it.relativeTo(sourceRoot).path to it.readLines() }
    }

    /** Lines that match [pattern] outside [allowedFiles], as "file:line: text". */
    private fun offenders(pattern: Regex, allowedFiles: Set<String> = emptySet(), exempt: (String) -> Boolean = { false }) =
        sources.filterKeys { it !in allowedFiles }.flatMap { (file, lines) ->
            lines.mapIndexedNotNull { i, line ->
                val code = line.substringBefore("//")
                if (pattern.containsMatchIn(code) && !exempt(line)) "$file:${i + 1}: ${line.trim()}" else null
            }
        }

    private fun assertNone(rule: String, found: List<String>) =
        assertTrue("$rule\n" + found.joinToString("\n"), found.isEmpty())

    @Test
    fun insetsAreAppliedOnlyByTheShellAndTheWindowHelpers() = assertNone(
        "Window insets are applied only in AppScreen.kt and AppWindows.kt (ScreenHeader.kt reads the status bar for its " +
            "tint). Pages use pageContentPadding()/pageBottomPadding(); see AGENTS.md › System bars, keyboard and windows.",
        offenders(
            Regex("""navigationBarsPadding|systemBarsPadding|safeDrawingPadding|safeContentPadding|statusBarsPadding|imePadding|windowInsetsPadding|WindowInsets\.|WindowInsets\(|consumeWindowInsets|LocalPageBottomInset\s+provides"""),
            allowedFiles = setOf("AppScreen.kt", "AppWindows.kt", "ScreenHeader.kt"),
        ),
    )

    @Test
    fun noSeparateWindowsForFullScreenDialogsOrSheets() = assertNone(
        "Do not use Compose Dialog(...) or Material ModalBottomSheet: their windows stay between the system bars on some " +
            "phones while content is sized to the whole display. Use FullScreenDialog or AppBottomSheet (AppWindows.kt); " +
            "AlertDialog and DropdownMenu are fine.",
        offenders(Regex("""(?<![A-Za-z.])Dialog\(|ModalBottomSheet\b|DialogProperties\("""), allowedFiles = setOf("AppWindows.kt")),
    )

    @Test
    fun scrollingContentKeepsItsEndAboveTheSystemButtons() = assertNone(
        "Every LazyColumn/verticalScroll must end above the system buttons: use contentPadding = pageContentPadding() or " +
            ".verticalScroll(...).pageBottomPadding(). If it cannot reach the screen bottom (inside an AlertDialog, a " +
            "fixed-height box, a horizontal row), say why with an `// insets: ...` comment on the same line.",
        offenders(
            Regex("""LazyColumn\(|LazyVerticalGrid\(|\.verticalScroll\("""),
            allowedFiles = setOf("AppWindows.kt"),
            exempt = { "pageContentPadding" in it || "pageBottomPadding" in it || "// insets:" in it },
        ),
    )
}
