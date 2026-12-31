package xyz.nextalone.nagram.helper

import org.telegram.tlgen.*

import org.telegram.messenger.AccountInstance
import org.telegram.messenger.ChatObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.FiltersListBottomSheet
import org.telegram.ui.Components.Premium.LimitReachedBottomSheet
import org.telegram.ui.FilterCreateActivity
import org.telegram.ui.ProfileActivity
import xyz.nextalone.nagram.NaConfig

// ( FI045, MIT): suggest adding newly joined channels and groups to a folder, like Telegram Desktop
object FolderSuggestHelper {

    @JvmStatic
    fun canSuggestJoinFolder(account: Int, chatId: Long, fragment: BaseFragment?): Boolean {
        if (fragment == null || !canSuggestOn(fragment, account)) return false
        val controller = fragment.messagesController
        if (controller.getChat(chatId) == null) return false
        val accountInstance = AccountInstance.getInstance(account)
        val dialog = joinedDialog(controller, chatId)
        return controller.dialogFilters.any { !it.isDefault && !it.includesDialog(accountInstance, -chatId, dialog) }
    }

    @JvmStatic
    fun suggestJoinFolder(account: Int, chatId: Long, fragment: BaseFragment?): Boolean {
        if (fragment == null || !canSuggestJoinFolder(account, chatId, fragment)) return false
        showJoinSuggestion(fragment, account, fragment.messagesController.getChat(chatId))
        return true
    }

    private fun canSuggestOn(fragment: BaseFragment, account: Int): Boolean =
        NaConfig.suggestFolderAfterJoin.Bool() &&
            (fragment is ChatActivity || fragment is ProfileActivity) && UserConfig.selectedAccount == account &&
            fragment.isLastFragment && !fragment.isPaused && !fragment.isFinished && !fragment.isInPreviewMode

    // a creator rejoining an empty channel gets no join service message, so the dialog row may not exist yet
    private fun joinedDialog(controller: MessagesController, chatId: Long): TLGen_Dialog =
        controller.dialogs_dict[-chatId] ?: TLGen_Dialog_dialog().apply {
            id = -chatId
            peer = controller.getPeer(id)
        }

    private fun showJoinSuggestion(fragment: BaseFragment, account: Int, chat: TLGen_Chat) {
        val text = if (ChatObject.isChannelAndNotMegaGroup(chat)) {
            R.string.InuAddChannelToFolderSuggestion
        } else {
            R.string.InuAddGroupToFolderSuggestion
        }
        BulletinFactory.of(fragment).createSimpleBulletin(
            R.raw.folder_in, getString(text), getString(R.string.FilterChoose), 3000,
        ) {
            showJoinFolderPicker(fragment, account, chat.id)
        }.show()
    }

    private fun showJoinFolderPicker(fragment: BaseFragment, account: Int, chatId: Long) {
        if (!canSuggestOn(fragment, account)) return
        val controller = fragment.messagesController
        if (ChatObject.isNotInChat(controller.getChat(chatId))) return
        val sheet = FiltersListBottomSheet(fragment, arrayListOf(-chatId), joinedDialog(controller, chatId))
        sheet.setDelegate { filter, checked ->
            if (filter == null) {
                fragment.presentFragment(FilterCreateActivity(null, arrayListOf(-chatId)))
            } else {
                toggleJoinedChat(fragment, filter, chatId, checked)
            }
        }
        fragment.showDialog(sheet)
    }

    private fun toggleJoinedChat(fragment: BaseFragment, filter: MessagesController.DialogFilter, chatId: Long, checked: Boolean) {
        val alwaysShow = ArrayList(filter.alwaysShow)
        val neverShow = ArrayList(filter.neverShow)
        val targetDialogs = if (checked) neverShow else alwaysShow
        val sourceDialogs = if (checked) alwaysShow else neverShow
        sourceDialogs.remove(-chatId)
        if (!targetDialogs.contains(-chatId)) targetDialogs.add(-chatId)
        val controller = fragment.messagesController
        val limit = if (fragment.userConfig.isPremium) controller.config.dialogFiltersChatsLimitPremium.get() else controller.config.dialogFiltersChatsLimitDefault.get()
        if (targetDialogs.size > limit) {
            // show() instead of fragment.showDialog(), which would dismiss the open folder picker
            LimitReachedBottomSheet(fragment, fragment.parentActivity, LimitReachedBottomSheet.TYPE_CHATS_IN_FOLDER, fragment.currentAccount, fragment.resourceProvider).show()
            return
        }
        if (checked) filter.pinnedDialogs.delete(-chatId)
        FilterCreateActivity.saveFilterToServer(
            filter, filter.flags, filter.emoticon, filter.name, filter.entities, filter.title_noanimate, filter.color,
            alwaysShow, neverShow, filter.pinnedDialogs, false, false, true, true, false, fragment, null,
        )
    }
}
