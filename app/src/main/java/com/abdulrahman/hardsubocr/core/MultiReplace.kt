package com.abdulrahman.hardsubocr.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 3.0.28: Subtitle Edit's «Multiple replace» (SE 5: Features/Edit/MultipleReplace — the rules model,
 * MultipleReplaceViewModel.BuildReplaceExpressions and GeneratePreview, ReplaceExpression; the CSV,
 * SE 4 XML and JSON import/export), as it runs there:
 *
 * - rules sit in categories; a category and each rule can be switched off;
 * - a rule is plain text found without regard to case, plain text with case, or a regular expression
 *   (multiline, .NET syntax — [NetRegex]); the two plain kinds can match a whole word only;
 * - every line goes through every active rule in order, each rule working on what the ones before it
 *   left; a line that comes out different is a fix, shown before and after, and applied if ticked;
 * - a regular expression that does not compile, or runs past 5 s, is skipped and marked on its rule.
 */
object MultiReplace {
    /** MultipleReplaceType: the names are the ones Subtitle Edit writes in its files. */
    enum class Type { CaseInsensitive, CaseSensitive, RegularExpression }

    data class Rule(
        val find: String,
        val replaceWith: String = "",
        val description: String = "",
        val active: Boolean = true,
        val type: Type = Type.CaseInsensitive,
        val wholeWord: Boolean = false
    ) {
        /** "Whole word" is for the plain kinds: a regular expression has \b of its own. */
        val canUseWholeWord: Boolean get() = type != Type.RegularExpression
        val isWholeWordActive: Boolean get() = wholeWord && canUseWholeWord
    }

    data class Category(val name: String, val active: Boolean = true, val rules: List<Rule> = emptyList())

    /** A line the rules change: its index, its text before and after, and the rules that hit it. */
    data class Fix(val index: Int, val before: String, val after: String, val hits: List<String>)

    data class Preview(val fixes: List<Fix>, val errors: Map<Pair<Int, Int>, String>)

    private class Expression(
        val findWhat: String,
        val replaceWith: String,
        val type: Type,
        val info: String,
        val wholeWord: NetRegex?,
        val regex: NetRegex?
    )

    /** GeneratePreview: every line through every active rule, in order. Errors are keyed (category, rule). */
    fun preview(texts: List<String>, categories: List<Category>): Preview {
        val errors = LinkedHashMap<Pair<Int, Int>, String>()
        val expressions = ArrayList<Expression>()
        categories.forEachIndexed { ci, group ->
            group.rules.forEachIndexed { ri, rule ->
                val ruleNumber = ri + 1
                val isRegex = rule.type == Type.RegularExpression
                var findWhat = rule.find
                if (findWhat.isNotEmpty() && isRegex) findWhat = SeRegex.fixNewLine(findWhat)
                var regex: NetRegex? = null
                if (isRegex && findWhat.isNotEmpty()) {
                    try {
                        regex = NetRegex(findWhat, multiline = true, timeoutMs = SeRegex.TIMEOUT_MS)
                    } catch (e: Exception) {
                        errors[ci to ri] = "تعبير نمطي غير صالح: " + (e.message?.lineSequence()?.firstOrNull() ?: "")
                    }
                }
                if (errors.containsKey(ci to ri) || !group.active || !rule.active || findWhat.isEmpty()) return@forEachIndexed
                val replaceWith = if (isRegex) SeRegex.fixNewLine(rule.replaceWith) else rule.replaceWith
                val info = if (rule.description.isEmpty()) "${group.name} • القاعدة $ruleNumber"
                    else "${group.name} • القاعدة $ruleNumber. ${rule.description}"
                val whole = if (rule.isWholeWordActive) SeRegex.wholeWordRegex(findWhat, ignoreCase = rule.type != Type.CaseSensitive) else null
                expressions += Expression(findWhat, replaceWith, rule.type, info, whole, regex)
            }
        }

        val retired = HashSet<Expression>()
        val fixes = ArrayList<Fix>()
        for ((i, text) in texts.withIndex()) {
            var hit = false
            var newText = text
            val hits = ArrayList<String>()
            for (item in expressions) {
                if (item in retired) continue
                when {
                    item.wholeWord != null -> {
                        if (item.wholeWord.isMatch(newText)) {
                            hit = true; hits += item.info
                            // literal: a "$" in the replacement is text, not a group
                            newText = item.wholeWord.replace(newText) { item.replaceWith }
                        }
                    }
                    item.type == Type.CaseSensitive -> {
                        if (newText.contains(item.findWhat)) {
                            hit = true; hits += item.info
                            newText = newText.replace(item.findWhat, item.replaceWith)
                        }
                    }
                    item.type == Type.RegularExpression -> {
                        val r = item.regex ?: continue
                        try {
                            val lineFeedText = if (newText.indexOf('\r') < 0 && newText.indexOf(' ') < 0) newText
                                else SeRegex.splitToLines(newText).joinToString("\n")
                            if (r.isMatch(lineFeedText)) {
                                val replaced = SeRegex.replaceNewLineSafe(r, newText, item.replaceWith)
                                hit = true; hits += item.info
                                newText = replaced
                            }
                        } catch (e: RegexTimeout) {
                            retired += item
                            categories.forEachIndexed { ci, g ->
                                g.rules.forEachIndexed { ri, rule ->
                                    if (rule.type == Type.RegularExpression && SeRegex.fixNewLine(rule.find) == item.findWhat) {
                                        errors[ci to ri] = "التعبير النمطي بطيء جدًا (أكثر من ${SeRegex.TIMEOUT_MS / 1000} ثوانٍ) فتُرك."
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        var index = newText.indexOf(item.findWhat, ignoreCase = true)
                        if (index >= 0) {
                            hit = true; hits += item.info
                            do {
                                newText = newText.substring(0, index) + item.replaceWith + newText.substring(index + item.findWhat.length)
                                index = newText.indexOf(item.findWhat, index + item.replaceWith.length, ignoreCase = true)
                            } while (index >= 0)
                        }
                    }
                }
            }
            if (hit && newText != text) fixes += Fix(i, text, newText, hits)
        }
        return Preview(fixes, errors)
    }

    // ================================================================== files

    /** Subtitle Edit's JSON (CategoryImportExportItem, camelCase), with each category's on/off too. */
    fun toJson(categories: List<Category>): String = buildJsonObject {
        put("categories", buildJsonArray {
            for (c in categories) add(buildJsonObject {
                put("name", c.name)
                put("isActive", c.active)
                put("rules", buildJsonArray {
                    for (r in c.rules) add(buildJsonObject {
                        put("find", r.find)
                        put("replaceWith", r.replaceWith)
                        put("description", r.description)
                        put("isActive", r.active)
                        put("type", r.type.name)
                        put("wholeWord", r.wholeWord)
                    })
                })
            })
        })
    }.toString()

    /** Subtitle Edit's JSON, its key names in any case (PropertyNameCaseInsensitive). */
    fun fromJson(json: String): List<Category> {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(json) as? JsonObject ?: return emptyList()
        val cats = root.key("categories") as? JsonArray ?: return emptyList()
        return cats.mapNotNull { c ->
            val o = c as? JsonObject ?: return@mapNotNull null
            val rules = (o.key("rules") as? JsonArray)?.mapNotNull { r ->
                val ro = r as? JsonObject ?: return@mapNotNull null
                Rule(
                    find = ro.str("find"),
                    replaceWith = ro.str("replaceWith"),
                    description = ro.str("description"),
                    active = ro.bool("isActive") ?: false,
                    type = typeOf(ro.str("type")),
                    wholeWord = ro.bool("wholeWord") ?: false
                )
            } ?: emptyList()
            // an imported category comes in switched on (RuleTreeNodeList); our own file keeps its switch
            Category(o.str("name"), o.bool("isActive") ?: true, rules)
        }
    }

    private fun JsonObject.key(name: String): JsonElement? = entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    private fun JsonObject.str(name: String): String = (key(name) as? JsonPrimitive)?.let { if (it.isString) it.content else it.content } ?: ""
    private fun JsonObject.bool(name: String): Boolean? = (key(name) as? JsonPrimitive)?.booleanOrNull

    /** Enum.TryParse(ignoreCase), else CaseInsensitive. */
    fun typeOf(s: String): Type = Type.entries.firstOrNull { it.name.equals(s.trim(), ignoreCase = true) } ?: Type.CaseInsensitive

    // ------------------------------------------------------------------ CSV (CsvExporter / CsvImporter)

    const val CSV_HEADER = "Category,Find,ReplaceWith,Description,Active,Type,WholeWord"

    fun toCsv(categories: List<Category>): String {
        val sb = StringBuilder()
        sb.append(CSV_HEADER).append("\r\n")
        for (c in categories) for (r in c.rules) {
            sb.append(csv(c.name)).append(',')
            sb.append(csv(r.find)).append(',')
            sb.append(csv(r.replaceWith)).append(',')
            sb.append(csv(r.description)).append(',')
            sb.append(if (r.active) "true" else "false").append(',')
            sb.append(csv(r.type.name)).append(',')
            sb.append(if (r.wholeWord) "true" else "false").append("\r\n")
        }
        return sb.toString()
    }

    private fun csv(v: String): String =
        if (v.indexOfAny(charArrayOf('"', ',', '\n', '\r')) >= 0) "\"" + v.replace("\"", "\"\"") + "\"" else v

    fun fromCsv(text: String): List<Category> {
        val rows = parseCsv(text)
        if (rows.isEmpty()) return emptyList()
        val header = rows[0]
        val hasHeader = header.any { it.trim().equals("Find", ignoreCase = true) }
        fun col(name: String, fallback: Int): Int {
            header.forEachIndexed { k, h -> if (h.trim().equals(name, ignoreCase = true)) return k }
            return fallback
        }
        val catIdx = if (hasHeader) col("Category", 0) else 0
        val findIdx = if (hasHeader) col("Find", 1) else 1
        val replaceIdx = if (hasHeader) col("ReplaceWith", 2) else 2
        val descIdx = if (hasHeader) col("Description", 3) else 3
        val activeIdx = if (hasHeader) col("Active", 4) else 4
        val typeIdx = if (hasHeader) col("Type", 5) else 5
        val wholeIdx = if (hasHeader) col("WholeWord", -1) else 6
        val byName = LinkedHashMap<String, MutableList<Rule>>()
        for (r in (if (hasHeader) 1 else 0) until rows.size) {
            val row = rows[r]
            if (row.isEmpty() || row.all { it.isEmpty() }) continue
            fun get(i: Int) = if (i >= 0 && i < row.size) row[i] else ""
            val find = get(findIdx)
            if (find.isEmpty()) continue
            val name = get(catIdx).trim().ifEmpty { "Default" }
            byName.getOrPut(name) { ArrayList() } += Rule(
                find = find,
                replaceWith = get(replaceIdx),
                description = get(descIdx),
                active = csvBool(get(activeIdx)),
                type = typeOf(get(typeIdx)),
                wholeWord = csvBool(get(wholeIdx))
            )
        }
        return byName.map { (n, rules) -> Category(n, true, rules) }
    }

    private fun csvBool(v: String): Boolean {
        val t = v.trim()
        return t.equals("true", ignoreCase = true) || t == "1" || t.equals("yes", ignoreCase = true)
    }

    private fun parseCsv(input: String): List<List<String>> {
        val text = if (input.isNotEmpty() && input[0] == '﻿') input.substring(1) else input
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i += 2; continue }
                    inQuotes = false; i++; continue
                }
                field.append(c); i++; continue
            }
            when (c) {
                '"' -> inQuotes = true
                ',' -> { row.add(field.toString()); field.setLength(0) }
                '\r' -> {}
                '\n' -> { row.add(field.toString()); rows.add(row); row = ArrayList(); field.setLength(0) }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); rows.add(row) }
        return rows
    }

    // ------------------------------------------------------------------ Subtitle Edit 4's XML

    /**
     * Se4XmlImporter (a rules file exported by SE 4: <MultipleSearchAndReplaceList>) and
     * Se4SettingsXmlReplaceImporter (SE 4's whole Settings.xml: <MultipleSearchAndReplaceGroups>).
     */
    fun fromSe4Xml(xml: String): List<Category> {
        val doc = runCatching {
            val f = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            f.isExpandEntityReferences = false
            f.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(xml)))
        }.getOrNull() ?: return emptyList()
        val root = doc.documentElement ?: return emptyList()
        if (xml.contains("<MultipleSearchAndReplaceList>")) {
            val list = child(root, "MultipleSearchAndReplaceList") ?: return emptyList()
            return children(list, "Group").map { g ->
                Category(
                    name = text(g, "Name") ?: "",
                    active = true,
                    rules = children(g, "MultipleSearchAndReplaceItem").map { item ->
                        Rule(
                            find = text(item, "FindWhat") ?: "",
                            replaceWith = text(item, "ReplaceWith") ?: "",
                            description = text(item, "Description") ?: "",
                            active = xmlBool(text(item, "Enabled")),
                            type = se4Type(text(item, "SearchType") ?: "Normal")
                        )
                    }
                )
            }
        }
        val groupsRoot = descendants(root).firstOrNull { local(it) == "MultipleSearchAndReplaceGroups" } ?: return emptyList()
        val out = ArrayList<Category>()
        for (g in elements(groupsRoot).filter { local(it).contains("Group") }) {
            val name = text(g, "Name") ?: ""
            val active = xmlBool(text(g, "Enabled", "IsActive", "Active"))
            val container = elements(g).firstOrNull { local(it) == "Rules" } ?: g
            val rules = elements(container)
                .filter { local(it) == "MultipleSearchAndReplaceSetting" || local(it) == "Rule" }
                .mapNotNull { r ->
                    val find = text(r, "FindWhat", "Find") ?: ""
                    if (find.isEmpty()) null else Rule(
                        find = find,
                        replaceWith = text(r, "ReplaceWith") ?: "",
                        description = text(r, "Description") ?: "",
                        active = xmlBool(text(r, "Enabled", "IsActive", "Active")),
                        type = se4Type(text(r, "SearchType"))
                    )
                }
            if (rules.isEmpty()) continue
            // imported categories come in switched on (RuleTreeNodeList)
            out += Category(name.ifEmpty { "Subtitle Edit 4" }, true, rules)
        }
        return out
    }

    private fun se4Type(s: String?) = when (s) {
        "CaseSensitive" -> Type.CaseSensitive
        "RegularExpression" -> Type.RegularExpression
        else -> Type.CaseInsensitive
    }

    /** bool.TryParse. */
    private fun xmlBool(s: String?) = s?.trim()?.equals("true", ignoreCase = true) == true

    private fun local(e: org.w3c.dom.Element): String = e.localName ?: e.tagName.substringAfter(':')

    private fun elements(parent: org.w3c.dom.Element): List<org.w3c.dom.Element> {
        val out = ArrayList<org.w3c.dom.Element>()
        val nodes = parent.childNodes
        for (k in 0 until nodes.length) (nodes.item(k) as? org.w3c.dom.Element)?.let { out += it }
        return out
    }

    private fun descendants(e: org.w3c.dom.Element): Sequence<org.w3c.dom.Element> = sequence {
        for (c in elements(e)) { yield(c); yieldAll(descendants(c)) }
    }

    private fun child(parent: org.w3c.dom.Element, name: String) = elements(parent).firstOrNull { local(it) == name }
    private fun children(parent: org.w3c.dom.Element, name: String) = elements(parent).filter { local(it) == name }
    private fun text(parent: org.w3c.dom.Element, vararg names: String): String? {
        for (n in names) child(parent, n)?.let { return it.textContent }
        return null
    }

    /** What a file holds, by what it looks like (the import of MultipleReplaceViewModel). */
    fun import(fileName: String, content: String): List<Category> = when {
        fileName.endsWith(".csv", ignoreCase = true) -> fromCsv(content)
        content.contains("<MultipleSearchAndReplaceList>") || content.contains("<MultipleSearchAndReplaceGroups>") -> fromSe4Xml(content)
        else -> fromJson(content).map { it.copy(active = true) }
    }
}
