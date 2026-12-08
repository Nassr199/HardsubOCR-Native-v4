package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.0.13: what Lens's extra looks keep. Readings: the whole picture first, then the extra looks
 * (×2, crops), as LensEngine makes them. A common short word or one two looks read is kept; any
 * other short reading needs the closer look ([ClassicViews.focus]) to read it again.
 */
class ClassicViewsTest {

    private fun verdict(vararg readings: String): ClassicViews.Verdict? {
        val r = readings.toList()
        val i = ClassicViews.vote(r)
        return if (i < 0) null else ClassicViews.verdict(r, i)
    }

    @Test
    fun common_short_words_are_kept_from_one_look() {
        // bench 07_short_3: «حسنًا» over a credit name is read by the enlarged look only (3.0.12 dropped it)
        assertEquals(ClassicViews.Verdict.KEEP, verdict("Sanat Yönetmeni ⏎ Ketay", "tay حسنًا", ""))
        assertEquals(ClassicViews.Verdict.KEEP, verdict("", "حقًا", ""))
        assertEquals(ClassicViews.Verdict.KEEP, verdict("", "", "أمي"))
        assertEquals(ClassicViews.Verdict.KEEP, verdict("لا!", "", ""))
        assertEquals(ClassicViews.Verdict.KEEP, verdict("", "ولا", ""))
        assertTrue(ClassicViews.common(ClassicViews.key("ماذا؟")))
        assertTrue(ClassicViews.common(ClassicViews.key("أنا آسف")))
    }

    @Test
    fun phantom_letters_are_no_common_word() {
        assertFalse(ClassicViews.common("شي"))
        assertFalse(ClassicViews.common("ني"))
        assertFalse(ClassicViews.common(ClassicViews.key("عارة")))
        // one look only: read once more, closer
        assertEquals(ClassicViews.Verdict.CONFIRM, verdict("", "شي", ""))
        assertEquals(ClassicViews.Verdict.CONFIRM, verdict("", "", "عارة"))
        // two letters that are no word stay in doubt even when two looks agree on them
        assertEquals(ClassicViews.Verdict.CONFIRM, verdict("", "ني", "ني"))
    }

    @Test
    fun other_short_readings_two_looks_read_are_kept() {
        assertEquals(ClassicViews.Verdict.KEEP, verdict("سامي", "سامي", ""))
        assertEquals(ClassicViews.Verdict.KEEP, verdict("بي", "أبي", "بي"))
        assertEquals(ClassicViews.Verdict.CONFIRM, verdict("", "سامي", ""))
    }

    @Test
    fun long_readings_need_nothing_more() {
        assertEquals(ClassicViews.Verdict.KEEP, verdict("", "ماذا حدث يا أمي", ""))
        assertEquals(ClassicViews.Verdict.KEEP, verdict("حبيبي، هل أنت بخير؟", "", ""))
        assertEquals(ClassicViews.Verdict.KEEP, verdict("", "وجدته", ""))
    }

    @Test
    fun the_closer_look_confirms_only_what_it_reads_again() {
        assertTrue(ClassicViews.confirms("سامي", "سامي!"))
        assertTrue(ClassicViews.confirms("جدته", "وجدته"))       // the edge letter the first look lost
        assertTrue(ClassicViews.confirms("سامي", "يا سامي"))      // among the words it reads
        assertTrue(ClassicViews.confirms("بي", "أبي"))            // two letters made a longer word
        assertFalse(ClassicViews.confirms("ني", "ني"))            // two letters read again are still no word
        assertFalse(ClassicViews.confirms("عارة", ""))
        assertFalse(ClassicViews.confirms("عارة", "Kara"))
        assertFalse(ClassicViews.confirms("سامي", "مرحبا"))
    }

    @Test
    fun the_closer_look_frames_the_words_with_room() {
        // «وجدته» in a 1230×216 subtitle area: letters 50 px high
        val v = ClassicViews.focus(1230, 216, intArrayOf(560, 150, 680, 200))
        assertNotNull(v)
        v!!
        assertEquals(485, v.x0); assertEquals(755, v.x1)
        assertEquals(113, v.y0); assertEquals(216, v.y1)
        assertEquals(1.28f, v.scale, 0.01f)
    }

    /** A 1230×216 subtitle area: [bg] everywhere, and one outlined stroke per box (fill, 4 px outline). */
    private fun area(bg: Int, fill: Int, outline: Int, strokes: List<IntArray>): IntArray {
        val w = 1230; val h = 216
        val px = IntArray(w * h) { bg }
        for (s in strokes) {
            for (y in s[1] - 4 until s[3] + 4) for (x in s[0] - 4 until s[2] + 4) px[y * w + x] = outline
            for (y in s[1] until s[3]) for (x in s[0] until s[2]) px[y * w + x] = fill
        }
        return px
    }

    @Test
    fun the_last_look_keeps_outlined_letters_only() {
        val skin = 0xFFF7D8C2.toInt(); val pink = 0xFFE2CAC5.toInt(); val brown = 0xFF23120D.toInt()
        // three upright strokes and a joining bar, as letters: pink fill, very dark outline, on a light hand
        val strokes = listOf(intArrayOf(560, 150, 568, 200), intArrayOf(600, 150, 608, 200), intArrayOf(640, 130, 648, 200), intArrayOf(560, 192, 648, 200))
        val iso = ClassicViews.isolate(area(skin, pink, brown, strokes), 1230, 216)
        assertNotNull(iso)
        iso!!
        val black = 0xFF000000.toInt()
        assertEquals(black, iso[170 * 1230 + 564])   // inside a stroke
        assertEquals(black, iso[196 * 1230 + 620])   // inside the bar
        assertEquals(-1, iso[170 * 1230 + 584])      // the hand between two strokes (another colour)
        assertEquals(-1, iso[60 * 1230 + 300])       // the hand far away
        assertEquals(-1, iso[148 * 1230 + 564])      // the outline itself
        // the same hand with no subtitle: nothing to read
        assertEquals(null, ClassicViews.isolate(IntArray(1230 * 216) { skin }, 1230, 216))
    }

    @Test
    fun the_last_look_keeps_only_a_real_word() {
        assertTrue(ClassicViews.rescued("وجدته"))
        assertTrue(ClassicViews.rescued("حقًا؟"))
        assertTrue(ClassicViews.rescued("بصراحه ، بجب عليكي"))
        assertFalse(ClassicViews.rescued("شي"))      // two letters
        assertFalse(ClassicViews.rescued("عارة"))    // four letters, no common word: strokes Lens made into letters
        assertFalse(ClassicViews.rescued("ا ل"))
        assertFalse(ClassicViews.rescued("Yapımcı"))
        assertFalse(ClassicViews.rescued(""))
        assertEquals("بخير قبل ٨ ساعات، كلا", ClassicViews.arabicForms("بخیر قبل ۸ ساعات، کلا"))
        assertEquals(2f, ClassicViews.isolateScale(1230, 216))
        assertEquals(1f, ClassicViews.isolateScale(1920, 1080))
    }

    @Test
    fun the_letters_alone_are_kept_when_they_read_a_real_word() {
        assertTrue(ClassicViews.lettersEnough("رون لديها الكثير من الأصدقاء الذكون"))
        assertTrue(ClassicViews.lettersEnough("ماذا ؟"))
        assertTrue(ClassicViews.lettersEnough("لا!"))
        assertFalse(ClassicViews.lettersEnough("سامي!"))   // short, uncommon: the picture and its closer look
        assertFalse(ClassicViews.lettersEnough(""))
        assertFalse(ClassicViews.lettersEnough("ا ل"))
    }

    /** A 1230×216 area with outlined letters, as the anime frames: pink fill, very dark outline, a scene. */
    private fun outlined(scene: Int, boxed: Boolean): IntArray {
        val w = 1230; val h = 216
        val px = IntArray(w * h) { scene }
        val brown = 0xFF23120D.toInt(); val pink = 0xFFE2CAC5.toInt()
        if (boxed) for (y in 120 until 212) for (x in 480 until 760) px[y * w + x] = brown
        for (sx in listOf(540, 580, 620, 660, 700)) {
            for (y in 136 until 204) for (x in sx - 4 until sx + 12) px[y * w + x] = brown
            for (y in 140 until 200) for (x in sx until sx + 8) px[y * w + x] = pink
        }
        return px
    }

    @Test
    fun a_box_is_told_from_an_outline() {
        val skin = 0xFFF7D8C2.toInt()
        val free = ClassicViews.letters(outlined(skin, boxed = false), 1230, 216)
        assertNotNull(free); free!!
        assertFalse(free.boxed); assertTrue(free.trusted)
        val box = ClassicViews.letters(outlined(skin, boxed = true), 1230, 216)
        assertNotNull(box); box!!
        assertTrue(box.boxed); assertFalse(box.trusted)
    }

    /** Outlined strokes at [xs] over a scene of [scene], with a light outlined thing of the scene at [thing]. */
    private fun line(scene: Int, thing: Int, xs: List<Int>): IntArray {
        val w = 1230; val h = 216
        val px = IntArray(w * h) { scene }
        val brown = 0xFF23120D.toInt(); val pink = 0xFFE2CAC5.toInt(); val grey = 0xFFE4E4E4.toInt()
        for (y in 20 until 96) for (x in thing - 6 until thing + 66) px[y * w + x] = brown
        for (y in 26 until 90) for (x in thing until thing + 60) px[y * w + x] = grey
        for (sx in xs) {
            for (y in 136 until 204) for (x in sx - 4 until sx + 12) px[y * w + x] = brown
            for (y in 140 until 200) for (x in sx until sx + 8) px[y * w + x] = pink
        }
        return px
    }

    private fun still(a: IntArray, b: IntArray): Boolean =
        ClassicViews.stillOnScreen(a, ClassicViews.letters(a, 1230, 216)?.mask, b, ClassicViews.letters(b, 1230, 216)?.mask, 1230, 216)

    /** 3.0.18: a short word (three letters' ink) in a tall area: still a proof; and a line added above is not the same letters. */
    @Test
    fun a_short_word_in_a_tall_area_stays_and_a_line_added_above_is_not_the_same() {
        val skin = 0xFFF7D8C2.toInt(); val dusk = 0xFF8A7A9A.toInt()
        val word = listOf(600, 630, 660)
        val a = line(skin, 200, word); val b = line(dusk, 260, word)
        fun m(px: IntArray) = ClassicViews.letters(px, 1230, 216)?.mask
        assertTrue(ClassicViews.stillOnScreen(a, m(a), b, m(b), 1230, 216))
        assertTrue(ClassicViews.sameLetters(a, m(a), b, m(b), 1230, 216))
        // the same word with a second line above it
        val c = line(dusk, 1000, word)
        val brown = 0xFF23120D.toInt(); val pink = 0xFFE2CAC5.toInt()
        for (sx in listOf(560, 590, 620, 650, 680, 710)) {
            for (y in 66 until 126) for (x in sx - 4 until sx + 12) c[y * 1230 + x] = brown
            for (y in 70 until 122) for (x in sx until sx + 8) c[y * 1230 + x] = pink
        }
        assertTrue(ClassicViews.stillOnScreen(a, m(a), c, m(c), 1230, 216))
        assertFalse(ClassicViews.sameLetters(a, m(a), c, m(c), 1230, 216))
    }

    @Test
    fun letters_that_stayed_while_the_scene_moved_are_still_on_screen() {
        val xs = listOf(540, 580, 620, 660, 700)
        val skin = 0xFFF7D8C2.toInt(); val dusk = 0xFF8A7A9A.toInt()
        val first = line(skin, 200, xs)
        // the scene changed and its thing moved: the letters stayed pixel for pixel
        assertTrue(still(first, line(dusk, 260, xs)))
        // a pixel's shake of the whole picture
        assertTrue(still(first, line(skin, 201, xs.map { it + 1 })))
        // other letters while the scene moved: nothing stayed
        assertFalse(still(first, line(dusk, 260, listOf(545, 600, 690, 780))))
        // no letters known: no proof
        assertFalse(ClassicViews.stillOnScreen(first, null, first, null, 1230, 216))
    }

    /** 3.0.15: the picture's reading and the letters' reading of one request, fused. */
    @Test
    fun the_two_views_give_each_what_it_reads_best() {
        // dots and marks only the picture read
        assertEquals("هل من الممكن أن تكون رون قد ضايقتها...", ClassicViews.fuse("هل من الممكن أن تكون رون قد ضايقتها...", "هل من الممكن أن تكون رون قد ضايقتها"))
        assertEquals("معلمتنا لهذه السنه مهمله جدا ..", ClassicViews.fuse("معلمتنا لهذه السنه مهمله جدا ..", "معلمتنا لهذه السنه مهمله جدا"))
        assertEquals("- نعم\n- لا", ClassicViews.fuse("- نعم\n- لا", "نعم\nلا"))
        // a mark the letters' view took for a letter at a word's end
        assertEquals("لماذا ملابسك وسخه جدا؟", ClassicViews.fuse("لماذا ملابسك وسخه جدا؟", "لماذا ملابسك وسخه جدان"))
        // letters: the letters' view (a stroke of the scene read as «ا»; a hamza)
        assertEquals("رون لديها الكثير", ClassicViews.fuse("ارون لديها الكثير", "رون لديها الكثير"))
        assertEquals("أأيقظك سقوطك القريب", ClassicViews.fuse("ا أيقظك سقوطك القريب", "أأيقظك سقوطك القريب"))
        assertEquals("وقع سكاب بورست في\n\"فينيكس أريزونا\" قبل ٨ ساعات.", ClassicViews.fuse("وقع صحاب بورست في\n\"فينيكس أريزونا\" قبل ٨ ساعات.", "وقع سكاب بورست في\nفينيكس أريزونا قبل ٨ ساعات"))
        // one side read nothing
        assertEquals("ماذا ؟", ClassicViews.fuse("", "ماذا ؟"))
        assertEquals("ماذا؟", ClassicViews.fuse("ماذا؟", ""))
        // the scene's own text and its marks stay out
        assertEquals("هل أنت بخير", ClassicViews.fuse("SALE! هل أنت بخير", "هل أنت بخير"))
    }

    @Test
    fun support_counts_edge_letters_as_the_same_reading() {
        assertEquals(3, ClassicViews.support(listOf("بي", "أبي", "بي"), 1))
        assertEquals(1, ClassicViews.support(listOf("", "شي", ""), 1))
    }
}
