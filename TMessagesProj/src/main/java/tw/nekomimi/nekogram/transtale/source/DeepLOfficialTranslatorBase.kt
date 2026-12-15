package tw.nekomimi.nekogram.transtale.source

import android.text.TextUtils
import io.ktor.http.ContentType
import org.json.JSONArray
import org.json.JSONObject
import xyz.nextalone.nagram.network.NetworkRequestBuilder

/**
 * Shared implementation for the two official DeepL endpoints:
 *
 *   - DeepL Pro:  https://api.deepl.com
 *   - DeepL Free: https://api-free.deepl.com
 *
 * Both expose the same `/v2/translate` JSON contract and only differ in the
 * base URL and the type of authentication key the user is expected to
 * provide, which makes them a natural fit for a single template-method base
 * class.
 *
 * Subclasses provide the [baseUrl] and the user-configured [apiKey].
 */
abstract class DeepLOfficialTranslatorBase : AbstractDeepLTranslator() {

    /** Base URL such as `https://api.deepl.com` or `https://api-free.deepl.com`. */
    protected abstract val baseUrl: String

    /** Auth key configured by the user. Empty / blank means "not configured". */
    protected abstract val apiKey: String?

    /** Human-readable name used inside the "missing API key" error. */
    protected abstract val displayName: String

    override suspend fun performRequest(from: String, to: String, query: String): String {
        val key = apiKey?.trim()
        if (key.isNullOrEmpty()) {
            error("Missing $displayName API Key")
        }

        val endpoint = "${endpointBase(key).trimEnd('/')}/v2/translate"

        val body = JSONObject().apply {
            put("text", JSONArray().apply { put(query) })
            if (from.isNotBlank() && from != "auto") {
                put("source_lang", from.uppercase())
            }
            put("target_lang", to.uppercase())
            put("formality", getFormalityString())
            // From NagramXF: a message sent with "Keep formatting" is HTML, so DeepL must be told
            // to keep the tags instead of translating them as text.
            if (HTML_TAG.containsMatchIn(query)) {
                put("tag_handling", "html")
            }
        }.toString()

        val response = NetworkRequestBuilder.post(endpoint) {
            contentType(ContentType.Application.Json)
            header("Authorization", "DeepL-Auth-Key $key")
            setBody(body)
        }.execute()

        if (response.statusCode != 200) {
            error("HTTP ${response.statusCode} : ${response.body}")
        }

        val json = JSONObject(response.body)
        if (json.has("message") && !json.has("translations")) {
            // DeepL returns { "message": "..." } on most error responses.
            error(json.getString("message"))
        }

        val translations = json.optJSONArray("translations")
            ?: error("Malformed DeepL response: ${response.body}")
        if (translations.length() == 0) {
            error("Empty DeepL response")
        }
        return translations.getJSONObject(0).getString("text")
    }

    /**
     * From NagramXF: DeepL Free keys end with ":fx" and only work on api-free.deepl.com, while
     * Pro keys only work on api.deepl.com, so the key decides the endpoint. A key pasted into
     * the other DeepL entry then still works instead of failing with HTTP 403.
     */
    private fun endpointBase(key: String): String = when {
        key.endsWith(":fx") -> FREE_BASE_URL
        baseUrl.trimEnd('/') == FREE_BASE_URL -> PRO_BASE_URL
        else -> baseUrl
    }

    private companion object {
        const val PRO_BASE_URL = "https://api.deepl.com"
        const val FREE_BASE_URL = "https://api-free.deepl.com"

        /** A tag written by TranslationEntities.encode, such as `<br>`, `<b id=0>` or `</b>`. */
        val HTML_TAG = Regex("</?[a-z]+(?: id=\\d+)?(?: translate=no)?>")
    }
}
