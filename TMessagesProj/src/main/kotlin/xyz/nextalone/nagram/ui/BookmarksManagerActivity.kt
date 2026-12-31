/*
 * Ported from entinyGram (https://github.com/entinyGram/android), src/fork/ui/BookmarksManagerActivity.kt
 * ("entiny: inspired by NagramX bookmarks", master switch and non-empty categories from 13.4.0),
 * with the parts of entinyGram's SettingsPageActivity it relies on (simple glass header, sectioned
 * list, addSearch) and its ChipsRow (src/fork/ui/RecentChatsActivity.kt).
 * Copyright (c) 2026 Oleksii Kulinich, see the entinyGram LICENSE (GPL).
 * Nagram glue: the master switch is NaConfig.bookmarksEnabled; there is no side drawer to refresh
 * (the main ⋮ menu reads the switch when it opens) and no settings search registry.
 */
package xyz.nextalone.nagram.ui

import org.telegram.tlgen.*

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.ActionBarMenuItem
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Components.UniversalFragment
import xyz.nextalone.nagram.NaConfig
import xyz.nextalone.nagram.helper.BookmarksHelper
import java.util.Locale

// entiny: inspired by NagramX bookmarks
class BookmarksManagerActivity : UniversalFragment() {

    private var query = ""
    private var tab = TAB_ALL
    private var chips: ChipsRow? = null
    private var searchAction: ActionBarMenuItem? = null
    private var clearAction: ActionBarMenuItem? = null
    private var actionsAvailable: Boolean? = null
    private val rows = HashMap<Int, Long>()

    override fun getTitle(): CharSequence = getString(R.string.InuBookmarks)

    // ---------------------------------------------------------------- entinyGram SettingsPageActivity glue

    @Suppress("OVERRIDE_DEPRECATION")
    override fun isSupportEdgeToEdge(): Boolean = true

    override fun useSimpleActionBar(): Boolean = true

    override fun getListViewForSimpleGlass(): RecyclerListView? = listView

    private fun addSearch(
        id: Int = 0,
        locale: Locale = Locale.getDefault(),
        trim: Boolean = false,
        onExpand: ((Boolean) -> Unit)? = null,
        onQuery: (String) -> Unit,
    ): ActionBarMenuItem {
        val item = simpleActionBar.createMenu().addItem(id, R.drawable.outline_header_search).setIsSearchField(true)
        item.setSearchFieldHint(LocaleController.getString(R.string.Search))
        item.setActionBarMenuItemSearchListener(object : ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            override fun onSearchExpand() {
                onExpand?.invoke(true)
            }

            override fun onSearchCollapse() {
                onExpand?.invoke(false)
            }

            override fun onTextChanged(editText: EditText) {
                val text = editText.text.toString()
                onQuery((if (trim) text.trim() else text).lowercase(locale))
            }
        })
        return item
    }

    // ---------------------------------------------------------------- entinyGram BookmarksManagerActivity

    override fun createView(context: Context): View {
        setHasOwnBackground(true)
        return super.createView(context).also {
            listView.setSections()
            listView.setSectionsDrawBackground(true)
            listView.clipToPadding = false
            listView.setOnItemClickListener { view, position, x, y ->
                val item = listView.adapter.getItem(position) ?: return@setOnItemClickListener
                onClick(item, view, position, x, y)
                listView.adapter.update(true)
            }
            searchAction = addSearch(MENU_SEARCH, trim = true, onExpand = { expanded ->
                if (!expanded && query.isNotEmpty()) {
                    query = ""
                    listView?.adapter?.update(false)
                }
            }) { text ->
                query = text
                listView?.adapter?.update(false)
            }
            clearAction = simpleActionBar.createMenu().addItem(MENU_CLEAR, R.drawable.msg_delete)
            actionsAvailable = null
            updateActions(NaConfig.bookmarksEnabled.Bool() && BookmarksHelper.counts(currentAccount).isNotEmpty())
            simpleActionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
                override fun onItemClick(id: Int) {
                    when (id) {
                        -1 -> finishFragment()
                        MENU_CLEAR -> confirmClear()
                    }
                }
            })
        }
    }

    override fun onResume() {
        super.onResume()
        listView?.adapter?.update(false)
        if (NaConfig.bookmarksEnabled.Bool()) loadBookmarkPeers()
    }

    private fun loadBookmarkPeers() {
        val account = currentAccount
        val storage = MessagesStorage.getInstance(account)
        val controller = MessagesController.getInstance(account)
        storage.storageQueue.postRunnable {
            val ids = BookmarksHelper.counts(account).keys
            val userIds = ArrayList(ids.filter { DialogObject.isUserDialog(it) && controller.getUser(it) == null })
            val chatIds = ids.filter { DialogObject.isChatDialog(it) && controller.getChat(-it) == null }.map { -it }
            val users = ArrayList<TLGen_User>()
            val chats = ArrayList<TLGen_Chat>()
            try {
                if (userIds.isNotEmpty()) storage.getUsersInternal(userIds, users)
                if (chatIds.isNotEmpty()) storage.getChatsInternal(chatIds.joinToString(","), chats)
            } catch (e: Exception) {
                FileLog.e(e)
            }
            AndroidUtilities.runOnUIThread {
                if (isFinished || currentAccount != account) return@runOnUIThread
                controller.putUsers(users, true)
                controller.putChats(chats, true)
                if (NaConfig.bookmarksEnabled.Bool()) listView?.adapter?.update(false)
            }
        }
    }

    private fun confirmClear() {
        val ctx = parentActivity ?: return
        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(getString(R.string.InuBookmarksClearAll))
            .setPositiveButton(getString(R.string.ClearButton).uppercase()) { _, _ ->
                BookmarksHelper.clearAll(currentAccount)
                listView?.adapter?.update(true)
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .makeRed(AlertDialog.BUTTON_POSITIVE)
            .show()
    }

    private fun updateActions(hasBookmarks: Boolean) {
        if (actionsAvailable == hasBookmarks) return
        actionsAvailable = hasBookmarks
        if (!hasBookmarks && searchAction?.isSearchFieldVisible2 == true) {
            query = ""
            simpleActionBar.closeSearchField()
        }
        val visibility = if (hasBookmarks) View.VISIBLE else View.GONE
        searchAction?.visibility = visibility
        clearAction?.visibility = visibility
    }

    private fun resolve(dialogId: Long): TLObject? {
        val controller = MessagesController.getInstance(currentAccount)
        return when {
            DialogObject.isChatDialog(dialogId) -> controller.getChat(-dialogId)
            DialogObject.isUserDialog(dialogId) -> controller.getUser(dialogId)
            else -> null
        }
    }

    private fun tabOf(obj: TLObject): Int = when {
        obj is TLGen_Chat && ChatObject.isChannel(obj) && !obj.megagroup -> TAB_CHANNELS
        obj is TLGen_Chat -> TAB_GROUPS
        obj is TLGen_User && obj.bot -> TAB_BOTS
        else -> TAB_USERS
    }

    private fun titleOf(obj: TLObject): String = when (obj) {
        is TLGen_Chat -> obj.title ?: ""
        is TLGen_User -> UserObject.getUserName(obj)
        else -> ""
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        rows.clear()
        val enabled = NaConfig.bookmarksEnabled.Bool()
        items.add(UItem.asRippleCheck(TOGGLE_MASTER, getString(R.string.Enable)).setChecked(enabled))
        items.add(UItem.asShadow(null))
        if (!enabled) {
            updateActions(false)
            return
        }

        val counts = BookmarksHelper.counts(currentAccount)
        updateActions(counts.isNotEmpty())
        val all = counts.keys.map { id -> id to resolve(id) }
        val byTab = all.groupBy { (_, peer) -> peer?.let(::tabOf) ?: TAB_ALL }.filterKeys { it != TAB_ALL }
        if (byTab.size < 2 || tab != TAB_ALL && tab !in byTab) tab = TAB_ALL
        if (byTab.size > 1) {
            val ctx = context ?: return
            val chipsRow = chips ?: ChipsRow(ctx).also { chips = it }
            val tabs = TAB_LABELS.indices.filter { it == TAB_ALL || it in byTab }
            val labels = tabs.map { id ->
                val size = if (id == TAB_ALL) all.size else byTab.getValue(id).size
                "${getString(TAB_LABELS[id])} ($size)"
            }
            chipsRow.bind(labels, tabs.indexOf(tab)) { index ->
                tab = tabs[index]
                listView?.adapter?.update(true)
            }
            items.add(UItem(UniversalAdapter.VIEW_TYPE_CUSTOM, true).also { it.view = chipsRow; it.intValue = 52 })
            items.add(UItem.asShadow(null))
        }

        val selected = if (tab == TAB_ALL) all else byTab.getValue(tab)
        for ((dialogId, obj) in selected) {
            if (query.isNotEmpty() && !(obj?.let(::titleOf) ?: dialogId.toString()).lowercase(Locale.getDefault()).contains(query)) continue

            val id = ROW_BASE + rows.size
            rows[id] = dialogId
            val row = obj?.let { UItem.asProfileCell(it) } ?: UItem.asButton(id, dialogId.toString())
            row.id = id
            items.add(row)
        }
        if (rows.isEmpty()) items.add(UItem.asShadow(getString(R.string.InuBookmarksEmpty)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == TOGGLE_MASTER) {
            // entinyGram: InuConfig.BOOKMARKS_ENABLED.toggle()
            val enabled = !NaConfig.bookmarksEnabled.Bool()
            NaConfig.bookmarksEnabled.setConfigBool(enabled)
            if (enabled) loadBookmarkPeers()
            (view as? TextCheckCell)?.apply {
                setChecked(enabled)
                setBackgroundColorAnimated(
                    enabled,
                    Theme.getColor(if (enabled) Theme.key_windowBackgroundChecked else Theme.key_windowBackgroundUnchecked),
                )
            }
            return
        }
        if (chips != null && item.view === chips) {
            chips?.tap(x)
            return
        }
        val dialogId = rows[item.id] ?: return
        presentFragment(BookmarksActivity(dialogId))
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        val dialogId = rows[item.id] ?: return false
        ItemOptions.makeOptions(this, view)
            .add(R.drawable.msg_delete, getString(R.string.Remove), true) {
                if (!BookmarksHelper.removeForChat(currentAccount, dialogId)) return@add
                listView?.adapter?.update(true)
            }
            .show()
        return true
    }

    companion object {
        private const val TAB_ALL = 0
        private const val TAB_CHANNELS = 1
        private const val TAB_GROUPS = 2
        private const val TAB_USERS = 3
        private const val TAB_BOTS = 4
        private const val TOGGLE_MASTER = 1
        private const val ROW_BASE = 30_000
        private val TAB_LABELS = intArrayOf(
            R.string.FilterAllChats, R.string.FilterChannels, R.string.FilterGroups,
            R.string.InuRecentChatsUsers, R.string.FilterBots,
        )

        // entinyGram: InuUtils.generateId(); any ids that do not clash with the back button (-1)
        private const val MENU_SEARCH = 1
        private const val MENU_CLEAR = 2
    }
}

// entinyGram src/fork/ui/RecentChatsActivity.kt
internal class ChipsRow(context: Context) : HorizontalScrollView(context) {
    private val row = LinearLayout(context)

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
        addView(row, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
    }

    private var onSelect: ((Int) -> Unit)? = null

    // entiny: the list swallows touches on non-selectable rows, so taps arrive through the item click with row coordinates
    fun tap(x: Float): Boolean {
        val px = x + scrollX
        for (i in 0 until row.childCount) {
            val chip = row.getChildAt(i)
            if (px >= chip.left && px <= chip.right) {
                onSelect?.invoke(i)
                return true
            }
        }
        return false
    }

    fun bind(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        this.onSelect = onSelect
        row.removeAllViews()
        labels.forEachIndexed { index, text ->
            val chip = TextView(context)
            chip.text = text
            chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            chip.gravity = Gravity.CENTER
            chip.setPadding(dp(14f), 0, dp(14f), 0)
            val on = index == selected
            chip.setTextColor(Theme.getColor(if (on) Theme.key_windowBackgroundWhiteBlueText else Theme.key_windowBackgroundWhiteGrayText))
            chip.background = GradientDrawable().apply {
                cornerRadius = dp(18f).toFloat()
                setColor(if (on) Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText), 0.15f) else 0)
            }
            chip.setOnClickListener { onSelect(index) }
            row.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f)).apply { rightMargin = dp(4f) })
        }
    }

    private fun dp(value: Float): Int = AndroidUtilities.dp(value)
}
