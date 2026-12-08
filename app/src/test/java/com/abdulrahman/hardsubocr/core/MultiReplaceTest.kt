package com.abdulrahman.hardsubocr.core

import com.abdulrahman.hardsubocr.core.MultiReplace.Category
import com.abdulrahman.hardsubocr.core.MultiReplace.Rule
import com.abdulrahman.hardsubocr.core.MultiReplace.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.0.28: Subtitle Edit's multiple replace ([MultiReplace]). The whole-word and literal-replacement
 * cases are Subtitle Edit's own (tests/UI/Features/Edit/MultipleReplaceWholeWordTests.cs,
 * BatchConverterMultipleReplaceRegexTests.cs); then the Arabic rules this feature is asked for.
 */
class MultiReplaceTest {
    private fun one(type: Type, whole: Boolean, find: String, replace: String, text: String): String {
        val p = MultiReplace.preview(listOf(text), listOf(Category("c", true, listOf(Rule(find, replace, type = type, wholeWord = whole)))))
        return p.fixes.singleOrNull()?.after ?: text
    }

    @Test
    fun whole_word_as_subtitle_edit() {
        assertEquals("Zeynep and Zeynepep", one(Type.CaseInsensitive, false, "Zeyn", "Zeynep", "Zeyn and Zeynep"))
        assertEquals("Zeynep, Zeynep and Zeynep!", one(Type.CaseInsensitive, true, "Zeyn", "Zeynep", "zeyn, Zeynep and ZEYN!"))
        assertEquals("zeyn Zeynep Zeynep", one(Type.CaseSensitive, true, "Zeyn", "Zeynep", "zeyn Zeyn Zeynep"))
        assertEquals("Mister Smith, Mrs. Smith", one(Type.CaseSensitive, true, "Mr.", "Mister", "Mr. Smith, Mrs. Smith"))
        assertEquals("Бог и Аллах", one(Type.CaseInsensitive, true, "алла", "Бог", "Алла и Аллах"))
        assertEquals("cost $1 now", one(Type.CaseInsensitive, true, "price", "$1", "cost price now"))
        // whole word means nothing to a regular expression
        assertEquals("ZXep", one(Type.RegularExpression, true, "eyn", "X", "Zeynep"))
    }

    @Test
    fun plain_replacement_is_literal_and_regex_uses_groups() {
        assertEquals("The \$1 price is high.", one(Type.CaseInsensitive, false, "low", "\$1 price is high", "The low."))
        assertEquals("The color is red.", one(Type.RegularExpression, false, "colou?r", "color", "The colour is red."))
    }

    @Test
    fun the_space_before_arabic_punctuation() {
        // the rule asked for: no space between the end of a sentence and its mark
        val rules = listOf(Category("ترقيم", true, listOf(Rule(" +([.؟!،…])", "$1", type = Type.RegularExpression))))
        val texts = listOf("اتساءل .. اذا كانت رون تشان ستسعد .", "هل أنت بخير ؟", "لا شيء هنا")
        val p = MultiReplace.preview(texts, rules)
        assertEquals(listOf(0, 1), p.fixes.map { it.index })
        assertEquals("اتساءل.. اذا كانت رون تشان ستسعد.", p.fixes[0].after)
        assertEquals("هل أنت بخير؟", p.fixes[1].after)
    }

    @Test
    fun rules_run_in_order_on_what_the_ones_before_left() {
        val rules = listOf(Category("c", true, listOf(Rule("a", "b"), Rule("b", "c"))))
        assertEquals("ccc", MultiReplace.preview(listOf("abc"), rules).fixes.single().after)
        // a category switched off, a rule switched off
        assertTrue(MultiReplace.preview(listOf("abc"), listOf(Category("c", false, listOf(Rule("a", "b"))))).fixes.isEmpty())
        assertTrue(MultiReplace.preview(listOf("abc"), listOf(Category("c", true, listOf(Rule("a", "b", active = false))))).fixes.isEmpty())
        // a line the rules leave as it was is not a fix
        assertTrue(MultiReplace.preview(listOf("aa"), listOf(Category("c", true, listOf(Rule("a", "a"))))).fixes.isEmpty())
    }

    @Test
    fun a_broken_expression_is_marked_and_skipped() {
        val rules = listOf(Category("c", true, listOf(Rule("(", "x", type = Type.RegularExpression), Rule("colour", "color"))))
        val p = MultiReplace.preview(listOf("The colour"), rules)
        assertEquals("The color", p.fixes.single().after)
        assertTrue(p.errors.containsKey(0 to 0))
    }

    @Test
    fun files_round_trip() {
        val cats = listOf(
            Category("ترقيم", true, listOf(Rule(" +([.؟!])", "$1", "مسافة قبل العلامة", true, Type.RegularExpression))),
            Category("Names, \"quoted\"", false, listOf(Rule("Zeyn", "Zeynep", "", false, Type.CaseSensitive, wholeWord = true)))
        )
        assertEquals(cats, MultiReplace.fromJson(MultiReplace.toJson(cats)))
        // the CSV keeps no category switch: categories come back on, as in Subtitle Edit
        assertEquals(cats.map { it.copy(active = true) }, MultiReplace.fromCsv(MultiReplace.toCsv(cats)))
    }

    @Test
    fun subtitle_edit_4_files() {
        val export = """<?xml version="1.0" encoding="utf-8"?>
<Settings><MultipleSearchAndReplaceList><Group><Name>Arabic</Name><Enabled>True</Enabled>
<MultipleSearchAndReplaceItem><Enabled>True</Enabled><FindWhat> ؟</FindWhat><ReplaceWith>؟</ReplaceWith><SearchType>Normal</SearchType><Description>x</Description></MultipleSearchAndReplaceItem>
<MultipleSearchAndReplaceItem><Enabled>False</Enabled><FindWhat>\s+\.</FindWhat><ReplaceWith>.</ReplaceWith><SearchType>RegularExpression</SearchType><Description></Description></MultipleSearchAndReplaceItem>
</Group></MultipleSearchAndReplaceList></Settings>"""
        val a = MultiReplace.import("rules.template", export)
        assertEquals(1, a.size)
        assertEquals(Rule(" ؟", "؟", "x", true, Type.CaseInsensitive), a[0].rules[0])
        assertEquals(Rule("\\s+\\.", ".", "", false, Type.RegularExpression), a[0].rules[1])
        val settings = """<Settings><MultipleSearchAndReplaceGroups><Group><Name>G</Name><Enabled>True</Enabled>
<Rules><MultipleSearchAndReplaceSetting><Enabled>True</Enabled><FindWhat>a</FindWhat><ReplaceWith>b</ReplaceWith><SearchType>CaseSensitive</SearchType></MultipleSearchAndReplaceSetting></Rules>
</Group></MultipleSearchAndReplaceGroups></Settings>"""
        assertEquals(listOf(Category("G", true, listOf(Rule("a", "b", "", true, Type.CaseSensitive)))), MultiReplace.import("Settings.xml", settings))
    }
}
