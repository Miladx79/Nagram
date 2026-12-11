package xyz.nextalone.nagram.helper

import android.content.Context
import android.content.Intent
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ActionBar.ThemeBind
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Components.BulletinFactory
import xyz.nextalone.nagram.NaConfig

/** Extra tools of the proxy list and the proxy editor. */
object ProxyListToolsHelper {

    @JvmStatic
    fun copyShareAllEnabled(): Boolean = NaConfig.proxyCopyShareAll.Bool()

    private fun links(list: List<SharedConfig.ProxyInfo>): String =
        list.joinToString("\n\n") { it.settings.link }

    /** Every proxy link of the list to the clipboard, one per paragraph. */
    @JvmStatic
    fun copyAll(fragment: BaseFragment, list: List<SharedConfig.ProxyInfo>) {
        if (list.isEmpty()) return
        if (AndroidUtilities.addToClipboard(links(list)) && AndroidUtilities.shouldShowClipboardToast()) {
            BulletinFactory.of(fragment).createCopyLinkBulletin().show()
        }
    }

    /** Every proxy link of the list to the system share sheet. */
    @JvmStatic
    fun shareAll(fragment: BaseFragment, list: List<SharedConfig.ProxyInfo>) {
        if (list.isEmpty()) return
        val activity = fragment.parentActivity ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, links(list))
        }
        val chooser = Intent.createChooser(intent, LocaleController.getString(R.string.ShareLinks))
        chooser.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        activity.startActivity(chooser)
    }

    /** "Connect right away" switch of the proxy editor, only when adding a new proxy; null otherwise. */
    @JvmStatic
    fun createConnectImmediatelyCell(context: Context, addingNewProxy: Boolean, onChange: Utilities.Callback<Boolean>): View? {
        if (!NaConfig.proxyConnectChoice.Bool() || !addingNewProxy) return null
        return TextCheckCell(context).apply {
            setTextAndCheck(LocaleController.getString(R.string.ProxyConnectImmediately), true, false)
            ThemeBind.selectorBackground(this, Theme.getSelectorDrawable(true), ThemeBind.of(Theme.key_windowBackgroundWhite), ThemeBind.of(Theme.key_listSelector))
            setOnClickListener {
                val checked = !isChecked
                isChecked = checked
                onChange.run(checked)
            }
        }
    }
}
