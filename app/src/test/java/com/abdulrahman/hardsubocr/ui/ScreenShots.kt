package com.abdulrahman.hardsubocr.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.viewmodel.compose.viewModel
import com.abdulrahman.hardsubocr.core.SubEntry
import com.abdulrahman.hardsubocr.core.MultiReplace
import com.abdulrahman.hardsubocr.job.JobManager
import com.abdulrahman.hardsubocr.job.JobOutput
import com.abdulrahman.hardsubocr.job.JobState
import com.abdulrahman.hardsubocr.job.LogLine
import com.abdulrahman.hardsubocr.job.Progress
import com.abdulrahman.hardsubocr.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Every tab on a phone held upright, a phone on its side and a tablet, rendered by Robolectric's
 * native graphics (no device in the build loop). Pictures go to app/build/shots (workflow
 * "UI screenshots" publishes them). A job's states are shown with sample data; nothing runs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ScreenShots {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val log = listOf(
        "✓ 0_12_04_310__0_12_06_120  ←  هوليا هي آخر همي الآن",
        "✓ 0_12_06_900__0_12_08_400  ←  - هوليا ⏎ - ابتعدي يا جوليزار",
        "↻ 0_12_09_050__0_12_10_600  —  إعادة المحاولة بعد 4 ث (429)",
        "✓ 0_12_11_000__0_12_12_900  ←  هوليا. ساعدوني ⏎ ماذا حدث؟",
        "♻ 0_12_13_200__0_12_15_000  ←  أريد أمي",
        "✓ 0_12_15_400__0_12_17_100  ←  بخير بخير أجل أنا بخير",
        "✖ 0_12_17_800__0_12_19_000  —  OpenRouter: انتهت مهلة الاتصال",
        "✓ 0_12_19_500__0_12_21_200  ←  هوليا. استيقظي"
    ).mapIndexed { i, t -> LogLine(100L - i, t) }

    /** Video «استخراج كامل», stage 2: every image is out, the engine reads them. */
    private val running = JobState.Running(
        Progress(
            title = "الحلقة 12", phase = "المرحلة 2 من 2 · قراءة النصوص بـ Gemini (gemini-3.5-flash-lite)", fraction = 0.77f,
            done = 418, total = 996, ok = 402, empty = 11, failed = 5, cached = 0, retries = 7,
            speed = 3.4, etaSec = 172.0, unitIndex = 0, unitCount = 1, decodeFraction = 1f, log = log,
            elapsedSec = 431.0, frames = 64410, framesPerSec = 238.0, subtitlesFound = 996, stage = 2
        )
    )

    /** Stage 1: the images are being extracted; reading starts when they are all out. */
    private val runningImages = JobState.Running(
        Progress(
            title = "الحلقة 12", phase = "المرحلة 1 من 2 · استخراج الصور 64% • 41230 إطار • 612 ترجمة", fraction = 0.38f,
            done = 0, total = 612, ok = 0, empty = 0, failed = 0, cached = 0, retries = 0,
            speed = 0.0, etaSec = 98.0, unitIndex = 0, unitCount = 1, decodeFraction = 0.64f,
            log = listOf(
                "🖼 00:12:11,000 → 00:12:12,900  (41 إطار)",
                "🖼 00:12:13,200 → 00:12:15,000  (38 إطار)",
                "🖼 00:12:15,400 → 00:12:17,100  (35 إطار)",
                "✓ Google Lens جاهز — المرحلة 1: استخراج صور الترجمة كلها، ثم المرحلة 2: قراءتها تلقائيًا"
            ).mapIndexed { i, t -> LogLine(10L - i, t) },
            elapsedSec = 175.0, frames = 41230, framesPerSec = 238.0, subtitlesFound = 612, stage = 1
        )
    )

    private val done = JobState.Done(
        outputs = listOf(
            JobOutput(
                "الحلقة 12", Uri.parse("content://sample/episode12.srt"),
                listOf(SubEntry(724310, 726120, "هوليا هي آخر همي الآن"), SubEntry(726900, 728400, "- هوليا\n- ابتعدي يا جوليزار")),
                savedIn = "Movies/Subtitles", folderForSave = null
            )
        ),
        stopped = false, elapsedSec = 412.0, summary = "اكتمل الاستخراج: 612 ترجمة"
    )

    /** «استخراج كامل» done: its images can be deleted from the result (3.0.14, «اسألني»). */
    private val doneImages = JobState.Done(
        outputs = listOf(
            JobOutput(
                "الحلقة 12", Uri.parse("content://sample/episode12.srt"),
                listOf(SubEntry(724310, 726120, "رون لديها الكثير من الأصدقاء الذكون"), SubEntry(726900, 728400, "ايه؟ أهاذا؟")),
                savedIn = "Movies/Subtitles", folderForSave = null,
                info = "صور الترجمة محفوظة في: Subtitles/الحلقة 12_RGBImages (612 صورة)",
                images = listOf(com.abdulrahman.hardsubocr.data.FolderRef(Uri.parse("content://sample/tree"), "doc:rgb", "الحلقة 12_RGBImages")),
                imageCount = 612
            )
        ),
        stopped = false, elapsedSec = 412.0, summary = "اكتمل الاستخراج: 612 ترجمة"
    )

    private fun shot(
        name: String, tab: Tab, state: JobState = JobState.Idle, bgCard: Boolean = false, fontScale: Float = 1f,
        setup: ((MainViewModel) -> Unit)? = null,
        look: Pair<com.abdulrahman.hardsubocr.ui.theme.ThemeMode, com.abdulrahman.hardsubocr.ui.theme.Design>? = null,
        before: (() -> Unit)? = null
    ) {
        JobManager.preview(state)
        // 3.0.26: the look of this picture (the Application keeps it between tests: put back after)
        com.abdulrahman.hardsubocr.ui.theme.Appearance.mode = look?.first ?: com.abdulrahman.hardsubocr.ui.theme.ThemeMode.SYSTEM
        com.abdulrahman.hardsubocr.ui.theme.Appearance.design = look?.second ?: com.abdulrahman.hardsubocr.ui.theme.Design.EMERALD
        rule.setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val vm: MainViewModel = viewModel()
                    // Robolectric keeps the first test's Application in the view-model factory, so the
                    // settings of this test's Application never reach it: set the view model itself.
                    // The first-run card about the screen off (3.0.13) only in its own pictures.
                    androidx.compose.runtime.remember(vm) {
                        vm.setBackgroundCardForTest(!bgCard)
                        // that shared Application also keeps what a test chose: Lens unless the test says
                        vm.chooseEngine(com.abdulrahman.hardsubocr.core.EngineKind.LENS)
                        setup?.invoke(vm)
                        true
                    }
                    // the phone's text size (Settings → Display → Font size) as Compose sees it
                    val d = androidx.compose.ui.platform.LocalDensity.current
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * fontScale)
                    ) {
                        Shell(vm, tab, onTab = {}, onOpenRoi = {}, onOpenEditor = {})
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        if (before != null) {
            before()
            rule.waitForIdle()
        }
        val view = rule.activity.window.decorView
        val bmp = runCatching { hardwareShot(view) }.getOrElse {
            println("hardware capture failed for $name: $it — software drawing")
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { b -> view.draw(android.graphics.Canvas(b)) }
        }
        val dir = File("build/shots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        JobManager.preview(JobState.Idle)
        com.abdulrahman.hardsubocr.ui.theme.Appearance.mode = com.abdulrahman.hardsubocr.ui.theme.ThemeMode.SYSTEM
        com.abdulrahman.hardsubocr.ui.theme.Appearance.design = com.abdulrahman.hardsubocr.ui.theme.Design.EMERALD
    }

    // ------------------------------------------------------------------ 3.0.26: the editor, the looks, the RTL fix

    /** A subtitle picture as the extraction writes it: the subtitle area, white letters outlined in black. */
    private fun stripOf(lines: List<String>, shade: Int): Bitmap {
        val w = 1254; val h = 214
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
            android.graphics.Color.rgb(64 + shade, 80, 96), android.graphics.Color.rgb(150, 118 - shade / 2, 92), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = android.graphics.Color.rgb(40, 34, 36)
        c.drawCircle(w * 0.2f, h * 0.2f, h * 0.5f, p)
        p.textAlign = android.graphics.Paint.Align.CENTER
        p.textSize = 54f
        lines.forEachIndexed { k, line ->
            val y = h * (if (lines.size == 1) 0.62f else 0.42f + 0.36f * k)
            p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 7f; p.color = android.graphics.Color.BLACK
            c.drawText(line, w / 2f, y, p)
            p.style = android.graphics.Paint.Style.FILL; p.color = android.graphics.Color.WHITE
            c.drawText(line, w / 2f, y, p)
        }
        return b
    }

    private val editorEntries = listOf(
        SubEntry(724310, 726120, "هوليا هي آخر همي الآن"),
        SubEntry(726900, 728400, "- هوليا\n- ابتعدي يا جوليزار"),
        SubEntry(729050, 729250, "Kurbanoğlu"),
        SubEntry(731000, 732900, "هوليا. ساعدوني\nماذا حدث؟"),
        SubEntry(733200, 735000, "أريد أمي"),
        SubEntry(735400, 737100, "بخير بخير أجل أنا بخير"),
        SubEntry(737800, 739000, "أبي"),
        SubEntry(739500, 741200, "هوليا. استيقظي")
    )

    private fun openEditor(vm: MainViewModel, select: Int?) {
        val pics = editorEntries.mapIndexed { k, e ->
            val uri = Uri.parse("content://sample/pic/$k")
            val lines = if (k == 2) listOf("Kurbanoğlu") else if (k == 3) listOf("هوليا. ساعدوني", "ماذا حدث؟") else e.text.split("\n")
            PictureLoader.fixed[uri] = stripOf(lines, k * 9).asImageBitmap()
            // the picture of the third cue was read wrong: the reading has the credit's name
            EditorPic(e.startMs, e.endMs, uri, com.abdulrahman.hardsubocr.core.Timestamps.vsfName(e.startMs, e.endMs))
        }
        vm.editor.previewForTest("الحلقة 12", editorEntries, pics, select)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_18_editor_start() = shot("phone_18_editor_start", Tab.EDITOR, doneImages)
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_19_editor() = shot("phone_19_editor", Tab.EDITOR, setup = { openEditor(it, null) })
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_20_editor_cue() = shot("phone_20_editor_cue", Tab.EDITOR, setup = { openEditor(it, 1) })
    @Test @Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi") fun phone_21_editor_light() = shot("phone_21_editor_light", Tab.EDITOR, setup = { openEditor(it, null) })
    @Test @Config(qualifiers = "w360dp-h780dp-port-night-xxhdpi") fun phone_22_editor_small_review() = shot("phone_22_editor_small_review", Tab.EDITOR, setup = { openEditor(it, null) }) {
        rule.onNodeWithText("للمراجعة 1").performClick()
        rule.mainClock.advanceTimeBy(1_000)
    }
    /** A line reversed by hand (Subtitle Edit's «Reverse RTL start/end»): the dashes at the other end, the player's view right. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_30_editor_reverse_line() =
        shot("phone_30_editor_reverse_line", Tab.EDITOR, setup = { openEditor(it, 1); it.editor.rtlTool(1, RtlTool.REVERSE) })
    // ------------------------------------------------------------------ 3.0.28: Subtitle Edit's tools

    private val replaceEntries = listOf(
        SubEntry(361000, 363000, "اتساءل .. اذا كانت رون تشان ستسعد ."),
        SubEntry(363500, 365000, "هل أنت بخير ؟"),
        SubEntry(365400, 367000, "- نعم ، أنا بخير\n- حقًا ؟"),
        SubEntry(367500, 368600, "رون تشان !"),
        SubEntry(369000, 371000, "لا شيء هنا يحتاج تعديلًا")
    )

    private fun openReplaceSample(vm: MainViewModel) {
        // the activity's own files (the view model's application can be an earlier test's)
        ReplaceRules.save(
            rule.activity,
            listOf(
                MultiReplace.Category("ترقيم عربي", true, listOf(
                    MultiReplace.Rule(" +([.؟!،])", "$1", "المسافة قبل علامة الترقيم", true, MultiReplace.Type.RegularExpression),
                    MultiReplace.Rule("..", "…", "نقطتان", true, MultiReplace.Type.CaseSensitive)
                )),
                MultiReplace.Category("أسماء", false, listOf(MultiReplace.Rule("رون تشان", "رون-تشان", "", true, MultiReplace.Type.CaseInsensitive, wholeWord = true)))
            )
        )
        vm.editor.previewForTest("الحلقة 3", replaceEntries, emptyList(), null)
    }

    /** Lines picked by a long press (Subtitle Edit's selection), the bar of their tools. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_36_editor_marks() =
        shot("phone_36_editor_marks", Tab.EDITOR, setup = { openEditor(it, null); it.editor.startMarking(1); it.editor.toggleMark(3) })

    /** «Reverse RTL start/end (selected lines)» on two picked lines; the others as they were. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_37_marks_reversed() =
        shot("phone_37_marks_reversed", Tab.EDITOR, setup = {
            openReplaceSample(it); it.editor.startMarking(0); it.editor.toggleMark(3); it.editor.rtlToolMarked(RtlTool.REVERSE)
        })

    /** Find and replace: «؟» found, lit in its line. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_38_find_replace() =
        shot("phone_38_find_replace", Tab.EDITOR, setup = { openReplaceSample(it) }) {
            rule.onNode(androidx.compose.ui.test.hasContentDescription("بحث واستبدال")).performClick()
            rule.mainClock.advanceTimeBy(800)
            rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInput(" ؟")
            rule.onNodeWithText("التالي").performClick()
            rule.mainClock.advanceTimeBy(1_000)
        }

    /** Multiple replace: the rules. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_39_multiple_replace_rules() =
        shot("phone_39_multiple_replace_rules", Tab.EDITOR, setup = { openReplaceSample(it) }) {
            rule.onNode(androidx.compose.ui.test.hasContentDescription("المزيد")).performClick()
            rule.mainClock.advanceTimeBy(500)
            rule.onNodeWithText("استبدال متعدد…").performClick()
            rule.mainClock.advanceTimeBy(1_500)
        }

    /** Multiple replace: what the rules do, line by line. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi") fun phone_40_multiple_replace_preview() =
        shot("phone_40_multiple_replace_preview", Tab.EDITOR, setup = { openReplaceSample(it) }) {
            rule.onNode(androidx.compose.ui.test.hasContentDescription("المزيد")).performClick()
            rule.mainClock.advanceTimeBy(500)
            rule.onNodeWithText("استبدال متعدد…").performClick()
            rule.mainClock.advanceTimeBy(1_500)
            rule.onNodeWithText("المعاينة", substring = true).performClick()
            rule.mainClock.advanceTimeBy(1_000)
        }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi") fun tablet_12_multiple_replace() =
        shot("tablet_12_multiple_replace", Tab.EDITOR, setup = { openReplaceSample(it) }) {
            rule.onNode(androidx.compose.ui.test.hasContentDescription("المزيد")).performClick()
            rule.mainClock.advanceTimeBy(500)
            rule.onNodeWithText("استبدال متعدد…").performClick()
            rule.mainClock.advanceTimeBy(1_500)
        }

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi") fun land_7_editor() = shot("land_7_editor", Tab.EDITOR, setup = { openEditor(it, 3) })
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi") fun tablet_7_editor() = shot("tablet_7_editor", Tab.EDITOR, setup = { openEditor(it, 1) })
    @Test @Config(qualifiers = "w800dp-h1280dp-port-night-xhdpi") fun tablet_8_upright_editor() = shot("tablet_8_upright_editor", Tab.EDITOR, setup = { openEditor(it, 0) })

    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_23_appearance() = shot("phone_23_appearance", Tab.SETTINGS) {
        rule.onNodeWithText("المظهر").performClick()
        rule.mainClock.advanceTimeBy(1_500)
    }
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_24_appearance_sand_light() =
        shot("phone_24_appearance_sand_light", Tab.SETTINGS, look = com.abdulrahman.hardsubocr.ui.theme.ThemeMode.LIGHT to com.abdulrahman.hardsubocr.ui.theme.Design.SAND) {
            rule.onNodeWithText("المظهر").performClick()
            rule.mainClock.advanceTimeBy(1_500)
        }
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_25_sapphire() =
        shot("phone_25_sapphire", Tab.EXTRACT, look = com.abdulrahman.hardsubocr.ui.theme.ThemeMode.DARK to com.abdulrahman.hardsubocr.ui.theme.Design.SAPPHIRE)
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_26_dusk_light() =
        shot("phone_26_dusk_light", Tab.EXTRACT, look = com.abdulrahman.hardsubocr.ui.theme.ThemeMode.LIGHT to com.abdulrahman.hardsubocr.ui.theme.Design.DUSK)
    @Test @Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi") fun phone_27_sand_dark_on_light_phone() =
        shot("phone_27_sand_dark_on_light_phone", Tab.PROCESS, done, look = com.abdulrahman.hardsubocr.ui.theme.ThemeMode.DARK to com.abdulrahman.hardsubocr.ui.theme.Design.SAND)
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi") fun tablet_9_dusk_editor() =
        shot("tablet_9_dusk_editor", Tab.EDITOR, setup = { openEditor(it, 1) }, look = com.abdulrahman.hardsubocr.ui.theme.ThemeMode.DARK to com.abdulrahman.hardsubocr.ui.theme.Design.DUSK)

    /** Settings → ملف SRT: Subtitle Edit's three right-to-left fixes, «Reverse RTL start/end» chosen, as a left-to-right player shows it. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_28_srt_rtl() = shot("phone_28_srt_rtl", Tab.SETTINGS) {
        rule.onNodeWithText("ملف SRT").performClick()
        rule.mainClock.advanceTimeBy(1_500)
        rule.onNodeWithText("عكس بداية السطر ونهايته").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1_000)
        // the line as a left-to-right player shows the file: the full stop and the dash at their ends
        rule.onNodeWithText("في مشغّل يعرض من اليسار").performScrollTo()
        rule.mainClock.advanceTimeBy(1_000)
    }

    /** The deck on the extraction tab: the engine card opened by its own header. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_29_deck_engine() = shot("phone_29_deck_engine", Tab.EXTRACT) {
        rule.onNodeWithText("محرك القراءة").performClick()
        rule.mainClock.advanceTimeBy(1_500)
    }

    // ------------------------------------------------------------------ 3.0.27: home, motion, the glow, the glass

    /** A folder of pictures chosen: the next-step card says all is set. */
    private val folderChosen: (MainViewModel) -> Unit = { vm ->
        vm.setFolderForTest(com.abdulrahman.hardsubocr.data.FolderRef(Uri.parse("content://sample/tree"), "doc:eps", "الحلقة 12_RGBImages"), 612)
    }

    /**
     * Frames of a motion: [act] at time 0, then a picture every [stepMs] ms, side by side at a third of
     * their size, in build/shots/[name].png.
     */
    private fun filmstrip(name: String, frames: Int, stepMs: Long, act: () -> Unit) {
        val view = rule.activity.window.decorView
        rule.mainClock.autoAdvance = false
        val pics = ArrayList<Bitmap>()
        try {
            act()
            for (k in 0 until frames) {
                if (k > 0) rule.mainClock.advanceTimeBy(stepMs) else rule.mainClock.advanceTimeByFrame()
                // the clock stays where it is; what the main thread still has to do is done (the renderer's buffer)
                rule.waitForIdle()
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                // with the clock held the GPU renderer gives no frame here: the frames are drawn in software
                // (the bar's glass is then a plain tint; the cards, their sizes and gaps are drawn as they are)
                val full = runCatching { hardwareShot(view) }.getOrElse {
                    Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { b -> view.draw(android.graphics.Canvas(b)) }
                }
                pics += Bitmap.createScaledBitmap(full, full.width / 3, full.height / 3, true)
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        val w = pics.sumOf { it.width } + (pics.size - 1) * 6
        val out = Bitmap.createBitmap(w, pics[0].height + 40, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.drawColor(android.graphics.Color.WHITE)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f; color = android.graphics.Color.BLACK }
        var x = 0f
        pics.forEachIndexed { k, b ->
            c.drawBitmap(b, x, 40f, null)
            c.drawText(if (k == 0) "0 ms" else "${k * stepMs} ms", x + 8f, 30f, p)
            x += b.width + 6
        }
        val dir = File("build/shots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_31_ready() = shot("phone_31_ready", Tab.EXTRACT, setup = folderChosen)
    @Test @Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi") fun phone_31b_ready_light() =
        shot("phone_31b_ready_light", Tab.EXTRACT, setup = folderChosen)

    /** The source card open and the tab scrolled: its content passes under the glass bar. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_32_bar_over_content() = shot("phone_32_bar_over_content", Tab.EXTRACT) {
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 700f) }
        rule.mainClock.advanceTimeBy(1_000)
    }
    @Test @Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi") fun phone_32b_bar_over_content_light() = shot("phone_32b_bar_over_content_light", Tab.EXTRACT) {
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 700f) }
        rule.mainClock.advanceTimeBy(1_000)
    }

    /** A card of the deck opening (the engine card, while the source card closes), frame by frame. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_33_deck_motion_open() = shot("phone_33_deck_motion_open", Tab.EXTRACT) {
        filmstrip("phone_33_strip_open", 9, 50) { rule.onNodeWithText("محرك القراءة").performSemanticsAction(SemanticsActions.OnClick) }
        rule.mainClock.advanceTimeBy(1_000)
    }

    /** The open card closing by its header, frame by frame. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_34_deck_motion_close() = shot("phone_34_deck_motion_close", Tab.EXTRACT) {
        filmstrip("phone_34_strip_close", 9, 50) { rule.onNodeWithText("المصدر").performSemanticsAction(SemanticsActions.OnClick) }
        rule.mainClock.advanceTimeBy(1_000)
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi") fun land_8_home() = shot("land_8_home", Tab.EXTRACT)
    @Test @Config(qualifiers = "w800dp-h1280dp-port-night-xhdpi") fun tablet_10_upright_home() = shot("tablet_10_upright_home", Tab.EXTRACT)
    @Test @Config(qualifiers = "w1280dp-h800dp-land-notnight-xhdpi") fun tablet_11_home_light() = shot("tablet_11_home_light", Tab.EXTRACT, setup = folderChosen)

    /** A frame of a drama with a two-line subtitle, the upper line high in the picture. */
    private fun sampleFrame(w: Int, h: Int, shade: Int = 0): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
            android.graphics.Color.rgb(70 + shade, 92, 104), android.graphics.Color.rgb(176, 140 - shade, 112), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = android.graphics.Color.rgb(60, 44, 38)
        c.drawCircle(w * 0.62f, h * 0.42f, h * 0.30f, p)
        p.color = android.graphics.Color.rgb(32, 30, 34)
        c.drawCircle(w * 0.30f, h * 0.55f, h * 0.36f, p)
        p.textAlign = android.graphics.Paint.Align.CENTER
        p.textSize = h * 0.075f
        for ((line, y) in listOf("- لم أنظر إلى أي امرأة غيرك قط" to h * 0.70f, "- أعرف ذلك" to h * 0.82f)) {
            p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = h * 0.012f; p.color = android.graphics.Color.BLACK
            c.drawText(line, w / 2f, y, p)
            p.style = android.graphics.Paint.Style.FILL; p.color = android.graphics.Color.WHITE
            c.drawText(line, w / 2f, y, p)
        }
        return b
    }

    private fun roiShot(name: String) {
        rule.setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val vm: MainViewModel = viewModel()
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        val info = com.abdulrahman.hardsubocr.video.VideoInfo(2_532_000_000L, 1920, 1080, 0, 23.976f, "video/avc")
                        vm.showPreviewForTest(sampleFrame(1280, 720), info, List(16) { sampleFrame(240, 135, it * 6) }, 755_340_000L)
                    }
                    RoiScreen(vm, onBack = {})
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bmp = runCatching { hardwareShot(view) }.getOrElse {
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { b -> view.draw(android.graphics.Canvas(b)) }
        }
        val dir = File("build/shots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The region screen: picture with grips, the edges in numbers, presets, the timeline strip and steps. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_11_region() = roiShot("phone_11_region")

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi") fun land_6_region() = roiShot("land_6_region")

    /**
     * The window drawn by the GPU renderer (Robolectric's native HardwareRenderer), as on a phone: render
     * nodes and the frosted glass's blur included. (captureToImage waits for a frame Robolectric never
     * draws; a software canvas cannot draw render nodes.)
     */
    private fun hardwareShot(view: android.view.View): Bitmap {
        val w = view.width
        val h = view.height
        val node = android.graphics.RenderNode("shot").apply { setPosition(0, 0, w, h) }
        val c = node.beginRecording()
        view.draw(c)
        node.endRecording()
        val reader = android.media.ImageReader.newInstance(
            w, h, android.graphics.PixelFormat.RGBA_8888, 1,
            android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        )
        val renderer = android.graphics.HardwareRenderer()
        try {
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            // a frame can be dropped (a ripple's animators starting, say): draw again, up to three times
            var image: android.media.Image? = null
            for (attempt in 0 until 3) {
                renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
                image = reader.acquireNextImage()
                if (image?.hardwareBuffer != null) break
                image?.close()
                image = null
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
            }
            if (image == null) error("no frame from the renderer")
            try {
                val hb = image.hardwareBuffer!!
                val wrapped = Bitmap.wrapHardwareBuffer(hb, android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))!!
                return wrapped.copy(Bitmap.Config.ARGB_8888, false).also { hb.close() }
            } finally {
                image.close()
            }
        } finally {
            renderer.destroy()
            reader.close()
        }
    }

    // phone held upright (1080 × 2340, dark)
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_1_extract() = shot("phone_1_extract", Tab.EXTRACT)

    /** Video source: «استخراج كامل» (two stages, the engine named) next to «حفظ الصور فقط». */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_12_video_stages() {
        shot("phone_12_video_stages", Tab.EXTRACT) {
            // the tile is further down the lazy list since 3.0.14's Lens panel grew: bring it in first;
            // its own click action: a touch there may land on the floating start button
            rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("اكتشاف تلقائي للترجمة"))
            rule.mainClock.advanceTimeBy(500)
            rule.onNodeWithText("اكتشاف تلقائي للترجمة").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            rule.mainClock.advanceTimeBy(1_000)
            // the option is at the end of the extract tab (a lazy list): scroll it to its end
            rule.onAllNodes(hasScrollToNodeAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
            rule.mainClock.advanceTimeBy(1_000)
        }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_2_running() = shot("phone_2_running", Tab.PROCESS, running)
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_3_done() = shot("phone_3_done", Tab.PROCESS, done)
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_4_idle() = shot("phone_4_idle", Tab.PROCESS)
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_5_settings() = shot("phone_5_settings", Tab.SETTINGS)
    @Test @Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi") fun phone_6_extract_light() = shot("phone_6_extract_light", Tab.EXTRACT)
    @Test @Config(qualifiers = "w360dp-h780dp-port-night-xxhdpi") fun phone_7_small_running() = shot("phone_7_small_running", Tab.PROCESS, runningImages)

    /** The tab bar's lens held and dragged halfway from the first tab toward the second. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_8_lens_held() = shot("phone_8_lens_held", Tab.EXTRACT) {
        val a = rule.onNodeWithText("الاستخراج").fetchSemanticsNode().boundsInRoot.center
        val b = rule.onNodeWithText("المعالجة").fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput {
            down(a)
            for (i in 1..8) moveTo(a + (b - a) * (i / 16f))
        }
        rule.mainClock.advanceTimeBy(600)
    }

    /** A settings page: options, segmented control, switches. */
    /** About: the dedication to «استخراج الترجمة» above the credits. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_13_about() = shot("phone_13_about", Tab.SETTINGS) {
        rule.onNodeWithText("حول التطبيق").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(1_500)
        // the dedication opens the community's Telegram link
        rule.onNodeWithText("مُهدى إلى مجتمع «استخراج الترجمة» على تيليجرام").performSemanticsAction(SemanticsActions.OnClick)
        val opened = org.robolectric.Shadows.shadowOf(rule.activity).nextStartedActivity
        org.junit.Assert.assertEquals(android.content.Intent.ACTION_VIEW, opened?.action)
        org.junit.Assert.assertEquals("https://t.me/+VmmcTEGcuRwlUc-X", opened?.dataString)
        rule.mainClock.advanceTimeBy(500)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_17_done_images() = shot("phone_17_done_images", Tab.PROCESS, doneImages)

    /** «حذف» turns the row into its confirmation. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_17b_done_images_confirm() = shot("phone_17b_done_images_confirm", Tab.PROCESS, doneImages) {
        rule.onNodeWithText("صور الترجمة").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("حذف 612 صورة نهائيًا؟").assertExists()
    }

    /** First run (3.0.13): the card that asks for what keeps a job running with the screen off. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_14_background_card() = shot("phone_14_background_card", Tab.EXTRACT, bgCard = true) {
        rule.onNodeWithText("الاستخراج والشاشة مطفأة").assertExists()
        // «لاحقًا» puts it away for good
        rule.onNodeWithText("لاحقًا").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("الاستخراج والشاشة مطفأة").assertDoesNotExist()
    }

    /** The card before «لاحقًا», for the picture. */
    @Test @Config(qualifiers = "w360dp-h780dp-port-night-xxhdpi") fun phone_14b_background_card_small() = shot("phone_14b_background_card_small", Tab.EXTRACT, bgCard = true)

    /**
     * «منخفض» in the thinking-level segment on a narrow phone with large text: it broke «منخف/ض» on
     * some phones (3.0.13 FitLabel: no swash, then a smaller size, never a broken word).
     */
    @Test @Config(qualifiers = "w360dp-h780dp-port-night-xxhdpi") fun phone_16_thinking_large_text() =
        shot("phone_16_thinking_large_text", Tab.EXTRACT, fontScale = 1.3f, setup = { it.chooseEngine(com.abdulrahman.hardsubocr.core.EngineKind.GEMINI) }) {
            rule.onNodeWithText("مستوى التفكير").performScrollTo()
            // past the floating bar: the segment and its hint in the middle of the screen
            rule.onAllNodes(hasScrollToNodeAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 900f) }
            rule.mainClock.advanceTimeBy(1_000)
        }

    /** Settings → العمل في الخلفية: the two checks, the maker's own switch, keeping the screen on. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_15_settings_background() = shot("phone_15_settings_background", Tab.SETTINGS) {
        rule.onNodeWithText("العمل في الخلفية").performClick()
        rule.mainClock.advanceTimeBy(1_500)
        // «استثناء» asks the system to exempt the app from battery optimisation
        rule.onNodeWithText("استثناء").performClick()
        val asked = org.robolectric.Shadows.shadowOf(rule.activity).nextStartedActivity
        org.junit.Assert.assertEquals(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, asked?.action)
        rule.mainClock.advanceTimeBy(500)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi") fun phone_9_settings_video() = shot("phone_9_settings_video", Tab.SETTINGS) {
        rule.onNodeWithText("الفيديو").performClick()
        rule.mainClock.advanceTimeBy(1_500)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi") fun phone_10_settings_video_light() = shot("phone_10_settings_video_light", Tab.SETTINGS) {
        rule.onNodeWithText("الفيديو").performClick()
        rule.mainClock.advanceTimeBy(1_500)
    }

    // phone on its side (2340 × 1080, dark)
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi") fun land_1_extract() = shot("land_1_extract", Tab.EXTRACT)
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi") fun land_2_running() = shot("land_2_running", Tab.PROCESS, running)
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi") fun land_3_settings() = shot("land_3_settings", Tab.SETTINGS)

    // tablet (2560 × 1600 on its side, 1600 × 2560 upright)
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi") fun tablet_1_extract() = shot("tablet_1_extract", Tab.EXTRACT)
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi") fun tablet_2_running() = shot("tablet_2_running", Tab.PROCESS, running)
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi") fun tablet_3_done() = shot("tablet_3_done", Tab.PROCESS, done)
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi") fun tablet_4_settings() = shot("tablet_4_settings", Tab.SETTINGS)
    @Test @Config(qualifiers = "w800dp-h1280dp-port-night-xhdpi") fun tablet_5_upright_running() = shot("tablet_5_upright_running", Tab.PROCESS, running)
    @Test @Config(qualifiers = "w800dp-h1280dp-port-night-xhdpi") fun tablet_6_upright_extract() = shot("tablet_6_upright_extract", Tab.EXTRACT)
    /** Settings on a phone on its side, both panes scrolled: the bars above them stay clear (3.0.0 drew dark boxes). */
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi") fun land_5_settings_scrolled() = shot("land_5_settings_scrolled", Tab.SETTINGS) {
        rule.onRoot().performTouchInput { swipeUp(startY = height * 0.85f, endY = height * 0.35f, durationMillis = 400) }
        rule.onRoot().performTouchInput {
            down(Offset(width * 0.3f, height * 0.85f))
            for (i in 1..10) moveTo(Offset(width * 0.3f, height * (0.85f - 0.05f * i)))
            up()
        }
        rule.mainClock.advanceTimeBy(1_000)
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-notnight-xxhdpi") fun land_4_running_light() = shot("land_4_running_light", Tab.PROCESS, running)
}
