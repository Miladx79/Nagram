package tw.nekomimi.nekogram.llm;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sorts an LLM API failure (HTTP code + raw body or exception text) into a kind the UI can
 * explain in plain words. Pure Java; {@link LlmErrors} turns the kind into localized text.
 */
public final class LlmErrorClassifier {

    public static final int KIND_UNKNOWN = 0;
    public static final int KIND_BAD_REQUEST = 1;
    public static final int KIND_BAD_MODEL = 2;
    public static final int KIND_INVALID_KEY = 3;
    public static final int KIND_PAYMENT = 4;
    public static final int KIND_FORBIDDEN = 5;
    public static final int KIND_REGION = 6;
    public static final int KIND_MODEL_NOT_FOUND = 7;
    public static final int KIND_RATE_LIMIT = 8;
    public static final int KIND_SERVER = 9;
    public static final int KIND_TIMEOUT = 10;
    public static final int KIND_NETWORK = 11;
    public static final int KIND_TOO_LARGE = 12;
    public static final int KIND_NO_KEY = 13;
    /** 403 from the provider's edge (Cloudflare page, bare "Forbidden"): the network / region is blocked, not the key. */
    public static final int KIND_NETWORK_BLOCKED = 14;

    private LlmErrorClassifier() {
    }

    private static boolean has(String s, String... needles) {
        for (String n : needles) {
            if (s.contains(n)) return true;
        }
        return false;
    }

    public static int classify(int code, String raw) {
        return classify(code, raw, null);
    }

    /**
     * @param cfRay the response's cf-ray header (the provider sits behind Cloudflare), may be null
     */
    public static int classify(int code, String raw, String cfRay) {
        String s = raw == null ? "" : raw.toLowerCase(Locale.ROOT);

        // Google answers blocked countries with 400 FAILED_PRECONDITION, OpenAI with 403.
        if (has(s, "location is not supported", "user location", "unsupported_country", "country, region, or territory",
                "not available in your country", "not available in your region", "region is not supported")) {
            return KIND_REGION;
        }
        if (code == 0) {
            if (has(s, "api key is empty", "api key not set", "missing llm api keys", "apikeynotset")) return KIND_NO_KEY;
            if (has(s, "timeout", "timed out")) return KIND_TIMEOUT;
            if (has(s, "unknownhost", "unable to resolve", "connectexception", "failed to connect", "connection reset",
                    "sslhandshake", "ssl handshake", "network is unreachable", "socketexception", "connection refused",
                    "eofexception", "unexpected end of stream", "cleartext")) {
                return KIND_NETWORK;
            }
            return KIND_UNKNOWN;
        }
        if (code == 401) return KIND_INVALID_KEY;
        if (code == 402) return KIND_PAYMENT;
        if (code == 403) return isNetworkBlock(raw, cfRay) ? KIND_NETWORK_BLOCKED : KIND_FORBIDDEN;
        if (code == 404) return KIND_MODEL_NOT_FOUND;
        if (code == 408 || code == 504 || code == 524) return KIND_TIMEOUT;
        if (code == 413) return KIND_TOO_LARGE;
        if (code == 429) {
            return KIND_RATE_LIMIT;
        }
        if (code == 400 || code == 422) {
            if (has(s, "api key not valid", "api_key_invalid", "invalid api key", "incorrect api key", "invalid_api_key")) {
                return KIND_INVALID_KEY;
            }
            if (has(s, "context length", "context_length", "too many tokens", "maximum context", "request too large", "too large")) {
                return KIND_TOO_LARGE;
            }
            if (s.contains("model") && has(s, "not found", "does not exist", "not supported", "invalid model", "unknown model",
                    "decommissioned", "no longer", "not available", "is not a valid model", "model_not_found")) {
                return KIND_BAD_MODEL;
            }
            return KIND_BAD_REQUEST;
        }
        if (code >= 500) return KIND_SERVER;
        return KIND_UNKNOWN;
    }

    /** True for an HTML page (a CDN / firewall answer instead of the API's JSON). */
    public static boolean looksLikeHtml(String raw) {
        if (raw == null) return false;
        String t = raw.trim().toLowerCase(Locale.ROOT);
        return t.startsWith("<!doctype html") || t.startsWith("<html") || t.contains("<html") || t.contains("<head>") || t.contains("<body");
    }

    /**
     * A 403 that comes from the network edge rather than from the API's key check: a Cloudflare
     * block page ("Attention Required!", "Access denied | ... used Cloudflare to restrict access"),
     * any HTML page, or a bare "Forbidden" / region answer. A JSON 403 that explains a missing
     * permission or a disabled API (Gemini PERMISSION_DENIED, OpenAI "does not have access to
     * model") stays a permission error.
     */
    public static boolean isNetworkBlock(String raw, String cfRay) {
        String s = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
        if (looksLikeHtml(raw) || has(s, "cloudflare", "attention required", "cf-ray", "cf-error", "cf_chl", "ray id",
                "you have been blocked", "has banned the country", "banned your ip", "restrict access")) {
            return true;
        }
        if (has(s, "permission", "not have access", "does not have access", "not allowed", "not enabled", "is disabled",
                "service_disabled", "has not been used", "api_key_service_blocked", "project", "organization", "billing",
                "quota", "api key", "api_key")) {
            return false;
        }
        if (cfRay != null && !cfRay.trim().isEmpty()) return true;
        String msg = extractMessage(raw);
        String m = (msg != null ? msg : raw == null ? "" : raw).trim().toLowerCase(Locale.ROOT);
        if (m.isEmpty()) return false;
        return m.equals("forbidden") || m.equals("access denied") || m.equals("access forbidden") || m.equals("403 forbidden")
                || has(m, "region", "country", "your location", "blocked");
    }

    private static final Pattern RAY_ID = Pattern.compile("(?i)ray id:?\\s*(?:<[^>]*>\\s*)*([0-9a-f]{16})");

    /** Cloudflare's Ray ID printed on its block page, else null. */
    public static String rayIdFromBody(String raw) {
        if (raw == null) return null;
        Matcher m = RAY_ID.matcher(raw);
        return m.find() ? m.group(1) : null;
    }

    private static final Pattern HTML_TITLE = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");

    /** Readable text of an HTML page: its title and the visible text, cut to {@code max} chars. */
    public static String htmlExcerpt(String raw, int max) {
        if (raw == null) return "";
        String title = null;
        Matcher tm = HTML_TITLE.matcher(raw);
        if (tm.find()) title = tm.group(1).replaceAll("\\s+", " ").trim();
        String text = raw.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?s)<[^>]*>", " ")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replaceAll("\\s+", " ").trim();
        StringBuilder sb = new StringBuilder();
        if (title != null && !title.isEmpty()) {
            sb.append(title);
            if (text.startsWith(title)) text = text.substring(title.length()).trim();
            if (!text.isEmpty()) sb.append('\n');
        }
        sb.append(text);
        String out = sb.toString();
        return out.length() > max ? out.substring(0, max) + "…" : out;
    }

    private static final Pattern MESSAGE = Pattern.compile("\"message\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    /** The provider's own error message out of a JSON body ("error.message"), else null. */
    public static String extractMessage(String raw) {
        if (raw == null) return null;
        Matcher m = MESSAGE.matcher(raw);
        if (!m.find()) return null;
        String msg = m.group(1)
                .replace("\\n", " ")
                .replace("\\\"", "\"")
                .replace("\\u0026", "&")
                .replace("\\\\", "\\")
                .trim();
        return msg.isEmpty() ? null : msg;
    }

    /** "HTTP 404 : {...}" as built by OpenAICompatClient: the code, or 0. */
    public static int codeFromText(String raw) {
        if (raw == null) return 0;
        Matcher m = Pattern.compile("HTTP\\s+(\\d{3})").matcher(raw);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }
}
