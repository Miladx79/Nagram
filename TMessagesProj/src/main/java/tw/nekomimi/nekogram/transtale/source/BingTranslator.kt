package tw.nekomimi.nekogram.transtale.source

import android.content.Context
import io.ktor.http.ContentType
import org.json.JSONArray
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import tw.nekomimi.nekogram.transtale.Translator
import xyz.nextalone.nagram.network.NetworkRequestBuilder
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bing Translator, through the endpoint used by the bing.com/translator web page.
 *
 * Ported from NagramXF (GPLv3): `translate/source/MicrosoftTranslator.kt` (shown there as
 * "Bing Translator") and `translate/source/raw/BingTranslatorRaw.java`. The flow is kept as is:
 * the web page is read once for its `IG`, `IID` and abuse prevention `key`/`token`, which are
 * cached in shared preferences until the token expires, then the text is posted to
 * `ttranslatev3`.
 *
 * Adapted to this codebase: requests go through [NetworkRequestBuilder] like every other
 * translator here, the config is guarded so parallel translations do not race, and a request
 * rejected with a stale token is retried once with a fresh one.
 */
object BingTranslator : Translator {

    private const val PREF_NAME = "bing_translator_config"
    private const val TRANSLATOR_URL = "https://www.bing.com/translator"
    private const val TRANSLATE_API_URL = "https://www.bing.com/ttranslatev3"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36 Edg/122.0.0.0"

    /** Same limit as NagramXF. */
    private const val MAX_LENGTH = 3000

    private class Config(
        val ig: String,
        val iid: String,
        val key: String,
        val token: String,
        val tokenTs: Long,
        val tokenExpiryInterval: Long
    ) {
        val isExpired: Boolean
            get() = System.currentTimeMillis() - tokenTs > tokenExpiryInterval
    }

    private val count = AtomicInteger(0)
    private val lock = Any()

    @Volatile
    private var config: Config? = null

    override suspend fun doTranslate(from: String, to: String, query: String): String {
        val fromLang = if (from == "auto") "auto-detect" else from
        val toLang = when (to) {
            "zh", "zh-CN" -> "zh-Hans"
            "zh-TW" -> "zh-Hant"
            "iw" -> "he"
            "no" -> "nb"
            "tl" -> "fil"
            "sr" -> "sr-Cyrl"
            else -> to
        }

        if (toLang.lowercase() !in targetLanguages) {
            throw UnsupportedOperationException(LocaleController.getString(R.string.TranslateApiUnsupported) + " " + to)
        }

        if (query.length > MAX_LENGTH) {
            error("Text length exceeds the limit of $MAX_LENGTH characters. text length: " + query.length)
        }

        return try {
            translate(currentConfig(false), fromLang, toLang, query)
        } catch (e: IllegalStateException) {
            // The cached token may have been revoked before its announced expiry.
            FileLog.e("[Bing] translate failed, retrying with a fresh config: ${e.message}")
            translate(currentConfig(true), fromLang, toLang, query)
        }
    }

    private fun translate(config: Config, from: String, to: String, text: String): String {
        val eptIid = config.iid + "." + count.incrementAndGet()
        val url = TRANSLATE_API_URL + "?isVertical=1&IG=" + encode(config.ig) + "&IID=" + encode(eptIid) +
                "&ref=TThis&edgepdftranslator=1"

        val body = "fromLang=" + encode(from) +
                "&to=" + encode(to) +
                "&text=" + encode(text) +
                "&token=" + encode(config.token) +
                "&key=" + encode(config.key) +
                "&tryFetchingGenderDebiasedTranslations=true"

        val response = NetworkRequestBuilder.post(url) {
            header("User-Agent", USER_AGENT)
            header("Referer", TRANSLATOR_URL)
            contentType(ContentType.Application.FormUrlEncoded)
            setBody(body)
        }.execute()

        if (response.statusCode != 200) {
            error("HTTP ${response.statusCode} : ${response.error ?: response.body}")
        }

        return try {
            JSONArray(response.body)
                .getJSONObject(0)
                .getJSONArray("translations")
                .getJSONObject(0)
                .getString("text")
        } catch (e: Exception) {
            // Errors come back as a JSON object such as {"statusCode":205}.
            error("Failed to parse translation response: ${response.body}")
        }
    }

    /** Returns a usable config, reading the bing.com/translator page again when needed. */
    private fun currentConfig(forceRefresh: Boolean): Config {
        synchronized(lock) {
            if (!forceRefresh) {
                val cached = config ?: loadConfigFromPrefs()
                if (cached != null && !cached.isExpired) {
                    config = cached
                    return cached
                }
            }
            val fresh = fetchConfig()
            config = fresh
            saveConfigToPrefs(fresh)
            return fresh
        }
    }

    private fun fetchConfig(): Config {
        val response = NetworkRequestBuilder.get(TRANSLATOR_URL) {
            header("User-Agent", USER_AGENT)
        }.execute()

        if (response.statusCode != 200) {
            error("Failed to fetch Bing translator config: HTTP ${response.statusCode} ${response.error ?: ""}")
        }

        val html = response.body
        val ig = extractValue(html, "(?<=IG:\")[^\"]*")
        val iid = extractValue(html, "(?<=data-iid=\")[^\"]*")
        val params = extractValue(html, "(?<=params_AbusePreventionHelper = )\\[[^\\]]+\\]")
        val key = extractArrayValue(params, 0)
        val token = extractArrayValue(params, 1)
        val tokenTs = key?.toLongOrNull()
        val tokenExpiryInterval = extractArrayValue(params, 2)?.toLongOrNull()

        if (ig == null || iid == null || key == null || token == null || tokenTs == null || tokenExpiryInterval == null) {
            error("Failed to parse Bing translator config")
        }
        return Config(ig, iid, key, token, tokenTs, tokenExpiryInterval)
    }

    private fun extractValue(text: String, regex: String): String? =
        Regex(regex).find(text)?.value

    private fun extractArrayValue(text: String?, index: Int): String? {
        if (text == null || text.length < 2) return null
        val parts = text.substring(1, text.length - 1).split(",")
        return parts.getOrNull(index)?.replace("\"", "")?.trim()
    }

    private fun loadConfigFromPrefs(): Config? {
        val prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val ig = prefs.getString("ig", null) ?: return null
        val iid = prefs.getString("iid", null) ?: return null
        val key = prefs.getString("key", null) ?: return null
        val token = prefs.getString("token", null) ?: return null
        return Config(
            ig, iid, key, token,
            prefs.getLong("tokenTs", 0),
            prefs.getLong("tokenExpiryInterval", 0)
        )
    }

    private fun saveConfigToPrefs(config: Config) {
        ApplicationLoader.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("ig", config.ig)
            .putString("iid", config.iid)
            .putString("key", config.key)
            .putString("token", config.token)
            .putLong("tokenTs", config.tokenTs)
            .putLong("tokenExpiryInterval", config.tokenExpiryInterval)
            .apply()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** Target languages of NagramXF's Bing translator, lower case. */
    private val targetLanguages = listOf(
        "af", "sq", "am", "ar", "az", "bn", "bs", "bg", "ca", "zh-Hans", "zh-Hant",
        "hr", "cs", "da", "nl", "en", "et", "fil", "fi", "fr", "de", "el", "gu",
        "ht", "he", "hi", "hu", "is", "id", "it", "ja", "kn", "kk", "km", "ko",
        "ku", "lo", "lv", "lt", "mg", "ms", "ml", "mt", "mr", "ne", "nb", "fa",
        "pl", "pt", "ro", "ru", "sr-Cyrl", "sr-Latn", "sk", "sl", "es", "sw",
        "sv", "ta", "te", "th", "tr", "uk", "ur", "vi"
    ).map { it.lowercase() }
}
