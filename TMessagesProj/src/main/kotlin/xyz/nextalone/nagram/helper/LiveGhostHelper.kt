package xyz.nextalone.nagram.helper

import org.telegram.tlgen.*

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.widget.Toast
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.messenger.voip.VoIPService
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_phone
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.voip.VoIPHelper
import org.telegram.ui.LaunchActivity
import org.telegram.ui.Stories.DarkThemeResourceProvider
import xyz.nextalone.nagram.NaConfig
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** Ghost mode: join video chats / live streams as a channel instead of yourself. */
object LiveGhostHelper {

    // fallback when no anonymous join is possible (NaConfig.ghostLiveFallback)
    const val FALLBACK_ASK = 0
    const val FALLBACK_JOIN = 1
    const val FALLBACK_SKIP = 2

    private const val STORY_ALLOWED = 1
    private const val STORY_DENIED = 2
    private const val STORY_PENDING = 3

    // keyed by the LivePlayer instance, so reopening a live story asks again
    private val storyDecisions: MutableMap<Any, Int> = Collections.synchronizedMap(WeakHashMap())

    // chat id -> group call id where the server refused a channel join_as, so the retry goes straight to the fallback
    private val rejectedJoinAs = ConcurrentHashMap<Long, Long>()

    private fun fallback(): Int = NaConfig.ghostLiveFallback.Int().coerceIn(FALLBACK_ASK, FALLBACK_SKIP)

    // global toggle plus the per-chat Live override, see GhostExtrasHelper.shouldHideLive
    @JvmStatic
    fun isActive(account: Int, dialogId: Long): Boolean = GhostExtrasHelper.shouldHideLive(account, dialogId)

    // messages.setTyping has no send_as, so this leaks the real account even when joined as a channel
    @JvmStatic
    fun isSpeakingAction(account: Int, request: TLObject, dialogId: Long): Boolean =
        request is TLMethod_messages_setTyping && request.action is TLGen_SendMessageAction_speakingInGroupCallAction && isActive(account, dialogId)

    @JvmStatic
    fun interceptGroupCallJoin(
        activity: Activity,
        fragment: BaseFragment?,
        accountInstance: AccountInstance,
        chat: TLGen_Chat,
        hash: String?,
        join: Utilities.Callback2<TLGen_InputPeer, Boolean>,
    ): Boolean {
        if (!isActive(accountInstance.currentAccount, -chat.id)) return false
        val controller = accountInstance.messagesController
        val callId = controller.getGroupCall(chat.id, false)?.call?.id
        val rejectedCall = rejectedJoinAs[chat.id]
        if (rejectedCall != null) {
            if (callId == null || callId == rejectedCall) {
                resolveGroupCallJoin(activity, fragment, accountInstance, chat, hash, null, join, rejected = true)
                return true
            }
            rejectedJoinAs.remove(chat.id)
        }
        val inputChat = controller.getInputPeer(-chat.id) ?: return false
        val progress = AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER)
        val req = TLMethod_phone_getGroupCallJoinAs().apply { peer = inputChat }
        val reqId = accountInstance.connectionsManager.sendRequest(req) { res, _ ->
            AndroidUtilities.runOnUIThread {
                try {
                    progress.dismiss()
                } catch (e: Exception) {
                    FileLog.e(e)
                }
                val peers = (res as? TLGen_phone_JoinAsPeers)?.let {
                    controller.putChats(it.chats, false)
                    controller.putUsers(it.users, false)
                    it.peers
                }
                resolveGroupCallJoin(activity, fragment, accountInstance, chat, hash, peers, join)
            }
        }
        progress.setOnCancelListener { accountInstance.connectionsManager.cancelRequest(reqId, true) }
        try {
            progress.showDelayed(500)
        } catch (_: Exception) {
        }
        return true
    }

    private fun resolveGroupCallJoin(
        activity: Activity,
        fragment: BaseFragment?,
        accountInstance: AccountInstance,
        chat: TLGen_Chat,
        hash: String?,
        peers: List<TLGen_Peer>?,
        join: Utilities.Callback2<TLGen_InputPeer, Boolean>,
        rejected: Boolean = false,
    ) {
        val controller = accountInstance.messagesController
        val selfId = accountInstance.userConfig.clientUserId
        val hasFew = (peers?.size ?: 0) > 1
        val anonId = pickAnonymousPeer(peers, controller.getChatFull(chat.id)?.groupcall_default_join_as, chat.id, selfId)
        val resources = fragment?.resourceProvider

        if (anonId != 0L) {
            val input = controller.getInputPeer(anonId)
            val name = controller.getChat(-anonId)?.title ?: ""
            if (hash != null) {
                confirm(
                    activity, fragment, resources,
                    LocaleController.getString(R.string.GhostLiveAnonymous),
                    AndroidUtilities.replaceTags(LocaleController.formatString(R.string.GhostLiveAlertLink, name)),
                    LocaleController.getString(R.string.VoipChatJoin),
                    { join.run(input, hasFew) },
                )
            } else {
                join.run(input, hasFew)
                showInfo(fragment, LocaleController.formatString(R.string.GhostLiveJoinedAs, name))
            }
            return
        }

        val self = controller.getInputPeer(selfId)
        if ((controller.getGroupCall(chat.id, false)?.call as? TLGen_GroupCall_groupCall)?.listeners_hidden == true) {
            join.run(self, hasFew)
            showInfo(fragment, LocaleController.getString(R.string.GhostLiveListenersHidden))
            return
        }
        when (fallback()) {
            FALLBACK_JOIN -> join.run(self, hasFew)
            FALLBACK_SKIP -> showInfo(fragment, LocaleController.getString(R.string.GhostLiveSkipped))
            else -> confirm(
                activity, fragment, resources,
                LocaleController.getString(R.string.GhostLiveAlertTitle),
                LocaleController.getString(if (rejected) R.string.GhostLiveAlertRejected else R.string.GhostLiveAlertChat),
                LocaleController.getString(R.string.GhostLiveJoinAnyway),
                { join.run(self, hasFew) },
            )
        }
    }

    // the server-saved default wins, then the chat itself (anonymous admin, channel admin), then any other channel
    private fun pickAnonymousPeer(peers: List<TLGen_Peer>?, preferred: TLGen_Peer?, chatId: Long, selfId: Long): Long {
        if (peers.isNullOrEmpty()) return 0L
        val ids = peers.map { MessageObject.getPeerId(it) }.filter { it != 0L && it != selfId }
        if (ids.isEmpty()) return 0L
        val pref = preferred?.let { MessageObject.getPeerId(it) } ?: 0L
        return when {
            pref in ids -> pref
            -chatId in ids -> -chatId
            else -> ids.first()
        }
    }

    // VoIPService hangs up on JOIN_AS_PEER_INVALID; when the peer came from us, start over and let the fallback rule decide
    @JvmStatic
    fun onJoinAsRejected(account: Int, chat: TLGen_Chat?, call: ChatObject.Call?, peer: TLGen_InputPeer?, hash: String?) {
        if (chat == null || peer == null || !isActive(account, -chat.id)) return
        val selfId = UserConfig.getInstance(account).clientUserId
        if (peer is TLGen_InputPeer_inputPeerSelf || peer is TLGen_InputPeer_inputPeerUser && peer.user_id == selfId) return
        val callId = call?.call?.id ?: return
        rejectedJoinAs[chat.id] = callId
        retryAfterRejection(account, chat, hash, 5)
    }

    private fun retryAfterRejection(account: Int, chat: TLGen_Chat, hash: String?, attempts: Int) {
        AndroidUtilities.runOnUIThread({
            // the old service has to finish tearing down before VoIPHelper accepts a new call
            if (VoIPService.getSharedInstance() != null) {
                if (attempts > 1) retryAfterRejection(account, chat, hash, attempts - 1)
                return@runOnUIThread
            }
            val fragment = LaunchActivity.getSafeLastFragment() ?: return@runOnUIThread
            val activity = fragment.parentActivity ?: return@runOnUIThread
            VoIPHelper.startCall(chat, null, hash, false, true, activity, fragment, AccountInstance.getInstance(account))
        }, 400)
    }

    // live stories only accept inputPeerSelf as join_as, so the only choice is whether to join at all
    @JvmStatic
    fun allowLiveStoryJoin(owner: Any, account: Int, context: Context, dialogId: Long, call: TLGen_InputGroupCall?, retry: Runnable): Boolean {
        if (call == null || !isActive(account, dialogId)) return true
        when (storyDecisions[owner]) {
            STORY_ALLOWED -> return true
            STORY_DENIED, STORY_PENDING -> return false
        }
        when (fallback()) {
            FALLBACK_JOIN -> {
                storyDecisions[owner] = STORY_ALLOWED
                return true
            }
            FALLBACK_SKIP -> {
                storyDecisions[owner] = STORY_DENIED
                AndroidUtilities.runOnUIThread {
                    Toast.makeText(context, LocaleController.getString(R.string.GhostLiveSkipped), Toast.LENGTH_SHORT).show()
                }
                return false
            }
        }
        storyDecisions[owner] = STORY_PENDING
        AndroidUtilities.runOnUIThread {
            confirm(
                context, null, DarkThemeResourceProvider(),
                LocaleController.getString(R.string.GhostLiveAlertTitle),
                LocaleController.getString(R.string.GhostLiveAlertStory),
                LocaleController.getString(R.string.GhostLiveJoinAnyway),
                {
                    storyDecisions[owner] = STORY_ALLOWED
                    retry.run()
                },
                { storyDecisions[owner] = STORY_DENIED },
            )
        }
        return false
    }

    private fun confirm(
        context: Context,
        fragment: BaseFragment?,
        resourcesProvider: Theme.ResourcesProvider?,
        title: CharSequence,
        message: CharSequence,
        positive: CharSequence,
        onConfirm: Runnable,
        onCancel: Runnable? = null,
    ) {
        var handled = false
        val dialog = AlertDialog.Builder(context, resourcesProvider)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(positive) { _, _ ->
                if (!handled) {
                    handled = true
                    onConfirm.run()
                }
            }
            .setNegativeButton(LocaleController.getString(R.string.Cancel)) { _, _ ->
                if (!handled) {
                    handled = true
                    onCancel?.run()
                }
            }
            .create()
        val onDismiss = DialogInterface.OnDismissListener {
            if (!handled) {
                handled = true
                onCancel?.run()
            }
        }
        val host = fragment?.takeIf { it.parentActivity != null }
        val shown = try {
            if (host != null) {
                host.showDialog(dialog, onDismiss) != null
            } else {
                dialog.setOnDismissListener(onDismiss)
                dialog.show()
                true
            }
        } catch (e: Exception) {
            FileLog.e(e)
            false
        }
        if (!shown) onDismiss.onDismiss(dialog)
    }

    private fun showInfo(fragment: BaseFragment?, text: CharSequence) {
        val factory = if (fragment != null) BulletinFactory.of(fragment) else BulletinFactory.global()
        factory?.createSimpleBulletin(R.raw.info, text)?.show()
    }
}
