package tw.nekomimi.nekogram.helpers;

import static org.telegram.ui.ProfileActivity.sendLogs;

import android.app.Activity;
import android.net.Uri;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;

import java.util.ArrayList;
import java.util.Map;

import tw.nekomimi.nekogram.ChatHistoryActivity;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;
import tw.nekomimi.nekogram.settings.HomeLayoutSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoChatSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoAccountSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoDebugSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoEmojiSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoExperimentalSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoAyuMomentsSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoAyuSpySettingsActivity;
import tw.nekomimi.nekogram.settings.GhostModeActivity;
import tw.nekomimi.nekogram.filters.RegexFiltersSettingActivity;
import tw.nekomimi.nekogram.settings.NekoGeneralSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoPasscodeSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoAboutSettingsActivity;
import xyz.nextalone.nagram.network.NetworkLogActivity;

public class SettingsHelper {

    public static void processDeepLink(Activity activity, Uri uri, Callback callback, Runnable unknown) {
        if (uri == null) {
            unknown.run();
            return;
        }
        var segments = uri.getPathSegments();
        if (segments.isEmpty() || segments.size() > 2 || !"nasettings".equals(segments.get(0))) {
            unknown.run();
            return;
        }
        BaseFragment fragment;
        BaseNekoSettingsActivity neko_fragment = null;
        BaseNekoXSettingsActivity nekox_fragment = null;
        if (segments.size() == 1) {
            fragment = new NekoSettingsActivity();
        } else if (PasscodeHelper.getSettingsKey().equals(segments.get(1))) {
            fragment = neko_fragment = new NekoPasscodeSettingsActivity();
        } else {
            switch (segments.get(1)) {
                case "a":
                case "account":
                    fragment = nekox_fragment = new NekoAccountSettingsActivity();
                    break;
                case "about": {
                    // the About items moved to their own page (N-Config > About); links to them still use "about"
                    String r = uri.getQueryParameter("r");
                    if (TextUtils.isEmpty(r)) r = uri.getQueryParameter("row");
                    if (!TextUtils.isEmpty(r) && NekoAboutSettingsActivity.ROW_KEYS.contains(r)) {
                        fragment = neko_fragment = new NekoAboutSettingsActivity();
                    } else {
                        fragment = neko_fragment = new NekoSettingsActivity();
                    }
                    break;
                }
                case "info":
                case "about_page":
                    fragment = neko_fragment = new NekoAboutSettingsActivity();
                    break;
                case "chat":
                case "chats":
                case "c":
                    fragment = nekox_fragment = new NekoChatSettingsActivity();
                    break;
                case "chat_media":
                case "media":
                    fragment = nekox_fragment = new NekoChatSettingsActivity(NekoChatSettingsActivity.MODE_MEDIA);
                    break;
                case "appearance":
                    fragment = nekox_fragment = new NekoGeneralSettingsActivity(NekoGeneralSettingsActivity.MODE_APPEARANCE);
                    break;
                case "debug":
                case "d":
                    fragment = nekox_fragment = new NekoDebugSettingsActivity();
                    break;
                case "experimental":
                case "e":
                    fragment = nekox_fragment = new NekoExperimentalSettingsActivity();
                    break;
                case "ayumoments":
                case "ayu":
                    fragment = nekox_fragment = new NekoAyuMomentsSettingsActivity();
                    break;
                case "ghostmode":
                case "ghost":
                    fragment = nekox_fragment = new GhostModeActivity();
                    break;
                case "maintabs":
                case "main_tabs":
                case "tabs":
                    fragment = nekox_fragment = new HomeLayoutSettingsActivity(); // our old Customize Bottom Tabs page lives in Home Layout now
                    break;
                case "ayuspy":
                case "spy":
                    fragment = nekox_fragment = new NekoAyuSpySettingsActivity();
                    break;
                case "regex_filters":
                case "filters":
                    fragment = nekox_fragment = new RegexFiltersSettingActivity();
                    break;
                case "emoji":
                    fragment = neko_fragment = new NekoEmojiSettingsActivity();
                    break;
                case "general":
                case "g":
                    fragment = nekox_fragment = new NekoGeneralSettingsActivity();
                    break;
                case "translator":
                case "t":
                    fragment = nekox_fragment = new NekoGeneralSettingsActivity(true);
                    break;
                case "home":
                case "home_layout":
                case "homelayout":
                    fragment = nekox_fragment = new HomeLayoutSettingsActivity();
                    break;
                case "network_logs":
                case "n":
                    fragment = new NetworkLogActivity();
                    break;
                case "recent_dialogs":
                case "r":
                    fragment = new ChatHistoryActivity();
                    break;
                case "send_logs":
                    sendLogs(activity, false);
                    return;
                default:
                    unknown.run();
                    return;
            }
        }
        var row = uri.getQueryParameter("r");
        if (TextUtils.isEmpty(row)) {
            row = uri.getQueryParameter("row");
        }
        // links copied before the N-Settings redesign (round 26) name the page a row used to be on:
        // open the page that has the row now
        if (!TextUtils.isEmpty(row) && nekox_fragment != null && !nekox_fragment.getRowMapReverse().containsValue(row)) {
            BaseNekoXSettingsActivity moved = findPageWithRow(row);
            if (moved != null) {
                fragment = nekox_fragment = moved;
            }
        }
        callback.presentFragment(fragment);
        var value = uri.getQueryParameter("v");
        if (TextUtils.isEmpty(value)) {
            value = uri.getQueryParameter("value");
        }
        if (!TextUtils.isEmpty(row)) {
            var rowFinal = row;
            if (neko_fragment != null) {
                BaseNekoSettingsActivity finalNeko_fragment = neko_fragment;
                AndroidUtilities.runOnUIThread(() -> finalNeko_fragment.scrollToRow(rowFinal, unknown));
            } else if (nekox_fragment != null) {
                BaseNekoXSettingsActivity finalNekoX_fragment = nekox_fragment;
                if (!TextUtils.isEmpty(value)) {
                    String finalValue = value;
                    AndroidUtilities.runOnUIThread(() -> finalNekoX_fragment.importToRow(rowFinal, finalValue, unknown));
                } else {
                    AndroidUtilities.runOnUIThread(() -> finalNekoX_fragment.scrollToRow(rowFinal, unknown));
                }
            }
        }
    }

    /** Every N-Settings page whose rows the settings search lists, in N-Settings order. */
    private static ArrayList<BaseNekoXSettingsActivity> createSearchablePages() {
        ArrayList<BaseNekoXSettingsActivity> fragments = new ArrayList<>();
        fragments.add(new NekoGeneralSettingsActivity());
        fragments.add(new NekoGeneralSettingsActivity(NekoGeneralSettingsActivity.MODE_APPEARANCE));
        fragments.add(new NekoGeneralSettingsActivity(NekoGeneralSettingsActivity.MODE_TRANSLATOR));
        fragments.add(new NekoAyuMomentsSettingsActivity());
        fragments.add(new NekoAyuSpySettingsActivity());
        fragments.add(new GhostModeActivity());
        fragments.add(new NekoChatSettingsActivity());
        fragments.add(new NekoChatSettingsActivity(NekoChatSettingsActivity.MODE_MEDIA));
        fragments.add(new NekoExperimentalSettingsActivity());
        fragments.add(new NekoDebugSettingsActivity());
        fragments.add(new HomeLayoutSettingsActivity());
        return fragments;
    }

    private static BaseNekoXSettingsActivity findPageWithRow(String row) {
        try {
            for (BaseNekoXSettingsActivity page : createSearchablePages()) {
                if (page.getRowMapReverse().containsValue(row)) {
                    return page;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return null;
    }

    public interface Callback {
        void presentFragment(BaseFragment fragment);
    }

    public static ArrayList<SettingsSearchResult> onCreateSearchArray(Callback callback) {
        ArrayList<SettingsSearchResult> items = new ArrayList<>();
        ArrayList<BaseNekoXSettingsActivity> fragments = createSearchablePages();
        String n_title = LocaleController.getString(R.string.N_Config);
        for (BaseNekoXSettingsActivity fragment: fragments) {
            int uid = fragment.getBaseGuid();
            int drawable = fragment.getDrawable();
            String f_title = fragment.getTitle();
            for (Map.Entry<Integer, String> entry : fragment.getRowMapReverse().entrySet()) {
                Integer i = entry.getKey();
                String key = entry.getValue();
                if (key.equals(String.valueOf(i))) {
                    continue;
                }
                final boolean translatorPage = fragment instanceof NekoGeneralSettingsActivity && ((NekoGeneralSettingsActivity) fragment).isTranslatorOnly();
                final boolean appearancePage = fragment instanceof NekoGeneralSettingsActivity && ((NekoGeneralSettingsActivity) fragment).isAppearance();
                final boolean mediaPage = fragment instanceof NekoChatSettingsActivity && ((NekoChatSettingsActivity) fragment).isMediaPage();
                int guid = uid + i + (translatorPage ? 5000 : appearancePage ? 7000 : mediaPage ? 6000 : 0);
                String title = LocaleController.getString(key);
                if (title == null || title.isEmpty() || title.startsWith("LOC_ERR")) {
                    continue;
                }
                final Class<?> fragmentClass = fragment.getClass();
                Runnable open = () -> {
                    try {
                        // no reflection: create the page directly (reflection can fail silently in
                        // release builds, which made a tap on a search result do nothing)
                        BaseNekoXSettingsActivity f;
                        if (translatorPage) {
                            f = new NekoGeneralSettingsActivity(NekoGeneralSettingsActivity.MODE_TRANSLATOR);
                        } else if (appearancePage) {
                            f = new NekoGeneralSettingsActivity(NekoGeneralSettingsActivity.MODE_APPEARANCE);
                        } else if (mediaPage) {
                            f = new NekoChatSettingsActivity(NekoChatSettingsActivity.MODE_MEDIA);
                        } else if (fragmentClass == NekoGeneralSettingsActivity.class) {
                            f = new NekoGeneralSettingsActivity();
                        } else if (fragmentClass == NekoChatSettingsActivity.class) {
                            f = new NekoChatSettingsActivity();
                        } else if (fragmentClass == NekoExperimentalSettingsActivity.class) {
                            f = new NekoExperimentalSettingsActivity();
                        } else if (fragmentClass == NekoAyuMomentsSettingsActivity.class) {
                            f = new NekoAyuMomentsSettingsActivity();
                        } else if (fragmentClass == NekoAyuSpySettingsActivity.class) {
                            f = new NekoAyuSpySettingsActivity();
                        } else if (fragmentClass == GhostModeActivity.class) {
                            f = new GhostModeActivity();
                        } else if (fragmentClass == HomeLayoutSettingsActivity.class) {
                            f = new HomeLayoutSettingsActivity();
                        } else if (fragmentClass == NekoDebugSettingsActivity.class) {
                            f = new NekoDebugSettingsActivity();
                        } else {
                            f = (BaseNekoXSettingsActivity) fragmentClass.getDeclaredConstructor().newInstance();
                        }
                        callback.presentFragment(f);
                        // the page's list exists only after it is shown: scroll once it is laid out
                        f.scrollToRowWhenReady(key);
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                };
                SettingsSearchResult result = new SettingsSearchResult(
                        guid, title, mediaPage ? LocaleController.getString(R.string.Chat) : n_title, f_title, drawable, open
                );
                items.add(result);
            }
        }
        // N-Config > About page (links and tools, not config cells)
        String aboutTitle = LocaleController.getString(R.string.About);
        String[][] aboutRows = {
                {"channel", "OfficialChannel"},
                {"channelTips", "TipsChannel"},
                {"sourceCode", "SourceCode"},
                {"datacenter", "DatacenterStatus"},
                {"networkLog", "NetworkLog"},
        };
        int[] aboutTitles = {R.string.OfficialChannel, R.string.TipsChannel, R.string.SourceCode, R.string.DatacenterStatus, R.string.NetworkLog};
        for (int i = 0; i < aboutRows.length; i++) {
            String rowKey = aboutRows[i][0];
            String title = LocaleController.getString(aboutTitles[i]);
            if (title == null || title.isEmpty() || title.startsWith("LOC_ERR")) continue;
            Runnable open = () -> {
                try {
                    NekoAboutSettingsActivity f = new NekoAboutSettingsActivity();
                    callback.presentFragment(f);
                    f.scrollToRowWhenReady(rowKey);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            };
            items.add(new SettingsSearchResult(16900 + i, title, n_title, aboutTitle, R.drawable.msg_info, open));
        }
        // AI Chat page (Nagram XF), also reachable from N-Config > Translation and AI
        String aiChatTitle = LocaleController.getString(R.string.AIChat);
        if (aiChatTitle != null && !aiChatTitle.isEmpty() && !aiChatTitle.startsWith("LOC_ERR")) {
            items.add(new SettingsSearchResult(16950, aiChatTitle, n_title, null, R.drawable.ai_chat,
                    () -> callback.presentFragment(new com.exteragram.messenger.ai.ui.activities.AiPreferencesActivity())));
        }
        return items;
    }
}
