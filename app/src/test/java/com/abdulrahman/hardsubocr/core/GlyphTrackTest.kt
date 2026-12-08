package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.0.16: the letters engine on drawn frames (the video bench, bench/video, does it on encoded clips). */
class GlyphTrackTest {
    private val w = 640
    private val h = 108

    /** A frame: a mid-grey scene with light boxes in dark frames moving by [k], and outlined "letters". */
    private fun frame(k: Int, vararg lines: Pair<Int, List<Int>>): IntArray {
        val px = IntArray(w * h) { 0xFF8A8A8A.toInt() }
        fun box(x0: Int, y0: Int, x1: Int, y1: Int, c: Int) { for (y in maxOf(0, y0) until minOf(h, y1)) for (x in maxOf(0, x0) until minOf(w, x1)) px[y * w + x] = c }
        // the scene: three light bars in dark frames sliding right, 6 px a frame
        for (b in 0 until 3) {
            val x = (k * 6 + b * 90) % (w + 60) - 30
            box(x - 3, 20, x + 23, 70, 0xFF101010.toInt()); box(x, 23, x + 20, 67, 0xFFE8E8E8.toInt())
        }
        // letters: pink fill, very dark outline, on row [y]
        for ((y, xs) in lines) for (x in xs) {
            box(x - 3, y - 3, x + 11, y + 27, 0xFF23120D.toInt())
            box(x, y, x + 8, y + 24, 0xFFE2CAC5.toInt())
            box(x + 2, y + 27, x + 6, y + 31, 0xFF23120D.toInt()) // a dot under, outlined
        }
        return px
    }

    private fun run(frames: Int, at: (Int) -> List<Pair<Int, List<Int>>>): List<GlyphTrack.Line> {
        val t = GlyphTrack(w, h)
        val out = ArrayList<GlyphTrack.Line>()
        for (k in 0 until frames) out += t.push(k * 41_708L, frame(k, *at(k).toTypedArray()))
        out += t.finish()
        return out.sortedBy { it.first }
    }

    private val word = listOf(260, 280, 300, 320, 340)
    private val other = listOf(250, 290, 330, 370)

    @Test
    fun a_line_over_a_moving_scene_is_one_line_to_the_frame() {
        val lines = run(80) { k -> if (k in 10..60) listOf(70 to word) else emptyList() }
        assertEquals(1, lines.size)
        assertEquals(10, lines[0].first); assertEquals(60, lines[0].last)
        assertFalse(lines[0].overlapped)
    }

    @Test
    fun a_line_replaced_in_place_is_cut_on_its_frame() {
        val lines = run(80) { k -> when (k) { in 10..39 -> listOf(70 to word); in 40..70 -> listOf(70 to other); else -> emptyList() } }
        assertEquals(2, lines.size)
        assertEquals(10, lines[0].first); assertEquals(39, lines[0].last)
        assertEquals(40, lines[1].first); assertEquals(70, lines[1].last)
    }

    @Test
    fun a_line_added_above_is_a_line_of_its_own() {
        val lines = run(90) { k ->
            listOfNotNull(if (k in 10..50) 70 to word else null, if (k in 35..80) 30 to other else null)
        }
        assertEquals(2, lines.size)
        assertEquals(10, lines[0].first); assertEquals(50, lines[0].last)
        assertEquals(35, lines[1].first); assertEquals(80, lines[1].last)
        assertTrue(lines[0].overlapped && lines[1].overlapped)
    }

    @Test
    fun the_same_line_shown_twice_with_frames_between_is_two_lines() {
        val lines = run(80) { k -> if (k in 10..30 || k in 33..60) listOf(70 to word) else emptyList() }
        assertEquals(2, lines.size)
        assertEquals(30, lines[0].last); assertEquals(33, lines[1].first)
    }

    @Test
    fun the_moving_scene_alone_is_no_line() {
        assertEquals(0, run(60) { emptyList() }.size)
    }
}
