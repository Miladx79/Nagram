package xyz.nextalone.nagram.helper

import org.telegram.tlgen.*

import android.text.TextUtils
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.tgnet.TLRPC
import xyz.nextalone.nagram.NaConfig

// Ported from Sakura2222/Nagram bb56476f0e (keep local history of banned / restricted channels)
object BannedChannelHelper {

    @JvmStatic
    fun isKeepEnabled(): Boolean = NaConfig.keepBannedChannelHistory.Bool()

    /**
     * Matches only channels/groups that are genuinely hard-banned, forbidden, deactivated, or kicked
     * across all platforms (e.g. Terms of Service ban), NOT active 18+/sensitive or iOS-only channels.
     */
    @JvmStatic
    fun isBannedOrRestrictedChat(chat: TLGen_Chat?): Boolean {
        if (!isKeepEnabled() || chat == null) return false
        if (chat.left || chat.migrated_to != null) return false
        if (chat is TLGen_Chat_channelForbidden ||
            chat is TLGen_Chat_chatForbidden ||
            chat is TLGen_Chat_communityForbidden
        ) {
            return true
        }
        if (chat.deactivated || chat.kicked) return true
        val reasons = chat.restriction_reason
        if (reasons != null && reasons.isNotEmpty()) {
            for (i in reasons.indices) {
                val r = reasons[i] ?: continue
                if ("sensitive".equals(r.reason, ignoreCase = true)) continue
                if ("all".equals(r.platform, ignoreCase = true)) {
                    return true
                }
            }
        }
        return false
    }

    @JvmStatic
    fun isSoftRestrictedActiveChat(chat: TLGen_Chat?): Boolean {
        if (chat == null || chat.left || chat.migrated_to != null) return false
        if (isBannedOrRestrictedChat(chat)) return false
        return chat.restricted || (chat.restriction_reason != null && chat.restriction_reason.isNotEmpty())
    }

    @JvmStatic
    fun shouldPreserveDialogInList(chat: TLGen_Chat?): Boolean {
        return isBannedOrRestrictedChat(chat)
    }

    @JvmStatic
    fun isBannedOrRestrictedDialog(
        currentAccount: Int,
        dialogId: Long,
        extraChats: List<TLGen_Chat>?
    ): Boolean {
        if (!isKeepEnabled() || dialogId >= 0L) return false
        val chatId = -dialogId
        if (extraChats != null) {
            for (i in extraChats.indices) {
                val c = extraChats[i]
                if (c != null && c.id == chatId) {
                    if (isBannedOrRestrictedChat(c)) {
                        return true
                    }
                    break
                }
            }
        }
        val memChat = MessagesController.getInstance(currentAccount).getChat(chatId)
        return isBannedOrRestrictedChat(memChat)
    }

    @JvmStatic
    fun hasRealContent(msg: TLRPC.Message?): Boolean {
        if (msg == null || msg is TLRPC.TL_messageEmpty) return false
        if (!TextUtils.isEmpty(msg.message)) return true
        val media = msg.media
        if (media != null && media !is TLRPC.TL_messageMediaEmpty) return true
        if (msg.action != null && msg.action !is TLGen_MessageAction_messageActionEmpty) return true
        return false
    }

    @JvmStatic
    fun isEmptyRestrictionStub(msg: TLRPC.Message?): Boolean {
        if (msg == null) return true
        if (msg is TLRPC.TL_messageEmpty) return true
        if (hasRealContent(msg)) return false
        return msg.restriction_reason != null && msg.restriction_reason.isNotEmpty()
    }

    @JvmStatic
    fun isAllEmptyOrRestrictionStubs(messages: List<TLRPC.Message>?): Boolean {
        if (messages.isNullOrEmpty()) return true
        for (i in messages.indices) {
            if (hasRealContent(messages[i])) {
                return false
            }
        }
        return true
    }

    @JvmStatic
    fun getEffectiveRestrictionReason(messageObject: MessageObject?): String? {
        val owner = messageObject?.messageOwner ?: return null
        val raw = MessagesController.getInstance(messageObject.currentAccount)
            .getRestrictionReason(owner.restriction_reason)
        if (TextUtils.isEmpty(raw)) return null
        // Nagram: only behind our own switch (upstream also applies it with ignoreContentRestrictions, which is on by default)
        if (isKeepEnabled() && hasRealContent(owner)) {
            return null
        }
        return raw
    }
}
