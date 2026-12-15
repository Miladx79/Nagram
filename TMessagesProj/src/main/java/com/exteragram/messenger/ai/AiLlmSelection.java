package com.exteragram.messenger.ai;

import android.content.SharedPreferences;
import android.text.TextUtils;

import tw.nekomimi.nekogram.llm.LlmKeyStore;
import tw.nekomimi.nekogram.llm.LlmModelCache;
import tw.nekomimi.nekogram.llm.LlmModelFilter;
import tw.nekomimi.nekogram.llm.LlmProviders;
import tw.nekomimi.nekogram.transtale.source.LLMTranslator;
import xyz.nextalone.nagram.NaConfig;

import java.util.List;

/**
 * AI Chat's own provider / account / model, chosen from the model chip of the AI sheets. Until
 * the user picks something there, AI Chat follows the LLM translator settings. Kept in AI Chat's
 * preferences so the translator is not affected.
 */
public final class AiLlmSelection {

    private static final String KEY_PROVIDER = "llmSelProvider";
    private static final String KEY_MODEL = "llmSelModel_";
    private static final String KEY_ACCOUNT = "llmSelAccount_";

    private AiLlmSelection() {
    }

    private static SharedPreferences prefs() {
        AiConfig.loadConfig();
        return AiConfig.preferences;
    }

    /** True while AI Chat simply uses the translator's provider, key and model. */
    public static boolean isFollowingTranslator() {
        return prefs().getInt(KEY_PROVIDER, -1) < 0;
    }

    public static int getProvider() {
        int p = prefs().getInt(KEY_PROVIDER, -1);
        if (p < 0 || p >= LlmProviders.COUNT || !LLMTranslator.isAvailableForChat(p)) {
            return NaConfig.INSTANCE.getLlmProvider().Int();
        }
        return p;
    }

    public static String getModel(int provider) {
        if (!isFollowingTranslator()) {
            String own = prefs().getString(KEY_MODEL + provider, null);
            if (!TextUtils.isEmpty(own)) return own;
        }
        return LLMTranslator.getModel(provider);
    }

    /** The key entry AI Chat uses for {@code provider}: its own choice, else the active key. */
    public static LlmKeyStore.Entry getAccount(int provider) {
        if (!isFollowingTranslator()) {
            String id = prefs().getString(KEY_ACCOUNT + provider, null);
            LlmKeyStore.Entry e = LlmKeyStore.find(provider, id);
            if (e != null) return e;
        }
        return LlmKeyStore.getActive(provider);
    }

    /** Switches AI Chat to {@code provider}, keeping a valid model of the account's list. */
    public static void setProvider(int provider) {
        String model = prefs().getString(KEY_MODEL + provider, null);
        LlmKeyStore.Entry account = getAccountRaw(provider);
        List<String> models = LlmModelCache.get(provider, account != null ? account.key : null);
        if (TextUtils.isEmpty(model)) model = LLMTranslator.getModel(provider);
        if (models != null && !models.isEmpty() && !models.contains(model)) {
            model = LlmModelFilter.pickPreferred(provider, models, LlmProviders.getDefaultModel(provider));
        }
        prefs().edit().putInt(KEY_PROVIDER, provider).putString(KEY_MODEL + provider, model).commit();
        AiConfig.clearConversationHistory();
    }

    private static LlmKeyStore.Entry getAccountRaw(int provider) {
        String id = prefs().getString(KEY_ACCOUNT + provider, null);
        LlmKeyStore.Entry e = LlmKeyStore.find(provider, id);
        return e != null ? e : LlmKeyStore.getActive(provider);
    }

    public static void setModel(int provider, String model) {
        if (TextUtils.isEmpty(model)) return;
        prefs().edit().putInt(KEY_PROVIDER, provider).putString(KEY_MODEL + provider, model.trim()).commit();
        AiConfig.clearConversationHistory();
    }

    public static void setAccount(int provider, String entryId) {
        SharedPreferences.Editor editor = prefs().edit().putInt(KEY_PROVIDER, provider).putString(KEY_ACCOUNT + provider, entryId);
        if (prefs().getString(KEY_MODEL + provider, null) == null) {
            editor.putString(KEY_MODEL + provider, LLMTranslator.getModel(provider));
        }
        editor.commit();
        AiConfig.clearConversationHistory();
    }

    /** Back to following the translator settings. */
    public static void followTranslator() {
        SharedPreferences.Editor editor = prefs().edit().remove(KEY_PROVIDER);
        for (int p = 0; p < LlmProviders.COUNT; p++) {
            editor.remove(KEY_MODEL + p).remove(KEY_ACCOUNT + p);
        }
        editor.commit();
        AiConfig.clearConversationHistory();
    }
}
