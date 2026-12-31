package tw.nekomimi.nekogram.folder

import org.telegram.tlgen.*

import org.telegram.messenger.AccountInstance
import org.telegram.messenger.ChatObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesController.DialogFilter
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.FilterTabsView
import org.telegram.ui.DialogsActivity
import tw.nekomimi.nekogram.NekoConfig
import tw.nekomimi.nekogram.folder.FolderGroupsLogic.Group
import tw.nekomimi.nekogram.helpers.HiddenChatsHelper
import xyz.nextalone.nagram.NaConfig

/**
 * Folder groups (entinyGram 77e51200): one tab standing for several folders. As a filter it lists
 * every chat any of its folders lists, each chat once (the chat list is built by testing every
 * dialog once against [includesDialog]). [selected] is the folder of the group shown right now,
 * or the group itself for the combined list.
 */
class FolderGroupFilter(val group: Group, val children: List<DialogFilter>) : DialogFilter() {
    var selected: DialogFilter = this
        private set
    private var explicit: Map<Long, List<DialogFilter>> = emptyMap()
    private var rules: List<DialogFilter> = emptyList()
    private var indexedAccount = -1

    init {
        id = group.id
        localId = Int.MAX_VALUE + id
        name = group.name
        emoticon = "\uD83D\uDCC1"
        color = -1
        updateFlags()
    }

    private fun updateFlags() {
        flags = children.fold(0) { result, child -> result or child.flags } and
            (MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_READ or MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_MUTED)
        if (children.all { it.flags and MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_ARCHIVED != 0 }) {
            flags = flags or MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_ARCHIVED
        }
    }

    fun select(filterId: Int) {
        selected = FolderGroupsLogic.pickChild(children, filterId, { it.id }, { it.locked }) ?: this
    }

    /** Builds the lookup [includesDialog] uses; called before each sort of the list. */
    fun prepare(account: Int) {
        updateFlags()
        val index = FolderGroupsLogic.index(
            children,
            isLocked = { it.locked },
            isRule = { it.flags and MessagesController.DIALOG_FILTER_FLAG_ALL_CHATS != 0 },
            picked = { it.alwaysShow },
            excluded = { it.neverShow },
        )
        explicit = index.first
        rules = index.second
        indexedAccount = account
    }

    override fun includesDialog(accountInstance: AccountInstance, dialogId: Long, d: TLGen_Dialog, ignoreRead: Boolean): Boolean {
        val indexed = indexedAccount == accountInstance.currentAccount
        return FolderGroupsLogic.includes(if (indexed) explicit[dialogId] else null, if (indexed) rules else children) {
            !it.locked && it.includesDialog(accountInstance, dialogId, d, ignoreRead)
        }
    }

    override fun alwaysShow(currentAccount: Int, dialog: TLGen_Dialog?): Boolean {
        if (dialog == null) return false
        val account = AccountInstance.getInstance(currentAccount)
        val did = account.messagesController.getUnreadListDialogId(dialog)
        return children.any {
            !it.locked && (it.alwaysShow(currentAccount, dialog) ||
                it.flags and MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_READ == 0 && it.includesDialog(account, did, dialog))
        }
    }
}

/**
 * The main chat list's tabs with folder groups: [tabs] replaces the account's folder list as the
 * list the tab ids index. Made by [create] only while the feature is on and a group exists, so with
 * no group the chat list keeps using the plain folder list.
 */
class FolderGroupTabs private constructor(
    private val account: Int,
    @JvmField val tabs: ArrayList<DialogFilter>,
    private val groups: List<FolderGroupFilter>,
) {
    private var shown: FolderGroupFilter? = null
    private var childTabs: FilterTabsView? = null
    private val lastCounts = IntArray(groups.sumOf { it.children.size })
    private var lastSize = -1

    /** Stops sorting groups of this list that no page shows any more. */
    fun releaseInactive(active: DialogFilter?) {
        val controller = MessagesController.getInstance(account)
        val slots = controller.selectedDialogFilter
        for (i in slots.indices) {
            val filter = slots[i]
            if (filter !== active && filter is FolderGroupFilter && filter in groups) {
                controller.selectDialogFilter(null, i)
            }
        }
    }

    /** The tab of a folder or group id, selecting the folder inside its group; -1 if none. */
    fun selectFolder(id: Int): Int {
        for ((index, tab) in tabs.withIndex()) {
            if (tab is FolderGroupFilter && (tab.id == id || tab.children.any { it.id == id })) {
                tab.select(id)
                return index
            }
            if (tab.id == id) return index
        }
        return -1
    }

    fun editGroup(host: DialogsActivity, index: Int): Boolean {
        val tab = tabs.getOrNull(index) as? FolderGroupFilter ?: return false
        host.presentFragment(FolderGroupEditor(account, tab.group, tab.name))
        return true
    }

    /** Counts the unread chats of each group, each chat once. */
    fun updateCounters(force: Boolean) {
        if (NaConfig.ignoreFolderCount.Bool()) return
        val instance = AccountInstance.getInstance(account)
        val controller = instance.messagesController
        val dialogs = controller.allDialogs
        var changed = force || lastSize != dialogs.size
        lastSize = dialogs.size
        var index = 0
        for (group in groups) {
            for (child in group.children) {
                if (lastCounts[index] != child.unreadCount) changed = true
                lastCounts[index++] = child.unreadCount
            }
        }
        if (!changed) return
        for (group in groups) group.prepare(account)
        val ignoreMuted = NekoConfig.ignoreMutedCount.Bool()
        val counts = FolderGroupsLogic.countUnread(dialogs, groups, counts = { dialog ->
            when {
                dialog !is TLGen_Dialog_dialog && dialog !is TLGen_Dialog_dialogCommunity -> false
                !controller.isDialogUnreadForList(dialog) -> false
                dialog is TLGen_Dialog_dialogCommunity && controller.getChat(-dialog.id)
                    ?.let { !ChatObject.isCommunityCollapsedInDialogs(it) } == true -> false
                HiddenChatsHelper.isInvisibleDialog(account, dialog.id) -> false
                HiddenChatsHelper.isInvisibleDialog(account, controller.getUnreadListDialogId(dialog)) -> false
                ignoreMuted && controller.isDialogMuted(dialog.id, 0) -> false
                else -> true
            }
        }) { group, dialog -> group.includesDialog(instance, controller.getUnreadListDialogId(dialog), dialog, false) }
        for (j in groups.indices) groups[j].unreadCount = counts[j]
        childTabs?.checkTabsCounter()
    }

    /** The row of a group's folders under the tabs, or null when the tab at [index] is no group. */
    fun childBar(host: DialogsActivity, parent: FilterTabsView, index: Int, onSelect: Runnable): FilterTabsView? {
        val group = tabs.getOrNull(index) as? FolderGroupFilter
        if (group == null) {
            shown = null
            childTabs = null
            return null
        }
        val selected = FolderGroupsLogic.childTabId(group.children.indexOf(group.selected))
        if (shown === group) {
            if (childTabs?.getCurrentTabId() != selected) childTabs?.selectTabWithId(selected, 1f)
            return childTabs
        }
        shown = group
        val bar = object : FilterTabsView(parent.context, host.getResourceProvider()) {
            // the "hide All chats tab" toggle rebuilds a list from the account's folders: not this row's
            override fun toggleAllTabs(show: Boolean) {}
        }
        bar.clipToPill = false
        bar.setTabsHeight(CHILD_HEIGHT)
        bar.setDelegate(object : FilterTabsView.FilterTabsViewDelegate {
            override fun canPerformActions(): Boolean {
                val delegate = parent.getDelegate()
                val actionBar = host.getActionBar()
                return shown === group && delegate != null && delegate.canPerformActions() && parent.isEnabled() && !parent.isAnimatingIndicator() &&
                    !parent.isEditing() && (actionBar == null || !actionBar.isActionModeShowed() && !actionBar.isSearchFieldVisible())
            }

            override fun isTabMenuVisible() = parent.getDelegate()?.isTabMenuVisible() ?: false
            override fun onDeletePressed(id: Int) {}
            override fun onPageReorder(fromId: Int, toId: Int) {}
            override fun onPageScrolled(progress: Float) {}
            override fun onSamePageSelected() = host.scrollToTop(true, false)
            override fun getTabCounter(tabId: Int): Int {
                if (NaConfig.ignoreFolderCount.Bool()) return 0
                return group.children.getOrNull(FolderGroupsLogic.childIndexOfTab(tabId, group.children.size))?.unreadCount ?: 0
            }

            override fun onPageSelected(tab: FilterTabsView.Tab, forward: Boolean) {
                if (shown !== group) return
                group.select(group.children.getOrNull(FolderGroupsLogic.childIndexOfTab(tab.id, group.children.size))?.id ?: group.id)
                onSelect.run()
            }

            override fun didSelectTab(tabView: FilterTabsView.TabView, selected: Boolean): Boolean {
                val child = group.children.getOrNull(FolderGroupsLogic.childIndexOfTab(tabView.id, group.children.size)) ?: return editGroup(host, index)
                return !child.locked && parent.getDelegate()?.showFolderMenu(tabView, child) == true
            }
        })
        bar.addTab(0, group.localId, getString(R.string.FilterAllChatsShort), "\uD83D\uDCAC", null, false, false, false)
        for ((position, child) in group.children.withIndex()) {
            bar.addTab(position + 1, child.localId, child.name, child.emoticon ?: "\uD83D\uDCAC",
                child.entities, child.title_noanimate, false, false)
        }
        bar.finishAddingTabs(false)
        bar.selectTabWithId(selected, 1f)
        childTabs = bar
        return bar
    }

    companion object {
        const val CHILD_HEIGHT = 40

        /** The filter a page of this tab lists: the folder picked inside a group, else the tab's own. */
        @JvmStatic
        fun page(filter: DialogFilter): DialogFilter = (filter as? FolderGroupFilter)?.selected ?: filter

        /** The folder list as the tabs show it, for menus and previews outside the chat list. */
        @JvmStatic
        @JvmOverloads
        fun forDisplay(account: Int, filters: List<DialogFilter>, counters: Boolean = true): List<DialogFilter> {
            val grouped = create(account, filters, null) ?: return filters
            if (counters) grouped.updateCounters(true)
            return grouped.tabs
        }

        /** The tab to show after the tabs were rebuilt: [old]'s folder, else one of its group's, else All chats. */
        @JvmStatic
        fun restoreIndex(tabs: List<DialogFilter>, grouped: FolderGroupTabs?, old: DialogFilter?): Int {
            return FolderGroupsLogic.restoreIndex(
                tabs,
                old?.id ?: 0,
                (old as? FolderGroupFilter)?.children?.map { it.id },
                find = { id -> grouped?.selectFolder(id) ?: tabs.indexOfFirst { it.id == id } },
                isLocked = { it.locked },
                isDefault = { it.isDefault },
            )
        }

        /** The grouped tab list, or null while the feature is off or no group has two folders. */
        @JvmStatic
        fun create(account: Int, filters: List<DialogFilter>, previous: FolderGroupTabs?): FolderGroupTabs? {
            if (!NaConfig.folderGroups.Bool()) return null
            val definitions = FolderGroups.read(account)
            if (definitions.isEmpty()) return null
            val byId = filters.filter { !it.isDefault && !it.locked }.associateBy { it.id }
            val byChild = HashMap<Int, FolderGroupFilter>()
            val groups = ArrayList<FolderGroupFilter>()
            for (definition in definitions) {
                val children = definition.children.mapNotNull { byId[it] }
                if (children.size < 2) continue
                val group = FolderGroupFilter(definition, children)
                previous?.groups?.find { it.id == group.id }?.let { group.select(it.selected.id) }
                groups.add(group)
                for (child in children) byChild[child.id] = group
            }
            if (groups.isEmpty()) return null
            val tabs = ArrayList(FolderGroupsLogic.tabs(filters, { it.id }) { byChild[it] })
            return FolderGroupTabs(account, tabs, groups)
        }
    }
}
