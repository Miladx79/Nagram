package com.radolyn.ayugram.ui;

import org.telegram.tlgen.*;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;

import com.exteragram.messenger.preferences.BasePreferencesActivity;
import com.radolyn.ayugram.messages.AyuArchive;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Search across every saved deleted message and edit, based on DeletedMessageSearchActivity. */
public class AyuArchiveSearchActivity extends BasePreferencesActivity {
    private static final int BUTTON_SEARCH = 1;
    private static final int RESULT_BASE = 28000;

    private String query = "";
    private List<AyuArchive.SearchResult> results = new ArrayList<>();
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault());

    @Override
    protected CharSequence getTitle() {
        return LocaleController.getString(R.string.AyuArchiveSearch);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asButton(BUTTON_SEARCH, LocaleController.getString(R.string.AyuArchiveSearch),
                TextUtils.isEmpty(query.trim()) ? LocaleController.getString(R.string.AyuArchiveSearchHint) : query));
        items.add(UItem.asShadow(null));
        if (!TextUtils.isEmpty(query.trim())) {
            if (results.isEmpty()) {
                items.add(UItem.asShadow(LocaleController.getString(R.string.AyuArchiveSearchEmpty)));
            } else {
                for (int index = 0; index < results.size(); index++) {
                    AyuArchive.SearchResult result = results.get(index);
                    items.add(UItem.asButton(RESULT_BASE + index, dialogName(result.dialogId), resultSubtitle(result)));
                }
            }
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == BUTTON_SEARCH) {
            showSearchInput();
        } else if (item.id >= RESULT_BASE && item.id < RESULT_BASE + results.size()) {
            showResult(results.get(item.id - RESULT_BASE));
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void showSearchInput() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setBackground(null);
        editText.setLineColors(Theme.getColor(Theme.key_dialogInputField), Theme.getColor(Theme.key_dialogInputFieldActivated), Theme.getColor(Theme.key_text_RedBold));
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        editText.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        editText.setMaxLines(1);
        editText.setLines(1);
        editText.setSingleLine(true);
        editText.setInputType(InputType.TYPE_CLASS_TEXT);
        editText.setImeOptions(EditorInfo.IME_ACTION_DONE);
        editText.setGravity(Gravity.LEFT | Gravity.TOP);
        editText.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        editText.setCursorSize(AndroidUtilities.dp(20));
        editText.setCursorWidth(1.5f);
        editText.setPadding(0, AndroidUtilities.dp(4), 0, 0);
        editText.setText(query);
        editText.selectAll();
        FrameLayout container = new FrameLayout(context);
        container.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 36, Gravity.TOP | Gravity.LEFT, 24, 6, 24, 0));

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(LocaleController.getString(R.string.AyuArchiveSearch));
        builder.setView(container);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (dialog, which) -> {
            query = editText.getText() == null ? "" : editText.getText().toString().trim();
            runSearch();
        });
        AlertDialog dialog = builder.create();
        editText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                query = editText.getText() == null ? "" : editText.getText().toString().trim();
                dialog.dismiss();
                runSearch();
                return true;
            }
            return false;
        });
        dialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        showDialog(dialog);
    }

    private void refresh() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private void runSearch() {
        refresh();
        if (TextUtils.isEmpty(query.trim())) {
            results = new ArrayList<>();
            refresh();
            return;
        }
        final int account = currentAccount;
        final String requestedQuery = query;
        final long userId = getUserConfig().getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            ArrayList<AyuArchive.SearchResult> merged = new ArrayList<>(AyuArchive.search(userId, requestedQuery, false));
            merged.addAll(AyuArchive.search(userId, requestedQuery, true));
            merged.sort((a, b) -> Integer.compare(b.date, a.date));
            AndroidUtilities.runOnUIThread(() -> {
                if (!TextUtils.equals(query, requestedQuery) || currentAccount != account) {
                    return;
                }
                results = merged;
                refresh();
            });
        });
    }

    private String resultSubtitle(AyuArchive.SearchResult result) {
        String date = dateFormat.format(new Date(result.date * 1000L));
        String text = result.text;
        String snippet = (text.length() > 60 ? text.substring(0, 60) : text).replace("\n", " ");
        String tag = LocaleController.getString(result.isEdit ? R.string.AyuArchiveEditsCategory : R.string.AyuArchiveSearchDeletedTag);
        return tag + " • " + date + " — " + snippet;
    }

    private void showResult(AyuArchive.SearchResult result) {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(context, getResourceProvider())
                .setTitle(dialogName(result.dialogId))
                .setMessage(result.text)
                .setPositiveButton(LocaleController.getString(R.string.OK), null)
                .create());
    }

    private String dialogName(long dialogId) {
        if (dialogId == 0L) {
            return LocaleController.getString(R.string.SavedMessages);
        }
        TLGen_User user = dialogId > 0 ? getMessagesController().getUser(dialogId) : null;
        if (user != null) {
            return UserObject.getUserName(user);
        }
        TLGen_Chat chat = dialogId < 0 ? getMessagesController().getChat(-dialogId) : null;
        return chat != null ? chat.title : "ID " + dialogId;
    }
}
