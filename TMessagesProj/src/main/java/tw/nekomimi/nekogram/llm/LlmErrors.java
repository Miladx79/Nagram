package tw.nekomimi.nekogram.llm;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Plain, localized explanations of LLM API failures (instead of raw JSON), shared by the LLM
 * settings, the translator and AI Chat. The raw text stays reachable through "Details".
 */
public final class LlmErrors {

    private LlmErrors() {
    }

    public static final class Info {
        public final int kind;
        public final int code;
        public final String title;
        public final String message;
        public final String raw;

        Info(int kind, int code, String title, String message, String raw) {
            this.kind = kind;
            this.code = code;
            this.title = title;
            this.message = message;
            this.raw = raw;
        }

        /** "Title: message" for places with a single line of text (translation errors). */
        public String shortText() {
            return title + ": " + message;
        }
    }

    /**
     * @param code  HTTP status, 0 for exceptions (then {@code raw} is the exception text)
     * @param raw   response body or exception text, may embed "HTTP nnn : ..."
     * @param model model name of the request, may be null
     */
    public static Info describe(int code, String raw, String model) {
        return describe(code, raw, model, null);
    }

    /** @param cfRay the response's cf-ray header (Cloudflare), may be null; shown in Details */
    public static Info describe(int code, String raw, String model, String cfRay) {
        String text = raw == null ? "" : raw;
        if (code == 0) code = LlmErrorClassifier.codeFromText(text);
        int kind = LlmErrorClassifier.classify(code, text, cfRay);
        String m = TextUtils.isEmpty(model) ? "?" : model;
        String title;
        String message;
        switch (kind) {
            case LlmErrorClassifier.KIND_REGION:
                title = LocaleController.getString(R.string.LlmErrRegion);
                message = LocaleController.getString(R.string.LlmErrRegionInfo);
                break;
            case LlmErrorClassifier.KIND_INVALID_KEY:
                title = LocaleController.getString(R.string.LlmErrKey);
                message = LocaleController.getString(R.string.LlmErrKeyInfo);
                break;
            case LlmErrorClassifier.KIND_NO_KEY:
                title = LocaleController.getString(R.string.LlmErrNoKey);
                message = LocaleController.getString(R.string.LlmErrNoKeyInfo);
                break;
            case LlmErrorClassifier.KIND_PAYMENT:
                title = LocaleController.getString(R.string.LlmErrPayment);
                message = LocaleController.getString(R.string.LlmErrPaymentInfo);
                break;
            case LlmErrorClassifier.KIND_NETWORK_BLOCKED:
                title = LocaleController.getString(R.string.LlmErrBlocked);
                message = LocaleController.getString(R.string.LlmErrBlockedInfo);
                break;
            case LlmErrorClassifier.KIND_FORBIDDEN:
                title = LocaleController.getString(R.string.LlmErrForbidden);
                message = LocaleController.getString(R.string.LlmErrForbiddenInfo);
                break;
            case LlmErrorClassifier.KIND_MODEL_NOT_FOUND:
            case LlmErrorClassifier.KIND_BAD_MODEL:
                title = LocaleController.getString(R.string.LlmErrModel);
                message = LocaleController.formatString(R.string.LlmErrModelInfo, m);
                break;
            case LlmErrorClassifier.KIND_BAD_REQUEST:
                title = LocaleController.getString(R.string.LlmErrBadRequest);
                message = LocaleController.formatString(R.string.LlmErrBadRequestInfo, m);
                break;
            case LlmErrorClassifier.KIND_RATE_LIMIT:
                title = LocaleController.getString(R.string.LlmErrRate);
                message = LocaleController.getString(R.string.LlmErrRateInfo);
                break;
            case LlmErrorClassifier.KIND_TOO_LARGE:
                title = LocaleController.getString(R.string.LlmErrTooLarge);
                message = LocaleController.getString(R.string.LlmErrTooLargeInfo);
                break;
            case LlmErrorClassifier.KIND_SERVER:
                title = LocaleController.getString(R.string.LlmErrServer);
                message = LocaleController.getString(code == 503 ? R.string.LlmErrServerBusyInfo : R.string.LlmErrServerInfo);
                break;
            case LlmErrorClassifier.KIND_TIMEOUT:
                title = LocaleController.getString(R.string.LlmErrTimeout);
                message = LocaleController.getString(R.string.LlmErrTimeoutInfo);
                break;
            case LlmErrorClassifier.KIND_NETWORK:
                title = LocaleController.getString(R.string.LlmErrNetwork);
                message = LocaleController.getString(R.string.LlmErrNetworkInfo);
                break;
            default:
                title = LocaleController.getString(R.string.LlmErrUnknown);
                String provider = LlmErrorClassifier.extractMessage(text);
                message = !TextUtils.isEmpty(provider) ? provider : LocaleController.getString(R.string.LlmErrUnknownInfo);
                break;
        }
        if (code > 0) {
            title = title + " (" + code + ")";
        }
        return new Info(kind, code, title, message, buildRaw(code, text, cfRay));
    }

    private static String buildRaw(int code, String text, String cfRay) {
        StringBuilder sb = new StringBuilder();
        if (code > 0 && !text.contains("HTTP " + code)) sb.append("HTTP ").append(code).append('\n');
        String ray = !TextUtils.isEmpty(cfRay) ? cfRay.trim() : LlmErrorClassifier.rayIdFromBody(text);
        if (!TextUtils.isEmpty(ray)) sb.append("cf-ray: ").append(ray).append('\n');
        if (LlmErrorClassifier.looksLikeHtml(text)) {
            // a CDN / firewall page: its readable text, not kilobytes of markup
            if (sb.length() > 0) sb.append('\n');
            sb.append(LlmErrorClassifier.htmlExcerpt(text, 600));
            return sb.toString().trim();
        }
        if (sb.length() > 0) sb.append('\n');
        String providerMessage = LlmErrorClassifier.extractMessage(text);
        if (!TextUtils.isEmpty(providerMessage)) sb.append(providerMessage).append("\n\n");
        sb.append(text.length() > 6000 ? text.substring(0, 6000) + "…" : text);
        return sb.toString().trim();
    }

    /** Monospace, selectable dialog with the raw provider answer. */
    public static void showDetails(Context context, Theme.ResourcesProvider resourcesProvider, Info info) {
        if (context == null || info == null) return;
        TextView textView = new TextView(context);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        textView.setTypeface(android.graphics.Typeface.MONOSPACE);
        textView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        textView.setTextIsSelectable(true);
        textView.setText(info.raw);
        textView.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(4), AndroidUtilities.dp(24), AndroidUtilities.dp(8));
        ScrollView scrollView = new ScrollView(context);
        scrollView.addView(textView, new FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        new AlertDialog.Builder(context, resourcesProvider)
                .setTitle(LocaleController.getString(R.string.LlmErrDetails))
                .setView(scrollView)
                .setPositiveButton(LocaleController.getString(R.string.Copy), (d, w) -> AndroidUtilities.addToClipboard(info.raw))
                .setNegativeButton(LocaleController.getString(R.string.Close), null)
                .show();
    }

    /** Alert with the explanation and a "Details" button for the raw text. */
    public static void showDialog(Context context, Theme.ResourcesProvider resourcesProvider, Info info, CharSequence extra) {
        if (context == null || info == null) return;
        String body = info.message;
        if (!TextUtils.isEmpty(extra)) body = body + "\n\n" + extra;
        new AlertDialog.Builder(context, resourcesProvider)
                .setTitle(info.title)
                .setMessage(body)
                .setPositiveButton(LocaleController.getString(R.string.OK), null)
                .setNeutralButton(LocaleController.getString(R.string.LlmErrDetails), (d, w) -> showDetails(context, resourcesProvider, info))
                .show();
    }
}
