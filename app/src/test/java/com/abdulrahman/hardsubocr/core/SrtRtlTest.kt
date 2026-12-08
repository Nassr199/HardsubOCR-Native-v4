package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The right-to-left fix in the SRT (3.0.13: a mark; 3.0.26: Subtitle Edit's three modes, [Rtl]). */
class SrtRtlTest {
    private val e = listOf(
        SubEntry(1000, 2000, "\"فينيكس - أريزونا\" قبل ٨ ساعات.\n- نعم"),
        SubEntry(3000, 4000, "Hello")
    )

    @Test
    fun unicode_mode_embeds_every_line_and_nothing_else_changes() {
        val on = Srt.build(e, bom = false, rtl = Rtl.Mode.UNICODE)
        assertEquals(
            "1\n00:00:01,000 --> 00:00:02,000\n‫\"فينيكس - أريزونا\" قبل ٨ ساعات.‬\n‫- نعم‬\n\n" +
                "2\n00:00:03,000 --> 00:00:04,000\n‫Hello‬\n\n",
            on
        )
        // none (the default): the file is as before
        assertFalse(Srt.build(e, bom = false).contains("‫"))
        // never twice (3.0.13's lone mark included), and with Windows line endings too
        val twice = Srt.build(listOf(SubEntry(0, 500, "‫لا")), bom = false, crlf = true, rtl = Rtl.Mode.UNICODE)
        assertEquals("1\r\n00:00:00,000 --> 00:00:00,500\r\n‫لا‬\r\n\r\n", twice)
    }

    @Test
    fun reverse_mode_moves_the_edges_of_every_line() {
        val on = Srt.build(e, bom = false, rtl = Rtl.Mode.REVERSE)
        assertEquals(
            "1\n00:00:01,000 --> 00:00:02,000\n.فينيكس - أريزونا\" قبل ٨ ساعات\"\nنعم -\n\n" +
                "2\n00:00:03,000 --> 00:00:04,000\nHello\n\n",
            on
        )
        // an English file is left alone
        val en = listOf(SubEntry(0, 500, "- Hello."))
        assertEquals("1\n00:00:00,000 --> 00:00:00,500\n- Hello.\n\n", Srt.build(en, bom = false, rtl = Rtl.Mode.REVERSE))
    }
}
