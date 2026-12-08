package com.abdulrahman.hardsubocr.core

/**
 * 3.0.21: the subtitle followed by its own letters, frame by frame; 3.0.23: each place on the screen on its own.
 *
 * The edge detector (2.1) judges a subtitle by an edge mask in which, on an anime episode, about half the
 * pixels are the drawing behind it: whenever the drawing moved, half its mask "left" and half "came", and it
 * cut a new piece — 1737 pieces on a 24-minute episode, 859 of them with no subtitle letters at all.
 *
 * Here nothing but letters decides: light shapes inside a dark outline or box ([ClassicViews.letters]), drawn
 * with a pen (thin, thick only where strokes meet), in lines of text of one colour, each measured by its own
 * tallest letter. Lines of one colour, one font size and one alignment less than a line apart, both in a box or
 * both not, are one place (the lines of a subtitle). Every line holds only its own letters, so a credit fading
 * beside a subtitle, legs walking behind it or a shape of the scene in its place no longer cut it, hide it or
 * delay it (a live-action series: «أبي» in its black box under fading Turkish credits came out in six pieces):
 * - letters no open line holds wait as a line may: it goes on while most of what it kept is still on screen,
 *   in place and in colour, keeping only what every frame showed; after [CONFIRM_US] (200 ms: 5 frames at
 *   24 fps, 12 at 60 — text that scrolls, or a shape of a moving scene, never stays that long) it begins, at
 *   the first of those frames;
 * - a line goes on while most of its letters are on screen, in place (±1 px) and in colour (a fade drifts
 *   slowly, so the colour is the last frame's), whatever the scene does; what it took for letters and left
 *   with the scene, with nothing new where it was, falls out of it, as long as a line of letters is left;
 * - it ends at the first of [END_US] (80 ms) without them, or without a line of a two-line subtitle; the same
 *   letters back within [bridgeUs] are the same line; a line added beside it or under it is a line of its own.
 * Each line comes out once, from the frame that shows its letters best and least of anything else, with
 * everything outside its place and every other line blacked out: what is read is that line only.
 */
class LetterTrack(private val w: Int, private val h: Int, private val bridgeUs: Long = 440_000L, private val frameUs: Long = 41_708L) {

    /** Frames of the same letters that begin a line: [CONFIRM_US] of them, [CONFIRM] at least. */
    private val confirmN = maxOf(CONFIRM, Math.round(CONFIRM_US.toDouble() / frameUs.coerceAtLeast(1)).toInt())
    /** Frames without its letters that end a line: [END_US] of them, [END_RUN] at least. */
    private val endN = maxOf(END_RUN, Math.round(END_US.toDouble() / frameUs.coerceAtLeast(1)).toInt())

    /**
     * 3.0.24: what comes out: a stretch of time in which the same lines are on screen, and its picture — the
     * whole area, as chosen (nothing cut or blacked out in it). Stretches never overlap; [box] covers its lines.
     */
    class Line(val startUs: Long, val endUs: Long, val argb: IntArray, val ink: Int, val box: IntArray)

    /** One frame: its pixels and its letter pixels (any letter, for identity). */
    private class Frame(val us: Long, val argb: IntArray, val mask: IntArray)

    /** The letters of one place on the screen (a subtitle of one or more lines, or a sign) as a frame showed them. */
    private inner class Group(val f: Frame, val patches: List<IntArray>) {
        val ink = patches.sumOf { it.size }
        val box: IntArray = boxOf(patches)
        val bands: List<IntArray> // y0, y1, ink, patches: its lines of text
        init {
            val rows = IntArray(h)
            for (p in patches) for (i in p) rows[i / w]++
            val b = ArrayList<IntArray>()
            var y = 0
            while (y < h) {
                if (rows[y] == 0) { y++; continue }
                var e = y; var sum = 0; var gap = 0; var k = y
                while (k < h && gap <= 3) { if (rows[k] > 0) { e = k; gap = 0 } else gap++; sum += rows[k]; k++ }
                val n = patches.count { p -> val py = p[0] / w; py >= y && py <= e }
                b.add(intArrayOf(y, e, sum, n)); y = e + 1
            }
            bands = b
        }
        /** Ink of its letters that [o] still shows in place and in the colour [ref] showed them, per band, then in all. */
        fun keptIn(o: Frame, ref: Frame = f): IntArray {
            val per = IntArray(bands.size + 1)
            for (p in patches) {
                if (!on(p, ref.argb, o)) continue
                per[bands.size] += p.size
                val y = p[0] / w
                val bi = bands.indexOfFirst { y >= it[0] && y <= it[1] }
                if (bi >= 0) per[bi] += p.size
            }
            return per
        }
        fun kept(o: Frame, ref: Frame = f): List<IntArray> = patches.filter { on(it, ref.argb, o) }
        fun keptInk(o: Frame, ref: Frame = f): Int = patches.sumOf { if (on(it, ref.argb, o)) it.size else 0 }
        fun only(ps: List<IntArray>) = Group(f, ps)
    }

    private inner class Track(var anchor: Group, val startUs: Long, var last: Frame) {
        var endUs = startUs
        var best: Frame = anchor.f
        var bestScore = anchor.ink
        var lost = 0
        var lostAt = 0L
        var born = 0L
        var ramp = FloatArray(0)   // contrast of its letters in the frames before it began, share of its own
        var fade = false           // it did not come at once: faded in (a credit) or was there already (letters regrouped)
        var faded = false          // it faded in
        var kind = 0               // how it came: 0 at once, 1 there already, 2 faded in ([fadedIn])
        var inner = false          // inside the box of a line on screen when it began
        var off = false            // away from the subtitles' alignment: not a subtitle line
        var shown = true           // may make a picture when alone: on the alignment, or a part of a line (below)
        var learned = false
    }

    /** A frame waiting for its lines to be known: they are once no line can begin or end before it any more. */
    private class Rec(val us: Long, val argb: IntArray, val score: Int, val all: Int)

    /** A stretch on its way out: kept a while so the same lines back after a gap make one stretch. */
    private inner class Seg(var startUs: Long, var endUs: Long, val set: List<Track>, var argb: IntArray, var score: Int)

    private inner class Cand(val first: Group) { var kept = first; var count = 0 }

    /** For checks: whether lines away from the subtitles' alignment are the scene (on in the app). */
    var axisOn = true

    /**
     * 3.0.25: the subtitles' alignment, learned as the video goes: each line that came at once and stayed
     * [AXIS_MIN_US] or more gives its left edge, centre and right edge (x0, x1, its line's height, its tallest
     * letter). A subtitle's
     * lines share one of them to a few pixels (a fansub centres them: 425 of 681 such lines of a Lucky Star episode
     * within 6 px of one centre, the rest of the scene anywhere across the 720 px); the scene's shapes do not.
     */
    private val axisSeen = ArrayList<IntArray>()
    private var axisMode = -1   // 0 flush left, 1 centred (x0 + x1), 2 flush right; -1 not known yet
    private var axisAt = 0
    private var axisTol = 0
    private var axisTall = 0    // the subtitles' tallest letters (median)
    private fun axisOf(mode: Int, x0: Int, x1: Int) = when (mode) { 0 -> x0; 1 -> x0 + x1; else -> x1 }

    private fun learn(t: Track) {
        if (t.learned || t.kind != 0 || t.inner || t.endUs - t.startUs < AXIS_MIN_US) return
        t.learned = true
        val b = t.anchor.box
        val lineH = t.anchor.bands.maxByOrNull { it[2] }?.let { it[1] - it[0] + 1 } ?: (b[3] - b[1] + 1)
        axisSeen.add(intArrayOf(b[0], b[2], lineH, tallOf(t.anchor)))
        if (axisSeen.size > AXIS_KEEP) axisSeen.removeAt(0)
        axisMode = -1
        if (axisSeen.size < AXIS_MIN) return
        val hs = axisSeen.map { it[2] }.sorted()
        val tol = maxOf(3, hs[hs.size / 2] / 5)
        var bestN = 0; var bestMode = -1; var bestAt = 0; var bestTall = 0
        for (mode in 0..2) {
            val tl = if (mode == 1) 2 * tol else tol
            for (sm in axisSeen) {
                val v = axisOf(mode, sm[0], sm[1])
                var n = 0; var sum = 0L
                for (o in axisSeen) { val u = axisOf(mode, o[0], o[1]); if (Math.abs(u - v) <= tl) { n++; sum += u } }
                if (n > bestN) {
                    bestN = n; bestMode = mode; bestAt = (sum / n).toInt()
                    val talls = axisSeen.filter { o -> Math.abs(axisOf(mode, o[0], o[1]) - v) <= tl }.map { it[3] }.sorted()
                    bestTall = talls[talls.size / 2]
                }
            }
        }
        // the alignment of a good part of them; the scene's shapes spread over the whole width
        if (bestN >= AXIS_MIN && bestN * 4 >= axisSeen.size) { axisMode = bestMode; axisAt = bestAt; axisTol = tol; axisTall = bestTall }
        debug?.invoke("axis $axisMode at $axisAt tol $axisTol tall $axisTall of $bestN/${axisSeen.size}")
    }

    /**
     * Whether a line in [box] lies off the subtitles' alignment (false while it is not known). A line seen only in
     * part (white letters over a white shirt lose their outline at 720×400: «"تقليبه» of «"تقليبه مراراً؟"») is
     * near it still: its middle within a quarter of its width, or (centred subtitles) the centre under it with
     * letters of the subtitles' size.
     */
    private fun offAxis(box: IntArray, tall: Int): Boolean {
        if (!axisOn || axisMode < 0) return false
        val tl = maxOf(2 * axisTol, (box[2] - box[0] + 1) / 4)
        if (Math.abs(axisOf(axisMode, box[0], box[2]) - axisAt) <= (if (axisMode == 1) 2 * tl else tl)) return false
        return !(axisMode == 1 && box[0] - axisTol <= axisAt / 2 && box[2] + axisTol >= axisAt / 2 && textSized(tall))
    }

    /** Letters of the subtitles' size: the tallest within 30 % of theirs. */
    private fun textSized(tall: Int) = axisTall > 0 && tall * 10 >= axisTall * 7 && tall * 10 <= axisTall * 13

    /** The height of a group's tallest letter. */
    private fun tallOf(g: Group): Int {
        var best = 0
        for (p in g.patches) { var y0 = h; var y1 = -1; for (i in p) { val y = i / w; if (y < y0) y0 = y; if (y > y1) y1 = y }; best = maxOf(best, y1 - y0 + 1) }
        return best
    }

    /** For checks: what the tracker decided, frame by frame (null in the app). */
    var debug: ((String) -> Unit)? = null
    private fun bx(b: IntArray) = "${b[0]}-${b[2]}x${b[1]}-${b[3]}"

    /** The last frames' luminance, for how a line came in ([rampOf]). */
    private val lumUs = ArrayDeque<Long>()
    private val lumRing = ArrayDeque<ByteArray>()
    private val ringN = maxOf(8, Math.round((CONFIRM_US + RAMP_US + 100_000L).toDouble() / frameUs.coerceAtLeast(1)).toInt())

    private val pending = ArrayDeque<Rec>()
    private val lagN = confirmN + endN + 2
    private val known = ArrayList<Track>()     // every line that began, until no frame waiting can be in it
    private var cur: Seg? = null                 // the stretch being built
    private var curBest: Rec? = null
    private val outbox = ArrayList<Seg>()

    /** Stands for "only lines that faded in" in a stretch's set. */
    private val fadedMark by lazy { Track(Group(Frame(0, IntArray(0), IntArray(0)), emptyList()), 0, Frame(0, IntArray(0), IntArray(0))) }

    private val tracks = ArrayList<Track>()
    private val held = ArrayList<Track>()   // closed lines that may still come back, or be one subtitle with another
    private var cands = ArrayList<Cand>()
    private val out = ArrayList<Line>()
    private val placeAt = IntArray(w * h)       // the place of this frame each letter pixel belongs to, or -1
    private val scratch = BooleanArray(w * h)
    private val freeAt = BooleanArray(w * h)    // letters of this frame no open line holds
    private var pushes = 0L

    /** One frame: [mask] from [ClassicViews.letters] (null when it found none). Returns the subtitles finished so far. */
    fun push(us: Long, argb: IntArray, mask: IntArray?): List<Line> {
        pushes++
        // the oldest luminance buffer is reused once the ring is full
        val lum = if (lumRing.size >= ringN) { lumUs.removeFirst(); lumRing.removeFirst() } else ByteArray(w * h)
        for (i in 0 until w * h) { val c = argb[i]; lum[i] = ((((c shr 16) and 255) * 3 + ((c shr 8) and 255) * 6 + (c and 255)) / 10).toByte() }
        lumUs.addLast(us); lumRing.addLast(lum)
        var score = 0; var scoreAll = 0
        val f = if (mask != null) Frame(us, argb, mask) else null
        val places = if (mask != null) placesOf(groupsOf(components(mask).filter { stroke(it) }, argb, mask)) else emptyList()
        val placeBox = places.map { boxOf(it) }
        nowBoxes = null; nowMask = null
        java.util.Arrays.fill(placeAt, -1)
        for ((k, pl) in places.withIndex()) for (p in pl) for (i in p) placeAt[i] = k
        val taken = ArrayList<IntArray>()   // letters the open lines hold this frame
        // 1) the open lines, each in its own place: its letters still there, in place and in colour?
        for (t in ArrayList(tracks)) {
            val a = t.anchor
            val kept = if (f != null) a.keptIn(f, t.last) else IntArray(a.bands.size + 1)
            val keptAll = kept[a.bands.size]
            // a whole line of a two-line subtitle gone counts as the subtitle gone: a band of its own, of
            // several patches and a good part of the ink, lost (what the scene lent it is not a line of its own)
            val lineGone = a.bands.size > 1 && a.bands.indices.any {
                a.bands[it][2] >= maxOf(MIN_INK, a.ink / 4) && a.bands[it][3] >= 3 && kept[it] * 10 < a.bands[it][2] * 4
            }
            var stays = f != null && keptAll * 10 >= a.ink * KEEP10 && !lineGone
            // the letters of this frame in its place, and those of them it does not explain
            val mine = placesUnder(a, places)
            val extra = if (f != null) mine.sumOf { k -> places[k].sumOf { p -> if (on(p, f.argb, a.f, t.last.argb)) 0 else p.size } } else 0
            // new letters where its letters are, in any place: a line in place of it, not the scene leaving it
            val fresh = if (f == null || stays) 0 else places.indices.sumOf { k ->
                val b = placeBox[k]
                if (b[2] < a.box[0] || b[0] > a.box[2] || b[3] < a.box[1] || b[1] > a.box[3]) 0
                else places[k].sumOf { p -> if (on(p, f.argb, a.f, t.last.argb)) 0 else p.size }
            }
            // what stays must still be a line of letters, and a good part of it: a desk's leg left alone when
            // «اعتقد أنها تعطينا نظرة الموت» went was taken for the line for three more seconds
            if (!stays && !lineGone && f != null && keptAll >= maxOf(MIN_INK, a.ink / 4) && maxOf(extra, fresh) * 4 <= keptAll &&
                groupsOf(a.kept(f, t.last), a.f.argb).sumOf { g -> g.patches.sumOf { it.size } } * 2 >= keptAll) {
                // part of what it took for letters left with the scene and nothing new came: the letters that
                // stayed are the line
                t.anchor = a.only(a.kept(f, t.last)); stays = true
                debug?.invoke("$us shrink ${t.startUs} ${a.ink}->${t.anchor.ink} box ${bx(t.anchor.box)}")
                t.bestScore = Int.MIN_VALUE // its picture from now on: the one that shows these letters best
            }
            if (stays && f != null) {
                t.lost = 0; t.endUs = us; t.last = f
                // the letters of its place that lie on its own are its own; any other, beside it, under it or over
                // it, is left to the lines that may begin (3.0.23: a small «ما..» appearing in the place of a larger shape
                // of the scene was its line's for as long as that shape stayed)
                for (q in t.anchor.patches) for (i in q) scratch[i] = true
                for (k in mine) for (p in places[k]) if (covered(p)) taken.add(p)
                for (q in t.anchor.patches) for (i in q) scratch[i] = false
                if (!t.fade) score += keptAll
                scoreAll += keptAll
            } else {
                if (t.lost == 0) t.lostAt = us
                t.lost++
                if (t.lost >= endN) { tracks.remove(t); t.endUs = t.lostAt; held.add(t); learn(t); debug?.invoke("$us end ${t.startUs} at ${t.lostAt} kept $keptAll of ${a.ink} lineGone $lineGone extra $extra") }
            }
        }
        // 2) letters no open line holds: lines that may begin. A waiting line goes on while most of the letters
        // it kept are still there (others may come and go around it: legs walking behind a subtitle); those it
        // keeps are the ones every frame since showed; it begins when it has waited [CONFIRM_US] and they are
        // still a line. Letters no waiting line holds start one of their own.
        if (f != null) {
            for (p in taken) for (i in p) scratch[i] = true
            val free = places.flatten().filter { !scratch[it[0]] }
            for (p in taken) for (i in p) scratch[i] = false
            nowFree = free; nowArgb = argb; nowMask = mask
            val next = ArrayList<Cand>()
            val hold = HashSet<IntArray>()
            for (p in free) for (i in p) freeAt[i] = true
            for (c in cands) {
                // the letters it kept that this frame still shows, free: what left with the scene leaves it
                val still = c.kept.only(c.kept.kept(f))
                if (still.ink < MIN_INK || onMarked(still, freeAt, f) * 10 < still.ink * SAME10) continue
                c.count++
                c.kept = still
                for (q in still.patches) for (i in q) scratch[i] = true
                for (p in free) if (p !in hold && covered(p)) hold.add(p)
                for (q in still.patches) for (i in q) scratch[i] = false
                if (c.count + 1 >= confirmN) {
                    if (groupsOf(still.patches, still.f.argb).sumOf { x -> x.patches.sumOf { it.size } } * 2 >= still.ink) begin(c, f)
                } else next.add(c)
            }
            for (p in free) for (i in p) freeAt[i] = false
            // letters no waiting line holds: a line may begin with them
            for (pl in placesOf(groupsOf(free.filter { it !in hold }, argb, mask!!))) {
                if (pl.sumOf { it.size } >= MIN_INK) { next.add(Cand(Group(f, pl))); debug?.invoke("$us cand ${bx(boxOf(pl))} ink ${pl.sumOf { it.size }}") }
            }
            cands = next
        } else cands = ArrayList()
        pending.addLast(Rec(us, argb, score, scoreAll))
        while (pending.size > lagN) settle(pending.removeFirst(), false)
        held.removeAll { us - it.endUs > bridgeUs }
        return drain()
    }

    fun finish(us: Long): List<Line> {
        for (t in ArrayList(tracks)) { t.endUs = if (t.lost > 0) t.lostAt else us; held.add(t) }
        tracks.clear()
        while (pending.isNotEmpty()) settle(pending.removeFirst(), false)
        curEnd = us
        settle(null, true)
        return drain()
    }

    /**
     * A frame whose lines are now known: the lines on screen in it (begun at or before it, not ended), those that
     * faded in left out — a credit beside a subtitle neither cuts it nor makes a picture. Another set than the
     * last frame's ends a stretch there and begins the next.
     */
    private fun settle(r: Rec?, last: Boolean) {
        val on = if (r == null) emptyList() else known.filter { t -> t.startUs <= r.us && (t in tracks || r.us < t.endUs) }
        // lines that came at once decide; a time with only lines that did not (credits fading in and out, letters
        // regrouped, a line left alone when the other of its subtitle went) is one stretch however they change —
        // 3.0.25: unless none of them may make a picture ([Track.shown]): shapes of the scene only, no stretch
        val set = on.filter { !it.fade }.ifEmpty { if (on.none { it.shown }) emptyList() else listOf(fadedMark) }
        val c = cur
        if (c != null && (last || !sameSet(c.set, set))) {
            c.endUs = r?.us ?: curEnd
            ship(c); cur = null
        }
        if (r == null) { flushOut(true); return }
        curEnd = r.us
        if (set.isNotEmpty()) {
            val now = cur
            val sc = if (set.any { !it.fade }) r.score else r.all
            if (now == null) cur = Seg(r.us, r.us, set, r.argb, sc)
            else if (sc > now.score) { now.argb = r.argb; now.score = sc }
        }
        known.removeAll { t -> t !in tracks && t.endUs < r.us - bridgeUs && held.none { it === t } }
        flushOut(false)
    }
    private var curEnd = 0L

    private fun sameSet(a: List<Track>, b: List<Track>) = a.size == b.size && a.all { x -> b.any { it === x } }

    /**
     * A stretch done: the same lines again after a gap shorter than the bridge (a flash, letters lost a moment)
     * make one stretch with the one before; a stretch of a frame or two whose lines are all in the one before or
     * after (the second line of a subtitle a frame late) joins it.
     */
    private fun ship(s: Seg) {
        // 3.0.25: a moment with only lines that did not come at once (a shape of the scene there already, left
        // when a subtitle went) is no picture: 2 to 10 frames of the scene between two subtitles of Lucky Star
        if (s.set.size == 1 && s.set[0] === fadedMark && s.endUs - s.startUs < BG_MIN_US) return
        val prev = outbox.lastOrNull()
        if (prev != null && sameSet(prev.set, s.set) && s.startUs - prev.endUs <= bridgeUs) {
            prev.endUs = s.endUs
            if (s.score > prev.score) { prev.argb = s.argb; prev.score = s.score }
            return
        }
        if (prev != null && prev.endUs == s.startUs) {
            if (s.endUs - s.startUs < SNAP_US && s.set.all { x -> prev.set.any { it === x } }) { prev.endUs = s.endUs; return }
            if (prev.endUs - prev.startUs < SNAP_US && prev.set.all { x -> s.set.any { it === x } }) {
                outbox.removeAt(outbox.size - 1); s.startUs = prev.startUs
            }
        }
        outbox.add(s)
    }

    /** Stretches that can no longer join the next come out. */
    private fun flushOut(all: Boolean) {
        val keep = if (all) 0 else 1
        while (outbox.size > keep) {
            val s = outbox.removeAt(0)
            val real = s.set.filter { it !== fadedMark }
            val box = if (real.isEmpty()) intArrayOf(0, 0, w - 1, h - 1) else
                intArrayOf(real.minOf { it.anchor.box[0] }, real.minOf { it.anchor.box[1] }, real.maxOf { it.anchor.box[2] }, real.maxOf { it.anchor.box[3] })
            out.add(Line(s.startUs, maxOf(s.endUs, s.startUs + 1), s.argb, s.score, box))
        }
    }

    private fun drain(): List<Line> { val r = out.sortedBy { it.startUs }; out.clear(); return r }

    private fun begin(c: Cand, now: Frame) {
        val anchor = if (c.kept.ink >= MIN_INK) c.kept else c.first
        val start = c.first.f.us
        // letters most of which an open line already holds are part of it, not a line of their own (3.0.23 made
        // «حدث؟» a line beside «ماذا حدث؟»); two waiting lines that held the same letters: the first is the line
        if (tracks.any { t -> onGroup(anchor, t.anchor) * 2 >= anchor.ink }) return
        // a line whose letters lie under this one's ends where it begins: a new line in place of it, or added to it
        for (p in anchor.patches) for (i in p) scratch[i] = true
        for (t in ArrayList(tracks)) {
            if (t.born == pushes) continue
            var under = 0
            for (p in t.anchor.patches) for (i in p) if (scratch[i]) under++
            if (under * 2 >= t.anchor.ink) {
                tracks.remove(t)
                // one that began less than a line's confirmation before it was the same letters read another way
                // (the place they were in changed while both waited): no line of its own
                if (start - t.startUs >= confirmN * frameUs - frameUs / 2) { t.endUs = start; held.add(t); learn(t) }
                debug?.invoke("${now.us} closed ${t.startUs} by new ${start} under $under of ${t.anchor.ink}")
            }
        }
        for (p in anchor.patches) for (i in p) scratch[i] = false
        // the same letters back within the bridge: the line that left, again
        val back = held.lastOrNull { start - it.endUs in 0..bridgeUs && sameGroup(it.anchor, anchor) }
        if (back != null) { held.remove(back); back.lost = 0; back.endUs = now.us; back.last = now; back.born = pushes; tracks.add(back); return }
        val t = Track(anchor, start, now).also { it.endUs = now.us; it.best = c.first.f; it.bestScore = anchor.ink; it.born = pushes }
        t.ramp = rampOf(anchor, start)
        // letters inside the box of a line on screen are that line's, grouped anew (after a scene cut «هنا» of
        // «هناك» and «مباشر ع» of «المباشر على» came out as lines of their own), not a line that came
        val kind = fadedIn(t.ramp)
        // letters there already are what they were: those of a credit that faded in, regrouped, are a credit
        t.faded = kind == 2 || (kind == 1 && (tracks + held).any { o -> o !== t && o.faded && onGroup(anchor, o.anchor) * 2 >= anchor.ink })
        t.kind = kind
        t.inner = tracks.any { o -> o !== t && !o.fade && inside(anchor.box, o.anchor.box) }
        // 3.0.25: one away from the subtitles' alignment (judged alone and with the new letters on its row: off only
        // when both are) is no subtitle line: it does not cut one (a hand and a striped sleeve moving above «أنا
        // آكلها حسب الطبقات…» of a Lucky Star episode cut it in nine)
        val tall = tallOf(anchor)
        t.off = !t.inner && offAxis(anchor.box, tall) && offAxis(rowOf(anchor), tall)
        // alone it makes a picture when on the alignment; off it, only a line that came at once with letters of
        // the subtitles' size (a part of one whose rest the scene hid) — a shape of the scene there already, or a
        // credit fading in at the side, does not
        t.shown = !t.off || (kind == 0 && textSized(tall))
        t.fade = t.faded || kind == 1 || t.inner || t.off
        debug?.invoke("${now.us} begin $start ink ${anchor.ink} box ${bx(anchor.box)} fade ${t.fade} off ${t.off}${if (t.shown) "" else "H"} ramp " + t.ramp.joinToString(" ") { "%.2f".format(it) })
        tracks.add(t); known.add(t)
    }

    private val ringAt = BooleanArray(w * h)
    private var nowBoxes: List<IntArray>? = null   // this frame's lines of letters no open line holds (lazily): box, tall, r, g, b
    private var nowFree: List<IntArray> = emptyList()
    private var nowArgb = IntArray(0)
    private var nowMask: IntArray? = null

    /**
     * The row [g] lies in: it and every line of this frame's letters no open line holds on its rows (half of the
     * lower one's height or more), of its colour and font size, joined — the words of a new line the scene parted,
     * judged as the line they are; a line on screen is not joined (a shape of the scene beside it is judged alone),
     * nor a shape of another colour or size.
     */
    private fun rowOf(g: Group): IntArray {
        val b = g.box
        val r = b.copyOf()
        val boxes = nowBoxes ?: (if (nowMask == null) emptyList() else groupsOf(nowFree, nowArgb, nowMask).map { t ->
            intArrayOf(t.box[0], t.box[1], t.box[2], t.box[3], t.th, t.r, t.g, t.b) }).also { nowBoxes = it }
        val tall = tallOf(g)
        var cr = 0L; var cg = 0L; var cb = 0L; var cn = 0
        for (p in g.patches) for (i in p) { val c = g.f.argb[i]; cr += (c shr 16) and 255; cg += (c shr 8) and 255; cb += c and 255; cn++ }
        cn = maxOf(1, cn)
        for (o in boxes) {
            val rows = minOf(b[3], o[3]) - maxOf(b[1], o[1]) + 1
            if (rows * 2 < minOf(b[3] - b[1], o[3] - o[1]) + 1) continue
            if (maxOf(tall, o[4]) * 2 > minOf(tall, o[4]) * 3) continue
            if (Math.abs(o[5] - (cr / cn).toInt()) + Math.abs(o[6] - (cg / cn).toInt()) + Math.abs(o[7] - (cb / cn).toInt()) > LINE_COLOUR) continue
            r[0] = minOf(r[0], o[0]); r[2] = maxOf(r[2], o[2])
        }
        return r
    }

    /** Box [a] within box [b] (2 px of slack). */
    private fun inside(a: IntArray, b: IntArray) = a[0] >= b[0] - 2 && a[2] <= b[2] + 2 && a[1] >= b[1] - 2 && a[3] <= b[3] + 2

    /**
     * How a line's letters came in: their contrast (their mean luminance minus that of a ring 1 to 2 px around
     * them) in each frame kept before [start], as a share of their contrast at [start], oldest first; and last,
     * how far the luminance of their inner pixels moved over the 3 frames before [start] (the most, mean, 0–255).
     */
    private fun rampOf(a: Group, start: Long): FloatArray {
        val k = lumUs.indexOf(start)
        if (k < 1) return FloatArray(0)
        for (p in a.patches) for (i in p) scratch[i] = true
        val ring = ArrayList<Int>()
        for (p in a.patches) for (i in p) {
            val x = i % w; val y = i / w
            for (dy in -2..2) for (dx in -2..2) {
                val xx = x + dx; val yy = y + dy
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                val j = yy * w + xx
                if (!scratch[j] && !ringAt[j]) { ringAt[j] = true; ring.add(j) }
            }
        }
        for (p in a.patches) for (i in p) scratch[i] = false
        for (j in ring) ringAt[j] = false
        fun con(l: ByteArray): Float {
            var a1 = 0L; var n1 = 0; var a2 = 0L
            for (p in a.patches) for (i in p) { a1 += l[i].toInt() and 255; n1++ }
            for (j in ring) a2 += l[j].toInt() and 255
            return a1.toFloat() / maxOf(1, n1) - a2.toFloat() / maxOf(1, ring.size)
        }
        val now = lumRing.elementAt(k)
        val c0 = con(now)
        if (c0 < 1f) return FloatArray(0)
        // the letters' inner pixels (all four neighbours letters too): their own luminance, whatever is around
        for (p in a.patches) for (i in p) scratch[i] = true
        val core = ArrayList<Int>()
        for (p in a.patches) for (i in p) { val x = i % w; val y = i / w
            if (x > 0 && x < w - 1 && y > 0 && y < h - 1 && scratch[i - 1] && scratch[i + 1] && scratch[i - w] && scratch[i + w]) core.add(i) }
        for (p in a.patches) for (i in p) scratch[i] = false
        var moved = 0f
        for (j in 1..minOf(3, k)) {
            val before = lumRing.elementAt(k - j)
            var m = 0L
            for (i in core) m += Math.abs((now[i].toInt() and 255) - (before[i].toInt() and 255))
            moved = maxOf(moved, if (core.isEmpty()) 255f else m.toFloat() / core.size)
        }
        return FloatArray(k + 1) { if (it < k) con(lumRing.elementAt(it)) / c0 else moved }
    }

    /**
     * Did not come at once (0: it did; 1: its letters were there already; 2: it faded in):
     * - it faded in: just before it began its contrast was rising, from under half of its own to near all of
     *   it, part-way for [RAMP_MIN_US] or more (a credit fades in over a third of a second; a subtitle comes at
     *   once, or over a fansub's 100 ms fade) — a contrast that stays part-way is another line's letters there;
     * - or its letters were there already, the same pixels whatever the scene did around them (words of a line
     *   on screen, grouped anew after a scene cut: «سكين في» of «أنا طبيب هناك طعنة سكين في بطنها») — another
     *   line in the same place («أنت مسرعة !» where «تورو، فالنأكل» was) is not the same pixels.
     */
    private fun fadedIn(r: FloatArray): Int {
        if (r.size < 2) return 0
        val moved = r[r.size - 1]
        val c = r.copyOf(r.size - 1)
        // the rise just before it began
        var i = c.size - 1
        while (i > 0 && c[i - 1] <= c[i] + 0.05f) i--
        var part = 0
        for (j in i until c.size) if (c[j] >= 0.15f && c[j] <= 0.95f) part++
        if (c[c.size - 1] - c[i] >= 0.5f && part * frameUs >= RAMP_MIN_US) return 2
        // 3.0.25: there already means seen as letters already — their outline around them just before. White
        // letters coming at once over a white wall move its pixels little («أعتقد أن الجزء النحيف هو الرأس هنا»
        // moved 14 of 255) but had no contrast at all before
        return if (moved <= 15f && c[c.size - 1] >= 0.6f) 1 else 0
    }

    private fun boxOf(ps: List<IntArray>): IntArray {
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (p in ps) for (i in p) { val x = i % w; val y = i / w; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
        return intArrayOf(x0, y0, x1, y1)
    }

    /**
     * A patch drawn in colours [col] (pixels at its own place) that frame [b] shows in place (±1 px) and in
     * colour, 80 % of its pixels: on [b]'s letters ([mask], by default [b]'s) in [bCol] (by default [b]'s).
     */
    private fun on(p: IntArray, col: IntArray, b: Frame, bCol: IntArray = b.argb): Boolean {
        var best = 0
        for (dy in -1..1) for (dx in -1..1) {
            var hit = 0
            for (i in p) {
                val x = i % w + dx; val y = i / w + dy
                if (x < 0 || x >= w || y < 0 || y >= h) continue
                val j = y * w + x
                if (b.mask[j] != -1 && same(col[i], bCol[j])) hit++
            }
            if (hit > best) best = hit
        }
        return best * 10 >= p.size * 8
    }

    /** Whether half of [p]'s pixels or more lie on (±1 px) the pixels marked in [scratch]. */
    private fun covered(p: IntArray): Boolean {
        var on = 0
        for (i in p) { val x = i % w; val y = i / w
            if (scratch[i] || (x > 0 && scratch[i - 1]) || (x < w - 1 && scratch[i + 1]) || (y > 0 && scratch[i - w]) || (y < h - 1 && scratch[i + w])) on++ }
        return on * 2 >= p.size
    }

    /** Ink of [a]'s letters that lie on pixels marked in [marks] (±1 px) in frame [b]'s colour. */
    private fun onMarked(a: Group, marks: BooleanArray, b: Frame): Int {
        var ink = 0
        for (p in a.patches) {
            var best = 0
            for (dy in -1..1) for (dx in -1..1) {
                var hit = 0
                for (i in p) {
                    val x = i % w + dx; val y = i / w + dy
                    if (x < 0 || x >= w || y < 0 || y >= h) continue
                    val j = y * w + x
                    if (marks[j] && same(a.f.argb[i], b.argb[j])) hit++
                }
                if (hit > best) best = hit
            }
            if (best * 10 >= p.size * 8) ink += p.size
        }
        return ink
    }

    /** The places of this frame its letters lie on ([placeAt] filled). */
    private fun placesUnder(a: Group, places: List<List<IntArray>>): List<Int> {
        if (places.isEmpty()) return emptyList()
        val hits = IntArray(places.size)
        for (p in a.patches) for (i in p) { val k = placeAt[i]; if (k >= 0) hits[k]++ }
        return places.indices.filter { hits[it] >= 4 }
    }

    /**
     * Places on the screen: lines of text of one colour less than a line's height apart (the lines of one
     * subtitle, a name under its title) are one place; a credit a column away, or a sign, is another.
     */
    private fun placesOf(lines: List<Txt>): List<List<IntArray>> {
        val n = lines.size
        val parent = IntArray(n) { it }
        fun root(x: Int): Int { var r = x; while (parent[r] != r) r = parent[r]; return r }
        for (i in 0 until n) for (j in i + 1 until n) {
            val a = lines[i]; val b = lines[j]
            val m = minOf(a.box[3] - a.box[1], b.box[3] - b.box[1]) + 1
            val near = a.box[2] + m >= b.box[0] && b.box[2] + m >= a.box[0] && a.box[3] + m >= b.box[1] && b.box[3] + m >= a.box[1]
            // the lines of one subtitle: one font (tall letters within half of each other) and one alignment
            // (centred, or flush right or left) — a shirt's light patches above «اذا هذه هي تورو ؟» are neither
            val tMax = maxOf(a.th, b.th); val tMin = minOf(a.th, b.th)
            val wMax = maxOf(a.box[2] - a.box[0], b.box[2] - b.box[0])
            val aligned = Math.abs(a.box[0] + a.box[2] - b.box[0] - b.box[2]) <= wMax / 2 ||
                Math.abs(a.box[2] - b.box[2]) <= tMax || Math.abs(a.box[0] - b.box[0]) <= tMax
            // 3.0.25: or words of one line, on the same rows, a few letters apart: where the scene behind hides
            // some of its letters a line falls into pieces («بعدها ..حسناً ، بعدها آكل…» in two, 56 px apart)
            val rows = minOf(a.box[3], b.box[3]) - maxOf(a.box[1], b.box[1]) + 1
            val gap = maxOf(a.box[0], b.box[0]) - minOf(a.box[2], b.box[2])
            val sameRow = rows * 2 >= minOf(a.box[3] - a.box[1], b.box[3] - b.box[1]) + 1 && gap <= 4 * tMax
            if ((near && aligned || sameRow) && a.boxed == b.boxed && tMax * 2 <= tMin * 3 &&
                Math.abs(a.r - b.r) + Math.abs(a.g - b.g) + Math.abs(a.b - b.b) <= LINE_COLOUR) parent[root(i)] = root(j)
        }
        return (0 until n).groupBy { root(it) }.values.map { ks -> ks.flatMap { lines[it].patches } }
    }

    /** The same letters on both, nothing much else: each keeps most of the other's. */
    private fun sameGroup(a: Group, b: Group): Boolean =
        onGroup(a, b) * 10 >= a.ink * SAME10 && onGroup(b, a) * 10 >= b.ink * SAME10

    /** Ink of [a]'s letters that lie on [b]'s own letters (±1 px) in [b]'s colour — not on other letters of its frame. */
    private fun onGroup(a: Group, b: Group): Int {
        for (p in b.patches) for (i in p) scratch[i] = true
        var ink = 0
        for (p in a.patches) {
            var best = 0
            for (dy in -1..1) for (dx in -1..1) {
                var hit = 0
                for (i in p) {
                    val x = i % w + dx; val y = i / w + dy
                    if (x < 0 || x >= w || y < 0 || y >= h) continue
                    val j = y * w + x
                    if (scratch[j] && same(a.f.argb[i], b.f.argb[j])) hit++
                }
                if (hit > best) best = hit
            }
            if (best * 10 >= p.size * 8) ink += p.size
        }
        for (p in b.patches) for (i in p) scratch[i] = false
        return ink
    }

    private fun same(p: Int, q: Int): Boolean =
        Math.abs(((p shr 16) and 255) - ((q shr 16) and 255)) + Math.abs(((p shr 8) and 255) - ((q shr 8) and 255)) +
            Math.abs((p and 255) - (q and 255)) <= SAME_COLOUR

    /** The patches this tracker takes for letters of lines of text in one frame (for checks and tests). */
    fun subtitlePatches(argb: IntArray, mask: IntArray): List<IntArray> = groupsOf(components(mask).filter { stroke(it) }, argb).flatMap { it.patches }

    /** The places of one frame as boxes x0, y0, x1, y1 (for checks). */
    fun placeBoxes(argb: IntArray, mask: IntArray): List<IntArray> = placesOf(groupsOf(components(mask).filter { stroke(it) }, argb, mask)).map { boxOf(it) }

    /**
     * A letter is drawn with a pen: thin strokes, thick only where strokes meet (the joint of «عم»), and then
     * long for its thickness. A collar, a desk or a chair back the letters view took for one is a solid
     * shape: thick, and about as long as it is thick.
     */
    private fun stroke(p: IntArray): Boolean {
        val d = depth(p)
        return d <= maxOf(5, h / 36) || (d <= maxOf(8, h / 21) && p.size >= 9 * d * d)
    }

    /** How many 4-neighbour erosions a patch takes to vanish: half its thickest stroke. */
    private fun depth(p: IntArray): Int {
        var x0 = w; var y0 = h; var x1 = 0; var y1 = 0
        for (i in p) { val x = i % w; val y = i / w; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
        val bw = x1 - x0 + 3; val bh = y1 - y0 + 3
        val d = IntArray(bw * bh)
        for (i in p) d[(i / w - y0 + 1) * bw + (i % w - x0 + 1)] = 1 shl 20
        for (y in 1 until bh - 1) for (x in 1 until bw - 1) { val k = y * bw + x; if (d[k] != 0) d[k] = minOf(d[k], d[k - 1] + 1, d[k - bw] + 1) }
        var m = 0
        for (y in bh - 2 downTo 1) for (x in bw - 2 downTo 1) { val k = y * bw + x; if (d[k] != 0) { d[k] = minOf(d[k], d[k + 1] + 1, d[k + bw] + 1); if (d[k] > m) m = d[k] } }
        return m
    }

    private fun components(mask: IntArray): List<IntArray> {
        val seen = BooleanArray(w * h)
        val list = ArrayList<IntArray>()
        val stack = IntArray(w * h)
        val buf = IntArray(w * h)
        for (s in 0 until w * h) {
            if (seen[s] || mask[s] == -1) continue
            var sp = 0; var n = 0
            stack[sp++] = s; seen[s] = true
            while (sp > 0) {
                val i = stack[--sp]; buf[n++] = i
                val x = i % w; val y = i / w
                if (x > 0 && !seen[i - 1] && mask[i - 1] != -1) { seen[i - 1] = true; stack[sp++] = i - 1 }
                if (x < w - 1 && !seen[i + 1] && mask[i + 1] != -1) { seen[i + 1] = true; stack[sp++] = i + 1 }
                if (y > 0 && !seen[i - w] && mask[i - w] != -1) { seen[i - w] = true; stack[sp++] = i - w }
                if (y < h - 1 && !seen[i + w] && mask[i + w] != -1) { seen[i + w] = true; stack[sp++] = i + w }
            }
            list.add(buf.copyOf(n))
        }
        return list
    }

    /**
     * The lines of text among [all] patches: each grows from its tallest letter sideways to patches less than
     * [GAP10]/10 letter heights away on its row, then takes the dots and marks just above and below it, and
     * keeps the patches of its own colour.
     */
    /** A line of text: its patches, its colour, in a box or not, and the height of its tallest letter. */
    private inner class Txt(val patches: List<IntArray>, val r: Int, val g: Int, val b: Int, val boxed: Boolean, val th: Int) { val box = boxOf(patches) }

    /**
     * A line in a box: what lies 2 to 4 pixels outside its letters (its outline and beyond, letters aside) is
     * all but black. A line in a box and one over the scene are not one subtitle (a live-action series puts
     * its subtitle in a black box under the credits: «ماذا حدث؟» under «Hakan Savran» was cut in two).
     */
    private fun boxed(ps: List<IntArray>, argb: IntArray, mask: IntArray): Boolean {
        val b = boxOf(ps)
        val x0 = maxOf(0, b[0] - 4); val y0 = maxOf(0, b[1] - 4); val x1 = minOf(w - 1, b[2] + 4); val y1 = minOf(h - 1, b[3] + 4)
        val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
        val d = IntArray(bw * bh) { 99 }
        for (p in ps) for (i in p) d[(i / w - y0) * bw + (i % w - x0)] = 0
        for (y in 0 until bh) for (x in 0 until bw) { val k = y * bw + x; var v = d[k]
            if (x > 0) v = minOf(v, d[k - 1] + 1); if (y > 0) v = minOf(v, d[k - bw] + 1)
            if (x > 0 && y > 0) v = minOf(v, d[k - bw - 1] + 1); if (x < bw - 1 && y > 0) v = minOf(v, d[k - bw + 1] + 1); d[k] = v }
        for (y in bh - 1 downTo 0) for (x in bw - 1 downTo 0) { val k = y * bw + x; var v = d[k]
            if (x < bw - 1) v = minOf(v, d[k + 1] + 1); if (y < bh - 1) v = minOf(v, d[k + bw] + 1)
            if (x < bw - 1 && y < bh - 1) v = minOf(v, d[k + bw + 1] + 1); if (x > 0 && y < bh - 1) v = minOf(v, d[k + bw - 1] + 1); d[k] = v }
        var n = 0; var dark = 0
        for (y in 0 until bh) for (x in 0 until bw) {
            val v = d[y * bw + x]; if (v < 2 || v > 4) continue
            val i = (y + y0) * w + x + x0; if (mask[i] != -1) continue
            val c = argb[i]; n++
            if (((c shr 16) and 255) * 3 + ((c shr 8) and 255) * 6 + (c and 255) < 300) dark++
        }
        return n > 0 && dark * 100 >= n * 95
    }

    private fun groupsOf(all: List<IntArray>, argb: IntArray, mask: IntArray? = null): List<Txt> {
        if (all.isEmpty()) return emptyList()
        class B(val p: IntArray) { var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            init { for (i in p) { val x = i % w; val y = i / w; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y } }
            val hh get() = y1 - y0 + 1; val cy get() = (y0 + y1) / 2 }
        val bs = all.map { B(it) }
        // 3.0.23: each line is measured by its own tallest letter, not by the tallest shapes of the frame: legs
        // walking behind «ناعم جدا» were twice its height, and for three frames no letter of it could start a line
        val heights = bs.map { it.hh }.filter { it >= 6 }.sorted()
        val typ = if (heights.isEmpty()) 6 else heights[heights.size / 2]
        val used = BooleanArray(bs.size)
        val keep = ArrayList<Txt>()
        while (true) {
            // a seed: the tallest letter not yet in a line, at least most of a common letter's height
            var seed = -1
            for ((k, b) in bs.withIndex()) if (!used[k] && b.hh * 10 >= typ * 8 && (seed < 0 || b.hh > bs[seed].hh)) seed = k
            if (seed < 0) break
            val tall = bs[seed].hh.coerceAtLeast(6)
            val row0 = bs[seed].cy - tall * 6 / 10; val row1 = bs[seed].cy + tall * 6 / 10
            var l = bs[seed].x0; var r = bs[seed].x1
            val line = arrayListOf(seed); used[seed] = true
            var grew = true
            while (grew) {
                grew = false
                for ((k, b) in bs.withIndex()) {
                    if (used[k] || b.cy < row0 || b.cy > row1) continue
                    if (b.x1 >= l - tall * GAP10 / 10 && b.x0 <= r + tall * GAP10 / 10) { used[k] = true; line.add(k); l = minOf(l, b.x0); r = maxOf(r, b.x1); grew = true }
                }
            }
            // dots, hamzas and marks just above or below the line, within its width
            for ((k, b) in bs.withIndex()) {
                if (used[k]) continue
                if (b.x1 >= l && b.x0 <= r && b.y1 >= row0 - tall * 7 / 10 && b.y0 <= row1 + tall * 7 / 10 && b.hh * 10 < tall * 6) { used[k] = true; line.add(k) }
            }
            // a line of letters: two patches at least («نعم» is a word and its dot), or one long enough, or one
            // as wide as half its height: «لا», «لم», «كل», «هل» are one patch each (3.0.23: «لا» of a live-action
            // series was lost); a desk leg or a pole is a bar. What the scene still lends, its reading leaves out
            val width = r - l + 1
            if (line.size < 2 && width < tall * 2 && width * 2 < bs[seed].hh) continue
            // one line of letters has one colour: what differs much from the line's own is the scene
            val cols = line.map { k -> val p = bs[k].p; var r = 0L; var g = 0L; var b = 0L
                for (i in p) { r += (argb[i] shr 16) and 255; g += (argb[i] shr 8) and 255; b += argb[i] and 255 }
                intArrayOf((r / p.size).toInt(), (g / p.size).toInt(), (b / p.size).toInt(), p.size) }
            fun med(c: Int): Int { val sorted = cols.sortedBy { it[c] }; val half = cols.sumOf { it[3] } / 2; var acc = 0
                for (x in sorted) { acc += x[3]; if (acc >= half) return x[c] }; return sorted.last()[c] }
            val mr = med(0); val mg = med(1); val mb = med(2)
            val ofColour = line.indices.filter { j -> Math.abs(cols[j][0] - mr) + Math.abs(cols[j][1] - mg) + Math.abs(cols[j][2] - mb) <= LINE_COLOUR }
            // 3.0.23: those of another colour may be a line of their own: «ناعم جدا» on a stone wall was grown into
            // the stones' line, left out of it for its colour, and lost
            for ((j, k) in line.withIndex()) if (k != seed && j !in ofColour) used[k] = false
            val group = ofColour.map { bs[line[it]].p }
            if (group.isNotEmpty()) keep.add(Txt(group, mr, mg, mb, mask != null && boxed(group, argb, mask), bs[seed].hh))
        }
        return keep
    }

    companion object {
        const val MIN_INK = 150
        const val AXIS_MIN_US = 600_000L  // a line that stayed this long tells the subtitles' alignment...
        const val AXIS_MIN = 6            // ...known from this many of them...
        const val AXIS_KEEP = 100         // ...among the last this many
        const val KEEP10 = 6       // a line goes on while 60 % of its letters stay
        const val SAME10 = 8       // two frames of one beginning line share 80 % of their letters
        const val RAMP_US = 600_000L      // how far back a line's coming in is looked at
        const val RAMP_MIN_US = 150_000L  // part-way there this long before it began: it faded in
        const val SNAP_US = 100_000L      // a stretch shorter than this joins the one beside it that holds its lines
        const val BG_MIN_US = 300_000L    // a stretch of lines that did not come at once, shorter than this, is none
        const val CONFIRM = 3      // frames of the same letters that begin a line, at least...
        const val CONFIRM_US = 200_000L // ...and 200 ms of them (5 frames at 24 fps, 12 at 60): text that scrolls (an advert) or a
                                        // shape of a moving scene never stays that long; no subtitle is shorter
        const val END_RUN = 2      // frames without them that end it, at least...
        const val END_US = 80_000L // ...and 80 ms of them (5 frames at 60 fps); it still ends at the first of them
        const val SAME_COLOUR = 60
        const val GAP10 = 13       // letters of one line are less than 1.3 letter heights apart
        const val LINE_COLOUR = 90 // a patch this far (r+g+b) from its line's colour is the scene's
    }
}
