package tw.nekomimi.nekogram.helpers;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.web.SearchEngine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

import tw.nekomimi.nekogram.settings.ReorderMenuActivity;
import xyz.nextalone.nagram.NaConfig;

/**
 * Port of / ProcessTextHelper (feature FI196): "Web search" and other apps' text actions
 * (dictionary, AI assistant, ...) in the message text selection menu; sortable and each can be turned off.
 * Saved order: one entry per line, "1key" (shown) or "0key" (hidden).
 */
public final class ProcessTextHelper {

    private static final int ORDER_START = 100;
    public static final String WEB_SEARCH_KEY = "web_search";
    // Nagram's own items of the overflow menu, sortable together with the apps
    public static final String SELECT_ALL_KEY = "select_all";
    public static final String SYSTEM_AI_KEY = "system_ai";
    /** Id the text selection menu handles itself (TextSelectionHelper.HYPEROS_AI). */
    public static final int SYSTEM_AI_ID = 6;
    private static final String GOOGLE_TRANSLATE_PACKAGE = "com.google.android.apps.translate";
    // default order of AI apps (user's choice), anything else after them, Bale last
    private static final String[] AI_PACKAGES = {
            "com.openai.chatgpt",
            "com.anthropic.claude",
            "ai.x.grok",
            "com.deepseek.chat",
            "ai.perplexity.app.android",
    };
    private static final String[] LAST_PACKAGES = {
            "ir.nasim",
    };

    private ProcessTextHelper() {
    }

    public static final class Action {
        public final String key;
        public final CharSequence label;
        public final Intent intent;

        Action(String key, CharSequence label, Intent intent) {
            this.key = key;
            this.label = label;
            this.intent = intent;
        }

        public Drawable loadIcon() {
            if (intent == null || intent.getComponent() == null) return null;
            try {
                return ApplicationLoader.applicationContext.getPackageManager().getActivityIcon(intent.getComponent());
            } catch (Exception e) {
                return null;
            }
        }
    }

    public static boolean isEnabled() {
        return NaConfig.INSTANCE.getSelectionProcessText().Bool();
    }

    public static void addItems(Menu menu) {
        if (!isEnabled()) return;
        try {
            int i = 0;
            for (Object[] p : getOrderedActions()) {
                if (!(Boolean) p[1]) continue;
                Action action = (Action) p[0];
                int id = Menu.NONE;
                if (SELECT_ALL_KEY.equals(action.key)) {
                    id = android.R.id.selectAll;
                } else if (SYSTEM_AI_KEY.equals(action.key)) {
                    id = SYSTEM_AI_ID;
                }
                MenuItem item = menu.add(R.id.nk_process_text, id, ORDER_START + i++, action.label);
                if (action.intent != null) item.setIntent(action.intent);
                Drawable icon = menuIcon(action);
                if (icon != null) item.setIcon(icon);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** @return true when the item was one of ours. */
    public static boolean launch(Context context, MenuItem item, CharSequence text) {
        if (item == null || item.getGroupId() != R.id.nk_process_text || item.getItemId() != Menu.NONE) return false;
        Intent intent = item.getIntent();
        if (intent == null || TextUtils.isEmpty(text)) return true;
        if (Intent.ACTION_WEB_SEARCH.equals(intent.getAction())) {
            String url = SearchEngine.getCurrent().getSearchURL(text.toString());
            if (url != null) {
                Browser.openUrl(context, url);
                return true;
            }
        } else {
            try {
                context.startActivity(new Intent(intent).putExtra(Intent.EXTRA_PROCESS_TEXT, text.toString()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        BulletinFactory.global().createErrorBulletin(LocaleController.getString(R.string.UnknownError)).show();
        return true;
    }

    // ---- saved order ----

    private static LinkedHashMap<String, Boolean> readSaved() {
        String raw = NaConfig.INSTANCE.getSelectionProcessTextItems().String();
        if (TextUtils.isEmpty(raw)) return null;
        LinkedHashMap<String, Boolean> out = new LinkedHashMap<>();
        for (String line : raw.split("\n")) {
            if (line.length() < 2) continue;
            String k = line.substring(1);
            if (!out.containsKey(k)) out.put(k, line.charAt(0) == '1');
        }
        return out;
    }

    private static void writeSaved(LinkedHashMap<String, Boolean> map) {
        if (map == null) {
            NaConfig.INSTANCE.getSelectionProcessTextItems().setConfigString("");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Boolean> e : map.entrySet()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.getValue() ? '1' : '0').append(e.getKey());
        }
        NaConfig.INSTANCE.getSelectionProcessTextItems().setConfigString(sb.toString());
    }

    /** Each element: {Action, Boolean shown}. Saved ones first in saved order, new apps after them (off), like . */
    public static List<Object[]> getOrderedActions() {
        List<Action> available = getAvailableActions();
        LinkedHashMap<String, Boolean> saved = readSaved();
        ArrayList<Object[]> out = new ArrayList<>();
        if (saved == null) {
            for (Action a : available) out.add(new Object[]{a, defaultShown(a.key)});
            return out;
        }
        HashMap<String, Action> byKey = new HashMap<>();
        for (Action a : available) byKey.put(a.key, a);
        for (java.util.Map.Entry<String, Boolean> e : saved.entrySet()) {
            Action a = byKey.get(e.getKey());
            if (a != null) out.add(new Object[]{a, e.getValue()});
        }
        for (int i = 0; i < available.size(); i++) {
            Action a = available.get(i);
            if (saved.containsKey(a.key)) continue;
            if (isOwnItem(a.key)) {
                out.add(Math.min(i, out.size()), new Object[]{a, defaultShown(a.key)});
            } else {
                out.add(new Object[]{a, false});
            }
        }
        return out;
    }

    private static List<Action> getAvailableActions() {
        Context ctx = ApplicationLoader.applicationContext;
        PackageManager pm = ctx.getPackageManager();
        ArrayList<Action> out = new ArrayList<>();
        out.add(new Action(SELECT_ALL_KEY, ctx.getString(android.R.string.selectAll), null));
        out.add(new Action(WEB_SEARCH_KEY, LocaleController.getString(R.string.SelectionWebSearch), new Intent(Intent.ACTION_WEB_SEARCH)));
        try {
            if (xyz.nextalone.nagram.helper.SystemAiServiceHelper.INSTANCE.isSystemAiAvailable(ctx)) {
                out.add(new Action(SYSTEM_AI_KEY, "AI", null));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        ArrayList<Action> apps = new ArrayList<>();
        try {
            for (ResolveInfo info : pm.queryIntentActivities(createIntent(), 0)) {
                if (!isSupported(ctx, info)) continue;
                ActivityInfo activity = info.activityInfo;
                apps.add(new Action(activity.packageName + "/" + activity.name, info.loadLabel(pm), createIntent().setClassName(activity.packageName, activity.name)));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        // stable sort: AI apps in the user's order, then the rest, Bale last
        java.util.Collections.sort(apps, (a, b) -> Integer.compare(rank(a.key), rank(b.key)));
        // Google Translate right under Select all (user's choice)
        int at = 1;
        for (int i = 0; i < apps.size(); ) {
            if (GOOGLE_TRANSLATE_PACKAGE.equals(packageOf(apps.get(i).key))) {
                out.add(at++, apps.remove(i));
            } else {
                i++;
            }
        }
        out.addAll(apps);
        return out;
    }

    private static String packageOf(String key) {
        return key.contains("/") ? key.substring(0, key.indexOf('/')) : key;
    }

    /** Monochrome logo (same style as the other menu icons) for the apps we know, 0 otherwise. */
    private static int appIcon(String key) {
        switch (packageOf(key)) {
            case GOOGLE_TRANSLATE_PACKAGE: return R.drawable.nk_sel_gtranslate;
            case "com.openai.chatgpt": return R.drawable.nk_sel_openai;
            case "com.anthropic.claude": return R.drawable.nk_sel_claude;
            case "ai.x.grok": return R.drawable.nk_sel_grok;
            case "com.deepseek.chat": return R.drawable.nk_sel_deepseek;
            case "ai.perplexity.app.android": return R.drawable.nk_sel_perplexity;
            case "ir.nasim": return R.drawable.nk_sel_bale;
            default: return 0;
        }
    }

    /** Icon of an item in the selection menu (⋮): our monochrome icons are tinted there, other apps' icons come grey. */
    private static Drawable menuIcon(Action action) {
        try {
            Context ctx = ApplicationLoader.applicationContext;
            int res;
            if (WEB_SEARCH_KEY.equals(action.key)) res = R.drawable.msg_search;
            else if (SELECT_ALL_KEY.equals(action.key)) res = R.drawable.msg_select;
            else if (SYSTEM_AI_KEY.equals(action.key)) res = R.drawable.msg_bot;
            else res = appIcon(action.key);
            if (res != 0) {
                Drawable d = androidx.core.content.ContextCompat.getDrawable(ctx, res);
                return d == null ? null : d.mutate();
            }
            Drawable app = action.loadIcon();
            if (app == null) return null;
            int size = org.telegram.messenger.AndroidUtilities.dp(24);
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(bmp);
            app.setBounds(0, 0, size, size);
            app.draw(c);
            android.graphics.drawable.BitmapDrawable bd = new AppIcon(ctx.getResources(), bmp);
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
            cm.setSaturation(0f);
            bd.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
            return bd;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    /** Another app's own icon (already grey): the menu must not tint it. */
    public static final class AppIcon extends android.graphics.drawable.BitmapDrawable {
        AppIcon(android.content.res.Resources res, android.graphics.Bitmap bmp) {
            super(res, bmp);
        }
    }

    private static int rank(String key) {
        String pkg = packageOf(key);
        for (int i = 0; i < AI_PACKAGES.length; i++) {
            if (AI_PACKAGES[i].equals(pkg)) return i;
        }
        for (int i = 0; i < LAST_PACKAGES.length; i++) {
            if (LAST_PACKAGES[i].equals(pkg)) return 1000 + i;
        }
        return 100;
    }

    /** Shown by default: our items (except the system AI), Google Translate, the known AI apps and Bale; other apps (Read aloud, ...) start hidden. */
    private static boolean defaultShown(String key) {
        if (SYSTEM_AI_KEY.equals(key)) return false;
        if (SELECT_ALL_KEY.equals(key) || WEB_SEARCH_KEY.equals(key)) return true;
        String pkg = packageOf(key);
        return GOOGLE_TRANSLATE_PACKAGE.equals(pkg) || rank(key) != 100;
    }

    private static boolean isOwnItem(String key) {
        return SELECT_ALL_KEY.equals(key) || WEB_SEARCH_KEY.equals(key) || SYSTEM_AI_KEY.equals(key);
    }

    private static Intent createIntent() {
        return new Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true);
    }

    private static boolean isSupported(Context ctx, ResolveInfo info) {
        ActivityInfo activity = info.activityInfo;
        if (activity.packageName.equals(ctx.getPackageName())) return false; // our own "translate" etc. already exist in the menu
        if (!activity.exported) return false;
        return activity.permission == null || ctx.checkSelfPermission(activity.permission) == PackageManager.PERMISSION_GRANTED;
    }

    // ---- settings page (same editor as the other menus) ----

    public static ReorderMenuActivity.Spec spec() {
        return new ReorderMenuActivity.Spec() {
            final HashMap<String, Action> actions = new HashMap<>();
            final LinkedHashMap<String, Boolean> state = new LinkedHashMap<>();

            private void refresh() {
                actions.clear();
                state.clear();
                for (Object[] p : getOrderedActions()) {
                    Action a = (Action) p[0];
                    actions.put(a.key, a);
                    state.put(a.key, (Boolean) p[1]);
                }
            }

            private void persist(List<String> order) {
                LinkedHashMap<String, Boolean> map = new LinkedHashMap<>();
                for (String k : order) {
                    if (state.containsKey(k)) map.put(k, state.get(k));
                }
                // keep the choices of apps that are uninstalled right now
                LinkedHashMap<String, Boolean> old = readSaved();
                if (old != null) {
                    for (java.util.Map.Entry<String, Boolean> e : old.entrySet()) {
                        if (!map.containsKey(e.getKey())) map.put(e.getKey(), e.getValue());
                    }
                }
                writeSaved(map);
            }

            private final ArrayList<String> order = new ArrayList<>();

            @Override public CharSequence title() { return LocaleController.getString(R.string.SelectionProcessText); }
            @Override public CharSequence description() { return LocaleController.getString(R.string.SelectionProcessTextInfo); }
            @Override public ArrayList<String> load() {
                refresh();
                order.clear();
                order.addAll(state.keySet());
                return new ArrayList<>(order);
            }
            @Override public void save(List<String> entries) {
                order.clear();
                order.addAll(entries);
                persist(order);
            }
            @Override public void reset() { writeSaved(null); }
            @Override public boolean supportsDividers() { return false; }
            @Override public int icon(String key) {
                if (WEB_SEARCH_KEY.equals(key)) return R.drawable.msg_search;
                if (SELECT_ALL_KEY.equals(key)) return R.drawable.msg_select;
                if (SYSTEM_AI_KEY.equals(key)) return R.drawable.msg_bot;
                return appIcon(key);
            }
            @Override public Drawable iconDrawable(String key) {
                Action a = actions.get(key);
                return a != null ? a.loadIcon() : null;
            }
            @Override public CharSequence label(String key) {
                Action a = actions.get(key);
                return a != null ? a.label : key;
            }
            @Override public boolean isShown(String key) {
                Boolean b = state.get(key);
                return b == null || b;
            }
            @Override public void setShown(String key, boolean shown) {
                state.put(key, shown);
                persist(order.isEmpty() ? new ArrayList<>(state.keySet()) : order);
            }
            @Override public boolean hasPreview() { return false; }
        };
    }
}
