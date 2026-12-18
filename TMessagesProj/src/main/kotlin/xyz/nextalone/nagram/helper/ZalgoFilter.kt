package xyz.nextalone.nagram.helper

import android.text.NoCopySpan
import android.text.SpannableString
import android.text.Spanned
import xyz.nextalone.nagram.NaConfig

/**
 * The "Filter Zalgo symbols" setting (NaConfig.zalgoFilter, off by default) applied to display text.
 * Ported from entinyGram ZalgoFilter (ea5302f9); the detection itself is [ZalgoText].
 * Both functions return their argument unchanged (same instance) when the setting is off or nothing is cut.
 */
object ZalgoFilter {
    @JvmStatic
    fun enabled(): Boolean = NaConfig.zalgoFilter.Bool()

    /** Excess marks removed. For plain strings whose positions nobody relies on (names, titles). */
    @JvmStatic
    fun plain(text: String?): String? {
        if (text == null || text.length < 3 || !enabled()) return text
        return ZalgoText.strip(text)
    }

    /** Excess marks replaced by a zero-width non-joiner: keeps UTF-16 positions, so links, entities, highlights and emoji spans stay in place. */
    @JvmStatic
    fun display(text: CharSequence?): CharSequence? {
        if (text == null || text.length < 3 || !enabled()) return text
        val chars = ZalgoText.fill(text) ?: return text
        val cleaned = String(chars)
        if (text !is Spanned) return cleaned
        val result = SpannableString(cleaned)
        for (span in text.getSpans(0, text.length, Any::class.java)) {
            if (span !is NoCopySpan) result.setSpan(span, text.getSpanStart(span), text.getSpanEnd(span), text.getSpanFlags(span))
        }
        return result
    }
}
