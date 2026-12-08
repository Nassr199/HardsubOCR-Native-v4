package com.abdulrahman.hardsubocr.core

import java.util.regex.Matcher
import java.util.regex.Pattern

/** A regular expression ran past its time ([NetRegex.timeoutMs]; Subtitle Edit's UserPatternMatchTimeout). */
class RegexTimeout : RuntimeException("regular expression took too long")

/**
 * 3.0.28: a .NET regular expression run on Java's engine, so the rules and searches ported from
 * Subtitle Edit (C#) behave as they do there:
 *
 * - \w \d \s \b over all of Unicode (Arabic letters and their marks are word characters, Arabic-Indic
 *   digits are digits), as in .NET; '.' and '$' treat '\n' alone as a line break.
 * - .NET's group numbering: the unnamed groups first, left to right, then the named ones — so "$1"
 *   and "\1" mean in a rule what they mean in Subtitle Edit. Named groups take any word name.
 * - \p{IsBlock} is a Unicode block, as in .NET; [a-z-[aeiou]] is a subtraction; '[' and '&' inside a
 *   class are plain characters; (?#comments) are dropped.
 * - .NET's replacement language ([expand]): $1 ${1} ${name} $$ $& $` $' $+ $_ — a backslash is plain text.
 * - A match that runs past [timeoutMs] throws [RegexTimeout] (Subtitle Edit's 5 s limit).
 */
class NetRegex(
    pattern: String,
    val ignoreCase: Boolean = false,
    val multiline: Boolean = false,
    val timeoutMs: Long = 5000L
) {
    private class Group(val javaIndex: Int, val name: String?)

    private val javaPattern: Pattern
    /** .NET group number → Java group index (0 → 0). */
    private val toJava: Map<Int, Int>
    /** .NET group name → .NET group number. */
    private val names: Map<String, Int>
    /** The .NET group numbers that exist (0 included), highest last. */
    val numbers: List<Int>

    init {
        val groups = scanGroups(pattern)
        val unnamed = groups.filter { it.name == null }
        val map = HashMap<Int, Int>()
        val byName = LinkedHashMap<String, Int>()
        map[0] = 0
        unnamed.forEachIndexed { k, g -> map[k + 1] = g.javaIndex }
        var next = unnamed.size + 1
        for (g in groups) {
            val name = g.name ?: continue
            val explicit = name.toIntOrNull()
            val number = when {
                explicit != null -> explicit
                byName.containsKey(name) -> byName.getValue(name)
                else -> next++
            }
            byName[name] = number
            map.putIfAbsent(number, g.javaIndex)
        }
        toJava = map
        names = byName
        numbers = map.keys.sorted()
        var flags = Pattern.UNICODE_CHARACTER_CLASS or Pattern.UNIX_LINES
        if (ignoreCase) flags = flags or Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        if (multiline) flags = flags or Pattern.MULTILINE
        javaPattern = Pattern.compile(translate(pattern, groups), flags)
    }

    fun isCaptureSlot(n: Int) = n in toJava
    fun isCaptureName(name: String) = name in names

    // ------------------------------------------------------------------ matching

    /** A match: where it is, what it holds, and its groups by .NET number. */
    inner class Match internal constructor(private val m: java.util.regex.MatchResult, val input: String) {
        val index: Int get() = m.start()
        val length: Int get() = m.end() - m.start()
        val end: Int get() = m.end()
        val value: String get() = input.substring(m.start(), m.end())

        /** The text of .NET group [n], or null when it took no part in the match. */
        fun group(n: Int): String? {
            val j = toJava[n] ?: return null
            val s = m.start(j)
            return if (s < 0) null else input.substring(s, m.end(j))
        }

        /** .NET's Match.Result: [replacement] expanded for this match. */
        fun result(replacement: String): String = expand(this, replacement)
    }

    private fun matcher(input: String): Matcher = javaPattern.matcher(Deadline(input, System.nanoTime() + timeoutMs * 1_000_000L))

    fun isMatch(input: String): Boolean = matcher(input).find()

    /** The first match at or after [start] (.NET's Match(input, startat)). */
    fun match(input: String, start: Int = 0): Match? {
        val m = matcher(input)
        return if (start in 0..input.length && m.find(start)) Match(m.toMatchResult(), input) else null
    }

    fun matches(input: String): List<Match> {
        val m = matcher(input)
        val out = ArrayList<Match>()
        while (m.find()) out += Match(m.toMatchResult(), input)
        return out
    }

    /** .NET's Regex.Replace(input, evaluator, count, startat): at most [count] matches (-1 all) from [startAt]. */
    fun replace(input: String, count: Int = -1, startAt: Int = 0, evaluator: (Match) -> String): String {
        if (count == 0) return input
        val m = matcher(input)
        if (!m.find(startAt.coerceIn(0, input.length))) return input
        val sb = StringBuilder(input.length + 16)
        var prev = 0
        var done = 0
        do {
            sb.append(input, prev, m.start())
            sb.append(evaluator(Match(m.toMatchResult(), input)))
            prev = m.end()
            done++
        } while ((count < 0 || done < count) && m.find())
        sb.append(input, prev, input.length)
        return sb.toString()
    }

    /** .NET's Regex.Replace(input, replacement, count, startat), in .NET's replacement language. */
    fun replace(input: String, replacement: String, count: Int = -1, startAt: Int = 0): String {
        val parts = parseReplacement(replacement)
        return replace(input, count, startAt) { render(it, parts) }
    }

    // ------------------------------------------------------------------ .NET replacement language

    private sealed class Part {
        class Text(val s: String) : Part()
        class Ref(val n: Int) : Part()
        object Left : Part()
        object Right : Part()
        object Last : Part()
        object Whole : Part()
    }

    /** .NET's Match.Result. */
    fun expand(m: Match, replacement: String): String = render(m, parseReplacement(replacement))

    private fun render(m: Match, parts: List<Part>): String {
        val sb = StringBuilder()
        for (p in parts) when (p) {
            is Part.Text -> sb.append(p.s)
            is Part.Ref -> sb.append(m.group(p.n) ?: "")
            Part.Left -> sb.append(m.input, 0, m.index)
            Part.Right -> sb.append(m.input, m.end, m.input.length)
            Part.Last -> sb.append(m.group(numbers.last()) ?: "")
            Part.Whole -> sb.append(m.input)
        }
        return sb.toString()
    }

    /** .NET's RegexParser.ScanReplacement / ScanDollar (not ECMAScript). */
    private fun parseReplacement(r: String): List<Part> {
        val parts = ArrayList<Part>()
        val text = StringBuilder()
        fun flush() { if (text.isNotEmpty()) { parts += Part.Text(text.toString()); text.setLength(0) } }
        var i = 0
        while (i < r.length) {
            val c = r[i]
            if (c != '$') { text.append(c); i++; continue }
            // ScanDollar, with r[i] == '$'
            val back = i + 1
            if (back >= r.length) { text.append('$'); i = back; continue }
            var p = back
            var ch = r[p]
            val angled = ch == '{' && r.length - p > 1
            if (angled) { p++; ch = r[p] }
            var node: Part? = null
            if (ch in '0'..'9') {
                var q = p
                var n = 0L
                while (q < r.length && r[q] in '0'..'9') { n = n * 10 + (r[q] - '0'); if (n > Int.MAX_VALUE) n = Int.MAX_VALUE.toLong(); q++ }
                if (!angled || (q < r.length && r[q] == '}').also { if (it) q++ }) {
                    if (isCaptureSlot(n.toInt())) { node = Part.Ref(n.toInt()); i = q }
                }
            } else if (angled && isWordChar(ch)) {
                var q = p
                while (q < r.length && isWordChar(r[q])) q++
                val name = r.substring(p, q)
                if (q < r.length && r[q] == '}') {
                    q++
                    val n = names[name] ?: name.toIntOrNull()?.takeIf { isCaptureSlot(it) }
                    if (n != null) { node = Part.Ref(n); i = q }
                }
            } else if (!angled) {
                if (ch == '$') { text.append('$'); i = p + 1; continue }
                node = when (ch) {
                    '&' -> Part.Ref(0)
                    '`' -> Part.Left
                    '\'' -> Part.Right
                    '+' -> Part.Last
                    '_' -> Part.Whole
                    else -> null
                }
                if (node != null) i = p + 1
            }
            if (node != null) { flush(); parts += node } else { text.append('$'); i = back }
        }
        flush()
        return parts
    }

    companion object {
        /** .NET's RegexCharClass.IsWordChar (letters, marks, digits, connectors). */
        fun isWordChar(c: Char): Boolean = Character.isLetterOrDigit(c) || c == '_' ||
            Character.getType(c).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.ENCLOSING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() || it == Character.CONNECTOR_PUNCTUATION.toInt() } ||
            c == '‍' || c == '‌'

        /** .NET's Regex.Escape: \ * + ? | { [ ( ) ^ $ . # and white space escaped. */
        fun escape(s: String): String {
            val sb = StringBuilder(s.length + 8)
            for (c in s) when (c) {
                '\\', '*', '+', '?', '|', '{', '[', '(', ')', '^', '$', '.', '#' -> sb.append('\\').append(c)
                ' ' -> sb.append("\\ ")
                '\t' -> sb.append("\\t")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\u000C' -> sb.append("\\f")
                else -> sb.append(c)
            }
            return sb.toString()
        }

        /** The capture groups of a .NET pattern in the order their '(' appear (Java's numbering). */
        private fun scanGroups(p: String): List<Group> {
            val out = ArrayList<Group>()
            var i = 0
            var inClass = false
            while (i < p.length) {
                val c = p[i]
                when {
                    c == '\\' -> { i += 2; continue }
                    inClass -> { if (c == ']') inClass = false }
                    c == '[' -> {
                        inClass = true
                        // a ']' right after '[' or '[^' is a member
                        if (i + 1 < p.length && p[i + 1] == '^') i++
                        if (i + 1 < p.length && p[i + 1] == ']') i++
                    }
                    c == '(' -> {
                        if (i + 1 < p.length && p[i + 1] == '?') {
                            val name = namedGroupAt(p, i)
                            if (name != null) out += Group(out.size + 1, name)
                            else if (p.startsWith("(?#", i)) { i = p.indexOf(')', i).let { if (it < 0) p.length else it } }
                        } else out += Group(out.size + 1, null)
                    }
                }
                i++
            }
            return out
        }

        /** The name of the named group "(?<name>" or "(?'name'" opening at [i], or null. */
        private fun namedGroupAt(p: String, i: Int): String? {
            if (i + 2 >= p.length) return null
            val open = p[i + 2]
            if (open != '<' && open != '\'') return null
            if (open == '<' && i + 3 < p.length && (p[i + 3] == '=' || p[i + 3] == '!')) return null
            val close = if (open == '<') '>' else '\''
            val end = p.indexOf(close, i + 3)
            if (end < 0) return null
            return p.substring(i + 3, end)
        }

        private fun javaName(javaIndex: Int) = "nG$javaIndex"

        /** The pattern in Java's syntax ([NetRegex]'s list). */
        private fun translate(p: String, groups: List<Group>): String {
            // name / number → Java index, for back references
            val unnamed = groups.filter { it.name == null }
            val nameIndex = HashMap<String, Int>()
            for (g in groups) if (g.name != null) nameIndex.putIfAbsent(g.name, g.javaIndex)
            val numberIndex = HashMap<Int, Int>()
            unnamed.forEachIndexed { k, g -> numberIndex[k + 1] = g.javaIndex }
            var next = unnamed.size + 1
            val seen = HashSet<String>()
            for (g in groups) {
                val n = g.name ?: continue
                val explicit = n.toIntOrNull()
                if (explicit != null) numberIndex.putIfAbsent(explicit, g.javaIndex)
                else if (seen.add(n)) numberIndex.putIfAbsent(next++, g.javaIndex)
            }

            val sb = StringBuilder(p.length + 16)
            var i = 0
            var groupCount = 0
            while (i < p.length) {
                val c = p[i]
                if (c == '\\' && i + 1 < p.length) {
                    val e = p[i + 1]
                    when {
                        e == 'k' && i + 2 < p.length && (p[i + 2] == '<' || p[i + 2] == '\'' || p[i + 2] == '{') -> {
                            val close = when (p[i + 2]) { '<' -> '>'; '\'' -> '\''; else -> '}' }
                            val end = p.indexOf(close, i + 3)
                            if (end > 0) {
                                val name = p.substring(i + 3, end)
                                val j = nameIndex[name] ?: name.toIntOrNull()?.let { numberIndex[it] }
                                if (j != null) { sb.append("(?:\\").append(j).append(')'); i = end + 1; continue }
                            }
                            sb.append(c).append(e); i += 2
                        }
                        e in '1'..'9' -> {
                            var q = i + 1
                            while (q < p.length && p[q] in '0'..'9') q++
                            // the longest run of digits that names a group, as .NET reads it
                            var best = -1
                            var bestEnd = i + 1
                            for (end in (i + 2)..q) {
                                val n = p.substring(i + 1, end).toIntOrNull() ?: break
                                if (n in numberIndex) { best = n; bestEnd = end }
                            }
                            if (best >= 0) { sb.append("(?:\\").append(numberIndex.getValue(best)).append(')'); i = bestEnd }
                            else { sb.append(p, i, q); i = q }
                        }
                        (e == 'p' || e == 'P') && i + 2 < p.length && p[i + 2] == '{' -> {
                            val end = p.indexOf('}', i + 3)
                            if (end > 0) {
                                val prop = p.substring(i + 3, end)
                                val block = if (prop.startsWith("Is")) prop.substring(2) else null
                                val java = if (block != null && runCatching { Character.UnicodeBlock.forName(block) }.isSuccess) "In$block" else prop
                                sb.append('\\').append(e).append('{').append(java).append('}')
                                i = end + 1
                            } else { sb.append(c).append(e); i += 2 }
                        }
                        else -> { sb.append(c).append(e); i += 2 }
                    }
                    continue
                }
                if (c == '[') { i = copyClass(p, i, sb); continue }
                if (c == '(' && i + 1 < p.length && p[i + 1] == '?') {
                    if (p.startsWith("(?#", i)) {
                        val end = p.indexOf(')', i)
                        i = if (end < 0) p.length else end + 1
                        continue
                    }
                    val name = namedGroupAt(p, i)
                    if (name != null) {
                        groupCount++
                        sb.append("(?<").append(javaName(groupCount)).append('>')
                        i = i + 3 + name.length + 1
                        continue
                    }
                    // inline options: .NET's 'n' (explicit capture) has no Java twin
                    var q = i + 2
                    while (q < p.length && p[q] in "imnsx-") q++
                    if (q > i + 2 && q < p.length && (p[q] == ')' || p[q] == ':')) {
                        val flags = p.substring(i + 2, q).replace("n", "")
                        when {
                            flags.isNotEmpty() && flags != "-" -> sb.append("(?").append(flags).append(p[q])
                            p[q] == ':' -> sb.append("(?:")
                            // "(?n)" alone: nothing left to say
                        }
                        i = q + 1
                        continue
                    }
                    sb.append("(?"); i += 2
                    continue
                }
                if (c == '(') groupCount++
                sb.append(c)
                i++
            }
            return sb.toString()
        }

        /**
         * A .NET character class from [start] ('['), written for Java: '[' and '&' inside are plain
         * characters in .NET, and "-[...]" at its end subtracts a class. Returns the index after it.
         */
        private fun copyClass(p: String, start: Int, sb: StringBuilder): Int {
            var i = start + 1
            sb.append('[')
            if (i < p.length && p[i] == '^') { sb.append('^'); i++ }
            if (i < p.length && p[i] == ']') { sb.append("\\]"); i++ }
            while (i < p.length) {
                val c = p[i]
                when {
                    c == '\\' && i + 1 < p.length -> { sb.append(c).append(p[i + 1]); i += 2 }
                    c == '-' && i + 1 < p.length && p[i + 1] == '[' -> {
                        // subtraction: [base-[sub]] → [base&&[^sub]]
                        sb.append("&&[")
                        i += 2
                        if (i < p.length && p[i] == '^') i++ else sb.append('^')
                        val inner = StringBuilder()
                        i = copyClassBody(p, i, inner)
                        sb.append(inner).append(']')
                    }
                    c == ']' -> { sb.append(']'); return i + 1 }
                    c == '[' -> { sb.append("\\["); i++ }
                    c == '&' -> { sb.append("\\&"); i++ }
                    else -> { sb.append(c); i++ }
                }
            }
            return i
        }

        /** The members of a subtracted class up to its ']' (nested subtractions are not .NET's). */
        private fun copyClassBody(p: String, start: Int, sb: StringBuilder): Int {
            var i = start
            while (i < p.length) {
                val c = p[i]
                when {
                    c == '\\' && i + 1 < p.length -> { sb.append(c).append(p[i + 1]); i += 2 }
                    c == ']' -> return i + 1
                    c == '[' -> { sb.append("\\["); i++ }
                    c == '&' -> { sb.append("\\&"); i++ }
                    else -> { sb.append(c); i++ }
                }
            }
            return i
        }
    }

    /** The text a match runs over, which stops it past its deadline. */
    private class Deadline(private val s: String, private val until: Long) : CharSequence {
        private var calls = 0
        override val length: Int get() = s.length
        override fun get(index: Int): Char {
            if (++calls and 0xFFF == 0 && System.nanoTime() > until) throw RegexTimeout()
            return s[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = s.subSequence(startIndex, endIndex)
        override fun toString(): String = s
    }
}
