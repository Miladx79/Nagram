package tw.nekomimi.nekogram.helpers;

import android.app.Activity;
import android.net.Uri;
import android.text.InputFilter;
import android.text.TextUtils;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import xyz.nextalone.nagram.NaConfig;

/**
 * Ask for the file name before a file is sent (entinyGram DocumentRenameHelper.kt, #200 4979e2bb).
 * Only the name the recipient sees changes; the file on the phone is left alone.
 * Setting: Chat settings > Chat > "Rename files before sending" (NaConfig.renameDocumentsBeforeSending, default off).
 */
public final class DocumentRenameHelper {

    public interface Send {
        /** @param names original path or uri string -> new file name (only for names the user changed) */
        void run(Map<String, String> names);
    }

    private DocumentRenameHelper() {
    }

    public static void prepare(List<String> paths, List<Uri> uris, List<SendMessagesHelper.SendingMediaInfo> media, boolean eligible, Send send) {
        if (!eligible || !NaConfig.INSTANCE.getRenameDocumentsBeforeSending().Bool()) {
            send.run(Collections.emptyMap());
            return;
        }
        final LinkedHashMap<String, Uri> sources = new LinkedHashMap<>();
        if (paths != null) {
            for (String p : paths) {
                if (p != null) sources.put(p, null);
            }
        }
        if (uris != null) {
            for (Uri u : uris) {
                if (u != null) sources.put(u.toString(), u);
            }
        }
        if (media != null) {
            for (SendMessagesHelper.SendingMediaInfo item : media) {
                if (item == null || item.isVideo || item.isLivePhoto) continue;
                if (item.path != null) {
                    sources.put(item.path, null);
                } else if (item.uri != null) {
                    sources.put(item.uri.toString(), item.uri);
                }
            }
        }
        if (sources.isEmpty()) {
            send.run(Collections.emptyMap());
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            final BaseFragment fragment = LaunchActivity.getLastFragment();
            final Activity context = fragment != null ? fragment.getParentActivity() : null;
            if (fragment == null || context == null) {
                send.run(Collections.emptyMap());
                return;
            }
            final Theme.ResourcesProvider theme = fragment.getResourceProvider();
            Utilities.globalQueue.postRunnable(() -> {
                final LinkedHashMap<String, String> names = new LinkedHashMap<>();
                for (Map.Entry<String, Uri> e : sources.entrySet()) {
                    String name;
                    if (e.getValue() == null) {
                        name = new File(e.getKey()).getName();
                    } else {
                        try {
                            name = MediaController.getFileName(e.getValue());
                        } catch (Exception ex) {
                            name = null;
                        }
                    }
                    names.put(e.getKey(), name == null ? "" : name);
                }
                AndroidUtilities.runOnUIThread(() -> show(fragment, context, theme, names, send));
            });
        });
    }

    private static void show(BaseFragment fragment, Activity context, Theme.ResourcesProvider theme, LinkedHashMap<String, String> names, Send send) {
        if (fragment != LaunchActivity.getLastFragment() || fragment.getParentActivity() != context || context.isFinishing() || context.isDestroyed()) {
            send.run(Collections.emptyMap());
            return;
        }
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(24);
        container.setPadding(pad, 0, pad, 0);
        final LinkedHashMap<String, EditTextBoldCursor> fields = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : names.entrySet()) {
            String name = e.getValue();
            EditTextBoldCursor field = new EditTextBoldCursor(context);
            field.setSingleLine(true);
            field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, theme));
            field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, theme));
            field.setCursorColor(Theme.getColor(Theme.key_dialogInputFieldActivated, theme));
            field.setLineColors(Theme.getColor(Theme.key_dialogInputField, theme), Theme.getColor(Theme.key_dialogInputFieldActivated, theme), Theme.getColor(Theme.key_text_RedRegular, theme));
            field.setHint(name);
            field.setText(name);
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(255)});
            int dot = name.lastIndexOf('.');
            try {
                field.setSelection(0, dot > 0 ? dot : name.length());
            } catch (Exception ignore) {
            }
            container.addView(field, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 4, 0, 4));
            fields.put(e.getKey(), field);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, theme);
        builder.setTitle(LocaleController.getString(R.string.RenameDocumentsTitle));
        builder.setView(container);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Send), (d, w) -> {
            HashMap<String, String> overrides = new HashMap<>();
            for (Map.Entry<String, EditTextBoldCursor> e : fields.entrySet()) {
                String typed = e.getValue().getText() == null ? "" : e.getValue().getText().toString().trim();
                String value;
                try {
                    value = FileLoader.fixFileName(typed);
                } catch (Exception ex) {
                    FileLog.e(ex);
                    value = null;
                }
                if (TextUtils.isEmpty(value) || TextUtils.isEmpty(value.trim()) || ".".equals(value) || "..".equals(value) || value.equals(names.get(e.getKey()))) {
                    continue;
                }
                overrides.put(e.getKey(), value);
            }
            send.run(overrides);
        });
        AlertDialog dialog = builder.create();
        if (fragment.showDialog(dialog) == null) {
            send.run(Collections.emptyMap());
        }
    }
}
