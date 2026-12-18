package xyz.nextalone.nagram.helper

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ActionBar.ThemeBind
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Components.BulletinFactory
import xyz.nextalone.nagram.NaConfig
import java.io.ByteArrayOutputStream
import java.io.InputStream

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

    // ---- proxy list tools (entinyGram 131b25a8): sort order + TXT import/export, all behind NaConfig.proxyListTools (off by default) ----

    private const val OPEN_FILE = 27401
    private const val SAVE_FILE = 27402
    private const val MAX_FILE_BYTES = 2 * 1024 * 1024

    @JvmStatic
    fun toolsEnabled(): Boolean = NaConfig.proxyListTools.Bool()

    /** List order "Date added" chosen (only meaningful while the tools are on). */
    @JvmStatic
    fun sortByDate(): Boolean = toolsEnabled() && NaConfig.proxySortByDate.Bool()

    @JvmStatic
    fun sortLabel(): String = LocaleController.getString(if (sortByDate()) R.string.ProxySortAdded else R.string.ProxySortPing)

    @JvmStatic
    fun chooseSort(fragment: BaseFragment, refresh: Runnable) {
        val activity = fragment.parentActivity ?: return
        val options = arrayOf<CharSequence>(LocaleController.getString(R.string.ProxySortPing), LocaleController.getString(R.string.ProxySortAdded))
        fragment.showDialog(AlertDialog.Builder(activity)
            .setTitle(LocaleController.getString(R.string.SortBy))
            .setItems(options) { _, index ->
                val byDate = index == 1
                if (NaConfig.proxySortByDate.Bool() != byDate) {
                    NaConfig.proxySortByDate.setConfigBool(byDate)
                }
                refresh.run()
            }.create())
    }

    /** Opens the system picker for a TXT list to import ([save] false) or a place to export to ([save] true). */
    @JvmStatic
    fun pickFile(fragment: BaseFragment, save: Boolean) {
        val intent = Intent(if (save) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            if (save) putExtra(Intent.EXTRA_TITLE, "proxies.txt")
        }
        try {
            fragment.startActivityForResult(intent, if (save) SAVE_FILE else OPEN_FILE)
        } catch (e: Exception) {
            FileLog.e(e)
            BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(R.string.ErrorOccurred)).show()
        }
    }

    private class FileTooLarge : Exception()

    private fun readText(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (bytes.size() + count > MAX_FILE_BYTES) throw FileTooLarge()
            bytes.write(buffer, 0, count)
        }
        return bytes.toString("UTF-8")
    }

    /** Result of [pickFile]; reads or writes on a background queue, reports on the UI thread. */
    @JvmStatic
    fun onFileResult(fragment: BaseFragment, requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != OPEN_FILE && requestCode != SAVE_FILE) return
        if (resultCode != Activity.RESULT_OK) return
        val uri: Uri = data?.data ?: return
        if (uri.scheme != "content") return
        val resolver = (fragment.parentActivity ?: return).contentResolver
        val export = if (requestCode == SAVE_FILE) SharedConfig.getProxyList().map { it.settings.link } else null
        Utilities.globalQueue.postRunnable {
            val outcome = runCatching {
                if (export != null) {
                    checkNotNull(runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull() ?: resolver.openOutputStream(uri)).bufferedWriter(Charsets.UTF_8).use { writer ->
                        for (link in export) {
                            writer.write(link)
                            writer.write("\n")
                        }
                    }
                    null
                } else {
                    checkNotNull(resolver.openInputStream(uri)).use { readText(it) }
                }
            }
            AndroidUtilities.runOnUIThread {
                if (fragment.isFinished || fragment.parentActivity == null) return@runOnUIThread
                outcome.fold({ text ->
                    if (text == null) {
                        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, LocaleController.getString(R.string.ProxyListExported)).show()
                    } else {
                        importFromText(fragment, text)
                    }
                }, {
                    FileLog.e(it)
                    val error = if (it is FileTooLarge) R.string.ImportFileTooLarge else R.string.ErrorOccurred
                    BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(error)).show()
                })
            }
        }
    }

    /**
     * Adds every proxy link found in an imported TXT file (one per line, CRLF/spaces/tabs and a BOM are fine;
     * a Base64 encoded list is accepted too). Links are parsed the same way as the stock clipboard import
     * ([SharedConfig.ProxyInfo.fromUrl]); repeated links are skipped and [SharedConfig.addProxy] keeps the
     * existing entry for a proxy that is already in the list. Used only by the file import of the tools.
     */
    private fun importFromText(fragment: BaseFragment, text: String) {
        var links = ProxyListLogic.extractLinks(text)
        if (links.isEmpty() && text.isNotBlank()) {
            links = runCatching {
                ProxyListLogic.extractLinks(String(android.util.Base64.decode(text.trim(), android.util.Base64.NO_PADDING), Charsets.UTF_8))
            }.getOrDefault(emptyList())
        }
        var broken = 0
        val proxies = ArrayList<SharedConfig.ProxyInfo>()
        for (link in links) {
            val info = runCatching { SharedConfig.ProxyInfo.fromUrl(link) }.getOrNull()
            if (info?.settings == null || !info.settings.isValid) {
                broken++
            } else {
                proxies.add(info)
            }
        }
        val unique = ProxyListLogic.dedupe(proxies, emptyList()) { it.settings }
        if (unique.isEmpty()) {
            BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(R.string.BrokenLink)).show()
            return
        }
        SharedConfig.loadProxyList()
        var added = 0
        // reversed: addProxy puts each new proxy on top, so the file's first line ends up first
        for (info in unique.asReversed()) {
            // addProxy returns the existing entry when the same proxy is already in the list
            if (SharedConfig.addProxy(info) === info) added++
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged)
        val message = LocaleController.formatString(R.string.ProxyListImported, added) +
            if (broken > 0) "\n" + LocaleController.getString(R.string.BrokenLink) + " ($broken)" else ""
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, message).show()
    }
}
