package xyz.nextalone.nagram.helper

/**
 * Pure (Android-free) parts of the proxy list tools, unit tested on a plain JVM:
 * finding proxy links in an imported TXT file and de-duplicating them.
 * Ported in spirit from entinyGram 131b25a8 (ProxyImportHelper.parse).
 */
object ProxyListLogic {

    // tg://proxy?…, tg:socks?…, https://t.me/proxy?…, http://telegram.me/socks?…, …/webproxy?… (the forms ProxySettings.fromUri accepts)
    private val LINK = Regex(
        "^(tg:(//)?(proxy|socks|webproxy)\\?|https?://(t\\.me|telegram\\.me|telegram\\.dog)/(proxy|socks|webproxy)\\?)",
        RegexOption.IGNORE_CASE
    )

    private val SEPARATORS = Regex("[\\s\\u00A0\\u200B\\u200C\\u200D\\u2028\\u2029\\uFEFF]+")

    /** True when [token] starts like a proxy link. */
    @JvmStatic
    fun looksLikeProxyLink(token: String): Boolean = LINK.containsMatchIn(token)

    /**
     * Every proxy-looking link in [text], in order and without repeats. Links may be separated by
     * new lines (LF or CRLF), spaces or tabs; a leading byte order mark is ignored.
     */
    @JvmStatic
    fun extractLinks(text: String?): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        for (raw in text.removePrefix("\uFEFF").split(SEPARATORS)) {
            val token = raw.trim()
            if (token.isNotEmpty() && looksLikeProxyLink(token)) out.add(token)
        }
        return out.toList()
    }

    /** [items] without repeats (by [key]) and without anything whose key is already in [existing]. Keeps order. */
    @JvmStatic
    fun <T, K> dedupe(items: List<T>, existing: Collection<K>, key: (T) -> K): List<T> {
        val seen = HashSet<K>(existing)
        return items.filter { seen.add(key(it)) }
    }
}
