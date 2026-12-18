package xyz.nextalone.nagram.helper

import xyz.nextalone.nagram.helper.export.ChatExportManager
import xyz.nextalone.nagram.helper.export.ChatExportSheet
import xyz.nextalone.nagram.helper.export.ExportJson
import xyz.nextalone.nagram.helper.export.ExportPeers
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory

/**
 * Entry point of "Export chat" (profile ⋮ and chat ⋮). The export itself runs in
 * [ChatExportManager], outside any screen, so it survives closing the sheet or leaving the chat.
 */
object ChatExportHelper {

    const val FILENAME_SUFFIX = ExportJson.FILENAME_SUFFIX

    @JvmStatic
    fun start(fragment: BaseFragment, currentAccount: Int, dialogId: Long) {
        val context = fragment.parentActivity ?: return
        val running = ChatExportManager.job
        if (running != null) {
            if (running.account == currentAccount && running.dialogId == dialogId) {
                // this chat is already being exported: show its progress instead of new options
                ChatExportManager.showProgress(fragment)
            } else {
                AlertDialog.Builder(context)
                    .setTitle(LocaleController.getString(R.string.ChatExport))
                    .setMessage(LocaleController.formatString(R.string.ChatExportBusy, running.title))
                    .setPositiveButton(LocaleController.getString(R.string.ChatExportShowProgress)) { _, _ ->
                        ChatExportManager.showProgress(fragment)
                    }
                    .setNegativeButton(LocaleController.getString(R.string.OK), null)
                    .create()
                    .show()
            }
            return
        }
        val controller = MessagesController.getInstance(currentAccount)
        if (controller.getInputPeer(dialogId) == null) {
            BulletinFactory.of(fragment).createErrorBulletin(
                LocaleController.getString(R.string.ChatExportFailed)
            ).show()
            return
        }
        val title = ExportPeers.dialogTitle(controller, dialogId)
        ChatExportSheet(context, title, fragment.getActionBar()) { options ->
            ChatExportManager.start(fragment, currentAccount, dialogId, title, options)
        }.show()
    }
}
