package xyz.nextalone.nagram.helper

import android.view.HapticFeedbackConstants
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.MessageObject
import org.telegram.ui.Cells.DialogCell
import org.telegram.ui.DialogsActivity
import xyz.nextalone.nagram.NaConfig

object ChatPreviewSheetHelper {
    @Volatile
    private var activeAccount = -1

    @Volatile
    private var activeDialogId = 0L

    // Long-press on a chat avatar in the chat list. Off: the official peek preview (delegate.showChatPreview) stays as it was.
    @JvmStatic
    fun handleAvatarLongPress(cell: DialogCell, fragment: DialogsActivity?, currentAccount: Int): Boolean {
        if (!NaConfig.chatPreviewSheet.Bool()) return false
        if (fragment == null) return false
        // a screen on its way out has no activity
        val activity = fragment.parentActivity ?: return false
        val dialogId = cell.dialogId
        if (dialogId == 0L || cell.isDialogFolder || cell.isDialogCommunity || cell.isFolderCell) return false
        if (DialogObject.isEncryptedDialog(dialogId) || ChatObject.isForum(currentAccount, dialogId)) return false
        cell.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val sheet = ChatPreviewSheet(activity, fragment, currentAccount, dialogId)
        if (fragment.showDialog(sheet) != null) sheet.start()
        return true
    }

    fun setActive(account: Int, dialogId: Long) {
        activeAccount = account
        activeDialogId = dialogId
    }

    fun clear(account: Int, dialogId: Long) {
        if (activeAccount == account && activeDialogId == dialogId) {
            activeAccount = -1
            activeDialogId = 0L
        }
    }

    @JvmStatic
    fun isActive(account: Int, dialogId: Long): Boolean {
        val active = activeDialogId
        return active != 0L && account == activeAccount && dialogId == active
    }

    // MessagesController.markMessageContentAsRead: no voice listened / round or video watched / mention read while the sheet is open
    @JvmStatic
    fun shouldSkipContentRead(message: MessageObject): Boolean {
        return isActive(message.currentAccount, message.dialogId)
    }
}
