package com.abdulrahman.hardsubocr.core

/**
 * 3.0.26: the right-to-left fixes of Subtitle Edit (libse Utilities.cs, studied on its source of
 * 2026-12-07), for a player that lays every line out left to right and so shows an Arabic line's
 * full stop, question mark or dialogue dash at the wrong end:
 *
 * - [Mode.REVERSE] «Reverse RTL start/end»: what a line begins with of [EDGE] (punctuation, the dash,
 *   brackets, spaces) goes to its end and what it ends with to its start, in mirror order, brackets
 *   turned round. Formatting at the ends (ASSA override blocks, <i> <b> <u> <font>, ♪ ♫) stays where
 *   it is. Doing it twice gives the line back.
 * - [Mode.UNICODE] «Fix RTL via Unicode tags»: each line between U+202B (right-to-left embedding) and
 *   U+202C (pop), inside the markup it opens and closes with; marks already there are not doubled.
 *   An ASSA drawing ({\p1}) and a line of markup alone are left as they are.
 * - [removeControl] «Remove Unicode control characters»: the twelve direction marks out, a no-break
 *   space made a space.
 *
 * As in Subtitle Edit's batch convert, the first two apply only to a subtitle with a right-to-left
 * letter somewhere in it ([forSubtitle]); an English file is left alone.
 */
object Rtl {
    enum class Mode { NONE, UNICODE, REVERSE }

    const val RLE = '‫'
    const val PDF = '‬'

    /** Subtitle Edit's PrePostStringsToReverse. */
    const val EDGE = "-— !?.…\"،,():;[]+~*/<>&^%\$#\\|'"

    private val CONTROL = charArrayOf(
        '‎', '‏', '‪', '‫', '‬', '‭', '‮', '⁠', '⁦', '⁧', '⁨', '⁩'
    )

    /** A letter of a right-to-left script: Hebrew, Arabic (with Persian and Urdu), their presentation forms. */
    fun isRtlLetter(c: Char): Boolean = Character.isLetter(c) && (
        c in 'א'..'ײ' || c in 'ؠ'..'ۿ' || c in 'ݐ'..'ݿ' || c in 'ࢠ'..'ࣿ' ||
            c in 'יִ'..'﷿' || c in 'ﹰ'..'ﻼ'
        )

    fun hasRtlLetter(s: CharSequence): Boolean = s.any { isRtlLetter(it) }

    /** Subtitle Edit's SplitToLines: \r\n, \r, \n and U+2028 break a line (3.0.28: U+2028 added). */
    private fun lines(s: String): List<String> = SeRegex.splitToLines(s)

    // ------------------------------------------------------------------ Reverse RTL start/end

    /** Subtitle Edit's ReverseStartAndEndingForRightToLeft, line by line. */
    fun reverseStartEnd(s: String): String {
        val out = StringBuilder()
        for (line in lines(s)) {
            var s2 = line
            val preTags = StringBuilder()
            while (s2.startsWith("{\\") && s2.indexOf('}') > 0) {
                val end = s2.indexOf('}') + 1
                preTags.append(s2, 0, end)
                s2 = s2.substring(end)
            }
            var postTags = ""
            repeat(10) {
                if (s2.startsWith("♪ ") || s2.startsWith("♫ ")) { preTags.append(s2, 0, 2); s2 = s2.substring(2) }
                if (s2.startsWith('♪') || s2.startsWith('♫')) { preTags.append(s2, 0, 1); s2 = s2.substring(1) }
                if (s2.startsWith("<i>") || s2.startsWith("<b>") || s2.startsWith("<u>")) { preTags.append(s2, 0, 3); s2 = s2.substring(3) }
                if (s2.startsWith("<font ") && s2.indexOf('>') > 0) {
                    val idx = s2.indexOf('>') + 1
                    preTags.append(s2, 0, idx); s2 = s2.substring(idx)
                }
                if (s2.endsWith(" ♪") || s2.endsWith(" ♫")) { postTags = s2.takeLast(2) + postTags; s2 = s2.dropLast(2) }
                if (s2.endsWith('♪') || s2.endsWith('♫')) { postTags = s2.takeLast(1) + postTags; s2 = s2.dropLast(1) }
                if (s2.endsWith("</i>") || s2.endsWith("</b>") || s2.endsWith("</u>")) { postTags = s2.takeLast(4) + postTags; s2 = s2.dropLast(4) }
                if (s2.endsWith("</font>")) { postTags = s2.takeLast(7) + postTags; s2 = s2.dropLast(7) }
            }
            val pre = StringBuilder()
            val post = StringBuilder()
            var i = 0
            while (i < s2.length && s2[i] in EDGE && s2[i] != '{' &&
                !s2.startsWith("<i>", i, ignoreCase = true) && !s2.startsWith("<b>", i, ignoreCase = true) &&
                !s2.startsWith("<font ", i, ignoreCase = true)
            ) {
                pre.append(s2[i]); i++
            }
            var j = s2.length - 1
            while (j > i && s2[j] in EDGE && s2[j] != '}' &&
                !endsWithAt(s2, j + 1, "</i>") && !endsWithAt(s2, j + 1, "</b>") && !endsWithAt(s2, j + 1, "</font>")
            ) {
                post.append(s2[j]); j--
            }
            out.append(preTags)
            out.append(mirrorBrackets(post.toString()))
            out.append(s2, pre.length, s2.length - post.length)
            out.append(mirrorBrackets(pre.reverse().toString()))
            out.append(postTags)
            out.append('\n')
        }
        return out.toString().trim()
    }

    private fun endsWithAt(s: String, end: Int, value: String): Boolean {
        val start = end - value.length
        return start >= 0 && s.regionMatches(start, value, 0, value.length, ignoreCase = true)
    }

    /** Subtitle Edit's ReverseParenthesis: ( ) and [ ] swap. */
    private fun mirrorBrackets(s: String): String = buildString(s.length) {
        for (c in s) append(
            when (c) {
                '(' -> ')'; ')' -> '('; '[' -> ']'; ']' -> '['
                else -> c
            }
        )
    }

    // ------------------------------------------------------------------ Fix RTL via Unicode tags

    /** Subtitle Edit's FixRtlViaUnicodeChars. */
    fun embed(input: String): String {
        if (input.isEmpty()) return input
        val text = input.replace(RLE.toString(), "").replace(PDF.toString(), "")
        val ls = lines(text)
        val sb = StringBuilder(text.length + ls.size * 2)
        for ((k, line) in ls.withIndex()) {
            if (k > 0) sb.append('\n')
            if (hasAssaDrawing(line)) { sb.append(line); continue }
            val start = textStartAfterMarkup(line)
            val end = textEndBeforeMarkup(line, start)
            if (end <= start) { sb.append(line); continue }
            sb.append(line, 0, start).append(RLE).append(line, start, end).append(PDF).append(line, end, line.length)
        }
        return sb.toString()
    }

    private fun hasAssaDrawing(line: String): Boolean {
        var index = line.indexOf('{')
        while (index >= 0) {
            val close = line.indexOf('}', index)
            if (close < 0) return false
            for (i in index until close - 2) {
                if (line[i] == '\\' && (line[i + 1] == 'p' || line[i + 1] == 'P') && line[i + 2] in '1'..'9') return true
            }
            index = line.indexOf('{', close)
        }
        return false
    }

    private fun textStartAfterMarkup(line: String): Int {
        var index = 0
        while (index < line.length) {
            val close = when (line[index]) {
                '{' -> line.indexOf('}', index)
                '<' -> line.indexOf('>', index)
                else -> -1
            }
            if (close < 0) break
            index = close + 1
        }
        return index
    }

    private fun textEndBeforeMarkup(line: String, start: Int): Int {
        var index = line.length
        while (index > start) {
            val open = when (line[index - 1]) {
                '}' -> line.lastIndexOf('{', index - 1)
                '>' -> line.lastIndexOf('<', index - 1)
                else -> -1
            }
            if (open < start) break
            index = open
        }
        return index
    }

    // ------------------------------------------------------------------ Remove Unicode control characters

    /** Subtitle Edit's RemoveUnicodeControlChars. */
    fun removeControl(input: String): String {
        if (input.none { it in CONTROL || it == ' ' }) return input
        val sb = StringBuilder(input.length)
        for (c in input) when {
            c in CONTROL -> {}
            c == ' ' -> sb.append(' ')
            else -> sb.append(c)
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ a whole subtitle

    /** [mode] on every text of a subtitle, when it has a right-to-left letter anywhere (Subtitle Edit's guard). */
    fun forSubtitle(texts: List<String>, mode: Mode): List<String> {
        if (mode == Mode.NONE || texts.none { hasRtlLetter(it) }) return texts
        return texts.map { apply(it, mode) }
    }

    /** [mode] on one text (no guard). */
    fun apply(text: String, mode: Mode): String = when (mode) {
        Mode.NONE -> text
        Mode.UNICODE -> embed(text)
        Mode.REVERSE -> reverseStartEnd(text)
    }
}
