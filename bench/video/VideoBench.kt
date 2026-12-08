// 3.0.16: the video engines' bench — every engine on the same decoded frames of clips whose lines'
// first and last frames are known (make_clips.py). Run: VideoBench <clips dir>
import com.abdulrahman.hardsubocr.core.GlyphTrack
import com.abdulrahman.hardsubocr.core.LumaGrid
import com.abdulrahman.hardsubocr.core.ScanMask
import com.abdulrahman.hardsubocr.core.ScanParams
import com.abdulrahman.hardsubocr.core.SubLang
import com.abdulrahman.hardsubocr.core.SubStyle
import com.abdulrahman.hardsubocr.core.SubtitleTracker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.DataInputStream
import java.io.File

private const val W = 1280
private const val H = 216
private const val FRAME_US = 1001000.0 / 24

class Truth(val text: String, val first: Int, val last: Int, val box: IntArray)
class Piece(val first: Int, val last: Int, val box: IntArray)

/** The piece shows this line: on screen at the same time, and over the line's place. */
private fun covers(pc: Piece, l: Truth): Boolean {
    if (pc.last < l.first || pc.first > l.last) return false
    val ox = minOf(pc.box[2], l.box[2]) - maxOf(pc.box[0], l.box[0])
    val oy = minOf(pc.box[3], l.box[3]) - maxOf(pc.box[1], l.box[1])
    return ox * 10 >= (l.box[2] - l.box[0]) * 3 && oy * 10 >= (l.box[3] - l.box[1]) * 3
}

private fun frameOf(us: Long) = Math.round(us / FRAME_US).toInt()

/** The clip's frames, decoded by ffmpeg as the app's decoder gives them (RGB of the area). */
private fun frames(file: File): List<IntArray> {
    val pr = ProcessBuilder("ffmpeg", "-v", "error", "-i", file.path, "-f", "rawvideo", "-pix_fmt", "rgb24", "-").start()
    val input = DataInputStream(pr.inputStream.buffered(1 shl 20))
    val out = ArrayList<IntArray>()
    val buf = ByteArray(W * H * 3)
    while (true) {
        try { input.readFully(buf) } catch (e: java.io.EOFException) { break }
        out.add(IntArray(W * H) { i -> (0xFF shl 24) or ((buf[i * 3].toInt() and 255) shl 16) or ((buf[i * 3 + 1].toInt() and 255) shl 8) or (buf[i * 3 + 2].toInt() and 255) })
    }
    pr.waitFor()
    return out
}

/** The app's luma grid of the area (limited-range Y, every [step] pixels, as RoiFrame.grid). */
private fun grid(argb: IntArray, step: Int): LumaGrid {
    val gw = W / step; val gh = H / step
    val d = ByteArray(gw * gh)
    for (gy in 0 until gh) for (gx in 0 until gw) {
        val c = argb[gy * step * W + gx * step]
        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
        d[gy * gw + gx] = (16 + (65.481 * r + 128.553 * g + 24.966 * b) / 255).toInt().coerceIn(0, 255).toByte()
    }
    return LumaGrid(gw, gh, d)
}

private fun detector(fr: List<IntArray>, params: ScanParams, tp: ScanParams): List<Piece> {
    val t = SubtitleTracker(tp)
    val out = ArrayList<Piece>()
    for ((k, a) in fr.withIndex()) {
        val us = Math.round(k * FRAME_US)
        for (s in t.pushRaw(us, ScanMask.compute(grid(a, 2), params)).closed) out.add(Piece(frameOf(s.startUs), frameOf(s.endUs) - 1, intArrayOf(s.x0 * 2, s.y0 * 2, s.x1 * 2 + 2, s.y1 * 2 + 2)))
    }
    for (s in t.finish(Math.round(fr.size * FRAME_US)).closed) out.add(Piece(frameOf(s.startUs), frameOf(s.endUs) - 1, intArrayOf(s.x0 * 2, s.y0 * 2, s.x1 * 2 + 2, s.y1 * 2 + 2)))
    return out
}

private fun glyphs(fr: List<IntArray>): List<Piece> {
    val t = GlyphTrack(W, H)
    if (System.getenv("GT_DEBUG") == "1") t.log = { println(it) }
    val out = ArrayList<Piece>()
    for ((k, a) in fr.withIndex()) for (l in t.push(Math.round(k * FRAME_US), a)) out.add(Piece(l.first, l.last, intArrayOf(l.x0, l.y0, l.x1 + 1, l.y1 + 1)))
    for (l in t.finish()) out.add(Piece(l.first, l.last, intArrayOf(l.x0, l.y0, l.x1 + 1, l.y1 + 1)))
    return out.sortedBy { it.first }
}

class Score { var lines = 0; var found = 0; var whole = 0; var splits = 0; var startErr = 0; var endErr = 0; var exact = 0; var extra = 0; var ms = 0L }

fun main(args: Array<String>) {
    val dir = File(args[0])
    val truth = Json.parseToJsonElement(File(dir, "truth.json").readText()).jsonArray
    val params = ScanParams.preset(SubLang.ARABIC, SubStyle.LIGHT, 150, 60, true, false, 80)
    val off = ScanParams.preset(SubLang.ARABIC, SubStyle.LIGHT, 150, 60, false, false, 80)
    val engines = linkedMapOf<String, (List<IntArray>) -> List<Piece>>(
        "2.1 (repair on)" to { f -> detector(f, params, params.legacy21()) },
        "2.1 (repair off)" to { f -> detector(f, off, off.legacy21()) },
        "2.2" to { f -> detector(f, params, params.copy(joinUnbroken = false)) },
        "glyphs" to { f -> glyphs(f) }
    )
    val total = engines.keys.associateWith { Score() }
    for (c in truth) {
        val o = c.jsonObject
        val name = o["clip"]!!.jsonPrimitive.content
        val lines = o["lines"]!!.jsonArray.map { l -> val j = l.jsonObject; Truth(j["text"]!!.jsonPrimitive.content, j["first"]!!.jsonPrimitive.int, j["last"]!!.jsonPrimitive.int, j["box"]!!.jsonArray.map { it.jsonPrimitive.int }.toIntArray()) }
        val fr = frames(File(dir, "$name.mp4"))
        println("== $name (${fr.size} frames)  truth: " + lines.joinToString(" ; ") { "«${it.text}» ${it.first}–${it.last}" })
        for ((en, run) in engines) {
            val t0 = System.nanoTime()
            val pieces = run(fr)
            val ms = (System.nanoTime() - t0) / 1_000_000
            val s = total[en]!!
            s.ms += ms
            val sb = StringBuilder("  %-17s".format(en))
            for (l in lines) {
                s.lines++
                val on = pieces.filter { covers(it, l) }
                if (on.isEmpty()) { sb.append(" «${l.text.take(12)}» MISSED;"); continue }
                s.found++
                if (on.size == 1) s.whole++ else s.splits += on.size - 1
                val ds = on.first().first - l.first; val de = on.last().last - l.last
                s.startErr += Math.abs(ds); s.endErr += Math.abs(de)
                if (on.size == 1 && ds == 0 && de == 0) s.exact++
                sb.append(" ${on.size} piece${if (on.size > 1) "s" else ""} ").append(on.joinToString(",") { "${it.first}–${it.last}" }).append(" (start ${"%+d".format(ds)}, end ${"%+d".format(de)});")
            }
            val extra = pieces.count { pc -> lines.none { l -> covers(pc, l) } }
            s.extra += extra
            if (extra > 0) sb.append(" +$extra outside the lines")
            sb.append("  [${ms} ms]")
            println(sb)
        }
    }
    println()
    println("| engine | lines found | one piece | extra pieces in a line | exact to the frame | mean start error | mean end error | pieces outside lines | ms |")
    println("|---|---|---|---|---|---|---|---|---|")
    for ((en, s) in total) println(
        "| $en | ${s.found}/${s.lines} | ${s.whole}/${s.lines} | ${s.splits} | ${s.exact}/${s.lines} | " +
            "%.2f | %.2f | ${s.extra} | ${s.ms} |".format(s.startErr.toDouble() / maxOf(1, s.found), s.endErr.toDouble() / maxOf(1, s.found))
    )
}
