package com.radolyn.ayugram;

import org.telegram.tlgen.*;

import android.content.SharedPreferences;
import android.os.Looper;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.tgnet.TLRPC;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import tw.nekomimi.nekogram.NekoConfig;

/**
 * Where deleted messages are kept (ported from Nagram XF, GPL-3.0).
 *
 * <p>Two modes decide what happens to chats without an explicit rule: "save everywhere except" (the
 * default, same as before) or "save only in". Explicit rules live in two sets of signed dialog ids,
 * and each set also carries a bitmask of chat kinds (private chats, bots, groups, channels, secret
 * chats) so a whole category can be saved or skipped without listing every chat.
 *
 * <p>The per-chat "Save Deleted" menu in the profile ⋮ menu writes into the same sets.
 */
public final class AyuSaveExclusions {

    public static final int TYPE_DEFAULT = 0;
    public static final int TYPE_NEVER = 1;
    public static final int TYPE_ALWAYS = 2;

    public static final int FLAG_BOT_USER = 1;
    /** Messages sent by bots inside groups (matched on the sender). */
    public static final int FLAG_BOT_CHAT = 1 << 1;
    public static final int FLAG_USER = 1 << 2;
    public static final int FLAG_PUBLIC_CHANNEL = 1 << 3;
    public static final int FLAG_PRIVATE_CHANNEL = 1 << 4;
    public static final int FLAG_PUBLIC_GROUP = 1 << 5;
    public static final int FLAG_PRIVATE_GROUP = 1 << 6;
    public static final int FLAG_SECRET = 1 << 7;

    public static final int FLAG_GROUPS = FLAG_PUBLIC_GROUP | FLAG_PRIVATE_GROUP;
    public static final int FLAG_CHANNELS = FLAG_PUBLIC_CHANNEL | FLAG_PRIVATE_CHANNEL;

    private static final String KEY_WHITELIST = "ayuSaveExclusionsWhitelist";
    private static final String KEY_ALWAYS = "ayuSaveExclusionsAlways";
    private static final String KEY_NEVER = "ayuSaveExclusionsNever";
    private static final String KEY_ALWAYS_FLAGS = "ayuSaveExclusionsAlwaysFlags";
    private static final String KEY_NEVER_FLAGS = "ayuSaveExclusionsNeverFlags";
    private static final String KEY_MIGRATED = "ayuSaveExclusionsMigratedSigned";
    private static final String LEGACY_PREFIX = "saveDeletedExclusion_";

    private static volatile Set<String> cachedAlways;
    private static volatile Set<String> cachedNever;

    private AyuSaveExclusions() {
    }

    private static SharedPreferences prefs() {
        return NekoConfig.preferences;
    }

    /** True when saving only happens in the included chats. */
    public static boolean isWhitelist() {
        ensureMigrated();
        return prefs().getBoolean(KEY_WHITELIST, false);
    }

    public static void setWhitelist(boolean whitelist) {
        prefs().edit().putBoolean(KEY_WHITELIST, whitelist).apply();
    }

    public static synchronized Set<String> getIds(boolean always) {
        ensureMigrated();
        Set<String> cached = always ? cachedAlways : cachedNever;
        if (cached == null) {
            Set<String> stored = null;
            try {
                stored = prefs().getStringSet(always ? KEY_ALWAYS : KEY_NEVER, null);
            } catch (ClassCastException ignored) {
            }
            cached = stored == null ? new HashSet<>() : new HashSet<>(stored);
            if (always) {
                cachedAlways = cached;
            } else {
                cachedNever = cached;
            }
        }
        return new HashSet<>(cached);
    }

    public static synchronized void setIds(boolean always, Set<String> ids) {
        HashSet<String> copy = new HashSet<>(ids);
        if (always) {
            cachedAlways = copy;
        } else {
            cachedNever = copy;
        }
        prefs().edit().putStringSet(always ? KEY_ALWAYS : KEY_NEVER, new HashSet<>(copy)).apply();
    }

    public static int getFlags(boolean always) {
        ensureMigrated();
        return prefs().getInt(always ? KEY_ALWAYS_FLAGS : KEY_NEVER_FLAGS, 0);
    }

    public static void setFlags(boolean always, int flags) {
        prefs().edit().putInt(always ? KEY_ALWAYS_FLAGS : KEY_NEVER_FLAGS, flags).apply();
    }

    public static void setFlag(boolean always, int flag, boolean enabled) {
        int flags = getFlags(always);
        setFlags(always, enabled ? (flags | flag) : (flags & ~flag));
    }

    /**
     * True when deleted messages should be kept for {@code dialogId}.
     * {@code senderId} is the sender when known (a user excluded by id is skipped everywhere).
     */
    public static boolean isSavingAllowedFor(int accountId, long dialogId, long senderId) {
        Set<String> never = getIds(false);
        if (never.contains(String.valueOf(dialogId))) {
            return false;
        }
        if (senderId > 0 && never.contains(String.valueOf(senderId))) {
            return false;
        }
        if (getIds(true).contains(String.valueOf(dialogId))) {
            return true;
        }
        int alwaysFlags = getFlags(true);
        int neverFlags = getFlags(false);
        int union = alwaysFlags | neverFlags;
        if ((union & FLAG_BOT_CHAT) != 0 && DialogObject.isChatDialog(dialogId) && senderId > 0) {
            TLGen_User sender = getUser(accountId, senderId);
            if (sender != null && sender.bot) {
                if ((neverFlags & FLAG_BOT_CHAT) != 0) {
                    return false;
                }
                return true;
            }
        }
        if ((union & ~FLAG_BOT_CHAT) != 0) {
            int flag = getDialogFlag(accountId, dialogId);
            if ((neverFlags & flag) != 0) {
                return false;
            }
            if ((alwaysFlags & flag) != 0) {
                return true;
            }
        }
        return !isWhitelist();
    }

    public static int getChatSavingType(long dialogId) {
        String key = String.valueOf(dialogId);
        if (getIds(false).contains(key)) {
            return TYPE_NEVER;
        }
        return getIds(true).contains(key) ? TYPE_ALWAYS : TYPE_DEFAULT;
    }

    public static void setChatSavingType(long dialogId, int type) {
        String key = String.valueOf(dialogId);
        Set<String> always = getIds(true);
        Set<String> never = getIds(false);
        always.remove(key);
        never.remove(key);
        if (type == TYPE_ALWAYS) {
            always.add(key);
        } else if (type == TYPE_NEVER) {
            never.add(key);
        }
        setIds(true, always);
        setIds(false, never);
    }

    public static void addIds(boolean always, Set<String> ids) {
        Set<String> target = getIds(always);
        Set<String> other = getIds(!always);
        target.addAll(ids);
        other.removeAll(ids);
        setIds(always, target);
        setIds(!always, other);
    }

    public static void removeId(boolean always, String id) {
        Set<String> target = getIds(always);
        target.remove(id);
        setIds(always, target);
    }

    /** Kind of the dialog, or 0 when the peer is not known yet. */
    public static int getDialogFlag(int accountId, long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            return FLAG_SECRET;
        }
        if (DialogObject.isUserDialog(dialogId)) {
            TLGen_User user = getUser(accountId, dialogId);
            return user != null && user.bot ? FLAG_BOT_USER : FLAG_USER;
        }
        TLGen_Chat chat = getChat(accountId, -dialogId);
        if (chat == null) {
            return 0;
        }
        boolean isPublic = ChatObject.isPublic(chat);
        if (ChatObject.isChannelAndNotMegaGroup(chat)) {
            return isPublic ? FLAG_PUBLIC_CHANNEL : FLAG_PRIVATE_CHANNEL;
        }
        return isPublic ? FLAG_PUBLIC_GROUP : FLAG_PRIVATE_GROUP;
    }

    private static boolean onMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    private static TLGen_User getUser(int accountId, long userId) {
        MessagesController messagesController = MessagesController.getInstance(accountId);
        TLGen_User user = messagesController.getUser(userId);
        if (user != null || onMainThread()) {
            return user;
        }
        try {
            return MessagesStorage.getInstance(accountId).getUserSync(userId);
        } catch (Exception e) {
            return null;
        }
    }

    private static TLGen_Chat getChat(int accountId, long chatId) {
        MessagesController messagesController = MessagesController.getInstance(accountId);
        TLGen_Chat chat = messagesController.getChat(chatId);
        if (chat != null || onMainThread()) {
            return chat;
        }
        try {
            return MessagesStorage.getInstance(accountId).getChatSync(chatId);
        } catch (Exception e) {
            return null;
        }
    }

    /** Moves the old per-chat booleans (keyed by Math.abs(id)) into the "never" set once. */
    private static synchronized void ensureMigrated() {
        SharedPreferences preferences = prefs();
        if (preferences.getBoolean(KEY_MIGRATED, false)) {
            return;
        }
        Set<String> never = new HashSet<>();
        try {
            Set<String> stored = preferences.getStringSet(KEY_NEVER, null);
            if (stored != null) {
                never.addAll(stored);
            }
        } catch (ClassCastException ignored) {
        }
        SharedPreferences.Editor editor = preferences.edit();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            String key = entry.getKey();
            if (key == null || !key.startsWith(LEGACY_PREFIX)) {
                continue;
            }
            if (Boolean.TRUE.equals(entry.getValue())) {
                try {
                    long id = Long.parseLong(key.substring(LEGACY_PREFIX.length()));
                    never.add(String.valueOf(id));
                    never.add(String.valueOf(-id));
                } catch (NumberFormatException ignored) {
                }
            }
            editor.remove(key);
        }
        editor.putStringSet(KEY_NEVER, never).putBoolean(KEY_MIGRATED, true).apply();
        cachedNever = new HashSet<>(never);
    }
}
