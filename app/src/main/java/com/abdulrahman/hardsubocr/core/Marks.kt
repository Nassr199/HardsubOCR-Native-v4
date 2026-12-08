package com.abdulrahman.hardsubocr.core

/**
 * 3.0.15: the subtitle's punctuation by its own ink.
 *
 * Lens reads letters well and marks badly: on the picture it reads a «!» glued to a word as «ا», a
 * scene's tile as «.»; on the letters alone it often drops «..» and «!». But the letters alone
 * ([ClassicViews.letters]) hold every pixel of the subtitle and nothing of the scene, so the marks can
 * be checked against that ink:
 * - a mark the picture's reading gives as a word of its own is kept only where the subtitle has ink
 *   (a «.» on the scene is not), and is put back by its place: next to the word it is closer to
 *   («اه !عود» — the «!» touches «عود», not «اه»);
 * - ink of the subtitle that no word of either reading covers is read here by its shape: a tall bar with
 *   a dot under it is «!», dots on the line's foot are «.», «..», «...». Anything else is left alone.
 *
 * Coordinates: pixels of the letters' view (the picture's view has the same size).
 */
object Marks {
    /** The two views' readings of one request and the reading made of them. */
    class Reading(val letters: String, val picture: String, val fused: String, val marks: List<Found>, val lettersPart: LensProtocol.Result, val picturePart: LensProtocol.Result)

    /**
     * What one request read in [Isolated.both] ([width]×[height]): the letters' view's reading, the picture's
     * (as if read alone, [pictureW]×[pictureH]), and the two fused — letters from the first, marks from the
     * second and from the subtitle's ink ([plan], [insert], [ClassicViews.fuse]).
     */
    fun read(got: LensProtocol.Result, lettersEnd: Float, pictureStart: Float, width: Int, height: Int, pictureW: Int, pictureH: Int, glyphs: List<IntArray>): Reading {
        val lh = Math.round(height * lettersEnd)
        val lettersPart = got.part(0f, lettersEnd)
        val lettersText = ClassicViews.arabicForms(lettersPart.readingText(width, lh))
        val seen = got.part(pictureStart, 1f)
        val plan = runCatching { plan(lettersPart, seen, width, lh, glyphs) }.getOrNull()
        val pictureText = (plan?.picture ?: seen).readingText(pictureW, pictureH)
        val f = ClassicViews.fuse(pictureText, lettersText)
        val lws = words(lettersPart, width, lh)
        val marked = if (plan == null || plan.found.isEmpty()) f
        else runCatching { insert(f, lws, plan.found) }.getOrDefault(f)
        val fused = runCatching { glue(marked, lws) }.getOrDefault(marked)
        return Reading(lettersText, pictureText, fused, plan?.found.orEmpty(), lettersPart, plan?.picture ?: seen)
    }

    /** A word Lens read, in pixels. */
    class W(val text: String, val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
        val h get() = y1 - y0
        val cy get() = (y0 + y1) / 2
    }

    /** A mark to put in the reading, at its place. */
    class Found(val mark: String, val x0: Int, val x1: Int, val cy: Int)

    fun markOnly(t: String): Boolean = t.isNotBlank() && t.all { it in MARK_CHARS || it == ' ' }

    /** A word of a reading part with its place in it (paragraph, line, word) and its pixel box. */
    private class Placed(val p: Int, val l: Int, val i: Int, val w: W)

    private fun placed(r: LensProtocol.Result, width: Int, height: Int): List<Placed> {
        val out = ArrayList<Placed>()
        for ((pi, pg) in r.paragraphs.withIndex()) for ((li, l) in pg.lines.withIndex()) for ((wi, w) in l.words.withIndex()) {
            val b = w.box ?: continue
            if (b.w <= 0f || b.h <= 0f || w.text.isBlank()) continue
            out.add(
                Placed(
                    pi, li, wi, W(
                        w.text.trim(), Math.round((b.cx - b.w / 2) * width), Math.round((b.cy - b.h / 2) * height),
                        Math.round((b.cx + b.w / 2) * width), Math.round((b.cy + b.h / 2) * height)
                    )
                )
            )
        }
        return out
    }

    /** The words of a reading part (LensProtocol.Result.part) with pixel boxes of a [width]×[height] view. */
    fun words(r: LensProtocol.Result, width: Int, height: Int): List<W> = placed(r, width, height).map { it.w }

    /** What [plan] decided: the picture's reading without its marks between the letters' words, and the marks to put back. */
    class Plan(val picture: LensProtocol.Result, val found: List<Found>)

    /**
     * The picture's marks that stand alone between the words the letters' view read: kept only on the
     * subtitle's ink ([glyphs]: its patches x0, y0, x1, y1 in the views' pixels), and taken out of the
     * picture's reading to be put back by their place ([insert]); and the subtitle's ink no word of either
     * view covers, read by its shape.
     */
    fun plan(letters: LensProtocol.Result, picture: LensProtocol.Result, width: Int, height: Int, glyphs: List<IntArray>): Plan {
        val lw = words(letters, width, height)
        val pw = placed(picture, width, height)
        val words = lw.filter { ClassicViews.arabicLetters(it.text) > 0 }
        if (words.isEmpty() || glyphs.isEmpty()) return Plan(picture, emptyList())
        val rows = rows(words)
        val out = ArrayList<Found>()
        val used = HashSet<Int>()
        val drop = HashSet<Triple<Int, Int, Int>>()
        fun rowOf(cy: Int) = rows.firstOrNull { r -> cy >= r.y0 - r.h * 3 / 10 && cy <= r.y1 + r.h * 3 / 10 }
        // the picture's marks standing between the letters' words (not on one of them)
        for (pm in pw.filter { markOnly(it.w.text) }) {
            val m = pm.w
            val row = rowOf(m.cy) ?: continue
            if (lw.any { w -> overlapsX(intArrayOf(m.x0, m.y0, m.x1, m.y1), w.x0, w.x1, 5) && w.cy in row.y0 - row.h..row.y1 + row.h }) continue
            drop.add(Triple(pm.p, pm.l, pm.i))
            val ink = glyphs.indices.filter { i -> overlapsX(glyphs[i], m.x0, m.x1, 3) && inRow(glyphs[i], row) }
            if (ink.isEmpty()) continue // the scene's
            used.addAll(ink)
            out.add(Found(m.text.replace(" ", ""), m.x0, m.x1, row.cy))
        }
        // ink no word covers: read by its shape
        val covered = lw + pw.map { it.w }
        for (row in rows) {
            val loose = glyphs.indices.filter { i ->
                i !in used && inRow(glyphs[i], row) &&
                    covered.none { w -> overlapsX(glyphs[i], w.x0 - row.h / 16, w.x1 + row.h / 16, 1) && w.cy in row.y0 - row.h..row.y1 + row.h }
            }.sortedByDescending { glyphs[it][0] }
            var k = 0
            while (k < loose.size) {
                val group = arrayListOf(glyphs[loose[k]])
                var j = k + 1
                while (j < loose.size && group.minOf { it[0] } - glyphs[loose[j]][2] <= row.h / 2) { group.add(glyphs[loose[j]]); j++ }
                k = j
                val gx0 = group.minOf { it[0] }; val gx1 = group.maxOf { it[2] }
                val near = row.words.any { w -> gx1 >= w.x0 - row.h * 3 / 2 && gx0 <= w.x1 + row.h * 3 / 2 }
                if (!near) continue
                shape(group, row)?.let { out.add(Found(it, gx0, gx1, row.cy)) }
            }
        }
        if (drop.isEmpty()) return Plan(picture, out)
        val kept = LensProtocol.Result(
            picture.paragraphs.mapIndexedNotNull { pi, pg ->
                val ls = pg.lines.mapIndexedNotNull { li, l ->
                    if (l.words.indices.none { Triple(pi, li, it) in drop }) return@mapIndexedNotNull l
                    val ws = l.words.filterIndexed { wi, _ -> Triple(pi, li, wi) !in drop }
                    if (ws.isEmpty()) null else LensProtocol.Line(ws.joinToString("") { it.text + it.sep.ifEmpty { " " } }.trim(), l.box, ws)
                }
                if (ls.isEmpty()) null else LensProtocol.Paragraph(ls, pg.box)
            },
            picture.language, picture.serverError, picture.repeats
        )
        return Plan(kept, out)
    }

    /** «!» (a bar with a dot under it), «.» to «...» (dots at the line's foot), or null. */
    private fun shape(g: List<IntArray>, row: Row): String? {
        val h = row.h.coerceAtLeast(1)
        fun w(b: IntArray) = b[2] - b[0]
        fun ht(b: IntArray) = b[3] - b[1]
        fun dot(b: IntArray) = w(b) in h / 16..h * 3 / 10 && ht(b) in h / 16..h * 3 / 10 && w(b) * 5 >= ht(b) * 2 && ht(b) * 5 >= w(b) * 2
        fun bar(b: IntArray) = ht(b) >= h * 45 / 100 && w(b) <= h * 3 / 10 && ht(b) >= w(b) * 5 / 2
        if (g.size == 2) {
            val bar = g.firstOrNull { bar(it) }
            val dot = g.firstOrNull { it !== bar && dot(it) }
            if (bar != null && dot != null && dot[1] >= bar[3] - h / 10 && dot[0] < bar[2] + h / 10 && dot[2] > bar[0] - h / 10) return "!"
        }
        if (g.size in 1..3 && g.all { dot(it) && (it[1] + it[3]) / 2 >= row.y0 + h / 2 }) return ".".repeat(g.size)
        return null
    }

    /**
     * [text] (the fused reading, the letters' words and lines) with each [found] mark at its place: after
     * the words to its right (Arabic reads from the right), touching the nearer of its two neighbours.
     * Nothing changes where the reading's words cannot be matched to the boxes.
     */
    fun insert(text: String, letters: List<W>, found: List<Found>): String {
        if (found.isEmpty()) return text
        val rows = rows(letters.filter { ClassicViews.arabicLetters(it.text) > 0 })
        val lines = text.split('\n').toMutableList()
        if (lines.size != rows.size) return text
        for ((li, row) in rows.withIndex()) {
            val marks = found.filter { f -> f.cy in row.y0 - row.h..row.y1 + row.h }.sortedByDescending { it.x0 }
            if (marks.isEmpty()) continue
            val tokens = lines[li].split(' ').filter { it.isNotEmpty() }.toMutableList()
            val wordTok = tokens.indices.filter { ClassicViews.arabicLetters(tokens[it]) > 0 }
            val ws = row.words.sortedByDescending { it.x1 }
            if (wordTok.size != ws.size) continue
            // the marks already there (each word's own, as read) are not added twice
            val before = HashMap<Int, String>(); val after = HashMap<Int, String>()
            val alone = HashMap<Int, String>() // index of the word the mark follows, as its own token
            for (m in marks) {
                val k = ws.count { it.x0 >= m.x1 - row.h / 10 } // words to its right: read before it
                val right = ws.getOrNull(k - 1); val left = ws.getOrNull(k)
                val gapRight = right?.let { it.x0 - m.x1 } ?: Int.MAX_VALUE
                val gapLeft = left?.let { m.x0 - it.x1 } ?: Int.MAX_VALUE
                // apart from both (a space each side: «جدا ..», «- نعم») unless clearly nearer one of them
                val near = minOf(gapRight, gapLeft); val far = maxOf(gapRight, gapLeft)
                val spaced = near > row.h / 5 && (far == Int.MAX_VALUE || near * 5 > far * 3)
                when {
                    spaced -> alone[k - 1] = (alone[k - 1] ?: "") + m.mark
                    gapLeft < gapRight -> before[k] = (before[k] ?: "") + m.mark
                    else -> after[k - 1] = (after[k - 1] ?: "") + m.mark
                }
            }
            val out = ArrayList<String>()
            for ((ti, t) in tokens.withIndex()) {
                val wi = wordTok.indexOf(ti)
                if (wi < 0) { out.add(t); continue }
                if (wi == 0) alone[-1]?.let { if (!t.startsWith(it)) out.add(it) }
                var word = t
                before[wi]?.let { if (!word.startsWith(it)) word = it + word }
                after[wi]?.let { if (!word.endsWith(it)) word += it }
                out.add(word)
                alone[wi]?.let { m ->
                    val next = tokens.getOrNull(ti + 1)
                    if (next == null || !next.startsWith(m)) out.add(m)
                }
            }
            lines[li] = out.joinToString(" ")
        }
        return lines.joinToString("\n")
    }

    /**
     * A lone «أ» the letters' view cut from its word («أ أيقظك» for «أأيقظك»): an alef does not join the
     * letter after it, so Lens may see a word's end there. Joined again when the gap to the next word is
     * far smaller than the line's gaps between words (a real «أ» alone is rare and stands apart).
     */
    fun glue(text: String, letters: List<W>): String {
        val rows = rows(letters.filter { ClassicViews.arabicLetters(it.text) > 0 })
        val lines = text.split('\n').toMutableList()
        if (lines.size != rows.size) return text
        for ((li, row) in rows.withIndex()) {
            val ws = row.words.sortedByDescending { it.x1 }
            if (ws.size < 3) continue
            val gaps = (0 until ws.size - 1).map { ws[it].x0 - ws[it + 1].x1 }
            val typical = gaps.sorted()[gaps.size / 2]
            val tokens = lines[li].split(' ').filter { it.isNotEmpty() }
            val wordTok = tokens.indices.filter { ClassicViews.arabicLetters(tokens[it]) > 0 }
            if (wordTok.size != ws.size) continue
            val joinAfter = HashSet<Int>()
            for (i in 0 until ws.size - 1) {
                val t = tokens[wordTok[i]]
                if (t.length == 1 && t[0] in "اأإآ" && wordTok[i + 1] == wordTok[i] + 1 && gaps[i] * 2 < typical && gaps[i] < row.h / 6) joinAfter.add(wordTok[i])
            }
            if (joinAfter.isEmpty()) continue
            val sb = StringBuilder()
            for ((ti, t) in tokens.withIndex()) {
                if (ti > 0 && (ti - 1) !in joinAfter) sb.append(' ')
                sb.append(t)
            }
            lines[li] = sb.toString()
        }
        return lines.joinToString("\n")
    }

    private class Row(val words: List<W>) {
        val y0 = words.minOf { it.y0 }
        val y1 = words.maxOf { it.y1 }
        val h = words.map { it.h }.sorted()[words.size / 2].coerceAtLeast(1)
        val cy = (y0 + y1) / 2
    }

    /** Words in rows, top to bottom (a word belongs to the row its middle falls in). */
    private fun rows(words: List<W>): List<Row> {
        val groups = ArrayList<MutableList<W>>()
        for (w in words.sortedBy { it.cy }) {
            val g = groups.lastOrNull()
            if (g != null && w.cy in g.minOf { it.y0 }..g.maxOf { it.y1 }) g.add(w) else groups.add(mutableListOf(w))
        }
        return groups.map { Row(it) }
    }

    private fun inRow(b: IntArray, r: Row): Boolean {
        val cy = (b[1] + b[3]) / 2
        return cy >= r.y0 - r.h * 3 / 10 && cy <= r.y1 + r.h * 3 / 10
    }

    /** [b] lies over x0..x1 by at least [tenths] tenths of its width. */
    private fun overlapsX(b: IntArray, x0: Int, x1: Int, tenths: Int): Boolean {
        val ov = minOf(b[2], x1) - maxOf(b[0], x0)
        return ov > 0 && ov * 10 >= (b[2] - b[0]).coerceAtLeast(1) * tenths
    }

    private const val MARK_CHARS = ".…!؟?،,:؛\"«»“”'–—-"
}
