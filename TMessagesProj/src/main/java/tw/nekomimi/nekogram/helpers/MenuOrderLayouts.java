package tw.nekomimi.nekogram.helpers;

import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ChatActivity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.settings.ReorderMenuActivity;
import xyz.nextalone.nagram.NaConfig;
import xyz.nextalone.nagram.helper.MessageMenuCompact;

/**
 * Drag-to-reorder layouts for the chat header ⋮ menu, the message long-press menu and the text style menu.
 * Each one is stored as a comma separated list of keys. "-key" marks an item hidden that has no toggle of its own.
 * An empty value means "default order", so nothing changes until the user moves something.
 */
public final class MenuOrderLayouts {

    private MenuOrderLayouts() {
    }

    // ---------------------------------------------------------------- shared storage

    private static ArrayList<String> parse(String raw) {
        ArrayList<String> out = new ArrayList<>();
        if (TextUtils.isEmpty(raw) || raw.startsWith("LOC_ERR")) return out;
        for (String t : raw.split(",")) {
            t = t.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static ArrayList<String> orderedKeys(ConfigItem store, List<String> allKeys) {
        ArrayList<String> result = new ArrayList<>();
        for (String t : parse(store.String())) {
            String k = t.startsWith("-") ? t.substring(1) : t;
            if (allKeys.contains(k) && !result.contains(k)) result.add(k);
        }
        // keys the saved order doesn't know yet (items added in a later version) go to their default spot:
        // right before the next key that follows them in the default order, else at the end
        for (int i = 0; i < allKeys.size(); i++) {
            String k = allKeys.get(i);
            if (result.contains(k)) continue;
            int at = -1;
            for (int j = i + 1; j < allKeys.size() && at < 0; j++) {
                at = result.indexOf(allKeys.get(j));
            }
            if (at < 0) result.add(k);
            else result.add(at, k);
        }
        return result;
    }

    private static HashSet<String> hiddenKeys(ConfigItem store) {
        HashSet<String> out = new HashSet<>();
        for (String t : parse(store.String())) {
            if (t.startsWith("-")) out.add(t.substring(1));
        }
        return out;
    }

    private static void store(ConfigItem store, List<String> order, HashSet<String> hidden) {
        StringBuilder sb = new StringBuilder();
        for (String k : order) {
            if (ReorderMenuActivity.GAP.equals(k)) continue;
            if (sb.length() > 0) sb.append(',');
            if (hidden.contains(k)) sb.append('-');
            sb.append(k);
        }
        store.setConfigString(sb.toString());
    }

    private static boolean customized(ConfigItem store) {
        return !parse(store.String()).isEmpty();
    }

    private static class Entry {
        final String key;
        final int icon;
        final int label;
        final int[] ids;
        final BooleanSupplier showGetter;
        final Consumer<Boolean> showSetter;
        ConfigItem toggle;

        Entry(String key, int icon, int label, int[] ids, BooleanSupplier showGetter, Consumer<Boolean> showSetter) {
            this.key = key;
            this.icon = icon;
            this.label = label;
            this.ids = ids;
            this.showGetter = showGetter;
            this.showSetter = showSetter;
        }
    }

    private static Entry e(String key, int icon, int label, int... ids) {
        return new Entry(key, icon, label, ids, null, null);
    }

    private static Entry e(String key, int icon, int label, ConfigItem toggle, int... ids) {
        Entry x = new Entry(key, icon, label, ids, toggle::Bool, toggle::setConfigBool);
        x.toggle = toggle;
        return x;
    }

    /** Puts every own toggle of a menu back to the value it has on a fresh install. */
    private static void resetToggles(List<Entry> list) {
        for (Entry x : list) {
            if (x.toggle != null && x.toggle.defaultValue instanceof Boolean) {
                x.toggle.setConfigBool((Boolean) x.toggle.defaultValue);
            }
        }
    }

    private static Entry e(String key, int icon, int label, BooleanSupplier g, Consumer<Boolean> s, int... ids) {
        return new Entry(key, icon, label, ids, g, s);
    }

    private static Entry find(List<Entry> list, String key) {
        for (Entry x : list) if (x.key.equals(key)) return x;
        return null;
    }

    private static ArrayList<String> keys(List<Entry> list) {
        ArrayList<String> out = new ArrayList<>();
        for (Entry x : list) out.add(x.key);
        return out;
    }

    /** id -> rank, only when the user has a custom order. */
    private static HashMap<Integer, Integer> ranks(ConfigItem store, List<Entry> list) {
        HashMap<Integer, Integer> rank = new HashMap<>();
        ArrayList<String> order = orderedKeys(store, keys(list));
        for (int i = 0; i < order.size(); i++) {
            Entry x = find(list, order.get(i));
            if (x == null) continue;
            for (int id : x.ids) rank.put(id, i);
        }
        return rank;
    }

    // ---------------------------------------------------------------- chat header ⋮ menu

    // ids mirror the private constants in ChatActivity
    private static List<Entry> chatEntries() {
        NaConfig c = NaConfig.INSTANCE;
        ArrayList<Entry> l = new ArrayList<>();
        l.add(e("topics", R.drawable.msg_topics, R.string.TopicViewAsTopics, 59));
        l.add(e("admins", R.drawable.msg_admins, R.string.ChannelAdministrators, c.getShortcutsAdministrators(), 2110));
        l.add(e("recent_actions", R.drawable.msg_log, R.string.EventLog, c.getShortcutsRecentActions(), 2111));
        l.add(e("statistics", R.drawable.msg_stats, R.string.Statistics, c.getShortcutsStatistics(), 2112));
        l.add(e("permissions", R.drawable.msg_permissions, R.string.ChannelPermissions, c.getShortcutsPermissions(), 2113));
        l.add(e("members", R.drawable.msg_groups, R.string.GroupMembers, c.getShortcutsMembers(), 2114));
        l.add(e("direct", R.drawable.msg_markunread, R.string.ChannelOpenDirect, 70));
        l.add(e("call", R.drawable.msg_callback, R.string.Call, 32));
        l.add(e("video_call", R.drawable.msg_videocall, R.string.VideoCall, 33));
        l.add(e("search", R.drawable.msg_search, R.string.Search, 40));
        l.add(e("pinned", R.drawable.msg_pin, R.string.PinnedMessage, 2003));
        l.add(e("boost", R.drawable.boost_channel_solar, R.string.BoostingBoostGroupMenu, 29));
        l.add(e("translate", R.drawable.msg_translate, R.string.TranslateMessage, 62));
        l.add(e("report", R.drawable.msg_report, R.string.ReportChat, 21));
        l.add(e("linked", R.drawable.msg_groups, R.string.LinkedGroupChat, c.getChatMenuItemLinkedChat(), 2005));
        l.add(e("add_contact", R.drawable.msg_addcontact, R.string.AddToContacts, 17));
        l.add(e("share_key", R.drawable.baseline_vpn_key_24, R.string.ShareMyKey, 2006));
        l.add(e("timer", R.drawable.msg_autodelete, R.string.SetTimer, 13));
        l.add(e("wallpaper", R.drawable.msg_background, R.string.SetWallpapers, 27));
        l.add(e("clear_history", R.drawable.msg_clear, R.string.ClearHistory, 15));
        l.add(e("view_deleted", R.drawable.msg_delete, R.string.ViewDeleted, c.getChatMenuItemViewDeleted(), 2101));
        l.add(e("clear_deleted", R.drawable.nk_trash, R.string.ClearDeleted, c.getChatMenuItemClearDeleted(), 2100));
        l.add(e("to_beginning", R.drawable.msg_go_up, R.string.ToTheBeginning, c.getChatMenuItemToBeginning(), 2033));
        l.add(e("to_message", R.drawable.msg_message, R.string.ToTheMessage, c.getChatMenuItemGoToMessage(), 2034));
        l.add(e("hide_title", R.drawable.nk_eye_off, R.string.HideTitle, c.getChatMenuItemHideTitle(), 2029));
        l.add(e("clear_cache", R.drawable.msg_retry, R.string.ClearCache, c.getChatMenuItemClearCache(), 2035));
        // feature switch itself (Chat settings), so "reset" leaves it alone
        l.add(e("export_chat", R.drawable.msg_share_solar, R.string.ChatExport, c.getChatExport()::Bool, c.getChatExport()::setConfigBool, 2037));
        l.add(e("delete_reactions", R.drawable.msg_reactions2, R.string.DeleteMyReactions, c.getChatMenuItemDeleteMyReactions(), 2036));
        l.add(e("delete_own", R.drawable.msg_delete, R.string.DeleteMyMessages, c.getChatMenuItemDeleteOwnMessages(), 2004));
        l.add(e("upgrade", R.drawable.ic_upward, R.string.UpgradeGroup, 2007));
        l.add(e("open_forum", R.drawable.msg_discussion, R.string.OpenAllTopics, 61));
        l.add(e("topic_close", R.drawable.msg_topic_close, R.string.CloseTopic, 60));
        l.add(e("bot_settings", R.drawable.nk_app_controls, R.string.BotSettings, 31));
        l.add(e("bot_help", R.drawable.msg_help, R.string.BotHelp, 30));
        l.add(e("delete_chat", R.drawable.msg_delete, R.string.DeleteChatUser, 16));
        return l;
    }

    /** Called by ChatActivity once the header menu items are added. Returns null when nothing is customized. */
    public static HashMap<Integer, Integer> chatMenuRanks() {
        ConfigItem store = NaConfig.INSTANCE.getChatMenuLayout();
        if (!customized(store)) return null;
        return ranks(store, chatEntries());
    }

    /** Ids of stock items the user switched off (items with their own toggle are not added at all). */
    public static HashSet<Integer> chatMenuHidden() {
        HashSet<Integer> out = new HashSet<>();
        ConfigItem store = NaConfig.INSTANCE.getChatMenuLayout();
        HashSet<String> hidden = hiddenKeys(store);
        for (Entry x : chatEntries()) {
            if (x.showGetter == null && hidden.contains(x.key)) {
                for (int id : x.ids) out.add(id);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- message long-press menu

    private static List<Entry> messageEntries() {
        NaConfig c = NaConfig.INSTANCE;
        ArrayList<Entry> l = new ArrayList<>();
        l.add(e("reply", R.drawable.menu_reply, R.string.Reply, ChatActivity.OPTION_REPLY));
        l.add(e("reply_private", R.drawable.menu_reply, R.string.ReplyInPrivate, c.getShowReplyInPrivate(), ChatActivity.nkbtn_reply_private));
        l.add(e("copy", R.drawable.msg_copy, R.string.Copy, ChatActivity.OPTION_COPY));
        l.add(e("thread", R.drawable.msg_viewreplies, R.string.ViewThread, ChatActivity.OPTION_VIEW_REPLIES_OR_THREAD));
        l.add(e("copy_link", R.drawable.msg_link, R.string.CopyLink, ChatActivity.OPTION_COPY_LINK, ChatActivity.nkbtn_copy_link_in_pm));
        l.add(e("view_in_topic", R.drawable.msg_viewintopic, R.string.ViewInTopic, ChatActivity.OPTION_VIEW_IN_TOPIC));
        l.add(e("downloads", R.drawable.msg_download, R.string.SaveToDownloads, ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC));
        // Inugram d98a975: music only, right after "Save to Music"
        l.add(e("save_music_profile", R.drawable.left_status_profile, R.string.SaveMusicToProfileMenu, c.getShowSaveMusicToProfile(), ChatActivity.nkbtn_save_music_profile));
        l.add(e("gifs", R.drawable.msg_gif, R.string.SaveToGIFs, ChatActivity.OPTION_ADD_TO_GIFS));
        l.add(e("del_download", R.drawable.msg_clear, R.string.DeleteDownloadedFile, NekoConfig.showDeleteDownloadedFile, ChatActivity.nkbtn_deldlcache));
        l.add(e("gallery", R.drawable.msg_gallery, R.string.SaveToGallery, ChatActivity.OPTION_SAVE_TO_GALLERY, ChatActivity.OPTION_SAVE_TO_GALLERY2, ChatActivity.nkbtn_stickerdl));
        l.add(e("copy_photo", R.drawable.msg_copy_photo, R.string.CopyPhoto, c.getShowCopyPhoto(), ChatActivity.OPTION_COPY_PHOTO, ChatActivity.OPTION_COPY_PHOTO_AS_STICKER, ChatActivity.nkbtn_sticker_copy, ChatActivity.nkbtn_sticker_copy_png));
        l.add(e("stickers", R.drawable.msg_sticker, R.string.AddToStickers, ChatActivity.OPTION_ADD_TO_STICKERS_OR_MASKS));
        l.add(e("fave", R.drawable.msg_fave, R.string.AddToFavorites, ChatActivity.OPTION_ADD_STICKER_TO_FAVORITES));
        l.add(e("unfave", R.drawable.msg_unfave, R.string.DeleteFromFavorites, ChatActivity.OPTION_DELETE_STICKER_FROM_FAVORITES));
        l.add(e("forward", R.drawable.msg_forward, R.string.Forward, ChatActivity.OPTION_FORWARD));
        l.add(e("forward_noquote", R.drawable.msg_forward_noquote, R.string.NoQuoteForward, c.getShowNoQuoteForward(), ChatActivity.nkbtn_forward_noquote));
        l.add(e("save", R.drawable.msg_saved, R.string.AddToSavedMessages, NekoConfig.showAddToSavedMessages, ChatActivity.nkbtn_savemessage));
        l.add(e("save_voice", R.drawable.msg_download, R.string.SaveVoiceMessages, c.getSaveVoiceMessages(), ChatActivity.nkbtn_save_voice));
        l.add(e("repeat", R.drawable.msg_repeat, R.string.Repeat, NekoConfig.showRepeat, ChatActivity.nkbtn_repeat));
        l.add(e("repeat_copy", R.drawable.msg_repeat, R.string.RepeatAsCopy, c.getShowRepeatAsCopy(), ChatActivity.nkbtn_repeatascopy));
        l.add(e("invert_reply", R.drawable.menu_reply, R.string.InvertReply, c.getShowInvertReply(), ChatActivity.nkbtn_invertReply));
        l.add(e("great", R.drawable.msg_prpr, R.string.CustomGreat, ChatActivity.nkbtn_greatOrPoor));
        l.add(e("history", R.drawable.msg_user_search, R.string.ViewHistory, NekoConfig.showViewHistory, ChatActivity.nkbtn_view_history));
        l.add(e("statistics", R.drawable.msg_stats, R.string.Statistics, ChatActivity.OPTION_STATISTICS));
        l.add(e("pin", R.drawable.msg_pin, R.string.PinMessage, ChatActivity.OPTION_PIN));
        l.add(e("unpin", R.drawable.msg_unpin, R.string.UnpinMessage, ChatActivity.OPTION_UNPIN));
        l.add(e("translate", R.drawable.msg_translate, R.string.TranslateMessage, NekoConfig.showTranslate, ChatActivity.OPTION_TRANSLATE, ChatActivity.nkbtn_translate));
        l.add(e("edit", R.drawable.msg_edit, R.string.Edit, ChatActivity.OPTION_EDIT));
        l.add(e("report", R.drawable.msg_report, R.string.ReportChat, NekoConfig.showReport, ChatActivity.OPTION_REPORT_CHAT));
        l.add(e("share", R.drawable.msg_shareout, R.string.ShareMessages, NekoConfig.showShareMessages, ChatActivity.OPTION_SHARE, ChatActivity.nkbtn_sharemessage));
        l.add(e("edit_admin", R.drawable.profile_admin, R.string.EditAdminRights, NekoConfig.showAdminActions, ChatActivity.nkbtn_editAdmin));
        l.add(e("permissions", R.drawable.msg_permissions, R.string.ChangePermissions, NekoConfig.showChangePermissions, ChatActivity.nkbtn_editPermission));
        l.add(e("hide", R.drawable.msg_disable, R.string.Hide, NekoConfig.showMessageHide, ChatActivity.nkbtn_hide));
        l.add(e("reminder", R.drawable.msg_calendar2, R.string.SetReminder, c.getShowSetReminder(), ChatActivity.nkbtn_setReminder));
        // entinyGram message bookmarks: shown while Bookmarks is on (Settings > Chat > Bookmarks)
        l.add(e("bookmark", R.drawable.msg_fave, R.string.InuBookmarkAdd, c.getShowBookmarkMenu(), ChatActivity.nkbtn_bookmark));
        l.add(e("open_profile", R.drawable.msg_openprofile, R.string.OpenProfile, ChatActivity.OPTION_OPEN_PROFILE));
        l.add(e("delete", R.drawable.msg_delete, R.string.Delete, ChatActivity.OPTION_DELETE));
        l.add(e("details", R.drawable.msg_info, R.string.MessageDetails, NekoConfig.showMessageDetails, ChatActivity.nkbtn_detail));
        l.add(e("reactions", R.drawable.smiles_tab_smiles, R.string.Reactions, c.getShowReactions()));
        return l;
    }

    public static HashMap<Integer, Integer> messageMenuRanks() {
        ConfigItem store = NaConfig.INSTANCE.getMessageMenuOrder();
        if (!customized(store)) return null;
        return ranks(store, messageEntries());
    }

    /**
     * Reorders the message menu lists in place. Items that are in the layout keep the slots they already
     * occupy, only their order inside those slots changes; unknown items stay where they are.
     */
    public static <A, C> void applyMessageMenuOrder(List<A> items, List<Integer> options, List<C> icons) {
        HashMap<Integer, Integer> rank = messageMenuRanks();
        if (rank == null) return;
        ArrayList<Integer> slots = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            if (rank.containsKey(options.get(i))) slots.add(i);
        }
        if (slots.size() < 2) return;
        ArrayList<Integer> picked = new ArrayList<>(slots);
        picked.sort((a, b) -> {
            int c = Integer.compare(rank.get(options.get(a)), rank.get(options.get(b)));
            return c != 0 ? c : Integer.compare(a, b);
        });
        ArrayList<A> ni = new ArrayList<>();
        ArrayList<Integer> no = new ArrayList<>();
        ArrayList<C> nc = new ArrayList<>();
        for (int p : picked) {
            ni.add(items.get(p));
            no.add(options.get(p));
            nc.add(icons.get(p));
        }
        for (int s = 0; s < slots.size(); s++) {
            int at = slots.get(s);
            items.set(at, ni.get(s));
            options.set(at, no.get(s));
            icons.set(at, nc.get(s));
        }
    }

    // ---------------------------------------------------------------- message menu quick actions row (r29, entinyGram)

    /** Built-in slots of the quick actions row (the stock Reply / Copy / Delete / Forward icons). */
    public static final String[] QUICK_SLOTS = {"slot_reply", "slot_copy", "slot_delete", "slot_forward"};
    /** entinyGram caps the row at 4 icons. */
    public static final int QUICK_MAX = 4;

    private static int[] slotOptions(String slot) {
        switch (slot) {
            case "slot_reply": return new int[]{ChatActivity.OPTION_REPLY};
            case "slot_copy": return new int[]{ChatActivity.OPTION_COPY, ChatActivity.OPTION_COPY_PHOTO};
            case "slot_delete": return new int[]{ChatActivity.OPTION_DELETE};
            case "slot_forward": return new int[]{ChatActivity.OPTION_FORWARD};
            default: return new int[0];
        }
    }

    public static boolean isQuickSlot(String key) {
        for (String k : QUICK_SLOTS) if (k.equals(key)) return true;
        return false;
    }

    private static int slotIcon(String slot) {
        switch (slot) {
            case "slot_reply": return R.drawable.menu_reply;
            case "slot_copy": return R.drawable.msg_copy;
            case "slot_delete": return R.drawable.msg_delete;
            default: return R.drawable.msg_forward;
        }
    }

    private static int slotLabel(String slot) {
        switch (slot) {
            case "slot_reply": return R.string.Reply;
            case "slot_copy": return R.string.Copy;
            case "slot_delete": return R.string.Delete;
            default: return R.string.Forward;
        }
    }

    /** The built-in slot an option belongs to, or null. */
    public static String slotForOption(int option) {
        for (String k : QUICK_SLOTS) {
            for (int o : slotOptions(k)) if (o == option) return k;
        }
        return null;
    }

    public static boolean isQuickSlotEnabled(String slot) {
        return !hiddenKeys(NaConfig.INSTANCE.getQuickActionsOrder()).contains(slot);
    }

    private static String entryKeyForOption(List<Entry> list, int option) {
        for (Entry x : list) {
            for (int id : x.ids) if (id == option) return x.key;
        }
        return null;
    }

    /** Message menu keys the user moved to the row (long tap), in the message menu's order. */
    private static ArrayList<String> movedQuickKeys(List<Entry> list) {
        java.util.Set<Integer> compact = MessageMenuCompact.getCompactSet();
        ArrayList<String> out = new ArrayList<>();
        for (String k : orderedKeys(NaConfig.INSTANCE.getMessageMenuOrder(), keys(list))) {
            Entry x = find(list, k);
            if (x == null || x.ids.length == 0 || !MessageMenuCompact.isAllowed(x.ids[0])) continue;
            boolean moved = false;
            for (int id : x.ids) if (compact.contains(id)) { moved = true; break; }
            if (moved) out.add(k);
        }
        return out;
    }

    /** The row's items in the user's order: the 4 slots (also switched-off ones) and the moved items. */
    public static ArrayList<String> quickRowKeys() {
        List<Entry> list = messageEntries();
        ArrayList<String> all = new ArrayList<>(java.util.Arrays.asList(QUICK_SLOTS));
        all.addAll(movedQuickKeys(list));
        ArrayList<String> result = new ArrayList<>();
        for (String t : parse(NaConfig.INSTANCE.getQuickActionsOrder().String())) {
            String k = t.startsWith("-") ? t.substring(1) : t;
            if (all.contains(k) && !result.contains(k)) result.add(k);
        }
        for (String k : all) if (!result.contains(k)) result.add(k);
        return result;
    }

    public static void storeQuickRow(List<String> order) {
        ConfigItem store = NaConfig.INSTANCE.getQuickActionsOrder();
        HashSet<String> hidden = hiddenKeys(store);
        StringBuilder sb = new StringBuilder();
        for (String k : order) {
            if (sb.length() > 0) sb.append(',');
            if (hidden.contains(k)) sb.append('-');
            sb.append(k);
        }
        store.setConfigString(sb.toString());
    }

    private static void setQuickSlotEnabled(String slot, boolean enabled) {
        ConfigItem store = NaConfig.INSTANCE.getQuickActionsOrder();
        ArrayList<String> order = quickRowKeys();
        HashSet<String> hidden = hiddenKeys(store);
        if (enabled) hidden.remove(slot); else hidden.add(slot);
        StringBuilder sb = new StringBuilder();
        for (String k : order) {
            if (sb.length() > 0) sb.append(',');
            if (hidden.contains(k)) sb.append('-');
            sb.append(k);
        }
        store.setConfigString(sb.toString());
    }

    /** Sort key of an option in the row (ChatActivity sorts the row by it). */
    public static int quickRowRank(int option) {
        String key = null;
        String slot = slotForOption(option);
        if (slot != null && isQuickSlotEnabled(slot)) {
            key = slot;
        } else {
            key = entryKeyForOption(messageEntries(), option);
        }
        int i = key != null ? quickRowKeys().indexOf(key) : -1;
        return i >= 0 ? i : 1000;
    }

    // ---------------------------------------------------------------- text style (selection) menu

    /** Id of the system AI item of the input field (TextSelectionHelper.HYPEROS_AI). */
    private static final int TEXT_AI_ID = 6;
    // r29: items of the input field's selection menu that come before the formatting ones; an order saved
    // before they were listed keeps them at the top (where they were) instead of putting them before Bold
    private static final String[] TEXT_LEADING_KEYS = {"cut", "copy", "paste", "undoredo", "select_all", "translate"};

    // r29: every item of the input field's selection menu (ChatActivity.fillActionModeMenu, Undo/Redo and AI of
    // EditTextBoldCursor, Select all of the system), in the order they open on a fresh install
    private static List<Entry> textStyleEntries() {
        NaConfig c = NaConfig.INSTANCE;
        ArrayList<Entry> l = new ArrayList<>();
        l.add(e("cut", R.drawable.nk_content_cut, R.string.TextCut, android.R.id.cut));
        l.add(e("copy", R.drawable.msg_copy, R.string.Copy, android.R.id.copy));
        l.add(e("paste", R.drawable.nk_content_paste, R.string.Paste, android.R.id.paste));
        l.add(e("undoredo", R.drawable.baseline_undo_24, R.string.TextUndoRedo, c.getShowTextUndoRedo(), android.R.id.undo, android.R.id.redo));
        l.add(e("select_all", R.drawable.msg_select, R.string.SelectAll, android.R.id.selectAll));
        l.add(e("translate", R.drawable.msg_translate, R.string.Translate, R.id.menu_translate));
        l.add(e("bold", R.drawable.formatting_bold, R.string.Bold, c.getShowTextBold(), R.id.menu_bold));
        l.add(e("italic", R.drawable.formatting_italic, R.string.Italic, c.getShowTextItalic(), R.id.menu_italic));
        l.add(e("mono", R.drawable.formatting_code, R.string.Mono, c.getShowTextMono(), R.id.menu_mono));
        l.add(e("ai", R.drawable.msg_bot, R.string.TextSystemAi, TEXT_AI_ID));
        l.add(e("strike", R.drawable.formatting_strikethrough, R.string.Strike, c.getShowTextStrikethrough(), R.id.menu_strike));
        l.add(e("underline", R.drawable.formatting_underline, R.string.Underline, c.getShowTextUnderline(), R.id.menu_underline));
        l.add(e("quote", R.drawable.formatting_quote, R.string.Quote, c.getShowTextQuote(), R.id.menu_quote));
        l.add(e("spoiler", R.drawable.formatting_spoiler, R.string.Spoiler, c.getShowTextSpoiler(), R.id.menu_spoiler));
        l.add(e("link", R.drawable.msg_link, R.string.CreateLink, c.getShowTextCreateLink(), R.id.menu_link));
        l.add(e("mention", R.drawable.deproko_baseline_mention_24, R.string.CreateMention, c.getShowTextCreateMention(), R.id.menu_mention));
        l.add(e("date", R.drawable.msg_calendar2, R.string.FormattedDate, R.id.menu_date));
        l.add(e("regular", R.drawable.msg_clear, R.string.Regular, c.getShowTextRegular(), R.id.menu_regular));
        return l;
    }

    private static ArrayList<String> textStyleOrderedKeys(ConfigItem store, List<String> allKeys) {
        ArrayList<String> result = orderedKeys(store, allKeys);
        HashSet<String> saved = new HashSet<>();
        for (String t : parse(store.String())) saved.add(t.startsWith("-") ? t.substring(1) : t);
        if (saved.isEmpty()) return result;
        int at = 0;
        for (String k : TEXT_LEADING_KEYS) {
            if (saved.contains(k) || !result.remove(k)) continue;
            result.add(at++, k);
        }
        return result;
    }

    private static HashMap<Integer, Integer> textStyleRanks(ConfigItem store, List<Entry> list) {
        HashMap<Integer, Integer> rank = new HashMap<>();
        ArrayList<String> order = textStyleOrderedKeys(store, keys(list));
        for (int i = 0; i < order.size(); i++) {
            Entry x = find(list, order.get(i));
            if (x == null) continue;
            for (int id : x.ids) rank.put(id, i);
        }
        return rank;
    }

    /** Ids the user switched off on the Text Style page (items that have no switch of their own). */
    private static HashSet<Integer> textStyleHiddenIds(ConfigItem store, List<Entry> list) {
        HashSet<Integer> out = new HashSet<>();
        HashSet<String> hidden = hiddenKeys(store);
        for (Entry x : list) {
            if (x.showGetter == null && hidden.contains(x.key)) {
                for (int id : x.ids) out.add(id);
            }
        }
        return out;
    }

    /**
     * r29: adds the items ChatActivity.fillActionModeMenu built ({groupId, itemId, title}) to the menu, without
     * the ones the user switched off and in the user's order. Nothing saved = added as built (stock order).
     */
    public static void addTextStyleItems(Menu menu, List<Object[]> built) {
        ConfigItem store = NaConfig.INSTANCE.getTextStyleOrder();
        ArrayList<Object[]> items = new ArrayList<>(built);
        if (customized(store)) {
            List<Entry> list = textStyleEntries();
            HashSet<Integer> hidden = textStyleHiddenIds(store, list);
            for (int i = items.size() - 1; i >= 0; i--) {
                if (hidden.contains((Integer) items.get(i)[1])) items.remove(i);
            }
            HashMap<Integer, Integer> rank = textStyleRanks(store, list);
            ArrayList<Object[]> copy = new ArrayList<>(items);
            items.sort((a, b) -> {
                Integer ra = rank.get((Integer) a[1]);
                Integer rb = rank.get((Integer) b[1]);
                int c = Integer.compare(ra != null ? ra : Integer.MAX_VALUE, rb != null ? rb : Integer.MAX_VALUE);
                return c != 0 ? c : Integer.compare(copy.indexOf(a), copy.indexOf(b));
            });
        }
        int order = 0;
        for (Object[] it : items) {
            menu.add((Integer) it[0], (Integer) it[1], order++, (CharSequence) it[2]);
        }
    }

    /**
     * Applies the user's switches and order to the input field's selection menu once every item is in it
     * (Undo/Redo, AI and the system's Select all are added after fillActionModeMenu). Only for that menu
     * (it has Translate), and only when the user changed something on the Text Style page.
     */
    public static void applyTextStyleOrder(Menu menu) {
        ConfigItem store = NaConfig.INSTANCE.getTextStyleOrder();
        if (menu == null || !customized(store) || menu.findItem(R.id.menu_translate) == null) return;
        List<Entry> list = textStyleEntries();
        for (int id : textStyleHiddenIds(store, list)) {
            if (menu.findItem(id) != null) menu.removeItem(id);
        }
        HashMap<Integer, Integer> rank = textStyleRanks(store, list);
        ArrayList<MenuItem> known = new ArrayList<>();
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            if (rank.containsKey(item.getItemId())) known.add(item);
        }
        if (known.isEmpty()) return;
        ArrayList<MenuItem> sorted = new ArrayList<>(known);
        sorted.sort((a, b) -> {
            int c = Integer.compare(rank.get(a.getItemId()), rank.get(b.getItemId()));
            return c != 0 ? c : Integer.compare(known.indexOf(a), known.indexOf(b));
        });
        boolean inPlace = true;
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i) != known.get(i) || sorted.get(i).getOrder() != i) {
                inPlace = false;
                break;
            }
        }
        if (inPlace) return;
        ArrayList<Object[]> meta = new ArrayList<>();
        for (MenuItem m : sorted) {
            meta.add(new Object[]{m.getGroupId(), m.getItemId(), m.getTitle(), m.getIcon(), m.getIntent()});
        }
        for (MenuItem m : known) {
            menu.removeItem(m.getItemId());
        }
        for (int i = 0; i < meta.size(); i++) {
            Object[] m = meta.get(i);
            MenuItem added = menu.add((Integer) m[0], (Integer) m[1], i, (CharSequence) m[2]);
            if (added == null) continue;
            if (m[3] != null) added.setIcon((android.graphics.drawable.Drawable) m[3]);
            if (m[4] != null) added.setIntent((android.content.Intent) m[4]);
        }
    }

    // ---------------------------------------------------------------- media viewer ⋮ menu

    // ids mirror the private gallery_menu_* constants in PhotoViewer
    private static List<Entry> mediaViewerEntries() {
        NaConfig c = NaConfig.INSTANCE;
        ArrayList<Entry> l = new ArrayList<>();
        l.add(e("openin", R.drawable.msg_openin, R.string.OpenInExternalApp, 10));
        l.add(e("pip", R.drawable.menu_video_pip, R.string.PipMinimize, 6));
        l.add(e("showall", R.drawable.msg_media, R.string.ShowAllMedia, 3));
        l.add(e("savegif", R.drawable.msg_gif, R.string.SaveToGIFs, 12));
        l.add(e("showinchat", R.drawable.msg_message, R.string.ShowInChat, 5));
        l.add(e("create_sticker", R.drawable.msg_sticker, R.string.CreateSticker, 25));
        l.add(e("reply", R.drawable.menu_reply, R.string.Reply, 21));
        l.add(e("report", R.drawable.msg_report, R.string.ReportProfilePhoto, 23));
        l.add(e("noquote", R.drawable.msg_forward_noquote, R.string.NoQuoteForward, c.getMediaViewerMenuItemNoQuoteForward(), 201));
        l.add(e("share", R.drawable.msg_shareout, R.string.ShareFile, 9));
        l.add(e("masks", R.drawable.msg_sticker, R.string.ShowStickers, 13));
        l.add(e("copy", R.drawable.msg_copy, R.string.CopyPhoto, c.getMediaViewerMenuItemCopyPhoto(), 202));
        l.add(e("copy_frame", R.drawable.msg_copy_photo, R.string.CopyVideoFrame, c.getMediaViewerMenuItemCopyFrame(), 205));
        l.add(e("set_photo", R.drawable.msg_openprofile, R.string.SetProfilePhoto, c.getMediaViewerMenuItemSetProfilePhoto(), 203));
        l.add(e("scan", R.drawable.msg_qrcode, R.string.ScanQRCode, c.getMediaViewerMenuItemScanQRCode(), 200));
        l.add(e("set_main", R.drawable.msg_openprofile, R.string.SetAsMain, 14));
        l.add(e("translate", R.drawable.msg_translate, R.string.TranslateMessage, 19, 20));
        l.add(e("delete", R.drawable.msg_delete, R.string.Delete, 7));
        l.add(e("stop_download", R.drawable.msg_cancel, R.string.StopDownload, 8));
        return l;
    }

    /** Applies the user's media viewer order and hidden items to its ⋮ menu. */
    public static void applyMediaViewerMenu(org.telegram.ui.ActionBar.ActionBarMenuItem menuItem) {
        if (menuItem == null) return;
        ConfigItem store = NaConfig.INSTANCE.getMediaViewerMenuOrder();
        List<Entry> list = mediaViewerEntries();
        HashSet<Integer> hidden = new HashSet<>();
        HashSet<String> hiddenKeys = hiddenKeys(store);
        for (Entry x : list) {
            if (x.showGetter == null && hiddenKeys.contains(x.key)) {
                for (int id : x.ids) hidden.add(id);
            }
        }
        menuItem.nkSetForceHidden(hidden);
        if (customized(store)) {
            menuItem.nkReorderSubItems(ranks(store, list));
        }
    }

    public static ReorderMenuActivity.Spec mediaViewerSpec() {
        return simpleSpec(R.string.MediaViewerMenu, NaConfig.INSTANCE.getMediaViewerMenuOrder(), MenuOrderLayouts::mediaViewerEntries, false);
    }

    // ---------------------------------------------------------------- settings pages

    private static ReorderMenuActivity.Spec simpleSpec(int titleRes, ConfigItem store, java.util.function.Supplier<List<Entry>> entries, boolean compact) {
        return simpleSpec(titleRes, R.string.ReorderMenuInfo, store, entries, compact);
    }

    private static ReorderMenuActivity.Spec simpleSpec(int titleRes, int infoRes, ConfigItem store, java.util.function.Supplier<List<Entry>> entries, boolean compact) {
        return new ReorderMenuActivity.Spec() {
            final List<Entry> list = entries.get();
            final HashSet<String> hidden = hiddenKeys(store);
            ArrayList<String> current = orderedKeys(store, keys(list));

            @Override public CharSequence title() { return LocaleController.getString(titleRes); }
            @Override public CharSequence description() { return LocaleController.getString(infoRes); }
            @Override public ArrayList<String> load() {
                hidden.clear();
                hidden.addAll(hiddenKeys(store));
                current = orderedKeys(store, keys(list));
                return new ArrayList<>(current);
            }
            @Override public void save(List<String> order) {
                current = new ArrayList<>(order);
                store(store, current, hidden);
            }
            @Override public void reset() {
                // back to a fresh install: default order, nothing hidden, every switch at its default
                store.setConfigString("");
                hidden.clear();
                resetToggles(list);
                if (compact) {
                    NaConfig.INSTANCE.getCompactMessageMenuOptions().setConfigString("");
                    NaConfig.INSTANCE.getHiddenMessageMenuOptions().setConfigString("");
                }
            }
            @Override public boolean supportsDividers() { return false; }
            @Override public int icon(String key) { Entry x = find(list, key); return x != null ? x.icon : 0; }
            @Override public CharSequence label(String key) { Entry x = find(list, key); return x != null ? LocaleController.getString(x.label) : key; }

            @Override public boolean isShown(String key) {
                Entry x = find(list, key);
                if (x == null) return true;
                if (compact && x.ids.length > 0) {
                    boolean shown = x.showGetter == null || x.showGetter.getAsBoolean();
                    return shown && !MessageMenuCompact.isHidden(x.ids[0]);
                }
                if (x.showGetter != null) return x.showGetter.getAsBoolean();
                return !hidden.contains(key);
            }

            @Override public void setShown(String key, boolean shown) {
                Entry x = find(list, key);
                if (x == null) return;
                if (compact && x.ids.length > 0) {
                    if (x.showGetter != null) {
                        x.showSetter.accept(shown);
                        if (shown) MessageMenuCompact.setHidden(x.ids, false);
                    } else {
                        MessageMenuCompact.setHidden(x.ids, !shown);
                        if (!shown) MessageMenuCompact.setCompact(x.ids, false);
                    }
                    return;
                }
                if (x.showGetter != null) {
                    x.showSetter.accept(shown);
                    return;
                }
                if (shown) hidden.remove(key); else hidden.add(key);
                store(store, current, hidden);
            }

            @Override public boolean canCompact(String key) {
                if (!compact) return false;
                Entry x = find(list, key);
                return x != null && x.ids.length > 0 && MessageMenuCompact.isAllowed(x.ids[0]);
            }

            @Override public boolean isCompact(String key) {
                Entry x = find(list, key);
                return x != null && x.ids.length > 0 && MessageMenuCompact.isCompact(x.ids[0]);
            }

            @Override public void setCompact(String key, boolean value) {
                Entry x = find(list, key);
                if (x != null && x.ids.length > 0) MessageMenuCompact.setCompact(x.ids, value);
            }

            @Override public int compactOrder(String key) {
                Entry x = find(list, key);
                return x != null && x.ids.length > 0 ? MessageMenuCompact.barOrder(x.ids[0]) : 0;
            }
        };
    }

    /** A plain switch page in the same card style (no reorder). Each row is a boolean ConfigItem whose key is its label. */
    private static ReorderMenuActivity.Spec toggleSpec(int titleRes, int previewStyle, boolean switchHides, Object[][] rows) {
        return new ReorderMenuActivity.Spec() {
            ConfigItem item(String key) {
                for (Object[] r : rows) if (((ConfigItem) r[0]).getKey().equals(key)) return (ConfigItem) r[0];
                return null;
            }
            @Override public CharSequence title() { return LocaleController.getString(titleRes); }
            @Override public CharSequence description() { return null; }
            @Override public ArrayList<String> load() {
                ArrayList<String> out = new ArrayList<>();
                for (Object[] r : rows) out.add(((ConfigItem) r[0]).getKey());
                return out;
            }
            @Override public void save(List<String> order) {}
            @Override public void reset() {
                for (Object[] r : rows) {
                    ConfigItem c = (ConfigItem) r[0];
                    if (c.defaultValue instanceof Boolean) c.setConfigBool((Boolean) c.defaultValue);
                }
            }
            @Override public boolean supportsDividers() { return false; }
            @Override public boolean reorderable() { return false; }
            @Override public int previewStyle() { return previewStyle; }
            @Override public boolean previewVisible(String key) { return switchHides != isShown(key); }
            @Override public int icon(String key) {
                for (Object[] r : rows) if (((ConfigItem) r[0]).getKey().equals(key)) return (Integer) r[1];
                return 0;
            }
            @Override public CharSequence label(String key) { return LocaleController.getString(key); }
            @Override public boolean isShown(String key) { ConfigItem c = item(key); return c != null && c.Bool(); }
            @Override public void setShown(String key, boolean shown) { ConfigItem c = item(key); if (c != null) c.setConfigBool(shown); }
        };
    }

    // ---------------------------------------------------------------- message selection bar (action mode)

    /** Keys of the selection bar buttons, default order = ChatActivity.createActionMode. */
    public static final String AB_REPLY = "reply";
    public static final String AB_EDIT = "edit";
    public static final String AB_SELECT_BETWEEN = "select_between";
    public static final String AB_COPY = "copy";
    public static final String AB_FORWARD = "forward";
    public static final String AB_SAVE_DOWNLOADS = "save_downloads";
    /** test25: Delete is reorderable too (no switch, always shown when the selection can be deleted). */
    public static final String AB_DELETE = "delete";

    // the switches store "disabled" (NaConfig DisableActionBarButton flags); on this page a switch means "shown"
    private static Entry abEntry(String key, int icon, int label, ConfigItem disabled) {
        return e(key, icon, label, () -> !disabled.Bool(), shown -> disabled.setConfigBool(!shown));
    }

    private static List<Entry> actionBarEntries() {
        NaConfig n = NaConfig.INSTANCE;
        ArrayList<Entry> l = new ArrayList<>();
        l.add(abEntry(AB_REPLY, R.drawable.ic_ab_reply, R.string.Reply, n.getDisableActionBarButtonReply()));
        l.add(abEntry(AB_EDIT, R.drawable.msg_edit, R.string.Edit, n.getDisableActionBarButtonEdit()));
        l.add(abEntry(AB_SELECT_BETWEEN, R.drawable.msg_select, R.string.SelectBetween, n.getDisableActionBarButtonSelectBetween()));
        l.add(abEntry(AB_COPY, R.drawable.msg_copy, R.string.Copy, n.getDisableActionBarButtonCopy()));
        l.add(abEntry(AB_FORWARD, R.drawable.msg_forward, R.string.Forward, n.getDisableActionBarButtonForward()));
        // test25: default order Forward, Delete, Save to downloads (Save took Delete's old place next to ⋮)
        l.add(e(AB_DELETE, R.drawable.msg_delete, R.string.Delete, () -> true, shown -> {}));
        l.add(abEntry(AB_SAVE_DOWNLOADS, R.drawable.msg_download, R.string.SaveToDownloads, n.getDisableActionBarButtonSaveToDownloads()));
        return l;
    }

    /**
     * test25: an order saved by test24 has no "delete" key; it then goes right before Save to downloads
     * (= the new default swap) instead of being appended at the end.
     */
    private static ArrayList<String> actionBarOrderedKeys(ConfigItem store, List<String> allKeys) {
        boolean hadDelete = false;
        for (String t : parse(store.String())) {
            if (AB_DELETE.equals(t.startsWith("-") ? t.substring(1) : t)) { hadDelete = true; break; }
        }
        ArrayList<String> result = orderedKeys(store, allKeys);
        if (!hadDelete && result.remove(AB_DELETE)) {
            int at = result.indexOf(AB_SAVE_DOWNLOADS);
            if (at < 0) at = result.size();
            result.add(at, AB_DELETE);
        }
        return result;
    }

    /** Selection bar button keys in the user's order (all of them, hidden ones included; ChatActivity checks visibility). */
    public static ArrayList<String> actionBarButtonOrder() {
        return actionBarOrderedKeys(NaConfig.INSTANCE.getActionBarButtonOrder(), keys(actionBarEntries()));
    }

    public static ReorderMenuActivity.Spec disableActionBarButtonSpec() {
        ReorderMenuActivity.Spec base = simpleSpec(R.string.DisableActionBarButton, R.string.ReorderMenuInfo,
                NaConfig.INSTANCE.getActionBarButtonOrder(), MenuOrderLayouts::actionBarEntries, false);
        return new ReorderMenuActivity.Spec() {
            @Override public CharSequence title() { return base.title(); }
            @Override public CharSequence description() { return base.description(); }
            @Override public ArrayList<String> load() { base.load(); return actionBarButtonOrder(); }
            @Override public void save(List<String> order) { base.save(order); }
            @Override public boolean canToggle(String key) { return !AB_DELETE.equals(key); }
            @Override public void reset() {
                base.reset();
                NaConfig n = NaConfig.INSTANCE;
                for (ConfigItem c : new ConfigItem[]{n.getDisableActionBarButtonReply(), n.getDisableActionBarButtonEdit(),
                        n.getDisableActionBarButtonSelectBetween(), n.getDisableActionBarButtonCopy(),
                        n.getDisableActionBarButtonForward(), n.getDisableActionBarButtonSaveToDownloads()}) {
                    c.setConfigBool(false);
                }
            }
            @Override public boolean supportsDividers() { return false; }
            @Override public int icon(String key) { return base.icon(key); }
            @Override public CharSequence label(String key) { return base.label(key); }
            @Override public boolean isShown(String key) { return base.isShown(key); }
            @Override public void setShown(String key, boolean shown) { base.setShown(key, shown); }
            @Override public int previewStyle() { return 1; }
        };
    }

    public static ReorderMenuActivity.Spec defaultDeleteMenuSpec() {
        NaConfig n = NaConfig.INSTANCE;
        return toggleSpec(R.string.DefaultDeleteMenu, 2, false, new Object[][]{
                {n.getDefaultDeleteMenuBanUsers(), R.drawable.msg_block2},
                {n.getDefaultDeleteMenReportSpam(), R.drawable.msg_report},
                {n.getDefaultDeleteMenuDeleteAll(), R.drawable.msg_delete},
                {n.getDefaultDeleteMenuDeleteAllReactions(), R.drawable.msg_reactions2},
                {n.getDefaultDeleteMenuDoActionsInCommonGroups(), R.drawable.msg_groups},
        });
    }

    // ---------------------------------------------------------------- r31: Forward Pro ⋮ menu (entinyGram "Button order")

    public static final String FP_EDIT = "edit";
    public static final String FP_ACCOUNT = "account";
    public static final String FP_LINKS = "links";
    public static final String FP_NO_PREVIEW = "no_preview";
    public static final String FP_ALBUM = "album";
    public static final String FP_COMMENT_ORDER = "comment_order";
    public static final String FP_COMMENT_FORMAT = "comment_format";

    private static List<Entry> forwardProEntries() {
        ArrayList<Entry> l = new ArrayList<>();
        l.add(e(FP_EDIT, R.drawable.msg_edit, R.string.Edit));
        l.add(e(FP_ACCOUNT, R.drawable.msg_openprofile, R.string.ForwardProAccount));
        l.add(e(FP_LINKS, R.drawable.msg_link, R.string.ForwardProLinks));
        l.add(e(FP_NO_PREVIEW, R.drawable.msg_link2, R.string.ForwardProNoPreview));
        l.add(e(FP_ALBUM, R.drawable.msg_photos, R.string.ForwardProAlbum));
        l.add(e(FP_COMMENT_ORDER, R.drawable.msg_forward, R.string.ForwardProCommentLast));
        l.add(e(FP_COMMENT_FORMAT, R.drawable.msg_text_outlined, R.string.ForwardProCommentFormat));
        return l;
    }

    /** Whether a Forward Pro option is switched on in its settings (entiny: turned off buttons are not listed). */
    public static boolean forwardProFeatureOn(String key) {
        NaConfig c = NaConfig.INSTANCE;
        switch (key) {
            case FP_EDIT: return c.getShareAlertForwardTextEdit().Bool();
            case FP_ACCOUNT: return org.telegram.messenger.UserConfig.getActivatedAccountsCount() > 1;
            case FP_LINKS: return c.getForwardProLinks().Bool();
            case FP_NO_PREVIEW: return c.getForwardProNoPreview().Bool();
            case FP_ALBUM: return c.getForwardProAlbum().Bool();
            case FP_COMMENT_ORDER: return c.getForwardProCommentOrder().Bool();
            case FP_COMMENT_FORMAT: return c.getForwardProCommentFormat().Bool();
        }
        return false;
    }

    /** All Forward Pro ⋮ menu keys in the user's order. */
    public static ArrayList<String> forwardProButtonOrder() {
        return orderedKeys(NaConfig.INSTANCE.getForwardProButtonsOrder(), keys(forwardProEntries()));
    }

    public static ReorderMenuActivity.Spec forwardProButtonsSpec() {
        ReorderMenuActivity.Spec base = simpleSpec(R.string.ForwardProButtonsOrder, R.string.ForwardProOrderInfo,
                NaConfig.INSTANCE.getForwardProButtonsOrder(), MenuOrderLayouts::forwardProEntries, false);
        return new ReorderMenuActivity.Spec() {
            @Override public CharSequence title() { return base.title(); }
            @Override public CharSequence description() { return base.description(); }
            @Override public ArrayList<String> load() {
                base.load();
                ArrayList<String> out = new ArrayList<>();
                for (String k : forwardProButtonOrder()) {
                    if (forwardProFeatureOn(k)) out.add(k);
                }
                return out;
            }
            @Override public void save(List<String> order) {
                // the switched off options keep their place (entiny reinserts them at their default spot)
                ArrayList<String> full = new ArrayList<>(order);
                ArrayList<String> all = forwardProButtonOrder();
                for (int i = 0; i < all.size(); i++) {
                    String k = all.get(i);
                    if (!full.contains(k)) full.add(Math.min(i, full.size()), k);
                }
                base.save(full);
            }
            @Override public void reset() { NaConfig.INSTANCE.getForwardProButtonsOrder().setConfigString(""); }
            @Override public boolean supportsDividers() { return false; }
            @Override public int icon(String key) { return base.icon(key); }
            @Override public CharSequence label(String key) { return base.label(key); }
            @Override public boolean isShown(String key) { return true; }
            @Override public void setShown(String key, boolean shown) {}
            @Override public boolean canToggle(String key) { return false; }
            @Override public boolean hasPreview() { return false; }
        };
    }

    public static ReorderMenuActivity.Spec chatMenuSpec() {
        return simpleSpec(R.string.ChatMenu, R.string.ChatMenuOrderInfo, NaConfig.INSTANCE.getChatMenuLayout(), MenuOrderLayouts::chatEntries, false);
    }

    public static ReorderMenuActivity.Spec messageMenuSpec() {
        ReorderMenuActivity.Spec base = simpleSpec(R.string.MessageMenu, R.string.MessageMenuOrderInfo, NaConfig.INSTANCE.getMessageMenuOrder(), MenuOrderLayouts::messageEntries, true);
        // r29: entinyGram's "Quick actions row" section at the bottom of the page
        return new ReorderMenuActivity.Spec() {
            final List<Entry> list = messageEntries();
            @Override public CharSequence title() { return base.title(); }
            @Override public CharSequence description() { return base.description(); }
            @Override public ArrayList<String> load() { return base.load(); }
            @Override public void save(List<String> entries) { base.save(entries); }
            @Override public void reset() {
                base.reset();
                NaConfig n = NaConfig.INSTANCE;
                n.getQuickActionsOrder().setConfigString("");
                n.getQuickActionsTop().setConfigBool(false);
                n.getGroupedMessageMenu().setConfigBool((Boolean) n.getGroupedMessageMenu().defaultValue);
            }
            @Override public boolean supportsDividers() { return false; }
            @Override public int icon(String key) { return base.icon(key); }
            @Override public CharSequence label(String key) { return base.label(key); }
            @Override public boolean isShown(String key) { return base.isShown(key); }
            @Override public void setShown(String key, boolean shown) { base.setShown(key, shown); }
            @Override public boolean canCompact(String key) { return base.canCompact(key); }
            @Override public boolean isCompact(String key) { return base.isCompact(key); }
            @Override public void setCompact(String key, boolean compact) { base.setCompact(key, compact); }
            @Override public int compactOrder(String key) { return base.compactOrder(key); }

            @Override public boolean hasQuickRow() { return true; }
            @Override public boolean quickRowEnabled() { return NaConfig.INSTANCE.getGroupedMessageMenu().Bool(); }
            @Override public void setQuickRowEnabled(boolean enabled) {
                NaConfig.INSTANCE.getGroupedMessageMenu().setConfigBool(enabled);
                if (!enabled) {
                    // entinyGram: turning the row off moves the moved items back to the menu
                    NaConfig.INSTANCE.getCompactMessageMenuOptions().setConfigString("");
                }
            }
            @Override public boolean quickRowTop() { return NaConfig.INSTANCE.getQuickActionsTop().Bool(); }
            @Override public void setQuickRowTop(boolean top) { NaConfig.INSTANCE.getQuickActionsTop().setConfigBool(top); }
            @Override public ArrayList<String> loadQuickRow() { return quickRowKeys(); }
            @Override public void saveQuickRow(List<String> order) { storeQuickRow(order); }
            @Override public boolean isQuickMoved(String key) {
                Entry x = find(list, key);
                if (x == null || x.ids.length == 0) return false;
                java.util.Set<Integer> compact = MessageMenuCompact.getCompactSet();
                for (int id : x.ids) if (compact.contains(id)) return true;
                return false;
            }
            @Override public boolean isQuickSlot(String key) { return MenuOrderLayouts.isQuickSlot(key); }
            @Override public int quickIcon(String key) { return MenuOrderLayouts.isQuickSlot(key) ? slotIcon(key) : base.icon(key); }
            @Override public CharSequence quickLabel(String key) {
                return MenuOrderLayouts.isQuickSlot(key) ? LocaleController.getString(slotLabel(key)) : base.label(key);
            }
            @Override public boolean isQuickShown(String key) {
                return MenuOrderLayouts.isQuickSlot(key) ? isQuickSlotEnabled(key) : base.isShown(key);
            }
            @Override public void setQuickShown(String key, boolean shown) {
                if (MenuOrderLayouts.isQuickSlot(key)) {
                    setQuickSlotEnabled(key, shown);
                    return;
                }
                // a moved item switched off stays in the row, switched off (entinyGram)
                Entry x = find(list, key);
                if (x == null || x.ids.length == 0) return;
                if (shown && x.showSetter != null) x.showSetter.accept(true);
                MessageMenuCompact.setHidden(x.ids, !shown);
            }
            @Override public int quickRowCount() {
                int n = 0;
                for (String k : quickRowKeys()) if (isQuickShown(k)) n++;
                return n;
            }
            @Override public int quickRowMax() { return QUICK_MAX; }
        };
    }

    public static ReorderMenuActivity.Spec textStyleSpec() {
        // r29: the page lists the whole menu of the input field, so its order keeps the leading items on top
        ConfigItem store = NaConfig.INSTANCE.getTextStyleOrder();
        ReorderMenuActivity.Spec base = simpleSpec(R.string.TextStyle, R.string.TextStyleOrderInfo, store, MenuOrderLayouts::textStyleEntries, false);
        return new ReorderMenuActivity.Spec() {
            final ArrayList<String> shownOrder = new ArrayList<>();
            @Override public CharSequence title() { return base.title(); }
            @Override public CharSequence description() { return base.description(); }
            @Override public ArrayList<String> load() {
                base.load();
                shownOrder.clear();
                shownOrder.addAll(textStyleOrderedKeys(store, keys(textStyleEntries())));
                return new ArrayList<>(shownOrder);
            }
            @Override public void save(List<String> order) {
                shownOrder.clear();
                shownOrder.addAll(order);
                base.save(order);
            }
            @Override public void reset() { base.reset(); }
            @Override public boolean supportsDividers() { return false; }
            @Override public int icon(String key) { return base.icon(key); }
            @Override public CharSequence label(String key) { return base.label(key); }
            @Override public boolean isShown(String key) { return base.isShown(key); }
            @Override public void setShown(String key, boolean shown) {
                // an item without a switch of its own is saved in the order string: save the order the page shows with it
                Entry x = find(textStyleEntries(), key);
                if (x != null && x.showGetter == null) base.save(shownOrder);
                base.setShown(key, shown);
            }
        };
    }
}
