package xyz.nextalone.nagram.helper.export

import org.json.JSONObject
import org.telegram.messenger.MessagesController
import org.telegram.tgnet.TLRPC
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal object ExportJson {
    const val FILENAME_SUFFIX = ".nagram-chat.json"

    /**
     * Streams the export to [file] one message at a time (oldest first), so the size of the chat
     * does not matter. Same top-level shape as before, plus range / partial / message_count.
     */
    internal fun write(
        file: File,
        controller: MessagesController,
        dialogId: Long,
        title: String,
        rangeLabel: String,
        partial: Boolean,
        spool: ExportSpool,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        BufferedWriter(OutputStreamWriter(FileOutputStream(file), Charsets.UTF_8), 64 * 1024).use { out ->
            out.write("{\n")
            out.write("  \"nagram_export\": 1,\n")
            out.write("  \"type\": \"chat_export\",\n")
            out.write("  \"dialog_id\": $dialogId,\n")
            out.write("  \"title\": ${JSONObject.quote(title)},\n")
            val exportDate = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date())
            out.write("  \"export_date\": ${JSONObject.quote(exportDate)},\n")
            out.write("  \"range\": ${JSONObject.quote(rangeLabel)},\n")
            out.write("  \"partial\": $partial,\n")
            out.write("  \"message_count\": ${spool.count},\n")
            out.write("  \"messages\": [")
            var written = 0
            spool.forEachOldestFirst { m ->
                out.write(if (written == 0) "\n    " else ",\n    ")
                out.write(messageJson(controller, m).toString())
                written++
                if (written % 500 == 0) onProgress(written)
                !isCancelled()
            }
            out.write(if (written == 0) "]\n}\n" else "\n  ]\n}\n")
            onProgress(written)
        }
    }

    private fun messageJson(controller: MessagesController, m: TLRPC.Message): JSONObject {
        val o = JSONObject()
        o.put("id", m.id)
        o.put("date", m.date)
        m.from_id?.let {
            o.put("from_id", ExportPeers.peerId(it))
            o.put("from_name", ExportPeers.displayName(controller, it))
        }
        if (!m.message.isNullOrEmpty()) o.put("text", m.message)
        if (m.edit_date != 0) o.put("edit_date", m.edit_date)
        if (m.pinned) o.put("pinned", true)
        if (m.out) o.put("out", true)
        if (m.via_bot_id != 0L) o.put("via_bot_id", m.via_bot_id)
        if (m.views != 0) o.put("views", m.views)
        if (m.forwards != 0) o.put("forwards", m.forwards)
        m.reply_to?.let { o.put("reply_to_msg_id", it.reply_to_msg_id) }
        m.fwd_from?.let { f ->
            o.put("forwarded", true)
            f.from_id?.let {
                o.put("forwarded_from_id", ExportPeers.peerId(it))
                o.put("forwarded_from_name", ExportPeers.displayName(controller, it))
            }
            f.from_name?.takeIf { it.isNotEmpty() }?.let { o.put("forwarded_from_name", it) }
            f.post_author?.takeIf { it.isNotEmpty() }?.let { o.put("forwarded_post_author", it) }
        }
        mediaType(m.media)?.let { o.put("media", it) }
        m.action?.let { o.put("service_action", it.javaClass.simpleName.removePrefix("TL_")) }
        return o
    }

    private fun mediaType(media: TLRPC.MessageMedia?): String? = when (media) {
        null, is TLRPC.TL_messageMediaEmpty -> null
        is TLRPC.TL_messageMediaPhoto -> "photo"
        is TLRPC.TL_messageMediaDocument -> when {
            media.voice -> "voice"
            media.video -> if (media.round) "round" else "video"
            else -> "document"
        }
        is TLRPC.TL_messageMediaGeo -> "location"
        is TLRPC.TL_messageMediaVenue -> "location"
        is TLRPC.TL_messageMediaContact -> "contact"
        is TLRPC.TL_messageMediaPoll -> "poll"
        is TLRPC.TL_messageMediaDice -> "dice"
        is TLRPC.TL_messageMediaWebPage -> "webpage"
        is TLRPC.TL_messageMediaStory -> "story"
        is TLRPC.TL_messageMediaInvoice -> "invoice"
        else -> media.javaClass.simpleName.removePrefix("TL_messageMedia").lowercase(Locale.US)
    }
}
