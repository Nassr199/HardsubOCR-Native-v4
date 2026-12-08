package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.0.18: a short line cut by the detector, its gap read by another engine, is one entry. */
class ArbiterChainTest {
    private val f = 41_708L

    @Test
    fun the_gap_another_engine_read_as_the_same_line_does_not_break_it() {
        // 2.1: «ماذا ؟» in two pieces (the second proven to continue the first), nothing in the 3 frames between
        val base = listOf(Arbiter.Piece(0, 4 * f, "ماذا ؟"), Arbiter.Piece(7 * f, 11 * f, "ماذا ؟", continues = true))
        // 2.2 saw it through the gap and read it
        val alts = listOf(listOf(Arbiter.Piece(3 * f, 8 * f, "ماذا ؟")), emptyList<Arbiter.Piece>())
        val lines = Arbiter.resolve(base, alts, f, 3)
        assertEquals(1, lines.size)
        assertEquals(0L, lines[0].startUs); assertEquals(11 * f, lines[0].endUs)
    }

    /**
     * 3.0.19: «لماذا ملابسك وسخه جدا ؟» cut at a scene cut, the second piece proven to continue the first (its
     * letters stayed on screen): what another engine read for a moment in between is the line, whatever it read.
     */
    @Test
    fun a_moment_another_engine_misread_between_two_pieces_of_one_line_is_the_line() {
        val t = "لماذا ملابسك وسخه جدا ؟"
        val base = listOf(Arbiter.Piece(3 * f, 10 * f, t), Arbiter.Piece(17 * f, 59 * f, t, continues = true))
        fun alt(vararg p: Arbiter.Piece) = listOf(p.toList(), emptyList<Arbiter.Piece>())
        // in the hole: «ن»
        val hole = Arbiter.resolve(base, alt(Arbiter.Piece(10 * f, 17 * f, "ن")), f, 3)
        assertEquals(1, hole.size); assertEquals(3 * f, hole[0].startUs); assertEquals(59 * f, hole[0].endUs); assertEquals(t, hole[0].text)
        // over the hole and the next piece's first frames: «جدان ن»
        assertEquals(1, Arbiter.resolve(base, alt(Arbiter.Piece(12 * f, 21 * f, "جدان ن")), f, 3).size)
        // another sentence read for longer than a line's hole is not a moment: it stays
        assertTrue(Arbiter.resolve(base, alt(Arbiter.Piece(12 * f, 40 * f, "شيء آخر تماما")), f, 3).size > 1)
        // and without the proof nothing is joined
        assertTrue(Arbiter.resolve(listOf(base[0], Arbiter.Piece(17 * f, 59 * f, t)), alt(Arbiter.Piece(10 * f, 17 * f, "ن")), f, 3).size > 1)
    }

    @Test
    fun without_the_proof_the_pieces_stay_as_the_reading_decided() {
        val base = listOf(Arbiter.Piece(0, 4 * f, "ماذا ؟"), Arbiter.Piece(7 * f, 11 * f, "ماذا ؟"))
        val alts = listOf(listOf(Arbiter.Piece(3 * f, 8 * f, "ماذا ؟")), emptyList<Arbiter.Piece>())
        // no proof that the line never left: the arbiter keeps the pieces as the reading decided them
        assertTrue(Arbiter.resolve(base, alts, f, 3).size > 1)
    }
}
