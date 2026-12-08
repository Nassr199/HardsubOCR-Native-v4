package com.abdulrahman.hardsubocr.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.abdulrahman.hardsubocr.core.Rtl
import com.abdulrahman.hardsubocr.core.SrtRead
import com.abdulrahman.hardsubocr.core.Srt
import com.abdulrahman.hardsubocr.core.SubEdit
import com.abdulrahman.hardsubocr.core.SubEntry
import com.abdulrahman.hardsubocr.core.Timestamps
import com.abdulrahman.hardsubocr.data.FolderRef
import com.abdulrahman.hardsubocr.data.Saf
import com.abdulrahman.hardsubocr.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One cue of the editor; [id] stays with it through edits, so the list animates what moved. */
data class Cue(val id: Long, val e: SubEntry)

/** One subtitle picture of the linked folder: its times (from its name) and where it is. */
data class EditorPic(val startMs: Long, val endMs: Long, val uri: Uri, val name: String)

/** Subtitle Edit's three right-to-left tools, done by hand on one line or on all ([Rtl]). */
enum class RtlTool(val title: String, val note: String) {
    REVERSE("عكس بداية السطر ونهايته", "Reverse RTL start/end"),
    EMBED("علامات اتجاه يونيكود", "Fix RTL via Unicode tags"),
    REMOVE("إزالة علامات الاتجاه", "Remove Unicode control characters")
}

/**
 * 3.0.26: the subtitle editor. It holds one subtitle at a time — from a job's result or opened from a
 * file — with the folder of its pictures (the «…_RGBImages» the extraction wrote), so every cue is
 * checked against the picture it was read from, not against the video. Every change is undoable
 * (a run of typing in one cue is one step). As in Subtitle Edit, the text is the file's own text: a
 * result opens as its file was written (the SRT page's right-to-left fix in it), the right-to-left
 * tools change the line chosen or all of them ([rtlTool]), and saving writes the text as it stands
 * (BOM and line endings from the SRT settings).
 */
@Stable
class SubtitleEditor(private val ctx: Context, private val scope: CoroutineScope, private val settings: Settings) {
    var open by mutableStateOf(false); private set
    var name by mutableStateOf(""); private set
    /** The file it saves to; null: «save as» first. */
    var uri by mutableStateOf<Uri?>(null); private set
    /** The job result it came from (its card is kept in step on saving). */
    var jobIndex by mutableStateOf<Int?>(null); private set
    var folderForSave: FolderRef? = null; private set
    val cues = mutableStateListOf<Cue>()
    var imagesFolder by mutableStateOf<FolderRef?>(null); private set
    var pics by mutableStateOf<List<EditorPic>>(emptyList()); private set
    var picsLoading by mutableStateOf(false); private set
    var dirty by mutableStateOf(false); private set
    /** What was found on opening (shown under the title until put away). */
    var openNote by mutableStateOf<String?>(null)
    var selected by mutableStateOf<Int?>(null)
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set

    private var nextId = 1L
    private class Snap(val cues: List<Cue>, val selected: Int?)
    private val undo = ArrayDeque<Snap>()
    private val redo = ArrayDeque<Snap>()
    /** The cue being typed into: its typing is one undo step. */
    private var typing: Long? = null

    private fun cuesOf(list: List<SubEntry>) = list.map { Cue(nextId++, it) }

    private fun reset(entries: List<SubEntry>) {
        marked.clear(); marking = false; findHit = null; video = null; videoName = null
        cues.clear(); cues.addAll(cuesOf(entries))
        undo.clear(); redo.clear(); typing = null
        canUndo = false; canRedo = false
        dirty = false; selected = null; openNote = null
        pics = emptyList(); imagesFolder = null
        open = true
    }

    // ------------------------------------------------------------------ opening

    /** A job's result: its cues as its file has them, its file, its pictures (unless they were deleted). */
    fun openResult(index: Int, o: com.abdulrahman.hardsubocr.job.JobOutput) {
        val mode = settings.rtlMode
        val texts = Rtl.forSubtitle(o.entries.map { it.text }, mode)
        reset(o.entries.mapIndexed { k, e -> e.copy(text = texts[k]) })
        name = o.name; uri = o.uri; jobIndex = index; folderForSave = o.folderForSave
        openNote = noteOf(mode, texts)
        val folder = if (o.imagesDeleted) null else o.images.firstOrNull { it.name.endsWith("RGBImages") } ?: o.images.firstOrNull()
        if (folder != null) linkImages(folder)
    }

    /** An SRT file, as it is: what it holds of a right-to-left fix is said under the title. */
    fun openFile(target: Uri, onError: (String) -> Unit) {
        scope.launch {
            val read = withContext(Dispatchers.IO) {
                runCatching {
                    runCatching { Saf.persist(ctx, target, write = true) }
                    val text = SrtRead.decode(Saf.readBytes(ctx, target))
                    SrtRead.parse(text) to Saf.displayName(ctx, target)
                }
            }
            read.onFailure { onError("تعذر فتح الملف: ${it.message}") }
            val (entries, display) = read.getOrNull() ?: return@launch
            if (entries.isEmpty()) { onError("لا توجد ترجمات يمكن قراءتها في هذا الملف"); return@launch }
            reset(entries)
            name = display.removeSuffix(".srt").removeSuffix(".SRT"); uri = target; jobIndex = null; folderForSave = null
            val texts = entries.map { it.text }
            // what the file holds, as it is: the marks of «Fix RTL via Unicode tags» can be seen in its text
            openNote = noteOf(if (texts.any { t -> t.any { it == Rtl.RLE || it == Rtl.PDF } }) Rtl.Mode.UNICODE else Rtl.Mode.NONE, texts)
        }
    }

    private fun noteOf(mode: Rtl.Mode, texts: List<String>): String? = when {
        texts.none { Rtl.hasRtlLetter(it) } -> null
        mode == Rtl.Mode.UNICODE -> "في أسطره علامات اتجاه يونيكود (Fix RTL): لا تُرى، وتبقى عند الحفظ."
        mode == Rtl.Mode.REVERSE -> "أسطره معكوسة البداية والنهاية (Reverse RTL)، كما يكتبها Subtitle Edit لمشغّل يعرض من اليسار."
        else -> null
    }

    /** The folder of the subtitle's pictures: each named by its times (VideoSubFinder's names). */
    fun linkImages(folder: FolderRef) {
        imagesFolder = folder
        picsLoading = true
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching {
                    Saf.listImages(ctx, folder).mapNotNull { d ->
                        val t = Timestamps.parseVsfName(d.name) ?: return@mapNotNull null
                        EditorPic(t.first, t.second, d.uri, d.name)
                    }.sortedBy { it.startMs }
                }.getOrDefault(emptyList())
            }
            pics = list
            spans = list.map { it.startMs to it.endMs }
            picsLoading = false
        }
    }

    private var spans: List<Pair<Long, Long>> = emptyList()

    /** The picture of a cue: the one that shares the most time with it. */
    fun picFor(e: SubEntry): EditorPic? {
        val i = SubEdit.bestOverlap(e.startMs, e.endMs, spans)
        return pics.getOrNull(i)
    }

    fun close() {
        marked.clear(); marking = false; findHit = null
        open = false; cues.clear(); pics = emptyList(); spans = emptyList(); imagesFolder = null
        undo.clear(); redo.clear(); canUndo = false; canRedo = false; dirty = false; selected = null
    }

    // ------------------------------------------------------------------ editing

    private fun entries() = cues.map { it.e }

    private fun push() {
        undo.addLast(Snap(cues.toList(), selected))
        if (undo.size > 200) undo.removeFirst()
        redo.clear()
        canUndo = true; canRedo = false
    }

    /** A new list of cues for the old: cues whose entry is unchanged keep their ids. */
    private fun replace(next: List<SubEntry>, select: Int?) {
        push(); typing = null
        val old = cues.toList()
        val used = HashSet<Long>()
        val out = ArrayList<Cue>(next.size)
        // the same entry at the same place keeps its id; then the same entry anywhere
        for ((k, e) in next.withIndex()) {
            val same = old.getOrNull(k)?.takeIf { it.e == e && it.id !in used }
                ?: old.firstOrNull { it.e == e && it.id !in used }
            val c = same ?: Cue(nextId++, e)
            used.add(c.id); out.add(c)
        }
        cues.clear(); cues.addAll(out)
        selected = select?.coerceIn(0, (cues.size - 1).coerceAtLeast(0))?.takeIf { cues.isNotEmpty() }
        dirty = true
    }

    fun setText(i: Int, text: String) {
        val c = cues.getOrNull(i) ?: return
        if (c.e.text == text) return
        if (typing != c.id) { push(); typing = c.id }
        cues[i] = c.copy(e = c.e.copy(text = text))
        dirty = true
    }

    fun setTimes(i: Int, startMs: Long, endMs: Long) = replace(SubEdit.retime(entries(), i, startMs, endMs), i)
    fun nudge(i: Int, startBy: Long, endBy: Long) {
        val e = cues.getOrNull(i)?.e ?: return
        setTimes(i, e.startMs + startBy, e.endMs + endBy)
    }

    /** The cue's times set to its picture's. */
    fun timesFromPicture(i: Int) {
        val e = cues.getOrNull(i)?.e ?: return
        val p = picFor(e) ?: return
        setTimes(i, p.startMs, p.endMs)
    }

    private fun toolOn(tool: RtlTool, t: String) = when (tool) {
        RtlTool.REVERSE -> Rtl.reverseStartEnd(t)
        RtlTool.EMBED -> Rtl.embed(t)
        RtlTool.REMOVE -> Rtl.removeControl(t)
    }

    /** A right-to-left tool on the cue [i], or on every cue when [i] is null (Subtitle Edit's, by hand: no guard). */
    fun rtlTool(i: Int?, tool: RtlTool) {
        setTexts(cues.mapIndexed { k, c -> if (i == null || k == i) toolOn(tool, c.e.text) else c.e.text })
    }

    // ------------------------------------------------------------------ several lines (3.0.28)

    /**
     * The cues picked by hand (Subtitle Edit's selected lines), by id: the right-to-left tools run on
     * them as Subtitle Edit's «… (selected lines)» commands do — every one of them, no condition.
     */
    val marked = mutableStateListOf<Long>()
    var marking by mutableStateOf(false); private set

    fun isMarked(i: Int) = cues.getOrNull(i)?.id?.let { it in marked } == true

    fun startMarking(i: Int) {
        marked.clear(); cues.getOrNull(i)?.let { marked.add(it.id) }
        marking = true; selected = null
    }

    fun toggleMark(i: Int) {
        val id = cues.getOrNull(i)?.id ?: return
        if (id in marked) marked.remove(id) else marked.add(id)
    }

    fun markAll() { marked.clear(); marked.addAll(cues.map { it.id }); marking = true; selected = null }
    fun markNone() { marked.clear() }
    fun endMarking() { marked.clear(); marking = false }

    fun rtlToolMarked(tool: RtlTool) {
        val ids = marked.toHashSet()
        setTexts(cues.map { c -> if (c.id in ids) toolOn(tool, c.e.text) else c.e.text })
    }

    fun deleteMarked() {
        val ids = marked.toHashSet()
        if (ids.isEmpty()) return
        replace(cues.filter { it.id !in ids }.map { it.e }, null)
        endMarking()
    }

    // ------------------------------------------------------------------ texts of every cue (3.0.28)

    fun texts(): List<String> = cues.map { it.e.text }

    /**
     * New texts for the same cues — their ids, so the marks, kept — as one undo step, or as part of
     * the last one ([joinLast]: the second pass of «replace all», as in Subtitle Edit).
     */
    fun setTexts(texts: List<String>, joinLast: Boolean = false) {
        if (texts.size != cues.size || cues.indices.none { cues[it].e.text != texts[it] }) return
        if (!joinLast || undo.isEmpty()) push()
        typing = null
        for (k in cues.indices) if (cues[k].e.text != texts[k]) cues[k] = cues[k].copy(e = cues[k].e.copy(text = texts[k]))
        dirty = true
    }

    /** The ticked fixes of a multiple replace, each where its line still reads as it did: one undo step. */
    fun applyFixes(fixes: List<com.abdulrahman.hardsubocr.core.MultiReplace.Fix>): Int {
        val t = texts().toMutableList()
        var n = 0
        for (f in fixes) if (f.index in t.indices && t[f.index] == f.before) { t[f.index] = f.after; n++ }
        setTexts(t)
        return n
    }

    // ------------------------------------------------------------------ the video (3.0.28)

    /** The video the subtitle is checked against in the player (Subtitle Edit's video). */
    var video by mutableStateOf<Uri?>(null); private set
    var videoName by mutableStateOf<String?>(null); private set

    fun linkVideo(target: Uri, display: String? = null) {
        runCatching { Saf.persist(ctx, target, write = false) }
        video = target
        videoName = display ?: runCatching { Saf.displayName(ctx, target) }.getOrNull()
    }

    fun unlinkVideo() { video = null; videoName = null }

    /** Subtitle Edit's «set start» / «set end» at the video's place (SetCueTimeHelper). */
    fun setStartAt(i: Int, ms: Long) = replace(SubEdit.setStartAt(entries(), i, ms), i)
    fun setEndAt(i: Int, ms: Long) = replace(SubEdit.setEndAt(entries(), i, ms), i)

    /** The match the find and replace stands on (its line opens with the match lit). */
    var findHit by mutableStateOf<com.abdulrahman.hardsubocr.core.FindReplace.Found?>(null)

    fun mergeNext(i: Int) = replace(SubEdit.mergeNext(entries(), i), i)
    fun split(i: Int, at: Int? = null) = replace(SubEdit.split(entries(), i, at), i)
    fun insertAfter(i: Int) = replace(SubEdit.insertAfter(entries(), i), i + 1)
    fun delete(i: Int) = replace(SubEdit.delete(entries(), i), if (i >= cues.size - 1) i - 1 else i)

    fun undo() {
        val s = undo.removeLastOrNull() ?: return
        redo.addLast(Snap(cues.toList(), selected))
        cues.clear(); cues.addAll(s.cues); selected = s.selected
        typing = null; dirty = true
        canUndo = undo.isNotEmpty(); canRedo = true
    }

    fun redo() {
        val s = redo.removeLastOrNull() ?: return
        undo.addLast(Snap(cues.toList(), selected))
        cues.clear(); cues.addAll(s.cues); selected = s.selected
        typing = null; dirty = true
        canUndo = true; canRedo = redo.isNotEmpty()
    }

    /** What each cue may need a look at (no text, no Arabic, very short, overlapping, more than two lines). */
    private val allFlags by androidx.compose.runtime.derivedStateOf {
        val l = cues.map { it.e }
        l.indices.map { SubEdit.flags(l, it) }
    }

    fun flags(i: Int): Set<SubEdit.Flag> = allFlags.getOrElse(i) { emptySet() }

    // ------------------------------------------------------------------ saving

    fun bytes(): ByteArray = Srt.bytes(entries(), settings.bom, settings.crlf)

    /** Writes the file it came from. False when there is none to write (a «save as» is needed). */
    fun save(onSaved: (Uri, List<SubEntry>) -> Unit, onError: (String) -> Unit): Boolean {
        val target = uri
        val data = bytes()
        val written = when {
            target != null && Saf.overwrite(ctx, target, data) -> target
            folderForSave != null -> runCatching { Saf.writeFile(ctx, folderForSave!!, "$name.srt", Saf.SRT_MIME, data, true) }.getOrNull()
            else -> null
        }
        if (written == null) return false
        uri = written; dirty = false
        onSaved(written, entries())
        return true
    }

    fun saveAs(target: Uri, onSaved: (Uri, List<SubEntry>) -> Unit, onError: (String) -> Unit) {
        if (Saf.overwrite(ctx, target, bytes())) {
            uri = target; dirty = false
            name = Saf.displayName(ctx, target).removeSuffix(".srt")
            onSaved(target, entries())
        } else onError("تعذر الحفظ في الملف المختار")
    }

    // ------------------------------------------------------------------ for the screenshots

    internal fun previewForTest(name: String, entries: List<SubEntry>, pictures: List<EditorPic>, select: Int?) {
        reset(entries)
        this.name = name; uri = Uri.parse("content://sample/$name.srt")
        pics = pictures; spans = pictures.map { it.startMs to it.endMs }
        selected = select
    }
}

/**
 * The subtitle pictures, decoded no wider than asked and kept while there is room (a 24 MB cache:
 * some hundred pictures of a subtitle strip).
 */
object PictureLoader {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = (value.width * value.height * 4 / 1024).coerceAtLeast(1)
    }

    /** For the screenshots: pictures drawn in place of files. */
    internal val fixed = HashMap<Uri, ImageBitmap>()

    fun cached(uri: Uri, width: Int): ImageBitmap? = fixed[uri] ?: cache.get("$uri@$width")

    suspend fun load(ctx: Context, uri: Uri, width: Int): ImageBitmap? {
        fixed[uri]?.let { return it }
        val key = "$uri@$width"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val cr = ctx.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= width) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }?.asImageBitmap()
            }.getOrNull()?.also { cache.put(key, it) }
        }
    }
}
