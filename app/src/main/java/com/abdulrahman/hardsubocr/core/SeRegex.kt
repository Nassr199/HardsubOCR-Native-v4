package com.abdulrahman.hardsubocr.core

/**
 * 3.0.28: Subtitle Edit's RegexUtils (libse/Common/RegexUtils.cs) and StringExtensions.SplitToLines,
 * ported for the multiple replace and the find and replace. The app keeps line breaks as "\n", so
 * Subtitle Edit's RestorePlatformNewLines is "\n" here throughout.
 */
object SeRegex {
    /** Subtitle Edit's UserPatternMatchTimeout. */
    const val TIMEOUT_MS = 5000L

    /** SplitToLines: "\r\n", "\r", "\n" and U+2028 are line breaks; "\r\r\n" is two (#8854). */
    fun splitToLines(s: String): List<String> {
        val lines = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\r' || c == '\n' || c == '\u2028') {
                lines += s.substring(start, i)
                if (c == '\r' && i + 1 < s.length && s[i + 1] == '\n') i++
                start = i + 1
            }
            i++
        }
        lines += s.substring(start)
        return lines
    }

    /** FixNewLine: the escapes \r\n, \n and \r typed in a pattern become one line feed (#11956). */
    fun fixNewLine(pattern: String): String =
        if (pattern.isEmpty()) pattern else pattern.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\r", "\n")

    fun escapeNewLines(text: String): String =
        if (text.isEmpty()) text else text.replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n")

    private fun hasNonLineFeedNewLine(s: String) = s.indexOf('\r') >= 0 || s.indexOf('\u2028') >= 0

    /**
     * ReplaceNewLineSafe: the match runs over the text with its breaks made "\n", so a pattern's \n
     * matches whatever break the text had.
     */
    fun replaceNewLineSafe(r: NetRegex, text: String, replaceWith: String, count: Int = Int.MAX_VALUE, startIndex: Int = 0): String {
        val t = if (!hasNonLineFeedNewLine(text) && !hasNonLineFeedNewLine(replaceWith)) text else splitToLines(text).joinToString("\n")
        return replace(r, t, replaceWith, count, startIndex)
    }

    fun countNewLineSafe(r: NetRegex, text: String): Int =
        r.matches(if (!hasNonLineFeedNewLine(text)) text else splitToLines(text).joinToString("\n")).size

    private fun replace(r: NetRegex, text: String, replaceWith: String, count: Int, startIndex: Int): String {
        val n = if (count == Int.MAX_VALUE) -1 else count
        val parts = parseCaseConversion(replaceWith) ?: return r.replace(text, replaceWith, n, startIndex)
        return r.replace(text, n, startIndex) { m -> applyCaseConversion(m, parts) }
    }

    /**
     * BuildWholeWordPattern: a word character at an edge gets \b, punctuation must not touch a word
     * character, and white space at an edge needs no check ("Zeyn " matches "Zeyn is here").
     */
    fun buildWholeWordPattern(searchText: String): String {
        if (searchText.isEmpty()) return "(?<!\\w)(?!\\w)"
        val escaped = NetRegex.escape(searchText)
        val first = searchText.first()
        val last = searchText.last()
        val prefix = if (isWordChar(first)) "\\b" else if (first.isWhitespace()) "" else "(?<!\\w)"
        val suffix = if (isWordChar(last)) "\\b" else if (last.isWhitespace()) "" else "(?!\\w)"
        return prefix + escaped + suffix
    }

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'

    /** ReplaceExpression.CreateWholeWordRegex. */
    fun wholeWordRegex(findWhat: String, ignoreCase: Boolean) = NetRegex(buildWholeWordPattern(findWhat), ignoreCase = ignoreCase, timeoutMs = TIMEOUT_MS)

    // ------------------------------------------------------------------ \u \l \U \L \E (#16033)

    private enum class Conv { None, UpperNext, LowerNext, Upper, Lower, End }

    private class Piece(val text: String, val conversion: Conv)

    private fun conversionOf(ch: Char) = when (ch) {
        'u' -> Conv.UpperNext
        'l' -> Conv.LowerNext
        'U' -> Conv.Upper
        'L' -> Conv.Lower
        'E' -> Conv.End
        else -> Conv.None
    }

    /** ParseCaseConversionReplacement: null when the replacement has no case escape. */
    private fun parseCaseConversion(replaceWith: String): List<Piece>? {
        if (replaceWith.isEmpty() || replaceWith.indexOf('\\') < 0) return null
        var parts: ArrayList<Piece>? = null
        val sb = StringBuilder()
        var i = 0
        while (i < replaceWith.length) {
            val ch = replaceWith[i]
            if (ch != '\\' || i + 1 >= replaceWith.length) { sb.append(ch); i++; continue }
            val next = replaceWith[i + 1]
            if (next == '\\' && i + 2 < replaceWith.length && conversionOf(replaceWith[i + 2]) != Conv.None) {
                // "\\u" is an escaped backslash followed by a plain "u"
                sb.append('\\').append(replaceWith[i + 2])
                i += 3
                if (parts == null) parts = ArrayList()
                continue
            }
            val conversion = conversionOf(next)
            if (conversion == Conv.None ||
                conversion != Conv.End && i + 2 < replaceWith.length && replaceWith[i + 2].isDigit()
            ) {
                // a digit after \u, \l, \U or \L is an ASSA tag like {\u1} (underline), not a case escape
                sb.append(ch)
                i++
                continue
            }
            if (parts == null) parts = ArrayList()
            parts += Piece(sb.toString(), conversion)
            sb.setLength(0)
            i += 2
        }
        if (parts == null) return null
        parts += Piece(sb.toString(), Conv.None)
        return parts
    }

    /** ApplyCaseConversion: each piece expanded (so $1 works), cased by \U/\L, then \u/\l on its first character. */
    private fun applyCaseConversion(m: NetRegex.Match, parts: List<Piece>): String {
        val sb = StringBuilder()
        var mode = Conv.None
        var oneShot = Conv.None
        for (part in parts) {
            var expanded = if (part.text.isEmpty()) "" else m.result(part.text)
            if (mode == Conv.Upper) expanded = expanded.uppercase(java.util.Locale.ROOT)
            else if (mode == Conv.Lower) expanded = expanded.lowercase(java.util.Locale.ROOT)
            if (oneShot != Conv.None && expanded.isNotEmpty()) {
                val first = if (oneShot == Conv.UpperNext) expanded[0].uppercaseChar() else expanded[0].lowercaseChar()
                expanded = first + expanded.substring(1)
                oneShot = Conv.None
            }
            sb.append(expanded)
            when (part.conversion) {
                Conv.UpperNext, Conv.LowerNext -> oneShot = part.conversion
                Conv.Upper, Conv.Lower -> mode = part.conversion
                Conv.End -> mode = Conv.None
                Conv.None -> {}
            }
        }
        return sb.toString()
    }
}
