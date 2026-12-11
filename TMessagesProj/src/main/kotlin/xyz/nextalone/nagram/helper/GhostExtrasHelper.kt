package xyz.nextalone.nagram.helper

import android.text.SpannableStringBuilder
import android.text.Spanned
import com.radolyn.ayugram.AyuGhostConfig
import com.radolyn.ayugram.utils.AyuGhostPreferences
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.ColoredImageSpan
import tw.nekomimi.nekogram.NekoConfig
import xyz.nextalone.nagram.NaConfig
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * ghost mode extras on top of the AyuGram ghost mode (AyuGhostConfig):
 * which chat types the global ghost mode covers, the per-chat "Live" exception for
 * anonymous video chat / live stream viewing, and the ghost mark in the chat list.
 */
object GhostExtrasHelper {

    const val OVERRIDE_DEFAULT = 0
    const val OVERRIDE_ALWAYS = 1
    const val OVERRIDE_NEVER = 2

    private const val LIVE_OVERRIDE_PREFIX = "ghostModeLiveOverride_"
    private val liveOverrides = ConcurrentHashMap<Long, Int>()

    // a private or basic group content read carries no peer, so the sender names the chat
    private val readContentDialogs: MutableMap<TLObject, Long> = Collections.synchronizedMap(WeakHashMap())

    @JvmStatic
    fun tagReadContents(request: TLObject, dialogId: Long) {
        readContentDialogs[request] = dialogId
    }

    @JvmStatic
    fun getTaggedReadContentsDialog(request: TLObject): Long? = readContentDialogs[request]

    // global ghost can skip whole chat types, e.g. channels where hidden reads only pile up unread elsewhere
    @JvmStatic
    fun isInGlobalScope(account: Int, dialogId: Long): Boolean {
        if (dialogId == 0L) return true
        if (dialogId > 0 || DialogObject.isEncryptedDialog(dialogId)) return NaConfig.ghostScopeUsers.Bool()
        val chat = findChat(account, -dialogId) ?: return NaConfig.ghostScopeGroups.Bool()
        return if (ChatObject.isChannelAndNotMegaGroup(chat)) NaConfig.ghostScopeChannels.Bool() else NaConfig.ghostScopeGroups.Bool()
    }

    private fun findChat(account: Int, chatId: Long): TLRPC.Chat? {
        if (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            MessagesController.getInstance(account).getChat(chatId)?.let { return it }
        }
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            MessagesController.getInstance(a).getChat(chatId)?.let { return it }
        }
        return null
    }

    // live exception per chat: Default / Always hide / Never hide; same key style as AyuGhostPreferences
    @JvmStatic
    fun getLiveOverride(dialogId: Long): Int {
        if (dialogId == 0L) return OVERRIDE_DEFAULT
        val key = Math.abs(dialogId)
        return liveOverrides.computeIfAbsent(key) {
            NekoConfig.getPreferences().getInt(LIVE_OVERRIDE_PREFIX + it, OVERRIDE_DEFAULT)
                .takeIf { v -> v in OVERRIDE_DEFAULT..OVERRIDE_NEVER } ?: OVERRIDE_DEFAULT
        }
    }

    @JvmStatic
    fun setLiveOverride(dialogId: Long, state: Int) {
        if (dialogId == 0L) return
        val key = Math.abs(dialogId)
        liveOverrides[key] = state
        val editor = NekoConfig.getPreferences().edit()
        if (state == OVERRIDE_DEFAULT) {
            editor.remove(LIVE_OVERRIDE_PREFIX + key)
        } else {
            editor.putInt(LIVE_OVERRIDE_PREFIX + key, state)
        }
        editor.apply()
        notifyGhostChanged()
    }

    // keeps the fallback picker usable when only per-chat overrides hide live viewing
    @JvmStatic
    fun hasLiveAlwaysOverride(): Boolean {
        val all = NekoConfig.getPreferences().all
        for ((k, v) in all) {
            if (k.startsWith(LIVE_OVERRIDE_PREFIX) && v == OVERRIDE_ALWAYS) return true
        }
        return false
    }

    // like read and typing, an Always override applies even with ghost mode off; Never joins as usual
    @JvmStatic
    fun shouldHideLive(account: Int, dialogId: Long): Boolean = when (getLiveOverride(dialogId)) {
        OVERRIDE_NEVER -> false
        OVERRIDE_ALWAYS -> true
        else -> NaConfig.ghostLiveAnonymous.Bool() && AyuGhostConfig.isGhostModeActive(account) && isInGlobalScope(account, dialogId)
    }

    @JvmStatic
    fun isReadExcluded(dialogId: Long): Boolean =
        AyuGhostPreferences.getGhostModeReadExclusion(exclusionKey(dialogId))

    @JvmStatic
    fun isTypingExcluded(dialogId: Long): Boolean =
        AyuGhostPreferences.getGhostModeTypingExclusion(exclusionKey(dialogId))

    // the per-chat popup stores secret chats under their encrypted chat id
    private fun exclusionKey(dialogId: Long): Long =
        if (DialogObject.isEncryptedDialog(dialogId)) DialogObject.getEncryptedChatId(dialogId).toLong() else dialogId

    // per-chat icons follow what is hidden in that chat; account-wide presence stays on the main title icon
    @JvmStatic
    fun isHidingActivityForDialog(account: Int, dialogId: Long): Boolean {
        if (dialogId == 0L) return false
        // Saved Messages is your own dialog -- there is no one to hide from, so no badge
        if (dialogId == UserConfig.getInstance(account).clientUserId) return false
        val isChat = dialogId < 0 && !DialogObject.isEncryptedDialog(dialogId)
        if (isChat && shouldHideLive(account, dialogId)) return true
        if (!isInGlobalScope(account, dialogId)) return false
        val ghost = AyuGhostConfig.forAccount(account)
        if (!ghost.sendReadMessagePackets && !isReadExcluded(dialogId)) return true
        if (!ghost.sendUploadProgress && !isTypingExcluded(dialogId)) return true
        return false
    }

    // folded into the name text so the existing ellipsize/measure pass in DialogCell absorbs it
    // without touching its badge-reservation math
    @JvmStatic
    fun applyDialogListGhost(name: CharSequence?, account: Int, dialogId: Long): CharSequence? {
        if (name == null || dialogId == 0L || !NaConfig.ghostChatListIcon.Bool() || !isHidingActivityForDialog(account, dialogId)) return name
        val ssb = SpannableStringBuilder("  ").append(name)
        val span = ColoredImageSpan(R.drawable.na_ghost_filled, ColoredImageSpan.ALIGN_CENTER).apply {
            setSize(AndroidUtilities.dp(15f))
            setTranslateX(AndroidUtilities.dp(-2f).toFloat())
            // upstream usessetOverrideColor(getColor(key)); our ColoredImageSpan reads the same key at draw time
            setColorKey(Theme.key_windowBackgroundWhiteGrayText)
        }
        ssb.setSpan(span, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return ssb
    }

    // dialogs list rows only rebind their ghost badge on updateInterfaces, not mainUserInfoChanged
    @JvmStatic
    fun notifyGhostChanged() {
        AndroidUtilities.runOnUIThread {
            for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
                if (UserConfig.getInstance(a).isClientActivated) {
                    NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL)
                }
            }
        }
    }

    @JvmStatic
    fun overrideLabel(state: Int): String = LocaleController.getString(
        when (state) {
            OVERRIDE_ALWAYS -> R.string.GhostOverrideAlways
            OVERRIDE_NEVER -> R.string.GhostOverrideNever
            else -> R.string.GhostOverrideDefault
        }
    )
}
