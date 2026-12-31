package xyz.nextalone.nagram.helper

import org.telegram.tlgen.*

import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileRefController
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLMethod
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import xyz.nextalone.nagram.NaConfig

/**
 * Inugram d98a975: "Save to Profile" / "Remove from Profile" for music in the message long-press
 * menu. Stock Telegram only offers this inside the music player (AudioPlayerAlert); this sends the
 * same account.saveMusic request and updates the same local state the player does.
 * Shown only while [NaConfig.showSaveMusicToProfile] is on (off by default).
 */
object ProfileMusicHelper {

    @JvmStatic
    fun canSave(message: MessageObject?): Boolean {
        if (message == null || !message.isMusic) return false
        val document = message.document ?: return false
        return document !is TLRPC.TL_documentEncrypted &&
            document.id != 0L && document.access_hash != 0L &&
            !DialogObject.isEncryptedDialog(message.dialogId)
    }

    @JvmStatic
    fun isSaved(account: Int, message: MessageObject): Boolean {
        val document = message.document ?: return false
        return MessagesController.getInstance(account).savedMusicIds.ids.contains(document.id)
    }

    /**
     * Adds the item right after the menu's "Save to Music" row, so it shows exactly where saving
     * music is already allowed (not in copy-protected chats or for paid media).
     */
    @JvmStatic
    fun addMenuItem(
        account: Int,
        selectedObject: MessageObject?,
        items: ArrayList<CharSequence>,
        options: ArrayList<Int>,
        icons: ArrayList<Int>,
        option: Int,
    ) {
        if (!NaConfig.showSaveMusicToProfile.Bool()) return
        if (!canSave(selectedObject)) return
        val at = ProfileMusicMenuLogic.insertIndex(options, ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC)
        if (at < 0) return
        val saved = isSaved(account, selectedObject!!)
        items.add(at, LocaleController.getString(if (saved) R.string.RemoveMusicFromProfile else R.string.SaveMusicToProfile))
        options.add(at, option)
        icons.add(at, if (saved) R.drawable.msg_delete else R.drawable.left_status_profile)
    }

    /** Menu tap: saves the track to the own profile, or removes it when it is already there. */
    @JvmStatic
    fun toggle(fragment: BaseFragment, account: Int, message: MessageObject?, canRefetch: Boolean) {
        if (!canSave(message)) return
        val document = message!!.document ?: return
        sendRequest(fragment, account, message, document, !isSaved(account, message), canRefetch)
    }

    private fun sendRequest(
        fragment: BaseFragment,
        account: Int,
        message: MessageObject,
        document: TLRPC.Document,
        save: Boolean,
        canRefetch: Boolean,
    ) {
        val req = TLMethod_account_saveMusic().apply {
            unsave = !save
            id = TLGen_InputDocument_inputDocument().apply {
                id = document.id
                access_hash = document.access_hash
                file_reference = document.file_reference ?: ByteArray(0)
            }
        }
        ConnectionsManager.getInstance(account).sendRequest(req) { _, error ->
            AndroidUtilities.runOnUIThread {
                when {
                    error == null -> {
                        applySaved(account, document, save)
                        if (BulletinFactory.canShowBulletin(fragment)) {
                            BulletinFactory.of(fragment).createSimpleBulletin(
                                if (save) R.raw.saved_messages else R.raw.ic_delete,
                                LocaleController.getString(if (save) R.string.AudioSaveToMyProfileSaved else R.string.AudioSaveToMyProfileUnsaved),
                            ).show()
                        }
                    }

                    ProfileMusicMenuLogic.shouldRefetch(FileRefController.isFileRefError(error.text), canRefetch, message.id) ->
                        fetchMessage(account, message.dialogId, message.id) { fresh ->
                            val freshDocument = fresh?.let(MessageObject::getDocument)
                            if (freshDocument != null && freshDocument.id == document.id) {
                                sendRequest(fragment, account, message, freshDocument, save, false)
                            } else {
                                showError(fragment, error)
                            }
                        }

                    else -> showError(fragment, error)
                }
            }
        }
    }

    /** Same request the player's file reference retry uses, but channels and basic groups told apart by the chat. */
    private fun fetchMessage(account: Int, dialogId: Long, messageId: Int, callback: (TLRPC.Message?) -> Unit) {
        val controller = MessagesController.getInstance(account)
        val chat = if (DialogObject.isChatDialog(dialogId)) controller.getChat(-dialogId) else null
        val req: TLMethod<*> = if (ChatObject.isChannel(chat)) {
            TLMethod_channels_getMessages().apply {
                channel = controller.getInputChannel(-dialogId)
                id.add(MessagesController.getInputMessage(messageId))
            }
        } else {
            TLMethod_messages_getMessages().apply { id.add(MessagesController.getInputMessage(messageId)) }
        }
        ConnectionsManager.getInstance(account).sendRequest(req) { response, _ ->
            val fresh = (response as? TLGen_messages_Messages)?.messages?.firstOrNull { it.id == messageId }
            AndroidUtilities.runOnUIThread { callback(fresh) }
        }
    }

    private fun showError(fragment: BaseFragment, error: TLRPC.TL_error) {
        if (BulletinFactory.canShowBulletin(fragment)) BulletinFactory.of(fragment).showForError(error)
    }

    /** The local state the player's own save/unsave updates: saved ids, the open profile playlist, own UserFull. */
    private fun applySaved(account: Int, document: TLRPC.Document, save: Boolean) {
        val controller = MessagesController.getInstance(account)
        val selfId = UserConfig.getInstance(account).clientUserId
        controller.savedMusicIds.update(document.id, save)

        val mediaController = MediaController.getInstance()
        val playing = mediaController.currentSavedMusicList
            ?.takeIf { it.currentAccount == account && it.dialogId == selfId }
        if (playing != null) {
            val existing = playing.list.firstOrNull { it.document?.id == document.id }
            val playingNow = mediaController.playingMessageObject
            var changed = false
            if (save && existing == null) {
                playing.add(document)
                changed = true
            } else if (!save && existing != null && existing !== playingNow) {
                // the track that is playing right now stays in the queue, so playback doesn't jump
                playing.remove(existing)
                changed = true
            }
            if (changed) {
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.musicListLoaded, playing)
            }
        }

        val userFull = controller.getUserFull(selfId) ?: return
        if (save) {
            userFull.flags2 = userFull.flags2 or TLObject.FLAG_21
            userFull.saved_music = document
            MessagesStorage.getInstance(account).updateUserInfo(userFull, true)
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.profileMusicUpdated, selfId)
        } else if (userFull.saved_music != null && userFull.saved_music.id == document.id) {
            // the removed track was the one shown on the profile: ask the server which one is first now
            controller.loadFullUser(controller.getUser(selfId), 0, true)
        }
    }
}
