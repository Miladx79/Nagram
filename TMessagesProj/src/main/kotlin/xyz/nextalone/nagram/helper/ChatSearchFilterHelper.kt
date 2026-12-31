package xyz.nextalone.nagram.helper

import org.telegram.tlgen.*

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.R
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.ActionBarMenuSubItem
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * In-chat search filters: message types (several at once where the server has a filter for the combination),
 * combined with the "From:" sender, plus "Only results" which shows only the found messages in the chat list.
 *
 * The server rejects a type filter together with from_id (INPUT_FILTER_INVALID), so a sender + type search
 * runs as a [ChatSearchMediaScan] that pages through the cheaper of the two server searches and filters locally.
 *
 * Nagram: drives the existing search filter button of the chat search bar (it replaces its single-choice menu;
 * the Location and Mentions filters it had are kept, Links is added).
 */
class ChatSearchFilterHelper(
    private val fragment: ChatActivity,
    val button: ImageView,
) {
    init {
        registry.values.removeAll { it.get() == null }
        registry[fragment.getClassGuid()] = WeakReference(this)
        button.contentDescription = LocaleController.getString(R.string.ChatSearchFilter)
        button.setOnClickListener { showMenu(button) }
    }

    var onlyMatches: Boolean = false
        private set

    enum class FilterItem(val labelRes: Int) {
        GIFS(R.string.ChatSearchFilterGifs),
        MUSIC(R.string.ChatSearchFilterMusic),
        PHOTOS(R.string.ChatSearchFilterPhotos),
        FILES(R.string.ChatSearchFilterFiles),
        VIDEOS(R.string.ChatSearchFilterVideos),
        VOICE(R.string.ChatSearchFilterVoice),
        ROUND(R.string.ChatSearchFilterRound),
        POLL(R.string.ChatSearchFilterPoll),

        // Nagram: kept from the old filter menu / added
        LINKS(R.string.ChatSearchFilterLinks),
        LOCATION(R.string.ChatSearchFilterLocation),
        MENTIONS(R.string.ChatSearchFilterMentions),
    }

    private val selection: MutableSet<FilterItem> = mutableSetOf()
    private var replyGuid = 0
    private var pageCache: ChatSearchMediaScan.PageCache? = null
    private var cacheContext: SearchContext? = null

    private data class SearchContext(
        val query: String,
        val dialogId: Long,
        val mergeDialogId: Long,
        val threadId: Long,
        val senderId: Long,
        val reactionEmoji: String?,
        val reactionDocumentId: Long?,
        val reactionPaid: Boolean,
    )

    fun hasSelection(): Boolean = selection.isNotEmpty()

    fun reset() {
        cancelScan()
        if (onlyMatches) {
            onlyMatches = false
            applyOnlyMatches()
        }
        selection.clear()
        updateButtonState()
    }

    fun cancelScan() {
        clearCache()
        fragment.getMediaDataController().na_cancelSearchScan(fragment.getClassGuid())
    }

    private fun clearCache() {
        pageCache?.pages?.evictAll()
        pageCache = null
        cacheContext = null
    }

    fun invalidateCacheForEdits(messages: List<MessageObject>) {
        val senderId = cacheContext?.senderId ?: return
        if (messages.any { it.fromChatId == senderId }) clearCache()
    }

    fun invalidateCacheForDeletion(messageIds: List<Int>) {
        val senderId = cacheContext?.senderId ?: return
        val cache = pageCache ?: return
        for (page in cache.pages.snapshot().values) {
            if (page.messages.any { it.id in messageIds && MessageObject.getFromChatId(it) == senderId }) {
                clearCache()
                return
            }
        }
    }

    fun rerunSearch() {
        fragment.na_rerunSearchWithFilter()
    }

    private fun isSearchingByUser(): Boolean =
        fragment.searchingUserMessages != null || fragment.searchingChatMessages != null

    fun getFilter(): TLGen_MessagesFilter = if (isSearchingByUser()) {
        TLGen_MessagesFilter_inputMessagesFilterEmpty()
    } else selectedFilter()

    private fun selectedFilter(): TLGen_MessagesFilter = when (selection) {
        setOf(FilterItem.GIFS) -> TLGen_MessagesFilter_inputMessagesFilterGif()
        setOf(FilterItem.MUSIC) -> TLGen_MessagesFilter_inputMessagesFilterMusic()
        setOf(FilterItem.PHOTOS) -> TLGen_MessagesFilter_inputMessagesFilterPhotos()
        setOf(FilterItem.FILES) -> TLGen_MessagesFilter_inputMessagesFilterDocument()
        setOf(FilterItem.VIDEOS) -> TLGen_MessagesFilter_inputMessagesFilterVideo()
        setOf(FilterItem.VOICE) -> TLGen_MessagesFilter_inputMessagesFilterVoice()
        setOf(FilterItem.ROUND) -> TLGen_MessagesFilter_inputMessagesFilterRoundVideo()
        setOf(FilterItem.POLL) -> TLGen_MessagesFilter_inputMessagesFilterPoll()
        setOf(FilterItem.LINKS) -> TLGen_MessagesFilter_inputMessagesFilterUrl()
        setOf(FilterItem.LOCATION) -> TLGen_MessagesFilter_inputMessagesFilterGeo()
        setOf(FilterItem.MENTIONS) -> TLGen_MessagesFilter_inputMessagesFilterMyMentions()
        setOf(FilterItem.PHOTOS, FilterItem.VIDEOS) -> TLGen_MessagesFilter_inputMessagesFilterPhotoVideo()
        setOf(FilterItem.VOICE, FilterItem.ROUND) -> TLGen_MessagesFilter_inputMessagesFilterRoundVoice()
        else -> TLGen_MessagesFilter_inputMessagesFilterEmpty()
    }

    private fun toggle(item: FilterItem) {
        if (item in selection) {
            val candidate = selection - item
            if (candidate in VALID_COMBOS) {
                selection.remove(item)
            } else {
                selection.clear()
            }
        } else {
            val candidate = selection + item
            if (candidate in VALID_COMBOS) {
                selection.add(item)
            } else {
                selection.clear()
                selection.add(item)
            }
        }
    }

    /** Nagram: the button is tinted like an active control while a type filter or "Only results" is on. */
    fun updateButtonState() {
        val active = selection.isNotEmpty() || onlyMatches
        button.colorFilter = android.graphics.PorterDuffColorFilter(
            fragment.getThemedColor(if (active) Theme.key_chat_searchPanelText else Theme.key_chat_searchPanelIcons),
            android.graphics.PorterDuff.Mode.MULTIPLY,
        )
    }

    private fun applyOnlyMatches() {
        val mdc = fragment.getMediaDataController()
        if (onlyMatches) {
            val found = ArrayList(mdc.foundMessageObjects)
            val sel = mdc.searchPosition
            val targetId = if (sel in 0 until found.size) found[sel].id else 0
            fragment.setFilterMessages(true, true, false)
            loadRepliesForGuid(fragment.getCurrentAccount(), found, fragment.getDialogId(), fragment.getThreadId(), {
                fragment.updateFilteredMessages(true)
                if (targetId != 0) fragment.scrollToMessageId(targetId, 0, true, 0, true, 0)
            }, fragment.getClassGuid())
        } else {
            val middleId = findMiddleVisibleMessageId()
            var idx = -1
            if (middleId != 0) {
                val found = mdc.foundMessageObjects
                for (i in found.indices) {
                    if (found[i].id == middleId) {
                        idx = i
                        break
                    }
                }
            }
            fragment.setFilterMessages(false, true, false)
            if (idx >= 0) mdc.jumpToSearchedMessage(fragment.getClassGuid(), idx)
        }
    }

    private fun findMiddleVisibleMessageId(): Int {
        val list = fragment.chatListView ?: return 0
        val center = list.measuredHeight / 2
        var best = Int.MAX_VALUE
        var id = 0
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            if (child !is ChatMessageCell) continue
            val msg: MessageObject = child.getMessageObject() ?: continue
            if (msg.id == 0) continue
            val d = abs((child.top + child.bottom) / 2 - center)
            if (d < best) {
                best = d
                id = msg.id
            }
        }
        return id
    }

    private fun moveCheckRight(sub: ActionBarMenuSubItem) {
        sub.checkView?.let { sub.removeView(it) }
        sub.makeCheckView(2)
    }

    private fun showMenu(anchor: View) {
        if (fragment.getParentActivity() == null) return
        val options = ItemOptions
            .makeOptions(fragment, anchor)
            .setLongPressSelectionEnabled(false)
            .setScrimViewBackground(GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fragment.getThemedColor(Theme.key_chat_messagePanelBackground))
            })
            .setDismissWithButtons(false)
            .setMinWidth(180)
            .setGravity(Gravity.LEFT)
            .forceTop(true)

        val subItems = MENU_ORDER.map { item ->
            val sub = options.addChecked()
            moveCheckRight(sub)
            sub.setText(LocaleController.getString(item.labelRes))
            item to sub
        }
        options.addGap()
        val onlyMatchesSub = options.addChecked()
        moveCheckRight(onlyMatchesSub)
        onlyMatchesSub.setText(LocaleController.getString(R.string.ChatSearchFilterOnlyMatches))

        val update = Runnable {
            for ((item, sub) in subItems) sub.setChecked(item in selection)
            onlyMatchesSub.setChecked(onlyMatches)
        }
        update.run()

        for ((item, sub) in subItems) {
            sub.setOnClickListener {
                toggle(item)
                update.run()
                updateButtonState()
                rerunSearch()
            }
        }
        onlyMatchesSub.setOnClickListener {
            onlyMatches = !onlyMatches
            updateButtonState()
            applyOnlyMatches()
            options.dismiss()
        }

        options.show()
    }

    companion object {
        private val registry = mutableMapOf<Int, WeakReference<ChatSearchFilterHelper>>()

        @JvmStatic
        fun loadRepliesForGuid(
            account: Int, messages: ArrayList<MessageObject>, dialogId: Long, threadId: Long,
            callback: Runnable, guid: Int,
        ) {
            val controller = MediaDataController.getInstance(account)
            val helper = registry[guid]?.get()
            if (helper == null) {
                controller.loadReplyMessagesForMessages(messages, dialogId, 0, threadId, callback, guid, null)
                return
            }
            if (helper.replyGuid == 0) helper.replyGuid = ConnectionsManager.generateClassGuid()
            val replyGuid = helper.replyGuid
            controller.loadReplyMessagesForMessages(messages, dialogId, 0, threadId, {
                if (helper.replyGuid == replyGuid) callback.run()
            }, replyGuid, null)
        }

        @JvmStatic
        fun cancelRepliesForGuid(guid: Int) {
            val helper = registry[guid]?.get() ?: return
            val replyGuid = helper.replyGuid
            if (replyGuid == 0) return
            helper.replyGuid = 0
            val account = helper.fragment.getCurrentAccount()
            val connections = ConnectionsManager.getInstance(account)
            connections.cancelRequestsForGuid(replyGuid)
            // Cache lookups already queued by the reply loader can still start requests.
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable {
                connections.cancelRequestsForGuid(replyGuid)
            }
        }

        @JvmStatic
        fun createScan(
            query: String, dialogId: Long, mergeDialogId: Long, guid: Int, threadId: Long,
            user: TLGen_User?, chat: TLGen_Chat?, reaction: ReactionsLayoutInBubble.VisibleReaction?,
            jumpToMessage: Boolean,
        ): ChatSearchMediaScan? {
            val helper = registry[guid]?.get() ?: return null
            if (user == null && chat == null) {
                helper.clearCache()
                return null
            }
            val sender: TLGen_InputPeer
            val senderId: Long
            if (user != null) {
                sender = MessagesController.getInputPeer(user)
                senderId = user.id
            } else {
                sender = MessagesController.getInputPeer(chat!!)
                senderId = -chat.id
            }
            val context = SearchContext(
                query, dialogId, mergeDialogId, threadId, senderId,
                reaction?.emojicon, reaction?.documentId, reaction?.isStar == true,
            )
            if (helper.cacheContext != context) {
                helper.clearCache()
                helper.cacheContext = context
            }
            if (helper.selection.isEmpty()) return null
            var cache = helper.pageCache
            if (cache == null) {
                cache = ChatSearchMediaScan.PageCache()
                helper.pageCache = cache
            }
            return ChatSearchMediaScan(
                helper.fragment.getCurrentAccount(), guid, query, dialogId, mergeDialogId, threadId,
                sender, senderId, helper.selectedFilter(), helper.selection.toSet(), reaction, jumpToMessage, cache,
            )
        }

        @JvmStatic
        fun scanForGuid(account: Int, guid: Int): ChatSearchMediaScan? {
            val scan = MediaDataController.getInstance(account).na_searchScan ?: return null
            if (scan.guid != guid) return null
            return scan
        }

        /** The type filter for a search of this chat screen; [fallback] (or no filter) for screens without the helper. */
        @JvmStatic
        fun filterForGuid(classGuid: Int, fallback: TLGen_MessagesFilter?): TLGen_MessagesFilter =
            registry[classGuid]?.get()?.getFilter() ?: fallback ?: TLGen_MessagesFilter_inputMessagesFilterEmpty()

        @JvmStatic
        fun isOnlyMatchesForGuid(classGuid: Int): Boolean =
            registry[classGuid]?.get()?.onlyMatches == true

        private val MENU_ORDER = listOf(
            FilterItem.PHOTOS,
            FilterItem.VIDEOS,
            FilterItem.FILES,
            FilterItem.LINKS,
            FilterItem.VOICE,
            FilterItem.ROUND,
            FilterItem.GIFS,
            FilterItem.MUSIC,
            FilterItem.POLL,
            FilterItem.LOCATION,
            FilterItem.MENTIONS,
        )

        private val VALID_COMBOS: Set<Set<FilterItem>> = setOf(
            emptySet(),
            setOf(FilterItem.GIFS),
            setOf(FilterItem.MUSIC),
            setOf(FilterItem.PHOTOS),
            setOf(FilterItem.FILES),
            setOf(FilterItem.VIDEOS),
            setOf(FilterItem.VOICE),
            setOf(FilterItem.ROUND),
            setOf(FilterItem.POLL),
            setOf(FilterItem.LINKS),
            setOf(FilterItem.LOCATION),
            setOf(FilterItem.MENTIONS),
            setOf(FilterItem.PHOTOS, FilterItem.VIDEOS),
            setOf(FilterItem.VOICE, FilterItem.ROUND),
        )
    }
}
