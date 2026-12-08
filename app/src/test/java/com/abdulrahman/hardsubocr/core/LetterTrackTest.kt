package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.0.21: the subtitle followed by its own letters. Synthetic frames only (no picture of a release here): light
 * letter strokes in a dark outline, over scenes that change behind them.
 */
class LetterTrackTest {
    private val w = 640
    private val h = 108
    private val f = 41_708L

    /** A scene: a grey gradient, or bands of another grey, or a scene of light shapes in dark lines. */
    private fun scene(kind: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w; val y = i / w
        val g = when (kind) {
            0 -> 60 + x * 60 / w
            1 -> if ((y / 9) % 2 == 0) 95 else 75
            else -> if ((x / 37 + y / 23) % 2 == 0) 100 else 55
        }
        (0xFF shl 24) or (g shl 16) or (g shl 8) or g
    }

    /** Letters: tall and short strokes of [fill] in a 2-pixel dark outline, starting at [x0], line at [y0]. */
    private fun write(px: IntArray, x0: Int, y0: Int, strokes: List<Int>, fill: Int = 0xFFE8D8D8.toInt()) {
        var x = x0
        for (hgt in strokes) {
            for (y in y0 - hgt - 2 until y0 + 2) for (xx in x - 2 until x + 6) if (y in 0 until h && xx in 0 until w) px[y * w + xx] = 0xFF101010.toInt()
            for (y in y0 - hgt until y0) for (xx in x until x + 4) if (y in 0 until h && xx in 0 until w) px[y * w + xx] = fill
            x += 12
        }
    }

    private val lineA = listOf(30, 14, 30, 14, 14, 30, 14, 22, 30, 14)
    private val lineB = listOf(14, 30, 30, 14, 22, 14, 30, 30)

    private fun frame(kind: Int, text: List<Int>?, x0: Int = 260): IntArray = scene(kind).also { if (text != null) write(it, x0, 90, text) }

    private fun run(frames: List<IntArray>, fu: Long = f): List<LetterTrack.Line> {
        val t = LetterTrack(w, h, 440_000L, fu)
        val out = ArrayList<LetterTrack.Line>()
        for ((n, px) in frames.withIndex()) out += t.push(n * fu, px, ClassicViews.engineLetters(px, w, h))
        out += t.finish(frames.size * fu)
        return out
    }

    /** 3.0.22: the GPU's stage (here its CPU twin) and [ClassicViews.lettersFromRoots] give [ClassicViews.letters]' own mask. */
    @Test
    fun letters_from_the_gpu_stage_are_the_letters() {
        val rnd = java.util.Random(7)
        var compared = 0
        for (k in 0 until 12) {
            val px = when (k % 3) {
                0 -> frame(k % 3, if (k % 2 == 0) lineA else lineB, 120 + k * 17)
                1 -> scene(2).also { write(it, 40, 60, lineA); write(it, 300, 100, lineB, 0xFFF0E060.toInt()) }
                else -> IntArray(w * h) { val g = 30 + rnd.nextInt(200); (0xFF shl 24) or (g shl 16) or ((g * 7 / 8) shl 8) or (g / 2) }
            }
            val want = ClassicViews.engineLetters(px, w, h)
            val got = ClassicViews.lettersFromRoots(ClassicViews.letterRoots(px, w, h), w, h)
            assertEquals("frame $k", want == null, got == null)
            if (want != null) { assertTrue("frame $k", want.contentEquals(got!!)); compared++ }
        }
        assertTrue(compared >= 8)
    }

    @Test
    fun one_line_over_a_scene_cut_is_one_line() {
        // 12 frames over one scene, 12 over another: the same letters
        val frames = List(12) { frame(0, lineA) } + List(12) { frame(2, lineA) }
        val lines = run(frames)
        assertEquals(1, lines.size)
        assertEquals(0L, lines[0].startUs)
        assertEquals(24 * f, lines[0].endUs)
    }

    @Test
    fun another_line_begins_where_the_first_ends() {
        val frames = List(4) { frame(1, null) } + List(10) { frame(0, lineA) } + List(10) { frame(0, lineB, 300) } + List(4) { frame(0, null) }
        val lines = run(frames)
        assertEquals(2, lines.size)
        assertEquals(4 * f, lines[0].startUs); assertEquals(14 * f, lines[0].endUs)
        assertEquals(14 * f, lines[1].startUs); assertEquals(24 * f, lines[1].endUs)
    }

    @Test
    fun letters_shown_for_fewer_frames_than_a_line_needs_are_no_line_and_a_flash_does_not_cut_one() {
        assertTrue(run(List(3) { frame(0, null) } + List(LetterTrack.CONFIRM - 1) { frame(0, lineA) } + List(3) { frame(0, null) }).isEmpty())
        // one white-out frame in the middle of a line: still one line
        val flash = List(8) { frame(0, lineA) } + listOf(IntArray(w * h) { -1 }) + List(8) { frame(0, lineA) }
        assertEquals(1, run(flash).size)
    }

    /**
     * 3.0.25: a live-action series: «أبي» under credits that faded in and out beside it came out in six pieces.
     * Text that fades in is no subtitle's coming: the stretch of «أبي» is one, its picture the whole area.
     */
    @Test
    fun a_credit_fading_in_beside_a_line_does_not_cut_it() {
        val frames = List(40) { n ->
            frame(0, lineA).also { px ->
                if (n in 4 until 30) {
                    val g = if (n < 16) 60 + (n - 4) * 15 else 232
                    write(px, 20, 90, lineB, (0xFF shl 24) or (g shl 16) or (g shl 8) or g)
                }
            }
        }
        val lines = run(frames)
        assertEquals(1, lines.size)
        assertEquals(0L, lines[0].startUs)
        assertEquals(40 * f, lines[0].endUs)
        // the picture is the whole area: the credit beside is in it, nothing blacked out
        assertTrue(lines[0].argb.size == w * h && lines[0].argb[60 * w + 30] != 0xFF000000.toInt())
    }

    /** 3.0.23: an advert scrolling across the bottom (it ended a 60 fps episode) never stays: no line. */
    @Test
    fun scrolling_text_is_no_line() {
        val fu = 16_667L
        val frames = List(60) { n -> frame(0, lineA, 600 - (n / 2) * 8) }
        assertTrue(run(frames, fu).isEmpty())
    }

    /** 3.0.23: a line needs 200 ms of the same letters at any frame rate: 5 frames at 24 fps, 12 at 60. */
    @Test
    fun at_60_fps_a_line_needs_the_same_time_not_the_same_frames() {
        val fu = 16_667L
        assertTrue(run(List(3) { frame(0, null) } + List(6) { frame(0, lineA) } + List(6) { frame(0, null) }, fu).isEmpty())
        val lines = run(List(3) { frame(0, null) } + List(14) { frame(0, lineA) } + List(8) { frame(0, null) }, fu)
        assertEquals(1, lines.size)
        assertEquals(3 * fu, lines[0].startUs)
        assertEquals(17 * fu, lines[0].endUs)
        // at 24 fps 4 frames (167 ms) are no line, 5 are one
        assertTrue(run(List(3) { frame(0, null) } + List(4) { frame(0, lineA) } + List(3) { frame(0, null) }).isEmpty())
        assertEquals(1, run(List(3) { frame(0, null) } + List(5) { frame(0, lineA) } + List(3) { frame(0, null) }).size)
    }

    /**
     * 3.0.25: white letters with a one-pixel grey outline over a white wall (a 720×400 fansub): at 70 the white ran
     * out through the outline into the wall and no letter was seen; a thin line darker than both sides is outline.
     */
    @Test
    fun white_letters_in_a_thin_grey_outline_over_a_white_wall_are_seen() {
        val px = IntArray(w * h) { 0xFFE1E1E1.toInt() }
        var x = 260
        for (hgt in lineA) {
            for (y in 90 - hgt - 1 until 91) for (xx in x - 1 until x + 5) px[y * w + xx] = 0xFF787878.toInt()
            for (y in 90 - hgt until 90) for (xx in x until x + 4) px[y * w + xx] = 0xFFF4F4F4.toInt()
            x += 12
        }
        assertTrue(ClassicViews.letters(px, w, h, byColour = false) == null)
        val m = ClassicViews.engineLetters(px, w, h)!!
        assertTrue(m.count { it != -1 } >= lineA.sum() * 4 * 9 / 10)
    }

    /**
     * 3.0.25: once the subtitles' alignment is known (centred, here), a shape of the scene that comes at once far
     * from it, taller than their letters, neither cuts the line on screen nor makes a picture of its own (a hand
     * and a sleeve moving above «أنا آكلها حسب الطبقات…» of a Lucky Star episode cut it in nine).
     */
    @Test
    fun a_shape_away_from_the_subtitles_alignment_neither_cuts_a_line_nor_makes_a_picture() {
        val shape = listOf(40, 40, 40)
        val learn = (0 until 7).flatMap { k -> List(16) { frame(0, if (k % 2 == 0) lineA else lineB, if (k % 2 == 0) 260 else 272) } + List(4) { frame(0, null) } } +
            List(12) { frame(0, null) }
        val test = List(30) { n -> frame(0, lineA).also { px -> if (n in 10 until 20) write(px, 20, 90, shape) } } +
            List(4) { frame(0, null) } + List(15) { frame(0, null).also { write(it, 20, 90, shape) } } + List(4) { frame(0, null) }
        val lines = run(learn + test)
        assertEquals(8, lines.size)
        val t0 = learn.size * f
        assertEquals(t0, lines[7].startUs)
        assertEquals(t0 + 30 * f, lines[7].endUs)
    }

    /**
     * 3.0.23: «ما..» (small shapes) said beside a larger shape of the scene that stayed on screen: an open line
     * holds only the letters that lie on its own, so the new ones begin a line of their own, on time, and the
     * stretch they are on screen in is one of its own.
     */
    @Test
    fun a_small_line_beside_a_shape_that_stays_begins_on_time() {
        val small = listOf(26, 14, 26)
        val frames = List(30) { n -> frame(0, lineB, 200).also { px -> if (n in 10 until 20) write(px, 330, 90, small) } }
        val lines = run(frames)
        // stretches: the shape alone, the shape and «ما..», the shape alone
        assertEquals(3, lines.size)
        assertEquals(10 * f, lines[1].startUs)
        assertEquals(20 * f, lines[1].endUs)
        assertTrue(lines[1].box[2] >= 330)
    }
}
