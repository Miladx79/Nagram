package xyz.nextalone.nagram.helper

// shared-media-selection-menu: the ⋮ overflow of a message selection in profile shared media
// (chat.ChatActionsHelper.createSharedMediaMenu / SelectionMenu), adapted to Nagram:
// "forward without quote" is not repeated here because Nagram already has it as a top button,
// plugin rows are left out (Nagram has no plugin system).

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.util.SparseArray
import android.view.View
import org.telegram.messenger.BuildVars
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.ActionBarMenuItem
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.BasePermissionsActivity
import org.telegram.ui.Components.Bulletin
import org.telegram.ui.Components.BulletinFactory
import xyz.nextalone.nagram.NaConfig

object SharedMediaSelectionHelper {
    const val ACTION_SEL_SAVE = 1502
    const val ACTION_SEL_GALLERY = 1504
    const val ACTION_SEL_DOWNLOADS = 1508
    const val ACTION_SEL_SELECT_ALL = 1509
    const val ACTION_SEL_SELECT_RANGE = 1510

    class SelectionMenu internal constructor(
        val overflow: ActionBarMenuItem,
        internal val fragment: BaseFragment,
        internal val dialogId: Long,
        internal val selected: Array<SparseArray<MessageObject>>,
        internal val selectAll: Runnable,
        internal val clearSelection: Runnable,
        internal val available: java.util.function.BooleanSupplier,
        internal val selectRange: Runnable?,
        internal val canSelectRange: java.util.function.BooleanSupplier?,
    )

    /**
     * [overflow] is the ⋮ action-mode item SharedMediaLayout created (in its action mode layout or in
     * the simple action bar), its click toggles the sub menu.
     */
    @JvmStatic
    fun create(
        overflow: ActionBarMenuItem,
        fragment: BaseFragment,
        dialogId: Long,
        selected: Array<SparseArray<MessageObject>>,
        selectAll: Runnable,
        clearSelection: Runnable,
        available: java.util.function.BooleanSupplier,
        selectRange: Runnable? = null,
        canSelectRange: java.util.function.BooleanSupplier? = null,
    ): SelectionMenu {
        val menu = SelectionMenu(overflow, fragment, dialogId, selected, selectAll, clearSelection, available, selectRange, canSelectRange)
        overflow.contentDescription = LocaleController.getString(R.string.AccDescrMoreOptions)
        overflow.addSubItem(ACTION_SEL_SAVE, R.drawable.msg_saved, LocaleController.getString(R.string.InuSaveToSavedMessages))
        overflow.addSubItem(ACTION_SEL_GALLERY, R.drawable.msg_gallery, LocaleController.getString(R.string.SaveToGallery))
        overflow.addSubItem(ACTION_SEL_DOWNLOADS, R.drawable.msg_download, LocaleController.getString(R.string.SaveToDownloads))
        overflow.addSubItem(ACTION_SEL_SELECT_ALL, R.drawable.msg_select, LocaleController.getString(R.string.SelectAll))
        // entinyGram #238: select everything loaded between the two selected items
        overflow.addSubItem(ACTION_SEL_SELECT_RANGE, R.drawable.ic_select_between, LocaleController.getString(R.string.SelectBetween))
        overflow.setSubItemShown(ACTION_SEL_SELECT_RANGE, false)
        overflow.setDelegate { id -> handleClick(menu, id) }
        overflow.visibility = View.GONE
        return menu
    }

    @JvmStatic
    fun toggle(menu: SelectionMenu?) {
        menu ?: return
        updateRange(menu)
        menu.overflow.toggleSubMenu()
    }

    private fun updateRange(menu: SelectionMenu) {
        menu.overflow.setSubItemShown(ACTION_SEL_SELECT_RANGE, menu.selectRange != null && menu.canSelectRange?.asBoolean == true)
    }

    private fun handleClick(menu: SelectionMenu, id: Int) {
        when (id) {
            ACTION_SEL_SAVE -> saveSelectionToSavedMessages(menu)
            ACTION_SEL_GALLERY -> saveSelectionToGallery(menu)
            ACTION_SEL_DOWNLOADS -> saveSelectionToDownloads(menu)
            ACTION_SEL_SELECT_ALL -> menu.selectAll.run()
            ACTION_SEL_SELECT_RANGE -> menu.selectRange?.run()
        }
    }

    private fun collectSelected(menu: SelectionMenu): ArrayList<MessageObject> {
        val out = ArrayList<MessageObject>()
        // index 1 (merged dialog) first, then 0; SparseArray iteration is id-ascending within each
        for (a in 1 downTo 0) {
            val arr = menu.selected[a]
            for (i in 0 until arr.size()) out.add(arr.valueAt(i))
        }
        if (out.any { it.storyItem != null }) out.clear()
        return out
    }

    private fun isSavable(menu: SelectionMenu, messages: List<MessageObject>): Boolean {
        if (messages.isEmpty()) return false
        val account = menu.fragment.currentAccount
        if (MessagesController.getInstance(account).isPeerNoForwardsWithOverride(menu.dialogId)) return false
        val forceCopy = NaConfig.forceCopy.Bool()
        return messages.all { msg ->
            val owner = msg.messageOwner
            owner != null && (!owner.noforwards || forceCopy) && !msg.needDrawBluredPreview() && !msg.isSponsored
        }
    }

    @JvmStatic
    fun update(menu: SelectionMenu?) {
        menu ?: return
        val overflow = menu.overflow
        if (!menu.available.asBoolean) {
            overflow.visibility = View.GONE
            return
        }
        val messages = collectSelected(menu)
        var hasMedia = false
        var hasFiles = false
        var allForwardable = true
        for (msg in messages) {
            if (msg.isPhoto || msg.isVideo) hasMedia = true
            if (msg.isDocument || msg.isMusic) hasFiles = true
            if (!msg.canForwardMessage()) allForwardable = false
        }
        val account = menu.fragment.currentAccount
        val noForwards = MessagesController.getInstance(account).isPeerNoForwardsWithOverride(menu.dialogId)
        val canForward = messages.isNotEmpty() && allForwardable && !noForwards
        val canSave = canForward && menu.dialogId != UserConfig.getInstance(account).clientUserId
        val savable = isSavable(menu, messages)
        overflow.setSubItemShown(ACTION_SEL_SAVE, canSave)
        overflow.setSubItemShown(ACTION_SEL_GALLERY, hasMedia && savable)
        overflow.setSubItemShown(ACTION_SEL_DOWNLOADS, hasFiles && savable)
        updateRange(menu)
        overflow.visibility = if (messages.none { it.isSendError }) View.VISIBLE else View.GONE
    }

    private fun saveSelectionToSavedMessages(menu: SelectionMenu) {
        val messages = collectSelected(menu)
        val fragment = menu.fragment
        if (messages.isNotEmpty()) {
            val selfId = UserConfig.getInstance(fragment.currentAccount).clientUserId
            SendMessagesHelper.getInstance(fragment.currentAccount)
                .sendMessage(messages, selfId, false, false, true, 0, 0L)
            BulletinFactory.createForwardedBulletin(
                fragment.context, fragment, null, 1, selfId, messages.size,
                fragment.getThemedColor(Theme.key_undo_background),
                fragment.getThemedColor(Theme.key_undo_infoColor),
                Bulletin.DURATION_SHORT,
            )?.show()
        }
        menu.clearSelection.run()
    }

    private fun saveSelectionToDownloads(menu: SelectionMenu) {
        val fragment = menu.fragment
        val parent = fragment.parentActivity ?: return
        if (requestStoragePermissionIfNeeded(parent)) return
        val files = collectSelected(menu).filter { it.isDocument || it.isMusic }
        if (files.isEmpty()) return
        val type = if (files.all { it.isMusic }) BulletinFactory.FileType.AUDIOS else BulletinFactory.FileType.UNKNOWNS
        MediaController.saveFilesFromMessages(parent, fragment.accountInstance, ArrayList(files)) { count ->
            if (count > 0 && fragment.parentActivity != null) {
                BulletinFactory.of(fragment).createDownloadBulletin(type, count, fragment.resourceProvider).show()
            }
        }
        menu.clearSelection.run()
    }

    // Nagram: photos and videos go through SaveSelectedFilesHelper, which saves cached files at once
    // and fetches the rest first (plus the uncached-media savers)
    private fun saveSelectionToGallery(menu: SelectionMenu) {
        val parent = menu.fragment.parentActivity ?: return
        if (requestStoragePermissionIfNeeded(parent)) return
        val media = collectSelected(menu).filter { it.isPhoto || it.isVideo }
        if (media.isNotEmpty()) SaveSelectedFilesHelper.save(menu.fragment, media)
        menu.clearSelection.run()
    }

    private fun requestStoragePermissionIfNeeded(parent: Activity): Boolean {
        if (Build.VERSION.SDK_INT >= 23 && (Build.VERSION.SDK_INT <= 28 || BuildVars.NO_SCOPED_STORAGE) &&
            parent.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            parent.requestPermissions(
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                BasePermissionsActivity.REQUEST_CODE_EXTERNAL_STORAGE,
            )
            return true
        }
        return false
    }
}
