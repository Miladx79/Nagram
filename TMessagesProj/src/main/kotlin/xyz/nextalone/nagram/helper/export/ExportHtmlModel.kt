package xyz.nextalone.nagram.helper.export

import java.util.Locale
import java.util.TimeZone

// Plain data handed from the Telegram side (ExportHtml) to the page writer (ExportHtmlWriter).
// Nothing in here touches Android or TLRPC, so the writer can be exercised on a plain JVM.

internal object HKind {
    const val MEDIA = 1        // photos, videos, gifs
    const val VOICE = 2        // voice and round video messages
    const val FILE = 4         // documents and music
    const val LINK = 8         // text links, url entities, link previews
    const val EDITED = 16
    const val SERVICE = 32
    const val STICKER = 64
}

internal enum class HChat { PRIVATE, GROUP, CHANNEL }

internal enum class HEntityType {
    BOLD, ITALIC, UNDERLINE, STRIKE, CODE, PRE, SPOILER, BLOCKQUOTE, BLOCKQUOTE_COLLAPSED,
    URL, TEXT_URL, EMAIL, PHONE, MENTION, MENTION_NAME, HASHTAG, CASHTAG, BOT_COMMAND, CUSTOM_EMOJI, BANK_CARD
}

internal class HEntity(val type: HEntityType, val offset: Int, val length: Int, val extra: String? = null)

internal class HReply(
    val targetId: Int,
    val name: String?,
    val color: Int,
    val snippet: String,
    // false for a reply into another chat; whether the id is inside this export the writer decides
    val samePeer: Boolean,
)

// a media file that went into the export (relative path inside the export folder) or the reason it did not
internal class HFile(val path: String?, val size: Long, val skipReason: String?)

internal sealed class HMedia {
    class Photo(
        val file: HFile,
        val thumbPath: String?,
        val w: Int,
        val h: Int,
        val placeholder: String?,
        val spoiler: Boolean,
    ) : HMedia()

    class Video(
        val file: HFile,
        val posterPath: String?,
        val placeholder: String?,
        val w: Int,
        val h: Int,
        val duration: Int,
        val round: Boolean,
        val gif: Boolean,
        val spoiler: Boolean,
    ) : HMedia()

    class Voice(val file: HFile, val duration: Int, val waveform: IntArray?, val transcription: String?) : HMedia()
    class Audio(val file: HFile, val title: String?, val performer: String?, val name: String, val duration: Int) : HMedia()
    class Document(val file: HFile, val name: String, val mime: String?) : HMedia()
    class Sticker(val file: HFile, val emoji: String, val animated: Boolean, val video: Boolean, val w: Int, val h: Int) : HMedia()
    class Poll(
        val question: String,
        val answers: List<PollAnswer>,
        val totalVoters: Int,
        val quiz: Boolean,
        val closed: Boolean,
        val multiple: Boolean,
    ) : HMedia()

    class PollAnswer(val text: String, val voters: Int, val chosen: Boolean, val correct: Boolean)
    class Geo(val lat: Double, val lon: Double, val title: String?, val address: String?, val live: Boolean) : HMedia()
    class Contact(val name: String, val phone: String?) : HMedia()
    class Dice(val emoji: String, val value: Int) : HMedia()
    class WebPage(val url: String?, val site: String?, val title: String?, val description: String?) : HMedia()
    class Other(val label: String) : HMedia()
}

internal class HMsg(
    val id: Int,
    val date: Int,
    // HKind bits and the album id, the same values scan() reported
    val kinds: Int,
    val group: Long,
    val out: Boolean,
    val senderId: Long,
    val senderName: String?,
    val color: Int,
    val hasAvatar: Boolean,
    val text: String,
    val entities: List<HEntity>,
    val media: HMedia?,
    val service: String? = null,
    val forwardFrom: String? = null,
    val forwardDate: Int = 0,
    val viaBot: String? = null,
    val postAuthor: String? = null,
    val reply: HReply? = null,
    val views: Int = 0,
    val forwards: Int = 0,
    val editDate: Int = 0,
    val pinned: Boolean = false,
    val reactions: List<HReaction> = emptyList(),
    // 0 = no ticks, 1 = sent, 2 = read
    val ticks: Int = 0,
)

internal class HReaction(val emoji: String, val count: Int, val mine: Boolean)

// cheap facts about one message for the writer's first pass (paging, counts); reused between calls
internal class HMeta {
    var id = 0
    var date = 0
    var group = 0L
    var kinds = 0
}

// Messages oldest first. scan() and read() each walk the whole export once; the writer calls scan()
// first and read() after it, and keeps at most one page of HMsg in memory.
internal interface HSource {
    // visit returns false to stop
    fun scan(visit: (HMeta) -> Boolean)
    fun read(visit: (HMsg) -> Boolean)
    // css background for a sender avatar, a data: uri or null for initials only
    fun avatar(senderId: Long): String?
    fun chatAvatar(): String?
}

internal class HLabels(
    val messages: String,          // "%1$s messages"
    val pageOf: String,            // "Page %1$s of %2$s"
    val search: String,
    val searchPlaceholder: String,
    val searchAll: String,
    val searching: String,
    val noResults: String,
    val resultsCount: String,      // "%1$s results"
    val resultsLimited: String,    // "Showing first %1$s results"
    val theme: String,
    val top: String,
    val back: String,
    val close: String,
    val previous: String,
    val next: String,
    val all: String,
    val filterMedia: String,
    val filterVoice: String,
    val filterFiles: String,
    val filterLinks: String,
    val filterEdited: String,
    val forwardedFrom: String,     // "Forwarded from"
    val via: String,               // "via"
    val edited: String,
    val pinned: String,
    val views: String,
    val notInExport: String,
    val replyTo: String,           // "Reply", shown when the replied text is not known any more
    val photo: String,
    val video: String,
    val gif: String,
    val voice: String,
    val round: String,
    val sticker: String,
    val file: String,
    val music: String,
    val poll: String,
    val quiz: String,
    val closedPoll: String,
    val votes: String,             // "%1$s votes"
    val location: String,
    val liveLocation: String,
    val contact: String,
    val transcription: String,
    val play: String,
    val originalMissing: String,
    val unsupported: String,
    val footerTitle: String,
    val footerChat: String,
    val footerMessages: String,
    val footerPeriod: String,
    val footerExported: String,
    val footerMedia: String,
    val footerMediaValue: String,  // "%1$s saved, %2$s not included"
    val footerPages: String,
    val footerTimes: String,       // "Times are in %1$s"
    val footerFont: String,
    val madeWith: String,
    val footerRange: String = "Range",
    val footerStatus: String = "Status",
)

internal class HConfig(
    val title: String,
    val chat: HChat,
    val locale: Locale,
    val rtl: Boolean,
    // Shamsi day separators and dates
    val persianCalendar: Boolean,
    // Persian digits in counters and other numbers of the page chrome
    val persianDigits: Boolean,
    // Persian digits inside dates
    val persianDateDigits: Boolean,
    // month names in Latin letters for the Shamsi calendar (Farvardin...)
    val latinMonths: Boolean,
    val timeZone: TimeZone,
    val exportedAt: Long,
    val css: String,
    val js: String,
    val fontFile: String?,
    val fontLicense: String?,
    val mediaSaved: Int,
    val mediaSkipped: Int,
    val editedLabel: String,
    val timeFormat: (Long) -> String,
    val pageSize: Int = 2000,
    // what part of the chat was asked for ("Last 5,000"), shown in the footer; null = whole chat
    val rangeLabel: String? = null,
    // set when the archive is incomplete (Stop and save, an error, low storage): footer status line
    val partialNote: String? = null,
)
