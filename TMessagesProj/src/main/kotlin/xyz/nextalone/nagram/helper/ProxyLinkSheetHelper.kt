package xyz.nextalone.nagram.helper

import android.app.Activity
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.Bulletin
import org.telegram.ui.Components.ButtonSpan
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.TableView
import org.telegram.ui.Components.TextHelper
import org.telegram.ui.Components.UndoView
import org.telegram.ui.LaunchActivity
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import org.telegram.utils.proxy.ProxySettings
import xyz.nextalone.nagram.NaConfig

/**
 * Sheet for an opened proxy link: the server is checked right away (ping, colored by speed; country and provider
 * when server info is on), and the proxy can be copied, saved to the list without connecting, or connected.
 */
object ProxyLinkSheetHelper {

    @JvmStatic
    fun show(activity: Activity?, settings: ProxySettings?): Boolean {
        if (!NaConfig.proxyLinkSheet.Bool() || activity == null || settings == null || !settings.isValid) return false

        val builder = BottomSheet.Builder(activity)
            .setApplyTopPadding(false)
            .setApplyBottomPadding(false)
        val dismiss = builder.dismissRunnable
        val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        builder.setCustomView(content)

        val header = TextHelper.makeTextView(activity, 20f, Theme.key_dialogTextBlack, true)
        header.text = LocaleController.getString(R.string.UseProxyTitle)
        content.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP or Gravity.FILL_HORIZONTAL, 22, 18, 22, 0))

        val table = TableView(activity, null)
        content.addView(table, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP or Gravity.FILL_HORIZONTAL, 14, 18, 14, 0))
        if (!TextUtils.isEmpty(settings.address)) table.addRow(LocaleController.getString(R.string.UseProxyAddress), settings.address)
        if (settings.port != 0) table.addRow(LocaleController.getString(R.string.UseProxyPort), settings.port.toString())
        if (!TextUtils.isEmpty(settings.secret)) table.addRow(LocaleController.getString(R.string.UseProxySecret), settings.secret)
        if (!TextUtils.isEmpty(settings.user)) table.addRow(LocaleController.getString(R.string.UseProxyUsername), settings.user)
        if (!TextUtils.isEmpty(settings.password)) table.addRow(LocaleController.getString(R.string.UseProxyPassword), settings.password)

        val statusViews = arrayOfNulls<ButtonSpan.TextViewButtons>(1)
        table.addRow(LocaleController.getString(R.string.ProxyStatus), "", statusViews)
        val status = statusViews[0]!!
        status.setDisablePaddingsOffsetY(true)
        status.setPadding(AndroidUtilities.dp(12.66f), AndroidUtilities.dp(9.33f), AndroidUtilities.dp(12.66f), AndroidUtilities.dp(9.33f))
        (status.parent as? View)?.setPadding(0, 0, 0, 0)

        var serverView: ButtonSpan.TextViewButtons? = null
        if (ProxyServerInfoHelper.isEnabled()) {
            val serverViews = arrayOfNulls<ButtonSpan.TextViewButtons>(1)
            table.addRow(LocaleController.getString(R.string.ProxyServerInfoRow), LocaleController.getString(R.string.ProxyBottomSheetChecking) + "...", serverViews)
            serverView = serverViews[0]
        }

        var checking = false
        fun showUnavailable() {
            status.text = LocaleController.getString(R.string.Unavailable)
            status.setTextColor(Theme.getColor(Theme.key_text_RedRegular))
        }
        val checkProxy = {
            if (!checking) {
                checking = true
                status.clear()
                status.text = LocaleController.getString(R.string.ProxyBottomSheetChecking) + "..."
                status.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2))
                try {
                    ConnectionsManager.getInstance(UserConfig.selectedAccount).checkProxy(settings) { time ->
                        AndroidUtilities.runOnUIThread {
                            checking = false
                            if (time == -1L) {
                                showUnavailable()
                            } else {
                                status.text = LocaleController.formatString(R.string.Ping2, time)
                                val colorKey = when {
                                    time < 300L -> Theme.key_windowBackgroundWhiteGreenText
                                    time < 1000L -> Theme.key_color_orange
                                    else -> Theme.key_text_RedRegular
                                }
                                status.setTextColor(Theme.getColor(colorKey))
                            }
                        }
                    }
                } catch (_: NumberFormatException) {
                    checking = false
                    showUnavailable()
                }
            }
        }
        status.setOnClickListener { checkProxy() }

        if (!TextUtils.isEmpty(settings.secret)) {
            val row = table.addFullRow(LocaleController.getString(R.string.UseProxyTelegramInfo2))
            row.setFilled(true)
            (row.getChildAt(0) as? TextView)?.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
                gravity = Gravity.CENTER
            }
        }

        val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val copyButton = ButtonWithCounterView(activity, null).setRound()
        copyButton.setText(LocaleController.getString(R.string.Copy), false)
        copyButton.setOnClickListener {
            if (AndroidUtilities.addToClipboard(settings.link)) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.showBulletin, Bulletin.TYPE_SUCCESS, LocaleController.getString(R.string.LinkCopied))
            }
        }
        actions.addView(copyButton, LinearLayout.LayoutParams(0, AndroidUtilities.dp(48f), 1f))

        val saveButton = ButtonWithCounterView(activity, null).setRound()
        saveButton.setText(LocaleController.getString(R.string.ProxySaveWithoutConnecting), false)
        saveButton.setOnClickListener {
            // only into the list: the current connection stays as it is
            SharedConfig.addProxy(SharedConfig.ProxyInfo(settings))
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged)
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.showBulletin, Bulletin.TYPE_SUCCESS, LocaleController.getString(R.string.ProxySavedToList))
            dismiss.run()
        }
        actions.addView(saveButton, LinearLayout.LayoutParams(0, AndroidUtilities.dp(48f), 1f).apply { leftMargin = AndroidUtilities.dp(10f) })
        content.addView(actions, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, Gravity.TOP or Gravity.FILL_HORIZONTAL, 14, 18, 14, 0))

        val connectButton = ButtonWithCounterView(activity, null).setRound()
        connectButton.setText(LocaleController.getString(R.string.ConnectingConnectProxy), false)
        connectButton.setOnClickListener {
            val editor = MessagesController.getGlobalMainSettings().edit()
            editor.putBoolean("proxy_enabled", true)
            settings.toSharedPreferences(editor)
            editor.commit()
            SharedConfig.currentProxy = SharedConfig.addProxy(SharedConfig.ProxyInfo(settings))
            ConnectionsManager.setProxySettings(true, settings)
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged)
            val fragment = (activity as? LaunchActivity)?.actionBarLayout?.lastFragment
            val undoView = (fragment as? ChatActivity)?.undoView
            if (undoView != null) {
                undoView.showWithAction(0, UndoView.ACTION_PROXY_ADDED, null)
            } else {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.showBulletin, Bulletin.TYPE_SUCCESS, LocaleController.getString(R.string.ProxyAddedSuccess))
            }
            dismiss.run()
        }
        content.addView(connectButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, Gravity.TOP or Gravity.FILL_HORIZONTAL, 14, 8, 14, 14))

        builder.show()
        checkProxy()
        serverView?.let { view ->
            ProxyServerInfoHelper.request(settings.address) { info ->
                view.text = info?.longText() ?: LocaleController.getString(R.string.ProxyServerInfoUnknown)
            }
        }
        return true
    }
}
