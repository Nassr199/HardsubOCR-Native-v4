package com.abdulrahman.hardsubocr.core

/**
 * Multi-view reading for classic OCR (Google Lens), Arabic first.
 *
 * Measured live on subtitle crops shaped like the real ones (bench/, GitHub Actions): Lens reads full
 * sentences perfectly, but a SHORT subtitle in a small box over crew credits is often missed or
 * clipped — «أبي» read as nothing or «بي», «أمي» as «ي», «حسنًا» as nothing — and the credit
 * letters hidden by the box come back as phantom letters («- لماذا؟ و»). One look at the picture
 * cannot fix that; a few looks can: the same picture enlarged, the subtitle's surroundings alone,
 * its band across the width. Each look fails on different pictures, so the reading most looks agree
 * on is kept (a reading that only adds the letters the others lost at a word's edge wins over them).
 *
 * Only pictures whose first reading is suspicious get the extra looks; every look is the original
 * pixels (cropped and/or scaled), never altered.
 */
object ClassicViews {

    /** A rectangle of the picture (its own pixels) read at [scale]. */
    class View(val name: String, val x0: Int, val y0: Int, val x1: Int, val y1: Int, val scale: Float)

    fun isArabicLetter(c: Char): Boolean {
        val x = c.code
        if (x == 0x0640) return false // tatweel
        return (x in 0x0621..0x064A) || x == 0x0671 || (x in 0x066E..0x06D3) || (x in 0x06FA..0x06FF) ||
            (x in 0x0750..0x077F) || ((x in 0xFB50..0xFDFF || x in 0xFE70..0xFEFC) && c.isLetter())
    }

    fun arabicLetters(s: String): Int = s.count { isArabicLetter(it) }

    /**
     * First reading worth a second look: no Arabic at all, a short subtitle (≤ 4 letters — the kind
     * Lens drops or clips), or background fragments removed next to it.
     */
    fun suspicious(text: String, strays: Int): Boolean {
        val n = arabicLetters(text)
        return n <= 4 || strays > 0
    }

    /** The extra looks for a [w]×[h] picture, given where the first reading found Arabic. */
    fun plan(w: Int, h: Int, arabic: List<IntArray>, maxDimension: Int = 2600): List<View> {
        val views = ArrayList<View>(3)
        if (maxOf(w, h) * 2 <= maxDimension) views.add(View("×2", 0, 0, w, h, 2f))
        if (arabic.isNotEmpty()) {
            val x0 = arabic.minOf { it[0] }; val y0 = arabic.minOf { it[1] }
            val x1 = arabic.maxOf { it[2] }; val y1 = arabic.maxOf { it[3] }
            val th = (y1 - y0).coerceAtLeast(8)
            // the subtitle with twice its height on each side, full height: credits beside it mostly cut
            val ax0 = (x0 - 2 * th).coerceAtLeast(0); val ax1 = (x1 + 2 * th).coerceAtMost(w)
            if (ax1 - ax0 < w * 9 / 10) views.add(View("حول الترجمة", ax0, 0, ax1, h, 1f))
            // its rows across the whole width: the lines above and below (other credits) cut
            val by0 = (y0 - th / 4).coerceAtLeast(0); val by1 = (y1 + th / 4).coerceAtMost(h)
            if (by1 - by0 < h * 9 / 10) views.add(View("شريط الترجمة", 0, by0, w, by1, 1f))
        } else {
            // nothing Arabic found: subtitles are centred — the middle as it is, and (3.0.13) enlarged
            views.add(View("الوسط", w / 4, 0, w - w / 4, h, 1f))
            if (maxOf(w - w / 2, h) * 2 <= maxDimension) views.add(View("الوسط ×2", w / 4, 0, w - w / 4, h, 2f))
        }
        return views
    }

    /** What the vote compares: Arabic letters and the spaces between words (no tashkeel, punctuation). */
    fun key(text: String): String {
        val sb = StringBuilder(text.length)
        var space = false
        for (c in Cleaner.clean(text, CleanMode.PRO)) {
            if (isArabicLetter(c)) {
                if (space && sb.isNotEmpty()) sb.append(' ')
                sb.append(c); space = false
            } else if (c.isWhitespace()) space = true
        }
        return sb.toString()
    }

    /**
     * [longer] is [shorter] with 1–2 letters more glued to its first or last word (a letter the other
     * looks lost at the edge: «أبي» / «بي», «حبيبي …» / «بيبي …»), not a separate word.
     */
    fun extends(longer: String, shorter: String): Boolean {
        if (shorter.isEmpty()) return false
        val d = longer.length - shorter.length
        if (d !in 1..2) return false
        if (longer.endsWith(shorter)) {
            val added = longer.substring(0, d)
            return ' ' !in added && longer[d - 1] != ' '
        }
        if (longer.startsWith(shorter)) {
            val added = longer.substring(shorter.length)
            return ' ' !in added
        }
        return false
    }

    /** A reading this short (Arabic letters) is what Lens drops or clips — or invents from a texture. */
    const val SHORT = 4

    /**
     * Common short words of Arabic subtitles (spelt as [plain] writes them: ا for أ إ آ, ي for ى, ه for ة).
     * A short reading made of these is a subtitle even when one look alone read it — «حسنًا» over a
     * credit name is read by the enlarged look only (bench 07_short_3). Letters Lens makes out of a
     * texture or of foreign text («شي», «ني», «عارة») are no such word.
     */
    private val COMMON: Set<String> = (
        // answers, calls, interjections
        "لا نعم اجل بلي كلا ايوه اي حسنا حقا طبعا تماما ايضا فقط جدا ابدا اكيد صحيح خطا شكرا عفوا اسف اسفه " +
            "مرحبا اهلا سلام وداعا هيا يلا مهلا توقف قف اصمت اهدا اسرع تعال تعالي اذهب ارحل انظر انظري اسمع " +
            "اسمعي اركض ساعد ساعدني النجده انتظر انتظري لحظه اه اوه واو هاه ها هه اها اوي ايه يا ويحي تبا كفي " +
            "يكفي مستحيل رائع جميل ممتاز لطيف غريب عجيب هيه هاي " +
            // questions
            "ماذا لماذا من ما متي اين كيف كم هل ايش شنو وين ليش اذن اذا " +
            // pronouns, demonstratives, with a preposition
            "انا انت انتي انتم نحن هو هي هم هن هما هذا هذه ذلك تلك هنا هناك هكذا لي لك له لها لنا لكم معي معك " +
            "معه معها عندي عندك " +
            // family, address, God
            "ابي امي اخي اختي ابني بني ابنتي جدي جدتي عمي عمتي خالي خالتي سيدي سيدتي ربي رب الله والله بالله " +
            "حبيبي عزيزي صديقي اخوي " +
            // time
            "الان غدا امس اليوم لاحقا قريبا بعد قبل دائما مساء صباحا ليلا " +
            // short verbs said alone
            "كان قال قالت ليس لست كنت كانت افعل اعرف اعلم اظن اري اريد ارجوك اهرب احذر انهض قم اجلس اخرج ادخل " +
            "افتح اغلق خذ هات اعطني دعني دعنا انه انها اني فهمت وجدته وجدت انتهي مات فعلا " +
            // particles
            "في الي علي عن مع ان لن لم لو او ام قد بل ثم حتي الا لكن لان كي " +
            // short nouns, numbers
            "شيء ماء نار باب بيت حب قلب روح دم موت يوم وقت ليل اب اخ اخت ولد بنت رجل امراه " +
            "واحد اثنان ثلاثه اربعه خمسه سته سبعه ثمانيه تسعه عشره مئه الف"
        ).split(' ').filter { it.isNotEmpty() }.toSet()

    /** One spelling for the vote's key: ا for أ إ آ ٱ, ي for ى ئ, ه for ة, و for ؤ. */
    fun plain(word: String): String = buildString(word.length) {
        for (c in word) append(
            when (c) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى', 'ئ' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                else -> c
            }
        )
    }

    /** Every word of [key] is a [COMMON] one (or one with و/ف before it: «ولا», «وانت»). */
    fun common(key: String): Boolean = key.isNotEmpty() && key.split(' ').all { w ->
        val p = plain(w)
        p in COMMON || (p.length >= 3 && (p[0] == 'و' || p[0] == 'ف') && p.substring(1) in COMMON)
    }

    /**
     * How many readings back [readings][i]: the same words, or the same with 1–2 letters lost or added
     * at a word's edge (what the vote already treats as one reading: «بي» backs «أبي»).
     */
    fun support(readings: List<String>, i: Int): Int {
        val k = key(readings[i])
        if (k.isEmpty()) return 0
        return readings.count { r -> key(r).let { o -> o.isNotEmpty() && (o == k || extends(k, o) || extends(o, k)) } }
    }

    /** What to do with the reading the vote chose. */
    enum class Verdict { KEEP, CONFIRM }

    /**
     * 3.0.13 (3.0.12 dropped every short reading one look alone made — and with it «حسنًا», «حقًا»
     * that Lens reads only enlarged): a long reading, a [common] short one, or a short one two looks
     * read ([support]) is kept; any other short reading is read once more, closer ([focus]), and kept
     * only if that look [confirms] it.
     */
    fun verdict(readings: List<String>, i: Int): Verdict {
        val k = key(readings[i])
        val n = arabicLetters(k)
        if (n > SHORT || common(k)) return Verdict.KEEP
        if (n >= 3 && support(readings, i) >= 2) return Verdict.KEEP
        return Verdict.CONFIRM
    }

    /**
     * The closer look at a short reading: its words ([box] = x0, y0, x1, y1 on the whole picture) with
     * room around them, enlarged so the letters are about 64 px high (at most ×3).
     */
    fun focus(w: Int, h: Int, box: IntArray, maxDimension: Int = 2600): View? {
        val th = (box[3] - box[1]).coerceAtLeast(8)
        val x0 = (box[0] - th * 3 / 2).coerceAtLeast(0); val x1 = (box[2] + th * 3 / 2).coerceAtMost(w)
        val y0 = (box[1] - th * 3 / 4).coerceAtLeast(0); val y1 = (box[3] + th * 3 / 4).coerceAtMost(h)
        if (x1 - x0 < 8 || y1 - y0 < 8) return null
        var scale = (64f / th).coerceIn(1f, 3f)
        val big = maxOf(x1 - x0, y1 - y0) * scale
        if (big > maxDimension) scale = maxDimension.toFloat() / maxOf(x1 - x0, y1 - y0)
        return View("مقرّبة", x0, y0, x1, y1, scale.coerceAtLeast(1f))
    }

    /**
     * Does the closer look ([focused]) back the short reading ([candidate])? Three or four letters: the
     * same words, with 1–2 letters lost or added at an edge, or among its words. Two letters that are no
     * [common] word («ني», «شي»): only when the closer look reads them as a longer word («بي» → «أبي»).
     */
    fun confirms(candidate: String, focused: String): Boolean {
        val k = key(candidate); val f = key(focused)
        if (k.isEmpty() || f.isEmpty()) return false
        if (arabicLetters(k) < 3) return extends(f, k) && arabicLetters(f) >= 3
        return f == k || extends(f, k) || extends(k, f) || " $f ".contains(" $k ")
    }

    /**
     * 3.0.13: the subtitle's letters alone, black on white — Lens's last look when no look read a subtitle
     * (a short line over a light, busy scene: «وجدته» on a hand). An outlined subtitle's letter is a light
     * patch closed in all round by its dark outline; the light scene runs on past the subtitle to the
     * picture's edge. So a light patch that the dark closes in, no taller than a line of text, is a letter.
     * [byColour]: of those, only the letters' own colour (the most common hue among them, whatever its
     * shade: a fill that darkens downwards is one colour) — light bits of the scene that dark lines close in
     * (line art) mostly have another. Null when the picture has no such letters.
     */
    fun isolate(argb: IntArray, w: Int, h: Int, byColour: Boolean = true, outline: Int = OUTLINE, speck: Int = SPECK): IntArray? =
        letters(argb, w, h, byColour, outline, speck)?.mask

    /**
     * 3.0.14: the subtitle's letters ([isolate]) and whether Lens may read them instead of the picture.
     * [boxed]: the letters sit in a dark box (a drama's subtitle box), where Lens reads the picture well
     * and small dots can merge in the letters alone. [incomplete]: patches of another colour, or darker,
     * lie in the subtitle's line — a coloured name the letters alone would lose.
     */
    class Letters(val mask: IntArray, val boxed: Boolean, val incomplete: Boolean, val lines: Int) {
        val trusted: Boolean get() = !boxed && !incomplete
    }

    private class Patch(val start: Int, val size: Int, val top: Int, val bottom: Int, val left: Int, val right: Int) {
        var kept = true
    }

    fun letters(argb: IntArray, w: Int, h: Int, byColour: Boolean = true, outline: Int = OUTLINE, speck: Int = SPECK, valley: Int = 0): Letters? {
        val n = w * h
        if (w < 16 || h < 16 || argb.size < n) return null
        val lum = ByteArray(n)
        for (i in 0 until n) {
            val c = argb[i]
            lum[i] = ((299 * ((c shr 16) and 255) + 587 * ((c shr 8) and 255) + 114 * (c and 255)) / 1000).toByte()
        }
        fun l(i: Int) = lum[i].toInt() and 255
        val dark = outlineOf(lum, w, h, outline, valley)
        // a subtitle area (wide) holds a line or two; in a whole frame a line is about an eighth of its height
        val tallest = if (w >= 3 * h) h * 45 / 100 else h / 8
        val largest = tallest * tallest * 4
        val seen = BooleanArray(n)
        var queue = IntArray(4096)
        // every patch of letter shape: its pixels go to [pix], light ones in a row
        var pix = IntArray(4096)
        var used = 0
        val patches = ArrayList<Patch>()
        // closed patches of letter shape that are no letter by light: too dark (a dark-coloured name?)
        val dim = ArrayList<Patch>()
        for (s0 in 0 until n) {
            if (seen[s0] || dark[s0]) continue
            var qh = 0; var qt = 0
            queue[qt++] = s0; seen[s0] = true
            var edge = false; var top = h; var bottom = -1; var left = w; var right = -1; var sum = 0L
            while (qh < qt) {
                val i = queue[qh++]; val x = i % w; val y = i / w
                sum += l(i)
                if (y < top) top = y
                if (y > bottom) bottom = y
                if (x < left) left = x
                if (x > right) right = x
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) edge = true
                for (d in 0 until 4) {
                    val j = when (d) { 0 -> if (x > 0) i - 1 else -1; 1 -> if (x < w - 1) i + 1 else -1; 2 -> if (y > 0) i - w else -1; else -> if (y < h - 1) i + w else -1 }
                    if (j < 0 || seen[j] || dark[j]) continue
                    seen[j] = true
                    if (qt == queue.size) queue = queue.copyOf(queue.size * 2)
                    queue[qt++] = j
                }
            }
            if (edge || qt < speck || qt > largest || bottom - top + 1 > tallest) continue
            val mean = sum / qt
            if (mean < FILL) {
                if (mean >= outline + 25 && qt >= speck * 2) dim.add(Patch(0, qt, top, bottom, left, right))
                continue
            }
            if (used + qt > pix.size) pix = pix.copyOf(maxOf(pix.size * 2, used + qt))
            System.arraycopy(queue, 0, pix, used, qt)
            patches.add(Patch(used, qt, top, bottom, left, right))
            used += qt
        }
        if (patches.sumOf { it.size } < MIN_INK) return null
        // the letters' own colour: the most common hue of the patches' light pixels (r − g, g − b in steps
        // of 8: a shade and its tint are one); a patch is kept or left out whole
        val other = ArrayList<Patch>()
        if (byColour) {
            fun hue(c: Int): Int {
                val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
                return ((r - g + 256) / 8).coerceIn(0, 63) * 64 + ((g - b + 256) / 8).coerceIn(0, 63)
            }
            val bins = IntArray(64 * 64)
            for (p in patches) for (q in p.start until p.start + p.size) if (l(pix[q]) >= FILL) bins[hue(argb[pix[q]])]++
            var best = 0
            for (b in 1 until bins.size) if (bins[b] > bins[best]) best = b
            val rg0 = (best / 64) * 8 - 256 + 4; val gb0 = (best % 64) * 8 - 256 + 4
            for (p in patches) {
                var light = 0; var same = 0
                for (q in p.start until p.start + p.size) {
                    val i = pix[q]
                    if (l(i) < FILL) continue
                    light++
                    val c = argb[i]
                    val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
                    if (Math.abs(r - g - rg0) + Math.abs(g - b - gb0) <= HUE) same++
                }
                if (same * 2 < light) { p.kept = false; other.add(p) }
            }
        }
        // the subtitle's lines: the vertical spans of its tall letters (alef, lam, kaf…), merged; dots and
        // hamzas lie just above or below them, marks of the scene further away
        val kept = patches.filter { it.kept }
        if (kept.sumOf { it.size } < MIN_INK) return null
        val bands = bandsOf(kept.map { intArrayOf(it.top, it.bottom, it.left, it.right) })
        fun inBand(p: Patch, grow: Float): Boolean = bands.any { b ->
            val g = ((b[1] - b[0] + 1) * grow).toInt()
            p.bottom >= b[0] - g && p.top <= b[1] + g
        }
        var ink = 0
        for (p in kept) if (!inBand(p, 0.35f)) p.kept = false else ink += p.size
        if (ink < MIN_INK) return null
        val inLine = patches.filter { it.kept }
        val x0 = inLine.minOf { it.left }; val x1 = inLine.maxOf { it.right }
        val lineH = bands.maxOf { it[1] - it[0] + 1 }
        // patches of another colour or darker inside the lines, beside the letters: letters too
        val missed = (other + dim).filter { p ->
            inBand(p, 0f) && p.right >= x0 - 3 * lineH && p.left <= x1 + 3 * lineH
        }
        val incomplete = missed.size >= 2 && missed.sumOf { it.size } * 100 >= ink * 15
        val mask = IntArray(n) { -1 }
        for (p in inLine) for (q in p.start until p.start + p.size) mask[pix[q]] = 0xFF000000.toInt()
        // a dark box around the letters: beside the line that holds most of them, past where an outline
        // ends (a sixth of the line's height), the box is still dark; beside outlined letters is the scene
        var boxed = false
        var most = -1
        for (b in bands) {
            val own = inLine.filter { it.bottom >= b[0] && it.top <= b[1] }
            val inkHere = own.sumOf { it.size }
            if (own.isEmpty() || inkHere <= most) continue
            most = inkHere
            val bh = b[1] - b[0] + 1
            val lx = own.minOf { it.left }; val rx = own.maxOf { it.right }
            var dark = 0; var all = 0
            for (y in b[0]..b[1]) {
                for (x in (lx - bh / 2).coerceAtLeast(0)..(lx - bh / 6 - 1)) { all++; if (l(y * w + x) <= outline) dark++ }
                for (x in (rx + bh / 6 + 1)..(rx + bh / 2).coerceAtMost(w - 1)) { all++; if (l(y * w + x) <= outline) dark++ }
            }
            boxed = all > 0 && dark * 100 >= all * 85
        }
        return Letters(mask, boxed, incomplete, bands.size)
    }

    /**
     * The rows of the subtitle's lines among letter shapes (top, bottom, left, right): the vertical spans of its
     * tall letters (alef, lam, kaf…), merged; dots and hamzas lie just above or below them.
     * - Tall: at least 40 % of the tallest shape.
     * - 3.0.23: or at least 40 % of the tallest shape on its own rows, with another such beside it (less than
     *   one and a half of its height away): a line of letters. Over an anime classroom the desks' legs were the
     *   tallest shapes, and «أنت مسرعة !» — under them, letters half their height — was no line at all.
     */
    /**
     * 3.0.25: the outline: pixels no brighter than [outline], and those (no brighter than [VALLEY_CAP]) [valley] or
     * more darker than the scene on both sides of them, 1 or 2 px away, across, down or on a diagonal — a thin
     * line darker than what it parts. At 720×400 a subtitle's grey outline is 45–60 at its core but one pixel
     * wide; where it steps diagonally or runs over a pink scene its pixels are 88 to 140, and the white letters ran
     * out through them into the scene: no line over a light scene of a Lucky Star episode was seen. A wide grey
     * area (a red stripe on a sleeve, 117) parts nothing: it stays what it was. 0: [outline] only.
     */
    fun outlineOf(lum: ByteArray, w: Int, h: Int, outline: Int, valley: Int): BooleanArray {
        val n = w * h
        val dark = BooleanArray(n)
        for (i in 0 until n) dark[i] = (lum[i].toInt() and 255) <= outline
        if (valley <= 0) return dark
        fun l(x: Int, y: Int) = lum[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)].toInt() and 255
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (dark[i]) continue
            val v = lum[i].toInt() and 255
            if (v > VALLEY_CAP) continue
            val need = v + valley
            var hit = false
            for (d in 0 until 4) {
                val dx = when (d) { 0 -> 1; 1 -> 0; 2 -> 1; else -> 1 }
                val dy = when (d) { 0 -> 0; 1 -> 1; 2 -> 1; else -> -1 }
                val a = maxOf(l(x + dx, y + dy), l(x + 2 * dx, y + 2 * dy))
                if (a < need) continue
                val b = maxOf(l(x - dx, y - dy), l(x - 2 * dx, y - 2 * dy))
                if (b >= need) { hit = true; break }
            }
            if (hit) dark[i] = true
        }
        return dark
    }

    /** 3.0.25: the letters engine's view of one frame: [letters] (byColour = false) with its own outline; the GPU's equal. */
    fun engineLetters(argb: IntArray, w: Int, h: Int): IntArray? =
        letters(argb, w, h, byColour = false, outline = LETTERS_OUTLINE, valley = LETTERS_VALLEY)?.mask

    fun bandsOf(shapes: List<IntArray>): List<IntArray> {
        if (shapes.isEmpty()) return emptyList()
        fun ht(s: IntArray) = s[1] - s[0] + 1
        val tallestLetter = shapes.maxOf { ht(it) }
        val spans = ArrayList<IntArray>()
        for (s in shapes) if (ht(s) * 10 >= tallestLetter * 4) spans.add(intArrayOf(s[0], s[1]))
        val local = shapes.filter { s ->
            ht(s) * 10 < tallestLetter * 4 && ht(s) >= 6 &&
                ht(s) * 10 >= shapes.filter { o -> o[1] >= s[0] && o[0] <= s[1] }.maxOf { ht(it) } * 4
        }
        for (s in local) {
            val gap = ht(s) * 3 / 2
            if (local.any { o -> o !== s && o[1] >= s[0] && o[0] <= s[1] && o[2] <= s[3] + gap && o[3] >= s[2] - gap }) spans.add(intArrayOf(s[0], s[1]))
        }
        spans.sortBy { it[0] }
        val bands = ArrayList<IntArray>()
        for (sp in spans) {
            val last = bands.lastOrNull()
            if (last != null && sp[0] <= last[1] + 2) last[1] = maxOf(last[1], sp[1]) else bands.add(intArrayOf(sp[0], sp[1]))
        }
        return bands
    }

    /**
     * 3.0.22: the numbers of [letters]' first stage for a [w]×[h] area, as the GPU takes them (native/letters.comp):
     * outline, fill, speck, tallest, largest, valley, valley cap ([outlineOf]; 3.0.25), 0.
     */
    fun lettersParams(w: Int, h: Int): IntArray {
        val tallest = if (w >= 3 * h) h * 45 / 100 else h / 8
        return intArrayOf(LETTERS_OUTLINE, FILL, SPECK, tallest, tallest * tallest * 4, LETTERS_VALLEY, VALLEY_CAP, 0)
    }

    /**
     * 3.0.22: [letters]' first stage on the CPU, as the GPU gives it: per pixel the smallest pixel index of its
     * 4-connected shape of pixels brighter than the outline when that shape is letter-sized, enclosed and
     * light, else -1 (for tests: the scanner compares the GPU with [letters] itself).
     */
    fun letterRoots(argb: IntArray, w: Int, h: Int): IntArray {
        val n = w * h
        val prm = lettersParams(w, h)
        val lum = IntArray(n) { val c = argb[it]; (299 * ((c shr 16) and 255) + 587 * ((c shr 8) and 255) + 114 * (c and 255)) / 1000 }
        val dark = outlineOf(ByteArray(n) { lum[it].toByte() }, w, h, prm[0], prm[5])
        val out = IntArray(n) { -2 }
        val queue = IntArray(n)
        for (s0 in 0 until n) {
            if (out[s0] != -2) continue
            if (dark[s0]) { out[s0] = -1; continue }
            var qh = 0; var qt = 0; var edge = false; var top = h; var bottom = -1; var minIdx = s0; var sum = 0L
            queue[qt++] = s0; out[s0] = -3
            while (qh < qt) {
                val i = queue[qh++]; val x = i % w; val y = i / w
                sum += lum[i]
                if (y < top) top = y
                if (y > bottom) bottom = y
                if (i < minIdx) minIdx = i
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) edge = true
                for (d in 0 until 4) {
                    val j = when (d) { 0 -> if (x > 0) i - 1 else -1; 1 -> if (x < w - 1) i + 1 else -1; 2 -> if (y > 0) i - w else -1; else -> if (y < h - 1) i + w else -1 }
                    if (j < 0 || out[j] != -2 || dark[j]) continue
                    out[j] = -3; queue[qt++] = j
                }
            }
            val keep = !edge && qt >= prm[2] && qt <= prm[4] && bottom - top + 1 <= prm[3] && sum / qt >= prm[1]
            for (k in 0 until qt) out[queue[k]] = if (keep) minIdx else -1
        }
        return out
    }

    /**
     * 3.0.22: the mask of [letters] (byColour = false) from its first stage's [roots] (see [letterRoots]; the GPU
     * makes them): the shapes on the lines of the tallest letters, as [letters] keeps them.
     */
    fun lettersFromRoots(roots: IntArray, w: Int, h: Int): IntArray? {
        val n = w * h
        // each shape: its size and rows, indexed by root
        val size = HashMap<Int, IntArray>() // root → size, top, bottom, left, right
        for (i in 0 until n) {
            val r = roots[i]
            if (r < 0) continue
            val y = i / w; val x = i % w
            val s = size.getOrPut(r) { intArrayOf(0, y, y, x, x) }
            s[0]++
            if (y < s[1]) s[1] = y
            if (y > s[2]) s[2] = y
            if (x < s[3]) s[3] = x
            if (x > s[4]) s[4] = x
        }
        if (size.values.sumOf { it[0] } < MIN_INK) return null
        val bands = bandsOf(size.values.map { intArrayOf(it[1], it[2], it[3], it[4]) })
        val inLine = HashSet<Int>()
        var ink = 0
        for ((r, s) in size) {
            val inBand = bands.any { b -> val g = ((b[1] - b[0] + 1) * 0.35f).toInt(); s[2] >= b[0] - g && s[1] <= b[1] + g }
            if (inBand) { inLine.add(r); ink += s[0] }
        }
        if (ink < MIN_INK) return null
        val mask = IntArray(n) { -1 }
        for (i in 0 until n) { val r = roots[i]; if (r >= 0 && r in inLine) mask[i] = 0xFF000000.toInt() }
        return mask
    }

    /**
     * 3.0.15: the letters' patches (each a piece of letter ink: a letter, a dot, a bar of «!») of a [letters]
     * mask as boxes x0, y0, x1, y1 (exclusive), multiplied by [scale] — for the marks Lens left out ([Marks]).
     */
    fun glyphs(mask: IntArray, w: Int, h: Int, scale: Float = 1f): List<IntArray> {
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        val out = ArrayList<IntArray>()
        for (s in 0 until w * h) {
            if (seen[s] || mask[s] == -1) continue
            var sp = 0
            stack[sp++] = s; seen[s] = true
            var x0 = w; var y0 = h; var x1 = 0; var y1 = 0
            while (sp > 0) {
                val i = stack[--sp]
                val x = i % w; val y = i / w
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                if (x > 0 && !seen[i - 1] && mask[i - 1] != -1) { seen[i - 1] = true; stack[sp++] = i - 1 }
                if (x < w - 1 && !seen[i + 1] && mask[i + 1] != -1) { seen[i + 1] = true; stack[sp++] = i + 1 }
                if (y > 0 && !seen[i - w] && mask[i - w] != -1) { seen[i - w] = true; stack[sp++] = i - w }
                if (y < h - 1 && !seen[i + w] && mask[i + w] != -1) { seen[i + w] = true; stack[sp++] = i + w }
            }
            out.add(intArrayOf(Math.round(x0 * scale), Math.round(y0 * scale), Math.round((x1 + 1) * scale), Math.round((y1 + 1) * scale)))
        }
        return out
    }

    /**
     * 3.0.14: what stayed on screen from one picture of the subtitle area to the next: the ink of [a]'s
     * letter patches ([letters]) that [b] shows pixel for pixel — the same shape at the same place (a
     * pixel's shake allowed) in the same colours. A subtitle is drawn the same on every frame, so while
     * the scene behind it moves, what stays is the subtitle and nothing else (measured on real pieces:
     * a car and a plate passing behind «أخي», credits changing behind «أبي», a girl's hair behind «ماذا ؟»:
     * what stayed was the subtitle's ink alone). [ma]/[mb]: the masks of [letters], when known.
     */
    fun stayedInk(a: IntArray, ma: IntArray, b: IntArray, mb: IntArray, w: Int, h: Int): Int = stayed(a, ma, b, mb, w, h).ink

    /** [stayedInk] with its patches: those of [a] that [b] shows (boxes x0, y0, x1, y1, ink) and those it does not. */
    class Stayed(val ink: Int, val kept: List<IntArray>, val left: List<IntArray>)

    fun stayed(a: IntArray, ma: IntArray, b: IntArray, mb: IntArray, w: Int, h: Int): Stayed {
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        val patch = IntArray(w * h)
        var stayed = 0
        val kept = ArrayList<IntArray>(); val left = ArrayList<IntArray>()
        for (s in 0 until w * h) {
            if (seen[s] || ma[s] == -1) continue
            var sp = 0; var n = 0
            stack[sp++] = s; seen[s] = true
            var x0 = w; var y0 = h; var x1 = 0; var y1 = 0
            while (sp > 0) {
                val i = stack[--sp]; patch[n++] = i
                val x = i % w; val y = i / w
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                if (x > 0 && !seen[i - 1] && ma[i - 1] != -1) { seen[i - 1] = true; stack[sp++] = i - 1 }
                if (x < w - 1 && !seen[i + 1] && ma[i + 1] != -1) { seen[i + 1] = true; stack[sp++] = i + 1 }
                if (y > 0 && !seen[i - w] && ma[i - w] != -1) { seen[i - w] = true; stack[sp++] = i - w }
                if (y < h - 1 && !seen[i + w] && ma[i + w] != -1) { seen[i + w] = true; stack[sp++] = i + w }
            }
            var best = 0
            for (dy in -1..1) for (dx in -1..1) {
                var hit = 0
                for (k in 0 until n) {
                    val i = patch[k]
                    val x = i % w + dx; val y = i / w + dy
                    if (x < 0 || x >= w || y < 0 || y >= h) continue
                    val j = y * w + x
                    if (mb[j] != -1 && sameColour(a[i], b[j])) hit++
                }
                if (hit > best) best = hit
            }
            val box = intArrayOf(x0, y0, x1 + 1, y1 + 1, n)
            if (best * 10 >= n * 8) { stayed += n; kept.add(box) } else left.add(box)
        }
        return Stayed(stayed, kept, left)
    }

    private fun sameColour(p: Int, q: Int): Boolean =
        Math.abs(((p shr 16) and 255) - ((q shr 16) and 255)) + Math.abs(((p shr 8) and 255) - ((q shr 8) and 255)) +
            Math.abs((p and 255) - (q and 255)) <= SAME_COLOUR

    /**
     * 3.0.14: letters that never left the screen between two pictures of the same subtitle area (two
     * pieces the detector cut where the scene moved): enough of each picture's letters stayed, pixel for
     * pixel ([stayedInk]) — a word's ink at least. Proof that a line stayed, not of which line: two pieces
     * are one line only when they also read the same (the joins in [Arbiter]).
     */
    fun stillOnScreen(a: IntArray, ma: IntArray?, b: IntArray, mb: IntArray?, w: Int, h: Int): Boolean {
        if (ma == null || mb == null) return false
        // 3.0.18: a letter's ink at least, whatever the area's height (it was the area's height squared /
        // 150: a taller area asked more ink than a short word has — «أخي», «ماذا ؟» lost their proof)
        return stayedInk(a, ma, b, mb, w, h) >= MIN_STAYED && stayedInk(b, mb, a, ma, w, h) >= MIN_STAYED
    }

    /**
     * 3.0.18: the same letters on screen in both pictures and nothing else of the kind beside them: what
     * stayed is a line ([stillOnScreen]), and neither picture has other letter ink near it (a line added
     * above or below, a word added at its side) — at most a quarter of the line's ink, near meaning within
     * three of its letters' heights above or below it (a second line's place) and two at its sides. Proof enough that a picture Lens read
     * nothing from shows the line its neighbour read.
     */
    fun sameLetters(a: IntArray, ma: IntArray?, b: IntArray, mb: IntArray?, w: Int, h: Int): Boolean {
        if (ma == null || mb == null) return false
        for (p in listOf(stayed(a, ma, b, mb, w, h), stayed(b, mb, a, ma, w, h))) {
            if (p.ink < MIN_STAYED || p.kept.isEmpty()) return false
            val x0 = p.kept.minOf { it[0] }; val y0 = p.kept.minOf { it[1] }
            val x1 = p.kept.maxOf { it[2] }; val y1 = p.kept.maxOf { it[3] }
            val lh = (y1 - y0).coerceAtLeast(1)
            // a second line sits a line's pitch away (about three of its letters' heights)
            val near = p.left.filter { it[2] > x0 - 2 * lh && it[0] < x1 + 2 * lh && it[3] > y0 - 3 * lh && it[1] < y1 + 3 * lh }.sumOf { it[4] }
            if (near * 4 > p.ink) return false
        }
        return true
    }

    /**
     * The last look's black-on-white letters sometimes make Lens write Persian forms (bench: «بخیر»,
     * «ابتعدی», «۸»): back to the Arabic ones, ي ك and Arabic-Indic digits.
     */
    fun arabicForms(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) sb.append(
            when (c) {
                '\u06CC' -> '\u064A'
                '\u06A9' -> '\u0643'
                in '\u06F0'..'\u06F9' -> '\u0660' + (c - '\u06F0')
                else -> c
            }
        )
        return sb.toString()
    }

    /**
     * 3.0.14: what the letters alone read is the subtitle when it is a real word: longer than a short one,
     * or a common word («لا»، «ماذا»). A short uncommon reading goes to the picture's reading and its
     * checks (the closer look).
     */
    fun lettersEnough(text: String): Boolean {
        val k = key(text)
        return arabicLetters(k) > SHORT || common(k)
    }

    /**
     * 3.0.15: one reading of the subtitle from the two views Lens read in one request — [picture] (the
     * picture as it is: Lens reads its punctuation, «..» «!» «؟», and sees the whole line) and [letters]
     * (the letters alone: no stroke of the scene becomes a letter, «ارون» → «رون»). The two are aligned
     * character by character, and each side gives what it reads best:
     * - letters, spaces and line breaks: the letters' reading;
     * - a punctuation mark only the picture read (the letters' reading dropped «..» and «...»): kept,
     *   with the picture's space before it;
     * - a mark the picture read where the letters' reading put a letter at a word's end («جدا؟» against
     *   «جدان»: a speck of the scene above the «؟»): the mark;
     * - a letter only the picture read (a hair strand read as «ا»): left out.
     */
    fun fuse(picture: String, letters: String): String {
        val p = picture.trim(); val l = letters.trim()
        if (l.isEmpty()) return p
        if (p.isEmpty() || p == l) return l
        val n = p.length; val m = l.length
        // edit distance with costs that keep marks, letters and spaces apart
        fun cls(c: Char): Int = when {
            c == ' ' || c == '\n' -> 0
            Character.isLetterOrDigit(c) || c in '\u064B'..'\u065F' || c == '\u0670' || c == 'ـ' -> 1
            else -> 2
        }
        fun sub(a: Char, b: Char): Double {
            if (a == b) return 0.0
            val ca = cls(a); val cb = cls(b)
            return when {
                ca == 0 && cb == 0 -> 0.2
                ca == 1 && cb == 1 -> if (alefBase(a) == alefBase(b)) 0.5 else 1.0
                ca == 0 || cb == 0 -> 3.0
                else -> 1.2
            }
        }
        val d = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 1..n) d[i][0] = i.toDouble()
        for (j in 1..m) d[0][j] = j.toDouble()
        for (i in 1..n) for (j in 1..m) {
            d[i][j] = minOf(d[i - 1][j] + 1.0, d[i][j - 1] + 1.0, d[i - 1][j - 1] + sub(p[i - 1], l[j - 1]))
        }
        // the alignment, from the start: (picture char or null, letters char or null)
        val ops = ArrayList<Pair<Char?, Char?>>(n + m)
        var i = n; var j = m
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && d[i][j] == d[i - 1][j - 1] + sub(p[i - 1], l[j - 1])) { ops.add(p[i - 1] to l[j - 1]); i--; j-- }
            else if (i > 0 && d[i][j] == d[i - 1][j] + 1.0) { ops.add(p[i - 1] to null); i-- }
            else { ops.add(null to l[j - 1]); j-- }
        }
        ops.reverse()
        fun mark(c: Char?) = c != null && c in MARKS
        // a letter only the picture read (text of the scene, a stroke): marks touching it are its own
        fun pictureOnlyLetter(k: Int): Boolean = k in ops.indices && ops[k].second == null && ops[k].first?.let { cls(it) == 1 } == true
        fun beside(k: Int, step: Int): Int {
            var q = k + step
            while (q in ops.indices && (ops[q].first == ' ' || ops[q].first == '\n') && ops[q].second.let { it == null || it == ' ' || it == '\n' }) q += step
            return q
        }
        fun ownMark(k: Int) = !pictureOnlyLetter(beside(k, -1)) && !pictureOnlyLetter(beside(k, 1))
        fun pictureMark(k: Int): Boolean = k in ops.indices && ops[k].second == null && mark(ops[k].first) && ownMark(k)
        val out = StringBuilder(m + 4)
        for ((k, op) in ops.withIndex()) {
            val (a, b) = op
            when {
                a != null && b != null && a == b -> out.append(b)
                a != null && b != null -> {
                    // a mark read as a letter at a word's end in the letters' view
                    val wordEnd = ops.drop(k + 1).firstOrNull { it.second != null }?.second.let { it == null || cls(it) != 1 }
                    out.append(if (mark(a) && cls(b) == 1 && wordEnd) a else b)
                }
                b != null -> out.append(b)
                a != null && mark(a) && ownMark(k) -> out.append(a)
                // the picture's space next to a mark it alone read («جدا ..»)
                a == ' ' && (pictureMark(k + 1) || pictureMark(k - 1)) && out.isNotEmpty() && out.last() != ' ' -> out.append(a)
            }
        }
        return out.toString().trim()
    }

    /** Subtitle punctuation [fuse] takes from the picture's reading. */
    private const val MARKS = ".…!؟?،,:؛\"«»“”'\u2013\u2014-"

    private fun alefBase(c: Char): Char = when (c) {
        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
        'ى' -> 'ي'
        'ة' -> 'ه'
        else -> c
    }

    /** The last look's size: twice when it fits Lens's comfortable size (as «×2»), else as it is. */
    fun isolateScale(w: Int, h: Int, maxDimension: Int = 2600): Float = if (maxOf(w, h) * 2 <= maxDimension) 2f else 1f

    /**
     * Is what the last look ([isolate]) read a subtitle? Only a real word: three letters or more, and a
     * common word or longer than a short one — the few strokes a picture with no subtitle may leave
     * (line art, a sparkle) make no such word.
     */
    fun rescued(reading: String): Boolean {
        val k = key(reading)
        val n = arabicLetters(k)
        return n >= 3 && (n > SHORT || common(k))
    }

    /**
     * An outline is at most this bright (luma); a letter's patch at least [FILL] on average (the report's
     * shaded fill: 118–210; its outline: 0–25; the pink anime fill: 207 on 22).
     */
    private const val OUTLINE = 70
    /**
     * 3.0.25: the letters engine's outline: up to 90 (the grey outline of a 720×400 fansub's song lyrics is 75 to 90:
     * not one lyric of its opening was seen at 70), and thin lines 60 darker than both sides ([outlineOf]).
     */
    const val LETTERS_OUTLINE = 90
    const val LETTERS_VALLEY = 60
    const val VALLEY_CAP = 170
    private const val FILL = 110
    /** Most a letter's hue may stray from the letters' own (r − g and g − b differences, summed). */
    private const val HUE = 40
    private const val SPECK = 8
    private const val MIN_INK = 60
    /** [stillOnScreen]: two pixels of a letter drawn twice (video noise allowed), and a word's ink at least. */
    private const val SAME_COLOUR = 60
    private const val MIN_STAYED = 150

    /**
     * Index of the reading to keep, or -1 when no reading has a real Arabic text (2+ letters — no
     * subtitle is a single letter). The most frequent reading wins (ties: the earlier look, the whole
     * picture first); a reading that [extends] the winner — the letters the others lost at a word's
     * edge — wins over it.
     */
    fun vote(readings: List<String>): Int {
        val keys = readings.map { k -> key(k).let { if (arabicLetters(it) < 2) "" else it } }
        val nonEmpty = keys.indices.filter { keys[it].isNotEmpty() }
        if (nonEmpty.isEmpty()) return -1
        val groups = nonEmpty.groupBy { keys[it] }
        val top = groups.values.maxOf { it.size }
        val winner = groups.entries.filter { it.value.size == top }.minBy { it.value.first() }
        val longer = groups.entries.filter { extends(it.key, winner.key) }
            .sortedWith(compareByDescending<Map.Entry<String, List<Int>>> { it.value.size }.thenBy { it.value.first() })
            .firstOrNull()
        return (longer ?: winner).value.first()
    }
}
