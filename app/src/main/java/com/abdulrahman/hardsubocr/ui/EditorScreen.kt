package com.abdulrahman.hardsubocr.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abdulrahman.hardsubocr.core.Rtl
import com.abdulrahman.hardsubocr.core.SubEdit
import com.abdulrahman.hardsubocr.core.Timestamps
import com.abdulrahman.hardsubocr.ui.theme.Amber
import com.abdulrahman.hardsubocr.ui.theme.swashTitle
import java.util.Locale

/**
 * 3.0.26: the editor tab. Nothing open: the last job's results to open, or an SRT file. A subtitle
 * open: its cues, each over the picture it was read from, so a reading is checked against what was on
 * the screen — not against the video. A phone lists them, the chosen one opening in place to edit;
 * a wide screen has the list and the chosen cue side by side. The start button saves.
 */
@Composable
fun EditorTab(vm: MainViewModel) {
    val ed = vm.editor
    val openSrt = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ed.openFile(uri) { vm.message = it }
    }
    AnimatedContent(ed.open, transitionSpec = { Motion.fadeThrough() }, label = "editorOpen") { isOpen ->
        if (isOpen) EditorWorkspace(vm) else EditorStart(vm, onOpenFile = { openSrt.launch(arrayOf("application/x-subrip", "text/plain", "application/octet-stream", "*/*")) })
    }
}

// ============================================================================ nothing open

@Composable
private fun EditorStart(vm: MainViewModel, onOpenFile: () -> Unit) {
    val chrome = LocalChrome.current
    val results = vm.outputs().withIndex().filter { it.value.entries.isNotEmpty() }
    Box(Modifier.fillMaxSize().padding(start = chrome.start), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = COLUMN_MAX).fillMaxSize(),
            contentPadding = PaddingValues(top = chrome.top + 8.dp, bottom = chrome.bottom)
        ) {
            item(key = "header") { TabHeader("التحرير", "طابق كل سطر بصورته وعدّله", modifier = Modifier.reveal(0)) }
            if (results.isNotEmpty()) item(key = "results") {
                SectionCard("من آخر استخراج", "🎞", cardPad.reveal(1)) {
                    results.forEachIndexed { k, (i, o) ->
                        if (k > 0) Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
                                .clickable { vm.openInEditor(i) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${o.name}⁦.srt⁩", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Hint(
                                    "${o.entries.size} مقطع • " + when {
                                        o.imagesDeleted -> "الصور محذوفة"
                                        o.images.isNotEmpty() -> "${o.imageCount.takeIf { it > 0 } ?: ""} صورة".trim()
                                        else -> "بلا صور"
                                    },
                                    maxLines = 1
                                )
                            }
                            FilledTonalButton(onClick = { vm.openInEditor(i) }) { Text("فتح") }
                        }
                    }
                }
            }
            item(key = "file") {
                SectionCard("فتح ملف ترجمة", "📄", cardPad.reveal(2)) {
                    Hint("ملف SRT من أي مكان. بعد فتحه اربطه بمجلد صوره («اسم الفيديو_RGBImages») لترى صورة كل سطر بجانبه.")
                    Spacer(Modifier.height(10.dp))
                    FilledTonalButton(onClick = onOpenFile, modifier = Modifier.fillMaxWidth()) {
                        Icon(AppIcons.FileOpen, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("اختيار ملف SRT")
                    }
                }
            }
            item(key = "how") {
                SectionCard("كيف تراجع", "🔍", cardPad.reveal(3)) {
                    HowLine("1", "كل سطر فوق صورته: الصورة هي ما كان على الشاشة في وقته، فلا حاجة للفيديو.")
                    HowLine("2", "«للمراجعة» يجمع ما يستحق نظرة: بلا نص، بلا حروف عربية، قصير جدًا، متداخل، أو أكثر من سطرين.")
                    HowLine("3", "دمج وتقسيم وإدراج وحذف، وتعديل الوقت أو مطابقته بوقت الصورة. كل خطوة يمكن التراجع عنها.")
                    HowLine("4", "زر الحفظ أسفل الشاشة يكتب الملف بإعدادات SRT، ومعها اتجاه السطر العربي الذي تختاره هنا.")
                }
            }
        }
    }
}

@Composable
private fun HowLine(n: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(24.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center
        ) { Text(n, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

// ============================================================================ a subtitle open

@Composable
private fun EditorWorkspace(vm: MainViewModel) {
    val ed = vm.editor
    val chrome = LocalChrome.current
    val context = LocalContext.current
    var filter by rememberSaveable { mutableStateOf(0) }  // 0 all, 1 to review
    var searching by rememberSaveable { mutableStateOf(false) }
    var confirmClose by remember { mutableStateOf(false) }
    var rtlDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // 3.0.28: the multiple replace page, over the list
    var page by rememberSaveable { mutableStateOf(0) }
    if (page == 1) {
        MultipleReplacePage(vm, onClose = { page = 0 })
        return
    }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) ed.linkImages(com.abdulrahman.hardsubocr.data.Saf.folderFromTree(context, uri))
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ed.linkVideo(uri)
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
        if (uri != null) ed.saveAs(uri, onSaved = { u, e -> vm.editorSaved(u, e) }, onError = { vm.message = it })
    }
    val save = { if (!vm.saveEditor()) saveAs.launch("${ed.name}.srt") }

    // back: the marks go first, then the find panel, the open cue, then the file (asking if it changed)
    BackHandler(enabled = true) {
        when {
            ed.marking -> ed.endMarking()
            searching -> { searching = false; ed.findHit = null }
            ed.selected != null && !chrome.twoPane -> ed.selected = null
            ed.dirty -> confirmClose = true
            else -> ed.close()
        }
    }

    val review by remember { derivedStateOf { ed.cues.indices.filter { ed.flags(it).isNotEmpty() } } }
    val shown by remember { derivedStateOf { if (filter == 1) review else ed.cues.indices.toList() } }

    val bar: @Composable () -> Unit = {
        EditorBar(
            vm, review = review.size, filter = filter, onFilter = { filter = it },
            searching = searching,
            onSearch = { searching = !searching; if (!searching) ed.findHit = null },
            onClose = { if (ed.dirty) confirmClose = true else ed.close() },
            onSaveAs = { saveAs.launch("${ed.name}.srt") },
            onShare = {
                if (ed.dirty || ed.uri == null) save()
                ed.uri?.let { shareSrt(context, it) }
            },
            onLink = { pickImages.launch(null) },
            onRtl = { rtlDialog = true },
            onMultipleReplace = { page = 1 },
            onDeleteMarked = { confirmDelete = true },
            onVideo = { if (ed.video == null) pickVideo.launch(arrayOf("video/*")) else ed.unlinkVideo() }
        )
    }

    if (chrome.twoPane) {
        Row(Modifier.fillMaxSize().padding(start = chrome.start)) {
            Column(Modifier.weight(0.46f).fillMaxHeight()) {
                bar()
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = chrome.bottom)
                ) {
                    items(shown, key = { ed.cues[it].id }) { i ->
                        CueRow(vm, i, Modifier.animateItem().padding(horizontal = 12.dp, vertical = 4.dp))
                    }
                    if (shown.isEmpty()) item(key = "none") { EmptyFilter(filter) }
                }
            }
            Column(Modifier.weight(0.54f).fillMaxHeight().padding(top = chrome.top + 16.dp, bottom = chrome.bottom, end = 16.dp, start = 4.dp)) {
                // 3.0.28: the video above the open line
                VideoPane(vm, Modifier.fillMaxWidth().padding(bottom = 8.dp))
                val sel = ed.selected
                AnimatedContent(sel?.let { ed.cues.getOrNull(it)?.id }, modifier = Modifier.weight(1f), transitionSpec = { Motion.fadeThrough() }, label = "cueDetail") { id ->
                    val i = ed.cues.indexOfFirst { it.id == id }
                    if (i < 0) DetailPlaceholder(ed.pics.isEmpty(), onLink = { pickImages.launch(null) })
                    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()) {
                        CueEditor(vm, i, big = true)
                    }
                }
            }
        }
    } else {
        val listState = rememberLazyListState()
        Box(Modifier.fillMaxSize().padding(start = chrome.start), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = COLUMN_MAX).fillMaxSize()) {
                bar()
                // 3.0.28: the video, fixed above the lines
                VideoPane(vm, Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth().imePadding(),
                    state = listState,
                    contentPadding = PaddingValues(top = 4.dp, bottom = chrome.bottom)
                ) {
                    items(shown, key = { ed.cues[it].id }) { i ->
                        CueCard(vm, i, Modifier.animateItem().padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                    if (shown.isEmpty()) item(key = "none") { EmptyFilter(filter) }
                }
            }
        }
        // the chosen cue comes to the top of the list when it opens
        LaunchedEffect(ed.selected) {
            val sel = ed.selected ?: return@LaunchedEffect
            val pos = shown.indexOf(sel)
            if (pos >= 0) listState.animateScrollToItem(pos)
        }
    }

    if (confirmClose) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text(swashTitle("تعديلات غير محفوظة")) },
            text = { Text("هل تحفظ التعديلات على «${ed.name}» قبل إغلاقه؟") },
            confirmButton = { TextButton(onClick = { confirmClose = false; if (vm.saveEditor()) ed.close() else saveAs.launch("${ed.name}.srt") }) { Text("حفظ") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmClose = false }) { Text("إلغاء") }
                    TextButton(onClick = { confirmClose = false; ed.close() }) { Text("إغلاق دون حفظ") }
                }
            }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(swashTitle("حذف ${ed.marked.size} سطر؟")) },
            text = { Text("تُحذف الأسطر المحددة، ويمكن التراجع عن ذلك.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; ed.deleteMarked() }) { Text("حذف", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("إلغاء") } }
        )
    }
    if (rtlDialog) {
        // Subtitle Edit's right-to-left tools on every line at once (one undo step)
        AlertDialog(
            onDismissRequest = { rtlDialog = false },
            title = { Text(swashTitle("اتجاه النص في كل الأسطر")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Hint("كما في Subtitle Edit: تُطبَّق على نص كل سطر، ويمكن التراجع عنها. للسطر الواحد استعمل «اتجاه» في السطر نفسه.")
                    RtlTool.entries.forEach { t ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
                                .clickable { rtlDialog = false; ed.rtlTool(null, t) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(t.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            Hint(t.note)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { rtlDialog = false }) { Text("إلغاء") } }
        )
    }
}

/** The bar over the list: the file, what it holds, undo / redo, the filter, and the file's menu. */
@Composable
private fun EditorBar(
    vm: MainViewModel,
    review: Int,
    filter: Int,
    onFilter: (Int) -> Unit,
    searching: Boolean,
    onSearch: () -> Unit,
    onClose: () -> Unit,
    onSaveAs: () -> Unit,
    onShare: () -> Unit,
    onLink: () -> Unit,
    onRtl: () -> Unit,
    onMultipleReplace: () -> Unit,
    onDeleteMarked: () -> Unit,
    onVideo: () -> Unit
) {
    val ed = vm.editor
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    var markMenu by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = LocalChrome.current.top + 4.dp, bottom = 6.dp, start = 8.dp, end = 8.dp)
    ) {
        // 3.0.28: lines picked by hand — Subtitle Edit's selected lines and its «(selected lines)» tools
        AnimatedVisibility(ed.marking, enter = Motion.expandIn(), exit = Motion.collapseOut()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { ed.endMarking() }) { Icon(Icons.Filled.Close, "إلغاء التحديد") }
                Text("${ed.marked.size} محدد", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (ed.marked.size < ed.cues.size) TextButton(onClick = { ed.markAll() }) { Text("الكل") }
                else TextButton(onClick = { ed.markNone() }) { Text("لا شيء") }
                Box {
                    IconButton(onClick = { markMenu = true }, enabled = ed.marked.isNotEmpty()) { Icon(AppIcons.Direction, "اتجاه النص") }
                    DropdownMenu(markMenu, onDismissRequest = { markMenu = false }) {
                        RtlTool.entries.forEach { t ->
                            DropdownMenuItem(
                                text = { Column { Text(t.title + " (الأسطر المحددة)"); Text(t.note, fontSize = 11.sp, color = scheme.onSurfaceVariant) } },
                                onClick = { markMenu = false; ed.rtlToolMarked(t); vm.message = "«${t.title}» على ${ed.marked.size} سطر" }
                            )
                        }
                    }
                }
                IconButton(onClick = onDeleteMarked, enabled = ed.marked.isNotEmpty()) { Icon(Icons.Filled.Delete, "حذف المحدد", tint = scheme.error) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "إغلاق الملف") }
            Column(Modifier.weight(1f)) {
                Text("${ed.name}⁦.srt⁩", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedVisibility(ed.dirty) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).background(Amber, CircleShape)); Spacer(Modifier.width(6.dp))
                        }
                    }
                    Hint(
                        "${ed.cues.size} مقطع • " + when {
                            ed.picsLoading -> "تحميل الصور…"
                            ed.pics.isNotEmpty() -> "${ed.pics.size} صورة"
                            else -> "بلا صور"
                        },
                        maxLines = 1
                    )
                }
            }
            IconButton(onClick = { ed.undo() }, enabled = ed.canUndo) { Icon(AppIcons.Undo, "تراجع") }
            IconButton(onClick = { ed.redo() }, enabled = ed.canRedo) { Icon(AppIcons.Redo, "إعادة") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "المزيد") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("حفظ باسم…") }, leadingIcon = { Icon(AppIcons.Save, null) }, onClick = { menu = false; onSaveAs() })
                    DropdownMenuItem(text = { Text("مشاركة الملف") }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = { menu = false; onShare() })
                    DropdownMenuItem(
                        text = { Text(if (ed.imagesFolder == null) "ربط مجلد الصور…" else "تغيير مجلد الصور…") },
                        leadingIcon = { Icon(AppIcons.Image, null) }, onClick = { menu = false; onLink() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (ed.video == null) "ربط فيديو…" else "إغلاق الفيديو") },
                        leadingIcon = { Icon(AppIcons.VideoLink, null) }, onClick = { menu = false; onVideo() }
                    )
                    DropdownMenuItem(text = { Text("تحديد أسطر") }, leadingIcon = { Icon(AppIcons.Done, null) }, onClick = { menu = false; ed.startMarking(ed.selected ?: -1) })
                    DropdownMenuItem(text = { Text("تحديد الكل") }, leadingIcon = { Icon(AppIcons.Done, null) }, onClick = { menu = false; ed.markAll() })
                    DropdownMenuItem(text = { Text("اتجاه النص في كل الأسطر…") }, leadingIcon = { Icon(AppIcons.Direction, null) }, onClick = { menu = false; onRtl() })
                    DropdownMenuItem(text = { Text("بحث واستبدال") }, leadingIcon = { Icon(Icons.Filled.Search, null) }, onClick = { menu = false; if (!searching) onSearch() })
                    DropdownMenuItem(text = { Text("استبدال متعدد…") }, leadingIcon = { Icon(AppIcons.Sync, null) }, onClick = { menu = false; onMultipleReplace() })
                }
            }
        }
        ed.openNote?.let { note ->
            Row(
                Modifier
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.primary.copy(alpha = 0.12f))
                    .clickable { ed.openNote = null }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(note, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.Close, "إخفاء", Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Segmented(
                listOf(0 to "الكل ${ed.cues.size}", 1 to "للمراجعة $review"),
                filter,
                modifier = Modifier.weight(1f)
            ) { onFilter(it) }
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = onSearch) { Icon(if (searching) Icons.Filled.Close else Icons.Filled.Search, "بحث واستبدال") }
        }
        AnimatedVisibility(searching, enter = Motion.expandIn(), exit = Motion.collapseOut()) {
            FindReplacePanel(vm)
        }
    }
}

@Composable
private fun EmptyFilter(filter: Int) {
    CenterNote(
        when {
            filter == 1 -> "لا شيء للمراجعة: كل سطر فيه نص عربي بطول معقول، بلا تداخل."
            else -> "لا توجد مقاطع."
        }
    )
}

// ============================================================================ one cue

/** A cue on a phone: its picture, its times, its text; chosen, it opens in place to edit. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CueCard(vm: MainViewModel, i: Int, modifier: Modifier = Modifier) {
    val ed = vm.editor
    val cue = ed.cues.getOrNull(i) ?: return
    val selected = ed.selected == i && !ed.marking
    val marked = ed.marking && ed.isMarked(i)
    val scheme = MaterialTheme.colorScheme
    val ring by animateColorAsState(if (selected || marked) scheme.primary.copy(alpha = 0.7f) else Color.Transparent, Motion.quick(), label = "cueRing")
    Column(
        modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(24.dp))
            .border(1.5.dp, ring, RoundedCornerShape(24.dp))
            .animateContentSize(Motion.soft())
            // 3.0.28: a long press starts picking lines (Subtitle Edit's selection); then a tap picks
            .then(
                if (selected) Modifier
                else Modifier.combinedClickable(
                    onClick = { if (ed.marking) ed.toggleMark(i) else ed.selected = i },
                    onLongClick = { if (ed.marking) ed.toggleMark(i) else ed.startMarking(i) }
                )
            )
            .padding(10.dp)
    ) {
        if (selected) CueEditor(vm, i, big = false)
        else {
            val pic = ed.picFor(cue.e)
            if (pic != null) {
                SubPicture(pic, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
            CueMeta(i, cue.e, ed.flags(i), mark = if (ed.marking) marked else null)
            Spacer(Modifier.height(4.dp))
            CueText(cue.e.text)
        }
    }
}

/** A cue in the list beside the editor (wide screens): a small picture, its times and text. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CueRow(vm: MainViewModel, i: Int, modifier: Modifier = Modifier) {
    val ed = vm.editor
    val cue = ed.cues.getOrNull(i) ?: return
    val selected = ed.selected == i
    val marked = ed.marking && ed.isMarked(i)
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected || marked) scheme.primaryContainer.copy(alpha = 0.55f) else scheme.surfaceContainer.copy(alpha = 0.6f), Motion.quick(), label = "rowBg")
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .combinedClickable(
                onClick = { if (ed.marking) ed.toggleMark(i) else ed.selected = i },
                onLongClick = { if (ed.marking) ed.toggleMark(i) else ed.startMarking(i) }
            )
            .padding(8.dp)
    ) {
        val pic = ed.picFor(cue.e)
        if (pic != null) {
            SubPicture(pic, Modifier.fillMaxWidth(), widthPx = 640)
            Spacer(Modifier.height(6.dp))
        }
        CueMeta(i, cue.e, ed.flags(i), mark = if (ed.marking) marked else null)
        CueText(cue.e.text, maxLines = 2)
    }
}

@Composable
private fun CueMeta(i: Int, e: com.abdulrahman.hardsubocr.core.SubEntry, flags: Set<SubEdit.Flag>, mark: Boolean? = null) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (mark != null) {
            // picking lines: a round mark, filled when picked
            val fill by animateColorAsState(if (mark) scheme.primary else Color.Transparent, Motion.quick(), label = "markFill")
            Box(
                Modifier.size(22.dp).clip(CircleShape).background(fill).border(2.dp, if (mark) scheme.primary else scheme.outline, CircleShape),
                contentAlignment = Alignment.Center
            ) { if (mark) Icon(AppIcons.Done, null, Modifier.size(15.dp), tint = scheme.onPrimary) }
            Spacer(Modifier.width(8.dp))
        }
        Text(
            "${i + 1}", color = scheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp,
            modifier = Modifier.background(scheme.primary.copy(alpha = 0.14f), RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 1.dp)
        )
        Spacer(Modifier.width(8.dp))
        // times read left to right, as the file has them
        Text(
            "⁦${Timestamps.srt(e.startMs)} → ${Timestamps.srt(e.endMs)}⁩",
            style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.weight(1f)
        )
        Text(String.format(Locale.US, "%.1f ث", (e.endMs - e.startMs) / 1000.0), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
    }
    if (flags.isNotEmpty()) {
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            flags.take(2).forEach { f ->
                Row(
                    Modifier.background(Amber.copy(alpha = 0.15f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Warning, null, Modifier.size(12.dp), tint = Amber)
                    Spacer(Modifier.width(4.dp))
                    Text(f.label, color = Amber, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun CueText(text: String, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text.ifBlank { "—" },
        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
    )
}

/**
 * The cue being edited: its picture large, its text, its times (100 ms steps, or the picture's own),
 * and what can be done to it. [big]: the detail pane of a wide screen.
 */
@Composable
private fun CueEditor(vm: MainViewModel, i: Int, big: Boolean) {
    val ed = vm.editor
    val cue = ed.cues.getOrNull(i) ?: return
    val scheme = MaterialTheme.colorScheme
    val pic = ed.picFor(cue.e)
    var field by remember(cue.id) { mutableStateOf(TextFieldValue(cue.e.text, TextRange(cue.e.text.length))) }
    // undo / redo change the text from outside
    LaunchedEffect(cue.e.text) { if (field.text != cue.e.text) field = TextFieldValue(cue.e.text, TextRange(cue.e.text.length)) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (pic != null) SubPicture(pic, Modifier.fillMaxWidth(), widthPx = if (big) 1600 else 1080)
        else if (big) DetailNoPicture(ed.imagesFolder != null)
        CueMeta(i, cue.e, ed.flags(i))
        OutlinedTextField(
            field,
            { v -> field = v; ed.setText(i, v.text) },
            modifier = Modifier.fillMaxWidth(),
            // 3.0.28: the match of the find and replace, lit in place
            visualTransformation = findHighlight(ed.findHit, i, field.text, scheme.primary.copy(alpha = 0.32f)),
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content, fontSize = if (big) 19.sp else 17.sp),
            minLines = 2,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions.Default
        )
        // the line as a player that lays lines out left to right shows it: whether it needs a fix
        if (Rtl.hasRtlLetter(cue.e.text)) PlayerLine(cue.e.text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeStepper("البداية", cue.e.startMs, Modifier.weight(1f), onMinus = { ed.nudge(i, -100, 0) }, onPlus = { ed.nudge(i, 100, 0) })
            TimeStepper("النهاية", cue.e.endMs, Modifier.weight(1f), onMinus = { ed.nudge(i, 0, -100) }, onPlus = { ed.nudge(i, 0, 100) })
        }
        if (pic != null && (pic.startMs != cue.e.startMs || pic.endMs != cue.e.endMs)) {
            OutlinedButton(onClick = { ed.timesFromPicture(i) }, modifier = Modifier.fillMaxWidth()) {
                Icon(AppIcons.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text("وقت الصورة: ⁦${Timestamps.srt(pic.startMs)} → ${Timestamps.srt(pic.endMs)}⁩", maxLines = 1, fontSize = 13.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            CueAction(AppIcons.Merge, "دمج بالتالي", enabled = i < ed.cues.size - 1) { ed.mergeNext(i) }
            CueAction(AppIcons.Split, "تقسيم", enabled = cue.e.text.isNotBlank()) {
                val at = field.selection.start.takeIf { field.selection.collapsed && it in 1 until field.text.length }
                ed.split(i, at)
            }
            CueAction(AppIcons.Insert, "إدراج بعده") { ed.insertAfter(i) }
            Box {
                var dir by remember { mutableStateOf(false) }
                CueAction(AppIcons.Direction, "اتجاه") { dir = true }
                DropdownMenu(dir, onDismissRequest = { dir = false }) {
                    RtlTool.entries.forEach { t ->
                        DropdownMenuItem(
                            text = { Column { Text(t.title); Text(t.note, fontSize = 11.sp, color = scheme.onSurfaceVariant) } },
                            onClick = { dir = false; ed.rtlTool(i, t) }
                        )
                    }
                }
            }
            CueAction(Icons.Filled.Delete, "حذف", tint = scheme.error) { ed.delete(i) }
        }
        if (!big) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { ed.selected = (i - 1).coerceAtLeast(0) }, enabled = i > 0) { Text("→ السابق") }
                TextButton(onClick = { ed.selected = null }) { Text("تم") }
                TextButton(onClick = { ed.selected = (i + 1).coerceAtMost(ed.cues.size - 1) }, enabled = i < ed.cues.size - 1) { Text("التالي ←") }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                OutlinedButton(onClick = { ed.selected = (i - 1).coerceAtLeast(0) }, enabled = i > 0) { Text("→ السابق") }
                OutlinedButton(onClick = { ed.selected = (i + 1).coerceAtMost(ed.cues.size - 1) }, enabled = i < ed.cues.size - 1) { Text("التالي ←") }
            }
        }
    }
}

@Composable
private fun CueAction(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    val c = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .widthIn(min = 54.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = c)
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.sp, color = c, maxLines = 1)
    }
}

/** One cue's text as a player that lays lines out left to right shows it, in a player's box. */
@Composable
private fun PlayerLine(text: String) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Hint("في مشغّل يعرض من اليسار")
        Spacer(Modifier.height(4.dp))
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            Text(
                text,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            )
        }
    }
}

/** A time with a step down and up (100 ms). */
@Composable
private fun TimeStepper(label: String, ms: Long, modifier: Modifier = Modifier, onMinus: () -> Unit, onPlus: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.7f))
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            // in the reading order of a time: minus on the left, plus on the right, whatever the language
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepButton("−", onMinus)
                    Text(Timestamps.srt(ms), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(horizontal = 2.dp))
                    StepButton("+", onPlus)
                }
            }
        }
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun DetailPlaceholder(noPictures: Boolean, onLink: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(AppIcons.EditNote, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(10.dp))
        Text(swashTitle("اختر سطرًا من القائمة"), style = MaterialTheme.typography.titleMedium)
        Hint("يظهر هنا بصورته الكبيرة لتعدّل نصه ووقته.")
        if (noPictures) {
            Spacer(Modifier.height(14.dp))
            FilledTonalButton(onClick = onLink) { Icon(AppIcons.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("ربط مجلد الصور") }
        }
    }
}

@Composable
private fun DetailNoPicture(linked: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(5.8f)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center
    ) { Hint(if (linked) "لا صورة لهذا الوقت في المجلد" else "اربط مجلد الصور من القائمة ⋮ لترى صورة السطر") }
}

/**
 * A subtitle picture, as wide as its place, no wider than [widthPx] decoded. A strip of the subtitle
 * area keeps its own shape; until it is read, a placeholder of a subtitle strip's shape.
 */
@Composable
internal fun SubPicture(pic: EditorPic, modifier: Modifier = Modifier, widthPx: Int = 1080) {
    val context = LocalContext.current
    val img by produceState(PictureLoader.cached(pic.uri, widthPx), pic.uri, widthPx) {
        if (value == null) value = PictureLoader.load(context, pic.uri, widthPx)
    }
    val shape = RoundedCornerShape(14.dp)
    val b = img
    if (b != null) {
        Image(
            b, null,
            modifier.clip(shape).background(Color.Black).aspectRatio(b.width.toFloat() / b.height.coerceAtLeast(1)),
            contentScale = ContentScale.FillWidth
        )
    } else {
        Box(modifier.aspectRatio(5.8f).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)))
    }
}
