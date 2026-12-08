package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** 3.0.15: the marks by the subtitle's own ink (Lens boxes and patches as the live bench measured them). */
class MarksTest {
    private val w = 2460
    private val h = 432

    /** One line of words "text@x0-x1" (y 285–385) as Lens gives them, right to left. */
    private fun part(vararg words: String): LensProtocol.Result {
        val ws = words.map { s ->
            val t = s.substringBefore('@'); val (x0, x1) = s.substringAfter('@').split('-').map { it.toFloat() }
            LensProtocol.Word(t, " ", LensProtocol.Box((x0 + x1) / 2 / w, 335f / h, (x1 - x0) / w, 100f / h, 0f))
        }
        val line = LensProtocol.Line(ws.joinToString(" ") { it.text }, LensProtocol.Box(0.5f, 335f / h, 0.9f, 100f / h, 0f), ws)
        return LensProtocol.Result(listOf(LensProtocol.Paragraph(listOf(line), line.box)), "ar", null)
    }

    private val letters = part("اه@1728-1784", "عود@1542-1661", "السنجاب@1200-1507", "ذلك@1037-1170", "إنه@909-1003", "لطيف@681-881")
    // the «!» of the subtitle between «اه» and «عود»: a bar and a dot under it
    private val bang = listOf(intArrayOf(1676, 290, 1694, 360), intArrayOf(1677, 366, 1693, 384))
    // the words' own ink (covered by their boxes)
    private val ink = listOf(intArrayOf(1730, 300, 1780, 380), intArrayOf(1545, 300, 1655, 380), intArrayOf(700, 300, 870, 380))

    private fun read(picture: LensProtocol.Result, glyphs: List<IntArray>): String {
        val plan = Marks.plan(letters, picture, w, h, glyphs)
        val fused = ClassicViews.fuse(plan.picture.readingText(1230, 216), letters.readingText(w, h))
        return Marks.insert(fused, Marks.words(letters, w, h), plan.found)
    }

    @Test
    fun the_pictures_mark_on_the_subtitles_ink_goes_by_its_place() {
        val picture = part("اه@1728-1809", "!@1668-1701", "عود@1540-1660", "السنجاب@1193-1522", "ذلك@1028-1172", "إنه@908-1012", "لطيف@669-881")
        assertEquals("اه !عود السنجاب ذلك إنه لطيف", read(picture, ink + bang))
    }

    @Test
    fun a_mark_no_view_read_is_read_by_its_shape() {
        val picture = part("اه@1728-1809", "عود@1540-1660", "السنجاب@1193-1522", "ذلك@1028-1172", "إنه@908-1012", "لطيف@669-881")
        assertEquals("اه !عود السنجاب ذلك إنه لطيف", read(picture, ink + bang))
        // the other font of the report: the «!» 19 px from «عود», 48 from «اه» — it belongs to «عود»
        val wide = part("اه@1850-1922", "عود@1611-1765", "السنجاب@1181-1562", "ذلك@978-1139", "إنه@839-947", "لطيف@531-789")
        val plan = Marks.plan(wide, wide, w, h, listOf(intArrayOf(1786, 290, 1800, 360), intArrayOf(1785, 366, 1801, 384)))
        assertEquals("اه !عود السنجاب ذلك إنه لطيف", Marks.insert("اه عود السنجاب ذلك إنه لطيف", Marks.words(wide, w, h), plan.found))
        // two dots at the line's foot, after its last word
        val dots = listOf(intArrayOf(600, 362, 616, 380), intArrayOf(630, 362, 646, 380))
        assertEquals("اه عود السنجاب ذلك إنه لطيف ..", read(picture, ink + dots))
    }

    /** The report's «أ أيقظك»: the alef cut from its word by a gap far smaller than the line's word gaps. */
    @Test
    fun a_lone_alef_close_to_its_word_is_joined_again() {
        val l = part("أ@1830-1846", "أيقظك@1640-1826", "سقوطك@1420-1610", "القريب@1180-1392", "من@1080-1150")
        assertEquals("أأيقظك سقوطك القريب من", Marks.glue("أ أيقظك سقوطك القريب من", Marks.words(l, w, h)))
        // apart like the other words: as read
        val apart = part("أ@1880-1896", "أيقظك@1640-1826", "سقوطك@1420-1610", "القريب@1180-1392", "من@1080-1150")
        assertEquals("أ أيقظك سقوطك القريب من", Marks.glue("أ أيقظك سقوطك القريب من", Marks.words(apart, w, h)))
    }

    @Test
    fun a_mark_of_the_scene_stays_out() {
        // the picture read a «.» where the subtitle has no ink (a tile of the scene)
        val picture = part("اه@1728-1809", "عود@1540-1660", "السنجاب@1193-1522", "ذلك@1028-1172", "إنه@908-1012", "لطيف@669-881", ".@592-632")
        assertEquals("اه عود السنجاب ذلك إنه لطيف", read(picture, ink))
        // a loose speck that is neither a dot at the foot nor a bar with its dot: nothing is guessed
        assertEquals("اه عود السنجاب ذلك إنه لطيف", read(picture, ink + listOf(intArrayOf(1690, 286, 1720, 300))))
    }
}
