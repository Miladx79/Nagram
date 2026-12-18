package tw.nekomimi.nekogram.folder

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController.DialogFilter
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.Switch
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Components.UniversalFragment
import org.telegram.ui.FiltersSetupActivity
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import tw.nekomimi.nekogram.folder.FolderGroupsLogic.Group

/**
 * "Manage folder groups" (entinyGram 77e51200 FolderGroupsActivity): the account's folder groups,
 * a button to make one, and the folder list editor.
 */
class FolderGroupsActivity : UniversalFragment() {
    private val rows = HashMap<Int, TextCell>()

    override fun getTitle(): CharSequence = getString(R.string.FolderGroupsManage)

    override fun onResume() {
        super.onResume()
        listView?.adapter?.update(false)
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val byId = messagesController.dialogFilters.associateBy { it.id }
        val canCreate = FolderGroups.available(currentAccount, null).size >= 2
        items.add(UItem.asButton(CREATE, R.drawable.msg_add, getString(R.string.FolderGroupCreate)).setEnabled(canCreate))
        items.add(UItem.asButton(EDIT_FOLDERS, R.drawable.msg_edit, getString(R.string.FilterEditAll)))
        items.add(UItem.asShadow(getString(if (canCreate) R.string.FolderGroupsInfo else R.string.FolderGroupNeedFolders)))
        val groups = FolderGroups.read(currentAccount)
        for ((position, group) in groups.withIndex()) {
            val names = group.children.mapNotNull { byId[it] }.joinToString(", ") { it.name }
            val row = rows.getOrPut(group.id) { TextCell(context, resourceProvider) }
            row.heightDp = 60
            row.setTextAndIcon(group.name, R.drawable.settings_folders, position < groups.size - 1)
            row.setSubtitle(names)
            row.background = Theme.getSelectorDrawable(true)
            row.setOnClickListener { presentFragment(FolderGroupEditor(currentAccount, group, group.name)) }
            items.add(UItem.asCustom(GROUP_BASE - group.id, row).also { it.intValue = 60; it.`object` = group })
        }
        if (groups.isNotEmpty()) items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            CREATE -> {
                if (FolderGroups.available(currentAccount, null).size < 2) return
                showNameDialog(this, getString(R.string.FolderGroupCreate), null) { name ->
                    presentFragment(FolderGroupEditor(currentAccount, null, name))
                }
            }
            EDIT_FOLDERS -> presentFragment(FiltersSetupActivity())
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean = false

    companion object {
        private const val CREATE = 1
        private const val EDIT_FOLDERS = 2
        private const val GROUP_BASE = 1000

        /** A one-line name prompt; [onDone] gets the trimmed name, an empty one keeps it open. */
        fun showNameDialog(fragment: BaseFragment, title: CharSequence, initial: CharSequence?, onDone: (String) -> Unit) {
            val context = fragment.parentActivity ?: return
            val resourcesProvider = fragment.resourceProvider
            val editText = EditTextBoldCursor(context).apply {
                background = null
                setLineColors(
                    Theme.getColor(Theme.key_dialogInputField, resourcesProvider),
                    Theme.getColor(Theme.key_dialogInputFieldActivated, resourcesProvider),
                    Theme.getColor(Theme.key_text_RedBold, resourcesProvider),
                )
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider))
                setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider))
                setHintText(getString(R.string.GroupName))
                maxLines = 1
                setLines(1)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                setSingleLine(true)
                imeOptions = EditorInfo.IME_ACTION_DONE
                gravity = Gravity.LEFT or Gravity.TOP
                setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider))
                setCursorSize(dp(20f))
                setCursorWidth(1.5f)
                setPadding(0, dp(4f), 0, 0)
                if (initial != null) {
                    setText(initial)
                    selectAll()
                }
            }
            val container = FrameLayout(context)
            container.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 36f, Gravity.TOP, 24f, 6f, 24f, 0f))
            val dialog = AlertDialog.Builder(context, resourcesProvider)
                .setTitle(title)
                .setView(container)
                .setPositiveButton(getString(R.string.OK), null)
                .setNegativeButton(getString(R.string.Cancel), null)
                .create()
            val submit = {
                val value = editText.text?.toString()?.trim().orEmpty()
                if (value.isEmpty()) {
                    AndroidUtilities.shakeViewSpring(editText, -6f)
                } else {
                    dialog.dismiss()
                    onDone(value)
                }
            }
            editText.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    submit()
                    true
                } else {
                    false
                }
            }
            dialog.setOnShowListener {
                editText.requestFocus()
                AndroidUtilities.showKeyboard(editText)
            }
            fragment.showDialog(dialog)
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setOnClickListener { submit() }
        }
    }
}

/**
 * One folder group: its name, which folders it holds (at least two) in their tab order, and
 * removing it. Folders already in another group, locked folders and All chats are not offered.
 */
class FolderGroupEditor(account: Int, private val original: Group?, private var name: String) : UniversalFragment() {
    init {
        currentAccount = account
    }

    private val owner = userConfig.clientUserId
    private val folders = FolderGroups.available(account, original).associateBy { it.id }
    private val selected = original?.children.orEmpty().filterTo(HashSet()) { it in folders }
    private var order = (original?.children.orEmpty() + folders.keys).distinct().filter { it in folders }
    private val rows = HashMap<Int, FolderRow>()
    private var section = -1
    private var saveButton: ButtonWithCounterView? = null

    override fun getTitle(): CharSequence = name

    override fun createView(context: Context): View {
        rows.clear()
        val view = super.createView(context)
        val button = ButtonWithCounterView(context, true, resourceProvider).setRound()
        button.setText(getString(R.string.Save), false)
        button.setOnClickListener { saveGroup() }
        saveButton = button
        val bottom = FrameLayout(context)
        bottom.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider))
        bottom.addView(button, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48f, Gravity.FILL, 14f, 10f, 14f, 10f))
        contentView.addView(bottom, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 68, Gravity.BOTTOM))
        listView.setPadding(0, 0, 0, dp(68f))
        listView.clipToPadding = false
        updateSaveButton(false)
        listView.setReorderLongPressEnabled(false)
        listView.listenReorder { id, items ->
            if (id != section) return@listenReorder
            val reordered = items.mapNotNull { it.`object` as? Int }
            if (reordered.size == order.size) order = reordered
        }
        listView.allowReorder(true)
        return view
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asButton(RENAME, getString(R.string.GroupName), name))
        items.add(UItem.asShadow(getString(R.string.FolderGroupChoose)))
        section = adapter.reorderSectionStart()
        for (id in order) items.add(folderRow(folders.getValue(id)))
        adapter.reorderSectionEnd()
        if (original != null) {
            items.add(UItem.asShadow(null))
            items.add(UItem.asButton(DELETE, R.drawable.msg_delete, getString(R.string.FolderGroupDelete)).red())
        }
        items.add(UItem.asShadow(null))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun folderRow(filter: DialogFilter): UItem {
        val row = rows.getOrPut(filter.id) {
            FolderRow(context).apply {
                bind(filter.name, FolderIconHelper.getTabIcon(filter.emoticon))
                setOnClickListener { toggle(filter.id) }
                setOnReorderTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        val holder = listView.findContainingViewHolder(this)
                        if (holder != null) listView.itemTouchHelper?.startDrag(holder)
                    }
                    false
                }
            }
        }
        row.setChecked(filter.id in selected)
        return UItem.asCustom(FOLDER_BASE + filter.id, row).also {
            it.intValue = 50
            it.`object` = filter.id
        }
    }

    private fun toggle(id: Int) {
        if (!selected.add(id)) selected.remove(id)
        rows[id]?.setChecked(id in selected)
        updateSaveButton(true)
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            RENAME -> FolderGroupsActivity.showNameDialog(this, getString(R.string.GroupName), name) { value ->
                name = value
                actionBar?.setTitle(name)
                listView.adapter.update(true)
            }
            DELETE -> confirmDelete()
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean = false

    private fun updateSaveButton(animated: Boolean) {
        val button = saveButton ?: return
        button.setCount(selected.size, animated)
        button.isEnabled = selected.size >= 2
    }

    private fun saveGroup() {
        if (selected.size < 2) return
        if (FolderGroups.save(currentAccount, owner, original, name, order.filter { it in selected })) {
            finishFragment()
        } else {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.FolderGroupChanged)).show()
        }
    }

    private fun confirmDelete() {
        val group = original ?: return
        val dialog = AlertDialog.Builder(context, resourceProvider)
            .setTitle(group.name)
            .setMessage(getString(R.string.FolderGroupDeleteInfo))
            .setNegativeButton(getString(R.string.Cancel), null)
            .setPositiveButton(getString(R.string.Delete)) { _, _ ->
                FolderGroups.delete(currentAccount, owner, group)
                finishFragment()
            }.create()
        showDialog(dialog)
        (dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE) as? TextView)
            ?.setTextColor(Theme.getColor(Theme.key_text_RedBold, resourceProvider))
    }

    /** A folder row: drag handle, folder icon, name and a switch (entinyGram MenuOrderRow). */
    private class FolderRow(context: Context) : FrameLayout(context) {
        private val handle: ImageView
        private val icon: ImageView
        private val text: TextView
        private val switch: Switch

        init {
            setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
            foreground = Theme.getSelectorDrawable(false)
            val rtl = LocaleController.isRTL
            handle = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageResource(R.drawable.list_reorder)
                colorFilter = PorterDuffColorFilter(Theme.getColor(Theme.key_stickers_menu), PorterDuff.Mode.MULTIPLY)
                contentDescription = getString(R.string.FilterReorder)
                isClickable = true
            }
            addView(handle, LayoutHelper.createFrame(48, 48f, (if (rtl) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL, 4f, 0f, 4f, 0f))
            icon = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                colorFilter = PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY)
            }
            addView(icon, LayoutHelper.createFrame(24, 24f, (if (rtl) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL, 60f, 0f, 60f, 0f))
            text = TextView(context).apply {
                setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
                textSize = 16f
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
                gravity = (if (rtl) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL
            }
            addView(text, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(),
                (if (rtl) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL,
                if (rtl) 76f else 96f, 0f, if (rtl) 96f else 76f, 0f))
            switch = Switch(context).apply {
                setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite)
                isClickable = false
                isFocusable = false
            }
            addView(switch, LayoutHelper.createFrame(37, 24f, (if (rtl) Gravity.LEFT else Gravity.RIGHT) or Gravity.CENTER_VERTICAL, 22f, 0f, 22f, 0f))
        }

        fun bind(label: CharSequence, iconRes: Int) {
            icon.setImageResource(iconRes)
            text.text = label
        }

        fun setChecked(checked: Boolean) {
            switch.setChecked(checked, isAttachedToWindow)
        }

        fun setOnReorderTouchListener(listener: OnTouchListener) {
            handle.setOnTouchListener(listener)
        }
    }

    companion object {
        private const val RENAME = 1
        private const val DELETE = 2
        private const val FOLDER_BASE = 10000
    }
}
