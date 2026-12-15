package tw.nekomimi.nekogram.llm.ui;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.exteragram.messenger.preferences.BasePreferencesActivity;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.List;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import tw.nekomimi.nekogram.llm.LlmKeyStore;
import tw.nekomimi.nekogram.llm.LlmModelCache;
import tw.nekomimi.nekogram.llm.LlmProviders;
import tw.nekomimi.nekogram.llm.LlmQuotaStore;
import tw.nekomimi.nekogram.utils.HttpClient;

/**
 * API keys of one LLM provider: add, rename, edit, delete, drag to reorder and pick the active
 * key. Each row shows the last quota the provider reported for that key.
 */
public class LlmKeysActivity extends BasePreferencesActivity {

    private static final int MENU_ADD = 1;
    private static final int BUTTON_ADD = 2;

    private final int provider;
    private int keysSection = -1;
    private final Runnable refresh = this::refreshRows;

    public LlmKeysActivity(int provider) {
        this.provider = provider;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    protected CharSequence getTitle() {
        return LocaleController.getString(R.string.LlmKeysTitle);
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        setHeaderTitle(null);
        listView.addOnScrollListener(new androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(androidx.recyclerview.widget.RecyclerView recyclerView, int dx, int dy) {
                updateHeaderTitle();
            }
        });
        listView.listenReorder(this::whenReordered);
        listView.allowReorder(true);

        simpleActionBar.createMenu().addItem(MENU_ADD, R.drawable.msg_add);
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_ADD) {
                    showKeyEditor(null);
                }
            }
        });
        LlmKeyStore.addListener(refresh);
        LlmQuotaStore.addListener(refresh);
        refreshCredits();
        return view;
    }

    @Override
    public void onFragmentDestroy() {
        LlmKeyStore.removeListener(refresh);
        LlmQuotaStore.removeListener(refresh);
        super.onFragmentDestroy();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshRows();
    }

    private void refreshRows() {
        if (listView != null && listView.adapter != null && !listView.isReordering()) {
            listView.adapter.update(true);
        }
    }

    private void setHeaderTitle(CharSequence title) {
        if (simpleActionBar != null) {
            simpleActionBar.setTitle(title);
        } else {
            actionBar.setTitle(title);
        }
    }

    private void updateHeaderTitle() {
        if (listView == null || listView.layoutManager == null) return;
        boolean topVisible = listView.layoutManager.findFirstVisibleItemPosition() <= 0;
        setHeaderTitle(topVisible ? null : getTitle());
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        String providerName = LlmKeyStore.getProviderName(provider);
        items.add(UItem.asTopView(getTitle(), LocaleController.formatString(R.string.LlmKeysInfo, providerName), "RestrictedEmoji", "🔑"));
        List<LlmKeyStore.Entry> keys = LlmKeyStore.getKeys(provider);
        LlmKeyStore.Entry active = LlmKeyStore.getActive(provider);
        items.add(UItem.asHeader(LocaleController.formatString(R.string.LlmKeysHeader, providerName)));
        keysSection = adapter.reorderSectionStart();
        for (LlmKeyStore.Entry entry : keys) {
            boolean isActive = active != null && active.id.equals(entry.id);
            LlmKeyCell.Row row = new LlmKeyCell.Row(provider, entry, isActive);
            items.add(LlmKeyCell.Factory.of(row, v -> setActive(entry)));
        }
        adapter.reorderSectionEnd();
        items.add(UItem.asButton(BUTTON_ADD, R.drawable.msg_add, LocaleController.getString(R.string.LlmKeyAdd)).accent());
        items.add(UItem.asShadow(LocaleController.getString(keys.size() > 1 ? R.string.LlmKeysFooterMany : R.string.LlmKeysFooter)));
    }

    private void whenReordered(int id, ArrayList<UItem> items) {
        if (id != keysSection) return;
        ArrayList<String> order = new ArrayList<>();
        for (UItem item : items) {
            if (item.object instanceof LlmKeyCell.Row) {
                order.add(((LlmKeyCell.Row) item.object).entry.id);
            }
        }
        LlmKeyStore.reorder(provider, order);
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == BUTTON_ADD) {
            showKeyEditor(null);
            return;
        }
        if (!(item.object instanceof LlmKeyCell.Row)) return;
        LlmKeyStore.Entry entry = ((LlmKeyCell.Row) item.object).entry;
        boolean isActive = ((LlmKeyCell.Row) item.object).active;
        ItemOptions.makeOptions(this, view)
                .addIf(!isActive, R.drawable.msg_select, LocaleController.getString(R.string.LlmKeyUse), () -> setActive(entry))
                .add(R.drawable.msg_edit, LocaleController.getString(R.string.LlmKeyEdit), () -> showKeyEditor(entry))
                .add(R.drawable.msg_copy, LocaleController.getString(R.string.LlmKeyCopy), () -> {
                    if (AndroidUtilities.addToClipboard(entry.key)) {
                        BulletinFactory.of(this).createCopyBulletin(LocaleController.getString(R.string.TextCopied)).show();
                    }
                })
                .add(R.drawable.msg_delete, LocaleController.getString(R.string.Delete), true, () -> confirmDelete(entry))
                .setScrimViewBackground(listView.getClipBackground(view))
                .setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT)
                .show();
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        // long press starts dragging the key (reorder)
        return false;
    }

    private void setActive(LlmKeyStore.Entry entry) {
        LlmKeyStore.setActive(provider, entry.id);
        LlmModelCache.refreshIfStale(provider, entry.key, (models, error) -> {
            if (models != null) LlmModelCache.ensureValidModel(provider, false);
        });
    }

    private void confirmDelete(LlmKeyStore.Entry entry) {
        if (getParentActivity() == null) return;
        AlertDialog dialog = new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(LocaleController.getString(R.string.LlmKeyDeleteTitle))
                .setMessage(AndroidUtilities.replaceTags(LocaleController.formatString(R.string.LlmKeyDeleteInfo, entry.label)))
                .setPositiveButton(LocaleController.getString(R.string.Delete), (d, w) -> LlmKeyStore.remove(provider, entry.id))
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .create();
        showDialog(dialog);
        View button = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (button instanceof TextView) {
            ((TextView) button).setTextColor(Theme.getColor(Theme.key_text_RedBold));
        }
    }

    private EditTextBoldCursor makeField(Context context, String hint, String value, boolean secret) {
        EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        field.setHintColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, getResourceProvider()));
        field.setHeaderHintColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, getResourceProvider()));
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, getResourceProvider()));
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField, getResourceProvider()),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, getResourceProvider()),
                Theme.getColor(Theme.key_text_RedRegular, getResourceProvider()));
        field.setBackground(null);
        field.setSingleLine(true);
        field.setTransformHintToHeader(true);
        field.setHintText(hint);
        field.setInputType(secret
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        field.setText(value != null ? value : "");
        field.setPadding(0, 0, 0, 0);
        return field;
    }

    /** Add (entry == null) or edit a key: label and the key itself. */
    private void showKeyEditor(LlmKeyStore.Entry entry) {
        Context context = getParentActivity();
        if (context == null) return;
        boolean editing = entry != null;

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        EditTextBoldCursor labelField = makeField(context, LocaleController.getString(R.string.LlmKeyLabel),
                editing ? entry.label : LlmKeyStore.nextLabel(provider), false);
        EditTextBoldCursor keyField = makeField(context, LocaleController.getString(R.string.LlmKeyValue),
                editing ? entry.key : "", true);
        layout.addView(labelField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 58, 24, 4, 24, 0));
        layout.addView(keyField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 58, 24, 8, 24, 4));

        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(editing ? R.string.LlmKeyEditTitle : R.string.LlmKeyAddTitle));
        builder.setSubtitle(LlmKeyStore.getProviderName(provider));
        builder.setView(layout);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Save), null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> AndroidUtilities.runOnUIThread(() -> {
            EditTextBoldCursor focus = editing ? labelField : keyField;
            focus.requestFocus();
            focus.setSelection(focus.length());
            AndroidUtilities.showKeyboard(focus);
        }, 150));
        showDialog(dialog);
        View save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (save != null) {
            save.setOnClickListener(v -> {
                String label = labelField.getText().toString().trim();
                String key = keyField.getText().toString().trim().replace("\n", "");
                if (key.isEmpty()) {
                    AndroidUtilities.shakeViewSpring(keyField);
                    return;
                }
                boolean keyChanged = !editing || !key.equals(entry.key);
                if (editing) {
                    LlmKeyStore.update(provider, entry.id, label, key);
                } else {
                    LlmKeyStore.add(provider, label, key);
                }
                dialog.dismiss();
                if (keyChanged) {
                    // new or changed key: learn which models it can use right away
                    LlmModelCache.fetch(provider, key, (models, error) -> {
                        if (models != null) LlmModelCache.ensureValidModel(provider, false);
                    });
                    if (provider == LlmProviders.OPENROUTER) refreshCredits();
                }
            });
        }
    }

    /** OpenRouter tells the remaining credits of a key on GET /api/v1/key. */
    private void refreshCredits() {
        if (provider != LlmProviders.OPENROUTER) return;
        List<LlmKeyStore.Entry> keys = LlmKeyStore.getKeys(provider);
        new Thread(() -> {
            for (LlmKeyStore.Entry entry : keys) {
                fetchOpenRouterCredits(entry.key);
            }
        }, "llm-credits").start();
    }

    /** Blocking; stores the credits of an OpenRouter key in {@link LlmQuotaStore}. */
    public static void fetchOpenRouterCredits(String key) {
        if (TextUtils.isEmpty(key)) return;
        Request request = new Request.Builder()
                .url("https://openrouter.ai/api/v1/key")
                .header("Authorization", "Bearer " + key.trim())
                .get()
                .build();
        try (Response response = HttpClient.INSTANCE.getLlmInstance().newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) return;
            JSONObject data = new JSONObject(body.string()).optJSONObject("data");
            if (data == null) return;
            double remaining = data.isNull("limit_remaining") ? Double.NaN : data.optDouble("limit_remaining", Double.NaN);
            double usage = data.optDouble("usage", Double.NaN);
            LlmQuotaStore.setCredits(key, remaining, usage);
        } catch (Exception ignored) {
        }
    }
}
