package com.abdulrahman.hardsubocr.core

/**
 * 3.0.28: Subtitle Edit's find and replace (SE 5: Logic/FindService.cs, and MainViewModel's
 * TryBuildReplacement for «Replace»), over the editor's lines — one subtitle, no original text:
 *
 * - three kinds: plain text with case, plain text without case, regular expression (.NET syntax,
 *   [NetRegex]); the plain kinds can match a whole word only ([SeRegex.buildWholeWordPattern]);
 * - «Find next» / «Find previous» from a place in a line; past the last line, the caller asks whether
 *   to go on from the top, as Subtitle Edit does;
 * - «Replace» replaces the match last found if it is still there, then finds the next;
 * - «Replace all» from a line to the end ([replaceAll]), then (if the user agrees) from the top.
 * A regular expression matches over the line with its breaks made "\n".
 */
class FindReplace(var mode: Mode = Mode.CaseInsensitive, var wholeWord: Boolean = false) {
    enum class Mode { CaseSensitive, CaseInsensitive, RegularExpression }

    /** A match: its line, where in the line, and the text found. */
    data class Found(val line: Int, val index: Int, val text: String)

    private var cache: Pair<Pair<String, Boolean>, NetRegex>? = null

    private fun regex(pattern: String, ignoreCase: Boolean = false): NetRegex {
        val key = pattern to ignoreCase
        cache?.let { if (it.first == key) return it.second }
        return NetRegex(pattern, ignoreCase = ignoreCase, timeoutMs = SeRegex.TIMEOUT_MS).also { cache = key to it }
    }

    private inline fun <T> guarded(fallback: T, f: () -> T): T = try { f() } catch (e: RegexTimeout) { fallback } catch (e: IllegalArgumentException) { fallback }

    // ------------------------------------------------------------------ find

    /** FindNext from ([line], [index]); null when nothing is found from there to the end. */
    fun findNext(search: String, lines: List<String>, line: Int, index: Int): Found? {
        if (search.isEmpty() || lines.isEmpty()) return null
        var l = line
        var t = index
        if (l < 0) { l = 0; t = 0 } else {
            if (l >= lines.size) return null
            if (t >= lines[l].length) { l++; t = 0 }
            if (l >= lines.size) return null
        }
        for (i in l until lines.size) {
            val m = findInLine(lines[i], search, if (i == l) t else 0)
            if (m != null) return Found(i, m.first, m.second)
        }
        return null
    }

    /** FindPrevious from ([line], [index]) back to the first line. */
    fun findPrevious(search: String, lines: List<String>, line: Int, index: Int): Found? {
        if (search.isEmpty() || lines.isEmpty() || line < 0) return null
        var l = line
        var t = index
        if (l >= lines.size) { l = lines.size - 1; t = lines[l].length - 1 }
        if (t < 0) { l--; if (l >= 0) t = lines[l].length - 1 }
        if (l < 0) return null
        for (i in l downTo 0) {
            val m = findInLineReverse(lines[i], search, if (i == l) t else lines[i].length - 1)
            if (m != null) return Found(i, m.first, m.second)
        }
        return null
    }

    private fun findInLine(line: String, search: String, start: Int): Pair<Int, String>? {
        if (line.isEmpty() || start >= line.length) return null
        return when (mode) {
            Mode.CaseSensitive -> findPlain(line, search, false, start)
            Mode.CaseInsensitive -> findPlain(line, search, true, start)
            Mode.RegularExpression -> guarded(null) {
                // sliced at the place on purpose: '^' then anchors where the search resumes
                val slice = if (start > 0) line.substring(start) else line
                val (norm, map) = normalize(slice)
                regex(SeRegex.fixNewLine(search)).match(norm)?.let { start + mapIndex(map, it.index, slice.length) to it.value }
            }
        }
    }

    private fun findPlain(line: String, search: String, ignoreCase: Boolean, start: Int): Pair<Int, String>? {
        if (wholeWord) return guarded(null) {
            // the whole line from an offset: a slice would make a word boundary at its start
            regex(SeRegex.buildWholeWordPattern(search), ignoreCase).match(line, minOf(start, line.length))?.let { it.index to it.value }
        }
        val k = line.indexOf(search, start, ignoreCase)
        return if (k >= 0) k to search else null
    }

    private fun findInLineReverse(line: String, search: String, start: Int): Pair<Int, String>? {
        if (line.isEmpty() || start < 0) return null
        return when (mode) {
            Mode.CaseSensitive -> findPlainReverse(line, search, false, start)
            Mode.CaseInsensitive -> findPlainReverse(line, search, true, start)
            Mode.RegularExpression -> guarded(null) {
                val slice = line.substring(0, minOf(start + 1, line.length))
                val (norm, map) = normalize(slice)
                val r = regex(SeRegex.fixNewLine(search))
                var last: NetRegex.Match? = null
                var pos = 0
                while (pos < norm.length) {
                    val m = r.match(norm, pos) ?: break
                    last = m
                    pos = m.index + 1
                }
                last?.let { mapIndex(map, it.index, slice.length) to it.value }
            }
        }
    }

    private fun findPlainReverse(line: String, search: String, ignoreCase: Boolean, start: Int): Pair<Int, String>? {
        if (wholeWord) return guarded(null) {
            regex(SeRegex.buildWholeWordPattern(search), ignoreCase).matches(line).lastOrNull { it.index <= start }?.let { it.index to it.value }
        }
        val k = line.substring(0, minOf(start + 1, line.length)).lastIndexOf(search, ignoreCase = ignoreCase)
        return if (k >= 0) k to search else null
    }

    /** Count: every match in every line. */
    fun count(search: String, lines: List<String>): Int {
        if (search.isEmpty()) return 0
        return lines.sumOf { line ->
            if (line.isEmpty()) 0 else when (mode) {
                Mode.RegularExpression -> guarded(0) { regex(SeRegex.fixNewLine(search)).matches(normalize(line).first).size }
                else -> if (wholeWord) guarded(0) { regex(SeRegex.buildWholeWordPattern(search), mode == Mode.CaseInsensitive).matches(line).size }
                else {
                    var n = 0
                    var k = 0
                    while (k < line.length) {
                        val at = line.indexOf(search, k, mode == Mode.CaseInsensitive)
                        if (at < 0) break
                        n++
                        k = at + maxOf(1, search.length)
                    }
                    n
                }
            }
        }
    }

    // ------------------------------------------------------------------ replace

    /** ReplaceAll from line [from] up to (not including) [to]: the lines changed in place; the count replaced. */
    fun replaceAll(search: String, replace: String, lines: MutableList<String>, from: Int = 0, to: Int = Int.MAX_VALUE): Int {
        if (search.isEmpty() || lines.isEmpty()) return 0
        var total = 0
        for (i in maxOf(0, from) until minOf(to, lines.size)) {
            val (ok, text, n) = replaceInLine(lines[i], search, replace)
            if (ok) { lines[i] = text; total += n }
        }
        return total
    }

    private fun replaceInLine(line: String, search: String, replace: String): Triple<Boolean, String, Int> {
        if (line.isEmpty()) return Triple(false, line, 0)
        return when (mode) {
            Mode.RegularExpression -> guarded(Triple(false, line, 0)) {
                val r = regex(SeRegex.fixNewLine(search))
                val n = SeRegex.countNewLineSafe(r, line)
                if (n == 0) Triple(false, line, 0)
                else Triple(true, SeRegex.replaceNewLineSafe(r, line, SeRegex.fixNewLine(replace)), n)
            }
            else -> if (wholeWord) guarded(Triple(false, line, 0)) {
                val r = regex(SeRegex.buildWholeWordPattern(search), mode == Mode.CaseInsensitive)
                if (!r.isMatch(line)) Triple(false, line, 0) else {
                    var n = 0
                    val out = r.replace(line) { n++; replace }
                    Triple(out != line, out, n)
                }
            } else {
                val ignore = mode == Mode.CaseInsensitive
                var sb: StringBuilder? = null
                var n = 0
                var copied = 0
                var cur = 0
                while (cur < line.length) {
                    val at = line.indexOf(search, cur, ignore)
                    if (at < 0) break
                    if (sb == null) sb = StringBuilder(line.length)
                    sb.append(line, copied, at).append(replace)
                    copied = at + search.length
                    n++
                    cur = copied
                }
                if (sb == null) Triple(false, line, 0) else Triple(true, sb.append(line, copied, line.length).toString(), n)
            }
        }
    }

    /**
     * TryBuildReplacement: the match [found] replaced in its line if it is still there as it was
     * found; the line and where the search goes on, or null.
     */
    fun replaceOne(line: String, found: Found, search: String, replace: String): Pair<String, Int>? {
        if (found.index < 0 || found.index + found.text.length > line.length) return null
        if (mode == Mode.RegularExpression) return guarded(null) {
            val norm = line.replace("\r\n", "\n").replace("\r", "\n")
            val at = line.substring(0, found.index).replace("\r\n", "\n").replace("\r", "\n").length
            val m = regex(SeRegex.fixNewLine(search)).match(norm, at)
            if (m == null || m.index != at || m.value != found.text) null
            else {
                val replaced = m.result(SeRegex.fixNewLine(replace))
                (norm.substring(0, at) + replaced + norm.substring(at + m.length)) to (found.index + replaced.length)
            }
        }
        val ignore = mode == Mode.CaseInsensitive
        if (!found.text.equals(search, ignore)) return null
        if (!line.substring(found.index, found.index + found.text.length).equals(found.text, ignore)) return null
        return (line.substring(0, found.index) + replace + line.substring(found.index + found.text.length)) to (found.index + replace.length)
    }

    // ------------------------------------------------------------------ "\r" for regular expressions

    private fun normalize(line: String): Pair<String, IntArray?> {
        if (line.indexOf('\r') < 0) return line to null
        val sb = StringBuilder(line.length)
        val map = ArrayList<Int>(line.length)
        var i = 0
        while (i < line.length) {
            if (line[i] == '\r') {
                sb.append('\n'); map += i
                if (i + 1 < line.length && line[i + 1] == '\n') i++
            } else { sb.append(line[i]); map += i }
            i++
        }
        return sb.toString() to map.toIntArray()
    }

    private fun mapIndex(map: IntArray?, k: Int, originalLength: Int): Int =
        if (map == null) minOf(k, originalLength) else if (k < map.size) map[k] else originalLength
}
