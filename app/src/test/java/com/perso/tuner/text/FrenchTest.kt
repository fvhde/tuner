package com.perso.tuner.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The French dictionary is keyed by the English text in the code, so nothing but this keeps the two
 * together: the sources are read, and every text handed to tr(), trc() or plural() must have its entry.
 */
class FrenchTest {
    private val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" && it.parentFile.name != "text" }.toList()
    private val french = FRENCH

    /** One call found in the sources: its arguments, each as the string literals written in it. */
    private class Call(val file: String, val args: List<List<String>>)

    /**
     * The calls of [name] in [code], with the plain string literals of each argument: `tr(if (x) "A" else "B", n)`
     * gives [["A", "B"], []]. A literal with a ${template} in it is reported as "$" (and fails the test below).
     */
    private fun calls(name: String, file: String, code: String): List<Call> {
        val out = ArrayList<Call>()
        var from = 0
        while (true) {
            val at = code.indexOf("$name(", from)
            if (at < 0) break
            from = at + name.length + 1
            if (at > 0 && (code[at - 1].isLetterOrDigit() || code[at - 1] == '_' || code[at - 1] == '.')) continue
            // Not in a comment.
            if ("//" in code.substring(code.lastIndexOf('\n', at) + 1, at) || code.substring(code.lastIndexOf('\n', at) + 1, at).trimStart().startsWith("*")) continue
            val args = ArrayList<ArrayList<String>>().apply { add(ArrayList()) }
            var i = from
            var depth = 1
            while (i < code.length && depth > 0) {
                when (val c = code[i]) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    ',' -> if (depth == 1) args.add(ArrayList())
                    '\'' -> i = if (code[i + 1] == '\\') i + 3 else i + 2
                    '"' -> {
                        val text = StringBuilder()
                        var template = false
                        i++
                        while (code[i] != '"') {
                            if (code[i] == '\\') { text.append(when (code[i + 1]) { 'n' -> '\n'; 't' -> '\t'; else -> code[i + 1] }); i += 2; continue }
                            if (code[i] == '$' && (code[i + 1] == '{' || code[i + 1].isLetter())) {
                                template = true
                                if (code[i + 1] == '{') { var braces = 0; do { if (code[i] == '{') braces++ else if (code[i] == '}') braces--; i++ } while (braces > 0); continue }
                            }
                            text.append(code[i]); i++
                        }
                        args.last().add(if (template) "$" else text.toString())
                    }
                    else -> if (c == '/' && code[i + 1] == '/') while (code[i] != '\n') i++
                }
                i++
            }
            out += Call(file, args)
        }
        return out
    }

    private fun all(name: String) = sources.flatMap { calls(name, it.name, it.readText()) }

    @Test
    fun `every translated text has its French`() {
        val missing = ArrayList<String>()
        for (c in all("tr")) c.args[0].filter { it !in french }.forEach { missing += "${c.file}: $it" }
        for (c in all("trc")) for (context in c.args[0]) c.args.getOrNull(1).orEmpty().filter { "$context|$it" !in french && it !in french }.forEach { missing += "${c.file}: $context|$it" }
        for (c in all("plural")) (c.args.getOrNull(1).orEmpty() + c.args.getOrNull(2).orEmpty()).filter { it !in french }.forEach { missing += "${c.file}: $it" }
        assertTrue("No French for:\n" + missing.distinct().joinToString("\n"), missing.isEmpty())
    }

    @Test
    fun `a text to translate is written without a template in it`() {
        val templated = (all("tr").filter { "$" in it.args[0] } + all("trc").filter { "$" in it.args.getOrNull(1).orEmpty() } + all("plural").filter { "$" in it.args.drop(1).flatten() }).map { it.file }
        assertTrue("A text with \${…} in it can't be looked up; use %s. In: ${templated.distinct()}", templated.isEmpty())
    }

    @Test
    fun `the reader of the sources finds what is written`() {
        val found = calls("tr", "x", """a = tr(if (n > 1) "Two (2)" else "One, \"1\"", f("arg", 2)) + other.tr("no") + tr("%d of ${'$'}{n}") // tr("comment")""")
        assertEquals(listOf(listOf("Two (2)", "One, \"1\""), listOf("arg")), found[0].args)
        assertEquals(listOf(listOf("$")), found[1].args)
        assertEquals(2, found.size)
    }

    @Test
    fun `a translation keeps the placeholders of its English`() {
        fun marks(s: String) = Regex("%(\\d+\\$)?[sd]").findAll(s).count()
        val wrong = french.filter { (en, fr) -> marks(en.substringAfter('|')) != marks(fr) }.keys
        assertTrue("Placeholders differ in: $wrong", wrong.isEmpty())
    }

    @Test
    fun `two parts of the dictionary agree on a text they share`() {
        val seen = HashMap<String, String>()
        val clashes = FRENCH_PARTS.flatMap { part -> part.entries.filter { (k, v) -> seen.put(k, v).let { it != null && it != v } }.map { it.key } }
        assertTrue("Translated two ways: $clashes", clashes.isEmpty())
    }

    @Test
    fun `the names the code tells things apart by are translated where they are drawn`() {
        val names = listOf(
            "Home", "Football", "Channels", "Movies", "Series", "Guide", "Search", "Settings",
            "Playlist", "Folders", "Playback", "Appearance", "About", "Matches", "Tables", "Top scorers", "My teams",
            "Summary", "Stats", "Line-ups", "Players", "Form", "Glow", "Aurora", "Gradient", "Horizon", "Plain", "Black",
            "Automatic", "Blue", "Teal", "Green", "Amber", "Red", "Pink", "Violet",
        )
        assertTrue("No French for: ${names.filter { it !in french }}", names.all { it in french })
    }
}
