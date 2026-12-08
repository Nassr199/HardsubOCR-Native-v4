package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.0.26: the editor's operations. */
class SubEditTest {
    private val l = listOf(SubEntry(1000, 2000, "- هوليا\n- ابتعدي"), SubEntry(2000, 3000, "ماذا حدث؟"), SubEntry(5000, 6000, "ماذا حدث؟"))

    @Test
    fun merge_split_insert_delete() {
        assertEquals(SubEntry(1000, 3000, "- هوليا\n- ابتعدي\nماذا حدث؟"), SubEdit.mergeNext(l, 0)[0])
        // the same text twice (one subtitle the scene cut in two): once
        assertEquals(SubEntry(2000, 6000, "ماذا حدث؟"), SubEdit.mergeNext(l, 1)[1])
        val s = SubEdit.split(l, 0)
        // the time in proportion to the letters: 7 of 15
        assertEquals(listOf(SubEntry(1000, 1466, "- هوليا"), SubEntry(1466, 2000, "- ابتعدي")), s.take(2))
        val w = SubEdit.split(listOf(SubEntry(0, 900, "أنا طبيب هناك طعنة")), 0)
        assertEquals("أنا طبيب", w[0].text); assertEquals("هناك طعنة", w[1].text); assertEquals(w[0].endMs, w[1].startMs)
        assertEquals(SubEntry(3000, 4500, ""), SubEdit.insertAfter(l, 1)[2])
        assertEquals(SubEntry(3000, 4500, ""), SubEdit.insertAfter(l, 1)[2])
        assertEquals(2, SubEdit.delete(l, 0).size)
        assertEquals(SubEntry(2000, 2000, "ماذا حدث؟"), SubEdit.retime(l, 1, 2000, 1500)[1])
    }

    @Test
    fun flags_and_pictures() {
        val list = listOf(SubEntry(0, 1000, "Kurbanoğlu"), SubEntry(900, 1100, ""), SubEntry(2000, 3000, "سطر\nسطر\nسطر"))
        assertTrue(SubEdit.Flag.NOT_ARABIC in SubEdit.flags(list, 0))
        assertEquals(setOf(SubEdit.Flag.EMPTY, SubEdit.Flag.SHORT, SubEdit.Flag.OVERLAP), SubEdit.flags(list, 1))
        assertEquals(setOf(SubEdit.Flag.LONG), SubEdit.flags(list, 2))
        val pics = listOf(0L to 500L, 500L to 1600L, 1600L to 3000L)
        assertEquals(1, SubEdit.bestOverlap(400, 1500, pics))
        assertEquals(2, SubEdit.bestOverlap(2000, 3000, pics))
        assertEquals(-1, SubEdit.bestOverlap(4000, 5000, pics))
    }
}
