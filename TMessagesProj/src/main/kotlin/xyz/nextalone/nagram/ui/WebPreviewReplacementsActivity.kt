package xyz.nextalone.nagram.ui

// Ported from entinyGram (github.com/entinyGram/android, src/fork/ui/settings/WebPreviewReplacementsActivity.kt,
// patch feature/web-preview.patch, author alina sireneva).
// Glue only: Nagram's BasePreferencesActivity (UniversalFragment with sections + simple glass header) instead of the
// donor's SettingsPageActivity, fixed item ids instead of InuUtils.generateId(), NaConfig instead of InuConfig, and
// the list refresh after a click that the donor's SettingsPageActivity does for every page.

import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import xyz.nextalone.nagram.NaConfig
import xyz.nextalone.nagram.helper.WebPreviewHelper

class WebPreviewReplacementsActivity : BasePreferencesActivity() {
    private var replacements = WebPreviewHelper.load().toMutableList()

    override fun getTitle(): CharSequence = LocaleController.getString(R.string.WebPreviewReplacements)

    override fun useSimpleActionBar(): Boolean = true

    override fun onResume() {
        super.onResume()
        listView?.post { updateDisabledAlpha() }
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter?) {
        items.add(
            UItem.asRippleCheck(TOGGLE_ENABLED, LocaleController.getString(R.string.WebPreviewEnabled))
                .setChecked(NaConfig.webPreviewReplacementsEnabled.Bool())
        )
        items.add(UItem.asShadow(LocaleController.getString(R.string.WebPreviewReplacementsInfo)))

        items.add(
            UItem.asCheck(TOGGLE_ON_PASTE, LocaleController.getString(R.string.WebPreviewReplaceOnPaste))
                .setChecked(NaConfig.webPreviewReplaceOnPaste.Bool())
        )
        items.add(UItem.asShadow(null))

        for ((i, r) in replacements.withIndex()) {
            items.add(UItem.asButton(ITEM_BASE + i, r.pattern, r.replacement))
        }

        items.add(UItem.asShadow(null))
        items.add(UItem.asButton(BUTTON_ADD, R.drawable.msg_add, LocaleController.getString(R.string.WebPreviewAdd)))
        items.add(
            UItem.asButton(
                BUTTON_RESET,
                R.drawable.msg_reset,
                LocaleController.getString(R.string.WebPreviewReset)
            )
        )
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        handleClick(item, view)
        // the donor's SettingsPageActivity refreshes the list after every click
        listView?.adapter?.update(true)
    }

    private fun handleClick(item: UItem, view: View) {
        when (item.id) {
            TOGGLE_ENABLED -> {
                val new = NaConfig.webPreviewReplacementsEnabled.toggleConfigBool()
                (view as? TextCheckCell)?.setChecked(new)
                (view as? TextCheckCell)?.setBackgroundColorAnimated(
                    new,
                    Theme.getColor(if (new) Theme.key_windowBackgroundChecked else Theme.key_windowBackgroundUnchecked)
                )
                updateDisabledAlpha()
            }

            else -> {
                if (!NaConfig.webPreviewReplacementsEnabled.Bool()) return
                when (item.id) {
                    TOGGLE_ON_PASTE -> {
                        (view as? TextCheckCell)?.isChecked = NaConfig.webPreviewReplaceOnPaste.toggleConfigBool()
                    }

                    BUTTON_ADD -> showEditDialog(-1)
                    BUTTON_RESET -> {
                        WebPreviewHelper.resetToDefault()
                        replacements = WebPreviewHelper.DEFAULT_REPLACEMENTS.toMutableList()
                        listView.adapter.update(true)
                    }

                    else -> {
                        val idx = item.id - ITEM_BASE
                        if (idx in replacements.indices) {
                            showEditDialog(idx)
                        }
                    }
                }
            }
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        if (!NaConfig.webPreviewReplacementsEnabled.Bool()) return false
        val idx = item.id - ITEM_BASE
        if (idx !in replacements.indices) return false
        showDeleteDialog(idx, view)
        return true
    }

    private fun updateDisabledAlpha() {
        val list = listView ?: return
        val alpha = if (NaConfig.webPreviewReplacementsEnabled.Bool()) 1f else 0.5f
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            val pos = list.getChildAdapterPosition(child)
            val item = list.adapter.getItem(pos) ?: continue
            if (item.id != TOGGLE_ENABLED && item.viewType != UniversalAdapter.VIEW_TYPE_SHADOW) {
                child.alpha = alpha
            }
        }
    }

    private fun showEditDialog(index: Int) {
        val ctx = context ?: return
        val existing = if (index >= 0) replacements[index] else null

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
        }

        val patternInput = EditTextBoldCursor(ctx).apply {
            setCursorColor(getThemedColor(Theme.key_dialogTextBlack))
            background = Theme.createEditTextDrawable(
                ctx,
                getThemedColor(Theme.key_dialogInputField),
                getThemedColor(Theme.key_dialogInputFieldActivated),
            )
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            setHintTextColor(getThemedColor(Theme.key_dialogTextHint))
            hint = LocaleController.getString(R.string.WebPreviewPattern)
            setText(existing?.pattern ?: "")
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            textSize = 16f
        }
        container.addView(patternInput, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(8)
        })

        val replacementInput = EditTextBoldCursor(ctx).apply {
            setCursorColor(getThemedColor(Theme.key_dialogTextBlack))
            background = Theme.createEditTextDrawable(
                ctx,
                getThemedColor(Theme.key_dialogInputField),
                getThemedColor(Theme.key_dialogInputFieldActivated),
            )
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            setHintTextColor(getThemedColor(Theme.key_dialogTextHint))
            hint = LocaleController.getString(R.string.WebPreviewReplacement)
            setText(existing?.replacement ?: "")
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            textSize = 16f
        }
        container.addView(replacementInput, LinearLayout.LayoutParams(-1, -2))

        val title = if (existing != null)
            LocaleController.getString(R.string.WebPreviewEdit)
        else
            LocaleController.getString(R.string.WebPreviewAdd)

        val builder = AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(title)
            .setView(container)
            .setPositiveButton(LocaleController.getString(R.string.OK)) { _, _ ->
                val pattern = patternInput.text.toString().trim()
                val replacement = replacementInput.text.toString().trim()
                if (pattern.isEmpty()) return@setPositiveButton
                val r = WebPreviewHelper.Replacement(pattern, replacement)
                if (index >= 0) {
                    replacements[index] = r
                } else {
                    replacements.add(r)
                }
                WebPreviewHelper.save(replacements)
                listView.adapter.update(true)
            }
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)

        if (existing != null) {
            builder.setNeutralButton(LocaleController.getString(R.string.Delete)) { _, _ ->
                replacements.removeAt(index)
                WebPreviewHelper.save(replacements)
                listView.adapter.update(true)
            }
        }

        showDialog(builder.create())
    }

    private fun showDeleteDialog(index: Int, view: View) {
        ItemOptions.makeOptions(this, view)
            .setScrimViewBackground(listView.getClipBackground(view))
            .setLongPressSelectionEnabled(false)
            .add(R.drawable.msg_delete, LocaleController.getString(R.string.Delete)) {
                replacements.removeAt(index)
                WebPreviewHelper.save(replacements)
                listView.adapter.update(true)
            }.show()
    }

    companion object {
        private const val TOGGLE_ENABLED = 1
        private const val TOGGLE_ON_PASTE = 2
        private const val BUTTON_ADD = 3
        private const val BUTTON_RESET = 4
        private const val ITEM_BASE = 10000

        private fun dp(value: Int) = AndroidUtilities.dp(value.toFloat())
    }
}
