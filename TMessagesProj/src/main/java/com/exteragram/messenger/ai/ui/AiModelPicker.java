package com.exteragram.messenger.ai.ui;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;

import com.exteragram.messenger.ai.AiController;
import com.exteragram.messenger.ai.AiLlmSelection;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.ItemOptions;

import java.util.List;

import tw.nekomimi.nekogram.llm.LlmKeyStore;
import tw.nekomimi.nekogram.llm.LlmProviders;
import tw.nekomimi.nekogram.llm.LlmQuotaStore;
import tw.nekomimi.nekogram.llm.ui.LlmKeysActivity;
import tw.nekomimi.nekogram.llm.ui.LlmModelPicker;
import tw.nekomimi.nekogram.transtale.source.LLMTranslator;

/**
 * Menu of the model chip in the AI sheets: switch provider, account (API key) and model for AI
 * Chat only, or go back to the translator's settings. Providers without a key are not offered.
 */
public final class AiModelPicker {

    private AiModelPicker() {
    }

    /** Short "model" text of the chip. */
    public static String chipText() {
        return AiController.getInstance().getSelected().getShortModel();
    }

    /**
     * @param onChanged runs after the provider, account or model changed
     */
    public static void show(BaseFragment fragment, ViewGroup container, View anchor, Theme.ResourcesProvider resourcesProvider, Runnable onChanged) {
        if (container == null || anchor == null) return;
        int provider = AiLlmSelection.getProvider();
        LlmKeyStore.Entry account = AiLlmSelection.getAccount(provider);
        String model = AiLlmSelection.getModel(provider);

        ItemOptions options = ItemOptions.makeOptions(container, resourcesProvider, anchor, true)
                .setDrawScrim(false)
                .setDimAlpha(0)
                .setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);

        // provider page
        ItemOptions providers = options.makeSwipeback();
        providers.add(R.drawable.ic_ab_back, LocaleController.getString(R.string.Back), options::closeSwipeback);
        providers.addGap();
        for (int p = 0; p < LlmProviders.COUNT; p++) {
            if (!LLMTranslator.isAvailableForChat(p)) continue;
            final int target = p;
            providers.addChecked(p == provider, LlmKeyStore.getProviderName(p), () -> {
                options.dismiss();
                if (target == provider && !AiLlmSelection.isFollowingTranslator()) return;
                AiLlmSelection.setProvider(target);
                onChanged.run();
            });
        }

        // account page
        ItemOptions accounts = options.makeSwipeback();
        accounts.add(R.drawable.ic_ab_back, LocaleController.getString(R.string.Back), options::closeSwipeback);
        accounts.addGap();
        List<LlmKeyStore.Entry> keys = LlmKeyStore.getKeys(provider);
        for (LlmKeyStore.Entry entry : keys) {
            boolean checked = account != null && account.id.equals(entry.id);
            String quota = LlmQuotaStore.formatLine(provider, entry.key);
            CharSequence text = entry.label;
            accounts.addChecked(checked, text, () -> {
                options.dismiss();
                if (checked) return;
                AiLlmSelection.setAccount(provider, entry.id);
                onChanged.run();
            });
            if (!TextUtils.isEmpty(quota)) {
                accounts.addText(quota, 12);
            }
        }
        if (fragment != null) {
            accounts.addGap();
            accounts.add(R.drawable.msg_settings, LocaleController.getString(R.string.LlmKeysManage), () -> {
                options.dismiss();
                fragment.presentFragment(new LlmKeysActivity(provider));
            });
        }

        options.add(R.drawable.msg_bots, LlmKeyStore.getProviderName(provider), LocaleController.getString(R.string.AIChatPickerProvider),
                () -> options.openSwipeback(providers));
        options.add(R.drawable.msg_permissions, account != null ? account.label : LocaleController.getString(R.string.LlmKeysNone),
                LocaleController.getString(R.string.AIChatPickerAccount), () -> options.openSwipeback(accounts));
        options.add(R.drawable.msg_photo_settings, model, LocaleController.getString(R.string.AIChatPickerModel), () -> {
            options.dismiss();
            String key = account != null ? account.key : null;
            if (TextUtils.isEmpty(key)) {
                LlmModelPicker.showCustomInput(container.getContext(), resourcesProvider, model, picked -> {
                    AiLlmSelection.setModel(provider, picked);
                    onChanged.run();
                });
                return;
            }
            LlmModelPicker.show(container.getContext(), resourcesProvider, provider, key, model, false, picked -> {
                if (picked.equals(model) && !AiLlmSelection.isFollowingTranslator()) return;
                AiLlmSelection.setModel(provider, picked);
                onChanged.run();
            });
        });
        options.addGap();
        options.addChecked(AiLlmSelection.isFollowingTranslator(), LocaleController.getString(R.string.AIChatPickerFollow), () -> {
            options.dismiss();
            if (AiLlmSelection.isFollowingTranslator()) return;
            AiLlmSelection.followTranslator();
            onChanged.run();
        });
        options.show();
    }
}
