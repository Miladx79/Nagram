package com.exteragram.messenger.ai;

import android.content.Context;
import android.text.TextUtils;

import tw.nekomimi.nekogram.config.ConfigItem;
import xyz.nextalone.nagram.NaConfig;

/**
 * Search API keys of the AI Chat web search, one per provider.
 * <p>
 * Nagram XF keeps these keys encrypted in the Android keystore. Here they are kept the same way
 * as the other API keys of the app (the LLM translator, DeepL, transcription): as string settings
 * of {@link NaConfig}. The public methods keep the XF signatures, so the ported callers stay as
 * they were.
 */
public final class AiSearchKeyStore {
    public static final int PROVIDER_EXA = 0;
    public static final int PROVIDER_TAVILY = 1;
    public static final int PROVIDER_FIRECRAWL = 2;
    public static final int PROVIDER_KEENABLE = 3;
    public static final int PROVIDER_PARALLEL = 4;
    public static final int PROVIDER_COUNT = 5;

    private static final int MAX_KEY_LENGTH = 256;

    private AiSearchKeyStore() {}

    private static ConfigItem config(int provider) {
        switch (provider) {
            case PROVIDER_EXA:
                return NaConfig.INSTANCE.getAiChatSearchKeyExa();
            case PROVIDER_TAVILY:
                return NaConfig.INSTANCE.getAiChatSearchKeyTavily();
            case PROVIDER_FIRECRAWL:
                return NaConfig.INSTANCE.getAiChatSearchKeyFirecrawl();
            case PROVIDER_KEENABLE:
                return NaConfig.INSTANCE.getAiChatSearchKeyKeenable();
            case PROVIDER_PARALLEL:
                return NaConfig.INSTANCE.getAiChatSearchKeyParallel();
            default:
                throw new IllegalArgumentException("Unknown search provider");
        }
    }

    public static boolean isConfigured(Context context, int provider) {
        return !TextUtils.isEmpty(read(context, provider));
    }

    /** The saved key, or null when the provider is used without one. */
    public static synchronized String read(Context context, int provider) {
        String value = config(provider).String();
        return TextUtils.isEmpty(value) ? null : value.trim();
    }

    public static boolean isValid(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_KEY_LENGTH) return false;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) < 0x21 || value.charAt(i) > 0x7e) return false;
        }
        return true;
    }

    public static synchronized void save(Context context, int provider, String value) {
        if (!isValid(value)) throw new IllegalArgumentException("Invalid search credential");
        config(provider).setConfigString(value);
    }

    public static synchronized void clear(Context context, int provider) {
        config(provider).setConfigString("");
    }
}
