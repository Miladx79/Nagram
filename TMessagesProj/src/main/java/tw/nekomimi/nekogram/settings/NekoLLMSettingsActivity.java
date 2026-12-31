package tw.nekomimi.nekogram.settings;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;

import java.util.List;
import java.util.Locale;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellCustom;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellSelectBox;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextInput;
import tw.nekomimi.nekogram.llm.LlmErrors;
import tw.nekomimi.nekogram.llm.LlmKeyStore;
import tw.nekomimi.nekogram.llm.LlmModelCache;
import tw.nekomimi.nekogram.llm.LlmProviders;
import tw.nekomimi.nekogram.llm.LlmQuotaStore;
import tw.nekomimi.nekogram.llm.ui.LlmKeysActivity;
import tw.nekomimi.nekogram.llm.ui.LlmModelPicker;
import tw.nekomimi.nekogram.transtale.source.LLMTranslator;
import xyz.nextalone.nagram.NaConfig;

@SuppressLint("RtlHardcoded")
public class NekoLLMSettingsActivity extends BaseNekoXSettingsActivity {

    private final CellGroup a = cellGroup = new CellGroup(this);

    // --- Provider section ---
    private final AbstractConfigCell headerProvider = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString("LLMProvider", R.string.LLMProvider)));
    private final AbstractConfigCell llmProviderRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getLlmProvider(),
            new String[]{
                    LocaleController.getString("LLMProviderOpenAI", R.string.LLMProviderOpenAI),
                    LocaleController.getString("LLMProviderGemini", R.string.LLMProviderGemini),
                    LocaleController.getString("LLMProviderGroq", R.string.LLMProviderGroq),
                    LocaleController.getString("LLMProviderDeepSeek", R.string.LLMProviderDeepSeek),
                    LocaleController.getString("LLMProviderXAI", R.string.LLMProviderXAI),
                    LocaleController.getString("LLMProviderZhipuAI", R.string.LLMProviderZhipuAI),
                    LocaleController.getString("LLMProviderMistral", R.string.LLMProviderMistral),
                    LocaleController.getString("LLMProviderOpenRouter", R.string.LLMProviderOpenRouter),
                    LocaleController.getString("LLMProviderQwen", R.string.LLMProviderQwen),
                    LocaleController.getString("LLMProviderMoonshot", R.string.LLMProviderMoonshot),
                    LocaleController.getString("LLMProviderSiliconFlow", R.string.LLMProviderSiliconFlow),
                    LocaleController.getString("LLMProviderCustom", R.string.LLMProviderCustom),
                    "Cerebras",
                    "Ollama Cloud",
                    "Vercel AI Gateway"
            }, null));
    private final AbstractConfigCell llmApiFormatRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getLlmApiFormat(),
            new String[]{
                    LocaleController.getString("LLMApiFormatOpenAIChat", R.string.LLMApiFormatOpenAIChat),
                    LocaleController.getString("LLMApiFormatOpenAIResponse", R.string.LLMApiFormatOpenAIResponse),
                    LocaleController.getString("LLMApiFormatAnthropic", R.string.LLMApiFormatAnthropic),
                    LocaleController.getString("LLMApiFormatCustom", R.string.LLMApiFormatCustom)
            }, null));
    private final AbstractConfigCell llmApiFormatDescRow = cellGroup.appendCell(new ConfigCellCustom("LLMApiFormatDesc", CellGroup.ITEM_TYPE_TEXT, false));
    private final AbstractConfigCell llmApiUrlRow = cellGroup.appendCell(new ConfigCellTextInput(null, NaConfig.INSTANCE.getLlmApiUrl(), "https://api.openai.com/v1", null));
    private final AbstractConfigCell dividerProvider = cellGroup.appendCell(new ConfigCellDivider());

    // --- Credential section ---
    private final AbstractConfigCell headerCredential = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString("LLMApiKey", R.string.LLMApiKey)));
    private final AbstractConfigCell llmApiKeysRow = cellGroup.appendCell(new ConfigCellCustom("LlmKeysRow", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true));
    private final AbstractConfigCell llmModelRow = cellGroup.appendCell(new ConfigCellCustom("LLMModel", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true));
    private final AbstractConfigCell llmFetchModelsRow = cellGroup.appendCell(new ConfigCellCustom("LLMFetchModels", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true));
    private final AbstractConfigCell llmKeyFailoverRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getLlmKeyFailover(), LocaleController.getString(R.string.LLMKeyFailoverNotice)));
    private final AbstractConfigCell dividerCredential = cellGroup.appendCell(new ConfigCellDivider());

    // --- Advanced section ---
    private final AbstractConfigCell headerAdvanced = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.LlmPromptModelHeader)));
    private final AbstractConfigCell llmTranslationPromptRow = cellGroup.appendCell(new ConfigCellTextInput(null, NaConfig.INSTANCE.getLlmTranslationPrompt(), LocaleController.getString("LLMTranslationPromptNotice", R.string.LLMTranslationPromptNotice) + "\n\n" + LLMTranslator.DEFAULT_USER_PROMPT, null));
    private final AbstractConfigCell llmUseContextRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getLlmUseContext(), LocaleController.getString("LLMUseContextNotice", R.string.LLMUseContextNotice)));
    private final AbstractConfigCell llmContextSizeRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getLlmContextSize(),
            new String[]{"3", "5", "10", "20"}, null));
    private final AbstractConfigCell llmTemperatureRow = cellGroup.appendCell(new ConfigCellCustom("LLMTemperature", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true));
    private final AbstractConfigCell llmThinkingRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getLlmThinkingLevel(),
            new String[]{
                    LocaleController.getString(R.string.LLMThinkingOff),
                    LocaleController.getString(R.string.LLMThinkingLow),
                    LocaleController.getString(R.string.LLMThinkingDefault)
            }, null));
    private final AbstractConfigCell llmThinkingDescRow = cellGroup.appendCell(new ConfigCellCustom("LLMThinkingDesc", CellGroup.ITEM_TYPE_TEXT, false));
    private final AbstractConfigCell dividerAdvanced = cellGroup.appendCell(new ConfigCellDivider());

    // --- Test section ---
    private final AbstractConfigCell llmTestConnectionRow = cellGroup.appendCell(new ConfigCellCustom("LLMTestConnection", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true));
    private final AbstractConfigCell dividerTest = cellGroup.appendCell(new ConfigCellDivider());

    private final Runnable keysChanged = () -> AndroidUtilities.runOnUIThread(this::refreshCredentialRows);

    @Override
    public String getTitle() {
        return LocaleController.getString("LLMTranslatorSettings", R.string.LLMTranslatorSettings);
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);

        setCanNotChange();
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        cellGroup.setListAdapter(listView, listAdapter);

        listView.setOnItemClickListener((view1, position) -> {
            AbstractConfigCell row = cellGroup.rows.get(position);
            if (row instanceof ConfigCellSelectBox) {
                ((ConfigCellSelectBox) row).onClick(view1);
            } else if (row instanceof ConfigCellTextCheck) {
                ((ConfigCellTextCheck) row).onClick((org.telegram.ui.Cells.TextCheckCell) view1);
            } else if (row instanceof ConfigCellTextInput) {
                ((ConfigCellTextInput) row).onClick();
            } else if (row == llmApiKeysRow) {
                presentFragment(new LlmKeysActivity(currentProvider()));
            } else if (row == llmModelRow) {
                showModelPicker(context, false);
            } else if (row == llmTemperatureRow) {
                showTemperatureDialog(context, position);
            } else if (row == llmFetchModelsRow) {
                showModelPicker(context, true);
            } else if (row == llmTestConnectionRow) {
                testConnection(context);
            }
        });

        cellGroup.callBackSettingsChanged = (key, newValue) -> {
            if (key.equals(NaConfig.INSTANCE.getLlmProvider().getKey())) {
                onProviderChanged();
            } else if (key.equals(NaConfig.INSTANCE.getLlmApiFormat().getKey())) {
                updateRows();
            } else if (key.equals(NaConfig.INSTANCE.getLlmApiUrl().getKey())) {
                refreshCredentialRows();
            }
        };

        LlmKeyStore.addListener(keysChanged);
        addRowsToMap();
        return view;
    }

    @Override
    public void onFragmentDestroy() {
        LlmKeyStore.removeListener(keysChanged);
        super.onFragmentDestroy();
    }

    private static int currentProvider() {
        return NaConfig.INSTANCE.getLlmProvider().Int();
    }

    /**
     * A provider switch must not keep the previous provider's model (Groq showed a Gemini model):
     * the model becomes valid for the new provider at once (cached list or default) and again
     * once the key's model list has been fetched.
     */
    private void onProviderChanged() {
        int provider = currentProvider();
        LlmKeyStore.onProviderChanged();
        LlmModelCache.ensureValidModel(provider, true);
        updateRows();
        refreshCredentialRows();
        autoFetchModels(provider, true);
    }

    private void autoFetchModels(int provider, boolean strict) {
        String key = LlmKeyStore.getActiveKey(provider);
        if (TextUtils.isEmpty(key)) return;
        LlmModelCache.refreshIfStale(provider, key, (models, error) -> {
            if (models != null && provider == currentProvider()) {
                LlmModelCache.ensureValidModel(provider, strict);
                refreshCredentialRows();
            }
        });
    }

    private void refreshCredentialRows() {
        if (listAdapter == null) return;
        for (AbstractConfigCell row : new AbstractConfigCell[]{llmApiKeysRow, llmModelRow}) {
            int idx = cellGroup.rows.indexOf(row);
            if (idx >= 0) listAdapter.notifyItemChanged(idx);
        }
    }

    @Override
    protected void setCanNotChange() {
        boolean isCustom = currentProvider() == LLMTranslator.PROVIDER_CUSTOM;

        cellGroup.rows.remove(llmApiFormatRow);
        cellGroup.rows.remove(llmApiFormatDescRow);
        cellGroup.rows.remove(llmApiUrlRow);
        cellGroup.rows.remove(llmTemperatureRow);

        if (isCustom) {
            int idx = cellGroup.rows.indexOf(llmProviderRow) + 1;
            cellGroup.rows.add(idx++, llmApiFormatRow);
            cellGroup.rows.add(idx++, llmApiFormatDescRow);
            cellGroup.rows.add(idx, llmApiUrlRow);
        }
        if (getEffectiveApiFormat() != LLMTranslator.API_FORMAT_ANTHROPIC) {
            cellGroup.rows.add(cellGroup.rows.indexOf(llmThinkingRow), llmTemperatureRow);
            normalizeTemperatureConfig();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listAdapter != null) {
            int provider = currentProvider();
            LlmModelCache.ensureValidModel(provider, false);
            updateRows();
            refreshCredentialRows();
            autoFetchModels(provider, false);
        }
    }

    // --- Model ---
    private void showModelPicker(Context context, boolean forceRefresh) {
        int provider = currentProvider();
        ConfigItem modelConfig = LLMTranslator.getModelConfig(provider);
        if (modelConfig == null) return;
        String key = LlmKeyStore.getActiveKey(provider);
        if (TextUtils.isEmpty(key)) {
            // no key yet: a list cannot be fetched, but a model id can still be typed
            LlmModelPicker.showCustomInput(context, getResourceProvider(), modelConfig.String(), model -> {
                modelConfig.setConfigString(model);
                refreshCredentialRows();
            });
            return;
        }
        LlmModelPicker.show(context, getResourceProvider(), provider, key, LLMTranslator.getModel(provider), forceRefresh, model -> {
            modelConfig.setConfigString(model);
            refreshCredentialRows();
        });
    }

    private int getEffectiveApiFormat() {
        return currentProvider() == LLMTranslator.PROVIDER_CUSTOM
                ? NaConfig.INSTANCE.getLlmApiFormat().Int()
                : LLMTranslator.API_FORMAT_OPENAI_CHAT;
    }

    private double getNormalizedTemperature() {
        return LLMTranslator.parseTemperature(NaConfig.INSTANCE.getLlmTemperature().String());
    }

    private String formatTemperature(double value) {
        return String.format(java.util.Locale.US, "%.1f", value);
    }

    private void normalizeTemperatureConfig() {
        String normalized = Double.toString(getNormalizedTemperature());
        if (!normalized.equals(NaConfig.INSTANCE.getLlmTemperature().String())) {
            NaConfig.INSTANCE.getLlmTemperature().setConfigString(normalized);
        }
    }

    // --- Temperature dialog ---
    private void showTemperatureDialog(Context context, int position) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(LocaleController.getString("LLMTemperature", R.string.LLMTemperature));

        android.widget.LinearLayout layout = new android.widget.LinearLayout(context);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(8), AndroidUtilities.dp(24), AndroidUtilities.dp(8));

        double currentTemp = getNormalizedTemperature();

        android.widget.TextView label = new android.widget.TextView(context);
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);
        label.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        label.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        label.setText(formatTemperature(currentTemp));
        layout.addView(label, org.telegram.ui.Components.LayoutHelper.createLinear(
            org.telegram.ui.Components.LayoutHelper.WRAP_CONTENT,
            org.telegram.ui.Components.LayoutHelper.WRAP_CONTENT,
            android.view.Gravity.CENTER_HORIZONTAL, 0, 0, 0, 8));

        org.telegram.ui.Components.SeekBarView seekBar = new org.telegram.ui.Components.SeekBarView(context);
        seekBar.setReportChanges(true);
        float[] tempValue = {(float) currentTemp};
        seekBar.setDelegate(new org.telegram.ui.Components.SeekBarView.SeekBarViewDelegate() {
            @Override
            public void onSeekBarDrag(boolean stop, float progress) {
                tempValue[0] = progress * 2.0f;
                label.setText(formatTemperature(tempValue[0]));
            }

            @Override
            public void onSeekBarPressed(boolean pressed) {
            }
        });
        seekBar.setProgress((float) (currentTemp / 2.0));
        layout.addView(seekBar, org.telegram.ui.Components.LayoutHelper.createLinear(
            org.telegram.ui.Components.LayoutHelper.MATCH_PARENT, 38));

        builder.setView(layout);
        builder.setPositiveButton(LocaleController.getString("OK", R.string.OK), (d, v) -> {
            NaConfig.INSTANCE.getLlmTemperature().setConfigString(formatTemperature(tempValue[0]));
            listAdapter.notifyItemChanged(position);
        });
        showDialog(builder.create());
    }

    // --- Test connection ---
    private void testConnection(Context context) {
        int provider = currentProvider();
        LlmKeyStore.Entry account = LlmKeyStore.getActive(provider);
        if (account == null) {
            LlmErrors.showDialog(context, getResourceProvider(), LlmErrors.describe(0, "API key is empty", null), null);
            return;
        }
        String model = LLMTranslator.getModel(provider);
        if (TextUtils.isEmpty(model)) {
            LlmErrors.showDialog(context, getResourceProvider(), LlmErrors.describe(400, "model is empty", model), null);
            return;
        }
        String customUrl = provider == LLMTranslator.PROVIDER_CUSTOM ? NaConfig.INSTANCE.getLlmApiUrl().String() : null;
        int apiFormat = NaConfig.INSTANCE.getLlmApiFormat().Int();

        AlertDialog progress = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER, getResourceProvider());
        progress.setCanCancel(false);
        progress.show();

        new Thread(() -> {
            LLMTranslator.TestResult result = LLMTranslator.testConnectionDetailed(provider, account.key, model, customUrl, apiFormat);
            if (provider == LlmProviders.OPENROUTER) {
                LlmKeysActivity.fetchOpenRouterCredits(account.key);
            }
            AndroidUtilities.runOnUIThread(() -> {
                progress.dismiss();
                if (getParentActivity() == null) return;
                showTestResult(getParentActivity(), provider, account, model, result);
            });
        }, "llm-test").start();
    }

    private void showTestResult(Context context, int provider, LlmKeyStore.Entry account, String model, LLMTranslator.TestResult result) {
        StringBuilder info = new StringBuilder();
        info.append(LocaleController.formatString(R.string.LlmTestAccount, account.label)).append('\n');
        info.append(LocaleController.formatString(R.string.LlmTestModel, model)).append('\n');
        info.append(LocaleController.formatString(R.string.LlmTestLatency, String.format(Locale.US, "%,d", result.latencyMs)));
        String quota = LlmQuotaStore.formatDetails(provider, account.key);
        if (!TextUtils.isEmpty(quota)) {
            info.append("\n\n").append(quota);
        }
        if (result.ok) {
            new AlertDialog.Builder(context, getResourceProvider())
                    .setTitle(LocaleController.getString(R.string.LLMTestSuccess))
                    .setMessage(info.toString())
                    .setPositiveButton(LocaleController.getString(R.string.OK), null)
                    .show();
        } else {
            LlmErrors.Info error = LlmErrors.describe(result.code, result.raw, model, result.cfRay);
            if (result.code == 404) {
                // the listed model is not usable with this key: move to a model that is
                List<String> models = LlmModelCache.get(provider, account.key);
                if (models != null && !models.isEmpty() && LlmModelCache.ensureValidModel(provider, true)) {
                    info.append("\n\n").append(LocaleController.formatString(R.string.LlmTestSwitchedModel, LLMTranslator.getModel(provider)));
                }
            }
            LlmErrors.showDialog(context, getResourceProvider(), error, info.toString());
        }
        refreshCredentialRows();
    }

    // --- Adapter ---
    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial, boolean divider) {
            AbstractConfigCell row = cellGroup.rows.get(position);

            if (row == llmApiKeysRow) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                int provider = currentProvider();
                List<LlmKeyStore.Entry> keys = LlmKeyStore.getKeys(provider);
                LlmKeyStore.Entry active = LlmKeyStore.getActive(provider);
                String value;
                if (active == null) {
                    value = LocaleController.getString(R.string.LlmKeysNone);
                } else if (keys.size() > 1) {
                    value = LocaleController.formatString(R.string.LlmKeysActiveOf, active.label, keys.size());
                } else {
                    value = active.label;
                }
                cell.setTextAndValue(LocaleController.getString(R.string.LlmKeysTitle), value, divider);
            } else if (row == llmModelRow) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                cell.setTextAndValue(LocaleController.getString("LLMModelName", R.string.LLMModelName), LLMTranslator.getModel(currentProvider()), divider);
            } else if (row == llmFetchModelsRow) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                cell.setText(LocaleController.getString("LLMFetchModels", R.string.LLMFetchModels), divider);
                cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2));
            } else if (row == llmTemperatureRow) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                cell.setTextAndValue(LocaleController.getString("LLMTemperature", R.string.LLMTemperature),
                    formatTemperature(getNormalizedTemperature()), divider);
            } else if (row == llmTestConnectionRow) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                cell.setText(LocaleController.getString("LLMTestConnection", R.string.LLMTestConnection), divider);
                cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2));
            } else if (row == llmThinkingDescRow) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                cell.setText(LocaleController.getString(R.string.LLMThinkingDesc));
            } else if (row == llmApiFormatDescRow) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                int format = NaConfig.INSTANCE.getLlmApiFormat().Int();
                String desc;
                switch (format) {
                    case 1: desc = LocaleController.getString("LLMApiFormatOpenAIResponseDesc", R.string.LLMApiFormatOpenAIResponseDesc); break;
                    case 2: desc = LocaleController.getString("LLMApiFormatAnthropicDesc", R.string.LLMApiFormatAnthropicDesc); break;
                    case 3: desc = LocaleController.getString("LLMApiFormatCustomDesc", R.string.LLMApiFormatCustomDesc); break;
                    default: desc = LocaleController.getString("LLMApiFormatOpenAIChatDesc", R.string.LLMApiFormatOpenAIChatDesc); break;
                }
                cell.setText(desc);
            } else {
                // Default binding for headers, select boxes, text inputs, etc.
                row.onBindViewHolder(holder);
            }
        }
    }
}
