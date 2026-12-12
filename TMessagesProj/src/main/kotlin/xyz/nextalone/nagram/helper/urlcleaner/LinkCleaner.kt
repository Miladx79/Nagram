package xyz.nextalone.nagram.helper.urlcleaner

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.SuggestionSpan
import android.text.style.URLSpan
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.Utilities
import org.telegram.ui.Components.URLSpanReplacement
import xyz.nextalone.nagram.NaConfig
import xyz.nextalone.nagram.helper.WebPreviewHelper

/**
 * Strips tracking parameters (AdGuard URL Tracking filter, list 17) from links and unwraps
 * redirect wrappers (google.com/url, youtube.com/redirect, l.facebook.com, l.instagram.com, vk away, steam linkfilter).
 *
 * Ported from exteraless `app.exteraless.links.LinkCleaner` (GPL-3.0) and
 * / `UrlCleanerHelper` (MIT: extra rules + redirect unwrapping).
 */
object LinkCleaner {

    private const val FILE = "adguard_url_tracking.txt"
    private val EXTRA_RULES = listOf(
        "||soundcloud.com^\$removeparam=ref",
        "||soundcloud.com^\$removeparam=p",
        "||soundcloud.com^\$removeparam=c",
        "||soundcloud.com^\$removeparam=si",
        "||instagram.com^\$removeparam=/^[a-z]{4}=[A-Za-z0-9]+(=|%3D){0,2}\$/",
        "||pinterest.*^\$removeparam=/^(invite_code|sender|sfo)=/",
        "||yandex.*/maps/\$removeparam=si",
        "||maps.yango.com/\$removeparam=si",
        "||google.*/maps/\$removeparam=entry",
        "||google.*/maps/\$removeparam=skid",
        "||x.com/*/status/\$removeparam=a",
        "||twitter.com/*/status/\$removeparam=a",
        "||ozon.ru^\$removeparam=/^(from|perehod|sh|short)=/",
    )

    private class RedirectWrapper(val host: Regex, val path: String, val params: List<String>)

    private val REDIRECT_WRAPPERS = listOf(
        RedirectWrapper(Regex("^(www\\.)?google\\.[a-z.]+$"), "/url", listOf("url", "q")),
        RedirectWrapper(Regex("^(www\\.|m\\.)?youtube\\.com$"), "/redirect", listOf("q")),
        RedirectWrapper(Regex("^lm?\\.facebook\\.com$"), "/l.php", listOf("u")),
        RedirectWrapper(Regex("^l\\.instagram\\.com$"), "", listOf("u")),
        RedirectWrapper(Regex("^(m\\.)?vk\\.(com|ru)$"), "/away.php", listOf("to")),
        RedirectWrapper(Regex("^steamcommunity\\.com$"), "/linkfilter", listOf("url", "u")),
    )
    private const val MAX_UNWRAP_DEPTH = 3

    @Volatile
    private var cleaner: UrlCleaner? = null

    @Volatile
    private var loaded = false

    private fun stripOnOpen(): Boolean = NaConfig.stripTrackingOnOpen.Bool()

    private fun stripOnPaste(): Boolean = NaConfig.stripTrackingOnPaste.Bool()

    // entinyGram UrlCleanerHelper: pasted links also go through the web preview replacements ("Replace when pasting")
    private fun isPasteTransformEnabled(): Boolean =
        stripOnPaste() ||
            NaConfig.webPreviewReplaceOnPaste.Bool() && NaConfig.webPreviewReplacementsEnabled.Bool()

    private fun transformPastedUrl(url: String): String {
        val cleaned = if (stripOnPaste()) cleanUrl(url) else url
        return if (NaConfig.webPreviewReplaceOnPaste.Bool()) WebPreviewHelper.applyReplacements(cleaned) else cleaned
    }

    @Synchronized
    private fun getCleaner(): UrlCleaner? {
        if (loaded) return cleaner
        cleaner = try {
            val text = ApplicationLoader.applicationContext.assets.open(FILE).bufferedReader().use { it.readText() }
            UrlCleaner.fromAdGuardFilter(text + "\n" + EXTRA_RULES.joinToString("\n"))
        } catch (e: Throwable) {
            FileLog.e(e)
            null
        }
        loaded = true
        return cleaner
    }

    @JvmStatic
    fun preloadIfEnabled() {
        if (stripOnOpen() || stripOnPaste()) {
            Utilities.globalQueue.postRunnable { getCleaner() }
        }
    }

    @JvmStatic
    fun clean(uri: Uri?): Uri? {
        if (uri == null || !stripOnOpen()) return uri
        val original = uri.toString()
        val cleaned = cleanUrl(original)
        return if (cleaned === original) uri else Uri.parse(cleaned)
    }

    private fun cleanUrl(url: String): String {
        val scheme = url.substringBefore(':', "").lowercase()
        if (scheme != "http" && scheme != "https") return url
        val target = unwrapRedirect(url, 0)
        return getCleaner()?.clean(target) ?: target
    }

    private tailrec fun unwrapRedirect(url: String, depth: Int): String {
        if (depth == MAX_UNWRAP_DEPTH) return url
        val uri = try {
            Uri.parse(url)
        } catch (e: Throwable) {
            return url
        }
        val host = uri.host?.lowercase() ?: return url
        val path = uri.path.orEmpty().trimEnd('/')
        val wrapper = REDIRECT_WRAPPERS.firstOrNull { it.host.matches(host) && it.path == path } ?: return url
        val target = wrapper.params.firstNotNullOfOrNull {
            try {
                uri.getQueryParameter(it)?.trim()
            } catch (e: Throwable) {
                null
            }
        } ?: return url
        val scheme = target.substringBefore(':', "").lowercase()
        if (scheme != "http" && scheme != "https") return url
        return unwrapRedirect(target, depth + 1)
    }

    @JvmStatic
    fun cleanUrlString(url: CharSequence): CharSequence {
        if (!isPasteTransformEnabled()) return url
        val s = url.toString()
        val cleaned = transformPastedUrl(s)
        return if (cleaned === s) url else cleaned
    }

    @JvmStatic
    fun cleanString(text: String): String = cleanText(text)?.toString() ?: text

    @JvmStatic
    fun cleanText(text: CharSequence?): CharSequence? {
        if (text.isNullOrEmpty() || !isPasteTransformEnabled()) return text
        val matcher = AndroidUtilities.WEB_URL?.matcher(text) ?: return text
        var out: SpannableStringBuilder? = null
        var shift = 0
        while (matcher.find()) {
            val start = matcher.start()
            val end = matcher.end()
            val original = text.subSequence(start, end).toString()
            val cleaned = transformPastedUrl(original)
            if (cleaned === original) continue
            if (out == null) out = SpannableStringBuilder(text)
            out.replace(start + shift, end + shift, cleaned)
            shift += cleaned.length - (end - start)
        }
        if (out != null && out.length != text.length) {
            BaseInputConnection.removeComposingSpans(out)
            for (span in out.getSpans(0, out.length, SuggestionSpan::class.java)) {
                out.removeSpan(span)
            }
        }
        return out ?: text
    }

    @JvmStatic
    fun handleContextMenuPaste(editText: EditText): Boolean {
        if (!isPasteTransformEnabled()) return false
        val context = editText.context ?: return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        val clip = clipboard.primaryClip?.takeIf { it.itemCount >= 1 } ?: return false
        return try {
            val raw = clip.getItemAt(0).coerceToText(context) ?: return false
            val cleaned = cleanText(raw) ?: return false
            if (cleaned === raw) return false
            val text = editText.text ?: return false
            val start = maxOf(0, editText.selectionStart)
            val end = minOf(text.length, editText.selectionEnd)
            text.replace(start, end, cleaned)
            editText.setSelection(start + cleaned.length)
            true
        } catch (e: Throwable) {
            FileLog.e(e)
            false
        }
    }

    @JvmStatic
    fun wrapInputConnection(ic: InputConnection?): InputConnection? {
        if (ic == null) return null
        return object : InputConnectionWrapper(ic, true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val cleaned = if (text != null && stripOnPaste()
                    && text.toString().contains("https://")
                ) cleanText(text) else text
                return super.commitText(cleaned, newCursorPosition)
            }
        }
    }

    @JvmStatic
    fun cleanSpannedUrls(text: Spannable) {
        if (!isPasteTransformEnabled()) return
        for (span in text.getSpans(0, text.length, URLSpan::class.java)) {
            val url = span.url ?: continue
            val cleaned = transformPastedUrl(url)
            if (cleaned === url) continue
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            val flags = text.getSpanFlags(span)
            text.removeSpan(span)
            val replacement = if (span is URLSpanReplacement) URLSpanReplacement(cleaned, span.textStyleRun)
            else URLSpan(cleaned)
            text.setSpan(replacement, start, end, flags)
        }
    }
}
