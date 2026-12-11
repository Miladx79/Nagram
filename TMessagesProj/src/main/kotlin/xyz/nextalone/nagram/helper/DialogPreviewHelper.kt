package xyz.nextalone.nagram.helper

import android.text.SpannableStringBuilder
import android.text.Spanned
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.UserConfig
import org.telegram.ui.Components.TextStyleSpan
import xyz.nextalone.nagram.NaConfig

/** Chat list: show the last message preview under a spoiler so it cannot be read over your shoulder. */
object DialogPreviewHelper {
    @JvmStatic
    var rev: Int = 0
        private set

    @JvmStatic
    fun refresh() {
        rev++
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            if (UserConfig.getInstance(a).isClientActivated) {
                NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.dialogsNeedReload)
            }
        }
    }

    @JvmStatic
    fun isEnabled(): Boolean = NaConfig.hideDialogPreview.Bool()

    @JvmStatic
    fun spoil(text: CharSequence): CharSequence {
        if (!NaConfig.hideDialogPreview.Bool() || text.isEmpty()) return text
        val run = TextStyleSpan.TextStyleRun()
        run.flags = TextStyleSpan.FLAG_STYLE_SPOILER
        val out = SpannableStringBuilder(text)
        out.setSpan(TextStyleSpan(run), 0, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }
}
