package com.abdulrahman.hardsubocr.core

import com.abdulrahman.hardsubocr.core.FindReplace.Found
import com.abdulrahman.hardsubocr.core.FindReplace.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 3.0.28: Subtitle Edit's find and replace ([FindReplace]). The cases are Subtitle Edit's own
 * (tests/UI/Logic/FindServiceTests.cs) for one subtitle, then Arabic.
 */
class FindReplaceTest {
    @Test
    fun regex_new_line_escapes_match_across_the_break() {
        for (pattern in listOf("ear\\r\\ntwice", "ear\\ntwice", "ear\\rtwice")) {
            val f = FindReplace(Mode.RegularExpression)
            val text = "each ear\r\ntwice a day"
            assertEquals(0, f.findNext(pattern, listOf(text), 0, 0)?.line)
            assertEquals(1, f.count(pattern, listOf(text)))
        }
    }

    @Test
    fun multiline_end_anchor_with_crlf() {
        val f = FindReplace(Mode.RegularExpression)
        val text = "Line-\r\nNext-\r\nEnd"
        assertEquals(2, f.count("(?m)-$", listOf(text)))
        assertEquals(Found(0, 11, "-"), f.findNext("(?m)-$", listOf(text), 0, 6))
    }

    @Test
    fun replace_all_new_line_with_space() {
        for (text in listOf("Hello\nWorld", "Hello\r\nWorld")) {
            val lines = mutableListOf(text)
            assertEquals(1, FindReplace(Mode.RegularExpression).replaceAll("\\n", " ", lines))
            assertEquals("Hello World", lines[0])
        }
        val lines = mutableListOf("single line", "top\r\nbottom")
        assertEquals(1, FindReplace(Mode.RegularExpression).replaceAll("\\n", " ", lines))
        assertEquals(listOf("single line", "top bottom"), lines)
    }

    @Test
    fun find_next_then_previous_and_whole_word() {
        val lines = listOf("هل أنت هنا؟", "هلال العيد", "قال: هل؟")
        val f = FindReplace(Mode.CaseInsensitive, wholeWord = true)
        val a = f.findNext("هل", lines, 0, 0)!!
        assertEquals(Found(0, 0, "هل"), a)
        val b = f.findNext("هل", lines, a.line, a.index + a.text.length)!!
        assertEquals(Found(2, 5, "هل"), b)                       // not inside «هلال»
        assertNull(f.findNext("هل", lines, b.line, b.index + b.text.length))
        assertEquals(Found(0, 0, "هل"), f.findPrevious("هل", lines, 1, 9))
        assertEquals(2, f.count("هل", lines))
        assertEquals(3, FindReplace(Mode.CaseInsensitive).count("هل", lines))
    }

    @Test
    fun replace_one_then_all() {
        val f = FindReplace(Mode.CaseInsensitive)
        val lines = mutableListOf("ستسعد .", "حسنا .", "تمام")
        val found = f.findNext(" .", lines, 0, 0)!!
        val (line, next) = f.replaceOne(lines[found.line], found, " .", ".")!!
        assertEquals("ستسعد.", line)
        assertEquals(6, next)
        lines[found.line] = line
        // the match is gone: nothing to replace there now
        assertNull(f.replaceOne(lines[0], found, " .", "."))
        assertEquals(1, f.replaceAll(" .", ".", lines, 1))
        assertEquals(listOf("ستسعد.", "حسنا.", "تمام"), lines)
    }

    @Test
    fun regex_replace_one_expands_groups() {
        val f = FindReplace(Mode.RegularExpression)
        val lines = listOf("هل أنت بخير ؟")
        val found = f.findNext(" +([؟.!])", lines, 0, 0)!!
        assertEquals("هل أنت بخير؟", f.replaceOne(lines[0], found, " +([؟.!])", "$1")!!.first)
    }
}
