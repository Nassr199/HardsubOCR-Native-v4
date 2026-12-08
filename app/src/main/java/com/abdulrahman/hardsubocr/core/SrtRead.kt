package com.abdulrahman.hardsubocr.core

/**
 * 3.0.26: reads an SRT file for the editor: UTF-8 (a BOM or not), any line endings, the cue numbers
 * optional, «,» or «.» before the milliseconds, one- to three-digit hours, position after the times
 * ignored. A cue ends at an empty line; what cannot be read is skipped, not guessed.
 */
object SrtRead {
    private val TIME = Regex("""(\d{1,3}):(\d{1,2}):(\d{1,2})[,.](\d{1,3})\s*-->\s*(\d{1,3}):(\d{1,2}):(\d{1,2})[,.](\d{1,3})""")

    fun decode(bytes: ByteArray): String {
        var s = String(bytes, Charsets.UTF_8)
        if (s.startsWith("﻿")) s = s.substring(1)
        return s
    }

    fun parse(text: String): List<SubEntry> {
        val lines = text.removePrefix("﻿").split("\r\n", "\r", "\n")
        val out = ArrayList<SubEntry>()
        var i = 0
        while (i < lines.size) {
            val m = TIME.find(lines[i])
            if (m == null) { i++; continue }
            val g = m.groupValues
            val start = ms(g[1], g[2], g[3], g[4])
            val end = ms(g[5], g[6], g[7], g[8])
            i++
            val body = ArrayList<String>()
            while (i < lines.size && lines[i].isNotBlank()) {
                // a cue number followed by a time line with no empty line between: the next cue
                if (i + 1 < lines.size && lines[i].trim().all { it.isDigit() } && TIME.containsMatchIn(lines[i + 1])) break
                body.add(lines[i].trimEnd())
                i++
            }
            out.add(SubEntry(start, maxOf(end, start), body.joinToString("\n")))
        }
        return out
    }

    private fun ms(h: String, m: String, s: String, f: String): Long {
        val frac = when (f.length) { 1 -> f.toLong() * 100; 2 -> f.toLong() * 10; else -> f.toLong() }
        return ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + frac
    }
}
