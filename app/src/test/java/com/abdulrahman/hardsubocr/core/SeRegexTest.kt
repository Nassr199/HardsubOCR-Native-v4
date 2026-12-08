package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.0.28: Subtitle Edit's RegexUtils ([SeRegex]) on the .NET-compatible engine ([NetRegex]). The
 * cases are Subtitle Edit's own (tests/libse/Common/RegexUtilsTest.cs), then .NET's rules that a
 * rule written for Subtitle Edit relies on.
 */
class SeRegexTest {
    @Test
    fun fix_new_line_as_subtitle_edit() {
        assertEquals("ear\ntwice", SeRegex.fixNewLine("ear\\r\\ntwice"))
        assertEquals("ear\ntwice", SeRegex.fixNewLine("ear\\ntwice"))
        assertEquals("ear\ntwice", SeRegex.fixNewLine("ear\\rtwice"))
    }

    @Test
    fun replace_new_line_safe_as_subtitle_edit() {
        assertEquals("each ear twice a day", SeRegex.replaceNewLineSafe(NetRegex(SeRegex.fixNewLine("ear\\r\\ntwice")), "each ear\ntwice a day", "ear twice"))
        assertEquals("each ear twice a day", SeRegex.replaceNewLineSafe(NetRegex(SeRegex.fixNewLine("ear\\ntwice")), "each ear\r\ntwice a day", "ear twice"))
        assertEquals(1, SeRegex.countNewLineSafe(NetRegex(SeRegex.fixNewLine("a\\r\\nb")), "xa\nbx"))
        assertEquals("First line...\nSecond line", SeRegex.replaceNewLineSafe(NetRegex(SeRegex.fixNewLine("(?:…|\\.{4,})")), "First line…\r\nSecond line", "..."))
        assertEquals("First line...\nSecond line", SeRegex.replaceNewLineSafe(NetRegex(SeRegex.fixNewLine("\\.{4,}")), "First line....\nSecond line", "..."))
        assertEquals("First part\nsecond part", SeRegex.replaceNewLineSafe(NetRegex(SeRegex.fixNewLine(" - ")), "First part - second part", SeRegex.fixNewLine("\\n")))
        assertEquals("aBc", SeRegex.replaceNewLineSafe(NetRegex("b+"), "abc", "B"))
    }

    @Test
    fun whole_word_pattern_as_subtitle_edit() {
        val cases = listOf(
            Triple("Zeyn", "Zeyn is here", true), Triple("Zeyn", "Zeynep is here", false),
            Triple("Zeyn ", "Zeyn is here", true), Triple("Zeyn ", "Zeynep is here", false),
            Triple(" Zeyn", "Hi Zeyn", true), Triple(" Zeyn", "Hi Zeynep", false), Triple(" Zeyn", "Hi AZeyn", false),
            Triple(" Zeyn ", "Hi Zeyn there", true), Triple("|t", "|t is", true), Triple("|t", "a|t is", false),
            Triple("'Tis", "'Tis true", true), Triple("'Tis", "'Tisk", false),
            Triple("Mr.", "Mr. Smith", true), Triple("Mr.", "Mr.Smith", false),
            // Arabic words are words: "هل" is not found inside "هلال"
            Triple("هل", "هل أنت هنا", true), Triple("هل", "هلال العيد", false)
        )
        for ((find, text, expected) in cases) assertEquals("$find | $text", expected, NetRegex(SeRegex.buildWholeWordPattern(find)).isMatch(text))
    }

    @Test
    fun case_conversion_as_subtitle_edit() {
        val cases = listOf(
            listOf("^Um,\\s*(\\w)", "Um, so I went home.", "\\u$1", "So I went home."),
            listOf("(\\w+) (\\w+)", "hello world", "\\U$1\\E $2", "HELLO world"),
            listOf("(\\w+) (\\w+)", "HELLO WORLD", "\\L$1 $2", "hello world"),
            listOf("(\\w+)", "HELLO", "\\l$1", "hELLO"),
            listOf("(\\w+)", "wORD", "\\u\\L$1", "Word"),
            listOf("(\\w+)", "word", "x\\Uy$1\\Ez", "xYWORDz"),
            listOf("(\\w+)", "word", "\\\\u$1", "\\uword"),
            listOf("(\\w+)", "word", "a\\b$1", "a\\bword"),
            listOf("(?<w>\\w+)", "word", "\\U\${w}", "WORD"),
            listOf("<u>(.*?)</u>", "<u>word</u>", "{\\u1}$1{\\u0}", "{\\u1}word{\\u0}"),
            listOf("(\\w+)", "word", "{\\u1}\\u$1", "{\\u1}Word")
        )
        for ((pattern, text, replaceWith, expected) in cases) {
            assertEquals(pattern, expected, SeRegex.replaceNewLineSafe(NetRegex(pattern, multiline = true), text, replaceWith))
        }
    }

    @Test
    fun dot_net_replacement_language() {
        val r = NetRegex("(\\w+) (\\w+)")
        assertEquals("b a", r.replace("a b", "$2 $1"))
        assertEquals("[a b]", r.replace("a b", "[$&]"))
        assertEquals("$1", r.replace("a b", "$$1"))
        assertEquals("b", r.replace("a b", "\${2}"))
        assertEquals("$3", r.replace("a b", "$3"))          // no group 3: the text as it is
        assertEquals("a0", r.replace("a b", "\${1}0"))
        assertEquals("$10", r.replace("a b", "$10"))        // .NET reads all the digits: no group 10
        assertEquals("\\1", r.replace("a b", "\\1"))        // a backslash is plain text
        assertEquals("x-y", NetRegex("b").replace("xby", "-"))
        assertEquals("xxy", NetRegex("b").replace("xby", "$`"))
        assertEquals("xyy", NetRegex("b").replace("xby", "$'"))
        assertEquals("b", NetRegex("(a)|(b)").replace("b", "$+"))
    }

    @Test
    fun dot_net_group_numbers_unnamed_first() {
        // .NET numbers the unnamed groups first, then the named ones
        val r = NetRegex("(?<first>\\w+) (\\w+)")
        assertEquals("b|a|a", r.replace("a b", "$1|$2|\${first}"))
        assertTrue(NetRegex("(?<x>a)\\k<x>").isMatch("aa"))
        assertFalse(NetRegex("(?<x>a)\\k<x>").isMatch("ab"))
        assertTrue(NetRegex("(a)(?'n'b)\\1").isMatch("aba"))
    }

    @Test
    fun unicode_classes_and_line_feed_as_dot_net() {
        assertTrue(NetRegex("^\\w+$").isMatch("مرحبًا"))          // a mark (tanween) is a word character
        assertTrue(NetRegex("^\\d+$").isMatch("٢٠٢٦"))            // Arabic-Indic digits are digits
        assertTrue(NetRegex("\\p{IsArabic}").isMatch("ب"))
        assertFalse(NetRegex("a.b").isMatch("a\nb"))
        assertTrue(NetRegex("a.b").isMatch("a\rb"))
        assertEquals(2, NetRegex("-$", multiline = true).matches("a-\nb-").size)
        assertTrue(NetRegex("[[]").isMatch("["))                  // '[' in a class is plain in .NET
        assertTrue(NetRegex("[a-z-[aeiou]]").isMatch("b"))
        assertFalse(NetRegex("[a-z-[aeiou]]").isMatch("a"))
        assertEquals("ab", NetRegex("(?#note)a").replace("a", "ab"))
    }

    @Test
    fun a_match_past_its_time_stops() {
        // the deadline is checked as the engine reads the text: with no time at all, a long scan stops
        val r = NetRegex("z", timeoutMs = 0)
        try {
            r.isMatch("a".repeat(100_000))
            throw AssertionError("no timeout")
        } catch (e: RegexTimeout) {
        }
        // and a short line, read within its time, is matched as usual
        assertTrue(NetRegex("z").isMatch("az"))
    }
}
