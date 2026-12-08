package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Test

class LineChainsTest {
    private fun p(s: Long, e: Long, t: String?, linked: Boolean = true, twin: Boolean = false) = LineChains.Piece(s * 1000, e * 1000, t, linked, twin)

    /** The second report: one line cut in four where a girl walked behind it, one piece misread «؟» as «ن». */
    @Test
    fun a_line_cut_where_the_scene_moved_is_one_line_with_the_reading_most_of_its_time_agrees_on() {
        val q = "لماذا ملابسك وسخه جدا؟"
        val lines = LineChains.lines(
            listOf(
                p(215_048, 215_172, q, linked = false), p(215_173, 215_422, q), p(215_506, 215_703, "لماذا ملابسك وسخه جدان"),
                p(215_715, 217_466, q), p(218_500, 219_000, "شيء آخر", linked = false)
            )
        )
        assertEquals(1, lines.size)
        assertEquals(0, lines[0].from); assertEquals(3, lines[0].to)
        assertEquals(q, lines[0].text)
    }

    @Test
    fun a_piece_read_as_nothing_between_two_of_its_pieces_is_the_line() {
        val lines = LineChains.lines(listOf(p(0, 150, "ماذا ؟", linked = false), p(170, 300, ""), p(310, 500, "ماذا؟")))
        assertEquals(1, lines.size); assertEquals(0, lines[0].from); assertEquals(2, lines[0].to)
        // at the end, with nothing read after it, it is not
        assertEquals(0, LineChains.lines(listOf(p(0, 150, "ماذا ؟", linked = false), p(170, 300, ""))).size)
    }

    /** «ماذا ؟», then «ايه ؟ أهاذا ؟» added above it, then alone: three subtitles, never one. */
    @Test
    fun a_line_added_above_is_another_subtitle() {
        val lines = LineChains.lines(
            listOf(p(680_805, 680_970, "ماذا ؟", linked = false), p(680_989, 681_137, "ماذا ؟"), p(681_138, 681_262, "ايه ؟ أهاذا ؟\nماذا ؟"), p(681_347, 681_596, "ايه ؟ أهاذا ؟"))
        )
        assertEquals(1, lines.size)
        assertEquals(0, lines[0].from); assertEquals(1, lines[0].to)
    }

    @Test
    fun pieces_with_no_proof_between_them_stay_apart() {
        assertEquals(0, LineChains.lines(listOf(p(0, 150, "نعم", linked = false), p(160, 300, "نعم", linked = false))).size)
        // another sentence on the same place is not a misread
        assertEquals(0, LineChains.lines(listOf(p(0, 150, "هل أنت بخير؟", linked = false), p(160, 300, "أنا بخير، شكرًا"))).size)
    }

    /** 3.0.18: short words — one letter is a lot of a three-letter word, and Lens often reads nothing. */
    @Test
    fun a_short_word_read_a_letter_apart_is_still_one_line() {
        val lines = LineChains.lines(listOf(p(0, 150, "أخي", linked = false), p(170, 300, "اخي"), p(310, 500, "أخى"), p(520, 700, "أخي")))
        assertEquals(1, lines.size); assertEquals(0, lines[0].from); assertEquals(3, lines[0].to)
        assertEquals(1, LineChains.lines(listOf(p(0, 150, "ماذا ؟", linked = false), p(170, 300, "ماذ ؟"))).size)
        // two different short words stay apart
        assertEquals(0, LineChains.lines(listOf(p(0, 150, "نعم", linked = false), p(170, 300, "لا"))).size)
        assertEquals(0, LineChains.lines(listOf(p(0, 150, "هذا", linked = false), p(170, 300, "هنا ؟"))).size)
        // a letter read as another: one word only when the pictures show the same letters and nothing beside
        assertEquals(1, LineChains.lines(listOf(p(0, 150, "أخي", linked = false), p(170, 300, "أحي", twin = true))).size)
    }

    /**
     * 3.0.19, the fourth report: «لماذا ملابسك وسخه جدا ؟» cut at a scene cut, its two pictures show the same
     * letters 293 ms apart; what the detector cut out of that hole (blurred frames) read something else or
     * nothing and was linked to neither. The piece after the hole links back over it: one line.
     */
    @Test
    fun a_piece_cut_out_of_the_hole_between_two_pieces_with_the_same_letters_is_the_line() {
        val a = "لماذا ملابسك وسخه جدا ؟"
        val c = "لماذا ملابسك وسخه جدا؟"
        fun q(s: Long, e: Long, t: String?, n: Int, twin: Boolean = true) = LineChains.Piece(s * 1000, e * 1000, t, false, false, listOf(LineChains.Back(n, twin)))
        val misread = LineChains.lines(listOf(p(215_131, 215_422, a, linked = false), p(215_506, 215_703, "جدان ن", linked = false), q(215_715, 217_466, c, 2)))
        assertEquals(1, misread.size)
        assertEquals(0, misread[0].from); assertEquals(2, misread[0].to)
        assertEquals(c, misread[0].text) // the reading of most of its time
        // read as nothing, two pieces in the hole
        val blank = LineChains.lines(listOf(p(0, 300, a, linked = false), p(340, 380, "", linked = false), p(420, 500, "ن"), q(600, 2000, c, 3)))
        assertEquals(1, blank.size); assertEquals(0, blank[0].from); assertEquals(3, blank[0].to)
        // a link back is the pictures' proof, not the reading's: another sentence is not the line
        assertEquals(0, LineChains.lines(listOf(p(0, 300, "نعم", linked = false), p(340, 420, "", linked = false), q(600, 900, "لا", 2))).size)
        // and with no link back the pieces stay apart
        assertEquals(0, LineChains.lines(listOf(p(0, 300, a, linked = false), p(340, 420, "جدان ن", linked = false), p(600, 2000, c, linked = false))).size)
        // a line after the hole's line is its own: the link back reaches only into the line before
        val next = LineChains.lines(listOf(p(0, 300, a, linked = false), p(340, 420, "ن", linked = false), q(600, 2000, c, 2), p(2000, 3000, "هل سقطتي ؟", linked = false), p(3000, 3500, "هل سقطتي؟")))
        assertEquals(2, next.size); assertEquals(2, next[0].to); assertEquals(3, next[1].from); assertEquals(4, next[1].to)
    }

    @Test
    fun a_piece_read_as_nothing_at_the_lines_edge_is_the_line_when_it_shows_the_same_letters() {
        // the line's end
        val end = LineChains.lines(listOf(p(0, 150, "ماذا ؟", linked = false), p(170, 300, "", twin = true)))
        assertEquals(1, end.size); assertEquals(0, end[0].from); assertEquals(1, end[0].to); assertEquals("ماذا ؟", end[0].text)
        // its start
        val start = LineChains.lines(listOf(p(0, 150, "", linked = false), p(170, 300, "أخي", twin = true), p(320, 500, "أخي")))
        assertEquals(1, start.size); assertEquals(0, start[0].from); assertEquals(2, start[0].to)
        // its letters stayed but something else is beside them (a line added): not that line
        assertEquals(0, LineChains.lines(listOf(p(0, 150, "ماذا ؟", linked = false), p(170, 300, "", twin = false))).size)
    }
}
