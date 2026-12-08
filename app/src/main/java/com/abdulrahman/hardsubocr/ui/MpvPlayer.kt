package com.abdulrahman.hardsubocr.ui

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abdulrahman.hardsubocr.core.Rtl
import com.abdulrahman.hardsubocr.core.SubEntry
import dev.jdtech.mpv.MPVLib
import java.io.File

/**
 * 3.0.28: the editor's video player — libmpv, as Subtitle Edit plays video with mpv (its default
 * player). The subtitle being edited is shown on the video the way Subtitle Edit's MpvReloader shows
 * it: written to a temporary ASSA file in Subtitle Edit's preview style (bold 20, white, black outline
 * 2 and shadow 1, bottom centre, margin 10), added with "sub-add" and refreshed with "sub-reload" as
 * the lines change; each line with a right-to-left letter is put in a right-to-left embedding first
 * (FixRtlViaUnicodeChars), as Subtitle Edit does when its layout is right to left — the text in the
 * file itself is not touched.
 *
 * libass finds its fonts through fontconfig, pointed at the phone's own fonts (/system/fonts), so
 * Arabic, Latin and the rest are drawn with what the phone has.
 */
class MpvPlayer private constructor(private val ctx: Context, private val mpv: MPVLib) {
    var position by mutableStateOf(0.0); private set
    var duration by mutableStateOf(0.0); private set
    var paused by mutableStateOf(true); private set
    var speed by mutableStateOf(1.0); private set
    var loaded by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    private val main = Handler(Looper.getMainLooper())
    private var subFile: File? = null
    private var subText: String? = null
    private var subAdded = false
    /** Stop at this time (playing one line, Subtitle Edit's «play selected lines»). */
    private var stopAt: Double? = null

    private val observer = object : MPVLib.EventObserver {
        override fun eventProperty(property: String) {}
        override fun eventProperty(property: String, value: Long) {}
        override fun eventProperty(property: String, value: Boolean) {
            main.post { if (property == "pause") paused = value }
        }
        override fun eventProperty(property: String, value: String) {}
        override fun eventProperty(property: String, value: Double) {
            main.post {
                when (property) {
                    "time-pos" -> {
                        position = value
                        stopAt?.let { if (value >= it) { stopAt = null; mpv.setPropertyBoolean("pause", true) } }
                    }
                    "duration" -> duration = value
                    "speed" -> speed = value
                }
            }
        }
        override fun event(eventId: Int) {
            main.post {
                when (eventId) {
                    MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> { loaded = true; error = null; subAdded = false; pushSubtitle(force = true) }
                    MPVLib.MpvEvent.MPV_EVENT_END_FILE -> if (!loaded) error = "تعذّر فتح الفيديو"
                }
            }
        }
    }

    private fun setup() {
        mpv.setOptionString("config", "no")
        mpv.setOptionString("vo", "gpu")
        mpv.setOptionString("gpu-context", "android")
        mpv.setOptionString("opengl-es", "yes")
        mpv.setOptionString("hwdec", "mediacodec,mediacodec-copy")
        mpv.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        mpv.setOptionString("ao", "audiotrack,opensles")
        mpv.setOptionString("force-window", "no")
        mpv.setOptionString("idle", "yes")
        mpv.setOptionString("keep-open", "always")
        mpv.setOptionString("hr-seek", "yes")
        mpv.setOptionString("sub-font", "sans-serif")
        mpv.setOptionString("sub-ass-override", "no")
        mpv.setOptionString("osd-level", "0")
        mpv.init()
        mpv.addObserver(observer)
        mpv.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("speed", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
    }

    // ------------------------------------------------------------------ the surface

    fun attach(surface: Surface) {
        mpv.attachSurface(surface)
        mpv.setOptionString("force-window", "yes")
        mpv.setPropertyString("vo", "gpu")
    }

    fun resize(width: Int, height: Int) = mpv.setPropertyString("android-surface-size", "${width}x$height")

    fun detach() {
        mpv.setPropertyString("vo", "null")
        mpv.setOptionString("force-window", "no")
        mpv.detachSurface()
    }

    // ------------------------------------------------------------------ playing

    /** A video by its content uri: mpv reads it through a file descriptor it closes itself. */
    fun load(uri: Uri) {
        loaded = false; error = null
        val fd = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r")?.detachFd() }.getOrNull()
        if (fd == null) { error = "تعذّر فتح الفيديو"; return }
        mpv.command(arrayOf("loadfile", "fdclose://$fd"))
        mpv.setPropertyBoolean("pause", true)
    }

    fun togglePause() { stopAt = null; mpv.setPropertyBoolean("pause", !paused) }
    fun pause() { stopAt = null; mpv.setPropertyBoolean("pause", true) }

    /** To [seconds], exactly (Subtitle Edit seeks to the frame). */
    fun seek(seconds: Double) {
        position = seconds.coerceAtLeast(0.0)
        mpv.command(arrayOf("seek", position.toString(), "absolute+exact"))
    }

    fun frameStep(forward: Boolean) { stopAt = null; mpv.command(arrayOf(if (forward) "frame-step" else "frame-back-step")) }

    fun changeSpeed(s: Double) = mpv.setPropertyDouble("speed", s)

    /** From [fromMs] to [toMs], then a pause (Subtitle Edit's «play selected lines»). */
    fun playSpan(fromMs: Long, toMs: Long) {
        seek(fromMs / 1000.0)
        stopAt = toMs / 1000.0
        mpv.setPropertyBoolean("pause", false)
    }

    // ------------------------------------------------------------------ the subtitle on the video

    /** The lines to show (MpvReloader: rewritten and reloaded only when the text changed). */
    fun showSubtitle(entries: List<SubEntry>) {
        subText = assOf(entries)
        pushSubtitle(force = false)
    }

    private var shown: String? = null

    private fun pushSubtitle(force: Boolean) {
        val text = subText ?: return
        if (!loaded || (!force && text == shown && subAdded)) return
        val f = subFile ?: File(ctx.cacheDir, "mpv_preview.ass").also { subFile = it }
        runCatching { f.writeText(text) }
        if (!subAdded) {
            mpv.command(arrayOf("sub-remove"))
            mpv.command(arrayOf("sub-add", f.absolutePath, "select"))
            subAdded = true
        } else mpv.command(arrayOf("sub-reload"))
        shown = text
    }

    fun release() {
        runCatching { mpv.removeObserver(observer) }
        runCatching { mpv.destroy() }
        subFile?.delete()
    }

    companion object {
        /** A player, or null with the reason when mpv cannot start here (no native library, say). */
        fun create(ctx: Context): Pair<MpvPlayer?, String?> = try {
            prepareFonts(ctx)
            val lib = MPVLib.create(ctx) ?: return null to "تعذّر تشغيل mpv"
            MpvPlayer(ctx.applicationContext, lib).also { it.setup() } to null
        } catch (t: Throwable) {
            null to "تعذّر تشغيل mpv: ${t.message ?: t.javaClass.simpleName}"
        }

        /** fontconfig, pointed at the phone's fonts, with its cache in the app's files. */
        private fun prepareFonts(ctx: Context) {
            val dir = File(ctx.filesDir, "fontconfig").apply { mkdirs() }
            val conf = File(dir, "fonts.conf")
            val cache = File(dir, "cache").apply { mkdirs() }
            val text = """<?xml version="1.0"?>
<!DOCTYPE fontconfig SYSTEM "fonts.dtd">
<fontconfig>
  <dir>/system/fonts</dir>
  <dir>/product/fonts</dir>
  <cachedir>${cache.absolutePath}</cachedir>
  <alias><family>sans-serif</family><prefer><family>Roboto</family><family>Noto Naskh Arabic</family><family>Noto Sans Arabic</family></prefer></alias>
  <alias><family>Arial</family><prefer><family>Roboto</family><family>Noto Naskh Arabic</family></prefer></alias>
</fontconfig>
"""
            if (!conf.exists() || conf.readText() != text) conf.writeText(text)
            runCatching { android.system.Os.setenv("FONTCONFIG_FILE", conf.absolutePath, true) }
        }

        // -------------------------------------------------------------- Subtitle Edit's preview file

        /** HeaderNoStyles with the mpv preview style of Subtitle Edit's defaults (SeVideo.MpvPreview…). */
        private const val HEADER = "[Script Info]\n" +
            "; This is an Advanced Sub Station Alpha v4+ script.\n" +
            "Title: MPV preview file\n" +
            "ScriptType: v4.00+\n" +
            "\n" +
            "[V4+ Styles]\n" +
            "Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n" +
            "Style: Default,Arial,20,&H00FFFFFF,&H0000FFFF,&H00000000,&H00000000,-1,0,0,0,100,100,0,0,1,2,1,2,10,10,10,1\n" +
            "\n" +
            "[Events]\n" +
            "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"

        internal fun assOf(entries: List<SubEntry>): String {
            val sb = StringBuilder(HEADER)
            for (e in entries) {
                val text = if (Rtl.hasRtlLetter(e.text)) Rtl.embed(e.text) else e.text
                sb.append("Dialogue: 0,").append(assTime(e.startMs)).append(',').append(assTime(e.endMs))
                    .append(",Default,,0,0,0,,").append(assText(text)).append('\n')
            }
            return sb.toString()
        }

        /** H:MM:SS.cc (ASSA keeps centiseconds). */
        private fun assTime(ms: Long): String {
            val cs = (ms.coerceAtLeast(0) / 10)
            val h = cs / 360000
            val m = cs / 6000 % 60
            val s = cs / 100 % 60
            val c = cs % 100
            return String.format(java.util.Locale.US, "%d:%02d:%02d.%02d", h, m, s, c)
        }

        /** SubRip text in ASSA: line breaks as \N, the SubRip tags as override tags. */
        private fun assText(t: String): String = t.replace("\r\n", "\n").replace("\n", "\\N")
            .replace("<i>", "{\\i1}").replace("</i>", "{\\i0}")
            .replace("<b>", "{\\b1}").replace("</b>", "{\\b0}")
            .replace("<u>", "{\\u1}").replace("</u>", "{\\u0}")
    }
}
