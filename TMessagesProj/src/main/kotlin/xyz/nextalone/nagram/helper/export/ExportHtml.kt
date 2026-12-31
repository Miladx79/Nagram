package xyz.nextalone.nagram.helper.export

import org.telegram.tlgen.*

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Base64
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.AnimatedEmojiDrawable
import tw.nekomimi.nekogram.NekoConfig
import xyz.nextalone.nagram.NaConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.TimeZone

// Messages of one export, oldest first. forEach may be called more than once; visit returns false to stop.
internal fun interface ExportMessageFeed {
    fun forEach(visit: (TLRPC.Message) -> Boolean)
}

// HTML export: turns the collected TLRPC messages into the plain model of ExportHtmlModel and lets
// ExportHtmlWriter stream the pages. Runs on a background thread after the media files were copied.
internal object ExportHtml {
    private const val ASSETS = "nagram_export"
    private const val FONT = "Vazirmatn-NL.woff2"
    private const val FONT_LICENSE = "OFL-Vazirmatn.txt"

    // Writes messages.html (and messages2.html... for long chats) into folder and returns messages.html.
    // feed walks the messages oldest first and is walked twice; by default it is session.collected
    // sorted by id (the order the app shows), a pipeline that spools a huge chat to disk can pass its own.
    internal fun write(
        session: ExportSession,
        controller: MessagesController,
        title: String,
        items: List<ExportItem>,
        folder: File,
        feed: ExportMessageFeed = collectedFeed(session),
        progress: ((Int, Int) -> Unit)? = null,
    ): File {
        val byItem = HashMap<Int, ExportItem>(items.size * 4 / 3 + 16)
        for (item in items) byItem[item.message.id] = item
        val labels = labels()
        val source = Source(session, controller, feed, byItem, folder, labels)

        val fontPath = "assets/$FONT"
        val licensePath = "assets/$FONT_LICENSE"
        val fontOk = copyAsset(FONT, File(folder, fontPath)) && copyAsset(FONT_LICENSE, File(folder, licensePath))

        val locale = LocaleController.getInstance().currentLocale ?: Locale.getDefault()
        val persianUi = locale.language == "fa"
        val latin = NekoConfig.displayPersianCalendarByLatin.Bool()
        val persianCalendar = LocaleController.usePersianCalendar || persianUi
        val timeFormat = LocaleController.getInstance().getFormatterDay()
        val edited = NaConfig.customEditedMessage.String().takeIf { it.isNotBlank() } ?: labels.edited
        val cfg = HConfig(
            title = title,
            chat = source.chatKind,
            locale = locale,
            rtl = LocaleController.isRTL,
            persianCalendar = persianCalendar,
            persianDigits = persianUi && !latin,
            persianDateDigits = persianCalendar && !latin,
            latinMonths = latin,
            timeZone = TimeZone.getDefault(),
            exportedAt = System.currentTimeMillis(),
            css = readAsset("export.css"),
            js = readAsset("export.js"),
            fontFile = if (fontOk) fontPath else null,
            fontLicense = if (fontOk) licensePath else null,
            mediaSaved = items.count { it.file != null },
            mediaSkipped = items.count { it.file == null },
            editedLabel = edited,
            timeFormat = { ms -> timeFormat.format(ms) },
            rangeLabel = session.rangeLabel.takeIf { session.options.rangeKind != ExportRangeKind.ALL },
            partialNote = if (session.partial) {
                s(R.string.ChatExportHtmlPartial) + (session.note?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
            } else null,
        )
        return ExportHtmlWriter(cfg, labels, source, folder).write(progress)
    }

    private fun collectedFeed(session: ExportSession): ExportMessageFeed {
        val sorted = session.collected.filter { it !is TLRPC.TL_messageEmpty }.sortedBy { it.id }
        return ExportMessageFeed { visit ->
            for (m in sorted) if (!visit(m)) break
        }
    }

    private fun readAsset(name: String): String = try {
        ApplicationLoader.applicationContext.assets.open("$ASSETS/$name").use { it.readBytes().toString(Charsets.UTF_8) }
    } catch (e: Exception) {
        FileLog.e("ChatExportHelper: asset $name: ${e.message}")
        ""
    }

    private fun copyAsset(name: String, dst: File): Boolean = try {
        dst.parentFile?.mkdirs()
        ApplicationLoader.applicationContext.assets.open("$ASSETS/$name").use { input ->
            FileOutputStream(dst).use { input.copyTo(it) }
        }
        true
    } catch (e: Exception) {
        FileLog.e("ChatExportHelper: asset $name: ${e.message}")
        false
    }

    private fun s(id: Int): String = LocaleController.getString(id)

    private fun labels() = HLabels(
        messages = s(R.string.ChatExportHtmlMessages),
        pageOf = s(R.string.ChatExportHtmlPageOf),
        search = s(R.string.ChatExportHtmlSearch),
        searchPlaceholder = s(R.string.ChatExportHtmlSearchHint),
        searchAll = s(R.string.ChatExportHtmlSearchAll),
        searching = s(R.string.ChatExportHtmlSearching),
        noResults = s(R.string.ChatExportHtmlNoResults),
        resultsCount = s(R.string.ChatExportHtmlResults),
        resultsLimited = s(R.string.ChatExportHtmlResultsLimited),
        theme = s(R.string.ChatExportHtmlTheme),
        top = s(R.string.ChatExportHtmlTop),
        back = s(R.string.ChatExportHtmlBack),
        close = s(R.string.ChatExportHtmlClose),
        previous = s(R.string.ChatExportHtmlPrevious),
        next = s(R.string.ChatExportHtmlNext),
        all = s(R.string.ChatExportHtmlAll),
        filterMedia = s(R.string.ChatExportHtmlFilterMedia),
        filterVoice = s(R.string.ChatExportHtmlFilterVoice),
        filterFiles = s(R.string.ChatExportHtmlFilterFiles),
        filterLinks = s(R.string.ChatExportHtmlFilterLinks),
        filterEdited = s(R.string.ChatExportHtmlFilterEdited),
        forwardedFrom = s(R.string.ChatExportHtmlForwardedFrom),
        via = s(R.string.ChatExportHtmlVia),
        edited = s(R.string.ChatExportHtmlEdited),
        pinned = s(R.string.ChatExportHtmlPinned),
        views = s(R.string.ChatExportHtmlViews),
        notInExport = s(R.string.ChatExportHtmlNotInExport),
        replyTo = s(R.string.ChatExportHtmlReply),
        photo = s(R.string.ChatExportHtmlPhoto),
        video = s(R.string.ChatExportHtmlVideo),
        gif = s(R.string.ChatExportHtmlGif),
        voice = s(R.string.ChatExportHtmlVoice),
        round = s(R.string.ChatExportHtmlRound),
        sticker = s(R.string.ChatExportHtmlSticker),
        file = s(R.string.ChatExportHtmlFile),
        music = s(R.string.ChatExportHtmlMusic),
        poll = s(R.string.ChatExportHtmlPoll),
        quiz = s(R.string.ChatExportHtmlQuiz),
        closedPoll = s(R.string.ChatExportHtmlPollClosed),
        votes = s(R.string.ChatExportHtmlVotes),
        location = s(R.string.ChatExportHtmlLocation),
        liveLocation = s(R.string.ChatExportHtmlLiveLocation),
        contact = s(R.string.ChatExportHtmlContact),
        transcription = s(R.string.ChatExportHtmlTranscription),
        play = s(R.string.ChatExportHtmlPlay),
        originalMissing = s(R.string.ChatExportHtmlOriginalMissing),
        unsupported = s(R.string.ChatExportHtmlUnsupported),
        footerTitle = s(R.string.ChatExportHtmlAbout),
        footerChat = s(R.string.ChatExportHtmlChat),
        footerMessages = s(R.string.ChatExportHtmlMessagesCount),
        footerPeriod = s(R.string.ChatExportHtmlPeriod),
        footerExported = s(R.string.ChatExportHtmlExportedOn),
        footerMedia = s(R.string.ChatExportHtmlMediaFiles),
        footerMediaValue = s(R.string.ChatExportHtmlMediaValue),
        footerPages = s(R.string.ChatExportHtmlPages),
        footerTimes = s(R.string.ChatExportHtmlTimes),
        footerFont = s(R.string.ChatExportHtmlFont),
        madeWith = s(R.string.ChatExportHtmlMadeWith),
        footerRange = s(R.string.ChatExportHtmlRange),
        footerStatus = s(R.string.ChatExportHtmlStatus),
    )

    // what a message shows, decided once per message so the page index and the rendering agree
    private enum class Visual { NONE, PHOTO, VIDEO, GIF, ROUND, VOICE, MUSIC, DOC, STICKER, WEBPAGE, POLL, GEO, CONTACT, DICE, OTHER }

    private class Peer(val name: String, val color: Int, val photoSmall: TLRPC.FileLocation?, val stripped: ByteArray?)

    private const val REPLY_MEMORY = 50_000

    // what a reply needs to know about the message it points at
    private class Target(val name: String, val color: Int, val snippet: String)

    private class Source(
        session: ExportSession,
        private val controller: MessagesController,
        private val feed: ExportMessageFeed,
        private val items: Map<Int, ExportItem>,
        private val folder: File,
        private val L: HLabels,
    ) : HSource {
        private val account = session.account
        private val dialogId = session.dialogId
        private val loader = FileLoader.getInstance(account)
        private val selfId = UserConfig.getInstance(account).clientUserId
        // the last messages seen, for reply previews; replies almost always point at recent messages
        private val targets = object : LinkedHashMap<Int, Target>(1024, 0.75f, false) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Target>?): Boolean = size > REPLY_MEMORY
        }
        private val peers = HashMap<Long, Peer>()
        private val avatars = HashMap<Long, String?>()
        private val readOutboxMax: Int = try {
            controller.dialogs_dict.get(dialogId)?.read_outbox_max_id ?: 0
        } catch (e: Throwable) {
            0
        }
        private val notSelected = s(R.string.ChatExportHtmlSkipNotSelected)
        private val tooBig = s(R.string.ChatExportHtmlSkipTooBig)
        private val failed = s(R.string.ChatExportHtmlSkipFailed)
        private val stopped = s(R.string.ChatExportHtmlSkipStopped)

        val chatKind: HChat = when {
            dialogId > 0 -> HChat.PRIVATE
            ChatObject.isChannelAndNotMegaGroup(controller.getChat(-dialogId)) -> HChat.CHANNEL
            else -> HChat.GROUP
        }

        override fun scan(visit: (HMeta) -> Boolean) {
            val meta = HMeta()
            feed.forEach { m ->
                if (m is TLRPC.TL_messageEmpty) return@forEach true
                meta.id = m.id
                meta.date = m.date
                meta.group = if (isService(m)) 0L else m.grouped_id
                meta.kinds = kindsOf(m, visualOf(m))
                visit(meta)
            }
        }

        override fun read(visit: (HMsg) -> Boolean) {
            feed.forEach { m ->
                if (m is TLRPC.TL_messageEmpty) return@forEach true
                val h = convert(m)
                targets[m.id] = Target(h.senderName ?: "", h.color, oneLine(h.service ?: snippetOf(m)))
                visit(h)
            }
        }

        private fun kindsOf(m: TLRPC.Message, v: Visual): Int {
            var k = 0
            if (isService(m)) k = k or HKind.SERVICE
            k = k or when (v) {
                Visual.PHOTO, Visual.VIDEO, Visual.GIF -> HKind.MEDIA
                Visual.VOICE, Visual.ROUND -> HKind.VOICE
                Visual.MUSIC, Visual.DOC -> HKind.FILE
                Visual.STICKER -> HKind.STICKER
                Visual.WEBPAGE -> HKind.LINK
                else -> 0
            }
            if (m.entities?.any { it is TLRPC.TL_messageEntityUrl || it is TLRPC.TL_messageEntityTextUrl } == true) k = k or HKind.LINK
            if (m.edit_date != 0 && !m.edit_hide) k = k or HKind.EDITED
            return k
        }

        private fun isService(m: TLRPC.Message) = m.action != null || m is TLRPC.TL_messageService

        private fun peerKey(p: TLGen_Peer?): Long = when (p) {
            is TLGen_Peer_peerUser -> p.user_id
            is TLGen_Peer_peerChat -> -p.chat_id
            is TLGen_Peer_peerChannel -> -p.channel_id
            else -> 0L
        }

        private fun senderKey(m: TLRPC.Message): Long {
            m.from_id?.let { val k = peerKey(it); if (k != 0L) return k }
            if (dialogId > 0) return if (m.out) selfId else dialogId
            return dialogId
        }

        private fun peer(key: Long): Peer = peers.getOrPut(key) {
            if (key > 0) {
                val user = controller.getUser(key)
                val name = if (user != null && !UserObject.isDeleted(user)) UserObject.getUserName(user) else s(R.string.HiddenName)
                Peer(name, colorIndex(if (user != null) UserObject.getColorId(user) else (key % 7).toInt()), user?.photo?.photo_small, user?.photo?.stripped_thumb)
            } else {
                val chat = controller.getChat(-key)
                Peer(chat?.title ?: "ID ${-key}", colorIndex(if (chat != null) ChatObject.getColorId(chat) else (-key % 7).toInt()),
                    chat?.photo?.photo_small, chat?.photo?.stripped_thumb)
            }
        }

        // peer colors 7+ are the striped variants of the seven base colors
        private fun colorIndex(colorId: Int) = ((colorId % 7) + 7) % 7

        override fun avatar(senderId: Long): String? {
            if (avatars.containsKey(senderId)) return avatars[senderId]
            if (avatars.size > 4000) return null
            val p = peer(senderId)
            var uri: String? = null
            p.photoSmall?.let { loc ->
                try {
                    val f = loader.getPathToAttach(loc, true)
                    if (f != null && f.exists() && f.length() > 0) uri = fileDataUri(f, 96, 80)
                } catch (e: Throwable) {
                    FileLog.e(e)
                }
            }
            if (uri == null) uri = strippedDataUri(p.stripped)
            avatars[senderId] = uri
            return uri
        }

        override fun chatAvatar(): String? = avatar(dialogId)

        // ---- messages -------------------------------------------------------------------------

        private fun convert(m: TLRPC.Message): HMsg {
            val key = senderKey(m)
            val peer = peer(key)
            val visual = visualOf(m)
            val kinds = kindsOf(m, visual)
            if (isService(m)) {
                return HMsg(m.id, m.date, kinds, 0L, m.out, key, peer.name, peer.color, false, "", emptyList(), null, service = serviceText(m))
            }
            val showsAvatar = chatKind == HChat.GROUP && !m.out
            return HMsg(
                id = m.id,
                date = m.date,
                kinds = kinds,
                group = m.grouped_id,
                out = m.out,
                senderId = key,
                senderName = peer.name,
                color = peer.color,
                hasAvatar = showsAvatar && avatar(key) != null,
                text = m.message ?: "",
                entities = entities(m.entities),
                media = media(m, visual),
                forwardFrom = m.fwd_from?.let { forwardName(it) },
                forwardDate = m.fwd_from?.date ?: 0,
                viaBot = viaBot(m),
                postAuthor = m.post_author?.takeIf { it.isNotBlank() && m.fwd_from == null },
                reply = reply(m),
                views = m.views,
                forwards = m.forwards,
                editDate = if (m.edit_date != 0 && !m.edit_hide) m.edit_date else 0,
                pinned = m.pinned,
                reactions = reactions(m),
                ticks = if (m.out && dialogId != selfId) (if (readOutboxMax > 0 && m.id <= readOutboxMax) 2 else 1) else 0,
            )
        }

        private fun serviceText(m: TLRPC.Message): String {
            val text = try {
                MessageObject(account, m, false, false).messageText?.toString()
            } catch (e: Throwable) {
                FileLog.e(e)
                null
            }
            if (!text.isNullOrBlank()) return text
            val action = m.action?.javaClass?.simpleName?.removePrefix("TL_messageAction") ?: return ""
            return action.replace(Regex("([a-z])([A-Z])"), "$1 $2")
        }

        private fun forwardName(f: TLGen_MessageFwdHeader): String? {
            val base = f.from_name?.takeIf { it.isNotBlank() }
                ?: f.from_id?.let { peer(peerKey(it)).name }
                ?: f.saved_from_name?.takeIf { it.isNotBlank() }
            val author = f.post_author?.takeIf { it.isNotBlank() }
            return when {
                base != null && author != null && author != base -> "$base ($author)"
                base != null -> base
                else -> author
            }
        }

        private fun viaBot(m: TLRPC.Message): String? {
            if (m.via_bot_id != 0L) {
                controller.getUser(m.via_bot_id)?.let { u -> UserObject.getPublicUsername(u)?.let { return it } }
            }
            return m.via_bot_name?.takeIf { it.isNotBlank() }
        }

        private fun reply(m: TLRPC.Message): HReply? {
            val r = m.reply_to ?: return null
            // inside forum topics every message points at the topic; that is not a reply
            if (r.forum_topic && r.reply_to_top_id == 0) return null
            if (r.reply_to_msg_id == 0 && r.reply_from == null && r.quote_text.isNullOrEmpty()) return null
            val samePeer = r.reply_to_peer_id == null || peerKey(r.reply_to_peer_id) == dialogId
            val target = if (samePeer && r.reply_to_msg_id != 0) targets[r.reply_to_msg_id] else null
            val name = target?.name
                ?: r.reply_from?.let { forwardName(it) }
                ?: r.reply_to_peer_id?.takeIf { !samePeer }?.let { peer(peerKey(it)).name }
            val snippet = when {
                r.quote && !r.quote_text.isNullOrEmpty() -> oneLine(r.quote_text)
                target != null -> target.snippet
                r.reply_media != null -> mediaWord(r.reply_media, null) ?: ""
                else -> ""
            }
            return HReply(r.reply_to_msg_id, name, target?.color ?: 5, snippet, samePeer && r.reply_to_msg_id != 0)
        }

        private fun oneLine(s: String): String {
            val t = s.replace('\n', ' ').trim()
            return if (t.length > 140) t.substring(0, 140) + "\u2026" else t
        }

        private fun snippetOf(m: TLRPC.Message): String {
            if (isService(m)) return serviceText(m)
            val word = m.media?.let { mediaWord(it, m) }
            val text = m.message ?: ""
            return when {
                text.isNotBlank() && word != null -> "$word, $text"
                text.isNotBlank() -> text
                else -> word ?: ""
            }
        }

        private fun mediaWord(media: TLRPC.MessageMedia, m: TLRPC.Message?): String? = when (visualOfMedia(media, m?.let { items[it.id] })) {
            Visual.PHOTO -> L.photo
            Visual.VIDEO -> L.video
            Visual.GIF -> L.gif
            Visual.ROUND -> L.round
            Visual.VOICE -> L.voice
            Visual.MUSIC -> L.music
            Visual.DOC -> FileLoader.getDocumentFileName(media.document)?.takeIf { it.isNotEmpty() } ?: L.file
            Visual.STICKER -> (stickerEmoji(media.document) + " " + L.sticker).trim()
            Visual.POLL -> (media as? TLRPC.TL_messageMediaPoll)?.poll?.question?.text ?: L.poll
            Visual.GEO -> L.location
            Visual.CONTACT -> L.contact
            Visual.DICE -> (media as? TLRPC.TL_messageMediaDice)?.emoticon
            Visual.WEBPAGE, Visual.NONE -> null
            Visual.OTHER -> null
        }

        private fun reactions(m: TLRPC.Message): List<HReaction> {
            val results = m.reactions?.results ?: return emptyList()
            if (results.isEmpty()) return emptyList()
            val out = ArrayList<HReaction>(results.size)
            for (rc in results) {
                if (rc == null || rc.count <= 0) continue
                val emoji = when (val r = rc.reaction) {
                    is TLRPC.TL_reactionEmoji -> r.emoticon ?: continue
                    is TLRPC.TL_reactionCustomEmoji -> customEmojiAlt(r.document_id)
                    is TLRPC.TL_reactionPaid -> "\u2B50"
                    else -> continue
                }
                out.add(HReaction(emoji, rc.count, rc.chosen || (rc.flags and 1) != 0))
            }
            return out
        }

        private fun customEmojiAlt(documentId: Long): String = try {
            AnimatedEmojiDrawable.findDocument(account, documentId)?.attributes
                ?.firstNotNullOfOrNull { (it as? TLRPC.TL_documentAttributeCustomEmoji)?.alt?.takeIf { a -> a.isNotEmpty() } }
                ?: "\u2728"
        } catch (e: Throwable) {
            "\u2728"
        }

        private fun entities(list: ArrayList<TLRPC.MessageEntity>?): List<HEntity> {
            if (list.isNullOrEmpty()) return emptyList()
            val out = ArrayList<HEntity>(list.size)
            for (e in list) {
                val type = when (e) {
                    is TLRPC.TL_messageEntityBold -> HEntityType.BOLD
                    is TLRPC.TL_messageEntityItalic -> HEntityType.ITALIC
                    is TLRPC.TL_messageEntityUnderline -> HEntityType.UNDERLINE
                    is TLRPC.TL_messageEntityStrike -> HEntityType.STRIKE
                    is TLRPC.TL_messageEntityCode -> HEntityType.CODE
                    is TLRPC.TL_messageEntityPre -> HEntityType.PRE
                    is TLRPC.TL_messageEntitySpoiler -> HEntityType.SPOILER
                    is TLRPC.TL_messageEntityBlockquote -> if (e.collapsed) HEntityType.BLOCKQUOTE_COLLAPSED else HEntityType.BLOCKQUOTE
                    is TLRPC.TL_messageEntityUrl -> HEntityType.URL
                    is TLRPC.TL_messageEntityTextUrl -> HEntityType.TEXT_URL
                    is TLRPC.TL_messageEntityEmail -> HEntityType.EMAIL
                    is TLRPC.TL_messageEntityPhone -> HEntityType.PHONE
                    is TLRPC.TL_messageEntityMention -> HEntityType.MENTION
                    is TLRPC.TL_messageEntityMentionName, is TLRPC.TL_inputMessageEntityMentionName -> HEntityType.MENTION_NAME
                    is TLRPC.TL_messageEntityHashtag -> HEntityType.HASHTAG
                    is TLRPC.TL_messageEntityCashtag -> HEntityType.CASHTAG
                    is TLRPC.TL_messageEntityBotCommand -> HEntityType.BOT_COMMAND
                    is TLRPC.TL_messageEntityCustomEmoji -> HEntityType.CUSTOM_EMOJI
                    is TLRPC.TL_messageEntityBankCard -> HEntityType.BANK_CARD
                    else -> null
                } ?: continue
                val extra = when (e) {
                    is TLRPC.TL_messageEntityTextUrl -> e.url
                    is TLRPC.TL_messageEntityPre -> e.language
                    else -> null
                }
                out.add(HEntity(type, e.offset, e.length, extra))
            }
            return out
        }

        // ---- media ----------------------------------------------------------------------------

        private fun visualOf(m: TLRPC.Message): Visual =
            if (isService(m)) Visual.NONE else m.media?.let { visualOfMedia(it, items[m.id]) } ?: Visual.NONE

        private fun visualOfMedia(media: TLRPC.MessageMedia, item: ExportItem?): Visual {
            if (media is TLRPC.TL_messageMediaEmpty) return Visual.NONE
            if (media is TLRPC.TL_messageMediaPhoto || item?.kind == ExportMediaKind.PHOTO) return if (media.photo != null) Visual.PHOTO else Visual.OTHER
            when (media) {
                is TLRPC.TL_messageMediaWebPage -> return if (media.webpage is TLGen_WebPage_webPage) Visual.WEBPAGE else Visual.NONE
                is TLRPC.TL_messageMediaPoll -> return Visual.POLL
                is TLRPC.TL_messageMediaGeo, is TLRPC.TL_messageMediaVenue, is TLRPC.TL_messageMediaGeoLive -> return Visual.GEO
                is TLRPC.TL_messageMediaContact -> return Visual.CONTACT
                is TLRPC.TL_messageMediaDice -> return Visual.DICE
                else -> {}
            }
            val doc = media.document ?: return Visual.OTHER
            if (media !is TLRPC.TL_messageMediaDocument) return Visual.OTHER
            return when {
                item?.kind == ExportMediaKind.STICKER || MessageObject.isStickerDocument(doc) ||
                    MessageObject.isAnimatedStickerDocument(doc, true) || MessageObject.isVideoStickerDocument(doc) -> Visual.STICKER
                item?.kind == ExportMediaKind.VOICE || media.voice || MessageObject.isVoiceDocument(doc) -> Visual.VOICE
                item?.kind == ExportMediaKind.ROUND || media.round || MessageObject.isRoundVideoDocument(doc) -> Visual.ROUND
                item?.kind == ExportMediaKind.GIF || MessageObject.isGifDocument(doc) -> Visual.GIF
                item?.kind == ExportMediaKind.VIDEO || media.video || MessageObject.isVideoDocument(doc) -> Visual.VIDEO
                MessageObject.isMusicDocument(doc) -> Visual.MUSIC
                else -> Visual.DOC
            }
        }

        private fun file(item: ExportItem?, size: Long): HFile = when {
            item == null -> HFile(null, size, notSelected)
            item.file != null -> HFile(item.entryName, size, null)
            item.overLimit -> HFile(null, size, tooBig)
            item.notDownloaded -> HFile(null, size, stopped)
            else -> HFile(null, size, failed)
        }

        private fun media(m: TLRPC.Message, visual: Visual): HMedia? {
            val media = m.media ?: return null
            val item = items[m.id]
            return when (visual) {
                Visual.NONE -> null
                Visual.PHOTO -> photo(media, item)
                Visual.VIDEO, Visual.GIF, Visual.ROUND -> video(media, item, visual)
                Visual.VOICE -> {
                    val doc = media.document
                    val audio = doc.attributes.firstOrNull { it is TLRPC.TL_documentAttributeAudio }
                    HMedia.Voice(file(item, doc.size), audio?.duration?.toInt() ?: 0, ExportHtmlFormat.decodeWaveform(audio?.waveform),
                        m.voiceTranscription?.takeIf { it.isNotBlank() })
                }
                Visual.MUSIC -> {
                    val doc = media.document
                    val audio = doc.attributes.firstOrNull { it is TLRPC.TL_documentAttributeAudio }
                    HMedia.Audio(file(item, doc.size), audio?.title, audio?.performer, docName(doc), audio?.duration?.toInt() ?: 0)
                }
                Visual.DOC -> HMedia.Document(file(item, media.document.size), docName(media.document), media.document.mime_type)
                Visual.STICKER -> {
                    val doc = media.document
                    var w = 0
                    var h = 0
                    for (a in doc.attributes) {
                        if ((a is TLRPC.TL_documentAttributeImageSize || a is TLRPC.TL_documentAttributeVideo) && a.w > 0) {
                            w = a.w
                            h = a.h
                        }
                    }
                    val mime = doc.mime_type ?: ""
                    HMedia.Sticker(file(item, doc.size), stickerEmoji(doc), mime == "application/x-tgsticker", mime == "video/webm", w, h)
                }
                Visual.WEBPAGE -> {
                    val wp = media.webpage
                    HMedia.WebPage(wp.url ?: wp.display_url, wp.site_name, wp.title, wp.description)
                }
                Visual.POLL -> poll(media as TLRPC.TL_messageMediaPoll)
                Visual.GEO -> {
                    val geo = media.geo
                    if (geo == null || geo is TLGen_GeoPoint_geoPointEmpty) HMedia.Other(L.location)
                    else HMedia.Geo(geo.lat, geo._long, media.title, media.address, media is TLRPC.TL_messageMediaGeoLive)
                }
                Visual.CONTACT -> HMedia.Contact(
                    listOfNotNull(media.first_name, media.last_name).joinToString(" ").trim().ifEmpty { L.contact },
                    media.phone_number,
                )
                Visual.DICE -> (media as TLRPC.TL_messageMediaDice).let { HMedia.Dice(it.emoticon ?: "\uD83C\uDFB2", it.value) }
                Visual.OTHER -> HMedia.Other(otherLabel(m))
            }
        }

        private fun otherLabel(m: TLRPC.Message): String {
            m.media?.game?.title?.takeIf { it.isNotBlank() }?.let { return "\uD83C\uDFAE $it" }
            m.media?.title?.takeIf { it.isNotBlank() && m.media is TLRPC.TL_messageMediaInvoice }?.let { return it }
            val text = try {
                // the app's own one-line summary ("Story", "Giveaway"...) for kinds the page cannot draw
                val mo = MessageObject(account, m, false, false)
                mo.messageText?.toString()?.takeIf { it.isNotBlank() && it != m.message }
            } catch (e: Throwable) {
                null
            }
            return text ?: L.unsupported
        }

        private fun docName(doc: TLRPC.Document): String =
            FileLoader.getDocumentFileName(doc)?.takeIf { it.isNotBlank() } ?: L.file

        private fun stickerEmoji(doc: TLRPC.Document?): String {
            if (doc == null) return ""
            for (a in doc.attributes) {
                if ((a is TLRPC.TL_documentAttributeSticker || a is TLRPC.TL_documentAttributeCustomEmoji) && !a.alt.isNullOrEmpty()) return a.alt
            }
            return ""
        }

        private fun poll(media: TLRPC.TL_messageMediaPoll): HMedia {
            val poll = media.poll ?: return HMedia.Other(L.poll)
            val voters = media.results?.results ?: emptyList<TLGen_PollAnswerVoters>()
            val answers = poll.answers.map { a ->
                val v = voters.firstOrNull { it.option != null && a.option != null && it.option.contentEquals(a.option) }
                HMedia.PollAnswer(a.text?.text ?: "", v?.voters ?: 0, v?.chosen ?: false, v?.correct ?: false)
            }
            return HMedia.Poll(poll.question?.text ?: "", answers, media.results?.total_voters ?: 0, poll.quiz, poll.closed, poll.multiple_choice)
        }

        private fun photo(media: TLRPC.MessageMedia, item: ExportItem?): HMedia {
            val photo = media.photo
            var best: TLRPC.PhotoSize? = null
            for (size in photo.sizes) {
                if (size is TLRPC.TL_photoStrippedSize || size is TLRPC.TL_photoPathSize) continue
                if (best == null || size.w.toLong() * size.h > best.w.toLong() * best.h) best = size
            }
            val download = photo.sizes.lastOrNull()
            val f = file(item, (download?.size ?: best?.size ?: 0).toLong())
            var thumb: String? = null
            if (f.path != null && maxOf(best?.w ?: 0, best?.h ?: 0) > 1280) {
                thumb = makeThumb(File(folder, f.path), f.path, 960)
            }
            return HMedia.Photo(f, thumb, best?.w ?: 0, best?.h ?: 0, placeholder(photo.sizes), media.spoiler)
        }

        private fun video(media: TLRPC.MessageMedia, item: ExportItem?, visual: Visual): HMedia {
            val doc = media.document
            var w = 0
            var h = 0
            var duration = 0
            for (a in doc.attributes) {
                if (a is TLRPC.TL_documentAttributeVideo) {
                    w = a.w
                    h = a.h
                    duration = a.duration.toInt()
                } else if (a is TLRPC.TL_documentAttributeImageSize && w == 0) {
                    w = a.w
                    h = a.h
                }
            }
            val f = file(item, doc.size)
            val poster = f.path?.let { poster(doc, it) }
            return HMedia.Video(f, poster, placeholder(doc.thumbs), w, h, duration, visual == Visual.ROUND, visual == Visual.GIF, media.spoiler)
        }

        // ---- images -------------------------------------------------------------------------------

        private fun thumbName(entry: String) = "thumbs/" + entry.substringAfterLast('/').substringBeforeLast('.') + ".jpg"

        private fun makeThumb(src: File, entry: String, maxSide: Int): String? {
            val name = thumbName(entry)
            return try {
                val bitmap = decodeScaled(src, maxSide) ?: return null
                val ok = saveJpeg(bitmap, File(folder, name), 82)
                bitmap.recycle()
                if (ok) name else null
            } catch (e: Throwable) {
                FileLog.e("ChatExportHelper: thumb $entry: ${e.message}")
                null
            }
        }

        // a still for the video: the thumbnail Telegram already has, else a frame of the exported file
        private fun poster(doc: TLRPC.Document, entry: String): String? {
            val name = thumbName(entry)
            try {
                var best: TLRPC.PhotoSize? = null
                for (t in doc.thumbs ?: emptyList<TLRPC.PhotoSize>()) {
                    if (t is TLRPC.TL_photoStrippedSize || t is TLRPC.TL_photoPathSize || t is TLRPC.TL_photoCachedSize) continue
                    if (best == null || t.w > best.w) best = t
                }
                best?.let { size ->
                    val cached = listOfNotNull(loader.getPathToAttach(size, true), loader.getPathToAttach(size, false))
                        .firstOrNull { it.exists() && it.length() > 0 }
                    if (cached != null) {
                        val bitmap = decodeScaled(cached, 640)
                        if (bitmap != null) {
                            val ok = saveJpeg(bitmap, File(folder, name), 80)
                            bitmap.recycle()
                            if (ok) return name
                        }
                    }
                }
                val video = File(folder, entry)
                if (!video.exists()) return null
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(video.absolutePath)
                    val frame = if (Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 640, 640)
                    } else {
                        retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { full -> scaleDown(full, 640) }
                    } ?: return null
                    val ok = saveJpeg(frame, File(folder, name), 80)
                    frame.recycle()
                    return if (ok) name else null
                } finally {
                    try {
                        retriever.release()
                    } catch (_: Throwable) {
                    }
                }
            } catch (e: Throwable) {
                FileLog.e("ChatExportHelper: poster $entry: ${e.message}")
                return null
            }
        }

        private fun placeholder(sizes: List<TLRPC.PhotoSize>?): String? {
            if (sizes == null) return null
            for (s in sizes) {
                if (s is TLRPC.TL_photoStrippedSize) return strippedDataUri(s.bytes)
            }
            for (s in sizes) {
                if (s is TLRPC.TL_photoCachedSize && s.bytes != null && s.bytes.size in 1..24 * 1024) {
                    return "data:image/jpeg;base64," + Base64.encodeToString(s.bytes, Base64.NO_WRAP)
                }
            }
            return null
        }

        private fun strippedDataUri(bytes: ByteArray?): String? {
            if (bytes == null || bytes.size < 3) return null
            return try {
                val bitmap = ImageLoader.getStrippedPhotoBitmap(bytes, null) ?: return null
                // a 1x1 bitmap is the shared fallback for undecodable data; it must not be recycled
                if (bitmap.width <= 1 || bitmap.height <= 1) return null
                val uri = dataUri(bitmap, 70)
                bitmap.recycle()
                uri
            } catch (e: Throwable) {
                null
            }
        }

        private fun fileDataUri(file: File, maxSide: Int, quality: Int): String? {
            val bitmap = decodeScaled(file, maxSide) ?: return null
            val uri = dataUri(bitmap, quality)
            bitmap.recycle()
            return uri
        }

        private fun dataUri(bitmap: Bitmap, quality: Int): String {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        private fun saveJpeg(bitmap: Bitmap, dst: File, quality: Int): Boolean {
            dst.parentFile?.mkdirs()
            FileOutputStream(dst).use { return bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        }

        private fun decodeScaled(file: File, maxSide: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            return scaleDown(bitmap, maxSide)
        }

        // returns the same bitmap when it already fits, else a scaled copy (the original is recycled)
        private fun scaleDown(bitmap: Bitmap, maxSide: Int): Bitmap {
            val side = maxOf(bitmap.width, bitmap.height)
            if (side <= maxSide) return bitmap
            val k = maxSide.toFloat() / side
            val scaled = Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * k).toInt()), maxOf(1, (bitmap.height * k).toInt()), true)
            if (scaled !== bitmap) bitmap.recycle()
            return scaled
        }
    }
}
