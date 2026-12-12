package xyz.nextalone.nagram.helper.export

import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Pure text helpers for the HTML export: escaping, message entities, calendars, numbers.
internal object ExportHtmlFormat {

    fun esc(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        var plain = true
        for (c in s) if (c == '&' || c == '<' || c == '>' || c == '"' || c == '\'') { plain = false; break }
        if (plain) return s
        val sb = StringBuilder(s.length + 16)
        escTo(sb, s, 0, s.length)
        return sb.toString()
    }

    fun escTo(sb: StringBuilder, s: String, from: Int, to: Int) {
        for (i in from until to) {
            when (val c = s[i]) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                '\r' -> {}
                else -> sb.append(c)
            }
        }
    }

    private val SAFE_SCHEMES = setOf("http", "https", "tg", "mailto", "tel", "ton", "ftp", "sms")

    // a link target we are willing to put in href, or null
    fun safeUrl(raw: String?, defaultHttps: Boolean): String? {
        val url = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val colon = url.indexOf(':')
        val scheme = if (colon > 0) url.substring(0, colon).lowercase(Locale.US) else ""
        if (scheme.isNotEmpty() && scheme.all { it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '.' || it == '-' }) {
            return if (scheme in SAFE_SCHEMES) url else null
        }
        return if (defaultHttps) "https://$url" else null
    }

    // ---- message text with entities -------------------------------------------------------------

    private fun isBlock(t: HEntityType) = t == HEntityType.PRE || t == HEntityType.BLOCKQUOTE || t == HEntityType.BLOCKQUOTE_COLLAPSED
    // Renders text with its entities into HTML. Overlapping entities are handled by closing and
    // re-opening tags at every boundary, so the output is always well formed.
    fun richText(sb: StringBuilder, text: String, entities: List<HEntity>) {
        val len = text.length
        if (entities.isEmpty()) {
            escTo(sb, text, 0, len)
            return
        }
        val list = entities
            .filter { it.length > 0 && it.offset < len && it.offset + it.length > 0 && it.type != HEntityType.CUSTOM_EMOJI }
            .map { e ->
                val start = e.offset.coerceAtLeast(0)
                HEntity(e.type, start, (e.offset + e.length).coerceAtMost(len) - start, e.extra)
            }
            .sortedWith(compareBy<HEntity>({ it.offset }, { -it.length }, { if (isBlock(it.type)) 0 else 1 }, { it.type.ordinal }))
        if (list.isEmpty()) {
            escTo(sb, text, 0, len)
            return
        }
        val cuts = java.util.TreeSet<Int>()
        cuts.add(0)
        cuts.add(len)
        for (e in list) {
            cuts.add(e.offset)
            cuts.add(e.offset + e.length)
        }
        val bounds = cuts.toIntArray()
        val stack = ArrayList<HEntity>()
        // the closing tag of every open entity; a link nested in another link degrades to a span
        val closers = ArrayList<String>()
        var anchors = 0
        var skipLeadingNewline = false
        for (b in 0 until bounds.size - 1) {
            val a = bounds[b]
            val z = bounds[b + 1]
            if (a >= z) continue
            val active = list.filter { it.offset <= a && it.offset + it.length >= z }
            var common = 0
            while (common < stack.size && common < active.size && stack[common] === active[common]) common++
            for (k in stack.size - 1 downTo common) {
                val e = stack.removeAt(k)
                val closer = closers.removeAt(k)
                if (closer == "</a>") anchors--
                sb.append(closer)
                if (isBlock(e.type)) skipLeadingNewline = true
            }
            for (k in common until active.size) {
                val e = active[k]
                val closer = openTag(sb, e, text, anchors == 0)
                if (closer == "</a>") anchors++
                stack.add(e)
                closers.add(closer)
                if (isBlock(e.type)) skipLeadingNewline = false
            }
            var from = a
            var to = z
            if (skipLeadingNewline && from < to && text[from] == '\n') from++
            skipLeadingNewline = false
            // the newline before a quote or code block is drawn by the block itself
            if (to < len && to > from && text[to - 1] == '\n') {
                val opensBlock = list.any { it.offset == to && isBlock(it.type) }
                if (opensBlock) to--
            }
            escTo(sb, text, from, to)
        }
        for (k in closers.size - 1 downTo 0) sb.append(closers[k])
    }

    // writes the opening tag and returns the matching closing tag
    private fun openTag(sb: StringBuilder, e: HEntity, text: String, anchorAllowed: Boolean): String {
        when (e.type) {
            HEntityType.BOLD -> { sb.append("<strong>"); return "</strong>" }
            HEntityType.ITALIC -> { sb.append("<em>"); return "</em>" }
            HEntityType.UNDERLINE -> { sb.append("<u>"); return "</u>" }
            HEntityType.STRIKE -> { sb.append("<del>"); return "</del>" }
            HEntityType.CODE -> { sb.append("<code>"); return "</code>" }
            HEntityType.PRE -> {
                sb.append("<pre")
                if (!e.extra.isNullOrBlank()) sb.append(" data-l=\"").append(esc(e.extra)).append('"')
                sb.append('>')
                return "</pre>"
            }
            HEntityType.SPOILER -> { sb.append("<span class=\"sp\" tabindex=\"0\">"); return "</span>" }
            HEntityType.BLOCKQUOTE -> { sb.append("<blockquote>"); return "</blockquote>" }
            HEntityType.BLOCKQUOTE_COLLAPSED -> { sb.append("<blockquote class=\"cq\">"); return "</blockquote>" }
            HEntityType.HASHTAG, HEntityType.CASHTAG -> { sb.append("<span class=\"ht\">"); return "</span>" }
            HEntityType.CUSTOM_EMOJI -> return ""
            HEntityType.MENTION_NAME, HEntityType.BOT_COMMAND, HEntityType.BANK_CARD -> { sb.append("<span class=\"lk\">"); return "</span>" }
            HEntityType.URL, HEntityType.TEXT_URL, HEntityType.EMAIL, HEntityType.PHONE, HEntityType.MENTION -> {
                val whole = text.substring(e.offset, e.offset + e.length)
                val href = when (e.type) {
                    HEntityType.URL -> safeUrl(whole, true)
                    HEntityType.TEXT_URL -> safeUrl(e.extra, false)
                    HEntityType.EMAIL -> "mailto:" + whole.trim()
                    HEntityType.PHONE -> "tel:" + whole.filter { it.isDigit() || it == '+' }
                    else -> whole.trim().removePrefix("@").takeIf { n -> n.isNotEmpty() && n.all { it.isLetterOrDigit() || it == '_' } }
                        ?.let { "https://t.me/$it" }
                }
                if (!anchorAllowed || href == null) {
                    sb.append("<span class=\"lk\">")
                    return "</span>"
                }
                sb.append("<a href=\"").append(esc(href)).append("\" target=\"_blank\" rel=\"noopener\"")
                if (e.type == HEntityType.TEXT_URL) sb.append(" title=\"").append(esc(href)).append('"')
                sb.append('>')
                return "</a>"
            }
        }
    }

    // ---- numbers ---------------------------------------------------------------------------------

    fun digits(s: String, persian: Boolean): String {
        if (!persian) return s
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(if (c in '0'..'9') ('\u06F0' + (c - '0')) else c)
        return sb.toString()
    }

    fun shortNumber(n: Int): String = when {
        n < 1000 -> n.toString()
        n < 1_000_000 -> trimZero(n / 1000.0) + "K"
        else -> trimZero(n / 1_000_000.0) + "M"
    }

    private fun trimZero(v: Double): String {
        val r = if (v >= 100) Math.floor(v).toLong().toString() else String.format(Locale.US, "%.1f", Math.floor(v * 10) / 10)
        return r.removeSuffix(".0")
    }

    fun fileSize(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024L * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0).replace(".0 ", " ")
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0).replace(".0 ", " ")
        else -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
    }

    fun duration(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    // Telegram packs voice waveforms as 5-bit samples, little endian
    fun decodeWaveform(bytes: ByteArray?): IntArray? {
        if (bytes == null || bytes.isEmpty()) return null
        val count = bytes.size * 8 / 5
        if (count <= 0) return null
        val out = IntArray(count)
        for (i in 0 until count) {
            val bit = i * 5
            val byteIndex = bit / 8
            val lo = bytes[byteIndex].toInt() and 0xff
            val hi = if (byteIndex + 1 < bytes.size) bytes[byteIndex + 1].toInt() and 0xff else 0
            out[i] = ((lo or (hi shl 8)) shr (bit % 8)) and 31
        }
        return out
    }

    fun resample(values: IntArray, bars: Int): IntArray {
        if (values.isEmpty()) return IntArray(bars)
        val out = IntArray(bars)
        for (b in 0 until bars) {
            val from = b * values.size / bars
            val to = maxOf(from + 1, (b + 1) * values.size / bars)
            var m = 0
            for (k in from until minOf(to, values.size)) m = maxOf(m, values[k])
            out[b] = m
        }
        return out
    }

    // ---- calendars -------------------------------------------------------------------------------

    private val FA_MONTHS = arrayOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
    private val LATIN_MONTHS = arrayOf("Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar", "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand")
    // Calendar.SUNDAY = 1 ... SATURDAY = 7
    private val FA_WEEKDAYS = arrayOf("", "یک‌شنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنج‌شنبه", "جمعه", "شنبه")

    // Gregorian -> Jalali (Shamsi), month 1..12; the arithmetic algorithm used by jalaali-js / jdf
    fun toJalali(gy: Int, gm: Int, gd: Int): IntArray {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400 + gd + gdm[gm - 1]
        var jy = -1595 + 33 * (days / 12053)
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm: Int
        val jd: Int
        if (days < 186) {
            jm = 1 + days / 31
            jd = 1 + days % 31
        } else {
            jm = 7 + (days - 186) / 30
            jd = 1 + (days - 186) % 30
        }
        return intArrayOf(jy, jm, jd)
    }

    class Dates(private val cfg: HConfig) {
        private val cal = Calendar.getInstance(cfg.timeZone)
        private val fullGregorian: DateFormat = DateFormat.getDateInstance(DateFormat.FULL, cfg.locale).apply { timeZone = cfg.timeZone }
        private val mediumGregorian: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM, cfg.locale).apply { timeZone = cfg.timeZone }
        private val weekday = SimpleDateFormat("EEEE", cfg.locale).apply { timeZone = cfg.timeZone }
        private val fullStamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = cfg.timeZone }
        private val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = cfg.timeZone }

        // a number that changes exactly when the local day changes
        fun dayKey(unix: Int): Int {
            cal.timeInMillis = unix * 1000L
            return cal.get(Calendar.YEAR) * 400 + cal.get(Calendar.DAY_OF_YEAR)
        }

        private fun jalali(unix: Int): IntArray {
            cal.timeInMillis = unix * 1000L
            return toJalali(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        }

        private fun shamsi(unix: Int, withWeekday: Boolean): String {
            val j = jalali(unix)
            val month = if (cfg.latinMonths) LATIN_MONTHS[j[1] - 1] else FA_MONTHS[j[1] - 1]
            val sb = StringBuilder()
            if (withWeekday) {
                cal.timeInMillis = unix * 1000L
                sb.append(if (cfg.latinMonths) weekday.format(Date(unix * 1000L)) else FA_WEEKDAYS[cal.get(Calendar.DAY_OF_WEEK)]).append(' ')
            }
            sb.append(j[2]).append(' ').append(month).append(' ').append(j[0])
            return digits(sb.toString(), cfg.persianDateDigits)
        }

        // the day separator text
        fun day(unix: Int): String =
            if (cfg.persianCalendar) shamsi(unix, true) else fullGregorian.format(Date(unix * 1000L))

        // the other calendar, for the separator's tooltip
        fun dayTitle(unix: Int): String =
            if (cfg.persianCalendar) fullGregorian.format(Date(unix * 1000L)) + " · " + iso.format(Date(unix * 1000L))
            else iso.format(Date(unix * 1000L))

        fun short(unix: Int): String =
            if (cfg.persianCalendar) shamsi(unix, false) else mediumGregorian.format(Date(unix * 1000L))

        fun time(unix: Int): String = cfg.timeFormat(unix * 1000L)

        // tooltip on times: the full date in the chosen calendar plus a sortable stamp
        fun stamp(unix: Int): String =
            (if (cfg.persianCalendar) shamsi(unix, true) + " · " else "") + fullStamp.format(Date(unix * 1000L))
    }
}
