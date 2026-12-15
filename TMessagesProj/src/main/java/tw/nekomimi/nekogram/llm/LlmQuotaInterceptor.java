package tw.nekomimi.nekogram.llm;

import android.text.TextUtils;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.Buffer;

/**
 * Watches every response of the LLM HTTP clients (AI Chat, model lists, Test Connection): stores
 * the provider's rate limit headers for the key that made the call, and remembers models that
 * answered 404 so the pickers stop offering them. Never changes the request or the response.
 */
public final class LlmQuotaInterceptor implements Interceptor {

    public static final LlmQuotaInterceptor INSTANCE = new LlmQuotaInterceptor();

    private static final Pattern MODEL_FIELD = Pattern.compile("\"model\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern GEMINI_PATH = Pattern.compile("/models/([^/:]+):(?:stream)?[gG]enerateContent");
    private static final long MAX_BODY_SCAN = 256 * 1024;

    private LlmQuotaInterceptor() {
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        Response response = chain.proceed(request);
        try {
            String key = keyOf(request);
            if (!TextUtils.isEmpty(key) && LlmKeyStore.providerOfKey(key) >= 0) {
                LlmQuotaStore.capture(key, response.code(), response::header);
                if (response.code() == 404) {
                    String model = modelOf(request);
                    if (!TextUtils.isEmpty(model)) {
                        LlmModelCache.markUnavailableForKey(key, model);
                    }
                }
            }
        } catch (Throwable ignored) {
            // bookkeeping only: never break the call
        }
        return response;
    }

    private static String keyOf(Request request) {
        String auth = request.header("Authorization");
        if (auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return auth.substring(7).trim();
        }
        String google = request.header("x-goog-api-key");
        if (!TextUtils.isEmpty(google)) return google.trim();
        String anthropic = request.header("x-api-key");
        if (!TextUtils.isEmpty(anthropic)) return anthropic.trim();
        return request.url().queryParameter("key");
    }

    private static String modelOf(Request request) {
        Matcher path = GEMINI_PATH.matcher(request.url().encodedPath());
        if (path.find()) return path.group(1);
        if (!request.url().encodedPath().endsWith("/chat/completions")) return null;
        RequestBody body = request.body();
        if (body == null) return null;
        try {
            long length = body.contentLength();
            if (length > MAX_BODY_SCAN) return null;
            Buffer buffer = new Buffer();
            body.writeTo(buffer);
            Matcher m = MODEL_FIELD.matcher(buffer.readUtf8());
            return m.find() ? m.group(1) : null;
        } catch (Exception e) {
            return null;
        }
    }
}
