package com.abdulrahman.hardsubocr.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abdulrahman.hardsubocr.core.FindReplace
import com.abdulrahman.hardsubocr.core.MultiReplace
import com.abdulrahman.hardsubocr.core.NetRegex
import com.abdulrahman.hardsubocr.core.SeRegex
import com.abdulrahman.hardsubocr.ui.theme.swashTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 3.0.28: the multiple replace rules, kept in the app's files as Subtitle Edit keeps them in its settings. */
object ReplaceRules {
    private const val FILE = "multiple_replace.json"

    /** The rules; none yet: one empty category, as Subtitle Edit starts (AddDefaultCategoryIfNone). */
    fun load(ctx: Context): List<MultiReplace.Category> =
        runCatching { File(ctx.filesDir, FILE).takeIf { it.exists() }?.readText()?.let { MultiReplace.fromJson(it) } }.getOrNull()
            ?.takeIf { it.isNotEmpty() } ?: listOf(MultiReplace.Category("افتراضي"))

    fun save(ctx: Context, cats: List<MultiReplace.Category>) {
        runCatching { File(ctx.filesDir, FILE).writeText(MultiReplace.toJson(cats)) }
    }
}

/** Subtitle Edit's kinds of rule and search, in its words. */
internal val MultiReplace.Type.title: String
    get() = when (this) {
        MultiReplace.Type.CaseInsensitive -> "عادي"
        MultiReplace.Type.CaseSensitive -> "حساس لحالة الأحرف"
        MultiReplace.Type.RegularExpression -> "تعبير نمطي"
    }

// ============================================================================ multiple replace

/**
 * 3.0.28: Subtitle Edit's «Multiple replace» page: the categories of rules on one side, what they do
 * to the subtitle on the other (a line each, before and after, ticked to apply), recomputed as the
 * rules change. «Apply» changes the ticked lines as one undo step and stays, as Subtitle Edit's does.
 */
@Composable
fun MultipleReplacePage(vm: MainViewModel, onClose: () -> Unit) {
    val ed = vm.editor
    val ctx = LocalContext.current
    val chrome = LocalChrome.current
    val scope = rememberCoroutineScope()
    val cats = remember { ReplaceRules.load(ctx).toMutableStateList() }
    var preview by remember { mutableStateOf<MultiReplace.Preview?>(null) }
    // a line unticked stays unticked while the same fix comes back (SE: the unticked set)
    val unticked = remember { mutableStateMapOf<Triple<Int, String, String>, Boolean>() }
    var tab by rememberSaveable { mutableStateOf(0) }
    var editing by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var renaming by remember { mutableStateOf<Int?>(null) }
    var menu by remember { mutableStateOf(false) }

    BackHandler(onBack = onClose)

    // the rules saved as they change; the preview made again (off the main thread, as SE's timer does)
    LaunchedEffect(cats.toList()) {
        delay(300)
        val snapshot = cats.toList()
        withContext(Dispatchers.IO) { ReplaceRules.save(ctx, snapshot) }
    }
    LaunchedEffect(cats.toList(), ed.cues.toList()) {
        delay(150)
        val texts = ed.texts()
        val rules = cats.toList()
        preview = withContext(Dispatchers.Default) { MultiReplace.preview(texts, rules) }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val got = withContext(Dispatchers.IO) {
                runCatching {
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.toString(Charsets.UTF_8)
                    MultiReplace.import(com.abdulrahman.hardsubocr.data.Saf.displayName(ctx, uri), text)
                }
            }
            val list = got.getOrNull()
            vm.message = when {
                got.isFailure -> "تعذر استيراد القواعد: ${got.exceptionOrNull()?.message}"
                list.isNullOrEmpty() -> "لا توجد قواعد استبدال في الملف"
                else -> { cats.addAll(list); "استُورد ${list.size} مجموعة" }
            }
        }
    }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) writeText(ctx, uri, MultiReplace.toJson(cats.toList()), bom = false) { vm.message = it }
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        // UTF-8 with BOM so Excel reads non-Latin rules (as Subtitle Edit writes it)
        if (uri != null) writeText(ctx, uri, MultiReplace.toCsv(cats.toList()), bom = true) { vm.message = it }
    }

    val fixes = preview?.fixes.orEmpty()
    val ticked = fixes.filter { unticked[Triple(it.index, it.before, it.after)] != true }

    val header: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(top = chrome.top + 4.dp, start = 8.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
            Column(Modifier.weight(1f)) {
                Text(swashTitle("استبدال متعدد"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Hint("${fixes.size} سطر سيتغير من ${ed.cues.size}", maxLines = 1)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "المزيد") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("استيراد قواعد…") }, onClick = { menu = false; importer.launch(arrayOf("*/*")) })
                    DropdownMenuItem(text = { Text("تصدير (Subtitle Edit .template)") }, onClick = { menu = false; exportJson.launch("SE_Replace_Rules.template") })
                    DropdownMenuItem(text = { Text("تصدير CSV") }, onClick = { menu = false; exportCsv.launch("SE_Replace_Rules.csv") })
                }
            }
        }
    }

    val rulesList: @Composable (Modifier) -> Unit = { mod ->
        LazyColumn(mod, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = chrome.bottom + 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "how") {
                // the patterns isolated left to right (U+2066 … U+2069), so "$1" does not read "1$"
                Hint("تمرّ كل الأسطر على كل قاعدة مفعّلة بالترتيب، وتعمل كل قاعدة على ما تركته التي قبلها. مثال: «تعبير نمطي» يبحث عن \u2066 +([.؟!،])\u2069 ويستبدل بـ \u2066$1\u2069 يزيل المسافة قبل علامة الترقيم.")
            }
            cats.forEachIndexed { ci, cat ->
                item(key = "cat$ci") {
                    CategoryCard(
                        cat, ci, preview?.errors.orEmpty(),
                        onActive = { cats[ci] = cat.copy(active = it) },
                        onRule = { ri -> editing = ci to ri },
                        onRuleActive = { ri, on -> cats[ci] = cat.copy(rules = cat.rules.mapIndexed { k, r -> if (k == ri) r.copy(active = on) else r }) },
                        onAdd = { editing = ci to -1 },
                        onRename = { renaming = ci },
                        onDelete = { cats.removeAt(ci); if (cats.isEmpty()) cats.add(MultiReplace.Category("افتراضي")) }
                    )
                }
            }
            item(key = "newCat") {
                OutlinedButton(onClick = { cats.add(MultiReplace.Category("مجموعة ${cats.size + 1}")); renaming = cats.size - 1 }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text("مجموعة جديدة")
                }
            }
        }
    }

    val previewList: @Composable (Modifier) -> Unit = { mod ->
        Column(mod) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${ticked.size} من ${fixes.size} محدد", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { unticked.clear() }, enabled = fixes.isNotEmpty()) { Text("الكل") }
                TextButton(onClick = { fixes.forEach { unticked[Triple(it.index, it.before, it.after)] = true } }, enabled = fixes.isNotEmpty()) { Text("لا شيء") }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (fixes.isEmpty()) item(key = "none") { CenterNote(if (preview == null) "…" else "لا تغيّر القواعد المفعّلة أي سطر.") }
                items(fixes, key = { "${it.index}" }) { f ->
                    val key = Triple(f.index, f.before, f.after)
                    FixRow(f, unticked[key] != true) { on -> if (on) unticked.remove(key) else unticked[key] = true }
                }
            }
            Button(
                onClick = {
                    val n = ed.applyFixes(ticked)
                    vm.message = "استُبدل في $n سطر"
                },
                enabled = ticked.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = chrome.bottom + 8.dp).height(50.dp),
                shape = RoundedCornerShape(16.dp)
            ) { Text("تطبيق على ${ticked.size} سطر", fontWeight = FontWeight.Bold) }
        }
    }

    Box(Modifier.fillMaxSize().padding(start = chrome.start).imePadding()) {
        if (chrome.twoPane) {
            Column(Modifier.fillMaxSize()) {
                header()
                Row(Modifier.weight(1f)) {
                    rulesList(Modifier.weight(1f).fillMaxHeight())
                    previewList(Modifier.weight(1f).fillMaxHeight())
                }
            }
        } else {
            Column(Modifier.fillMaxSize().widthIn(max = COLUMN_MAX).align(Alignment.TopCenter)) {
                header()
                Segmented(listOf(0 to "القواعد", 1 to "المعاينة ${fixes.size}"), tab, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) { tab = it }
                if (tab == 0) rulesList(Modifier.weight(1f).fillMaxWidth()) else previewList(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }

    val edit = editing
    val editCat = edit?.let { cats.getOrNull(it.first) }
    if (edit != null && editCat != null) {
        val (ci, ri) = edit
        val cat = editCat
        RuleDialog(
            rule = cat.rules.getOrNull(ri),
            onDismiss = { editing = null },
            onSave = { r ->
                cats[ci] = cat.copy(rules = if (ri < 0) cat.rules + r else cat.rules.mapIndexed { k, old -> if (k == ri) r else old })
                editing = null
            },
            onDelete = if (ri >= 0) ({ cats[ci] = cat.copy(rules = cat.rules.filterIndexed { k, _ -> k != ri }); editing = null }) else null
        )
    }
    val renameAt = renaming
    val renameCat = renameAt?.let { cats.getOrNull(it) }
    if (renameAt != null && renameCat != null) {
        val ci = renameAt
        val cat = renameCat
        var name by remember(ci) { mutableStateOf(cat.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(swashTitle("اسم المجموعة")) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, shape = RoundedCornerShape(14.dp)) },
            confirmButton = { TextButton(onClick = { cats[ci] = cat.copy(name = name.trim().ifEmpty { cat.name }); renaming = null }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("إلغاء") } }
        )
    }
}

private fun writeText(ctx: Context, uri: Uri, text: String, bom: Boolean, onMessage: (String) -> Unit) {
    val ok = runCatching {
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
            if (bom) out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            out.write(text.toByteArray(Charsets.UTF_8))
        }
    }.isSuccess
    onMessage(if (ok) "حُفظت القواعد" else "تعذر حفظ الملف")
}

@Composable
private fun CategoryCard(
    cat: MultiReplace.Category,
    ci: Int,
    errors: Map<Pair<Int, Int>, String>,
    onActive: (Boolean) -> Unit,
    onRule: (Int) -> Unit,
    onRuleActive: (Int, Boolean) -> Unit,
    onAdd: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().glassCard(RoundedCornerShape(22.dp)).padding(bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Switch(cat.active, onActive)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(cat.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Hint("${cat.rules.size} قاعدة" + if (cat.active) "" else " • متوقفة", maxLines = 1)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "المجموعة") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("إعادة التسمية") }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("حذف المجموعة", color = scheme.error) }, onClick = { menu = false; confirm = true })
                }
            }
        }
        cat.rules.forEachIndexed { ri, r ->
            val err = errors[ci to ri]
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onRule(ri) }
                    .padding(start = 6.dp, end = 14.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(r.active, { onRuleActive(ri, it) })
                Column(Modifier.weight(1f)) {
                    // a pattern reads left to right (LRI), plain text by its first letter (FSI)
                    val iso = if (r.type == MultiReplace.Type.RegularExpression) "\u2066" else "\u2068"
                    Text(
                        "«$iso${r.find}\u2069» ← «$iso${r.replaceWith}\u2069»",
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (r.active && cat.active) scheme.onSurface else scheme.onSurfaceVariant
                    )
                    val tags = listOfNotNull(r.type.title, if (r.isWholeWordActive) "كلمة كاملة" else null, r.description.ifBlank { null })
                    Hint(tags.joinToString(" • "), maxLines = 1)
                    if (err != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, null, Modifier.size(14.dp), tint = scheme.error)
                        Spacer(Modifier.width(4.dp))
                        Text(err, color = scheme.error, fontSize = 12.sp, maxLines = 2)
                    }
                }
            }
        }
        TextButton(onClick = onAdd, modifier = Modifier.padding(start = 8.dp)) {
            Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("قاعدة")
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(swashTitle("حذف «${cat.name}»؟")) },
        text = { Text("تُحذف المجموعة و${cat.rules.size} قاعدة فيها.") },
        confirmButton = { TextButton(onClick = { confirm = false; onDelete() }) { Text("حذف", color = scheme.error) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("إلغاء") } }
    )
}

@Composable
private fun FixRow(f: MultiReplace.Fix, on: Boolean, onChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.75f))
            .clickable { onChange(!on) }
            .padding(end = 12.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Checkbox(on, onChange)
        Column(Modifier.weight(1f).padding(top = 10.dp)) {
            Text("${f.index + 1}", color = scheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text(f.before, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content), color = scheme.onSurfaceVariant)
            Text(f.after, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content), fontWeight = FontWeight.SemiBold)
            Hint(f.hits.joinToString(" + "), maxLines = 1)
        }
    }
}

/** One rule: what to find, what to put, its kind, «whole word» (plain kinds only), on or off. */
@Composable
private fun RuleDialog(rule: MultiReplace.Rule?, onDismiss: () -> Unit, onSave: (MultiReplace.Rule) -> Unit, onDelete: (() -> Unit)?) {
    var find by remember { mutableStateOf(rule?.find ?: "") }
    var replace by remember { mutableStateOf(rule?.replaceWith ?: "") }
    var description by remember { mutableStateOf(rule?.description ?: "") }
    var type by remember { mutableStateOf(rule?.type ?: MultiReplace.Type.CaseInsensitive) }
    var whole by remember { mutableStateOf(rule?.wholeWord ?: false) }
    var active by remember { mutableStateOf(rule?.active ?: true) }
    val error = remember(find, type) {
        if (type != MultiReplace.Type.RegularExpression || find.isEmpty()) null
        else runCatching { NetRegex(SeRegex.fixNewLine(find), multiline = true) }.exceptionOrNull()?.message?.lineSequence()?.firstOrNull()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(swashTitle(if (rule == null) "قاعدة جديدة" else "القاعدة")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(find, { find = it }, label = { Text("بحث عن") }, isError = error != null, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                if (error != null) Text("تعبير نمطي غير صالح: $error", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                OutlinedTextField(replace, { replace = it }, label = { Text("استبدال بـ") }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it }, label = { Text("وصف") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                Segmented(MultiReplace.Type.entries.map { it to it.title }, type, modifier = Modifier.fillMaxWidth()) { type = it }
                if (type == MultiReplace.Type.RegularExpression) Hint("صيغة .NET كما في Subtitle Edit: \u2066$1\u2069 و\u2066${'$'}{name}\u2069 للمجموعات، و\u2066\\n\u2069 لفاصل السطر، و\u2066\\u \\l \\U \\L \\E\u2069 لحالة الأحرف.")
                SwitchRow("كلمة كاملة", if (type == MultiReplace.Type.RegularExpression) "للتعبير النمطي ‎\\b‎ خاص به" else null, whole, enabled = type != MultiReplace.Type.RegularExpression) { whole = it }
                SwitchRow("مفعّلة", null, active) { active = it }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(MultiReplace.Rule(find, replace, description, active, type, whole)) },
                enabled = find.isNotEmpty() && error == null
            ) { Text("حفظ") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("إلغاء") }
            }
        }
    )
}

// ============================================================================ find and replace

/**
 * 3.0.28: Subtitle Edit's find and replace, under the editor's bar: «Find next» / «previous» walk the
 * lines from where the last match was (or the open line), «Replace» changes the match found and goes
 * on, «Replace all» changes the lines from the open one to the end and asks before going on from the
 * top (both one undo step). Past the end, it asks before starting again from the top.
 */
@Composable
fun FindReplacePanel(vm: MainViewModel) {
    val ed = vm.editor
    var search by rememberSaveable { mutableStateOf("") }
    var replace by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(FindReplace.Mode.CaseInsensitive) }
    var whole by rememberSaveable { mutableStateOf(false) }
    var wrap by remember { mutableStateOf<String?>(null) }
    var wrapAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val finder = remember(mode, whole) { FindReplace(mode, whole) }
    val count = remember(search, mode, whole, ed.cues.toList()) { if (search.isEmpty()) 0 else finder.count(search, ed.texts()) }

    fun show(f: FindReplace.Found?) {
        ed.findHit = f
        if (f != null) ed.selected = f.line
    }

    fun next(fromTop: Boolean = false) {
        val hit = ed.findHit
        val line = if (fromTop) 0 else hit?.line ?: (ed.selected ?: 0)
        val index = if (fromTop) 0 else hit?.let { it.index + it.text.length } ?: 0
        val f = finder.findNext(search, ed.texts(), line, index)
        if (f != null) { show(f); return }
        if (line == 0 && index == 0) { vm.message = "لم يُعثر على «$search»"; show(null); return }
        wrap = "لم يُعثر على «$search» حتى آخر سطر. هل تتابع من البداية؟"
        wrapAction = { next(fromTop = true) }
    }

    fun previous() {
        val hit = ed.findHit
        val line = hit?.line ?: (ed.selected ?: (ed.cues.size - 1))
        val index = hit?.let { it.index - 1 } ?: (ed.cues.getOrNull(line)?.e?.text?.length ?: 0) - 1
        val f = finder.findPrevious(search, ed.texts(), line, index)
        if (f != null) show(f) else vm.message = "لم يُعثر على «$search» قبل هذا"
    }

    fun replaceOne() {
        val hit = ed.findHit
        if (hit != null) {
            val texts = ed.texts()
            val done = texts.getOrNull(hit.line)?.let { finder.replaceOne(it, hit, search, replace) }
            if (done != null) {
                ed.setTexts(texts.mapIndexed { k, t -> if (k == hit.line) done.first else t })
                val f = finder.findNext(search, ed.texts(), hit.line, done.second)
                show(f)
                if (f == null) vm.message = "استُبدل. لا تطابق بعده."
                return
            }
        }
        next()
    }

    fun replaceAll() {
        val start = ed.findHit?.line ?: (ed.selected ?: 0)
        val lines = ed.texts().toMutableList()
        val n = finder.replaceAll(search, replace, lines, start)
        ed.setTexts(lines)
        show(null)
        if (start > 0) {
            wrap = (if (n > 0) "استُبدل $n حتى آخر سطر. " else "لا تطابق حتى آخر سطر. ") + "هل تتابع من البداية؟"
            wrapAction = {
                val again = ed.texts().toMutableList()
                val m = finder.replaceAll(search, replace, again, 0, start)
                ed.setTexts(again, joinLast = n > 0)
                vm.message = "استُبدل ${n + m}"
            }
        } else vm.message = "استُبدل $n"
    }

    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            search, { search = it; ed.findHit = null },
            placeholder = { Text("بحث عن") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            supportingText = if (search.isNotEmpty()) ({ Text("$count تطابق") }) else null
        )
        OutlinedTextField(replace, { replace = it }, placeholder = { Text("استبدال بـ") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        Segmented(FindReplace.Mode.entries.map { it to it.title }, mode, modifier = Modifier.fillMaxWidth()) { mode = it; ed.findHit = null }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(whole && mode != FindReplace.Mode.RegularExpression, { whole = it; ed.findHit = null }, enabled = mode != FindReplace.Mode.RegularExpression)
            Text("كلمة كاملة", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { previous() }, enabled = search.isNotEmpty()) { Text("السابق") }
            TextButton(onClick = { next() }, enabled = search.isNotEmpty()) { Text("التالي") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { replaceOne() }, enabled = search.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("استبدال") }
            Button(onClick = { replaceAll() }, enabled = search.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("استبدال الكل") }
        }
    }

    wrap?.let { msg ->
        AlertDialog(
            onDismissRequest = { wrap = null; wrapAction = null },
            title = { Text(swashTitle("المتابعة من البداية")) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { val a = wrapAction; wrap = null; wrapAction = null; a?.invoke() }) { Text("نعم") } },
            dismissButton = { TextButton(onClick = { wrap = null; wrapAction = null }) { Text("لا") } }
        )
    }
}

internal val FindReplace.Mode.title: String
    get() = when (this) {
        FindReplace.Mode.CaseInsensitive -> "عادي"
        FindReplace.Mode.CaseSensitive -> "حساس لحالة الأحرف"
        FindReplace.Mode.RegularExpression -> "تعبير نمطي"
    }

/** The match found, lit in its line's text (no focus needed). */
internal fun findHighlight(hit: FindReplace.Found?, line: Int, text: String, color: androidx.compose.ui.graphics.Color): androidx.compose.ui.text.input.VisualTransformation {
    if (hit == null || hit.line != line || hit.index + hit.text.length > text.length || text.substring(hit.index, hit.index + hit.text.length) != hit.text) {
        return androidx.compose.ui.text.input.VisualTransformation.None
    }
    return androidx.compose.ui.text.input.VisualTransformation { s ->
        val b = androidx.compose.ui.text.AnnotatedString.Builder(s)
        if (hit.index + hit.text.length <= s.length) {
            b.addStyle(androidx.compose.ui.text.SpanStyle(background = color), hit.index, hit.index + hit.text.length)
        }
        androidx.compose.ui.text.input.TransformedText(b.toAnnotatedString(), androidx.compose.ui.text.input.OffsetMapping.Identity)
    }
}

