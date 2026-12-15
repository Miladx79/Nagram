package tw.nekomimi.nekogram.helpers;

import android.text.TextUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import xyz.nextalone.nagram.NaConfig;

/**
 * Order, visibility and gaps of the main screen ⋮ menu (DialogsActivity).
 * Stored in NaConfig.dialogsMenuLayout as comma separated tokens: an item id, "|" for a gap,
 * and "-id" for an item that is hidden and has no toggle of its own.
 */
public final class DialogsMenuLayout {

    public static final String GAP = "|";

    public static final String THEME = "theme";
    public static final String CONTACTS = "contacts";
    public static final String CALLS = "calls";
    public static final String RECENT = "recent";
    public static final String NEW_GROUP = "newgroup";
    public static final String NEW_MESSAGE = "newmessage";
    public static final String SAVED = "saved";
    public static final String GHOST = "ghost";
    public static final String BOTS = "bots";
    public static final String PROFILE = "profile";
    public static final String SETTINGS = "settings";
    public static final String RESTART = "restart";
    public static final String FORCE_STOP = "forcestop";
    public static final String PROXY = "proxy";
    public static final String ACCOUNT = "account";
    public static final String NSETTINGS = "nsettings";
    public static final String MONEY = "money";
    // entinyGram message bookmarks (its drawer / chat list menu item); shown while Bookmarks is on
    public static final String BOOKMARKS = "bookmarks";
    // Hashtags+: followed hashtags and their public posts feeds
    public static final String HASHTAGS = "hashtags";

    public static final List<String> DEFAULT = Arrays.asList(
            THEME, GAP,
            CONTACTS, CALLS, GAP,
            RECENT, BOOKMARKS, HASHTAGS, NEW_GROUP, NEW_MESSAGE, SAVED, GHOST, BOTS, PROFILE, SETTINGS, NSETTINGS, MONEY, RESTART, FORCE_STOP, GAP,
            PROXY, GAP,
            ACCOUNT
    );

    private static final List<String> ALL_IDS = Arrays.asList(
            THEME, CONTACTS, CALLS, RECENT, BOOKMARKS, HASHTAGS, NEW_GROUP, NEW_MESSAGE, SAVED, GHOST, BOTS, PROFILE, SETTINGS, NSETTINGS, MONEY, RESTART, FORCE_STOP, PROXY, ACCOUNT
    );

    private DialogsMenuLayout() {
    }

    /** Entries in order: ids and GAP. Hidden-only flags ("-id") are reported by {@link #isEnabled}. */
    public static ArrayList<String> load() {
        String raw = NaConfig.INSTANCE.getDialogsMenuLayout().String();
        ArrayList<String> result = new ArrayList<>();
        if (TextUtils.isEmpty(raw) || raw.startsWith("LOC_ERR")) {
            result.addAll(DEFAULT);
            return result;
        }
        for (String token : raw.split(",")) {
            token = token.trim();
            if (token.isEmpty()) continue;
            if (GAP.equals(token)) {
                result.add(GAP);
                continue;
            }
            String id = token.startsWith("-") ? token.substring(1) : token;
            if (ALL_IDS.contains(id) && !result.contains(id)) {
                result.add(id);
            }
        }
        // items added in a newer version go to the end
        for (String id : ALL_IDS) {
            if (!result.contains(id)) {
                // XF items new in this version sit with the other shortcuts, not after the accounts
                int at = NSETTINGS.equals(id) ? result.indexOf(SETTINGS) + 1 : MONEY.equals(id) ? Math.max(result.indexOf(NSETTINGS), result.indexOf(SETTINGS)) + 1 : BOOKMARKS.equals(id) ? result.indexOf(RECENT) + 1 : HASHTAGS.equals(id) ? Math.max(result.indexOf(BOOKMARKS), result.indexOf(RECENT)) + 1 : -1;
                if (at > 0 && at <= result.size()) {
                    result.add(at, id);
                } else {
                    result.add(id);
                }
            }
        }
        return result;
    }

    private static boolean hiddenFlag(String id) {
        String raw = NaConfig.INSTANCE.getDialogsMenuLayout().String();
        if (TextUtils.isEmpty(raw)) return false;
        for (String token : raw.split(",")) {
            if (token.trim().equals("-" + id)) return true;
        }
        return false;
    }

    public static void save(List<String> entries, List<String> hiddenOnly) {
        StringBuilder sb = new StringBuilder();
        for (String e : entries) {
            if (sb.length() > 0) sb.append(',');
            if (!GAP.equals(e) && hiddenOnly.contains(e)) sb.append('-');
            sb.append(e);
        }
        NaConfig.INSTANCE.getDialogsMenuLayout().setConfigString(sb.toString());
    }

    public static void reset() {
        // back to a fresh install: default order, nothing hidden, every own switch at its default
        NaConfig.INSTANCE.getDialogsMenuLayout().setConfigString("");
        for (String id : new String[]{THEME, RECENT, NEW_GROUP, NEW_MESSAGE, SAVED, PROFILE, SETTINGS, PROXY, ACCOUNT}) {
            ConfigItem item = toggleFor(id);
            if (item != null && item.defaultValue instanceof Boolean) {
                item.setConfigBool((Boolean) item.defaultValue);
            }
        }
        setOwnToggle(GHOST, false);
    }

    /** The existing Nagram toggle for this item, or null if visibility is kept in the layout itself. */
    private static ConfigItem toggleFor(String id) {
        switch (id) {
            case THEME: return NaConfig.INSTANCE.getCustomDialogsMenuTheme();
            case RECENT: return NaConfig.INSTANCE.getShowRecentChatsInSidebar();
            case NEW_GROUP: return NaConfig.INSTANCE.getCustomDialogsMenuNewGroup();
            case NEW_MESSAGE: return NaConfig.INSTANCE.getCustomDialogsMenuNewMessage();
            case SAVED: return NaConfig.INSTANCE.getCustomDialogsMenuSavedMessages();
            case PROFILE: return NaConfig.INSTANCE.getCustomDialogsMenuMyProfile();
            case SETTINGS: return NaConfig.INSTANCE.getCustomDialogsMenuSettings();
            case PROXY: return NaConfig.INSTANCE.getCustomDialogsMenuProxy();
            case ACCOUNT: return NaConfig.INSTANCE.getCustomDialogsMenuAccount();
        }
        return null;
    }

    public static boolean hasOwnToggle(String id) {
        return toggleFor(id) != null || GHOST.equals(id);
    }

    public static boolean isEnabled(String id) {
        if (GHOST.equals(id)) {
            return NekoConfig.showGhostToggleInDrawer;
        }
        ConfigItem item = toggleFor(id);
        if (item != null) {
            return item.Bool();
        }
        return !hiddenFlag(id);
    }

    /** Applies an item's own toggle. Items without one are saved through {@link #save}. */
    public static void setOwnToggle(String id, boolean enabled) {
        if (GHOST.equals(id)) {
            NekoConfig.showGhostToggleInDrawer = enabled;
            try {
                NekoConfig.preferences.edit().putBoolean("showGhostToggleInDrawer", enabled).apply();
            } catch (Exception ignore) {
            }
            return;
        }
        ConfigItem item = toggleFor(id);
        if (item != null) {
            item.setConfigBool(enabled);
        }
    }

    public static int icon(String id) {
        switch (id) {
            case THEME: return R.drawable.menu_night_mode_24;
            case CONTACTS: return R.drawable.msg_contacts;
            case CALLS: return R.drawable.msg_calls;
            case RECENT: return R.drawable.msg_recent;
            case BOOKMARKS: return R.drawable.msg_fave;
            case HASHTAGS: return R.drawable.menu_hashtag;
            case NEW_GROUP: return R.drawable.msg_groups;
            case NEW_MESSAGE: return R.drawable.msg_edit;
            case SAVED: return R.drawable.msg_saved;
            case GHOST: return R.drawable.ayu_ghost;
            case BOTS: return R.drawable.msg_bots;
            case PROFILE: return R.drawable.left_status_profile;
            case SETTINGS: return R.drawable.msg_settings_old;
            case RESTART: return R.drawable.msg_retry;
            case FORCE_STOP: return R.drawable.msg_power_off;
            case PROXY: return R.drawable.outline_shield_check;
            case ACCOUNT: return R.drawable.msg_limit_accounts;
            case NSETTINGS: return R.drawable.nagramx_outline;
            case MONEY: return R.drawable.ic_gram;
        }
        return R.drawable.msg_list;
    }

    public static String title(String id) {
        switch (id) {
            case THEME: return LocaleController.getString(R.string.SwitchThemeToNight) + " / " + LocaleController.getString(R.string.SwitchThemeToDay);
            case CONTACTS: return LocaleController.getString(R.string.Contacts);
            case CALLS: return LocaleController.getString(R.string.Calls);
            case RECENT: return LocaleController.getString(R.string.RecentChats);
            case BOOKMARKS: return LocaleController.getString(R.string.InuBookmarks);
            case HASHTAGS: return LocaleController.getString(R.string.HashtagsPlus);
            case NEW_GROUP: return LocaleController.getString(R.string.NewGroup);
            case NEW_MESSAGE: return LocaleController.getString(R.string.NewMessageTitle);
            case SAVED: return LocaleController.getString(R.string.SavedMessages);
            case GHOST: return LocaleController.getString(R.string.GhostMode);
            case BOTS: return LocaleController.getString(R.string.DialogsMenuBots);
            case PROFILE: return LocaleController.getString(R.string.MyProfile);
            case SETTINGS: return LocaleController.getString(R.string.Settings);
            case RESTART: return LocaleController.getString(R.string.MenuRestartApp);
            case FORCE_STOP: return LocaleController.getString(R.string.MenuForceStop);
            case PROXY: return LocaleController.getString(R.string.MenuProxyTitle);
            case ACCOUNT: return LocaleController.getString(R.string.DialogsMenuAccounts);
            case NSETTINGS: return LocaleController.getString(R.string.N_Config);
            case MONEY: return LocaleController.getString(R.string.WalletAttachMoney);
        }
        return id;
    }

    public static tw.nekomimi.nekogram.settings.ReorderMenuActivity.Spec spec() {
        final ArrayList<String> hiddenOnly = new ArrayList<>();
        for (String id : ALL_IDS) {
            if (!hasOwnToggle(id) && hiddenFlag(id)) hiddenOnly.add(id);
        }
        return new tw.nekomimi.nekogram.settings.ReorderMenuActivity.Spec() {
            @Override public CharSequence title() { return LocaleController.getString(R.string.DialogsMenuItems); }
            @Override public CharSequence description() { return LocaleController.getString(R.string.ReorderMenuInfo); }
            @Override public ArrayList<String> load() {
                hiddenOnly.clear();
                for (String id : ALL_IDS) {
                    if (!hasOwnToggle(id) && hiddenFlag(id)) hiddenOnly.add(id);
                }
                return DialogsMenuLayout.load();
            }
            @Override public void save(List<String> entries) { DialogsMenuLayout.save(entries, hiddenOnly); }
            @Override public void reset() { DialogsMenuLayout.reset(); }
            @Override public boolean supportsDividers() { return true; }
            @Override public int icon(String key) { return DialogsMenuLayout.icon(key); }
            @Override public CharSequence label(String key) { return DialogsMenuLayout.title(key); }
            @Override public boolean isShown(String key) { return hasOwnToggle(key) ? isEnabled(key) : !hiddenOnly.contains(key); }
            @Override public void setShown(String key, boolean shown) {
                if (hasOwnToggle(key)) {
                    setOwnToggle(key, shown);
                    return;
                }
                if (shown) hiddenOnly.remove(key); else if (!hiddenOnly.contains(key)) hiddenOnly.add(key);
                // persist with the current order
                DialogsMenuLayout.save(DialogsMenuLayout.load(), hiddenOnly);
            }
        };
    }
}
