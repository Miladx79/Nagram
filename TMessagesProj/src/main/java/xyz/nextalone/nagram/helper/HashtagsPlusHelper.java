package xyz.nextalone.nagram.helper;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Hashtags+ (idea from Graph Messenger 11.10): hashtags the user follows, kept on this device only,
 * one list per Telegram account (keyed by the account's user id, so it survives account slot changes).
 * The feed of a hashtag is the stock {@link org.telegram.ui.Components.HashtagActivity}
 * (public posts from channels.searchPosts + public stories with the hashtag).
 */
public final class HashtagsPlusHelper {

    public static final int MAX_TAGS = 100;

    private static final String PREFS = "nagram_hashtags_plus";

    public static final class Tag {
        public final String tag; // "#name" or "#name@username"
        public boolean pinned;

        Tag(String tag, boolean pinned) {
            this.tag = tag;
            this.pinned = pinned;
        }
    }

    private HashtagsPlusHelper() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String key(int account) {
        long userId = UserConfig.getInstance(account).getClientUserId();
        return "tags_" + userId;
    }

    /** "#Tag", "tag", " #tag@chan " → "#Tag" / "#tag@chan"; null when nothing usable is left. */
    public static String normalize(String input) {
        if (input == null) return null;
        String s = input.trim();
        while (s.startsWith("#")) s = s.substring(1);
        s = s.replaceAll("\\s+", "");
        if (s.isEmpty()) return null;
        String name = s;
        String username = null;
        int at = s.indexOf('@');
        if (at >= 0) {
            name = s.substring(0, at);
            username = s.substring(at + 1);
        }
        name = name.replace("#", "");
        if (name.isEmpty()) return null;
        if (username != null) {
            username = username.replace("@", "");
        }
        return "#" + name + (TextUtils.isEmpty(username) ? "" : "@" + username);
    }

    // parsed lists by preference key; the chat list asks for the pinned rows on every update
    private static final java.util.HashMap<String, ArrayList<Tag>> cache = new java.util.HashMap<>();

    /** A copy of the followed hashtags, newest first. */
    public static ArrayList<Tag> getTags(int account) {
        String k = key(account);
        ArrayList<Tag> cached;
        synchronized (cache) {
            cached = cache.get(k);
        }
        if (cached == null) {
            cached = load(k);
            synchronized (cache) {
                cache.put(k, cached);
            }
        }
        ArrayList<Tag> copy = new ArrayList<>(cached.size());
        for (Tag t : cached) copy.add(new Tag(t.tag, t.pinned));
        return copy;
    }

    private static ArrayList<Tag> load(String k) {
        ArrayList<Tag> result = new ArrayList<>();
        try {
            String raw = prefs().getString(k, null);
            if (TextUtils.isEmpty(raw)) return result;
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                String tag = normalize(o.optString("tag"));
                if (tag != null && indexOf(result, tag) < 0) {
                    result.add(new Tag(tag, o.optBoolean("pinned", false)));
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    public static ArrayList<String> getPinned(int account) {
        ArrayList<String> result = new ArrayList<>();
        for (Tag t : getTags(account)) {
            if (t.pinned) result.add(t.tag);
        }
        return result;
    }

    private static int indexOf(ArrayList<Tag> tags, String tag) {
        if (tag == null) return -1;
        String lower = tag.toLowerCase(Locale.ROOT);
        for (int i = 0; i < tags.size(); i++) {
            if (tags.get(i).tag.toLowerCase(Locale.ROOT).equals(lower)) return i;
        }
        return -1;
    }

    private static void save(int account, ArrayList<Tag> tags, boolean pinnedChanged) {
        String k = key(account);
        ArrayList<Tag> stored = new ArrayList<>(tags.size());
        for (Tag t : tags) stored.add(new Tag(t.tag, t.pinned));
        synchronized (cache) {
            cache.put(k, stored);
        }
        try {
            JSONArray array = new JSONArray();
            for (Tag t : tags) {
                JSONObject o = new JSONObject();
                o.put("tag", t.tag);
                if (t.pinned) o.put("pinned", true);
                array.put(o);
            }
            prefs().edit().putString(k, array.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (pinnedChanged) {
            // the chat list shows the pinned hashtags as rows
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
        }
    }

    public static boolean isFollowed(int account, String tag) {
        return indexOf(getTags(account), normalize(tag)) >= 0;
    }

    public static boolean isPinned(int account, String tag) {
        ArrayList<Tag> tags = getTags(account);
        int i = indexOf(tags, normalize(tag));
        return i >= 0 && tags.get(i).pinned;
    }

    /** @return false if the hashtag is invalid, already followed or the list is full */
    public static boolean follow(int account, String tag) {
        tag = normalize(tag);
        if (tag == null) return false;
        ArrayList<Tag> tags = getTags(account);
        if (indexOf(tags, tag) >= 0 || tags.size() >= MAX_TAGS) return false;
        tags.add(0, new Tag(tag, false));
        save(account, tags, false);
        return true;
    }

    public static void unfollow(int account, String tag) {
        ArrayList<Tag> tags = getTags(account);
        int i = indexOf(tags, normalize(tag));
        if (i < 0) return;
        boolean wasPinned = tags.get(i).pinned;
        tags.remove(i);
        save(account, tags, wasPinned);
    }

    /** Pinning a hashtag that is not followed yet follows it too. */
    public static void setPinned(int account, String tag, boolean pinned) {
        tag = normalize(tag);
        if (tag == null) return;
        ArrayList<Tag> tags = getTags(account);
        int i = indexOf(tags, tag);
        if (i < 0) {
            if (!pinned || tags.size() >= MAX_TAGS) return;
            tags.add(0, new Tag(tag, true));
        } else {
            if (tags.get(i).pinned == pinned) return;
            tags.get(i).pinned = pinned;
        }
        save(account, tags, true);
    }

    public static boolean hasAny(int account) {
        return !getTags(account).isEmpty();
    }
}
