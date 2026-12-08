package com.abdulrahman.hardsubocr.video

import android.content.Context
import android.graphics.Rect
import android.net.Uri
import com.abdulrahman.hardsubocr.core.CaptureKind
import com.abdulrahman.hardsubocr.core.FrameComposite
import com.abdulrahman.hardsubocr.core.ScanParams
import com.abdulrahman.hardsubocr.core.ScanSegment
import com.abdulrahman.hardsubocr.core.SubtitleTracker
import com.abdulrahman.hardsubocr.core.SubtitleSegmenter
import com.abdulrahman.hardsubocr.core.SegmenterParams
import com.abdulrahman.hardsubocr.core.MaskParams
import com.abdulrahman.hardsubocr.core.SubStyle
import com.abdulrahman.hardsubocr.core.Arbiter
import com.abdulrahman.hardsubocr.core.Timestamps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import com.abdulrahman.hardsubocr.core.ScanMask
import com.abdulrahman.hardsubocr.core.TextMask
import java.util.concurrent.Executors
import java.util.concurrent.Future
import com.abdulrahman.hardsubocr.data.RoiRect

/** One finished subtitle image (composite) + where it came from (for VideoSubFinder-style names). */
class SubImage(
    val argb: IntArray,
    val width: Int,
    val height: Int,
    /** Black-on-white version (TXTImages), when requested. */
    val clean: IntArray?,
    val roiX: Int,
    val roiY: Int,
    val roiW: Int,
    val roiH: Int,
    val frameW: Int,
    val frameH: Int,
    val framesUsed: Int
)

/** Which detector(s) run over the video. */
enum class VideoEngine { ENSEMBLE, CLASSIC, V21, V22, GLYPHS, LETTERS }

/**
 * Decodes the whole video once (every frame, hardware MediaCodec), computes the text masks of the
 * subtitle region on all CPU cores (or the GPU, verified) in parallel and feeds them in order to the
 * selected engine(s):
 *  - CLASSIC: the 2.0 segmenter;  V21: SubScan 2.1;  V22: SubScan 2.2 (stability + motion filter);
 *  - ENSEMBLE: all three on the same frames. 2.1's subtitles are handed out at once (tag "b:<n>")
 *    exactly as 2.1 makes them; the other engines' subtitles are evidence: with [readText] the ones
 *    [Arbiter.needed] picks are handed out to be read (tag "a:<engine>:<index>", engine 0 = 2.2,
 *    1 = 2.0) and [Arbiter.resolve] decides afterwards; without it (frames only) the pieces that
 *    cover time 2.1 left empty are handed out as extra images.
 * Images are the whole subtitle region (like 2.1 and VideoSubFinder), composited from several frames.
 */
class VideoScanner(
    private val context: Context,
    private val uri: Uri,
    private val info: VideoInfo,
    private val roi: RoiRect,
    private val params: ScanParams,
    private val analyzeEvery: Int,
    private val saveClean: Boolean,
    private val engine: VideoEngine,
    private val useGpu: Boolean,
    private val readText: Boolean,
    private val onLog: (String) -> Unit,
    private val onProgress: (fraction: Float, analysedFrames: Int, subtitles: Int) -> Unit,
    private val onSegment: (startUs: Long, endUs: Long, image: SubImage, tag: String?) -> Unit
) {
    class Result(
        val frames: Int,
        val analysed: Int,
        val segments: Int,
        val report: String,
        /**
         * 2.1's subtitles (start, end µs, 1 = its text never left the screen since the piece before),
         * index = n of tag "b:n" in ENSEMBLE; in 2.1 alone the same, in the order of the pieces.
         */
        val base: List<LongArray> = emptyList(),
        /** ENSEMBLE: evidence per engine (0 = 2.2, 1 = 2.0, 2 = 2.1 best single frame), index = i of tag "a:e:i". */
        val alts: List<List<LongArray>> = emptyList(),
        /** Frame period used by the engines (µs), for [Arbiter]. */
        val frameUs: Long = 0,
        val minFrames: Int = 1
    )

    /** What the workers compute for one frame (GLYPHS: the area's pixels and their closed light patches). */
    private class Analysed(
        val mask: TextMask?, val argb: IntArray? = null, val glyphs: com.abdulrahman.hardsubocr.core.GlyphTrack.Frame? = null,
        val letters: IntArray? = null
    )

    private class Store {
        var best: IntArray? = null
        val pool = ArrayList<IntArray>(6)
    }

    /** A finished evidence subtitle in ensemble mode (image parked on disk as JPEG until the end). */
    private class Parked(val startUs: Long, val endUs: Long, val file: File?, val meta: SubImage)

    /** Evidence: 0 = 2.2, 1 = 2.0, 2 = 2.1's single best frame of each of its subtitles. */
    private val parked = Array(3) { ArrayList<Parked>() }
    private val parkDir = File(context.cacheDir, "subscan-park/${System.nanoTime()}")

    fun run(isActive: () -> Boolean): Result {
        val useClassic = engine == VideoEngine.CLASSIC || engine == VideoEngine.ENSEMBLE
        val use21 = engine == VideoEngine.V21 || engine == VideoEngine.ENSEMBLE
        val use22 = engine == VideoEngine.V22 || engine == VideoEngine.ENSEMBLE
        // 3.0.16: the engine that follows the subtitle's letters themselves (GlyphTrack), made on the first frame
        val useGlyphs = engine == VideoEngine.GLYPHS
        var glyphs: com.abdulrahman.hardsubocr.core.GlyphTrack? = null
        var glyphLines = 0
        // 3.0.21: the subtitle followed by its own letters (LetterTrack): one picture per line
        val useLetters = engine == VideoEngine.LETTERS
        var letterTrack: com.abdulrahman.hardsubocr.core.LetterTrack? = null
        var letterLines = 0
        val letterNames = HashSet<Long>()
        // 2.2 is evidence only: the proof that a line never left the screen is needed on 2.1's pieces
        val t22 = if (use22) SubtitleTracker(params.copy(joinUnbroken = false)) else null
        val t21 = if (use21) SubtitleTracker(params.legacy21()) else null
        val classic = if (useClassic) SubtitleSegmenter(
            SegmenterParams(mask = MaskParams(175, 60, 1, params.style == SubStyle.DARK))
        ) else null
        val engines = listOfNotNull(t22?.let { "2.2" }, t21?.let { "2.1" }, classic?.let { "2.0" }, if (useGlyphs) "glyphs" else null, if (useLetters) "letters" else null)
        val stores = Array(3) { HashMap<Int, Store>() }
        val baseList = ArrayList<LongArray>()
        if (engine == VideoEngine.ENSEMBLE) parkDir.mkdirs()
        var rect: Rect? = null
        var frameW = 0
        var frameH = 0
        var frameIndex = 0
        var analysed = 0
        var segments = 0
        var offsetUs = -1L
        var lastNormPts = 0L
        var lastProgressAt = 0L
        val every = analyzeEvery.coerceAtLeast(1)
        val duration = info.durationUs.coerceAtLeast(1)
        var capW = 0
        var capH = 0
        var capStep = 1
        var gridStep = 1
        var gridW = 1
        var gridH = 1

        val workers = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 7)
        // GPU (Adreno / Mali / Xclipse …): per-pixel stage as a Vulkan compute shader on the phone's
        // own driver, verified pixel by pixel against the CPU
        var gpu: VulkanClassifier? = if (useGpu) VulkanClassifier.create { why -> onLog("🖥 Vulkan غير مستخدم: $why — المعالج المركزي") } else null
        if (RustNative.loaded) onLog("🦀 ${RustNative.info}")
        gpu?.let { g ->
            onLog("🖥 Vulkan: ${g.summary}")
            if (g.isSoftware) onLog("🖥 الجهاز لا يقدّم معالجًا رسوميًا حقيقيًا عبر Vulkan (${g.device}) — المعالج المركزي أسرع")
        }
        if (gpu?.isSoftware == true) { gpu?.close(); gpu = null }
        val verified = java.util.concurrent.atomic.AtomicInteger(0)
        val gpuCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val gpuFrames = java.util.concurrent.atomic.AtomicInteger(0)
        val gpuNanos = java.util.concurrent.atomic.AtomicLong(0)
        val gpuOn = java.util.concurrent.atomic.AtomicBoolean(gpu != null)
        fun mask(grid: com.abdulrahman.hardsubocr.core.LumaGrid): TextMask {
            val g = gpu
            if (gpuOn.get() && g != null) {
                val t0 = System.nanoTime()
                val fromGpu = runCatching { g.classify(grid, params) }.getOrNull()
                if (fromGpu != null) {
                    gpuNanos.addAndGet(System.nanoTime() - t0)
                    gpuFrames.incrementAndGet()
                    // first 30 frames, then one frame in 256 for the whole video: checked against the CPU
                    if (verified.get() < 30 || gpuCalls.incrementAndGet() % 256 == 0) {
                        val cpu = ScanMask.classify(grid, params)
                        if (!cpu.contentEquals(fromGpu)) {
                            gpuOn.set(false); onLog("🖥 Vulkan أعطى نتيجة مختلفة عن المعالج المركزي — تم إيقافه والمتابعة على المعالج")
                            return ScanMask.fromClasses(cpu, grid.width, grid.height, params)
                        }
                        if (verified.incrementAndGet() == 30) onLog("🖥 Vulkan على ${g.device}: مطابق للمعالج المركزي بكسلًا بكسل في 30 إطارًا ✓ — التحليل يعمل على المعالج الرسومي")
                    }
                    return ScanMask.fromClasses(fromGpu, grid.width, grid.height, params)
                }
                gpuOn.set(false); onLog("🖥 خطأ في Vulkan — المتابعة على المعالج المركزي")
            }
            return ScanMask.compute(grid, params)
        }
        // 3.0.22: the letters engine's per-frame stage on the GPU (colour + letter shapes), checked against the
        // CPU's own letters on the first 30 frames and then one in 256: any difference turns it off
        val lettersGpuOn = java.util.concurrent.atomic.AtomicBoolean(gpu != null && useLetters)
        val lettersVerified = java.util.concurrent.atomic.AtomicInteger(0)
        val lettersCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val lettersGpuNanos = java.util.concurrent.atomic.AtomicLong(0)
        val lettersGpuFrames = java.util.concurrent.atomic.AtomicInteger(0)
        val lettersCpuNanos = java.util.concurrent.atomic.AtomicLong(0)
        val lettersCpuFrames = java.util.concurrent.atomic.AtomicInteger(0)
        // the same frames timed both ways (after the first few, which make the GPU's buffers): the GPU stays
        // only where it is faster than all the CPU's workers together
        val cmpGpuNanos = java.util.concurrent.atomic.AtomicLong(0)   // GPU busy (one frame at a time)
        val cmpAfterNanos = java.util.concurrent.atomic.AtomicLong(0) // the letters made of its result (on every worker)
        val cmpCpuNanos = java.util.concurrent.atomic.AtomicLong(0)
        val cmpFrames = java.util.concurrent.atomic.AtomicInteger(0)
        fun lettersCpu(fr: RoiFrame): Analysed {
            val t0 = System.nanoTime()
            val a = fr.toArgb(capStep)
            val m = if (RustNative.loaded) {
                val roots = IntArray(capW * capH)
                val prm = com.abdulrahman.hardsubocr.core.ClassicViews.lettersParams(capW, capH)
                if (RustNative.nativeLetterRoots(a, capW, capH, prm, roots)) {
                    com.abdulrahman.hardsubocr.core.ClassicViews.lettersFromRoots(roots, capW, capH)
                } else {
                    com.abdulrahman.hardsubocr.core.ClassicViews.engineLetters(a, capW, capH)
                }
            } else {
                com.abdulrahman.hardsubocr.core.ClassicViews.engineLetters(a, capW, capH)
            }
            lettersCpuNanos.addAndGet(System.nanoTime() - t0); lettersCpuFrames.incrementAndGet()
            return Analysed(null, a, null, m)
        }
        fun lettersOf(fr: RoiFrame): Analysed {
            val g = gpu
            if (lettersGpuOn.get() && g != null && capStep == 1) {
                val res = runCatching { g.letters(fr.y, fr.u, fr.v, fr.w, fr.h) }.getOrNull()
                if (res != null) {
                    val b0 = System.nanoTime()
                    val mask = com.abdulrahman.hardsubocr.core.ClassicViews.lettersFromRoots(res.roots, capW, capH)
                    val afterNs = System.nanoTime() - b0
                    val gpuNs = res.nanos
                    lettersGpuNanos.addAndGet(gpuNs + afterNs); lettersGpuFrames.incrementAndGet()
                    if (lettersVerified.get() < 30 || lettersCalls.incrementAndGet() % 256 == 0) {
                        val c0 = System.nanoTime()
                        val cpu = lettersCpu(fr)
                        val cpuNs = System.nanoTime() - c0
                        val same = cpu.argb!!.contentEquals(res.argb) && (cpu.letters == null && mask == null || cpu.letters != null && mask != null && cpu.letters.contentEquals(mask))
                        if (!same) {
                            if (lettersGpuOn.getAndSet(false)) onLog("🖥 Vulkan أعطى حروفًا مختلفة عن المعالج المركزي — تم إيقافه والمتابعة على المعالج")
                            return cpu
                        }
                        val v = lettersVerified.incrementAndGet()
                        if (v > 5 && v <= 30) { cmpGpuNanos.addAndGet(gpuNs); cmpAfterNanos.addAndGet(afterNs); cmpCpuNanos.addAndGet(cpuNs); cmpFrames.incrementAndGet() }
                        if (v == 30) {
                            val k = cmpFrames.get().coerceAtLeast(1)
                            val gms = cmpGpuNanos.get() / 1e6 / k; val ams = cmpAfterNanos.get() / 1e6 / k; val cms = cmpCpuNanos.get() / 1e6 / k
                            // frames per second each way: the GPU takes one frame at a time and the workers make the
                            // letters of its results together; on the CPU every worker does a whole frame
                            val gpuFps = minOf(1000.0 / gms.coerceAtLeast(0.001), workers * 1000.0 / ams.coerceAtLeast(0.001))
                            val cpuFps = workers * 1000.0 / cms.coerceAtLeast(0.001)
                            if (gpuFps * 1.25 < cpuFps) {
                                lettersGpuOn.set(false)
                                onLog("🖥 Vulkan على ${g.device}: الحروف مطابقة للمعالج المركزي ✓، لكنه هنا أبطأ: %.0f إطار/ث مقابل %.0f على $workers أنوية (المعالج الرسومي %.2f مللي ث للإطار، المركزي %.2f) — المتابعة على المعالج المركزي".format(gpuFps, cpuFps, gms, cms))
                            } else onLog("🖥 Vulkan على ${g.device}: حروف الترجمة مطابقة للمعالج المركزي بكسلًا بكسل في 30 إطارًا ✓ — %.0f إطار/ث مقابل %.0f على $workers أنوية (المعالج الرسومي %.2f مللي ث للإطار، المركزي %.2f): التحليل يعمل على المعالج الرسومي".format(gpuFps, cpuFps, gms, cms))
                        }
                    }
                    return Analysed(null, res.argb, null, mask)
                }
                if (lettersGpuOn.getAndSet(false)) onLog("🖥 خطأ في Vulkan (${runCatching { VulkanNative.nativeError() }.getOrDefault("?")}) — المتابعة على المعالج المركزي")
            }
            return lettersCpu(fr)
        }
        val pool = Executors.newFixedThreadPool(workers) { r -> Thread(r, "subscan").apply { isDaemon = true } }
        val inflight = ArrayDeque<Pair<RoiFrame, Future<Analysed>>>()
        val free = ArrayDeque<RoiFrame>()

        fun image(st: Store, mask: TextMask?): SubImage? {
            // ONE real frame, the one with the most subtitle text (like VideoSubFinder): a multi-frame
            // composite erases a line that is not on every frame (it turned «أبي» into "2.")
            val best = st.best ?: st.pool.firstOrNull() ?: return null
            val r = rect ?: return null
            val argb = best.copyOf()
            val clean = if (saveClean && mask != null) runCatching {
                FrameComposite.clean(argb, capW, capH, params.style, params, mask, maxOf(1, gridStep / capStep))
            }.getOrNull() else null
            return SubImage(argb, capW, capH, clean, r.left, r.top, r.width(), r.height(), frameW, frameH, 1)
        }

        var lastBaseId = -1

        /** [e]: 0 = 2.2, 1 = 2.1, 2 = 2.0. [id]/[continuesId]: 2.1's piece and the piece it continues (see ScanSegment). */
        fun finished(e: Int, startUs: Long, endUs: Long, img: SubImage?, id: Int = -1, continuesId: Int = -1) {
            if (img == null) return
            // 2.1's pieces, in order, with the detector's proof that the text never left since the piece before
            val unbroken = e == 1 && continuesId >= 0 && continuesId == lastBaseId
            if (e == 1) lastBaseId = id
            if (engine != VideoEngine.ENSEMBLE) {
                if (e == 1) baseList.add(longArrayOf(startUs, endUs, if (unbroken) 1L else 0L))
                segments++; onSegment(startUs, endUs, img, null); return
            }
            if (e == 1) {
                val n = baseList.size
                baseList.add(longArrayOf(startUs, endUs, if (unbroken) 1L else 0L))
                segments++
                onSegment(startUs, endUs, img, "b:$n")
                return
            }
            park(if (e == 0) 0 else 1, startUs, endUs, img)
        }

        fun parkBest(st: Store, startUs: Long, endUs: Long) {
            val one = st.best ?: st.pool.firstOrNull() ?: return
            val r = rect ?: return
            park(2, startUs, endUs, SubImage(one, capW, capH, null, r.left, r.top, r.width(), r.height(), frameW, frameH, 1))
        }

        fun closeScan(e: Int, list: List<ScanSegment>) {
            for (c in list) {
                val st = stores[e].remove(c.id) ?: continue
                val img = image(st, c.mask)
                finished(e, c.startUs, c.endUs, img, c.id, c.continuesId)
            }
        }

        fun argbOf(fr: RoiFrame): IntArray = fr.toArgb(capStep)

        fun capture(e: Int, id: Int, kind: CaptureKind, fr: RoiFrame) {
            val st = stores[e].getOrPut(id) { Store() }
            when (kind) {
                CaptureKind.BEST -> st.best = argbOf(fr)
                CaptureKind.POOL -> st.pool.add(argbOf(fr))
                CaptureKind.RESTART -> {
                    st.pool.clear(); st.best = argbOf(fr)
                }
            }
        }

        /** A line [LetterTrack] found: one subtitle, from the frame its letters appeared to the first without them. */
        fun letterLine(l: com.abdulrahman.hardsubocr.core.LetterTrack.Line) {
            val r = rect ?: return
            if (l.endUs - l.startUs < params.minDurationMs * 1000) return
            letterLines++
            segments++
            // 3.0.23: two places on the screen can hold lines of the same time (a sign and a subtitle): each its
            // own picture, so each its own name (the name is the time) — the second a millisecond longer
            var endUs = l.endUs
            while (!letterNames.add((l.startUs / 1000) * 100_000_000L + endUs / 1000)) endUs += 1000
            onSegment(l.startUs, endUs, SubImage(l.argb, capW, capH, null, r.left, r.top, r.width(), r.height(), frameW, frameH, 1), null)
        }

        /** A line the letters engine found: one subtitle, its picture (its own band when another line shared its time). */
        fun glyphLine(l: com.abdulrahman.hardsubocr.core.GlyphTrack.Line) {
            val r = rect ?: return
            val endUs = l.endUs + info.frameUs * every
            if (endUs - l.startUs < params.minDurationMs * 1000) return
            var argb = l.bestArgb
            var top = 0
            var hh = capH
            if (l.overlapped) {
                val lh = l.y1 - l.y0 + 1
                top = (l.y0 - lh).coerceAtLeast(0)
                hh = (minOf(capH, l.y1 + lh + 1) - top).coerceAtLeast(1)
                argb = argb.copyOfRange(top * capW, (top + hh) * capW)
            }
            glyphLines++
            segments++
            onSegment(
                l.startUs, endUs,
                SubImage(argb, capW, hh, null, r.left, r.top + top * capStep, r.width(), hh * capStep, frameW, frameH, 1), null
            )
        }

        fun process(fr: RoiFrame, an: Analysed, grid: com.abdulrahman.hardsubocr.core.LumaGrid) {
            analysed++
            if (useLetters) {
                val t = letterTrack ?: com.abdulrahman.hardsubocr.core.LetterTrack(capW, capH, params.bridgeMs * 1000L, (info.frameUs * every).coerceAtLeast(1)).also { letterTrack = it }
                for (l in t.push(fr.ptsUs, an.argb!!, an.letters)) letterLine(l)
                val now = System.currentTimeMillis()
                if (now - lastProgressAt > 250) {
                    lastProgressAt = now
                    onProgress((fr.ptsUs.toFloat() / duration).coerceIn(0f, 1f), analysed, segments)
                }
                return
            }
            if (useGlyphs) {
                val g = glyphs ?: com.abdulrahman.hardsubocr.core.GlyphTrack(capW, capH).also { glyphs = it }
                for (l in g.push(fr.ptsUs, an.glyphs!!, an.argb!!)) glyphLine(l)
                val now = System.currentTimeMillis()
                if (now - lastProgressAt > 250) {
                    lastProgressAt = now
                    onProgress((fr.ptsUs.toFloat() / duration).coerceIn(0f, 1f), analysed, segments)
                }
                return
            }
            val raw = an.mask!!
            t22?.let { t ->
                val d = t.pushRaw(fr.ptsUs, raw)
                for (c in d.captures) capture(0, c.segId, c.kind, fr)
                closeScan(0, d.closed); for (id in d.discarded) stores[0].remove(id)
            }
            t21?.let { t ->
                val d = t.pushRaw(fr.ptsUs, raw)
                for (c in d.captures) capture(1, c.segId, c.kind, fr)
                closeScan(1, d.closed); for (id in d.discarded) stores[1].remove(id)
            }
            classic?.let { sg ->
                val d = sg.push(fr.ptsUs, grid)
                d.captureFor?.let { id -> stores[2].getOrPut(id) { Store() }.best = argbOf(fr) }
                for (c in d.closed) {
                    val st = stores[2].remove(c.id) ?: continue
                    finished(2, c.startUs, c.endUs, image(st, null))
                }
                for (id in d.discarded) stores[2].remove(id)
            }
            val now = System.currentTimeMillis()
            if (now - lastProgressAt > 250) {
                lastProgressAt = now
                onProgress((fr.ptsUs.toFloat() / duration).coerceIn(0f, 1f), analysed, segments)
            }
        }

        val grids = ArrayDeque<com.abdulrahman.hardsubocr.core.LumaGrid>()
        fun drainOne() {
            val (fr, fut) = inflight.removeFirst()
            process(fr, fut.get(), grids.removeFirst())
            free.addLast(fr)
        }

        var report = ""
        var fus = 0L
        val scanStart = System.nanoTime()
        var minFrames = 1
        var alts: List<List<LongArray>> = emptyList()
        try {
            VideoDecoder(context, uri).apply {
                onCodec = { name, sw ->
                    val vendor = when {
                        name.startsWith("c2.qti") || name.startsWith("OMX.qcom") -> " — Qualcomm"
                        name.startsWith("c2.mtk") || name.startsWith("OMX.MTK") -> " — MediaTek"
                        name.startsWith("c2.exynos") || name.startsWith("OMX.Exynos") -> " — Samsung"
                        else -> ""
                    }
                    onLog(if (sw) "🎞 فك الترميز برمجيًا: $name" else "🎞 فك الترميز بالعتاد: $name$vendor")
                }
            }.decode(
                isActive = isActive,
                want = { _ ->
                    val take = frameIndex % every == 0
                    frameIndex++
                    take
                },
                onFrame = { pts, img ->
                    if (offsetUs < 0) offsetUs = if (pts > 500_000) pts else 0L
                    val t = (pts - offsetUs).coerceAtLeast(0)
                    lastNormPts = maxOf(lastNormPts, t)
                    val r = rect ?: Yuv.roiPixels(img, roi).also {
                        rect = it
                        frameW = img.cropRect.width()
                        frameH = img.cropRect.height()
                        capStep = maxOf(1, (it.width() + 1919) / 1920) // composites <= 1920 px wide
                        capW = maxOf(1, it.width() / capStep)
                        capH = maxOf(1, it.height() / capStep)
                        gridStep = Yuv.gridStep(it.width())
                        gridW = maxOf(1, it.width() / gridStep)
                        gridH = maxOf(1, it.height() / gridStep)
                    }
                    val fr = free.removeFirstOrNull() ?: RoiFrame(r.width(), r.height())
                    fr.fill(img, r)
                    fr.ptsUs = t
                    val grid = fr.grid(gridStep)
                    grids.addLast(grid)
                    inflight.addLast(fr to pool.submit<Analysed> {
                        if (useLetters) {
                            // the area's pixels and their letters (every light shape in a dark outline, any colour:
                            // the tracker keeps the line's own), on the GPU or the workers; followed in order in process()
                            lettersOf(fr)
                        } else if (useGlyphs) {
                            // the area's pixels and their patches, on the workers; followed in order in process()
                            val a = fr.toArgb(capStep)
                            Analysed(null, a, com.abdulrahman.hardsubocr.core.GlyphTrack.extract(a, capW, capH))
                        } else Analysed(mask(grid))
                    })
                    while (inflight.size > workers + 1) drainOne()
                    isActive()
                }
            )
            while (inflight.isNotEmpty() && isActive()) drainOne()
            if (isActive()) {
                val endUs = lastNormPts + info.frameUs * every
                t22?.let { t -> closeScan(0, t.finish(endUs).closed) }
                t21?.let { t -> closeScan(1, t.finish(endUs).closed) }
                glyphs?.let { g -> for (l in g.finish()) glyphLine(l) }
                letterTrack?.let { t -> for (l in t.finish(endUs)) letterLine(l) }
                classic?.let { sg ->
                    for (c in sg.finish(endUs).closed) {
                        val st = stores[2].remove(c.id) ?: continue
                        finished(2, c.startUs, c.endUs, image(st, null))
                    }
                }
                if (engine == VideoEngine.ENSEMBLE) {
                    fus = (info.frameUs * every).coerceAtLeast(1)
                    minFrames = maxOf(3, (params.minDurationMs * 1000 / fus).toInt())
                    alts = parked.map { l -> l.map { longArrayOf(it.startUs, it.endUs) } }
                    val (rep, extra) = endOfScan(baseList, fus, minFrames, isActive)
                    report = rep
                    segments += extra
                } else report = "engine ${engines.joinToString()}: $segments subtitles\n"
                if (useGlyphs) onLog("🔤 محرك الحروف: $glyphLines سطر — كل سطر من أول إطار ظهرت فيه حروفه إلى آخر إطار بقيت فيه")
                if (useLetters) {
                    val secs = (System.nanoTime() - scanStart) / 1e9
                    onLog("⏱ حُلّل %d إطارًا في %.0f ثانية — %.0f إطار/ث (فك الترميز والتحليل معًا)".format(analysed, secs, analysed / secs.coerceAtLeast(0.001)))
                    onLog("🔤 المحرك: $letterLines سطر — صورة واحدة لكل سطر، من أول إطار ظهرت فيه حروفه إلى أول إطار غابت عنه")
                    val gf = lettersGpuFrames.get(); val cf = lettersCpuFrames.get()
                    val gms = if (gf > 0) lettersGpuNanos.get() / 1e6 / gf else 0.0
                    val cms = if (cf > 0) lettersCpuNanos.get() / 1e6 / cf else 0.0
                    val line = when {
                        gf > 0 && cf > 0 -> "🖥 الحروف: المعالج الرسومي (${gpu?.device ?: "GPU"}) %.2f مللي ث للإطار في %d إطارًا، والمعالج المركزي %.2f مللي ث للإطار في %d إطار مطابقة — أسرع ×%.1f".format(gms, gf, cms, cf, if (gms > 0) cms / gms else 0.0)
                        gf > 0 -> "🖥 الحروف: المعالج الرسومي (${gpu?.device ?: "GPU"}) %.2f مللي ث للإطار في %d إطارًا".format(gms, gf)
                        else -> "🖥 الحروف: المعالج المركزي %.2f مللي ث للإطار في %d إطارًا (على $workers أنوية معًا)".format(cms, cf)
                    }
                    onLog(line)
                    report = "== $line\n" + report
                }
                // 3.0.5: how often 2.1 kept a line whole that moving scenery had cut (for the report)
                t21?.let { t ->
                    if (t.linkOk + t.linkNoLine + t.linkGone + t.linkNew > 0) {
                        val line = "🔗 2.1: ${t.joinedPieces} قطعة صارت مع سطرها قطعة واحدة (سطر لم يغادر الشاشة) — " +
                            "ربط ${t.linkOk}، رُفض ${t.linkNoLine + t.linkGone + t.linkNew} (لا سطر ثابت ${t.linkNoLine}، غادر ${t.linkGone}، جديد ${t.linkNew})، " +
                            "فُكّ بعد المراقبة ${t.breakVoid + t.breakGone + t.breakNew}"
                        if (t.joinedPieces > 0) onLog(line)
                        report = "== $line\n" + report
                    }
                }
                val gf = gpuFrames.get()
                if (gf > 0) {
                    val ms = gpuNanos.get() / 1e6 / gf
                    val line = "🖥 Vulkan (${gpu?.device ?: "GPU"}) حلّل $gf إطارًا — %.2f مللي ث للإطار".format(ms)
                    onLog(line)
                    report = "== $line\n" + report
                }
                onProgress(1f, analysed, segments)
            }
        } finally {
            pool.shutdownNow()
            gpu?.close()
            gpu = null
            inflight.clear()
            for (m in stores) m.clear()
            if (engine != VideoEngine.ENSEMBLE || !readText) close()
        }
        return Result(frameIndex, analysed, segments, report, baseList.toList(), alts, fus, minFrames)
    }

    private fun park(k: Int, startUs: Long, endUs: Long, img: SubImage) {
        val f = File(parkDir, "$k-${parked[k].size}.jpg")
        val ok = runCatching {
            val b = Bitmap.createBitmap(img.argb, img.width, img.height, Bitmap.Config.ARGB_8888)
            try {
                f.outputStream().use { o -> b.compress(Bitmap.CompressFormat.JPEG, 95, o) }
            } finally {
                b.recycle()
            }
        }.isSuccess
        parked[k].add(
            Parked(
                startUs, endUs, if (ok) f else null,
                SubImage(IntArray(0), img.width, img.height, null, img.roiX, img.roiY, img.roiW, img.roiH, img.frameW, img.frameH, img.framesUsed)
            )
        )
    }

    /** Deletes the parked evidence images (call when the job is done with this scanner). */
    fun close() {
        runCatching { parkDir.deleteRecursively() }
        for (l in parked) l.clear()
    }

    private val names = listOf("2.2", "2.0", "أوضح إطار في 2.1")

    /**
     * End of an ENSEMBLE scan: the report of what each engine found; in frames-only mode the
     * evidence pieces covering time 2.1 left empty are handed out as extra images.
     * Returns (report, extra images).
     */
    private fun endOfScan(base: List<LongArray>, fus: Long, minFrames: Int, isActive: () -> Boolean): Pair<String, Int> {
        val sb = StringBuilder()
        sb.append("== 2.1 (الأساس): ").append(base.size).append(" ترجمة\n")
        for (b in base) sb.append(Timestamps.srt(b[0] / 1000)).append(" --> ").append(Timestamps.srt(b[1] / 1000)).append('\n')
        for (e in 0..1) {
            val l = parked[e]
            sb.append("== ").append(names[e]).append(" (شاهد): ").append(l.size).append(" ترجمة\n")
            for (p in l) sb.append(Timestamps.srt(p.startUs / 1000)).append(" --> ").append(Timestamps.srt(p.endUs / 1000)).append('\n')
        }
        var extra = 0
        if (!readText) {
            val basePieces = base.map { Arbiter.Piece(it[0], it[1], null) }
            val altPieces = (0..1).map { e -> parked[e].map { Arbiter.Piece(it.startUs, it.endUs, null) } }
            val gaps = Arbiter.gapPieces(basePieces, altPieces, fus, minFrames)
            sb.append("== صور إضافية في أوقات تركها 2.1 فارغة: ").append(gaps.size).append('\n')
            for (g in gaps) {
                if (!isActive()) break
                val e = g[0].toInt()
                sb.append(Timestamps.srt(g[2] / 1000)).append(" --> ").append(Timestamps.srt(g[3] / 1000)).append("   من ").append(names[e]).append('\n')
                if (out(parked[e][g[1].toInt()], g[2], g[3], null)) extra++
            }
        }
        return sb.toString() to extra
    }

    private fun out(p: Parked, startUs: Long, endUs: Long, tag: String?): Boolean {
        val f = p.file ?: return false
        val b = BitmapFactory.decodeFile(f.absolutePath) ?: return false
        val argb = try {
            IntArray(b.width * b.height).also { a -> b.getPixels(a, 0, b.width, 0, 0, b.width, b.height) }
        } finally {
            b.recycle()
        }
        val m = p.meta
        onSegment(startUs, endUs, SubImage(argb, m.width, m.height, null, m.roiX, m.roiY, m.roiW, m.roiH, m.frameW, m.frameH, m.framesUsed), tag)
        return true
    }

    /**
     * ENSEMBLE reading mode, after 2.1's subtitles have been read: hands out the evidence pieces
     * [need] (from [Arbiter.needed], indices per engine of [Result.alts]) with tag "a:e:i".
     * Returns a report line.
     */
    fun emitEvidence(need: List<List<Int>>, isActive: () -> Boolean): String {
        var n = 0
        for ((e, list) in need.withIndex()) for (i in list) {
            if (!isActive()) break
            val p = parked.getOrNull(e)?.getOrNull(i) ?: continue
            if (out(p, p.startUs, p.endUs, "a:$e:$i")) n++
        }
        return "== قراءة الشهود: $n صورة (حيث يختلف 2.2 أو 2.0 عن 2.1، أو حيث لم يُقرأ من صورة 2.1 شيء)\n"
    }
}
