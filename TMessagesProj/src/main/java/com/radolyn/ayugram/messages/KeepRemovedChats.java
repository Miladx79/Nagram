package com.radolyn.ayugram.messages;

import org.telegram.tlgen.*;

import android.content.SharedPreferences;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Groups and channels that removed or banned the user stay in the chat list (with their cached and saved deleted
 * messages) instead of being deleted. Based on archive.KeepRemovedChats
 * ; gated by Keep Deleted Chats (+ Save Deleted Messages), and the kept chat
 * is also recorded in the Ayu deleted dialogs table so it comes back when the chat list is reloaded.
 */
public final class KeepRemovedChats {

    private static final String KEY = "ayu_kept_removed_chats";
    private static final Set<BaseFragment> told = Collections.newSetFromMap(new WeakHashMap<>());
    /** In-memory copy per account (the dialog list filters call isKept in loops). */
    private static final Set<String>[] cache = new Set[UserConfig.MAX_ACCOUNT_COUNT];

    private KeepRemovedChats() {
    }

    private static boolean enabled() {
        return DeletedDialogService.isEnabled();
    }

    private static boolean removed(TLGen_Chat chat) {
        return chat != null && !chat.deactivated && chat.migrated_to == null
                && (chat instanceof TLGen_Chat_channelForbidden || chat instanceof TLGen_Chat_chatForbidden || chat.kicked);
    }

    private static synchronized Set<String> kept(int account) {
        if (account < 0 || account >= cache.length) {
            return Collections.emptySet();
        }
        Set<String> set = cache[account];
        if (set == null) {
            Set<String> stored = UserConfig.getInstance(account).getPreferences().getStringSet(KEY, null);
            set = stored == null ? new HashSet<>() : new HashSet<>(stored);
            cache[account] = set;
        }
        return set;
    }

    private static synchronized void store(int account, Set<String> set) {
        cache[account] = set;
        SharedPreferences.Editor editor = UserConfig.getInstance(account).getPreferences().edit();
        editor.putStringSet(KEY, new HashSet<>(set)).apply();
    }

    public static boolean isKept(int account, TLGen_Chat chat) {
        return enabled() && removed(chat) && kept(account).contains(String.valueOf(-chat.id));
    }

    /** The chat removed the user: keep it (returns true) instead of deleting the dialog. */
    public static synchronized boolean keep(int account, TLGen_Chat chat) {
        if (!enabled() || !removed(chat)) {
            return false;
        }
        String id = String.valueOf(-chat.id);
        Set<String> ids = kept(account);
        if (!ids.contains(id)) {
            HashSet<String> next = new HashSet<>(ids);
            next.add(id);
            store(account, next);
            try {
                // also remember it in the deleted dialogs table (restored on the next start if the list drops it)
                DeletedDialogService.onDialogDeleted(account, -chat.id);
            } catch (Throwable ignore) {
            }
        }
        return true;
    }

    /** Same as ChatObject.isNotInChat, except for kept removed chats. */
    public static boolean notInChat(int account, TLGen_Chat chat) {
        return ChatObject.isNotInChat(chat) && !isKept(account, chat);
    }

    /** The user deleted the chat themselves (or left normally): stop keeping it. */
    public static synchronized void forget(int account, long dialogId, int onlyHistory) {
        // also forgets on onlyHistory 3; in Nagram 3 is "removed by the other side" and is kept by DeletedDialogService
        if (dialogId >= 0 || onlyHistory != 0) {
            return;
        }
        String id = String.valueOf(dialogId);
        Set<String> ids = kept(account);
        if (ids.contains(id)) {
            HashSet<String> next = new HashSet<>(ids);
            next.remove(id);
            store(account, next);
        }
    }

    /** The chat came back (rejoined / unbanned): drop the kept mark and the deleted dialog record. */
    public static void onChatUpdated(int account, TLGen_Chat chat) {
        if (chat == null || removed(chat)) {
            return;
        }
        String id = String.valueOf(-chat.id);
        if (kept(account).contains(id)) {
            forget(account, -chat.id, 0);
            DeletedDialogService.deleteDialogRecord(account, -chat.id);
        }
    }

    /** ChatActivity chatInfoCantLoad: a kept chat shows a bulletin once instead of the "can't open" dialog. */
    public static boolean onCantLoad(BaseFragment fragment, TLGen_Chat chat) {
        TLGen_Chat fresh = chat != null ? MessagesController.getInstance(fragment.getCurrentAccount()).getChat(chat.id) : null;
        if (fresh == null) {
            fresh = chat;
        }
        if (!isKept(fragment.getCurrentAccount(), fresh)) {
            return false;
        }
        if (!told.add(fragment)) {
            return true;
        }
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, LocaleController.getString(R.string.KeepRemovedChatsOpened)).show();
        return true;
    }
}
