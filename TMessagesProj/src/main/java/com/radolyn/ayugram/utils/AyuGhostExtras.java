/*
 * Ghost mode extras ported from entinyGram (https://github.com/entinyGram/android, GPL-3.0),
 * itself based on Inugram by teidesu (https://github.com/teidesu/inugram):
 *   src/fork/helpers/security/GhostHelper.kt         (per-chat overrides, local reads, seen mentions,
 *                                                     mark as read, title indicator, presence re-assert)
 *   src/fork/helpers/security/GhostScheduleHelper.kt (send as scheduled guards, keep ahead)
 *   src/fork/helpers/security/StoryGhostAlert.kt     (ask before opening stories)
 * Translated from Kotlin and adapted to AyuGram's ghost controller (AyuGhostConfig / AyuGhostPreferences)
 * in this fork. The original "// entiny:" notes are kept as plain comments.
 */
package com.radolyn.ayugram.utils;

import org.telegram.tlgen.*;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.radolyn.ayugram.AyuGhostConfig;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.TopicsController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLMethod;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Stories.StoriesController;
import org.telegram.ui.Stories.StoryViewer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import xyz.nextalone.nagram.NaConfig;
import xyz.nextalone.nagram.helper.GhostExtrasHelper;

public final class AyuGhostExtras {

    private AyuGhostExtras() {
    }

    public static final int OVERRIDE_DEFAULT = AyuGhostPreferences.OVERRIDE_DEFAULT;
    public static final int OVERRIDE_ALWAYS = AyuGhostPreferences.OVERRIDE_ALWAYS;
    public static final int OVERRIDE_NEVER = AyuGhostPreferences.OVERRIDE_NEVER;

    private static final Set<Long> temporarilyAllowedDialogs = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Map<SimpleTextView, Drawable> ghostTitleDrawables = new WeakHashMap<>();
    private static final HashMap<Integer, Runnable> pendingOffline = new HashMap<>();

    // ------------------------------------------------------------------ what is hidden where

    /** The per-chat popup stores secret chats under their encrypted chat id. */
    public static long overrideKey(long dialogId) {
        return DialogObject.isEncryptedDialog(dialogId) ? DialogObject.getEncryptedChatId(dialogId) : dialogId;
    }

    private static boolean inScope(int account, long dialogId) {
        return dialogId == 0 || GhostExtrasHelper.isInGlobalScope(account, dialogId);
    }

    private static boolean temporarilyAllowed(long dialogId) {
        return dialogId != 0 && temporarilyAllowedDialogs.contains(dialogId);
    }

    /** Read receipts: an Always override applies even with ghost mode off; Never sends them as usual. */
    public static boolean isReadHidden(int account, long dialogId) {
        if (temporarilyAllowed(dialogId)) return false;
        int o = AyuGhostPreferences.getReadOverride(overrideKey(dialogId));
        if (o == OVERRIDE_NEVER) return false;
        if (o == OVERRIDE_ALWAYS) return true;
        return !AyuGhostConfig.forAccount(account).sendReadMessagePackets && inScope(account, dialogId);
    }

    /** Voice / video "played" marks: hidden with read receipts or on their own (entiny: VOICE_READ). */
    public static boolean isVoiceHidden(int account, long dialogId) {
        if (temporarilyAllowed(dialogId)) return false;
        int o = AyuGhostPreferences.getReadOverride(overrideKey(dialogId));
        if (o == OVERRIDE_NEVER) return false;
        if (o == OVERRIDE_ALWAYS) return true;
        AyuGhostConfig.GhostModeSettings ghost = AyuGhostConfig.forAccount(account);
        return (!ghost.sendReadMessagePackets || !ghost.sendVoicePlayed) && inScope(account, dialogId);
    }

    public static boolean isTypingHidden(int account, long dialogId) {
        if (temporarilyAllowed(dialogId)) return false;
        int o = AyuGhostPreferences.getTypingOverride(overrideKey(dialogId));
        if (o == OVERRIDE_NEVER) return false;
        if (o == OVERRIDE_ALWAYS) return true;
        return !AyuGhostConfig.forAccount(account).sendUploadProgress && inScope(account, dialogId);
    }

    /** Story views: a chat whose reads are never hidden sends them too (as before); no per-chat Always. */
    public static boolean isStoryHidden(int account, long dialogId) {
        if (AyuGhostPreferences.getReadOverride(overrideKey(dialogId)) == OVERRIDE_NEVER) return false;
        return !AyuGhostConfig.forAccount(account).sendReadStoryPackets && inScope(account, dialogId);
    }

    /** Channel post views (messages.getMessagesViews increment). */
    public static boolean isPostViewHidden(int account, long dialogId) {
        if (AyuGhostPreferences.getReadOverride(overrideKey(dialogId)) == OVERRIDE_NEVER) return false;
        return !AyuGhostConfig.forAccount(account).sendPostViews && inScope(account, dialogId);
    }

    /**
     * entiny: whether ghost mode covers this chat at all (silent / scheduled sending, the per-chat menu icon).
     * Saved Messages is your own dialog -- there is no one to hide from.
     */
    public static boolean isGhostActiveForDialog(int account, long dialogId) {
        if (dialogId != 0 && dialogId == UserConfig.getInstance(account).getClientUserId()) return false;
        long key = overrideKey(dialogId);
        int read = AyuGhostPreferences.getReadOverride(key);
        int typing = AyuGhostPreferences.getTypingOverride(key);
        int live = GhostExtrasHelper.getLiveOverride(dialogId);
        if (read == OVERRIDE_ALWAYS || typing == OVERRIDE_ALWAYS || live == OVERRIDE_ALWAYS) return true;
        if (!AyuGhostConfig.isGhostModeActive(account) || !inScope(account, dialogId)) return false;
        return !(read == OVERRIDE_NEVER && typing == OVERRIDE_NEVER)
                || (live != OVERRIDE_NEVER && NaConfig.INSTANCE.getGhostLiveAnonymous().Bool());
    }

    /** Per-chat icons follow what is hidden in that chat; account-wide presence stays on the main title icon. */
    public static boolean isHidingActivityForDialog(int account, long dialogId) {
        if (dialogId == 0) return false;
        if (dialogId == UserConfig.getInstance(account).getClientUserId()) return false;
        if (temporarilyAllowed(dialogId)) return false;
        long key = overrideKey(dialogId);
        int read = AyuGhostPreferences.getReadOverride(key);
        int typing = AyuGhostPreferences.getTypingOverride(key);
        if (read == OVERRIDE_ALWAYS || typing == OVERRIDE_ALWAYS) return true;
        boolean isChat = dialogId < 0 && !DialogObject.isEncryptedDialog(dialogId);
        if (isChat && GhostExtrasHelper.shouldHideLive(account, dialogId)) return true;
        if (!inScope(account, dialogId)) return false;
        AyuGhostConfig.GhostModeSettings ghost = AyuGhostConfig.forAccount(account);
        if (read != OVERRIDE_NEVER && (!ghost.sendReadMessagePackets || !ghost.sendVoicePlayed)) return true;
        if (typing != OVERRIDE_NEVER && !ghost.sendUploadProgress) return true;
        if (isChat && read != OVERRIDE_NEVER && !ghost.sendPostViews) {
            TLGen_Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
            if (chat != null && ChatObject.isChannelAndNotMegaGroup(chat)) return true;
        }
        return false;
    }

    /** "Send without sound": Always, or in ghost mode for the chats ghost mode covers. */
    public static boolean shouldSendSilently(int account, long dialogId) {
        int state = AyuGhostConfig.getSendWithoutSoundState(account);
        if (state == AyuGhostConfig.SEND_WITHOUT_SOUND_ALWAYS) return true;
        if (state != AyuGhostConfig.SEND_WITHOUT_SOUND_IN_GHOST_MODE) return false;
        return dialogId != 0 ? isGhostActiveForDialog(account, dialogId) : AyuGhostConfig.isGhostModeActive(account);
    }

    public static void notifyGhostChanged(int account) {
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.mainUserInfoChanged);
        GhostExtrasHelper.notifyGhostChanged();
    }

    // ------------------------------------------------------------------ local reads (mark read locally)

    // entiny: hidden = unread the server still counts at or below localMax, valid while its read max equals serverMax
    private static final class LocalRead {
        final int localMax;
        final int serverMax;
        final int hidden;

        LocalRead(int localMax, int serverMax, int hidden) {
            this.localMax = localMax;
            this.serverMax = serverMax;
            this.hidden = hidden;
        }
    }

    private static String localReadKey(long dialogId, long topicId) {
        return topicId == 0 ? "na_ghost_read_" + dialogId : "na_ghost_read_" + dialogId + "_" + topicId;
    }

    private static LocalRead loadLocalRead(int account, long dialogId, long topicId) {
        String raw = UserConfig.getInstance(account).getPreferences().getString(localReadKey(dialogId, topicId), null);
        if (raw == null) return null;
        String[] parts = raw.split(",");
        if (parts.length != 3) return null;
        try {
            return new LocalRead(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void clearLocalRead(int account, long dialogId, long topicId, int maxId) {
        LocalRead r = loadLocalRead(account, dialogId, topicId);
        if (r == null) return;
        if (maxId < r.localMax) return;
        UserConfig.getInstance(account).getPreferences().edit().remove(localReadKey(dialogId, topicId)).apply();
    }

    private static void storeLocalRead(int account, long dialogId, long topicId, int maxId, int topMessage, int serverReadMax, int unreadBefore, int countDiff) {
        LocalRead prev = loadLocalRead(account, dialogId, topicId);
        if (prev != null && serverReadMax > prev.localMax) prev = null;
        if (prev != null && maxId <= prev.localMax) return;
        int floor = prev != null ? prev.localMax : serverReadMax;
        int cleared = (countDiff == 0 || maxId >= topMessage) ? unreadBefore : Math.min(unreadBefore, countDiff);
        cleared = Math.max(0, Math.min(cleared, Math.max(maxId - floor, 0)));
        int hidden = (prev != null ? prev.hidden : 0) + cleared;
        int serverMax = prev != null && prev.serverMax > 0 ? prev.serverMax : serverReadMax;
        UserConfig.getInstance(account).getPreferences().edit()
                .putString(localReadKey(dialogId, topicId), maxId + "," + serverMax + "," + hidden)
                .apply();
    }

    private static int localUnread(LocalRead r, int topMessage, int readMax, int unread, boolean isChannel) {
        if (topMessage <= r.localMax) return 0;
        int count = readMax == r.serverMax ? unread - r.hidden : unread;
        if (isChannel) count = Math.min(count, topMessage - r.localMax);
        return Math.max(count, 0);
    }

    /** "Mark as read locally" off: opening a chat in ghost mode keeps it unread here too. */
    public static boolean shouldSuppressLocalRead(int account, long dialogId) {
        return !NaConfig.INSTANCE.getGhostMarkReadLocally().Bool() && isReadHidden(account, dialogId);
    }

    /** MessagesController.markDialogAsRead: remember what was read locally while the server still counts it unread. */
    public static void rememberLocalRead(int account, long dialogId, long topicId, int maxId, int countDiff) {
        if (maxId <= 0 || maxId == Integer.MAX_VALUE || DialogObject.isEncryptedDialog(dialogId)) return;
        if (!isReadHidden(account, dialogId)) {
            clearLocalRead(account, dialogId, topicId, maxId);
            return;
        }
        if (!NaConfig.INSTANCE.getGhostMarkReadLocally().Bool()) return;
        MessagesController controller = MessagesController.getInstance(account);
        if (topicId == 0) {
            TLGen_Dialog dialog = controller.dialogs_dict.get(dialogId);
            if (dialog == null) return;
            Integer known = controller.dialogs_read_inbox_max.get(dialogId);
            int knownMax = Math.max(known != null ? known : 0, dialog.read_inbox_max_id);
            storeLocalRead(account, dialogId, 0, maxId, dialog.top_message, knownMax, dialog.unread_count, countDiff);
            dialog.read_inbox_max_id = Math.max(dialog.read_inbox_max_id, maxId);
            return;
        }
        if (topicId < 0 || !ChatObject.isForum(account, dialogId) || ChatObject.isMonoForum(account, dialogId)) return;
        TopicsController topics = controller.getTopicsController();
        TLRPC.TL_forumTopic topic = topics.findTopic(-dialogId, topicId);
        if (topic == null) return;
        storeLocalRead(account, dialogId, topicId, maxId, topic.top_message, topic.read_inbox_max_id, topic.unread_count, countDiff);
        MessagesStorage.getInstance(account).updateRepliesMaxReadId(-dialogId, topicId, maxId, -1, true);
        if (topic.top_message >= 1 && topic.top_message <= maxId) {
            topics.updateMaxReadId(-dialogId, topicId, maxId, 0, 0);
        } else {
            topic.read_inbox_max_id = Math.max(topic.read_inbox_max_id, maxId);
        }
    }

    /** Dialogs from the server: keep the chats read locally in ghost mode read after a sync. */
    public static void preserveDialogRead(int account, TLGen_Dialog dialog) {
        if (dialog == null || dialog.id == 0 || dialog instanceof TLGen_Dialog_dialogFolder || DialogObject.isEncryptedDialog(dialog.id)
                || !NaConfig.INSTANCE.getGhostMarkReadLocally().Bool()) return;
        LocalRead r = loadLocalRead(account, dialog.id, 0);
        if (r == null) return;
        if (dialog.read_inbox_max_id >= r.localMax) return;
        dialog.unread_count = localUnread(r, dialog.top_message, dialog.read_inbox_max_id, dialog.unread_count, DialogObject.isChannel(dialog));
        dialog.read_inbox_max_id = r.localMax;
        if (dialog.unread_count == 0) {
            dialog.unread_mentions_count = 0;
            if (dialog.top_message <= r.localMax) dialog.unread_mark = false;
        } else {
            dialog.unread_mentions_count = Math.min(dialog.unread_mentions_count, dialog.unread_count);
        }
    }

    /** Forum topics from the server, same as preserveDialogRead. */
    public static void preserveTopicRead(int account, long dialogId, TLRPC.TL_forumTopic topic) {
        if (topic == null || !NaConfig.INSTANCE.getGhostMarkReadLocally().Bool()) return;
        LocalRead r = loadLocalRead(account, dialogId, topic.id);
        if (r == null) return;
        if (topic.read_inbox_max_id >= r.localMax) return;
        topic.unread_count = localUnread(r, topic.top_message, topic.read_inbox_max_id, topic.unread_count, true);
        topic.read_inbox_max_id = r.localMax;
        topic.unread_mentions_count = Math.min(topic.unread_mentions_count, topic.unread_count);
    }

    // ------------------------------------------------------------------ hide seen mentions

    private static boolean hideSeenMentions(int account) {
        if (!NaConfig.INSTANCE.getGhostHideSeenMentions().Bool()) return false;
        AyuGhostConfig.GhostModeSettings ghost = AyuGhostConfig.forAccount(account);
        return !ghost.sendReadMessagePackets || ghost.isGhostModeActive();
    }

    public static int effectiveMentions(int account, int unread, int mentions) {
        if (mentions <= 0 || !hideSeenMentions(account)) return mentions;
        return unread <= 0 ? 0 : Math.min(mentions, unread);
    }

    public static int effectiveMentions(int account, TLGen_Dialog dialog) {
        return dialog == null ? 0 : effectiveMentions(account, dialog.unread_count, dialog.unread_mentions_count);
    }

    public static int effectiveMentions(int account, TLRPC.TL_forumTopic topic) {
        return topic == null ? 0 : effectiveMentions(account, topic.unread_count, topic.unread_mentions_count);
    }

    public static void onLocalRead(int account, TLGen_Dialog dialog) {
        if (dialog != null && dialog.unread_mentions_count > 0 && effectiveMentions(account, dialog) == 0) {
            if (isReadHidden(account, dialog.id)) dialog.unread_mentions_count = 0;
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateMentionsCount, dialog.id, 0L, 0);
        }
    }

    public static boolean areMentionsSeen(int account, long dialogId, long topicId) {
        if (!hideSeenMentions(account)) return false;
        MessagesController controller = MessagesController.getInstance(account);
        int unread;
        if (topicId != 0) {
            TLRPC.TL_forumTopic topic = controller.getTopicsController().findTopic(-dialogId, topicId);
            if (topic == null) return false;
            unread = topic.unread_count;
        } else {
            TLGen_Dialog dialog = controller.dialogs_dict.get(dialogId);
            if (dialog == null) return false;
            unread = dialog.unread_count;
        }
        return unread <= 0;
    }

    // ------------------------------------------------------------------ mark the whole chat as read

    public static void markDialogAsRead(int account, long dialogId) {
        markDialogAsRead(account, dialogId, 0);
    }

    public static void markDialogAsRead(int account, long dialogId, int maxId) {
        markDialogAsRead(account, dialogId, maxId, null);
    }

    /**
     * @param done optional, called on the UI thread: true once the server accepted the read, false when no
     *             request could be built or the server returned an error (entinyGram #159).
     */
    public static void markDialogAsRead(int account, long dialogId, int maxId, Utilities.Callback<Boolean> done) {
        if (dialogId == 0 || DialogObject.isEncryptedDialog(dialogId)) {
            if (done != null) AndroidUtilities.runOnUIThread(() -> done.run(false));
            return;
        }
        MessagesController controller = MessagesController.getInstance(account);
        int topMessage;
        if (maxId > 0) {
            topMessage = maxId;
        } else {
            // entiny: right after a send the top message is our own local one (negative id); 0 makes the server read everything
            TLGen_Dialog d = controller.dialogs_dict.get(dialogId);
            topMessage = Math.max(d != null ? d.top_message : 0, 0);
        }
        final int effectiveMaxId = topMessage;

        TLGen_Chat chat = DialogObject.isChatDialog(dialogId) ? controller.getChat(-dialogId) : null;
        TLMethod<?> req;
        if (chat != null && ChatObject.isChannel(chat)) {
            TLGen_InputChannel inputChannel = controller.getInputChannel(-dialogId);
            if (inputChannel == null) {
                if (done != null) AndroidUtilities.runOnUIThread(() -> done.run(false));
                return;
            }
            TLMethod_channels_readHistory r = new TLMethod_channels_readHistory();
            r.channel = inputChannel;
            r.max_id = effectiveMaxId;
            req = r;
        } else {
            TLGen_InputPeer inputPeer = controller.getInputPeer(dialogId);
            if (inputPeer == null || inputPeer instanceof TLGen_InputPeer_inputPeerEmpty) {
                if (done != null) AndroidUtilities.runOnUIThread(() -> done.run(false));
                return;
            }
            TLMethod_messages_readHistory r = new TLMethod_messages_readHistory();
            r.peer = inputPeer;
            r.max_id = effectiveMaxId;
            req = r;
        }

        AyuState.allowRead(req);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (done != null) {
                final boolean ok = error == null;
                AndroidUtilities.runOnUIThread(() -> done.run(ok));
            }
            if (error != null) return;
            if (response instanceof TLGen_messages_AffectedMessages) {
                TLGen_messages_AffectedMessages res = (TLGen_messages_AffectedMessages) response;
                controller.processNewDifferenceParams(-1, res.pts, -1, res.pts_count);
            }
            AndroidUtilities.runOnUIThread(() -> {
                temporarilyAllowedDialogs.add(dialogId);
                try {
                    if (effectiveMaxId == 0) clearLocalRead(account, dialogId, 0, Integer.MAX_VALUE);
                    TLGen_Dialog d = controller.dialogs_dict.get(dialogId);
                    int localMaxId = effectiveMaxId > 0 ? effectiveMaxId : (d != null && d.top_message > 0 ? d.top_message : 1);
                    controller.markDialogAsRead(dialogId, localMaxId, 0, 0, false, 0, 0, true, 0);
                } finally {
                    temporarilyAllowedDialogs.remove(dialogId);
                }
            });
        });
    }

    // ------------------------------------------------------------------ manual read feedback (Ghost mode > "Read feedback")

    /** True when manual "Read message" / "Mark as read" should wait for the server and report the result. */
    public static boolean readFeedbackEnabled() {
        return xyz.nextalone.nagram.NaConfig.INSTANCE.getGhostReadFeedback().Bool();
    }

    /**
     * Success: a small haptic tick (plus {@code successText} as a bulletin when given).
     * Failure: "Could not send the read receipt" (bulletin on the fragment, or a toast when it is gone).
     */
    public static void showReadFeedback(BaseFragment fragment, boolean ok, String successText) {
        if (ok) {
            org.telegram.messenger.BotWebViewVibrationEffect.IMPACT_MEDIUM.vibrate();
            if (successText != null && fragment != null && fragment.getParentActivity() != null && !fragment.isFinished) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, successText).show();
            }
            return;
        }
        String text = LocaleController.getString(R.string.GhostReadFailed);
        if (fragment != null && fragment.getParentActivity() != null && !fragment.isFinished) {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, text).show();
        } else {
            try {
                android.widget.Toast.makeText(org.telegram.messenger.ApplicationLoader.applicationContext, text, android.widget.Toast.LENGTH_SHORT).show();
            } catch (Exception ignore) {
            }
        }
    }

    // ------------------------------------------------------------------ per-chat overrides dialog

    public static String overrideLabel(int state) {
        return LocaleController.getString(state == OVERRIDE_ALWAYS ? R.string.GhostOverrideAlways
                : state == OVERRIDE_NEVER ? R.string.GhostOverrideNever : R.string.GhostOverrideDefault);
    }

    /** Live overrides make sense for groups and channels only. */
    public static boolean canOverrideLive(long dialogId) {
        return dialogId < 0 && !DialogObject.isEncryptedDialog(dialogId);
    }

    public static String overrideSummary(long dialogId) {
        long key = overrideKey(dialogId);
        String s = LocaleController.formatString(R.string.GhostOverrideRead, overrideLabel(AyuGhostPreferences.getReadOverride(key)))
                + ", " + LocaleController.formatString(R.string.GhostOverrideTyping, overrideLabel(AyuGhostPreferences.getTypingOverride(key)));
        if (canOverrideLive(dialogId)) {
            s += ", " + LocaleController.formatString(R.string.GhostOverrideLive, overrideLabel(GhostExtrasHelper.getLiveOverride(dialogId)));
        }
        return s;
    }

    private static final int ROW_READ = 0;
    private static final int ROW_TYPING = 1;
    private static final int ROW_LIVE = 2;
    private static final int ROW_MARK_READ = 3;

    /** entiny: chat/profile menu entry -- per-chat read, typing and live overrides plus mark-as-read when reads are hidden. */
    public static void showChatOverridesDialog(BaseFragment fragment, int account, long dialogId, Runnable onChanged) {
        if (fragment == null || dialogId == 0) return;
        Context context = fragment.getParentActivity();
        if (context == null) return;
        long key = overrideKey(dialogId);
        ArrayList<CharSequence> rows = new ArrayList<>();
        ArrayList<Integer> ids = new ArrayList<>();
        rows.add(LocaleController.formatString(R.string.GhostOverrideRead, overrideLabel(AyuGhostPreferences.getReadOverride(key))));
        ids.add(ROW_READ);
        rows.add(LocaleController.formatString(R.string.GhostOverrideTyping, overrideLabel(AyuGhostPreferences.getTypingOverride(key))));
        ids.add(ROW_TYPING);
        if (canOverrideLive(dialogId)) {
            rows.add(LocaleController.formatString(R.string.GhostOverrideLive, overrideLabel(GhostExtrasHelper.getLiveOverride(dialogId))));
            ids.add(ROW_LIVE);
        }
        if (!DialogObject.isEncryptedDialog(dialogId) && isReadHidden(account, dialogId)) {
            rows.add(LocaleController.getString(R.string.GhostMarkChatAsRead));
            ids.add(ROW_MARK_READ);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.GhostMode));
        builder.setItems(rows.toArray(new CharSequence[0]), (dialog, which) -> {
            int row = ids.get(which);
            if (row == ROW_MARK_READ) {
                if (readFeedbackEnabled()) {
                    markDialogAsRead(account, dialogId, 0, readOk -> showReadFeedback(fragment, readOk, LocaleController.getString(R.string.GhostMarkChatAsReadDone)));
                } else {
                    markDialogAsRead(account, dialogId);
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, LocaleController.getString(R.string.GhostMarkChatAsReadDone)).show();
                }
            } else {
                pickOverrideState(fragment, account, dialogId, row, onChanged);
            }
        });
        fragment.showDialog(builder.create());
    }

    private static void pickOverrideState(BaseFragment fragment, int account, long dialogId, int row, Runnable onChanged) {
        Context context = fragment.getParentActivity();
        if (context == null) return;
        Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        long key = overrideKey(dialogId);
        final int[] states = {OVERRIDE_DEFAULT, OVERRIDE_ALWAYS, OVERRIDE_NEVER};
        int current = row == ROW_READ ? AyuGhostPreferences.getReadOverride(key)
                : row == ROW_TYPING ? AyuGhostPreferences.getTypingOverride(key)
                : GhostExtrasHelper.getLiveOverride(dialogId);
        int title = row == ROW_READ ? R.string.GhostOverrideReadTitle : row == ROW_TYPING ? R.string.GhostOverrideTypingTitle : R.string.GhostLiveAnonymous;
        int info = row == ROW_READ ? R.string.GhostOverrideReadInfo : row == ROW_TYPING ? R.string.GhostOverrideTypingInfo : R.string.GhostOverrideLiveInfo;

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(LocaleController.getString(title));
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(LinearLayout.VERTICAL);
        TextView subtitle = new TextView(context);
        subtitle.setText(LocaleController.getString(info));
        subtitle.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        subtitle.setPadding(AndroidUtilities.dp(24), 0, AndroidUtilities.dp(24), AndroidUtilities.dp(8));
        linearLayout.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        builder.setView(linearLayout);
        for (int i = 0; i < states.length; i++) {
            final int state = states[i];
            RadioColorCell cell = new RadioColorCell(context, resourcesProvider);
            cell.setPadding(AndroidUtilities.dp(4), 0, AndroidUtilities.dp(4), 0);
            cell.setCheckColor(Theme.getColor(Theme.key_radioBackground, resourcesProvider), Theme.getColor(Theme.key_dialogRadioBackgroundChecked, resourcesProvider));
            cell.setTextAndValue(overrideLabel(state), state == current);
            cell.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), 2));
            linearLayout.addView(cell);
            cell.setOnClickListener(v -> {
                if (row == ROW_READ) {
                    AyuGhostPreferences.setReadOverride(key, state);
                } else if (row == ROW_TYPING) {
                    AyuGhostPreferences.setTypingOverride(key, state);
                } else {
                    GhostExtrasHelper.setLiveOverride(dialogId, state);
                }
                AyuState.setAllowReadPacket(false, -1);
                notifyGhostChanged(account);
                if (onChanged != null) onChanged.run();
                builder.getDismissRunnable().run();
            });
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    // ------------------------------------------------------------------ chat header indicator

    /**
     * entiny: the ghost before the chat name in the header. It never replaces another left icon
     * (the secret chat lock), and removes only the icon it set itself.
     */
    public static void applyChatTitleGhost(ChatActivity parentFragment, SimpleTextView titleTextView) {
        if (titleTextView == null) return;
        Drawable current = titleTextView.getLeftDrawable();
        Drawable owned = ghostTitleDrawables.get(titleTextView);
        if (current != null && current != owned) return;
        long dialogId = parentFragment != null ? parentFragment.getDialogId() : 0;
        int account = parentFragment != null ? parentFragment.getCurrentAccount() : UserConfig.selectedAccount;
        if (dialogId != 0 && NaConfig.INSTANCE.getGhostChatHeaderIcon().Bool() && isHidingActivityForDialog(account, dialogId)) {
            Drawable ghost = ContextCompat.getDrawable(titleTextView.getContext(), R.drawable.na_ghost_filled);
            if (ghost != null) {
                ghost = ghost.mutate();
                ghost.setBounds(0, 0, AndroidUtilities.dp(15f), AndroidUtilities.dp(15f));
                int color = Theme.getColor(Theme.key_actionBarDefaultSubtitle, parentFragment != null ? parentFragment.getResourceProvider() : null);
                ghost.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
                ghostTitleDrawables.put(titleTextView, ghost);
            } else {
                ghostTitleDrawables.remove(titleTextView);
            }
            titleTextView.setLeftDrawable(ghost);
        } else if (owned != null) {
            ghostTitleDrawables.remove(titleTextView);
            titleTextView.setLeftDrawable((Drawable) null);
        }
    }

    // ------------------------------------------------------------------ ask before opening stories

    private static boolean storyAlertBypass;

    /** entiny: only asks while ghost mode is on, for a story view it would still send. */
    public static boolean interceptStoryOpen(StoryViewer viewer, int account, Context context, TL_stories.StoryItem storyItem,
                                             ArrayList<Long> peerIds, int position, StoriesController.StoriesList storiesList,
                                             TLGen_PeerStories userStories, StoryViewer.PlaceProvider placeProvider, boolean reversed) {
        if (storyAlertBypass || context == null || !NaConfig.INSTANCE.getGhostStoryAlert().Bool() || !AyuGhostConfig.isGhostModeActive(account)) {
            return false;
        }
        if (peerIds == null || position < 0 || position >= peerIds.size()) return false;
        Long boxed = peerIds.get(position);
        if (boxed == null) return false;
        long dialogId = boxed;
        if (dialogId == UserConfig.getInstance(account).getClientUserId()) return false;
        if (!inScope(account, dialogId) || isStoryHidden(account, dialogId)) return false;
        // a chat whose reads are never hidden sends story views on purpose: hiding them globally would not help here
        if (AyuGhostPreferences.getReadOverride(overrideKey(dialogId)) == OVERRIDE_NEVER) return false;
        StoriesController storiesController = MessagesController.getInstance(account).getStoriesController();
        if (storiesController == null || !storiesController.hasUnreadStories(dialogId)) return false;

        Runnable reopen = () -> {
            storyAlertBypass = true;
            try {
                viewer.open(account, context, storyItem, peerIds, position, storiesList, userStories, placeProvider, reversed);
            } finally {
                storyAlertBypass = false;
            }
        };
        new AlertDialog.Builder(context)
                .setTitle(LocaleController.getString(R.string.StoryGhostAlertTitle))
                .setMessage(LocaleController.getString(R.string.StoryGhostAlertMessage))
                .setPositiveButton(LocaleController.getString(R.string.StoryGhostAlertEnable), (d, w) -> {
                    AyuGhostConfig.GhostModeSettings ghost = AyuGhostConfig.forAccount(account);
                    ghost.sendReadStoryPackets = false;
                    ghost.save();
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.mainUserInfoChanged);
                    reopen.run();
                })
                .setNeutralButton(LocaleController.getString(R.string.StoryGhostAlertWatch), (d, w) -> reopen.run())
                .setNegativeButton(LocaleController.getString(R.string.StoryGhostAlertNever), (d, w) -> {
                    NaConfig.INSTANCE.getGhostStoryAlert().setConfigBool(false);
                    reopen.run();
                })
                .show();
        return true;
    }

    // ------------------------------------------------------------------ send as scheduled

    // entiny: the server sends nothing scheduled closer than this
    private static final int SCHEDULE_MIN = 10;
    private static final int SCHEDULE_AHEAD = 12;

    private static boolean scheduleSuits(int account, long peer) {
        if (peer == 0 || DialogObject.isEncryptedDialog(peer)) return false;
        if (!AyuGhostConfig.isUseScheduledMessages(account)) return false;
        if (!isGhostActiveForDialog(account, peer)) return false;
        // entiny: the server refuses scheduled messages to bots
        if (peer > 0) {
            TLGen_User user = MessagesController.getInstance(account).getUser(peer);
            if (user != null && user.bot) return false;
        }
        return true;
    }

    /** Whether a plain send may go out as a scheduled one ("Schedule Messages"). */
    public static boolean canAutoSchedule(int account, SendMessagesHelper.SendMessageParams p) {
        if (p == null || p.scheduleDate != 0 || p.retryMessageObject != null || p.scheduleRepeatPeriod != 0) return false;
        if (p.quick_reply_shortcut != null || p.quick_reply_shortcut_id != 0 || p.replyToStoryItem != null || p.sendingStory != null) return false;
        if (p.payStars != 0 || p.stars != 0 || p.monoForumPeer != 0 || p.ephemeralReceiverBotId != 0) return false;
        if (p.invoice != null || p.game != null || p.dice_stake != 0) return false;
        return scheduleSuits(account, p.peer);
    }

    /** Whether a forward may go out as a scheduled one. */
    public static boolean canAutoScheduleForward(int account, long peer, int scheduleRepeatPeriod, long payStars, long monoForumPeerId, Object suggestionParams) {
        if (scheduleRepeatPeriod != 0 || payStars != 0 || monoForumPeerId != 0 || suggestionParams != null) return false;
        return scheduleSuits(account, peer);
    }

    /** entiny: a message waits for its media upload or a retry, so its time can pass; move it ahead again. */
    public static void keepScheduledAhead(int account, TLObject request, boolean scheduled) {
        if (!scheduled || request == null || !AyuGhostConfig.isUseScheduledMessages(account)) return;
        TLGen_InputPeer inputPeer;
        if (request instanceof TLRPC.TL_messages_sendMessage) {
            inputPeer = ((TLRPC.TL_messages_sendMessage) request).peer;
        } else if (request instanceof TLRPC.TL_messages_sendMedia) {
            inputPeer = ((TLRPC.TL_messages_sendMedia) request).peer;
        } else if (request instanceof TLMethod_messages_sendMultiMedia) {
            inputPeer = ((TLMethod_messages_sendMultiMedia) request).peer;
        } else if (request instanceof TLMethod_messages_forwardMessages) {
            inputPeer = ((TLMethod_messages_forwardMessages) request).to_peer;
        } else if (request instanceof TLMethod_messages_sendInlineBotResult) {
            inputPeer = ((TLMethod_messages_sendInlineBotResult) request).peer;
        } else {
            return;
        }
        long peer = inputPeer != null ? DialogObject.getPeerDialogId(inputPeer) : 0;
        if (peer == 0 || !isGhostActiveForDialog(account, peer)) return;
        int now = ConnectionsManager.getInstance(account).getCurrentTime();
        int min = now + SCHEDULE_MIN;
        int ahead = now + SCHEDULE_AHEAD;
        if (request instanceof TLRPC.TL_messages_sendMessage) {
            TLRPC.TL_messages_sendMessage r = (TLRPC.TL_messages_sendMessage) request;
            if (r.schedule_date != 0 && r.schedule_date < min) r.schedule_date = ahead;
        } else if (request instanceof TLRPC.TL_messages_sendMedia) {
            TLRPC.TL_messages_sendMedia r = (TLRPC.TL_messages_sendMedia) request;
            if (r.schedule_date != 0 && r.schedule_date < min) r.schedule_date = ahead;
        } else if (request instanceof TLMethod_messages_sendMultiMedia) {
            TLMethod_messages_sendMultiMedia r = (TLMethod_messages_sendMultiMedia) request;
            if (r.schedule_date != 0 && r.schedule_date < min) r.schedule_date = ahead;
        } else if (request instanceof TLMethod_messages_forwardMessages) {
            TLMethod_messages_forwardMessages r = (TLMethod_messages_forwardMessages) request;
            if (r.schedule_date != 0 && r.schedule_date < min) r.schedule_date = ahead;
        } else {
            TLMethod_messages_sendInlineBotResult r = (TLMethod_messages_sendInlineBotResult) request;
            if (r.schedule_date != 0 && r.schedule_date < min) r.schedule_date = ahead;
        }
    }

    // ------------------------------------------------------------------ presence

    private static final long OFFLINE_REASSERT_DELAY_MS = 2500L;

    private static boolean presenceHidden(int account) {
        AyuGhostConfig.GhostModeSettings ghost = AyuGhostConfig.forAccount(account);
        return !ghost.sendOnlinePackets || ghost.sendOfflinePacketAfterOnline;
    }

    /** entiny: re-assert offline on reconnect, since the connection itself can make the account look online. */
    public static void syncPresence(int account) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT || !UserConfig.getInstance(account).isClientActivated()) return;
        if (!presenceHidden(account)) return;
        AyuGhostUtils.performStatusRequest(account, true);
    }

    /** entiny: an already pending offline is never pushed back, so a burst of actions cannot keep the account online. */
    public static void scheduleOffline(int account) {
        synchronized (pendingOffline) {
            if (pendingOffline.containsKey(account)) return;
            Runnable task = () -> {
                synchronized (pendingOffline) {
                    pendingOffline.remove(account);
                }
                if (UserConfig.getInstance(account).isClientActivated() && presenceHidden(account)) {
                    AyuGhostUtils.performStatusRequest(account, true);
                }
            };
            pendingOffline.put(account, task);
            Utilities.stageQueue.postRunnable(task, OFFLINE_REASSERT_DELAY_MS);
        }
    }

    /** Requests after which the server shows the account online for a while. */
    public static boolean isActivityRequest(TLObject request) {
        return request instanceof TLRPC.TL_messages_sendMessage
                || request instanceof TLRPC.TL_messages_sendMedia
                || request instanceof TLMethod_messages_sendMultiMedia
                || request instanceof TLMethod_messages_sendInlineBotResult
                || request instanceof TLMethod_messages_sendReaction
                || request instanceof TLMethod_messages_sendPaidReaction
                || request instanceof TLMethod_messages_forwardMessages
                || request instanceof TLMethod_messages_sendVote
                || request instanceof TLMethod_messages_sendQuickReplyMessages
                || request instanceof TLMethod_messages_sendScreenshotNotification
                || request instanceof TLMethod_messages_sendEncrypted
                || request instanceof TLMethod_messages_sendEncryptedFile
                || request instanceof TLMethod_messages_sendEncryptedService
                || request instanceof TLMethod_messages_readHistory
                || request instanceof TLMethod_channels_readHistory
                || request instanceof TLMethod_messages_readDiscussion
                || request instanceof TLMethod_messages_readEncryptedHistory
                || request instanceof TLMethod_messages_updatePinnedMessage
                || request instanceof TLMethod_messages_createChat
                || request instanceof TLMethod_channels_createChannel
                || request instanceof org.telegram.tlgen.TLMethod_phone_requestCall
                || request instanceof org.telegram.tlgen.TLMethod_phone_acceptCall
                || request instanceof org.telegram.tlgen.TLMethod_phone_confirmCall
                || request instanceof org.telegram.tlgen.TLMethod_phone_createGroupCall
                || request instanceof org.telegram.tlgen.TLMethod_phone_createConferenceCall
                || request instanceof org.telegram.tlgen.TLMethod_phone_joinGroupCall
                || request instanceof org.telegram.tlgen.TLMethod_phone_joinGroupCallPresentation
                || request instanceof org.telegram.tlgen.TLMethod_phone_sendGroupCallMessage
                || request instanceof TLMethod_stories_sendStory
                || request instanceof TLMethod_stories_sendReaction
                || request instanceof TLMethod_stories_readStories;
    }
}
