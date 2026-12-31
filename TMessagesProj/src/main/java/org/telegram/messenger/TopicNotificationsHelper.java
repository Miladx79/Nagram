package org.telegram.messenger;

import org.telegram.tlgen.*;

import android.util.SparseArray;

import androidx.collection.LongSparseArray;

import org.json.JSONObject;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.support.LongSparseIntArray;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;

import xyz.nextalone.nagram.NaConfig;

/**
 * Per-topic notifications in forum groups.
 * Java rewrite of firestarter1996/xf-topic-notifications 1.0.6 (MIT, Nagram XF plugin):
 * in a forum group, reading or sending in one topic clears that topic only. Other topics keep their
 * notifications and unread counts, and new messages in other topics still notify while one topic is open.
 * Private chats, normal groups and channels are never touched. Every hook is a no-op while the option is off.
 * <p>
 * How stock handles reads in a forum group:
 * the server reports "read up to message N" for the whole group (updateReadChannelInbox), and
 * NotificationsController.processReadMessages drops every pending notification of that group with id <= N,
 * whatever topic it is in; MessagesController.markDialogAsRead then calls processDialogsUpdateRead with a
 * count of 0, which wipes the whole group's notification set. Sending a message in a topic moves that group
 * wide read mark to the new message, so every other topic's notifications vanish too.
 * <p>
 * For forum groups only this:
 * 1. stops those two group wide wipes (the calls go through with the forum entries taken out);
 * 2. remembers how far each TOPIC has been read (local reads, reads from other devices, messages you send);
 * 3. removes only the notifications whose own topic has been read, then refreshes the shade silently.
 * When the app reloads its pending notifications from the database, a copy of each forum group's pending
 * notifications from just before the reload is kept and the ones whose topic was not read are put back.
 * In a group that shows topics as tabs, a group wide read mark makes MessagesStorage mark EVERY topic read
 * (updateTopicsWithReadFromAllInternal); that step is skipped unless the group was just read from its All tab.
 * The server does the same after a send, so a read mark per topic is kept in tn_reads.json and put back over
 * whatever the server or the database reports, with the matching unread count. A mark only moves when you
 * open that topic, read it on another device, send into it, or read the All tab.
 * Muting or clearing a whole group (removeNotificationsForDialog) still clears everything, like stock.
 */
public class TopicNotificationsHelper {

    private static final String TAG = "TopicNotif";
    private static final long ALL_TAB_WINDOW_MS = 15_000;
    private static final long PRUNE_DELAY_MS = 350;

    private static final Object lock = new Object();
    // "account|dialog|topic" -> highest read message id
    private static final HashMap<String, Integer> readMax = new HashMap<>();
    // "account|dialog" -> read mark from an All tab read
    private static final HashMap<String, Integer> floors = new HashMap<>();
    // "account|dialog" waiting for a prune pass
    private static final HashSet<String> pending = new HashSet<>();
    // "account|dialog" inside a stock "clear all" call
    private static final HashSet<String> clearing = new HashSet<>();
    // account -> forum notifications from just before a reload
    private static final SparseArray<ArrayList<MessageObject>> snapshots = new SparseArray<>();
    // "account|dialog" -> time of a read from the All tab
    private static final HashMap<String, Long> allTabRead = new HashMap<>();
    // bumps on every setOpenedDialogId call
    private static int openGen = 0;
    private static boolean readsLoaded = false;
    private static File readsFile;

    public static boolean isEnabled() {
        return NaConfig.INSTANCE.getTopicNotifications().Bool();
    }

    private static void log(String msg) {
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d(TAG + ": " + msg);
        }
    }

    private static String key(int account, long dialogId) {
        return account + "|" + dialogId;
    }

    private static String key(int account, long dialogId, long topicId) {
        return account + "|" + dialogId + "|" + topicId;
    }

    /** True only for real forum supergroups (not mono forums, not bot forums). */
    static boolean isForum(int account, long dialogId) {
        try {
            if (dialogId >= 0) {
                return false;
            }
            MessagesController mc = MessagesController.getInstance(account);
            return mc.isForum(dialogId) && !mc.isMonoForum(dialogId);
        } catch (Exception e) {
            return false;
        }
    }

    /** A normal forum group (tabs or list), not a direct messages or bot forum. */
    private static boolean isTabsForum(int account, long dialogId) {
        try {
            if (dialogId >= 0) {
                return false;
            }
            TLGen_Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
            if (chat == null) {
                return false;
            }
            return chat.forum && !chat.monoforum;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- topic read bookkeeping ----------

    private static void loadReads() {
        synchronized (lock) {
            if (readsLoaded) {
                return;
            }
            readsLoaded = true;
        }
        try {
            readsFile = new File(ApplicationLoader.applicationContext.getFilesDir(), "tn_reads.json");
            if (readsFile.exists()) {
                byte[] bytes;
                try (FileInputStream in = new FileInputStream(readsFile)) {
                    bytes = new byte[(int) readsFile.length()];
                    int off = 0;
                    while (off < bytes.length) {
                        int r = in.read(bytes, off, bytes.length - off);
                        if (r < 0) break;
                        off += r;
                    }
                }
                JSONObject data = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                JSONObject topics = data.optJSONObject("topics");
                JSONObject fl = data.optJSONObject("floors");
                synchronized (lock) {
                    if (topics != null) {
                        for (Iterator<String> it = topics.keys(); it.hasNext(); ) {
                            String k = it.next();
                            readMax.put(k, topics.getInt(k));
                        }
                    }
                    if (fl != null) {
                        for (Iterator<String> it = fl.keys(); it.hasNext(); ) {
                            String k = it.next();
                            floors.put(k, fl.getInt(k));
                        }
                    }
                }
            }
            log("read marks loaded: " + readMax.size() + " topics");
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void saveReads() {
        try {
            JSONObject data = new JSONObject();
            JSONObject topics = new JSONObject();
            JSONObject fl = new JSONObject();
            synchronized (lock) {
                for (HashMap.Entry<String, Integer> e : readMax.entrySet()) {
                    topics.put(e.getKey(), e.getValue());
                }
                for (HashMap.Entry<String, Integer> e : floors.entrySet()) {
                    fl.put(e.getKey(), e.getValue());
                }
            }
            data.put("topics", topics);
            data.put("floors", fl);
            if (readsFile != null) {
                File tmp = new File(readsFile.getPath() + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(data.toString().getBytes(StandardCharsets.UTF_8));
                }
                if (!tmp.renameTo(readsFile)) {
                    readsFile.delete();
                    tmp.renameTo(readsFile);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void markTopicRead(int account, long dialogId, long topicId, int maxId) {
        if (maxId <= 0) {
            return;
        }
        loadReads();
        String k = key(account, dialogId, topicId);
        boolean changed = false;
        synchronized (lock) {
            Integer old = readMax.get(k);
            if (old == null || old < maxId) {
                readMax.put(k, maxId);
                changed = true;
            }
            if (readMax.size() > 5000) { // keep memory small
                readMax.clear();
                readMax.put(k, maxId);
            }
        }
        if (changed) {
            saveReads();
        }
    }

    /** The read mark for a topic, or null if it has never been seen. */
    private static Integer mark(int account, long dialogId, long topicId) {
        loadReads();
        synchronized (lock) {
            Integer m = readMax.get(key(account, dialogId, topicId));
            Integer f = floors.get(key(account, dialogId));
            if (m == null && f == null) {
                return null;
            }
            return Math.max(m == null ? 0 : m, f == null ? 0 : f);
        }
    }

    // Only reads that name this topic count: a read inside the topic here, a topic read reported by the
    // server (other devices), or a send into it. The app's own topic objects are not used: after a group
    // wide read mark the app raises every topic's read mark locally.
    private static int topicReadMax(int account, long dialogId, long topicId) {
        Integer m = mark(account, dialogId, topicId);
        return m == null ? 0 : m;
    }

    // ---------- MessagesController / SendMessagesHelper / updates ----------

    public static void onMarkDialogAsRead(int account, long dialogId, int maxId, long threadId) {
        if (!isEnabled() || !isForum(account, dialogId)) {
            return;
        }
        try {
            log("markDialogAsRead " + dialogId + " max=" + maxId + " topic=" + threadId);
            if (threadId == 0) {
                synchronized (lock) {
                    allTabRead.put(key(account, dialogId), System.currentTimeMillis());
                }
            }
            if (threadId != 0) {
                // Reading inside one topic: stock never clears notifications here and relies on the
                // group wide server echo instead. Clear this topic.
                markTopicRead(account, dialogId, threadId, maxId);
            } else if (0 < maxId && maxId < Integer.MAX_VALUE) {
                // A read with no topic (bot button, flat view): count it only for the topic of the read message.
                schedule(account, dialogId, maxId, null);
                return;
            }
            schedule(account, dialogId, null, null);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Sending into a topic counts as reading that topic, like stock. */
    public static void onSendMessage(int account, long dialogId, MessageObject replyToTopMsg) {
        if (!isEnabled() || !isForum(account, dialogId)) {
            return;
        }
        try {
            long topicId = replyToTopMsg != null ? replyToTopMsg.getId() : 1; // 1 = General
            log("send " + dialogId + " topic=" + topicId);
            schedule(account, dialogId, null, topicId);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Topic reads reported by the server (other devices, or the server echo of ours). */
    public static void onReadChannelDiscussionInbox(int account, long dialogId, long topicId, int readMaxId) {
        if (!isEnabled() || !isForum(account, dialogId)) {
            return;
        }
        log("server topic read " + dialogId + " topic=" + topicId + " max=" + readMaxId);
        markTopicRead(account, dialogId, topicId, readMaxId);
        schedule(account, dialogId, null, null);
    }

    // ---------- NotificationsController ----------

    public static void onOpenedDialog(int account, long dialogId) {
        if (!isEnabled()) {
            return;
        }
        synchronized (lock) {
            openGen++;
        }
        if (dialogId < 0) {
            AndroidUtilities.runOnUIThread(() -> reconcile(account, dialogId));
        }
    }

    /** processReadMessages: forum entries of the inbox are taken out and pruned per topic instead. */
    public static LongSparseIntArray filterReadInbox(int account, LongSparseIntArray inbox) {
        if (!isEnabled() || inbox == null) {
            return inbox;
        }
        LongSparseIntArray kept = new LongSparseIntArray();
        boolean changed = false;
        for (int i = 0; i < inbox.size(); i++) {
            long did = inbox.keyAt(i);
            if (isForum(account, did)) {
                changed = true;
                schedule(account, did, null, null);
            } else {
                kept.put(did, inbox.valueAt(i));
            }
        }
        if (changed) {
            return kept.size() > 0 ? kept : null;
        }
        return inbox;
    }

    /** processReadMessages: a group wide "read up to N" is neutralised (returns 0), the prune pass does it per topic. */
    public static long filterReadDialog(int account, long dialogId, int maxId) {
        if (!isEnabled()) {
            return dialogId;
        }
        if (dialogId != 0 && maxId != Integer.MAX_VALUE && isForum(account, dialogId)) {
            log("processReadMessages dialog=" + dialogId + " max=" + maxId + " neutralised");
            schedule(account, dialogId, null, null);
            return 0;
        }
        return dialogId;
    }

    /** processDialogsUpdateRead: a count of 0 for a forum would wipe every topic; let the prune pass decide. */
    public static LongSparseIntArray filterDialogsUpdateRead(int account, LongSparseIntArray arr) {
        if (!isEnabled() || arr == null) {
            return arr;
        }
        LongSparseIntArray kept = new LongSparseIntArray();
        boolean changed = false;
        for (int i = 0; i < arr.size(); i++) {
            long did = arr.keyAt(i);
            int value = arr.valueAt(i);
            boolean isClearing;
            synchronized (lock) {
                isClearing = clearing.contains(key(account, did));
            }
            if (value <= 0 && !isClearing && isForum(account, did)) {
                changed = true;
                schedule(account, did, null, null);
            } else {
                kept.put(did, value);
            }
        }
        return changed ? kept : arr;
    }

    public static void beginClearDialog(int account, long dialogId) {
        synchronized (lock) {
            clearing.add(key(account, dialogId));
        }
    }

    public static void endClearDialog(int account, long dialogId) {
        synchronized (lock) {
            clearing.remove(key(account, dialogId));
        }
    }

    /**
     * processNewMessages: stock drops every new message of a group while any chat of it is open on screen.
     * Returns the messages of OTHER topics of the open forum group (they get processed once more with the
     * open group hidden), or null when there are none. {@code keep} receives the rest.
     */
    public static ArrayList<MessageObject> splitOtherTopics(int account, ArrayList<MessageObject> msgs, long opened, long openedTopic, ArrayList<MessageObject> keep) {
        if (!isEnabled() || msgs == null || msgs.isEmpty() || opened == 0 || openedTopic == 0 || !isForum(account, opened)) {
            return null;
        }
        ArrayList<MessageObject> others = new ArrayList<>();
        for (MessageObject m : msgs) {
            try {
                if (m != null && m.getDialogId() == opened && m.getTopicId() != openedTopic) {
                    others.add(m);
                    continue;
                }
            } catch (Exception ignore) {
            }
            keep.add(m);
        }
        if (others.isEmpty()) {
            return null;
        }
        log("other topics notify while in " + opened + " topic " + openedTopic);
        return others;
    }

    public static int getOpenGen() {
        synchronized (lock) {
            return openGen;
        }
    }

    /** processLoadedUnreadMessages, before: runs before the reload is queued, so this snapshot runs before it too. */
    public static void beforeReload(NotificationsController nc) {
        if (!isEnabled()) {
            return;
        }
        int account = nc.currentAccount;
        NotificationsController.notificationsQueue.postRunnable(() -> {
            try {
                ArrayList<MessageObject> keep = new ArrayList<>();
                for (MessageObject m : nc.pushMessages) {
                    if (m == null || m.messageOwner.from_scheduled || m.isStoryReactionPush || m.isStoryPush) {
                        continue;
                    }
                    if (isForum(account, m.getDialogId())) {
                        keep.add(m);
                    }
                }
                synchronized (lock) {
                    snapshots.put(account, keep);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    /** processLoadedUnreadMessages, after: queued after the reload itself, so it sees the rebuilt list. */
    public static void afterReload(NotificationsController nc, LongSparseArray<Integer> dialogs, ArrayList<MessageObject> push) {
        if (!isEnabled()) {
            return;
        }
        int account = nc.currentAccount;
        NotificationsController.notificationsQueue.postRunnable(() -> {
            try {
                restoreAfterReload(nc);
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
        // The reload rebuilt the pending list from the database; prune every forum group in it.
        try {
            HashSet<Long> seen = new HashSet<>();
            if (dialogs != null) {
                for (int i = 0; i < dialogs.size(); i++) {
                    seen.add(dialogs.keyAt(i));
                }
            }
            if (push != null) {
                for (MessageObject m : push) {
                    if (m != null) {
                        seen.add(m.getDialogId());
                    }
                }
            }
            for (long did : seen) {
                if (isForum(account, did)) {
                    schedule(account, did, null, null);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void restoreAfterReload(NotificationsController nc) {
        int account = nc.currentAccount;
        ArrayList<MessageObject> saved;
        synchronized (lock) {
            saved = snapshots.get(account);
            snapshots.remove(account);
        }
        if (saved == null || saved.isEmpty()) {
            return;
        }
        ArrayList<MessageObject> push = nc.pushMessages;
        LongSparseArray<SparseArray<MessageObject>> byId = nc.pushMessagesDict;
        LongSparseArray<Integer> dialogs = nc.pushDialogs;
        long opened = nc.openedDialogId;
        long openedTopic = nc.openedTopicId;
        boolean screenOn = ApplicationLoader.isScreenOn;
        HashSet<String> present = new HashSet<>();
        for (MessageObject m : push) {
            if (m != null) {
                present.add(m.getDialogId() + "_" + m.getId());
            }
        }
        int restored = 0;
        for (MessageObject m : saved) {
            long did = m.getDialogId();
            int mid = m.getId();
            long tid = m.getTopicId();
            if (present.contains(did + "_" + mid)) {
                continue;
            }
            if (mid <= topicReadMax(account, did, tid)) {
                continue; // that topic really was read
            }
            try {
                if (MessagesController.getInstance(account).isDialogMuted(did, tid)) {
                    continue; // muted since, so the reload was right to drop it
                }
            } catch (Exception ignore) {
            }
            if (did == opened && screenOn && (tid == openedTopic || openedTopic == 0)) {
                continue; // you are looking at that topic right now
            }
            int pos = 0;
            while (pos < push.size() && push.get(pos).messageOwner.date > m.messageOwner.date) {
                pos++;
            }
            push.add(pos, m);
            SparseArray<MessageObject> arr = byId.get(did);
            if (arr == null) {
                arr = new SparseArray<>();
                byId.put(did, arr);
            }
            arr.put(mid, m);
            if (dialogs.get(did) == null) {
                dialogs.put(did, 1);
                nc.total_unread_count++;
            }
            present.add(did + "_" + mid);
            restored++;
        }
        if (restored > 0) {
            log("restored " + restored + " forum notifications after reload");
            nc.showOrUpdateNotification(false);
            AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.pushMessagesUpdated));
        }
    }

    // ---------- MessagesStorage / TopicsController ----------

    /** MessagesStorage.updateTopicsWithReadFromAllInternal: true = skip, topics keep their own read marks. */
    public static boolean skipReadAllTopics(int account, long dialogId, long oldMessageId, long newMessageId) {
        if (!isEnabled() || !isTabsForum(account, dialogId)) {
            return false;
        }
        try {
            long t;
            synchronized (lock) {
                Long v = allTabRead.get(key(account, dialogId));
                t = v == null ? 0 : v;
            }
            if (System.currentTimeMillis() - t <= ALL_TAB_WINDOW_MS) {
                log("readAllTopics " + dialogId + " old=" + oldMessageId + " new=" + newMessageId + " ALLOWED (All tab read)");
                loadReads();
                synchronized (lock) {
                    Integer f = floors.get(key(account, dialogId));
                    if (f == null || f < newMessageId) {
                        floors.put(key(account, dialogId), (int) newMessageId);
                    }
                }
                saveReads();
                return false;
            }
            log("readAllTopics " + dialogId + " old=" + oldMessageId + " new=" + newMessageId + " SKIPPED, topics keep their own read marks");
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    /** TopicsController.processTopics, before: puts the kept read marks back over what the server or cache says. */
    public static void beforeProcessTopics(int account, long chatId, ArrayList<TLRPC.TL_forumTopic> topics, boolean fromCache) {
        if (!isEnabled() || topics == null || topics.isEmpty()) {
            return;
        }
        try {
            long dialogId = -chatId;
            if (!isTabsForum(account, dialogId)) {
                return;
            }
            boolean seen = false;
            for (TLRPC.TL_forumTopic t : topics) {
                if (t == null) {
                    continue;
                }
                long tid = t.id;
                int srv = t.read_inbox_max_id;
                int top = t.top_message;
                Integer m = mark(account, dialogId, tid);
                if (m == null) {
                    // Learn a topic's mark only from the server's own list; the cached copy can carry an old or empty read mark.
                    if (fromCache || srv <= 0) {
                        continue;
                    }
                    synchronized (lock) {
                        readMax.put(key(account, dialogId, tid), srv);
                    }
                    seen = true;
                    continue;
                }
                if (srv > m) {
                    log("topic " + dialogId + "/" + tid + (fromCache ? " cache" : " server") + " says read to " + srv + ", kept at " + m + " (top " + top + ")");
                    t.read_inbox_max_id = m;
                    if (top > m && t.unread_count <= 0) {
                        t.unread_count = 1;
                    }
                }
                if (top > m) {
                    fixTopicCount(account, chatId, tid, m, top);
                }
            }
            if (seen) {
                saveReads();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** TopicsController.processTopics, after. */
    public static void afterProcessTopics(int account, long chatId) {
        if (!isEnabled()) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> reconcile(account, -chatId));
    }

    /** Put the kept read marks back on every loaded topic of a group. */
    private static void reconcile(int account, long dialogId) {
        try {
            if (!isTabsForum(account, dialogId)) {
                return;
            }
            TopicsController tc = MessagesController.getInstance(account).getTopicsController();
            ArrayList<TLRPC.TL_forumTopic> topics = tc.getTopics(-dialogId);
            if (topics == null) {
                return;
            }
            for (TLRPC.TL_forumTopic t : new ArrayList<>(topics)) {
                if (t == null) {
                    continue;
                }
                long tid = t.id;
                int srv = t.read_inbox_max_id;
                int top = t.top_message;
                Integer m = mark(account, dialogId, tid);
                if (m == null) {
                    continue;
                }
                if (srv > m || (top > m && t.unread_count <= 0)) {
                    log("reconcile " + dialogId + "/" + tid + " app says read to " + srv + " unread " + t.unread_count + ", kept at " + m + " (top " + top + ")");
                    t.read_inbox_max_id = m;
                    fixTopicCount(account, -dialogId, tid, m, top);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void fixTopicCount(int account, long chatId, long tid, int mark, int top) {
        MessagesStorage ms = MessagesStorage.getInstance(account);
        long dialogId = -chatId;
        ms.getStorageQueue().postRunnable(() -> {
            try {
                SQLiteCursor cur = ms.getDatabase().queryFinalized(String.format(Locale.US, "SELECT count(mid) FROM messages_topics WHERE uid = %d AND topic_id = %d AND mid > %d AND out = 0", dialogId, tid, mark));
                int n = 0;
                if (cur.next()) {
                    n = cur.intValue(0);
                }
                cur.dispose();
                n = Math.max(n, top > mark ? 1 : 0);
                final int count = n;
                AndroidUtilities.runOnUIThread(() -> {
                    try {
                        TopicsController tc = MessagesController.getInstance(account).getTopicsController();
                        tc.updateMaxReadId(chatId, tid, mark, count, -1);
                        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.topicsDidLoaded, chatId, true);
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                    ms.getStorageQueue().postRunnable(() -> {
                        try {
                            ms.getDatabase().executeFast(String.format(Locale.US, "UPDATE topics SET max_read_id = %d, unread_count = %d WHERE did = %d AND topic_id = %d", mark, count, dialogId, tid)).stepThis().dispose();
                        } catch (Exception e) {
                            FileLog.e(e);
                        }
                    });
                });
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    // ---------- prune pass (runs on the notifications queue) ----------

    private static void schedule(int account, long dialogId, Integer readMessage, Long sentTopic) {
        String k = key(account, dialogId);
        if (readMessage == null && sentTopic == null) {
            synchronized (lock) {
                if (pending.contains(k)) {
                    return;
                }
                pending.add(k);
            }
        }
        NotificationsController.notificationsQueue.postRunnable(() -> {
            try {
                prune(account, dialogId, readMessage, sentTopic);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }, PRUNE_DELAY_MS);
    }

    private static void prune(int account, long dialogId, Integer readMessage, Long sentTopic) {
        synchronized (lock) {
            pending.remove(key(account, dialogId));
        }
        NotificationsController nc = NotificationsController.getInstance(account);
        ArrayList<MessageObject> push = nc.pushMessages;
        ArrayList<MessageObject> delayed = nc.delayedPushMessages;
        LongSparseArray<SparseArray<MessageObject>> byId = nc.pushMessagesDict;

        ArrayList<MessageObject> mine = new ArrayList<>();
        for (MessageObject m : push) {
            if (m == null || m.getDialogId() != dialogId) {
                continue;
            }
            if (m.messageOwner.from_scheduled || m.isStoryReactionPush) {
                continue;
            }
            mine.add(m);
        }

        // A read without a topic marks the topic of the read message.
        if (readMessage != null) {
            for (MessageObject m : mine) {
                if (m.getId() == readMessage) {
                    markTopicRead(account, dialogId, m.getTopicId(), readMessage);
                }
            }
        }
        // Sending into a topic reads everything pending in that topic.
        if (sentTopic != null) {
            int max = 0;
            for (MessageObject m : mine) {
                if (m.getTopicId() == sentTopic) {
                    max = Math.max(max, m.getId());
                }
            }
            if (max > 0) {
                markTopicRead(account, dialogId, sentTopic, max);
            }
        }

        ArrayList<MessageObject> removed = new ArrayList<>();
        for (MessageObject m : mine) {
            if (m.getId() <= topicReadMax(account, dialogId, m.getTopicId())) {
                removed.add(m);
            }
        }
        log("prune " + dialogId + " keep=" + (mine.size() - removed.size()) + " remove=" + removed.size());
        if (removed.isEmpty()) {
            return;
        }
        for (MessageObject m : removed) {
            push.remove(m);
            if (delayed != null) {
                delayed.remove(m);
            }
            if (byId != null) {
                SparseArray<MessageObject> arr = byId.get(dialogId);
                if (arr != null) {
                    arr.remove(m.getId());
                    if (arr.size() == 0) {
                        byId.remove(dialogId);
                    }
                }
            }
        }

        if (removed.size() == mine.size()) {
            // Nothing left in this group: let stock do its full cleanup (counters, badge, summary).
            // It is a "clear all", so the hooks pass it.
            nc.removeNotificationsForDialog(dialogId);
        } else {
            // Silent refresh: drops the read topics' notifications, keeps the rest.
            nc.showOrUpdateNotification(false);
        }

        AndroidUtilities.runOnUIThread(() -> {
            try {
                for (MessageObject m : removed) {
                    nc.popupMessages.remove(m);
                }
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.pushMessagesUpdated);
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }
}
