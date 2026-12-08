package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** 3.0.26: the editor reads back what the app writes, and the SRT files others write. */
class SrtReadTest {
    @Test
    fun what_the_app_writes_reads_back_the_same() {
        val e = listOf(
            SubEntry(1000, 2000, "\"فينيكس - أريزونا\" قبل ٨ ساعات.\n- نعم"),
            SubEntry(3_723_004, 3_725_500, "Hello")
        )
        for (crlf in listOf(false, true)) for (bom in listOf(false, true)) {
            val bytes = Srt.bytes(e, bom = bom, crlf = crlf)
            assertEquals(e, SrtRead.parse(SrtRead.decode(bytes)))
        }
    }

    @Test
    fun files_written_by_others() {
        val text = "﻿1\r\n00:00:01.5 --> 00:00:02,25 X1:10 X2:20\r\nأولى\r\n\r\n\r\n" +
            "00:00:03,000 --> 00:00:04,000\nبلا رقم\n2\n00:00:05,000 --> 00:00:06,000\nبعدها مباشرة\n"
        assertEquals(
            listOf(SubEntry(1500, 2250, "أولى"), SubEntry(3000, 4000, "بلا رقم"), SubEntry(5000, 6000, "بعدها مباشرة")),
            SrtRead.parse(text)
        )
    }
}
