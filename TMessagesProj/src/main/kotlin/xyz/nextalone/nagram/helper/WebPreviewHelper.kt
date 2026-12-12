package xyz.nextalone.nagram.helper

// Ported from entinyGram (github.com/entinyGram/android, src/fork/helpers/chat/WebPreviewHelper.kt,
// patch feature/web-preview.patch "replacements for web previews", author alina sireneva).
// Glue only: package name and storage (InuConfig.WEB_PREVIEW_* -> NaConfig.webPreview*).
// shouldShowAllLines / allUrlsPresent / hasUrl of the donor object belong to other donor patches
// (web-preview-all-lines, web-preview-refetch) and are not part of this port.

import org.json.JSONArray
import org.json.JSONObject
import xyz.nextalone.nagram.NaConfig

object WebPreviewHelper {
    data class Replacement(val pattern: String, val replacement: String)

    @JvmField
    val DEFAULT_REPLACEMENTS = listOf(
        Replacement("""(?:x|twitter)\.com/(.*)""", "fixupx.com/$1"),
        Replacement("""(?:www)?\.instagram\.com/(.*)""", "kkclip.com/$1"),
        Replacement("""(vm|vt|www)\.tiktok\.com/(.*)""", "$1.kktiktok.com/$2"),
        Replacement("""(?:www\.)?reddit\.com/(.*)""", "vxreddit.com/$1"),
        Replacement("""bsky\.app/(.*)""", "fxbsky.app/$1"),
        Replacement("""www\.pixiv\.net/(.*)""", "www.phixiv.net/$1"),
        Replacement("""(?:www\.|m\.|mbasic\.)?facebook\.com/(.*)""", "facebed.com/$1"),
    )

    @JvmStatic
    fun load(): List<Replacement> {
        val json = NaConfig.webPreviewReplacements.String()
        if (json.isEmpty()) return DEFAULT_REPLACEMENTS
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                Replacement(obj.getString("p"), obj.getString("r"))
            }
        } catch (_: Exception) {
            DEFAULT_REPLACEMENTS
        }
    }

    @JvmStatic
    fun save(list: List<Replacement>) {
        val arr = JSONArray()
        for (r in list) {
            arr.put(JSONObject().apply {
                put("p", r.pattern)
                put("r", r.replacement)
            })
        }
        NaConfig.webPreviewReplacements.setConfigString(arr.toString())
    }

    @JvmStatic
    fun isDefault(): Boolean = NaConfig.webPreviewReplacements.String().isEmpty()

    @JvmStatic
    fun resetToDefault() {
        NaConfig.webPreviewReplacements.setConfigString("")
    }

    @JvmStatic
    fun applyReplacements(url: String): String {
        if (!NaConfig.webPreviewReplacementsEnabled.Bool()) return url
        val replacements = load()
        for (r in replacements) {
            try {
                val regex = Regex("(?<=https?://|\\s|^)" + r.pattern)
                if (regex.containsMatchIn(url)) {
                    return regex.replaceFirst(url, r.replacement)
                }
            } catch (_: Exception) {
            }
        }
        return url
    }
}
