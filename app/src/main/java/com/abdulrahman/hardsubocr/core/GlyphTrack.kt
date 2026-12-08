package com.abdulrahman.hardsubocr.core

/**
 * 3.0.16: a video engine that follows the subtitle's own letters, frame by frame.
 *
 * A hard subtitle is drawn on top of the picture with the same pixels on every frame it is shown: its
 * letters (light fill closed by a dark outline) do not move, do not change, and nothing covers them. The
 * scene behind may move as it likes. So instead of comparing the subtitle AREA between frames (where a
 * walking leg, a swaying strand of hair or a passing car looks like a change), this engine follows each
 * piece of letter ink ([Glyph]: one closed light patch — a letter, a word's joined letters, a dot) by its
 * identity: its pixels where it was born and its colour.
 *
 * - A glyph lives while it is seen again on its birth pixels (a scene patch that moves leaves them).
 * - A line ([Line]) is the glyphs born together, near each other: it begins on the frame they appear and
 *   ends on the last frame most of its ink is still there — to the frame, whatever moved behind it.
 * - A line added above another is born later: a line of its own, with its own time («ماذا ؟», then
 *   «ايه ؟ أهاذا ؟» over it).
 * - A line replaced in place on a still scene: its glyphs die and others are born — cut on the right frame.
 *
 * Pure Kotlin; frames come as ARGB of the subtitle area ([push]), in order.
 */
class GlyphTrack(
    private val w: Int,
    private val h: Int,
    private val p: Params = Params()
) {
    class Params(
        /** An outline pixel is at most this bright (luma); a glyph's fill at least [fill] on average. */
        val outline: Int = 70,
        val fill: Int = 110,
        /** Smallest glyph (pixels): a dot of a letter at 720p. */
        val speck: Int = 8,
        /** Tallest glyph: this share of the area's height (a scene object is taller). */
        val tallest: Double = 0.45,
        /** Seen again on its birth pixels: this share of overlap (IoU) and a colour this close (RGB sum). */
        val sameShape: Double = 0.7,
        val sameColour: Int = 70,
        /** Glyphs born within this many frames of a line, near it, belong to it (a fade-in). */
        val bornTogether: Int = 6,
        /** A line is on while this share of its fullest ink is seen; off for more than [gapFrames] frames: ended. */
        val stillOn: Double = 0.5,
        val gapFrames: Int = 1,
        /** Shortest line kept, in frames. */
        val minFrames: Int = 4,
        /** A subtitle's letters stay on their pixels: mean overlap with their birth pixels at least this. */
        val still: Double = 0.85
    )

    /** A closed light patch of one frame. */
    class Patch internal constructor(internal val px: IntArray, internal val x0: Int, internal val y0: Int, internal val x1: Int, internal val y1: Int, internal val rgb: IntArray)

    /** One frame's patches ([extract]: may run on any thread, frames in any order). */
    class Frame internal constructor(internal val patches: List<Patch>)

    /** A piece of letter ink followed through the frames. */
    private class Glyph(val id: Int, val anchor: IntArray, val x0: Int, val y0: Int, val x1: Int, val y1: Int, var rgb: IntArray, val born: Int, var line: LineState) {
        var last = born
        var miss = 0
        var seen = 1
        var iouSum = 1.0
        val h get() = y1 - y0 + 1
    }

    private class LineState(val id: Int, var born: Int) {
        val glyphs = ArrayList<Glyph>()
        /** Ink seen on each frame since [born]. */
        val ink = ArrayList<Int>()
        var x0 = Int.MAX_VALUE; var y0 = Int.MAX_VALUE; var x1 = -1; var y1 = -1
        var peak = 0
        var lastOn = born
        var off = 0
        var bestFrame = born
        var bestInk = 0
        var bestArgb: IntArray? = null
        var bestPts = 0L
        var firstPts = 0L
        var lastPts = 0L
        fun medianH(): Int = glyphs.map { it.h }.sorted().let { it[it.size / 2] }
        fun take(g: Glyph) {
            glyphs.add(g)
            x0 = minOf(x0, g.x0); y0 = minOf(y0, g.y0); x1 = maxOf(x1, g.x1); y1 = maxOf(y1, g.y1)
        }
    }

    /**
     * A line found: frames [first]..[last] (inclusive, pts [startUs]..[endUs] of those frames), the box of
     * its letters, and the frame where most of its ink was seen ([bestArgb], the whole area).
     */
    class Line(
        val id: Int, val first: Int, val last: Int, val startUs: Long, val endUs: Long,
        val x0: Int, val y0: Int, val x1: Int, val y1: Int, val glyphs: Int,
        val bestFrame: Int, val bestUs: Long, val bestArgb: IntArray,
        /** Another line was on during part of its time (a line added above or below): read it apart. */
        val overlapped: Boolean = false
    )

    private val glyphs = ArrayList<Glyph>()
    private val lines = ArrayList<LineState>()
    /** Frames (first, last) of the lines that ended lately. */
    private val ended = ArrayDeque<IntArray>()
    private var frame = -1
    private var nextGlyph = 0
    private var nextLine = 0
    private val label = IntArray(w * h)
    private var lastPts = 0L

    /** One frame (ARGB of the area, [w]×[h]); returns the lines that ended before it. */
    fun push(ptsUs: Long, argb: IntArray): List<Line> = push(ptsUs, extract(argb, w, h, p), argb)

    /** One frame whose patches were found already ([extract]), in order; returns the lines that ended. */
    fun push(ptsUs: Long, found: Frame, argb: IntArray): List<Line> {
        frame++
        lastPts = ptsUs
        val patches = found.patches
        java.util.Arrays.fill(label, -1)
        for ((i, pt) in patches.withIndex()) for (q in pt.px) label[q] = i
        // 1) every living glyph looks for itself on its birth pixels
        val claimed = IntArray(patches.size) { -1 }
        val claimIou = DoubleArray(patches.size)
        val tally = HashMap<Int, Int>()
        val match = IntArray(glyphs.size) { -1 }
        for ((gi, g) in glyphs.withIndex()) {
            tally.clear()
            for (q in g.anchor) { val l = label[q]; if (l >= 0) tally[l] = (tally[l] ?: 0) + 1 }
            var best = -1; var bestIou = 0.0
            for ((l, inter) in tally) {
                val iou = inter.toDouble() / (g.anchor.size + patches[l].px.size - inter)
                if (iou > bestIou) { bestIou = iou; best = l }
            }
            if (best < 0 || bestIou < p.sameShape || !near(g.rgb, patches[best].rgb)) continue
            if (claimed[best] >= 0 && claimIou[best] >= bestIou) continue
            if (claimed[best] >= 0) match[claimed[best]] = -1
            claimed[best] = gi; claimIou[best] = bestIou; match[gi] = best
        }
        val keep = ArrayList<Glyph>(glyphs.size)
        for ((gi, g) in glyphs.withIndex()) {
            val m = match[gi]
            if (m >= 0) { g.last = frame; g.miss = 0; g.rgb = patches[m].rgb; g.seen++; g.iouSum += claimIou[m]; keep.add(g) }
            else if (++g.miss <= p.gapFrames) keep.add(g)
        }
        glyphs.clear(); glyphs.addAll(keep)
        // 2) patches no glyph claimed are born: with a young line next to them, or as a new line
        for ((i, pt) in patches.withIndex()) {
            if (claimed[i] >= 0) continue
            val ph = pt.y1 - pt.y0 + 1
            val line = lines.firstOrNull { l ->
                frame - l.born <= p.bornTogether && l.off == 0 && l.glyphs.isNotEmpty() && run {
                    val mh = maxOf(l.medianH(), ph)
                    pt.x1 >= l.x0 - 2 * mh && pt.x0 <= l.x1 + 2 * mh &&
                        minOf(pt.y1, l.y1 + mh / 2) - maxOf(pt.y0, l.y0 - mh / 2) >= ph / 2
                }
            } ?: LineState(nextLine++, frame).also { it.firstPts = ptsUs; lines.add(it) }
            val g = Glyph(nextGlyph++, pt.px, pt.x0, pt.y0, pt.x1, pt.y1, pt.rgb, frame, line)
            line.take(g); glyphs.add(g)
        }
        // young lines born together side by side are one line (a word's glyphs met in any order)
        var merged = true
        while (merged) {
            merged = false
            loop@ for (i in lines.indices) for (j in i + 1 until lines.size) {
                val a = lines[i]; val b = lines[j]
                if (frame - a.born > p.bornTogether || frame - b.born > p.bornTogether || a.glyphs.isEmpty() || b.glyphs.isEmpty()) continue
                val mh = maxOf(a.medianH(), b.medianH())
                val gapX = maxOf(a.x0, b.x0) - minOf(a.x1, b.x1)
                val overY = minOf(a.y1, b.y1) - maxOf(a.y0, b.y0)
                if (gapX <= 2 * mh && overY >= minOf(a.y1 - a.y0, b.y1 - b.y0) / 3) {
                    absorb(a, b); lines.removeAt(j); merged = true; break@loop
                }
            }
        }
        // 3) each line: is most of its ink still on?
        val ended = ArrayList<Line>()
        val it = lines.iterator()
        while (it.hasNext()) {
            val l = it.next()
            // ink of the glyphs that stayed (seen again on their pixels); one born this frame counts until
            // the next tells (a moving patch of the scene is born again elsewhere every frame)
            var ink = 0; var stayed = 0
            for (g in l.glyphs) if (g.last == frame) { ink += g.anchor.size; if (g.seen >= 2) stayed += g.anchor.size }
            while (l.ink.size < frame - l.born) l.ink.add(0)
            l.ink.add(ink)
            if (stayed > l.peak) l.peak = stayed
            if (ink > 0 && (l.peak == 0 || stayed >= l.peak * p.stillOn || frame == l.born)) {
                l.off = 0; l.lastOn = frame; l.lastPts = ptsUs
                if (ink > l.bestInk) { l.bestInk = ink; l.bestFrame = frame; l.bestPts = ptsUs; l.bestArgb = argb.copyOf() }
            } else if (++l.off > p.gapFrames) {
                it.remove()
                glyphs.removeAll { g -> g.line === l }
                finish(l)?.let { ended.add(it) }
            }
        }
        return ended
    }

    /** The lines still on at the end. */
    fun finish(): List<Line> {
        val out = lines.mapNotNull { finish(it) }
        lines.clear(); glyphs.clear()
        return out
    }

    /** [b]'s glyphs into [a] (two young lines that are one). */
    private fun absorb(a: LineState, b: LineState) {
        val a0 = a.born
        if (b.born < a.born) { a.born = b.born; a.firstPts = b.firstPts }
        // ink per frame since the earlier birth
        val ia = ArrayList<Int>(); val n = maxOf(a0 + a.ink.size, b.born + b.ink.size) - a.born
        for (k in 0 until n) {
            val f = a.born + k
            ia.add((a.ink.getOrNull(f - a0) ?: 0) + (b.ink.getOrNull(f - b.born) ?: 0))
        }
        a.ink.clear(); a.ink.addAll(ia)
        a.peak = maxOf(a.peak, b.peak)
        for (g in b.glyphs) { g.line = a; a.take(g) }
        if (b.bestInk > a.bestInk) { a.bestInk = b.bestInk; a.bestFrame = b.bestFrame; a.bestPts = b.bestPts; a.bestArgb = b.bestArgb }
    }

    private fun finish(l: LineState): Line? {
        val best = l.bestArgb ?: return null
        // the line is the glyphs that stayed on their pixels for most of their life (not a patch of the
        // scene born anew at each place it moves to): its time is where most of their ink was on
        val core = l.glyphs.filter { it.seen >= 2 && it.seen * 2 >= it.last - it.born + 1 }
        if (core.isEmpty()) return null
        val span = l.lastOn - l.born + 1
        val hist = IntArray(span + 1)
        for (g in core) for (f in maxOf(g.born, l.born)..minOf(g.last, l.lastOn)) hist[f - l.born] += g.anchor.size
        val peak = hist.max()
        if (peak < h * h / 160 || core.none { it.h >= h / 12 }) return null
        val first = l.born + hist.indexOfFirst { it >= peak * p.stillOn }
        val lastOn = l.born + hist.indexOfLast { it >= peak * p.stillOn }
        val frames = lastOn - first + 1
        if (log != null && l.lastOn - first >= 3 && l.peak >= h * h / 160) log!!.invoke("    line ${l.id}: $first–${l.lastOn} box ${l.x0},${l.y0}-${l.x1},${l.y1} glyphs ${l.glyphs.size} still %.2f peak ${l.peak} ink ${l.ink.joinToString(",")} | ".format(stillness(l)) +
            l.glyphs.sortedByDescending { it.anchor.size }.take(6).joinToString(" ") { "[${it.x0},${it.y0} ${it.x1 - it.x0 + 1}x${it.h} n${it.anchor.size} ${it.born}-${it.last} s${it.seen}]" })
        if (frames < p.minFrames || stillness(l) < p.still || besideALine(l, first)) return null
        val fu = frameUs(l)
        val x0 = core.minOf { it.x0 }; val y0 = core.minOf { it.y0 }; val x1 = core.maxOf { it.x1 }; val y1 = core.maxOf { it.y1 }
        val overlapped = ended.any { it[1] >= first && it[0] <= lastOn } ||
            lines.any { o -> o !== l && o.peak > 0 && o.born <= lastOn && o.glyphs.any { g -> g.seen >= 2 } }
        ended.addLast(intArrayOf(first, lastOn))
        while (ended.size > 16) ended.removeFirst()
        return Line(
            l.id, first, lastOn, l.firstPts + Math.round((first - l.born) * fu), l.lastPts - Math.round((l.lastOn - lastOn) * fu),
            x0, y0, x1, y1, core.size, l.bestFrame, l.bestPts, best, overlapped
        )
    }

    /**
     * Patches of the scene closed against a subtitle's outline (between hair strands, by a shoe) come and go
     * beside it while it is on. A subtitle does not appear for a moment in the very band of another one
     * that is on before and after it: such a short line, touching a longer line's band, is the scene's.
     */
    private fun besideALine(l: LineState, first: Int): Boolean {
        val mh = l.medianH()
        return lines.any { o ->
            o !== l && o.glyphs.isNotEmpty() && o.born < first && (o.lastOn > l.lastOn || o.off == 0) && o.peak > l.peak &&
                minOf(o.y1, l.y1) - maxOf(o.y0, l.y0) >= (l.y1 - l.y0) / 2 &&
                maxOf(o.x0, l.x0) - minOf(o.x1, l.x1) <= 2 * maxOf(mh, o.medianH())
        }
    }

    private fun frameUs(l: LineState): Double = if (l.lastOn > l.born) (l.lastPts - l.firstPts).toDouble() / (l.lastOn - l.born) else 0.0

    /** How still the line's letters stayed on their birth pixels: their mean overlap, weighted by ink. */
    private fun stillness(l: LineState): Double {
        var sum = 0.0; var wsum = 0.0
        for (g in l.glyphs) { val wgt = g.anchor.size.toDouble() * g.seen; sum += g.iouSum / g.seen * wgt; wsum += wgt }
        return if (wsum > 0) sum / wsum else 0.0
    }

    /** Diagnostics: one line per candidate line with its glyphs (null: none). */
    var log: ((String) -> Unit)? = null

    private fun near(a: IntArray, b: IntArray) = Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]) <= p.sameColour

    companion object {
        /** Closed light patches: 4-connected pixels brighter than the outline, closed by darker ones, off the edges. */
        /** Work arrays of one thread, kept between frames (a frame of a 1080p area is 600 000 pixels). */
        private class Work(val n: Int) {
            val dark = BooleanArray(n); val seen = BooleanArray(n); val stack = IntArray(n); val buf = IntArray(n)
        }

        private val work = ThreadLocal<Work>()

        fun extract(argb: IntArray, w: Int, h: Int, p: Params = Params()): Frame {
            val n = w * h
            val wk = work.get()?.takeIf { it.n == n } ?: Work(n).also { work.set(it) }
            val dark = wk.dark
            java.util.Arrays.fill(wk.seen, false)
            for (i in 0 until n) {
                val c = argb[i]
                val y = (((c shr 16) and 255) * 299 + ((c shr 8) and 255) * 587 + (c and 255) * 114) / 1000
                dark[i] = y <= p.outline
            }
            val seen = wk.seen
            val stack = wk.stack
            val buf = wk.buf
            val out = ArrayList<Patch>()
            val maxH = (h * p.tallest).toInt()
            val maxArea = n / 25
            for (s in 0 until n) {
                if (seen[s] || dark[s]) continue
                var sp = 0; var cnt = 0
                stack[sp++] = s; seen[s] = true
                var edge = false
                var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
                var r = 0L; var gr = 0L; var b = 0L; var lum = 0L
                while (sp > 0) {
                    val i = stack[--sp]
                    buf[cnt++] = i
                    val x = i % w; val y = i / w
                    if (x == 0 || y == 0 || x == w - 1 || y == h - 1) edge = true
                    if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                    val c = argb[i]
                    val cr = (c shr 16) and 255; val cg = (c shr 8) and 255; val cb = c and 255
                    r += cr; gr += cg; b += cb; lum += (cr * 299 + cg * 587 + cb * 114) / 1000
                    if (x > 0 && !seen[i - 1] && !dark[i - 1]) { seen[i - 1] = true; stack[sp++] = i - 1 }
                    if (x < w - 1 && !seen[i + 1] && !dark[i + 1]) { seen[i + 1] = true; stack[sp++] = i + 1 }
                    if (y > 0 && !seen[i - w] && !dark[i - w]) { seen[i - w] = true; stack[sp++] = i - w }
                    if (y < h - 1 && !seen[i + w] && !dark[i + w]) { seen[i + w] = true; stack[sp++] = i + w }
                }
                if (edge || cnt < p.speck || cnt > maxArea || y1 - y0 + 1 > maxH) continue
                if (lum / cnt < p.fill) continue
                out.add(Patch(buf.copyOf(cnt), x0, y0, x1, y1, intArrayOf((r / cnt).toInt(), (gr / cnt).toInt(), (b / cnt).toInt())))
            }
            return Frame(out)
        }
    }
}
