package com.abdulrahman.hardsubocr.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.abdulrahman.hardsubocr.App
import com.abdulrahman.hardsubocr.core.AiProfile
import com.abdulrahman.hardsubocr.core.EngineKind
import com.abdulrahman.hardsubocr.core.GeminiEngine
import com.abdulrahman.hardsubocr.core.LumaGrid
import com.abdulrahman.hardsubocr.core.ScanMask
import com.abdulrahman.hardsubocr.core.ScanParams
import com.abdulrahman.hardsubocr.core.SubLang
import com.abdulrahman.hardsubocr.core.SubStyle
import com.abdulrahman.hardsubocr.data.VideoMode
import com.abdulrahman.hardsubocr.core.OpenRouterEngine
import com.abdulrahman.hardsubocr.core.Srt
import com.abdulrahman.hardsubocr.core.SubEntry
import com.abdulrahman.hardsubocr.core.ThinkingLevel
import com.abdulrahman.hardsubocr.core.DiagLog
import com.abdulrahman.hardsubocr.core.PreparedImage
import com.abdulrahman.hardsubocr.core.VisionEngine
import com.abdulrahman.hardsubocr.core.isClassicOcr
import com.abdulrahman.hardsubocr.data.Choice
import com.abdulrahman.hardsubocr.data.EnhanceChoice
import com.abdulrahman.hardsubocr.data.FileOcrCache
import com.abdulrahman.hardsubocr.data.FolderRef
import com.abdulrahman.hardsubocr.data.RoiRect
import com.abdulrahman.hardsubocr.data.Saf
import com.abdulrahman.hardsubocr.data.SourceMode
import com.abdulrahman.hardsubocr.job.JobManager
import com.abdulrahman.hardsubocr.job.JobOutput
import com.abdulrahman.hardsubocr.job.JobRequest
import com.abdulrahman.hardsubocr.job.JobState
import com.abdulrahman.hardsubocr.job.Source
import com.abdulrahman.hardsubocr.net.Net
import com.abdulrahman.hardsubocr.video.FramePreview
import com.abdulrahman.hardsubocr.video.VideoInfo
import com.abdulrahman.hardsubocr.video.VideoProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PickedFile(val uri: Uri, val name: String)
data class MultiRow(val folder: FolderRef, val images: Int)
data class FolderChoice(val folder: FolderRef, val images: Int, val checked: Boolean)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<App>()
    val s = (app as App).settings

    val job: StateFlow<JobState> = JobManager.state

    /** The log of the last job, kept after it ends: the processing tab shows it under the result. */
    /** Gemini/OpenRouter: «التحقق المزدوج». */
    var aiCrossCheck by mutableStateOf(s.aiCrossCheck)
        private set

    fun chooseAiCrossCheck(on: Boolean) {
        aiCrossCheck = on; s.aiCrossCheck = on
    }

    var lastLog by mutableStateOf<List<com.abdulrahman.hardsubocr.job.LogLine>>(emptyList())
        private set

    init {
        viewModelScope.launch { job.collect { if (it is JobState.Running) lastLog = it.progress.log } }
    }

    // ------------------------------------------------------------------ engine
    var engine by mutableStateOf(s.engine)
        private set
    var geminiKey by mutableStateOf(s.geminiKey)
    var openRouterKey by mutableStateOf(s.openRouterKey)
    var visionKey by mutableStateOf(s.visionKey)
    var visionDocument by mutableStateOf(s.visionDocument)
        private set

    fun chooseVisionDocument(v: Boolean) {
        visionDocument = v; s.visionDocument = v
    }

    var visionModel by mutableStateOf(s.visionModel)
        private set

    var lensMultiView by mutableStateOf(s.lensMultiView)
        private set

    fun chooseLensMultiView(v: Boolean) {
        lensMultiView = v; s.lensMultiView = v
    }

    var lensLetters by mutableStateOf(s.lensLetters)
        private set

    fun chooseLensLetters(v: Boolean) {
        lensLetters = v; s.lensLetters = v
    }

    fun chooseVisionModel(v: String) {
        visionModel = v; s.visionModel = v
    }
    var geminiModel by mutableStateOf(s.geminiModel)
    var openRouterModel by mutableStateOf(s.openRouterModel)
    var thinking by mutableStateOf(s.thinking)
        private set
    /** Reading style of Gemini and OpenRouter (one setting for both). */
    var lastErrorReport by mutableStateOf(s.lastErrorReport)
        private set

    /** Result of "test the GPU" in the settings (null = not run). */
    var gpuTest by mutableStateOf<String?>(null)
        private set
    var gpuTesting by mutableStateOf(false)
        private set

    fun testGpu() {
        if (gpuTesting) return
        gpuTesting = true
        gpuTest = null
        viewModelScope.launch {
            val text = withContext(Dispatchers.Default) {
                runCatching { com.abdulrahman.hardsubocr.video.GpuSelfTest.run() }.getOrElse { "✖ " + (it.message ?: it.javaClass.simpleName) }
            }
            gpuTest = text
            gpuTesting = false
        }
    }
    var fetchedGemini by mutableStateOf<List<String>>(emptyList())
        private set
    var fetchedOpenRouter by mutableStateOf<List<String>>(emptyList())
        private set
    var loadingModels by mutableStateOf(false)
        private set

    // ------------------------------------------------------------------ source / output
    var sourceMode by mutableStateOf(s.sourceMode)
        private set
    var image by mutableStateOf(parseFile(s.lastImage))
        private set
    var folder by mutableStateOf(FolderRef.parse(s.lastFolder))
        private set
    var folderImages by mutableStateOf<Int?>(null)
        private set
    val multi = mutableStateListOf<MultiRow>()
    var video by mutableStateOf(parseFile(s.lastVideo))
        private set
    var videoInfo by mutableStateOf<VideoInfo?>(null)
        private set
    var output by mutableStateOf(FolderRef.parse(s.outputFolder))
        private set
    var roi by mutableStateOf(s.roi)
        private set

    // multi-folder picker dialog
    var folderDialog by mutableStateOf<List<FolderChoice>?>(null)
        private set
    var folderDialogLoading by mutableStateOf(false)
        private set

    // ------------------------------------------------------------------ video preview / ROI
    var previewTimeUs by mutableStateOf(0L)
        private set
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var previewLoading by mutableStateOf(false)
        private set
    var maskOverlay by mutableStateOf<Bitmap?>(null)
        private set
    var maskCount by mutableStateOf(0)
        private set
    var showMask by mutableStateOf(true)
    var brightThreshold by mutableStateOf(s.brightThreshold)
        private set
    var contrastDelta by mutableStateOf(s.contrastDelta)
        private set
    var darkText by mutableStateOf(s.darkText)
        private set
    var subLang by mutableStateOf(s.subLang)
        private set
    var videoMode by mutableStateOf(s.videoMode)
        private set
    private var previewJob: Job? = null

    /** The region screen's timeline strip: one small frame per slot across the video (null while loading). */
    var filmstrip by mutableStateOf<List<Bitmap?>>(emptyList())
        private set
    private var filmJob: Job? = null
    private var filmKey: String? = null
    private var maskJob: Job? = null

    // ------------------------------------------------------------------ messages & editor
    var message by mutableStateOf<String?>(null)
    /** 3.0.26: the subtitle editor (its own tab). */
    val editor = SubtitleEditor(app, viewModelScope, s)

    // settings-screen mirror (forces recomposition on change)
    var settingsVersion by mutableStateOf(0)
        private set
    fun bumpSettings() { settingsVersion++ }

    init {
        s.lastMulti?.split('\u001E')?.mapNotNull { FolderRef.parse(it) }?.forEach { multi.add(MultiRow(it, -1)) }
        folder?.let { refreshFolderCount(it) }
        video?.let { loadVideoInfo(it.uri) }
    }

    private fun parseFile(s: String?): PickedFile? {
        if (s.isNullOrBlank()) return null
        val p = s.split('\u001F')
        return if (p.size >= 2) PickedFile(Uri.parse(p[0]), p[1]) else null
    }

    private fun PickedFile.ser() = uri.toString() + "\u001F" + name

    // ================================================================== engine actions
    fun chooseEngine(e: EngineKind) {
        engine = e; s.engine = e
    }

    fun saveKeys() {
        s.geminiKey = geminiKey
        s.openRouterKey = openRouterKey
        s.visionKey = visionKey
        s.geminiModel = geminiModel
        s.openRouterModel = openRouterModel
        keyVersion++
        message = "✓ تم حفظ المفتاح على هذا الجهاز (مشفّر)"
    }

    /** Bumped when a key is saved or deleted (the key panels show the saved state). */
    var keyVersion by mutableStateOf(0)
        private set

    fun keyOf(e: EngineKind): String = when (e) {
        EngineKind.GEMINI -> geminiKey
        EngineKind.OPENROUTER -> openRouterKey
        EngineKind.VISION -> visionKey
        EngineKind.LENS -> ""
    }

    fun setKey(e: EngineKind, v: String) {
        when (e) {
            EngineKind.GEMINI -> geminiKey = v
            EngineKind.OPENROUTER -> openRouterKey = v
            EngineKind.VISION -> visionKey = v
            EngineKind.LENS -> Unit
        }
        if (keyTest?.engine == e) keyTest = null
    }

    fun savedKey(e: EngineKind): String = when (e) {
        EngineKind.GEMINI -> s.geminiKey
        EngineKind.OPENROUTER -> s.openRouterKey
        EngineKind.VISION -> s.visionKey
        EngineKind.LENS -> ""
    }

    fun deleteKey(e: EngineKind) {
        setKey(e, "")
        when (e) {
            EngineKind.GEMINI -> { s.geminiKey = ""; fetchedGemini = emptyList() }
            EngineKind.OPENROUTER -> s.openRouterKey = ""
            EngineKind.VISION -> s.visionKey = ""
            EngineKind.LENS -> Unit
        }
        keyTest = null
        keyVersion++
        message = "تم حذف المفتاح من هذا الجهاز"
    }

    class KeyTest(val engine: EngineKind, val ok: Boolean, val text: String)

    /** Result of «اختبار المفتاح» for the selected engine (null = not tested). */
    var keyTest by mutableStateOf<KeyTest?>(null)
        private set
    var keyTesting by mutableStateOf(false)
        private set

    /**
     * One real request with the key: Gemini lists its models, OpenRouter tells what the key is (paid,
     * limit, usage) and whether the chosen model exists, Vision reads a tiny blank image.
     */
    fun testKey() {
        val e = engine
        val key = keyOf(e).trim()
        if (keyTesting || key.isEmpty()) return
        keyTesting = true
        keyTest = null
        viewModelScope.launch {
            keyTest = try {
                when (e) {
                    EngineKind.GEMINI -> {
                        val models = GeminiEngine.listModels(Net.transport, key)
                        fetchedGemini = models
                        val missing = GeminiEngine.SUGGESTED_MODELS.filter { it !in models }
                        KeyTest(
                            e, true, "✓ المفتاح يعمل — ${models.size} نموذج يقرأ الصور متاح لحسابك" +
                                (if (models.isNotEmpty() && geminiModel !in models) "\n⚠️ النموذج المختار «$geminiModel» غير متاح لهذا المفتاح" else "") +
                                (if (models.isNotEmpty() && missing.isNotEmpty() && missing.size < GeminiEngine.SUGGESTED_MODELS.size)
                                    "\nغير متاح لحسابك الآن: " + missing.joinToString("، ") else "")
                        )
                    }
                    EngineKind.OPENROUTER -> {
                        val info = OpenRouterEngine.keyInfo(Net.transport, key)
                        val models = runCatching { OpenRouterEngine.listModels(Net.transport) }.getOrDefault(emptyList())
                        if (models.isNotEmpty()) fetchedOpenRouter = models
                        val chosen = openRouterModel.trim().ifBlank { OpenRouterEngine.DEFAULT_MODEL }
                        KeyTest(e, true, openRouterKeyText(info) +
                            (if (models.isNotEmpty() && chosen !in models) "\n⚠️ النموذج المختار «$chosen» غير موجود في OpenRouter الآن، أو لا يقرأ الصور" else ""))
                    }
                    EngineKind.VISION -> {
                        val png = withContext(Dispatchers.Default) {
                            val b = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
                            try { com.abdulrahman.hardsubocr.img.AndroidImagePreparer.toPng(b) } finally { b.recycle() }
                        }
                        VisionEngine(Net.transport, key, subLang.code).recognize(PreparedImage(png, "image/png", 64, 32))
                        KeyTest(e, true, "✓ المفتاح يعمل — Cloud Vision API مفعّلة لهذا المشروع")
                    }
                    else -> KeyTest(e, false, "")
                }
            } catch (x: Exception) {
                KeyTest(e, false, "✖ " + (x.message ?: x.javaClass.simpleName))
            } finally {
                keyTesting = false
            }
        }
    }

    /** «اختبار المفتاح» of OpenRouter in plain words (GET /api/v1/key). */
    private fun openRouterKeyText(k: OpenRouterEngine.Companion.KeyInfo): String = buildString {
        append("✓ المفتاح يعمل")
        when (k.freeTier) {
            false -> append(" • حساب مدفوع (اشتريت رصيدًا من قبل)")
            true -> append(" • حساب مجاني: لم يُشترَ رصيد بعد، والنماذج المدفوعة تحتاج رصيدًا")
            null -> Unit
        }
        if (k.limit == null) append("\nلا حد إنفاق على هذا المفتاح")
        else append("\nحد هذا المفتاح ").append(money(k.limit)).append(" — المتبقي ").append(k.remaining?.let { money(it) } ?: "؟")
        k.usage?.let { append(" • استهلاكه حتى الآن ").append(money(it)) }
    }

    private fun money(v: Double) = "%.2f$".format(java.util.Locale.US, v)

    fun chooseModel(id: String) {
        if (engine == EngineKind.OPENROUTER) {
            openRouterModel = id; s.openRouterModel = id
        } else {
            geminiModel = id; s.geminiModel = id
        }
    }

    /** Models the account offers beyond the curated list (after «جلب»/«اختبار»). */
    fun extraModels(): List<String> = when (engine) {
        EngineKind.GEMINI -> fetchedGemini.filter { it !in GeminiEngine.SUGGESTED_MODELS }
        EngineKind.OPENROUTER -> fetchedOpenRouter.filter { it !in OpenRouterEngine.SUGGESTED_MODELS }
        else -> emptyList()
    }

    fun chooseThinking(t: ThinkingLevel) {
        thinking = t; s.thinking = t
    }

    fun modelSuggestions(): List<String> = when (engine) {
        EngineKind.GEMINI -> (GeminiEngine.SUGGESTED_MODELS + fetchedGemini).distinct()
        EngineKind.OPENROUTER -> (OpenRouterEngine.SUGGESTED_MODELS + fetchedOpenRouter).distinct()
        EngineKind.LENS, EngineKind.VISION -> emptyList()
    }

    fun dismissErrorReport() {
        lastErrorReport = null; s.lastErrorReport = null
    }

    fun fetchModels() {
        if (loadingModels) return
        loadingModels = true
        viewModelScope.launch {
            try {
                when (engine) {
                    EngineKind.GEMINI -> {
                        if (geminiKey.isBlank()) {
                            message = "أدخل Gemini API Key أولاً"; return@launch
                        }
                        fetchedGemini = GeminiEngine.listModels(Net.transport, geminiKey.trim())
                        message = "✓ تم جلب ${fetchedGemini.size} موديل"
                    }
                    EngineKind.OPENROUTER -> {
                        fetchedOpenRouter = OpenRouterEngine.listModels(Net.transport)
                        message = "✓ تم جلب ${fetchedOpenRouter.size} موديل يدعم الصور"
                    }
                    EngineKind.LENS, EngineKind.VISION -> Unit
                }
            } catch (e: Exception) {
                message = "تعذر جلب الموديلات: ${e.message}"
            } finally {
                loadingModels = false
            }
        }
    }

    // ================================================================== source actions
    fun chooseSource(m: SourceMode) {
        sourceMode = m; s.sourceMode = m
    }

    fun onImagePicked(uri: Uri?) {
        uri ?: return
        Saf.persist(ctx, uri, false)
        val f = PickedFile(uri, Saf.displayName(ctx, uri))
        image = f; s.lastImage = f.ser()
    }

    fun onFolderPicked(uri: Uri?) {
        uri ?: return
        Saf.persist(ctx, uri, true)
        val f = Saf.folderFromTree(ctx, uri)
        folder = f; s.lastFolder = f.serialize()
        refreshFolderCount(f)
    }

    private fun refreshFolderCount(f: FolderRef) {
        folderImages = null
        viewModelScope.launch {
            folderImages = withContext(Dispatchers.IO) {
                runCatching { Saf.listImages(ctx, f).size }.getOrNull()
            }
        }
    }

    fun onOutputPicked(uri: Uri?) {
        uri ?: return
        Saf.persist(ctx, uri, true)
        val f = Saf.folderFromTree(ctx, uri)
        output = f; s.outputFolder = f.serialize()
    }

    fun clearOutput() {
        output = null; s.outputFolder = null
    }

    fun onMultiParentPicked(uri: Uri?) {
        uri ?: return
        Saf.persist(ctx, uri, true)
        val parent = Saf.folderFromTree(ctx, uri)
        folderDialogLoading = true
        folderDialog = emptyList()
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { Saf.imageFolders(ctx, parent) }.getOrDefault(emptyList()) }
            folderDialogLoading = false
            if (found.isEmpty()) {
                folderDialog = null
                message = "لم يتم العثور على مجلدات تحتوي على صور داخل «${parent.name}»"
            } else {
                val already = multi.map { it.folder.docId }.toSet()
                folderDialog = found.map { (f, n) -> FolderChoice(f, n, false) }.filter { it.folder.docId !in already }
                    .ifEmpty { found.map { (f, n) -> FolderChoice(f, n, false) } }
            }
        }
    }

    fun toggleFolderChoice(index: Int) {
        val d = folderDialog ?: return
        folderDialog = d.mapIndexed { i, c -> if (i == index) c.copy(checked = !c.checked) else c }
    }

    fun setAllFolderChoices(value: Boolean) {
        folderDialog = folderDialog?.map { it.copy(checked = value) }
    }

    fun confirmFolderChoices() {
        val chosen = folderDialog?.filter { it.checked } ?: emptyList()
        if (chosen.isEmpty()) {
            message = "حدد مجلدًا واحدًا على الأقل."; return
        }
        for (c in chosen) if (multi.none { it.folder.docId == c.folder.docId && it.folder.treeUri == c.folder.treeUri }) {
            multi.add(MultiRow(c.folder, c.images))
        }
        folderDialog = null
        persistMulti()
    }

    fun dismissFolderDialog() {
        folderDialog = null
    }

    fun removeMulti(row: MultiRow) {
        multi.remove(row); persistMulti()
    }

    fun clearMulti() {
        multi.clear(); persistMulti()
    }

    private fun persistMulti() {
        s.lastMulti = multi.joinToString("\u001E") { it.folder.serialize() }.ifEmpty { null }
    }

    fun onVideoPicked(uri: Uri?) {
        uri ?: return
        Saf.persist(ctx, uri, false)
        val f = PickedFile(uri, Saf.displayName(ctx, uri))
        video = f; s.lastVideo = f.ser()
        preview = null; maskOverlay = null
        filmJob?.cancel(); filmKey = null; filmstrip = emptyList()
        loadVideoInfo(uri)
    }

    private fun loadVideoInfo(uri: Uri) {
        videoInfo = null
        viewModelScope.launch {
            videoInfo = withContext(Dispatchers.IO) { runCatching { VideoProbe.probe(ctx, uri) }.getOrNull() }
            if (videoInfo == null) message = "تعذر قراءة معلومات الفيديو"
            else if (previewTimeUs == 0L) previewTimeUs = (videoInfo!!.durationUs / 3).coerceAtLeast(0)
        }
    }

    // ================================================================== ROI screen
    fun openRoiEditor() {
        if (preview == null) loadPreview(previewTimeUs)
    }

    fun loadPreview(timeUs: Long) {
        val v = video ?: return
        val dur = videoInfo?.durationUs ?: 0L
        val t = if (dur > 0) timeUs.coerceIn(0, (dur - 200_000).coerceAtLeast(0)) else timeUs.coerceAtLeast(0)
        previewTimeUs = t
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(120) // debounce slider moves
            previewLoading = true
            val bmp = withContext(Dispatchers.Default) {
                runCatching { FramePreview.grab(ctx, v.uri, t) }.getOrNull()
            }
            previewLoading = false
            if (bmp == null) {
                message = "تعذر عرض الإطار"; return@launch
            }
            preview = bmp
            recomputeMask()
        }
    }

    /**
     * Fills the timeline strip with [count] frames spread over the video, one after another (the
     * strip shows each as it arrives). Display only, on its own decoder: the extraction is untouched.
     */
    fun loadFilmstrip(count: Int) {
        val v = video ?: return
        val dur = videoInfo?.durationUs ?: return
        if (count <= 0 || dur <= 0) return
        val key = "${v.uri}|$count|$dur"
        if (key == filmKey) return
        filmKey = key
        filmJob?.cancel()
        filmstrip = List(count) { null }
        filmJob = viewModelScope.launch {
            for (i in 0 until count) {
                val t = (dur * (i + 0.5) / count).toLong()
                val bmp = withContext(Dispatchers.Default) { runCatching { FramePreview.thumb(ctx, v.uri, t) }.getOrNull() }
                filmstrip = filmstrip.toMutableList().also { if (i < it.size) it[i] = bmp }
            }
        }
    }

    /** Tests only: the region screen with a given frame, video and strip (no video file in a test). */
    @androidx.annotation.VisibleForTesting
    internal fun showPreviewForTest(frame: Bitmap, info: VideoInfo, strip: List<Bitmap?>, atUs: Long) {
        videoInfo = info
        previewTimeUs = atUs
        preview = frame
        filmstrip = strip
        recomputeMask()
    }

    fun setRoi(r: RoiRect, persist: Boolean) {
        roi = r
        if (persist) {
            s.roi = r.normalized(); recomputeMask()
        }
    }

    fun chooseLang(l: SubLang) {
        subLang = l; s.subLang = l; recomputeMask()
    }

    fun chooseVideoMode(m: VideoMode) {
        videoMode = m; s.videoMode = m
    }

    var imagesAfter by mutableStateOf(s.imagesAfter)
        private set

    fun chooseImagesAfter(v: com.abdulrahman.hardsubocr.data.ImagesAfter) {
        imagesAfter = v; s.imagesAfter = v
    }

    /** Outputs whose images are being deleted from the result card (their index). */
    val deletingImages = androidx.compose.runtime.mutableStateListOf<Int>()

    /** The result card's «حذف الصور»: the job's image folders, then the output says so. */
    fun deleteImages(index: Int) {
        val st = job.value
        val out = (st as? JobState.Done)?.outputs?.getOrNull(index) ?: (st as? JobState.Error)?.outputs?.getOrNull(index) ?: return
        if (out.images.isEmpty() || index in deletingImages) return
        deletingImages.add(index)
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { out.images.all { Saf.deleteFolder(ctx, it) } }
            deletingImages.remove(index)
            if (ok) {
                DiagLog.i("Video", "حُذفت صور الترجمة (${out.imageCount} صورة) من نتيجة «${out.name}»")
                JobManager.replaceOutput(index, out.copy(images = emptyList(), imagesDeleted = true, info = "حُذفت صور الترجمة (${out.imageCount} صورة)"))
            } else message = "تعذر حذف صور الترجمة"
        }
    }

    fun setMaskParams(bright: Int = brightThreshold, contrast: Int = contrastDelta, dark: Boolean = darkText) {
        brightThreshold = bright; contrastDelta = contrast; darkText = dark
        s.brightThreshold = bright; s.contrastDelta = contrast; s.darkText = dark
        recomputeMask()
    }

    private fun recomputeMask() {
        val bmp = preview ?: return
        val r = roi.normalized()
        val params = ScanParams.preset(subLang, if (darkText) SubStyle.DARK else SubStyle.LIGHT, brightThreshold, contrastDelta)
        maskJob?.cancel()
        maskJob = viewModelScope.launch {
            val res = withContext(Dispatchers.Default) { runCatching { maskOf(bmp, r, params) }.getOrNull() }
            if (res != null) {
                maskOverlay = res.first; maskCount = res.second
            }
        }
    }

    /** Same grid + mask as the decoder, computed from the preview frame (luma from RGB, BT.601). */
    private fun maskOf(bmp: Bitmap, r: RoiRect, params: ScanParams): Pair<Bitmap, Int> {
        val l = (r.left * bmp.width).toInt().coerceIn(0, bmp.width - 2)
        val t = (r.top * bmp.height).toInt().coerceIn(0, bmp.height - 2)
        val rw = ((r.right * bmp.width).toInt() - l).coerceIn(2, bmp.width - l)
        val rh = ((r.bottom * bmp.height).toInt() - t).coerceIn(2, bmp.height - t)
        val step = maxOf(1, rw / 640)
        val gw = maxOf(1, rw / step)
        val gh = maxOf(1, rh / step)
        val px = IntArray(rw * rh)
        bmp.getPixels(px, 0, rw, l, t, rw, rh)
        val luma = ByteArray(gw * gh)
        for (gy in 0 until gh) for (gx in 0 until gw) {
            val c = px[(gy * step) * rw + gx * step]
            val rr = (c shr 16) and 0xFF
            val gg = (c shr 8) and 0xFF
            val bb = c and 0xFF
            luma[gy * gw + gx] = (((66 * rr + 129 * gg + 25 * bb + 128) shr 8) + 16).coerceIn(0, 255).toByte()
        }
        val mask = ScanMask.lineFilter(ScanMask.compute(LumaGrid(gw, gh, luma), params), params)
        val out = IntArray(gw * gh)
        for (i in out.indices) if (mask.bits[i]) out[i] = 0xE6FF3B30.toInt()
        return Bitmap.createBitmap(out, gw, gh, Bitmap.Config.ARGB_8888) to mask.count
    }

    fun textDetected(): Boolean {
        val m = maskOverlay ?: return false
        return maskCount >= maxOf(24, (0.0006 * m.width * m.height).toInt())
    }

    // ================================================================== start / stop
    fun canStart(): String? {
        if (JobManager.isRunning) return "يوجد استخراج قيد التشغيل"
        val imagesOnly = sourceMode == SourceMode.VIDEO && videoMode == VideoMode.FRAMES_ONLY
        if (!imagesOnly) when (engine) {
            EngineKind.GEMINI -> if (geminiKey.isBlank()) return "أدخل Gemini API Key أولاً"
            EngineKind.OPENROUTER -> if (openRouterKey.isBlank()) return "أدخل OpenRouter API Key أولاً"
            EngineKind.VISION -> if (visionKey.isBlank()) return "أدخل مفتاح Google Cloud Vision أولاً"
            EngineKind.LENS -> Unit
        }
        return when (sourceMode) {
            SourceMode.IMAGE -> if (image == null) "اختر صورة أولاً." else null
            SourceMode.FOLDER -> if (folder == null) "اختر مجلد صور أولاً." else null
            SourceMode.MULTI -> if (multi.isEmpty()) "أضف مجلدًا واحدًا على الأقل." else null
            SourceMode.VIDEO -> when {
                video == null -> "اختر فيديو أولاً."
                output == null -> if (imagesOnly) "اختر مجلد الحفظ أولاً — فيه تُحفظ صور الترجمة." else "اختر مجلد حفظ الترجمات أولاً."
                else -> null
            }
        }
    }

    fun start() {
        canStart()?.let { message = it; return }
        // remember what was typed even if the user did not press «حفظ»
        s.geminiModel = geminiModel; s.openRouterModel = openRouterModel
        if (geminiKey.isNotBlank()) s.geminiKey = geminiKey
        if (openRouterKey.isNotBlank()) s.openRouterKey = openRouterKey
        if (visionKey.isNotBlank()) s.visionKey = visionKey

        val src: Source = when (sourceMode) {
            SourceMode.IMAGE -> image!!.let { Source.Image(it.uri, it.name) }
            SourceMode.FOLDER -> Source.Folder(folder!!)
            SourceMode.MULTI -> Source.Multi(multi.map { it.folder })
            SourceMode.VIDEO -> video!!.let { Source.Video(it.uri, it.name, roi.normalized()) }
        }
        val e = engine
        val req = JobRequest(
            source = src,
            output = output,
            engine = e,
            geminiKey = geminiKey.trim(),
            openRouterKey = openRouterKey.trim(),
            visionKey = visionKey.trim(),
            visionDocument = visionDocument,
            visionModel = visionModel,
            lensMultiView = lensMultiView,
            lensLetters = lensLetters,
            geminiModel = geminiModel.trim(),
            openRouterModel = openRouterModel.trim(),
            thinking = thinking,
            workers = s.workersFor(e),
            retries = s.retries,
            cleanMode = s.cleanModeFor(e),
            mergeMode = s.mergeModeFor(e),
            stripDiacritics = s.stripDiacritics,
            bom = s.bom,
            crlf = s.crlf,
            overwrite = s.overwrite,
            rtlMode = s.rtlMode,
            resume = s.resume,
            lensLanguage = s.lensLanguage,
            lensRegion = s.lensRegion,
            scan = s.scanParams(),
            analyzeEvery = s.analyzeEvery,
            videoMode = s.videoMode,
            videoEngine = s.videoEngine,
            gpu = s.gpu,
            saveClean = s.saveClean,
            deleteImagesAfter = s.imagesAfter == com.abdulrahman.hardsubocr.data.ImagesAfter.DELETE,
            lang = s.subLang,
            profile = s.profileFor(e),
            enhance = s.enhanceFor(e),
            mediaHigh = true,
            stabilize = s.stabilizeFor(e),
            aiCrossCheck = aiCrossCheck
        )
        JobManager.start(ctx, req)
    }

    fun stop() = JobManager.stop()

    fun dismissResult() = JobManager.dismiss()

    // ================================================================== results
    fun outputs(): List<JobOutput> = when (val st = job.value) {
        is JobState.Done -> st.outputs
        is JobState.Error -> st.outputs
        else -> emptyList()
    }

    /** A job's result in the editor. */
    fun openInEditor(index: Int) {
        val o = outputs().getOrNull(index) ?: return
        editor.openResult(index, o)
        // 3.0.28: a result read from a video opens with that video in the player
        if (sourceMode == SourceMode.VIDEO) video?.let { editor.linkVideo(it.uri, it.name) }
    }

    /** The editor wrote its file: a result it came from is kept in step, and it is said. */
    fun editorSaved(uri: Uri, entries: List<SubEntry>) {
        val i = editor.jobIndex
        val o = i?.let { outputs().getOrNull(it) }
        if (i != null && o != null) JobManager.replaceOutput(i, o.copy(uri = uri, entries = entries, partial = false))
        message = "✓ تم حفظ ${editor.name}.srt"
    }

    /** Saves the editor's file; false when a «save as» is needed. */
    fun saveEditor(): Boolean =
        editor.save(onSaved = { u, e -> editorSaved(u, e) }, onError = { message = it })

    private fun srtBytes(entries: List<SubEntry>) = Srt.bytes(entries, s.bom, s.crlf, s.rtlMode)

    /** Saves [index] (edited entries if the editor is open on it). Returns false when a "save as" is needed. */
    fun saveOutput(index: Int): Boolean {
        val o = outputs().getOrNull(index) ?: return true
        val entries = o.entries
        val bytes = srtBytes(entries)
        return try {
            val uri = when {
                o.uri != null && Saf.overwrite(ctx, o.uri, bytes) -> o.uri
                o.folderForSave != null -> Saf.writeFile(ctx, o.folderForSave, "${o.name}.srt", Saf.SRT_MIME, bytes, true)
                output != null -> Saf.writeFile(ctx, output!!, "${o.name}.srt", Saf.SRT_MIME, bytes, true)
                else -> return false
            }
            JobManager.replaceOutput(
                index, o.copy(uri = uri, entries = entries, partial = false, savedIn = o.folderForSave?.name ?: output?.name)
            )
            message = "✓ تم حفظ ${o.name}.srt"
            true
        } catch (e: Exception) {
            message = "تعذر الحفظ: ${e.message}"
            true
        }
    }

    fun saveOutputAs(index: Int, target: Uri?) {
        target ?: return
        val o = outputs().getOrNull(index) ?: return
        val entries = o.entries
        if (Saf.overwrite(ctx, target, srtBytes(entries))) {
            JobManager.replaceOutput(index, o.copy(uri = target, entries = entries, partial = false))
            message = "✓ تم الحفظ"
        } else message = "تعذر الحفظ في الملف المختار"
    }

    // ================================================================== settings helpers
    fun clearResumeCache() {
        val n = FileOcrCache.clearAll(ctx)
        message = "تم مسح ذاكرة الاستئناف ($n ملف)"
        bumpSettings()
    }

    fun cacheSizeLabel(): String {
        val n = FileOcrCache.fileCount(ctx)
        return sizeLabel(FileOcrCache.sizeBytes(ctx)) + if (n > 0) " • $n مهمة" else ""
    }

    private fun sizeLabel(b: Long): String =
        if (b < 1024 * 1024) "${(b + 1023) / 1024} KB" else "%.1f MB".format(java.util.Locale.US, b / 1048576.0)

    // ================================================================== working with the screen off
    /** 3.0.14: the last job the phone froze or put to sleep with the screen off (BackgroundWatch). */
    var backgroundStall by mutableStateOf(com.abdulrahman.hardsubocr.job.BackgroundWatch.Report.decode(s.backgroundStall))
        private set

    /** The extraction tab comes back: what the service noted while the app was away. */
    fun refreshBackground() {
        backgroundStall = com.abdulrahman.hardsubocr.job.BackgroundWatch.Report.decode(s.backgroundStall)
        backgroundCardOff = s.backgroundCardOff
    }

    /** The extraction tab's card about the screen off: shown until it is put away or all is set. */
    var backgroundCardOff by mutableStateOf(s.backgroundCardOff)
        private set

    fun hideBackgroundCard() {
        backgroundCardOff = true; s.backgroundCardOff = true
        backgroundStall = null; s.backgroundStall = ""
    }

    /** Tests only: the first-run card shown or not, whatever an earlier test left in the settings. */
    /** A folder of pictures chosen, for the pictures of a ready extraction tab (not saved in the settings). */
    @androidx.annotation.VisibleForTesting
    internal fun setFolderForTest(f: FolderRef, images: Int) {
        sourceMode = SourceMode.FOLDER
        folder = f
        folderImages = images
    }

    @androidx.annotation.VisibleForTesting
    internal fun setBackgroundCardForTest(off: Boolean) {
        backgroundCardOff = off; s.backgroundCardOff = off
    }

    // ================================================================== diagnostic log
    var diagnostics by mutableStateOf(s.diagnostics)
        private set

    fun setDiagnosticsOn(on: Boolean) {
        diagnostics = on; s.diagnostics = on
        DiagLog.enabled = on
        if (on) DiagLog.section("تفعيل السجل")
    }

    fun diagSizeLabel(): String = sizeLabel(DiagLog.sizeBytes())

    fun diagFileName(): String =
        "HardSubOCR_diagnostics_" + java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm", java.util.Locale.US).format(java.util.Date()) + ".txt"

    private fun diagBytes(): ByteArray = DiagLog.export(ctx.deviceInfo())

    /** «حفظ»: writes the log where the user chose (Storage Access Framework). */
    fun saveDiagnostics(target: Uri?) {
        target ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Saf.overwrite(ctx, target, diagBytes()) }.getOrDefault(false) }
            message = if (ok) "✓ تم حفظ ملف التشخيص" else "تعذر حفظ ملف التشخيص"
        }
    }

    /** «مشاركة»: a copy in the app's cache, shared through a content:// link. */
    fun shareDiagnostics(context: android.content.Context) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = java.io.File(ctx.cacheDir, "export").apply { mkdirs() }
                    val f = java.io.File(dir, diagFileName())
                    f.writeBytes(diagBytes())
                    androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                }.getOrNull()
            }
            if (uri == null) {
                message = "تعذر تجهيز ملف التشخيص"; return@launch
            }
            val i = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                putExtra(android.content.Intent.EXTRA_SUBJECT, "HardSub OCR — ملف التشخيص")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(android.content.Intent.createChooser(i, "إرسال ملف التشخيص")) }
                .onFailure { message = "لا يوجد تطبيق للمشاركة" }
        }
    }

    fun clearDiagnostics() {
        DiagLog.clear()
        message = "تم مسح سجل التشخيص"
        bumpSettings()
    }

    fun mergeLabel(c: Choice): String = when (c) {
        Choice.AUTO -> "تلقائي (حسب المحرك)"
        Choice.PRO -> "دمج التكرار الذكي"
        Choice.STRICT_OR_PRECISE -> "دمج الانقسام فقط (آمن)"
        Choice.NONE -> "بدون دمج إطلاقًا"
    }

}
