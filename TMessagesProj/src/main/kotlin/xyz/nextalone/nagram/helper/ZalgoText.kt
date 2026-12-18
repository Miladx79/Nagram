package xyz.nextalone.nagram.helper

/**
 * Pure (Android-free) core of the Zalgo filter, so it can be unit tested on a plain JVM.
 *
 * Ported from entinyGram ZalgoFilter (ea5302f9): only runs of combining marks longer than a small
 * limit are cut, so real accents, emoji selectors and keycaps stay. Nagram additions: the
 * Cyrillic combining block (U+0483..U+0489, the old filter removed U+0489) and a separate, higher
 * limit for Arabic-script marks, so stacked "Arabic Zalgo" is trimmed while normal Persian/Arabic
 * harakat (fatha, kasra, damma, tanwin, shadda, sukun, superscript alef...) is never touched.
 * Zero-width non-joiner/joiner (U+200C/U+200D) and variation selectors are not marks and are never touched;
 * Hebrew, Indic (Devanagari...) and Thai marks are outside both sets and are never touched either.
 */
object ZalgoText {
    /** Marks of the Latin/generic combining blocks kept on one base character. */
    const val KEEP_GENERIC = 2

    /** Arabic-script marks kept on one base character (normal text uses at most 3: shadda + vowel + small alef). */
    const val KEEP_ARABIC = 4

    /**
     * Filler used by [fill]: WORD JOINER, an invisible format character (general category Cf). Unlike
     * ZWNJ (U+200C, joining type U) it is transparent for Arabic joining, so Persian/Arabic letters on
     * both sides of a trimmed stack stay connected, and unlike ZWJ it never glues emoji together.
     */
    const val FILLER = '\u2060'

    @JvmStatic
    fun isGenericCombining(c: Char): Boolean =
        c in '\u0300'..'\u036F' || c in '\u0483'..'\u0489' || c in '\u1AB0'..'\u1AFF' ||
            c in '\u1DC0'..'\u1DFF' || (c in '\u20D0'..'\u20FF' && c != '\u20E3') || c in '\uFE20'..'\uFE2F'

    @JvmStatic
    fun isArabicMark(c: Char): Boolean =
        c in '\u0610'..'\u061A' || c in '\u064B'..'\u065F' || c == '\u0670' ||
            c in '\u06D6'..'\u06DC' || c in '\u06DF'..'\u06E4' || c in '\u06E7'..'\u06E8' ||
            c in '\u06EA'..'\u06ED' || c in '\u08D3'..'\u08E1' || c in '\u08E3'..'\u08FF'

    /** Calls [cut] with every [start, end) range of excess marks, in order, ranges not overlapping. */
    @JvmStatic
    inline fun ranges(text: CharSequence, cut: (Int, Int) -> Unit) {
        var generic = 0
        var arabic = 0
        var start = -1
        for (i in 0 until text.length) {
            val c = text[i]
            val excess: Boolean
            if (isGenericCombining(c)) {
                generic++
                excess = generic > KEEP_GENERIC
            } else if (isArabicMark(c)) {
                arabic++
                excess = arabic > KEEP_ARABIC
            } else {
                generic = 0
                arabic = 0
                excess = false
            }
            if (excess) {
                if (start < 0) start = i
            } else if (start >= 0) {
                cut(start, i)
                start = -1
            }
        }
        if (start >= 0) cut(start, text.length)
    }

    /** True when [text] holds anything the filter would cut. */
    @JvmStatic
    fun needsFilter(text: CharSequence?): Boolean {
        if (text == null || text.length < 3) return false
        ranges(text) { _, _ -> return true }
        return false
    }

    /** Excess marks removed; returns the same instance when nothing is cut. */
    @JvmStatic
    fun strip(text: String): String {
        if (text.length < 3) return text
        var out: StringBuilder? = null
        var last = 0
        ranges(text) { start, end ->
            val sb = out ?: StringBuilder(text.length).also { out = it }
            sb.append(text, last, start)
            last = end
        }
        return out?.append(text, last, text.length)?.toString() ?: text
    }

    /**
     * Excess marks replaced by [FILLER], keeping every UTF-16 position (entity offsets, spans, highlights).
     * Returns null when nothing is cut.
     */
    @JvmStatic
    fun fill(text: CharSequence): CharArray? {
        if (text.length < 3) return null
        var chars: CharArray? = null
        ranges(text) { start, end ->
            val arr = chars ?: CharArray(text.length) { text[it] }.also { chars = it }
            arr.fill(FILLER, start, end)
        }
        return chars
    }
}
