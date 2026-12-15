package tw.nekomimi.nekogram.llm.ui;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

import tw.nekomimi.nekogram.llm.LlmErrors;
import tw.nekomimi.nekogram.llm.LlmKeyStore;
import tw.nekomimi.nekogram.llm.LlmModelCache;

/**
 * "Select Model" dialog shared by the LLM settings and AI Chat: the chat models the key can use
 * (cached per provider + key, fetched when missing), a "Custom model ID…" row for anything
 * else, and Refresh to fetch the list again.
 */
public final class LlmModelPicker {

    private LlmModelPicker() {
    }

    /**
     * @param forceRefresh fetch the list even when a cached one exists (Fetch Available Models)
     * @param onPicked     receives the chosen model id
     */
    public static void show(Context context, Theme.ResourcesProvider resourcesProvider, int provider, String apiKey,
                            String current, boolean forceRefresh, Utilities.Callback<String> onPicked) {
        if (context == null) return;
        List<String> cached = forceRefresh ? null : LlmModelCache.get(provider, apiKey);
        if (cached != null) {
            showList(context, resourcesProvider, provider, apiKey, current, cached, onPicked);
            return;
        }
        if (TextUtils.isEmpty(apiKey)) {
            LlmErrors.showDialog(context, resourcesProvider, LlmErrors.describe(0, "API key is empty", null), null);
            return;
        }
        AlertDialog progress = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER, resourcesProvider);
        progress.setCanCancel(true);
        final boolean[] state = new boolean[2]; // [0] result handled, [1] cancelled by the user
        progress.setOnDismissListener(d -> {
            if (!state[0]) state[1] = true;
        });
        progress.show();
        LlmModelCache.fetch(provider, apiKey, (models, error) -> {
            if (state[1]) return;
            state[0] = true;
            progress.dismiss();
            if (models != null) {
                showList(context, resourcesProvider, provider, apiKey, current, models, onPicked);
            } else {
                LlmErrors.showDialog(context, resourcesProvider, error, LocaleController.getString(R.string.LlmModelsFetchFailedHint));
            }
        });
    }

    private static void showList(Context context, Theme.ResourcesProvider resourcesProvider, int provider, String apiKey,
                                 String current, List<String> models, Utilities.Callback<String> onPicked) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(LocaleController.getString(R.string.LLMSelectModel));
        LlmKeyStore.Entry entry = LlmKeyStore.findByKey(apiKey);
        String subtitle = LlmKeyStore.getProviderName(provider) + (entry != null ? " · " + entry.label : "");
        builder.setSubtitle(subtitle);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        final AlertDialog[] dialogRef = new AlertDialog[1];

        ArrayList<String> items = new ArrayList<>(models);
        if (!TextUtils.isEmpty(current) && !items.contains(current)) {
            // keep the custom / unlisted current model visible and checked
            items.add(0, current);
        }
        if (items.isEmpty()) {
            TextSettingsCell empty = new TextSettingsCell(context, resourcesProvider);
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider));
            empty.setText(LocaleController.getString(R.string.LLMNoModelsFound), false);
            layout.addView(empty, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        for (String model : items) {
            RadioColorCell cell = new RadioColorCell(context, resourcesProvider);
            cell.setPadding(AndroidUtilities.dp(4), 0, AndroidUtilities.dp(4), 0);
            cell.setCheckColor(Theme.getColor(Theme.key_radioBackground, resourcesProvider),
                    Theme.getColor(Theme.key_dialogRadioBackgroundChecked, resourcesProvider));
            cell.setTextAndValue(model, model.equals(current));
            cell.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), Theme.RIPPLE_MASK_ALL));
            cell.setOnClickListener(v -> {
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                onPicked.run(model);
            });
            layout.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        TextSettingsCell custom = new TextSettingsCell(context, resourcesProvider);
        custom.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider));
        custom.setText(LocaleController.getString(R.string.LlmCustomModelId), false);
        custom.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), Theme.RIPPLE_MASK_ALL));
        custom.setOnClickListener(v -> {
            if (dialogRef[0] != null) dialogRef[0].dismiss();
            showCustomInput(context, resourcesProvider, current, onPicked);
        });
        layout.addView(custom, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        builder.setView(layout);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setNeutralButton(LocaleController.getString(R.string.LlmRefreshModels), (d, w) ->
                show(context, resourcesProvider, provider, apiKey, current, true, onPicked));
        dialogRef[0] = builder.create();
        dialogRef[0].show();
    }

    /** Free text model id, for models the list does not show (or providers without a list). */
    public static void showCustomInput(Context context, Theme.ResourcesProvider resourcesProvider, String current, Utilities.Callback<String> onPicked) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(LocaleController.getString(R.string.LlmCustomModelId));

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        editText.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, resourcesProvider));
        editText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        editText.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider));
        editText.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField, resourcesProvider),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider),
                Theme.getColor(Theme.key_text_RedRegular, resourcesProvider));
        editText.setBackground(null);
        editText.setSingleLine(true);
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editText.setGravity(Gravity.LEFT);
        editText.setHint("gpt-4.1-mini");
        editText.setText(current != null ? current : "");
        editText.setSelection(editText.length());
        editText.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8));
        layout.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 4, 24, 4));

        builder.setView(layout);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> {
            String value = editText.getText().toString().trim();
            if (!value.isEmpty()) onPicked.run(value);
        });
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> AndroidUtilities.runOnUIThread(() -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        }, 150));
        dialog.show();
    }
}
