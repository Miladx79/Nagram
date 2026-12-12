package xyz.nextalone.nagram.helper.export

import xyz.nextalone.nagram.NaConfig
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BaseFragment
import java.io.File
import java.util.Calendar
import java.util.Locale

internal enum class ExportMediaKind { PHOTO, VIDEO, VOICE, ROUND, STICKER, GIF, DOCUMENT }

// which part of the history goes into the export
internal enum class ExportRangeKind { ALL, LAST, FIRST, DATES }

internal class ExportOptions {
    var html = NaConfig.chatExportHtml.Bool()
    var photo = hasBit(ExportMediaKind.PHOTO)
    var video = hasBit(ExportMediaKind.VIDEO)
    var voice = hasBit(ExportMediaKind.VOICE)
    var round = hasBit(ExportMediaKind.ROUND)
    var sticker = hasBit(ExportMediaKind.STICKER)
    var gif = hasBit(ExportMediaKind.GIF)
    var document = hasBit(ExportMediaKind.DOCUMENT)
    var sizeLimitMb = NaConfig.chatExportSizeLimit.Int()
    var serviceMessages = NaConfig.chatExportServiceMessages.Bool()

    // range is chosen per export and is not saved as a default
    var rangeKind = ExportRangeKind.ALL
    var rangeCount = 5_000

    // local midnight (unix seconds) of the first and of the last day, both inclusive
    var rangeFrom = 0
    var rangeTo = 0

    fun saveAsDefault() {
        NaConfig.chatExportHtml.setConfigBool(html)
        NaConfig.chatExportMedia.setConfigInt(
            ExportMediaKind.entries
                .filter { enabled(it) }
                .fold(0) { acc, kind -> acc or (1 shl kind.ordinal) }
        )
        NaConfig.chatExportSizeLimit.setConfigInt(sizeLimitMb)
        NaConfig.chatExportServiceMessages.setConfigBool(serviceMessages)
    }

    private fun hasBit(kind: ExportMediaKind): Boolean =
        NaConfig.chatExportMedia.Int() and (1 shl kind.ordinal) != 0

    fun enabled(kind: ExportMediaKind): Boolean = when (kind) {
        ExportMediaKind.PHOTO -> photo
        ExportMediaKind.VIDEO -> video
        ExportMediaKind.VOICE -> voice
        ExportMediaKind.ROUND -> round
        ExportMediaKind.STICKER -> sticker
        ExportMediaKind.GIF -> gif
        ExportMediaKind.DOCUMENT -> document
    }

    // first second after the last chosen day, DST-safe
    fun rangeToExclusive(): Int {
        val c = Calendar.getInstance()
        c.timeInMillis = rangeTo * 1000L
        c.add(Calendar.DAY_OF_MONTH, 1)
        return (c.timeInMillis / 1000L).toInt()
    }

    fun rangeLabel(): String = when (rangeKind) {
        ExportRangeKind.ALL -> LocaleController.getString(R.string.ChatExportRangeAllShort)
        ExportRangeKind.LAST -> LocaleController.formatString(R.string.ChatExportRangeLastN, ExportFormat.num(rangeCount.toLong()))
        ExportRangeKind.FIRST -> LocaleController.formatString(R.string.ChatExportRangeFirstN, ExportFormat.num(rangeCount.toLong()))
        ExportRangeKind.DATES -> ExportFormat.date(rangeFrom) + " – " + ExportFormat.date(rangeTo)
    }
}

internal class ExportItem(val message: TLRPC.Message, val kind: ExportMediaKind, var entryName: String) {
    var file: File? = null
    var overLimit = false
    var failed = false
    var requested = false
    var attachName: String? = null
    var localPath: String? = null

    // not downloaded because the export was stopped early with "Stop and save"
    var notDownloaded = false

    // 1-based position of the message in the final (oldest first) order
    var position = 0
    val done: Boolean get() = file != null || overLimit || failed || notDownloaded
}

/**
 * What the HTML writer gets. [collected] is only the default message feed (ExportJob streams the
 * spool instead and leaves it empty); [items] is the media of the whole export. [fragment] may be
 * null: the export runs in the background and can outlive the chat screen.
 */
internal class ExportSession(val fragment: BaseFragment?, val account: Int, val dialogId: Long) {
    val collected = ArrayList<TLRPC.Message>()
    var options = ExportOptions()
    var items: ArrayList<ExportItem>? = null
    var skipped = 0
    var rangeLabel = ""

    // stopped early with "Stop and save", or ended by an error after something was collected
    var partial = false

    // why it ended early (low storage, an error), if known
    var note: String? = null
}

internal enum class ExportPhase { PREPARING, COLLECTING, MEDIA, SAVING, DONE, FAILED, CANCELLED }

// immutable snapshot of a running export for the progress sheet and the notification
internal class ExportProgress(
    val account: Int,
    val dialogId: Long,
    val title: String,
    val html: Boolean,
    val rangeLabel: String,
    val phase: ExportPhase,
    val messages: Int,
    val estimate: Int,
    val mediaDone: Int,
    val mediaTotal: Int,
    val saveDone: Int,
    val saveTotal: Int,
    val floodWaitSeconds: Int,
    val stopping: Boolean,
) {
    // 0..1, or -1 when there is nothing to measure against yet
    fun fraction(): Float = when (phase) {
        ExportPhase.PREPARING -> -1f
        ExportPhase.COLLECTING -> if (estimate > 0) (messages.toFloat() / estimate).coerceIn(0f, 1f) else -1f
        ExportPhase.MEDIA -> if (mediaTotal > 0) mediaDone.toFloat() / mediaTotal else -1f
        ExportPhase.SAVING -> if (saveTotal > 0) saveDone.toFloat() / saveTotal else -1f
        else -> 1f
    }

    // a lot of work would be lost by Cancel, so it asks first
    fun worthKeeping(): Boolean = messages >= 1000 || mediaDone >= 20
}

internal class ExportResult(
    val account: Int,
    val dialogId: Long,
    val title: String,
    val folder: File,
    val mainFile: File,
    val mime: String,
    val messages: Int,
    val skipped: Int,
    val partial: Boolean,
    val note: String?,
)

internal object ExportFormat {
    fun num(n: Long): String {
        val locale = LocaleController.getInstance().currentLocale ?: Locale.getDefault()
        return String.format(locale, "%,d", n)
    }

    // the app's own date style, Shamsi when the Persian calendar is on
    fun date(unixSeconds: Int): String = LocaleController.formatDateChat(unixSeconds.toLong(), true)
}
