package com.abdulrahman.hardsubocr.core

/**
 * 3.0.26: the editor's operations on a subtitle, as pure functions over its cues (the editor keeps the
 * list and its undo history). Times are in ms; a cue never ends before it starts.
 */
object SubEdit {
    /** A cue and the one after it as one: their times from the first's start to the second's end, the text of both. */
    fun mergeNext(list: List<SubEntry>, i: Int): List<SubEntry> {
        if (i !in 0 until list.size - 1) return list
        val a = list[i]
        val b = list[i + 1]
        val text = when {
            a.text.isBlank() -> b.text
            b.text.isBlank() || a.text.trim() == b.text.trim() -> a.text
            else -> a.text.trimEnd() + "\n" + b.text.trimStart()
        }
        return list.toMutableList().apply {
            this[i] = SubEntry(a.startMs, maxOf(a.endMs, b.endMs), text)
            removeAt(i + 1)
        }
    }

    /**
     * A cue as two: at [at] in its text if given (the cursor), else at its middle line break, else at the
     * space nearest the middle. Its time is shared in proportion to the letters of each part.
     */
    fun split(list: List<SubEntry>, i: Int, at: Int? = null): List<SubEntry> {
        if (i !in list.indices) return list
        val e = list[i]
        val t = e.text
        val cut = splitPoint(t, at) ?: return list
        val first = t.substring(0, cut).trim()
        val second = t.substring(cut).trim()
        if (first.isEmpty() || second.isEmpty()) return list
        val dur = e.endMs - e.startMs
        val mid = e.startMs + dur * first.length / (first.length + second.length)
        return list.toMutableList().apply {
            this[i] = SubEntry(e.startMs, mid, first)
            add(i + 1, SubEntry(mid, e.endMs, second))
        }
    }

    internal fun splitPoint(t: String, at: Int?): Int? {
        if (at != null && at in 1 until t.length) return at
        val breaks = t.indices.filter { t[it] == '\n' }
        if (breaks.isNotEmpty()) return breaks[(breaks.size - 1) / 2]
        val spaces = t.indices.filter { t[it] == ' ' }
        if (spaces.isEmpty()) return null
        return spaces.minByOrNull { kotlin.math.abs(it - t.length / 2) }
    }

    /** A new empty cue after [i]: from its end, 1.5 s or up to the next cue. */
    fun insertAfter(list: List<SubEntry>, i: Int): List<SubEntry> {
        val start = if (i in list.indices) list[i].endMs else 0L
        val next = list.getOrNull(i + 1)?.startMs
        val end = if (next != null && next - start >= 300) minOf(start + 1500, next) else start + 1500
        return list.toMutableList().apply { add(if (i in list.indices) i + 1 else 0, SubEntry(start, end, "")) }
    }

    fun delete(list: List<SubEntry>, i: Int): List<SubEntry> =
        if (i in list.indices) list.toMutableList().apply { removeAt(i) } else list

    /** New times for [i], kept in order (the end not before the start, nothing below zero). */
    fun retime(list: List<SubEntry>, i: Int, startMs: Long, endMs: Long): List<SubEntry> {
        if (i !in list.indices) return list
        val s = startMs.coerceAtLeast(0)
        val e = endMs.coerceAtLeast(s)
        return list.toMutableList().apply { this[i] = this[i].copy(startMs = s, endMs = e) }
    }

    /**
     * 3.0.28: Subtitle Edit's SetCueTimeHelper.SetStart («set start» at the video's place): the start
     * there and the end kept; at or past the end, the end moves along so the line keeps its duration
     * (or [minMs], Subtitle Edit's minimum display time, when it had none).
     */
    fun setStartAt(list: List<SubEntry>, i: Int, startMs: Long, minMs: Long = 1000): List<SubEntry> {
        val e = list.getOrNull(i) ?: return list
        val s = startMs.coerceAtLeast(0)
        if (s < e.endMs) return retime(list, i, s, e.endMs)
        val d = (e.endMs - e.startMs).takeIf { it > 0 } ?: minMs
        return retime(list, i, s, s + d)
    }

    /** SetCueTimeHelper.SetEnd: the end there and the start kept; at or before the start, the start moves back (not below 0). */
    fun setEndAt(list: List<SubEntry>, i: Int, endMs: Long, minMs: Long = 1000): List<SubEntry> {
        val e = list.getOrNull(i) ?: return list
        if (endMs > e.startMs) return retime(list, i, e.startMs, endMs)
        val d = (e.endMs - e.startMs).takeIf { it > 0 } ?: minMs
        return retime(list, i, (endMs - d).coerceAtLeast(0), endMs.coerceAtLeast(0))
    }

    fun retext(list: List<SubEntry>, i: Int, text: String): List<SubEntry> =
        if (i in list.indices) list.toMutableList().apply { this[i] = this[i].copy(text = text) } else list

    /** What a cue may need a look at, against its picture. */
    enum class Flag(val label: String) {
        EMPTY("بلا نص"),
        NOT_ARABIC("بلا حروف عربية"),
        SHORT("أقصر من ثلث ثانية"),
        OVERLAP("يتداخل مع السابق"),
        LONG("أكثر من سطرين")
    }

    fun flags(list: List<SubEntry>, i: Int, arabic: Boolean = true): Set<Flag> {
        val e = list[i]
        val f = HashSet<Flag>()
        val text = e.text.trim()
        if (text.isEmpty()) f.add(Flag.EMPTY)
        else if (arabic && text.count { Rtl.isRtlLetter(it) } < 2) f.add(Flag.NOT_ARABIC)
        if (e.endMs - e.startMs < 334) f.add(Flag.SHORT)
        if (i > 0 && e.startMs < list[i - 1].endMs) f.add(Flag.OVERLAP)
        if (text.lines().count { it.isNotBlank() } > 2) f.add(Flag.LONG)
        return f
    }

    /** The index among [spans] (start, end) that shares the most time with [startMs]..[endMs]; -1 if none does. */
    fun bestOverlap(startMs: Long, endMs: Long, spans: List<Pair<Long, Long>>): Int {
        var best = -1
        var bestLen = 0L
        // spans are sorted by start: look from the first that may overlap
        var lo = 0
        var hi = spans.size
        while (lo < hi) { val mid = (lo + hi) / 2; if (spans[mid].second <= startMs) lo = mid + 1 else hi = mid }
        var k = maxOf(0, lo - 1)
        while (k < spans.size && spans[k].first < maxOf(endMs, startMs + 1)) {
            val len = minOf(endMs, spans[k].second) - maxOf(startMs, spans[k].first)
            if (len > bestLen || (best < 0 && len >= 0 && spans[k].first == startMs)) { bestLen = maxOf(len, 0); best = k }
            k++
        }
        return best
    }
}
