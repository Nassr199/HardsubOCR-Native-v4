package com.abdulrahman.hardsubocr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.0.26: Subtitle Edit's right-to-left fixes ([Rtl]). The cases are Subtitle Edit's own
 * (tests/libse/Common/UtilitiesTest.cs, UtilitiesFixRtlViaUnicodeCharsTest.cs, the batch convert
 * guard), with Arabic lines of this app's subtitles beside them.
 */
class RtlTest {
    private val arabic = "مرحبا بالعالم"
    private val rle = Rtl.RLE.toString()
    private val pdf = Rtl.PDF.toString()

    @Test
    fun reverse_swaps_and_mirrors_the_edges_as_subtitle_edit_does() {
        assertEquals(".Hello -", Rtl.reverseStartEnd("- Hello."))
        assertEquals("(.Hello)", Rtl.reverseStartEnd("(Hello.)"))
        assertEquals("Hello?!", Rtl.reverseStartEnd("!?Hello"))
        assertEquals("<i>.Hello</i>", Rtl.reverseStartEnd("<i>Hello.</i>"))
        assertEquals("Hello", Rtl.reverseStartEnd("Hello"))
        assertEquals(".Hello -\n.Bye -", Rtl.reverseStartEnd("- Hello.\n- Bye."))
    }

    @Test
    fun reverse_on_arabic_lines_and_back() {
        // the Arabic question mark is a right-to-left character itself: it stays at the end of its words,
        // as in Subtitle Edit; the dash and the space go to the other end
        val line = "- هل أنت بخير؟"
        val once = Rtl.reverseStartEnd(line)
        assertEquals("هل أنت بخير؟ -", once)
        assertEquals(line, Rtl.reverseStartEnd(once))
        val two = "\"فينيكس - أريزونا\" قبل ٨ ساعات.\n- نعم..."
        assertEquals(two, Rtl.reverseStartEnd(Rtl.reverseStartEnd(two)))
        // formatting at the ends stays where it is
        assertEquals("{\\an8}♪ !يا ليل ♪", Rtl.reverseStartEnd("{\\an8}♪ يا ليل! ♪"))
        assertEquals("<font color=\"#ffff00\">،نعم</font>", Rtl.reverseStartEnd("<font color=\"#ffff00\">نعم،</font>"))
        // nothing but punctuation: reversed in place
        assertEquals("...", Rtl.reverseStartEnd("..."))
    }

    @Test
    fun embedding_as_subtitle_edit_does() {
        assertEquals(rle + arabic + pdf, Rtl.embed(arabic))
        assertEquals("{\\i1}" + rle + arabic + pdf, Rtl.embed("{\\i1}" + arabic))
        assertEquals("<i>" + rle + arabic + pdf + "</i>", Rtl.embed("<i>" + arabic + "</i>"))
        val inner = "{\\i1}" + arabic + "{\\i0} " + arabic
        assertEquals("{\\i1}" + rle + arabic + "{\\i0} " + arabic + pdf, Rtl.embed(inner))
        assertEquals("{\\i1}" + rle + arabic + pdf + "\n" + rle + arabic + pdf, Rtl.embed("{\\i1}" + arabic + "\n" + arabic))
        assertEquals("{\\an8}", Rtl.embed("{\\an8}"))
        for (d in listOf("{\\p1}m 0 0 l 100 0 100 100 0 100{\\p0}", "{\\an8\\p4}m 0 0 l 10 10")) assertEquals(d, Rtl.embed(d))
        for (t in listOf("{\\pos(10,20)}", "{\\pbo3}", "{\\fsp4}", "{\\p0}")) assertEquals(t + rle + arabic + pdf, Rtl.embed(t + arabic))
        val once = Rtl.embed("{\\i1}" + arabic)
        assertEquals(once, Rtl.embed(once))
        // the mark the app wrote before 3.0.26 (U+202B alone, before the line) is replaced
        assertEquals("{\\i1}" + rle + arabic + pdf, Rtl.embed(rle + "{\\i1}" + arabic))
        assertEquals("", Rtl.embed(""))
        assertEquals(rle + "{not a block " + arabic + pdf, Rtl.embed("{not a block " + arabic))
    }

    @Test
    fun control_characters_out() {
        assertEquals("שלום עולם.", Rtl.removeControl(rle + "שלום עולם." + pdf))
        assertEquals("مرحبا يا صديقي", Rtl.removeControl("‏مرحبا يا صديقي⁩"))
        val plain = "لا شيء هنا"
        assertTrue(Rtl.removeControl(plain) === plain)
    }

    @Test
    fun a_subtitle_without_right_to_left_letters_is_left_alone() {
        val english = listOf("Hello world.", "- Is that you?\n- Yes, it's me...")
        assertEquals(english, Rtl.forSubtitle(english, Rtl.Mode.REVERSE))
        assertEquals(english, Rtl.forSubtitle(english, Rtl.Mode.UNICODE))
        // a right-to-left letter anywhere: every line, as Subtitle Edit
        val mixed = listOf("Credits in English first.", "שלום עולם.")
        assertEquals(listOf(".Credits in English first", ".שלום עולם"), Rtl.forSubtitle(mixed, Rtl.Mode.REVERSE))
    }

    @Test
    fun control_characters_as_subtitle_edit_removes_them() {
        // tests/seconv/Core/RemoveUnicodeControlCharsTest.cs and StringExtensionsTest.cs
        assertEquals("שלום עולם.", Rtl.removeControl("\u200Fשלום עולם.\u200F"))
        assertEquals("מה? abc", Rtl.removeControl("\u202Bמה?\u202C \u200E\u202Dabc\u202C\u202E"))
        assertEquals("Hello world", Rtl.removeControl("Hello\u00A0world"))
        assertEquals("שורה אחת\nשורה שתיים", Rtl.removeControl("\u200Fשורה אחת\n\u200Fשורה שתיים"))
        assertEquals("שלום (NASA) C:\\new", Rtl.removeControl("\u2067שלום \u2066(NASA)\u2069\u2069 C:\\\u2060new"))
    }

    @Test
    fun line_breaks_as_subtitle_edit_splits_them() {
        // SplitToLines: U+2028 breaks a line too, and "\r\r\n" is two breaks
        assertEquals(".Hello -\n.Bye -", Rtl.reverseStartEnd("- Hello.\u2028- Bye."))
        assertEquals(".a -\n\n.b -", Rtl.reverseStartEnd("- a.\r\r\n- b."))
    }

    @Test
    fun every_line_given_is_reversed_with_no_condition_as_in_subtitle_edit() {
        // Subtitle Edit's command runs ReverseStartAndEndingForRightToLeft on every selected line,
        // whatever it reads like: what a line ends with of its edge characters goes to its start
        assertEquals("..ما", Rtl.reverseStartEnd("ما.."))
        assertEquals("ما..", Rtl.reverseStartEnd("..ما"))
        assertEquals(". اتساءل .. اذا كانت رون تشان ستسعد", Rtl.reverseStartEnd("اتساءل .. اذا كانت رون تشان ستسعد ."))
        assertEquals("!رون تشان", Rtl.reverseStartEnd("رون تشان!"))
    }
}
