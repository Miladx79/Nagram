package xyz.nextalone.nagram.helper.export

import xyz.nextalone.nagram.helper.export.ExportHtmlFormat.esc
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.util.Locale

// Streams the chat into messages.html, messages2.html, ... (like Telegram Desktop), never holding
// more than one message's markup in memory. Plain JVM code: the Telegram side lives in ExportHtml.
internal class ExportHtmlWriter(
    private val cfg: HConfig,
    private val L: HLabels,
    private val src: HSource,
    private val folder: File,
) {
    companion object {
        const val INDEX_FILE = "assets/search-index.js"
        private const val GROUP_GAP_SECONDS = 300
        private const val WAVE_BARS = 40
        private const val PHOTO_MAX_W = 360
        private const val PHOTO_MAX_H = 420
        private const val SNIPPET = 600
        private val FILTER_BITS = intArrayOf(HKind.MEDIA, HKind.VOICE, HKind.FILE, HKind.LINK, HKind.EDITED)

        fun pageName(page: Int) = if (page == 0) "messages.html" else "messages${page + 1}.html"
    }

    private val dates = ExportHtmlFormat.Dates(cfg)
    private val sb = StringBuilder(8 * 1024)
    private val groupChat = cfg.chat == HChat.GROUP
    private val channel = cfg.chat == HChat.CHANNEL

    // what the first pass learns about each page; O(pages) memory however long the chat is
    private class Page {
        var count = 0
        var minId = Int.MAX_VALUE
        var maxId = Int.MIN_VALUE
        var firstDate = 0
        var lastDate = 0
        var messages = 0          // without service messages
        val kinds = IntArray(5)   // MEDIA, VOICE, FILE, LINK, EDITED
    }

    private val pageList = ArrayList<Page>()
    private var pages = 1
    private var total = 0
    private var firstDate = 0
    private var lastDate = 0
    private var currentPage = 0
    private var idsAscending = true

    private fun num(v: Int) = ExportHtmlFormat.digits(String.format(cfg.locale, "%,d", v).let { s ->
        // keep western digits here, digits() decides the script
        buildString { for (c in s) append(if (Character.isDigit(c)) ('0' + Character.digit(c, 10)) else c) }
    }, cfg.persianDigits)

    private fun fmt(template: String, vararg args: String): String {
        var s = template
        args.forEachIndexed { k, v -> s = s.replace("%${k + 1}\$s", v).replace("%${k + 1}\$d", v) }
        return s
    }

    // first pass: page boundaries (an album never splits), counts and date ranges
    private fun scan() {
        var page = Page()
        var lastGroup = 0L
        var lastId = Int.MIN_VALUE
        src.scan { m ->
            if (page.count >= cfg.pageSize && (m.group == 0L || m.group != lastGroup)) {
                pageList.add(page)
                page = Page()
            }
            if (page.count == 0) page.firstDate = m.date
            page.count++
            page.lastDate = m.date
            if (m.id < page.minId) page.minId = m.id
            if (m.id > page.maxId) page.maxId = m.id
            if (m.id < lastId) idsAscending = false
            lastId = m.id
            if (m.kinds and HKind.SERVICE == 0) page.messages++
            for (b in FILTER_BITS.indices) if (m.kinds and FILTER_BITS[b] != 0) page.kinds[b]++
            if (total == 0) firstDate = m.date
            lastDate = m.date
            total++
            lastGroup = m.group
            true
        }
        pageList.add(page)
        pages = pageList.size
    }

    // the page that holds message id, or null when the id is outside this export
    private fun pageOf(id: Int): Int? {
        if (total == 0) return null
        if (idsAscending) {
            var lo = 0
            var hi = pages - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val pg = pageList[mid]
                when {
                    id < pg.minId -> hi = mid - 1
                    id > pg.maxId -> lo = mid + 1
                    else -> return mid
                }
            }
            return null
        }
        for (k in 0 until pages) if (id >= pageList[k].minId && id <= pageList[k].maxId) return k
        return null
    }

    fun write(progress: ((Int, Int) -> Unit)?): File {
        scan()
        var index: Writer? = null
        try {
            if (pages > 1) {
                val f = File(folder, INDEX_FILE)
                f.parentFile?.mkdirs()
                index = BufferedWriter(OutputStreamWriter(FileOutputStream(f), Charsets.UTF_8), 64 * 1024)
                index.write("NG_INDEX([\n")
            }
            var done = 0
            var page = 0
            val buffer = ArrayList<HMsg>(minOf(cfg.pageSize, total) + 16)
            fun flush() {
                writePageFile(page, buffer, index)
                done += buffer.size
                progress?.invoke(done, total)
                buffer.clear()
                page++
            }
            src.read { m ->
                buffer.add(m)
                if (page < pages - 1 && buffer.size >= pageList[page].count) flush()
                if (buffer.size % 200 == 0) progress?.invoke(done + buffer.size, total)
                true
            }
            // the last page, and empty pages if the second pass came up short, so links never break
            while (page < pages) flush()
            index?.write("])\n")
        } finally {
            try { index?.close() } catch (_: Exception) {}
        }
        return File(folder, pageName(0))
    }

    private fun writePageFile(p: Int, msgs: List<HMsg>, index: Writer?) {
        BufferedWriter(OutputStreamWriter(FileOutputStream(File(folder, pageName(p))), Charsets.UTF_8), 64 * 1024).use { w ->
            writePage(w, p, msgs, index)
        }
    }

    // ---- page -----------------------------------------------------------------------------------

    private fun unitEnd(msgs: List<HMsg>, i: Int): Int {
        var j = i + 1
        val g = msgs[i].group
        if (g != 0L) while (j < msgs.size && msgs[j].group == g) j++
        return j
    }

    private fun writePage(w: Writer, p: Int, msgs: List<HMsg>, index: Writer?) {
        currentPage = p
        writeHead(w, p)
        val avatars = LinkedHashSet<Long>()
        var day = Int.MIN_VALUE
        var i = 0
        var sectionOpen = false
        while (i < msgs.size) {
            val j = unitEnd(msgs, i)
            val dk = dates.dayKey(msgs[i].date)
            if (dk != day) {
                if (sectionOpen) w.write("</section>")
                day = dk
                sb.setLength(0)
                sb.append("<section><div class=\"ds\"><span title=\"").append(esc(dates.dayTitle(msgs[i].date))).append("\">")
                    .append(esc(dates.day(msgs[i].date))).append("</span></div>")
                w.write(sb.toString())
                sectionOpen = true
            }
            val first = !continues(msgs, i - 1, i)
            val last = !continues(msgs, j - 1, j)
            sb.setLength(0)
            // one odd message must not cost the whole export; write errors (disk full) still propagate
            val unit = msgs.subList(i, j)
            try {
                var kinds = 0
                for (m in unit) kinds = kinds or m.kinds
                renderUnit(unit, kinds, first, last, avatars)
            } catch (e: Exception) {
                sb.setLength(0)
                sb.append("<div class=\"r s\" id=\"m").append(msgs[i].id).append("\"><span>")
                    .append(esc(L.unsupported)).append("</span></div>")
            }
            w.write(sb.toString())
            if (index != null) for (m in unit) writeIndex(index, m, p)
            i = j
        }
        if (sectionOpen) w.write("</section>")
        if (msgs.isEmpty()) w.write("<section></section>")
        writeTail(w, p, avatars)
    }

    // whether the message at b sits in the same visual group as the one at a
    private fun continues(msgs: List<HMsg>, a: Int, b: Int): Boolean {
        if (a < 0 || b >= msgs.size) return false
        val x = msgs[a]
        val y = msgs[b]
        if (x.service != null || y.service != null) return false
        if (x.senderId != y.senderId) return false
        if (y.date - x.date > GROUP_GAP_SECONDS || y.date < x.date) return false
        return dates.dayKey(x.date) == dates.dayKey(y.date)
    }

    private fun writeHead(w: Writer, p: Int) {
        val lang = cfg.locale.language.ifEmpty { "en" }
        val s = StringBuilder(cfg.css.length + 8 * 1024)
        s.append("<!DOCTYPE html>\n<html lang=\"").append(esc(lang)).append("\" dir=\"").append(if (cfg.rtl) "rtl" else "ltr")
            .append("\"><head><meta charset=\"utf-8\">")
            .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,viewport-fit=cover\">")
            .append("<meta name=\"generator\" content=\"Nagram\"><meta name=\"color-scheme\" content=\"light dark\">")
            .append("<title>").append(esc(cfg.title))
        if (pages > 1) s.append(" · ").append(esc(fmt(L.pageOf, num(p + 1), num(pages))))
        s.append("</title>")
        // decided before the first paint so dark pages never flash white
        s.append("<script>(function(){var h=document.documentElement,d=false;h.classList.add('js');try{")
            .append("var q=(/[?&]theme=([dl])/.exec(location.search)||[])[1],s=localStorage.getItem('nagram-export-theme');")
            .append("d=q?q==='d':s?s==='d':!!(window.matchMedia&&matchMedia('(prefers-color-scheme: dark)').matches)}catch(e){}")
            .append("if(d)h.classList.add('dark')})()</script><style>")
        if (cfg.fontFile != null) {
            s.append("@font-face{font-family:\"Vazirmatn NL\";src:local(\"Vazirmatn NL\"),url(\"").append(cfg.fontFile)
                .append("\") format(\"woff2\");font-weight:100 900;font-display:swap}")
        }
        s.append(cfg.css).append("</style></head><body><div class=\"wall\"></div>")
        s.append(SPRITE)
        // header
        s.append("<header><div class=\"hb\">")
        val chatAvatar = src.chatAvatar()
        s.append("<div class=\"hav c").append(chatColor()).append("\">").append(esc(initials(cfg.title)))
        if (chatAvatar != null) s.append("<img src=\"").append(chatAvatar).append("\" alt=\"\">")
        s.append("</div><div class=\"ht\"><div class=\"htt\" dir=\"auto\">").append(esc(cfg.title)).append("</div><div class=\"hst\">")
            .append(esc(fmt(L.messages, num(total))))
        if (pages > 1) s.append(" · ").append(esc(fmt(L.pageOf, num(p + 1), num(pages))))
        s.append("</div></div>")
        s.append("<button class=\"ib\" id=\"sbt\" type=\"button\" title=\"").append(esc(L.search)).append("\"><svg><use href=\"#isr\"/></svg></button>")
        s.append("<button class=\"ib\" id=\"thb\" type=\"button\" title=\"").append(esc(L.theme))
            .append("\"><svg class=\"mo\"><use href=\"#imo\"/></svg><svg class=\"su\"><use href=\"#isu\"/></svg></button>")
        s.append("</div><div class=\"sx\" id=\"sx\"><input id=\"si\" type=\"search\" dir=\"auto\" autocomplete=\"off\" placeholder=\"")
            .append(esc(L.searchPlaceholder)).append("\">")
        if (pages > 1) s.append("<button class=\"sa\" id=\"sa\" type=\"button\">").append(esc(L.searchAll)).append("</button>")
        s.append("</div><div class=\"chs\" id=\"chs\">")
        val info = pageList[p]
        s.append("<button class=\"ch on\" type=\"button\" data-f=\"\">").append(esc(L.all)).append("<b>").append(num(info.messages)).append("</b></button>")
        val names = arrayOf(L.filterMedia, L.filterVoice, L.filterFiles, L.filterLinks, L.filterEdited)
        for (b in FILTER_BITS.indices) {
            if (info.kinds[b] == 0) continue
            s.append("<button class=\"ch\" type=\"button\" data-f=\"").append(kindClass(FILTER_BITS[b])).append("\">")
                .append(esc(names[b])).append("<b>").append(num(info.kinds[b])).append("</b></button>")
        }
        s.append("</div></header>")
        pageNav(s, p)
        s.append("<main id=\"mn\">")
        w.write(s.toString())
    }

    private fun pageNav(s: StringBuilder, p: Int) {
        if (pages <= 1) return
        s.append("<nav class=\"pg\">")
        if (p > 0) s.append("<a href=\"").append(pageName(p - 1)).append("\">&#8249; ").append(esc(L.previous)).append("</a>")
        else s.append("<span>&#8249; ").append(esc(L.previous)).append("</span>")
        s.append("<select id=\"ps\" aria-label=\"").append(esc(L.footerPages)).append("\">")
        for (k in 0 until pages) {
            s.append("<option value=\"").append(pageName(k)).append('"')
            if (k == p) s.append(" selected")
            s.append('>').append(num(k + 1))
            val info = pageList[k]
            if (info.count > 0) {
                s.append(" · ").append(esc(dates.short(info.firstDate)))
                if (dates.dayKey(info.firstDate) != dates.dayKey(info.lastDate)) s.append(" – ").append(esc(dates.short(info.lastDate)))
            }
            s.append("</option>")
        }
        s.append("</select>")
        if (p + 1 < pages) s.append("<a href=\"").append(pageName(p + 1)).append("\">").append(esc(L.next)).append(" &#8250;</a>")
        else s.append("<span>").append(esc(L.next)).append(" &#8250;</span>")
        s.append("</nav>")
    }

    private fun writeTail(w: Writer, p: Int, avatars: Set<Long>) {
        val s = StringBuilder(4 * 1024)
        s.append("</main><div class=\"nores h\" id=\"em\">").append(esc(L.noResults)).append("</div>")
        pageNav(s, p)
        // footer
        s.append("<footer><div class=\"ft\"><h3>").append(esc(L.footerTitle)).append("</h3><table>")
        row(s, L.footerChat, "<bdi>" + esc(cfg.title) + "</bdi>")
        if (!cfg.rangeLabel.isNullOrEmpty()) row(s, L.footerRange, "<bdi>" + esc(cfg.rangeLabel) + "</bdi>")
        row(s, L.footerMessages, num(total))
        if (!cfg.partialNote.isNullOrEmpty()) row(s, L.footerStatus, esc(cfg.partialNote))
        if (total > 0) {
            row(s, L.footerPeriod, esc(dates.short(firstDate)) + " – " + esc(dates.short(lastDate)))
        }
        row(s, L.footerExported, "<bdi>" + esc(dates.stamp((cfg.exportedAt / 1000).toInt())) + "</bdi>")
        if (cfg.mediaSaved > 0 || cfg.mediaSkipped > 0) {
            row(s, L.footerMedia, esc(fmt(L.footerMediaValue, num(cfg.mediaSaved), num(cfg.mediaSkipped))))
        }
        if (pages > 1) {
            val links = StringBuilder("<div class=\"pl2\">")
            for (k in 0 until pages) {
                links.append("<a href=\"").append(pageName(k)).append('"')
                if (k == p) links.append(" class=\"cur\"")
                links.append('>').append(num(k + 1)).append("</a>")
            }
            links.append("</div>")
            row(s, L.footerPages, links.toString())
        }
        s.append("</table><div class=\"nt\">")
            .append(esc(fmt(L.footerTimes, cfg.timeZone.getDisplayName(cfg.timeZone.inDaylightTime(java.util.Date(cfg.exportedAt)), java.util.TimeZone.LONG, cfg.locale) + " (" + cfg.timeZone.id + ")")))
        if (cfg.fontFile != null && cfg.fontLicense != null) {
            s.append("<br>").append(esc(L.footerFont)).append(" <a href=\"").append(cfg.fontLicense).append("\">SIL OFL 1.1</a>")
        }
        s.append("</div><div class=\"mk\">").append(esc(L.madeWith)).append("</div></div></footer>")
        // floating buttons, viewer, global search panel
        s.append("<div class=\"fab\"><button class=\"bk h\" id=\"bk\" type=\"button\" title=\"").append(esc(L.back))
            .append("\"><svg><use href=\"#ibk\"/></svg></button><button class=\"h\" id=\"up\" type=\"button\" title=\"")
            .append(esc(L.top)).append("\"><svg><use href=\"#iup\"/></svg></button></div>")
        s.append("<div class=\"lb\" id=\"lb\"><img alt=\"\"><button class=\"lp\" type=\"button\" title=\"").append(esc(L.previous))
            .append("\">&#8249;</button><button class=\"ln\" type=\"button\" title=\"").append(esc(L.next))
            .append("\">&#8250;</button><button class=\"lx\" type=\"button\" title=\"").append(esc(L.close))
            .append("\">&#215;</button><div class=\"lm\" id=\"lm\"></div></div>")
        if (pages > 1) {
            s.append("<div class=\"gs h\" id=\"gs\"><div><div class=\"gsh\"><span id=\"gst\"></span><button class=\"ib\" id=\"gsx\" type=\"button\" title=\"")
                .append(esc(L.close)).append("\">&#215;</button></div><div id=\"gsl\"></div></div></div>")
        }
        s.append("<script>var NG={p:").append(p).append(",n:").append(pages)
        if (pages > 1) s.append(",idx:").append(jsString(INDEX_FILE))
        s.append(",s:{searching:").append(jsString(L.searching))
            .append(",none:").append(jsString(L.noResults))
            .append(",count:").append(jsString(L.resultsCount))
            .append(",limited:").append(jsString(L.resultsLimited))
            .append(",unavailable:").append(jsString(L.noResults))
            .append(",original:").append(jsString(L.originalMissing))
            .append("}};</script><script>").append(cfg.js).append("</script>")
        // sender avatars used on this page, once each
        if (avatars.isNotEmpty()) {
            s.append("<style>")
            for (id in avatars) {
                val uri = src.avatar(id) ?: continue
                s.append(".").append(avatarClass(id)).append("{background-image:url(").append(uri).append(")}")
            }
            s.append("</style>")
        }
        s.append("</body></html>\n")
        w.write(s.toString())
    }

    private fun row(s: StringBuilder, k: String, vHtml: String) {
        s.append("<tr><td>").append(esc(k)).append("</td><td>").append(vHtml).append("</td></tr>")
    }

    // ---- search index ---------------------------------------------------------------------------

    private fun writeIndex(w: Writer, m: HMsg, page: Int) {
        val text = StringBuilder()
        if (m.service != null) text.append(m.service)
        else {
            text.append(m.text)
            mediaLabel(m.media)?.let { if (text.isNotEmpty()) text.append(" · "); text.append(it) }
        }
        val t = if (text.length > SNIPPET) text.substring(0, SNIPPET) + "…" else text.toString()
        w.write("[" + m.id + "," + page + "," + jsString(dates.short(m.date) + " " + dates.time(m.date)) + "," +
            jsString(m.senderName ?: m.forwardFrom ?: "") + "," + jsString(t) + "],\n")
    }

    private fun mediaLabel(media: HMedia?): String? = when (media) {
        null -> null
        is HMedia.Photo -> L.photo
        is HMedia.Video -> if (media.round) L.round else if (media.gif) L.gif else L.video
        is HMedia.Voice -> L.voice + (media.transcription?.let { " · $it" } ?: "")
        is HMedia.Audio -> listOfNotNull(media.performer, media.title).joinToString(" – ").ifEmpty { media.name }
        is HMedia.Document -> media.name
        is HMedia.Sticker -> media.emoji + " " + L.sticker
        is HMedia.Poll -> media.question + " · " + media.answers.joinToString(" · ") { it.text }
        is HMedia.Geo -> listOfNotNull(media.title, media.address).joinToString(" · ").ifEmpty { L.location }
        is HMedia.Contact -> media.name + (media.phone?.let { " $it" } ?: "")
        is HMedia.Dice -> media.emoji
        is HMedia.WebPage -> listOfNotNull(media.site, media.title).joinToString(" · ")
        is HMedia.Other -> media.label
    }

    // ---- one row: a message or an album ---------------------------------------------------------

    private fun kindClass(bit: Int) = when (bit) {
        HKind.MEDIA -> "km"
        HKind.VOICE -> "kv"
        HKind.FILE -> "kf"
        HKind.LINK -> "kl"
        HKind.EDITED -> "ke"
        else -> ""
    }

    private fun kindClasses(kinds: Int): String {
        val s = StringBuilder()
        for (bit in intArrayOf(HKind.MEDIA, HKind.VOICE, HKind.FILE, HKind.LINK, HKind.EDITED)) {
            if (kinds and bit != 0) s.append(' ').append(kindClass(bit))
        }
        return s.toString()
    }

    private fun avatarClass(id: Long) = if (id < 0) "un${-id}" else "u$id"

    private fun renderUnit(msgs: List<HMsg>, kinds: Int, first: Boolean, last: Boolean, avatars: MutableSet<Long>) {
        val m = msgs[0]
        if (m.service != null) {
            sb.append("<div class=\"r s\" id=\"m").append(m.id).append("\"><span><bdi>").append(esc(m.service))
                .append("</bdi><time title=\"").append(esc(dates.stamp(m.date))).append("\">").append(esc(dates.time(m.date)))
                .append("</time></span></div>")
            return
        }
        val album = msgs.size > 1
        // the caption, reply and meta of an album come from the message that carries them
        val main = if (album) msgs.firstOrNull { it.text.isNotEmpty() } ?: msgs[0] else m
        val lastMsg = msgs[msgs.size - 1]
        val out = m.out && !channel
        val bare = !album && main.text.isEmpty() && m.reply == null && m.forwardFrom == null &&
            (m.media is HMedia.Sticker || m.media is HMedia.Dice || (m.media is HMedia.Video && m.media.round))
        val mediaBubble = album || (m.media is HMedia.Photo || (m.media is HMedia.Video && !m.media.round))

        sb.append("<div class=\"r ").append(if (out) "out" else "in")
        if (first) sb.append(" g")
        if (last) sb.append(" t")
        sb.append(kindClasses(kinds)).append("\" id=\"m").append(m.id).append("\">")
        val showAvatar = groupChat && !out
        if (showAvatar) {
            if (last) {
                sb.append("<div class=\"av c").append(m.color)
                if (m.hasAvatar) {
                    sb.append(' ').append(avatarClass(m.senderId))
                    avatars.add(m.senderId)
                }
                sb.append("\" title=\"").append(esc(m.senderName)).append("\">")
                if (!m.hasAvatar) sb.append(esc(initials(m.senderName ?: "")))
                sb.append("</div>")
            } else {
                sb.append("<div class=\"av e\"></div>")
            }
        }
        sb.append("<div class=\"b")
        if (bare) sb.append(" x") else if (mediaBubble) sb.append(" m")
        sb.append("\">")
        if (groupChat && !out && first && !bare) {
            sb.append("<div class=\"nm c").append(m.color).append("\"><bdi>").append(esc(m.senderName)).append("</bdi>")
            m.viaBot?.let { sb.append("<small>").append(esc(L.via)).append(" @").append(esc(it)).append("</small>") }
            sb.append("</div>")
        } else if (m.viaBot != null && !bare) {
            sb.append("<div class=\"nm c").append(m.color).append("\"><small>").append(esc(L.via)).append(" @").append(esc(m.viaBot)).append("</small></div>")
        }
        m.forwardFrom?.let { f ->
            sb.append("<div class=\"fw\"")
            if (m.forwardDate != 0) sb.append(" title=\"").append(esc(dates.stamp(m.forwardDate))).append('"')
            sb.append("><svg><use href=\"#ifw\"/></svg><span>").append(esc(L.forwardedFrom)).append(" <b><bdi>").append(esc(f))
                .append("</bdi></b></span></div>")
        }
        (main.reply ?: m.reply)?.let { reply(it) }

        // a link preview goes under the text, like in the app
        val preview = if (!album) m.media as? HMedia.WebPage else null
        if (album) album(msgs) else if (preview == null) m.media?.let { media(it, m) }

        val text = main.text
        val metaOver = text.isEmpty() && (bare || mediaBubble)
        if (text.isNotEmpty()) {
            sb.append("<div class=\"tx\" dir=\"auto\">")
            ExportHtmlFormat.richText(sb, text, main.entities)
            if (preview == null) meta(lastMsg, main, false)
            sb.append("</div>")
        }
        if (preview != null) {
            media(preview, m)
            sb.append("<div class=\"tx\">")
            meta(lastMsg, main, false)
            sb.append("</div>")
        } else if (text.isNotEmpty()) {
            // meta already inside the text
        } else if (metaOver) {
            meta(lastMsg, main, true)
        } else {
            sb.append("<div class=\"tx\">")
            meta(lastMsg, main, false)
            sb.append("</div>")
        }
        val reactions = msgs.firstOrNull { it.reactions.isNotEmpty() }?.reactions
        if (reactions != null) {
            sb.append("<div class=\"rx\">")
            for (r in reactions) {
                sb.append("<span").append(if (r.mine) " class=\"me\"" else "").append('>').append(esc(r.emoji)).append(' ')
                    .append(ExportHtmlFormat.digits(ExportHtmlFormat.shortNumber(r.count), cfg.persianDigits)).append("</span>")
            }
            sb.append("</div>")
        }
        sb.append("</div></div>")
    }

    private fun reply(r: HReply) {
        val page = if (r.samePeer) pageOf(r.targetId) else null
        val name = r.name ?: if (page != null) L.replyTo else L.notInExport
        if (page == null) {
            sb.append("<div class=\"rp na\"><b class=\"c").append(r.color).append("\"><bdi>").append(esc(name)).append("</bdi></b>")
            if (r.name != null || r.snippet.isNotEmpty()) {
                sb.append("<span dir=\"auto\">").append(esc(r.snippet.ifEmpty { L.notInExport })).append("</span>")
            }
            sb.append("</div>")
            return
        }
        sb.append("<a class=\"rp\" href=\"")
        if (page != currentPage) sb.append(pageName(page))
        sb.append("#m").append(r.targetId).append("\"><b class=\"c").append(r.color).append("\"><bdi>").append(esc(name))
            .append("</bdi></b>")
        if (r.snippet.isNotEmpty()) sb.append("<span dir=\"auto\">").append(esc(r.snippet)).append("</span>")
        sb.append("</a>")
    }

    private fun meta(m: HMsg, textOwner: HMsg, overlay: Boolean) {
        sb.append("<span class=\"mt").append(if (overlay) " ov" else "").append("\">")
        if (m.pinned || textOwner.pinned) sb.append("<i title=\"").append(esc(L.pinned)).append("\"><svg><use href=\"#ipn\"/></svg></i>")
        val edit = if (textOwner.editDate != 0) textOwner.editDate else m.editDate
        if (edit != 0) {
            sb.append("<i class=\"ed\" title=\"").append(esc(dates.stamp(edit))).append("\">").append(esc(cfg.editedLabel)).append("</i>")
        }
        if (m.views > 0) {
            sb.append("<i title=\"").append(esc(L.views)).append(": ").append(num(m.views)).append("\"><svg><use href=\"#iey\"/></svg>")
                .append(ExportHtmlFormat.digits(ExportHtmlFormat.shortNumber(m.views), cfg.persianDigits)).append("</i>")
        }
        m.postAuthor?.takeIf { it.isNotEmpty() }?.let { sb.append("<i><bdi>").append(esc(it)).append("</bdi>,</i>") }
        sb.append("<time title=\"").append(esc(dates.stamp(m.date))).append("\">").append(esc(dates.time(m.date))).append("</time>")
        if (m.ticks > 0 && m.out && !channel) {
            sb.append("<svg class=\"ck\"><use href=\"#ick").append(m.ticks).append("\"/></svg>")
        }
        sb.append("</span>")
    }

    // ---- media ----------------------------------------------------------------------------------

    private fun href(path: String) = esc(path.split('/').joinToString("/") { encodeSegment(it) })

    private fun encodeSegment(s: String): String {
        val out = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xff
            if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c == '-'.code || c == '_'.code ||
                c == '.'.code || c == '~'.code || c == '@'.code || c == '('.code || c == ')'.code
            ) out.append(c.toChar())
            else out.append('%').append(String.format(Locale.US, "%02X", c))
        }
        return out.toString()
    }

    private fun boxStyle(w: Int, h: Int): String {
        val ww = if (w > 0 && h > 0) w else 4
        val hh = if (w > 0 && h > 0) h else 3
        var dw = minOf(PHOTO_MAX_W.toDouble(), ww.toDouble() * PHOTO_MAX_H / hh)
        dw = maxOf(dw, 140.0)
        return "width:" + dw.toInt() + "px;aspect-ratio:" + ww + "/" + hh
    }

    private fun skipNote(label: String, f: HFile, extra: String? = null) {
        sb.append("<span class=\"nl\">").append(esc(label))
        extra?.let { sb.append(" · <bdi>").append(esc(it)).append("</bdi>") }
        ExportHtmlFormat.fileSize(f.size).takeIf { it.isNotEmpty() }?.let { sb.append(" · <bdi>").append(it).append("</bdi>") }
        f.skipReason?.let { sb.append(" · <bdi>").append(esc(it)).append("</bdi>") }
        sb.append("</span>")
    }

    private fun placeholder(ph: String?) {
        if (ph != null) sb.append("<i class=\"bl\" style=\"background-image:url(").append(ph).append(")\"></i>")
    }

    private fun photo(p: HMedia.Photo, id: Int?, inAlbum: Boolean) {
        val style = if (inAlbum) "" else boxStyle(p.w, p.h)
        val path = p.file.path
        if (path == null) {
            sb.append("<div class=\"ph na\"")
            if (id != null) sb.append(" id=\"m").append(id).append('"')
            sb.append(" style=\"").append(style).append("\">")
            placeholder(p.placeholder)
            skipNote(L.photo, p.file)
            sb.append("</div>")
            return
        }
        sb.append("<a class=\"ph").append(if (p.spoiler) " spm" else "").append("\" data-p href=\"").append(href(path)).append('"')
        if (id != null) sb.append(" id=\"m").append(id).append('"')
        sb.append(" style=\"").append(style).append("\">")
        placeholder(p.placeholder)
        sb.append("<img src=\"").append(href(p.thumbPath ?: path)).append("\" loading=\"lazy\" decoding=\"async\" alt=\"\"></a>")
    }

    private fun video(v: HMedia.Video, id: Int?, inAlbum: Boolean) {
        val path = v.file.path
        if (v.round) {
            if (path == null) {
                sb.append("<div class=\"rnd na\">")
                placeholder(v.placeholder)
                skipNote(L.round, v.file, ExportHtmlFormat.duration(v.duration))
                sb.append("</div>")
                return
            }
            sb.append("<a class=\"rnd\" href=\"").append(href(path)).append("\">")
            placeholder(v.placeholder)
            sb.append("<video class=\"tp\" playsinline preload=\"none\"")
            v.posterPath?.let { sb.append(" poster=\"").append(href(it)).append('"') }
            sb.append(" src=\"").append(href(path)).append("\"></video><span class=\"du\">").append(ExportHtmlFormat.duration(v.duration))
                .append("</span></a>")
            return
        }
        val style = if (inAlbum) "" else boxStyle(v.w, v.h)
        if (path == null) {
            sb.append("<div class=\"ph na\"")
            if (id != null) sb.append(" id=\"m").append(id).append('"')
            sb.append(" style=\"").append(style).append("\">")
            placeholder(v.placeholder)
            skipNote(if (v.gif) L.gif else L.video, v.file, if (v.gif) null else ExportHtmlFormat.duration(v.duration))
            sb.append("</div>")
            return
        }
        if (v.gif) {
            sb.append("<a class=\"ph gf").append(if (v.spoiler) " spm" else "").append("\" href=\"").append(href(path)).append('"')
            if (id != null) sb.append(" id=\"m").append(id).append('"')
            sb.append(" style=\"").append(style).append("\">")
            placeholder(v.placeholder)
            sb.append("<video class=\"ap\" muted loop playsinline preload=\"none\"")
            v.posterPath?.let { sb.append(" poster=\"").append(href(it)).append('"') }
            sb.append(" src=\"").append(href(path)).append("\"></video><span class=\"du\">GIF</span></a>")
            return
        }
        sb.append("<div class=\"ph vd").append(if (v.spoiler) " spm" else "").append('"')
        if (id != null) sb.append(" id=\"m").append(id).append('"')
        sb.append(" style=\"").append(style).append("\">")
        placeholder(v.placeholder)
        sb.append("<video controls playsinline preload=\"none\"")
        v.posterPath?.let { sb.append(" poster=\"").append(href(it)).append('"') }
        sb.append(" src=\"").append(href(path)).append("\"></video><span class=\"du\">").append(ExportHtmlFormat.duration(v.duration))
            .append("</span></div>")
    }

    private fun album(msgs: List<HMsg>) {
        val visual = msgs.filter { it.media is HMedia.Photo || (it.media is HMedia.Video && !(it.media as HMedia.Video).round) }
        val others = msgs.filter { it !in visual }
        if (visual.isNotEmpty()) {
            val count = visual.size
            val cls = when {
                count == 1 -> "n1"
                count == 3 -> "n3"
                count >= 5 -> "n5"
                else -> "n2"
            }
            if (count == 1) {
                val m = visual[0]
                when (val media = m.media) {
                    is HMedia.Photo -> photo(media, if (m.id != msgs[0].id) m.id else null, false)
                    is HMedia.Video -> video(media, if (m.id != msgs[0].id) m.id else null, false)
                    else -> {}
                }
            } else {
                sb.append("<div class=\"al ").append(cls).append("\">")
                for (m in visual) {
                    val id = if (m.id != msgs[0].id) m.id else null
                    when (val media = m.media) {
                        is HMedia.Photo -> photo(media, id, true)
                        is HMedia.Video -> video(media, id, true)
                        else -> {}
                    }
                }
                sb.append("</div>")
            }
        }
        // file and music albums are stacked cards, each still reachable by id
        for (m in others) {
            if (m.id != msgs[0].id) sb.append("<span id=\"m").append(m.id).append("\"></span>")
            m.media?.let { media(it, m) }
        }
    }

    private fun media(media: HMedia, m: HMsg) {
        when (media) {
            is HMedia.Photo -> photo(media, null, false)
            is HMedia.Video -> video(media, null, false)
            is HMedia.Voice -> voice(media)
            is HMedia.Audio -> {
                val title = listOfNotNull(media.performer?.takeIf { it.isNotBlank() }, media.title?.takeIf { it.isNotBlank() })
                    .joinToString(" – ").ifEmpty { media.name }
                fileCard(media.file, title, "&#9835;", listOfNotNull(media.duration.takeIf { it > 0 }?.let { ExportHtmlFormat.duration(it) }))
                media.file.path?.let { sb.append("<audio class=\"ad\" controls preload=\"none\" src=\"").append(href(it)).append("\"></audio>") }
            }
            is HMedia.Document -> {
                val ext = media.name.substringAfterLast('.', "").take(4).uppercase(Locale.US)
                fileCard(media.file, media.name, esc(ext.ifEmpty { "FILE" }), emptyList())
            }
            is HMedia.Sticker -> sticker(media)
            is HMedia.Poll -> poll(media)
            is HMedia.Geo -> {
                val lat = String.format(Locale.US, "%.6f", media.lat)
                val lon = String.format(Locale.US, "%.6f", media.lon)
                sb.append("<a class=\"cd\" target=\"_blank\" rel=\"noopener\" href=\"https://www.openstreetmap.org/?mlat=").append(lat)
                    .append("&amp;mlon=").append(lon).append("#map=16/").append(lat).append('/').append(lon).append("\"><div class=\"ct\">&#128205; ")
                    .append(esc(media.title?.takeIf { it.isNotBlank() } ?: if (media.live) L.liveLocation else L.location)).append("</div>")
                media.address?.takeIf { it.isNotBlank() }?.let { sb.append("<div class=\"cs\" dir=\"auto\">").append(esc(it)).append("</div>") }
                sb.append("<div class=\"cs ltr\">").append(lat).append(", ").append(lon).append("</div></a>")
            }
            is HMedia.Contact -> {
                sb.append("<div class=\"cd\"><div class=\"ct\">&#128100; <bdi>").append(esc(media.name)).append("</bdi></div>")
                media.phone?.takeIf { it.isNotBlank() }?.let {
                    sb.append("<div class=\"cs ltr\"><a href=\"tel:").append(esc(it.filter { c -> c.isDigit() || c == '+' })).append("\">")
                        .append(esc(it)).append("</a></div>")
                }
                sb.append("<div class=\"cs\">").append(esc(L.contact)).append("</div></div>")
            }
            is HMedia.Dice -> sb.append("<div class=\"dice\">").append(esc(media.emoji)).append("<b>")
                .append(if (media.value > 0) ExportHtmlFormat.digits(media.value.toString(), cfg.persianDigits) else "").append("</b></div>")
            is HMedia.WebPage -> {
                if (media.site.isNullOrBlank() && media.title.isNullOrBlank() && media.description.isNullOrBlank()) return
                val url = ExportHtmlFormat.safeUrl(media.url, true)
                if (url != null) sb.append("<a class=\"prev\" target=\"_blank\" rel=\"noopener\" href=\"").append(esc(url)).append("\">")
                else sb.append("<div class=\"prev\">")
                media.site?.takeIf { it.isNotBlank() }?.let { sb.append("<b dir=\"auto\">").append(esc(it)).append("</b>") }
                media.title?.takeIf { it.isNotBlank() }?.let { sb.append("<div class=\"pt2\" dir=\"auto\">").append(esc(it)).append("</div>") }
                media.description?.takeIf { it.isNotBlank() }?.let {
                    sb.append("<div class=\"pd\" dir=\"auto\">").append(esc(if (it.length > 600) it.substring(0, 600) + "…" else it)).append("</div>")
                }
                sb.append(if (url != null) "</a>" else "</div>")
            }
            is HMedia.Other -> sb.append("<div class=\"cd\"><div class=\"cs\">").append(esc(media.label)).append("</div></div>")
        }
    }

    private fun fileCard(f: HFile, name: String, iconHtml: String, extra: List<String>) {
        val path = f.path
        if (path != null) sb.append("<a class=\"fc\" target=\"_blank\" href=\"").append(href(path)).append("\">")
        else sb.append("<div class=\"fc na\">")
        sb.append("<i class=\"fi\">").append(iconHtml).append("</i><div class=\"fm\"><div class=\"fn\" dir=\"auto\">").append(esc(name))
            .append("</div><div class=\"fs\">")
        val parts = ArrayList<String>(extra)
        ExportHtmlFormat.fileSize(f.size).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        f.skipReason?.let { parts.add(it) }
        sb.append(esc(parts.joinToString(" · "))).append("</div></div>")
        sb.append(if (path != null) "</a>" else "</div>")
    }

    private fun voice(v: HMedia.Voice) {
        val path = v.file.path
        sb.append("<div class=\"vc").append(if (path == null) " na" else "").append("\"><button class=\"pb\" type=\"button\" title=\"")
            .append(esc(L.play)).append('"').append(if (path == null) " disabled" else "").append("></button><div class=\"vm\"><div class=\"wv\">")
        val svg = waveSvg(v.waveform)
        sb.append(svg).append("<div class=\"wp\">").append(svg).append("</div></div><div class=\"vi\"><span class=\"vt\">")
            .append(ExportHtmlFormat.duration(v.duration)).append("</span>")
        ExportHtmlFormat.fileSize(v.file.size).takeIf { it.isNotEmpty() }?.let { sb.append(" · ").append(it) }
        v.file.skipReason?.let { sb.append(" · ").append(esc(it)) }
        sb.append("</div></div>")
        if (path != null) sb.append("<audio controls preload=\"none\" src=\"").append(href(path)).append("\"></audio>")
        sb.append("</div>")
        v.transcription?.takeIf { it.isNotBlank() }?.let {
            sb.append("<details class=\"tr\"><summary>").append(esc(L.transcription)).append("</summary><div dir=\"auto\">").append(esc(it))
                .append("</div></details>")
        }
    }

    private fun waveSvg(wave: IntArray?): String {
        val bars = if (wave != null && wave.isNotEmpty()) ExportHtmlFormat.resample(wave, WAVE_BARS) else IntArray(WAVE_BARS) { 4 }
        val s = StringBuilder("<svg viewBox=\"0 0 ").append(WAVE_BARS * 4).append(" 24\" preserveAspectRatio=\"none\"><path d=\"")
        for (i in bars.indices) {
            val h = 2 + bars[i].coerceIn(0, 31) * 20 / 31
            s.append('M').append(i * 4 + 1).append(' ').append(23 - h).append("h2v").append(h).append("h-2z")
        }
        s.append("\"/></svg>")
        return s.toString()
    }

    private fun sticker(st: HMedia.Sticker) {
        val path = st.file.path
        val w0 = if (st.w > 0) st.w else 512
        val h0 = if (st.h > 0) st.h else 512
        val scale = 160.0 / maxOf(w0, h0)
        val w = (w0 * scale).toInt()
        val h = (h0 * scale).toInt()
        when {
            path != null && st.video -> sb.append("<video class=\"stk ap\" muted loop playsinline preload=\"none\" width=\"").append(w)
                .append("\" height=\"").append(h).append("\" src=\"").append(href(path)).append("\" title=\"").append(esc(st.emoji))
                .append("\"></video>")
            path != null && !st.animated -> sb.append("<img class=\"stk\" loading=\"lazy\" width=\"").append(w).append("\" height=\"").append(h)
                .append("\" src=\"").append(href(path)).append("\" alt=\"").append(esc(st.emoji)).append("\">")
            else -> {
                // animated .tgs stickers need a Lottie player, the emoji stands in for them
                if (path != null) sb.append("<a class=\"stk em\" href=\"").append(href(path)).append("\" style=\"text-decoration:none;color:inherit\">")
                else sb.append("<div class=\"stk em\">")
                sb.append(esc(st.emoji.ifEmpty { "\uD83D\uDDBC" }))
                if (st.file.skipReason != null) sb.append("<small>").append(esc(L.sticker)).append(" · ").append(esc(st.file.skipReason)).append("</small>")
                sb.append(if (path != null) "</a>" else "</div>")
            }
        }
    }

    private fun poll(p: HMedia.Poll) {
        sb.append("<div class=\"cd\"><div class=\"ct\" dir=\"auto\">").append(esc(p.question)).append("</div><div class=\"cs\">")
            .append(esc(if (p.quiz) L.quiz else L.poll))
        if (p.closed) sb.append(" · ").append(esc(L.closedPoll))
        sb.append("</div>")
        val total = p.totalVoters
        for (a in p.answers) {
            val pct = if (total > 0) Math.round(a.voters * 100.0 / total).toInt() else 0
            sb.append("<div class=\"pa").append(if (a.correct) " ok" else "").append(if (a.chosen) " me" else "")
                .append("\"><div class=\"pt\"><span dir=\"auto\">").append(esc(a.text)).append("</span>")
            if (total > 0) sb.append("<b>").append(ExportHtmlFormat.digits(pct.toString(), cfg.persianDigits)).append("%</b>")
            sb.append("</div>")
            if (total > 0) sb.append("<div class=\"bar\"><i style=\"width:").append(pct).append("%\"></i></div>")
            sb.append("</div>")
        }
        if (total > 0) sb.append("<div class=\"cs\">").append(esc(fmt(L.votes, num(total)))).append("</div>")
        sb.append("</div>")
    }

    // ---- small helpers --------------------------------------------------------------------------

    private fun chatColor(): Int = ((cfg.title.hashCode() % 7) + 7) % 7

    private fun initials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val sb = StringBuilder()
        for (w in words) {
            var k = 0
            while (k < w.length) {
                val cp = w.codePointAt(k)
                if (Character.isLetterOrDigit(cp)) {
                    sb.appendCodePoint(Character.toUpperCase(cp))
                    break
                }
                k += Character.charCount(cp)
            }
            if (sb.codePointCount(0, sb.length) >= 2) break
        }
        if (sb.isEmpty() && name.isNotEmpty()) sb.appendCodePoint(name.codePointAt(0))
        return sb.toString()
    }

    private fun jsString(s: String): String {
        val out = StringBuilder(s.length + 2)
        out.append('"')
        for (i in s.indices) {
            val c = s[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c == '<' -> out.append("\\u003c")
                c == '>' -> out.append("\\u003e")
                c == '&' -> out.append("\\u0026")
                c.code < 0x20 || c == '\u2028' || c == '\u2029' -> out.append(String.format(Locale.US, "\\u%04x", c.code))
                else -> out.append(c)
            }
        }
        out.append('"')
        return out.toString()
    }
}

private const val SPRITE = "<svg width=\"0\" height=\"0\" style=\"position:absolute\" aria-hidden=\"true\">" +
    "<symbol id=\"ick1\" viewBox=\"0 0 18 12\"><path d=\"M3 6.5l3.2 3.2L13 2.6\" stroke-width=\"1.7\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/></symbol>" +
    "<symbol id=\"ick2\" viewBox=\"0 0 18 12\"><path d=\"M1 6.5l3.2 3.2L11 2.6M7 9.7l6.8-7.1\" stroke-width=\"1.7\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/></symbol>" +
    "<symbol id=\"iey\" viewBox=\"0 0 24 24\"><path d=\"M12 5c5 0 9 4.5 10 7-1 2.5-5 7-10 7S3 14.5 2 12c1-2.5 5-7 10-7zm0 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8z\"/></symbol>" +
    "<symbol id=\"ipn\" viewBox=\"0 0 24 24\"><path d=\"M15.5 3.5l5 5-2.3.8-3.6 3.6.6 4.6-1.6 1.6-3.7-3.7-5 5-1-1 5-5-3.7-3.7 1.6-1.6 4.6.6 3.6-3.6z\"/></symbol>" +
    "<symbol id=\"isr\" viewBox=\"0 0 24 24\"><path d=\"M10.5 3a7.5 7.5 0 0 1 5.96 12.06l4.24 4.24-1.4 1.4-4.24-4.24A7.5 7.5 0 1 1 10.5 3zm0 2a5.5 5.5 0 1 0 0 11 5.5 5.5 0 0 0 0-11z\"/></symbol>" +
    "<symbol id=\"imo\" viewBox=\"0 0 24 24\"><path d=\"M20 14.5A8.5 8.5 0 0 1 9.5 4a8.5 8.5 0 1 0 10.5 10.5z\"/></symbol>" +
    "<symbol id=\"isu\" viewBox=\"0 0 24 24\"><path d=\"M12 7a5 5 0 1 1 0 10 5 5 0 0 1 0-10zm-1-5h2v3h-2zm0 17h2v3h-2zM2 11h3v2H2zm17 0h3v2h-3zM4.2 5.6l1.4-1.4 2.1 2.1-1.4 1.4zm12.1 12.1 1.4-1.4 2.1 2.1-1.4 1.4zM4.2 18.4l2.1-2.1 1.4 1.4-2.1 2.1zM16.3 6.3l2.1-2.1 1.4 1.4-2.1 2.1z\"/></symbol>" +
    "<symbol id=\"iup\" viewBox=\"0 0 24 24\"><path d=\"M12 5l7 7-1.4 1.4L13 8.8V20h-2V8.8l-4.6 4.6L5 12z\"/></symbol>" +
    "<symbol id=\"ibk\" viewBox=\"0 0 24 24\"><path d=\"M12 19l-7-7 1.4-1.4 4.6 4.6V4h2v11.2l4.6-4.6L19 12z\"/></symbol>" +
    "<symbol id=\"ifw\" viewBox=\"0 0 24 24\"><path d=\"M14 5l7 7-7 7v-4.1c-5 0-8.5 1.6-11 5.1 1-5 4-10 11-11z\"/></symbol>" +
    "</svg>"
