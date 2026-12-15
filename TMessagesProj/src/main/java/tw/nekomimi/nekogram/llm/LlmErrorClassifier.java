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

    private LlmErrorClassifier() {
    }

    private static boolean has(String s, String... needles) {
        for (String n : needles) {
            if (s.contains(n)) return true;
        }
        return false;
    }

    public static int classify(int code, String raw) {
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
        if (code == 403) return KIND_FORBIDDEN;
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
