package xyz.nextalone.nagram.helper

import org.telegram.tlgen.*

import android.os.SystemClock
import android.util.LruCache
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble

/**
 * A chat search by sender AND message type. messages.search can't take from_id together with a type filter
 * (the server answers INPUT_FILTER_INVALID), so this pages through whichever of the two server searches
 * (by sender, or by type) has fewer results and keeps the messages matching both, publishing them into
 * MediaDataController's search results as they are found.
 */
class ChatSearchMediaScan internal constructor(
    private val account: Int,
    @JvmField val guid: Int,
    private val query: String,
    @JvmField val dialogId: Long,
    private val mergeDialogId: Long,
    private val threadId: Long,
    private val sender: TLGen_InputPeer,
    private val senderId: Long,
    private val filter: TLGen_MessagesFilter,
    private val types: Set<ChatSearchFilterHelper.FilterItem>,
    private val reaction: ReactionsLayoutInBubble.VisibleReaction?,
    private val jumpToMessage: Boolean,
    private val cache: PageCache,
) {
    internal class PageCache {
        data class Key(val peerId: Long, val offsetId: Int, val filter: Class<out TLGen_MessagesFilter>?)

        // Sender-only pages use a null filter and can be reused across media selections.
        // Each page contains at most 100 raw messages; eviction only causes a refetch.
        val pages = LruCache<Key, TLGen_messages_Messages>(20)
        var nextRequestAt = 0L
    }

    var loading = true
        private set
    private var finished = false

    val hasMore: Boolean
        get() = !finished && !cancelled

    private val controller = MediaDataController.getInstance(account)
    private val connections = ConnectionsManager.getInstance(account)
    private var peerId = dialogId
    private var offsetId = 0
    private var filterBySender = false
    private var requestId = 0
    private var pending: Runnable? = null
    private var cancelled = false
    private var jumped = false
    private var nextMatchIndex = -1
    private var targetMatches = 20

    fun start() {
        controller.na_publishSearchScan(this, arrayListOf(), false)
        startPeer()
    }

    fun cancel() {
        cancelled = true
        loading = false
        pending?.let(AndroidUtilities::cancelRunOnUIThread)
        pending = null
        if (requestId != 0) {
            connections.cancelRequest(requestId, true)
            requestId = 0
        }
    }

    fun loadMore() {
        if (loading || !hasMore) return
        targetMatches = controller.getFoundMessageObjects().size + 20
        loading = true
        controller.na_publishSearchScan(this, arrayListOf(), false)
        schedule { send(filterBySender, ::acceptPage) }
    }

    fun navigate(direction: Int) {
        if (direction != 1 && direction != 2) return
        val index = controller.getSearchPosition() + if (direction == 1) 1 else -1
        if (index in controller.getFoundMessageObjects().indices) {
            nextMatchIndex = -1
            controller.jumpToSearchedMessage(guid, index)
        } else if (direction == 1 && hasMore) {
            nextMatchIndex = controller.getFoundMessageObjects().size
            loadMore()
        }
    }

    private fun schedule(delay: Long = 0, action: () -> Unit) {
        val runnable = Runnable {
            pending = null
            if (!cancelled) action()
        }
        pending = runnable
        AndroidUtilities.runOnUIThread(runnable, delay)
    }

    private fun startPeer() {
        offsetId = 0
        filterBySender = false
        if (peerId > 0) {
            // Sender search in private chats is handled locally.
            send(false, ::acceptPage)
            return
        }
        send(true) { bySender ->
            schedule {
                send(false) { byMedia ->
                    val senderCount = if (bySender is TLGen_messages_Messages_messages) bySender.messages.size else bySender.count
                    val mediaCount = if (byMedia is TLGen_messages_Messages_messages) byMedia.messages.size else byMedia.count
                    filterBySender = senderCount < mediaCount
                    if (filterBySender) {
                        acceptPage(bySender)
                    } else {
                        acceptPage(byMedia)
                    }
                }
            }
        }
    }

    private fun send(bySender: Boolean, onResult: (TLGen_messages_Messages) -> Unit) {
        val key = PageCache.Key(peerId, offsetId, if (bySender) null else filter.javaClass)
        val cached = cache.pages.get(key)
        if (cached != null) {
            schedule { onResult(cached) }
            return
        }
        val delay = cache.nextRequestAt - SystemClock.elapsedRealtime()
        if (delay > 0) {
            schedule(delay) { send(bySender, onResult) }
            return
        }
        val messagesController = MessagesController.getInstance(account)
        val req = TLMethod_messages_search().apply {
            peer = messagesController.getInputPeer(peerId)
            q = query
            limit = 100
            offset_id = offsetId
            filter = if (bySender) TLGen_MessagesFilter_inputMessagesFilterEmpty() else this@ChatSearchMediaScan.filter
            if (bySender) {
                from_id = sender
                flags = flags or 1
            }
            if (threadId != 0L) {
                if (peerId == UserConfig.getInstance(account).getClientUserId() || messagesController.isMonoForum(peerId)) {
                    saved_peer_id = messagesController.getInputPeer(threadId)
                    flags = flags or 4
                } else {
                    top_msg_id = threadId.toInt()
                    flags = flags or 2
                }
            }
            if (reaction != null) {
                saved_reaction.add(reaction.toTLReaction())
                flags = flags or 8
            }
        }
        if (req.peer == null) {
            loading = false
            finished = true
            controller.na_publishSearchScan(this, arrayListOf(), false)
            return
        }
        cache.nextRequestAt = SystemClock.elapsedRealtime() + 500
        requestId = connections.sendRequest(req, { response, error ->
            AndroidUtilities.runOnUIThread {
                if (cancelled) return@runOnUIThread
                requestId = 0
                cache.nextRequestAt = SystemClock.elapsedRealtime() + 500
                if (error != null || response !is TLGen_messages_Messages) {
                    val waitSeconds = parseFloodWaitSeconds(error?.text.orEmpty())
                    if (waitSeconds != null) {
                        val waitMillis = waitSeconds * 1000L
                        cache.nextRequestAt = SystemClock.elapsedRealtime() + waitMillis
                        schedule(waitMillis) {
                            send(bySender, onResult)
                        }
                    } else {
                        loading = false
                        finished = true
                        controller.na_publishSearchScan(this, arrayListOf(), false)
                    }
                    return@runOnUIThread
                }
                cache.pages.put(key, response)
                onResult(response)
            }
        }, ConnectionsManager.RequestFlagFailOnServerErrors)
    }

    private fun hasLink(message: TLRPC.Message, media: TLRPC.MessageMedia?): Boolean {
        if (media is TLRPC.TL_messageMediaWebPage) return true
        val entities = message.entities ?: return false
        for (entity in entities) {
            if (entity is TLRPC.TL_messageEntityUrl || entity is TLRPC.TL_messageEntityTextUrl) return true
        }
        return false
    }

    /** Nagram: the Links / Location / Mentions filters, which aren't a media type of the message. */
    private fun matchesExtraType(message: TLRPC.Message, media: TLRPC.MessageMedia?): Boolean {
        if (ChatSearchFilterHelper.FilterItem.MENTIONS in types && message.mentioned) return true
        if (ChatSearchFilterHelper.FilterItem.LINKS in types && hasLink(message, media)) return true
        if (ChatSearchFilterHelper.FilterItem.LOCATION in types &&
            (media is TLRPC.TL_messageMediaGeo || media is TLRPC.TL_messageMediaVenue || media is TLRPC.TL_messageMediaGeoLive)
        ) return true
        return false
    }

    private fun acceptPage(response: TLGen_messages_Messages) {
        val messages = response.messages
        if (messages.isEmpty()) {
            if (peerId == dialogId && mergeDialogId != 0L) {
                peerId = mergeDialogId
                schedule { startPeer() }
            } else {
                loading = false
                finished = true
            }
            controller.na_publishSearchScan(this, arrayListOf(), false)
            return
        }
        val nextOffset = messages.last().id
        if (offsetId != 0 && nextOffset >= offsetId) {
            loading = false
            finished = true
            controller.na_publishSearchScan(this, arrayListOf(), false)
            return
        }
        MessagesStorage.getInstance(account).putUsersAndChats(response.users, response.chats, true, true)
        MessagesController.getInstance(account).putUsers(response.users, false)
        MessagesController.getInstance(account).putChats(response.chats, false)
        val matches = ArrayList<MessageObject>()
        val trimmedQuery = query.trim()
        val highlightWords = !trimmedQuery.startsWith("#") && !trimmedQuery.startsWith("$")
        for (message in messages) {
            if (offsetId != 0 && message.id >= offsetId) continue
            if (message is TLRPC.TL_messageEmpty || message.action is TLGen_MessageAction_messageActionHistoryClear) continue
            if (message is TLRPC.TL_messageService) continue
            if (MessageObject.getFromChatId(message) != senderId) continue
            val media = MessageObject.getMedia(message)
            val obj: MessageObject
            if (matchesExtraType(message, media)) {
                obj = MessageObject(account, message, false, true)
            } else {
                if (media is TLRPC.TL_messageMediaWebPage) continue
                // Rich messages can contain photos or videos without ordinary media.
                if (message.rich_message == null && (media == null || media is TLRPC.TL_messageMediaEmpty)) continue
                obj = MessageObject(account, message, false, true)
                val type = when {
                    obj.isGif() -> ChatSearchFilterHelper.FilterItem.GIFS
                    obj.isRoundVideo() -> ChatSearchFilterHelper.FilterItem.ROUND
                    obj.isVoice() -> ChatSearchFilterHelper.FilterItem.VOICE
                    obj.isMusic() -> ChatSearchFilterHelper.FilterItem.MUSIC
                    obj.isVideo() -> ChatSearchFilterHelper.FilterItem.VIDEOS
                    obj.isPhoto() -> ChatSearchFilterHelper.FilterItem.PHOTOS
                    obj.isPoll() -> ChatSearchFilterHelper.FilterItem.POLL
                    obj.isDocument() -> ChatSearchFilterHelper.FilterItem.FILES
                    else -> null
                }
                if (type !in types) continue
            }
            if (obj.hasValidGroupId()) obj.isPrimaryGroupMessage = true
            obj.setQuery(query, highlightWords)
            matches.add(obj)
        }
        offsetId = nextOffset
        if (matches.isNotEmpty() && (peerId == UserConfig.getInstance(account).getClientUserId() || ChatSearchFilterHelper.isOnlyMatchesForGuid(guid))) {
            ChatSearchFilterHelper.loadRepliesForGuid(account, matches, peerId, threadId, {
                publishPage(matches)
            }, guid)
            return
        }
        publishPage(matches)
    }

    private fun publishPage(matches: ArrayList<MessageObject>) {
        if (cancelled) return
        val wasLoading = loading
        loading = controller.getFoundMessageObjects().size + matches.size < targetMatches
        val jump = jumpToMessage && !jumped && nextMatchIndex < 0 && matches.isNotEmpty()
        if (matches.isNotEmpty()) jumped = true
        if (matches.isNotEmpty() || loading != wasLoading) {
            controller.na_publishSearchScan(this, matches, jump)
        }
        if (nextMatchIndex in controller.getFoundMessageObjects().indices) {
            val index = nextMatchIndex
            nextMatchIndex = -1
            controller.jumpToSearchedMessage(guid, index)
        }
        if (loading) schedule { send(filterBySender, ::acceptPage) }
    }

    companion object {
        private fun parseFloodWaitSeconds(text: String): Int? {
            if (!text.startsWith("FLOOD_WAIT_") && !text.startsWith("FLOOD_PREMIUM_WAIT_")) return null
            return text.substringAfter("WAIT_").toIntOrNull()?.coerceAtLeast(1)
        }
    }
}
