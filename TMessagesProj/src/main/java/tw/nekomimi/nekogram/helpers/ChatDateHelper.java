package tw.nekomimi.nekogram.helpers;

import org.telegram.tlgen.*;

import android.util.LongSparseArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;

import tw.nekomimi.nekogram.shamsicalendar.PersianDate;
import xyz.nextalone.nagram.NaConfig;

/**
 * Join and creation dates of groups and channels for the profile screen.
 *
 * For a basic group {@code chat.date} is when it was created. For a channel or supergroup it is
 * when you joined, or its creation date while you are not a member. The creation date of a
 * channel you are in is read from its first service message ("channel created" / "upgraded from
 * group"), fetched once and kept for the session.
 */
public class ChatDateHelper {

    private static final LongSparseArray<Integer> createdDates = new LongSparseArray<>();
    private static final HashSet<Long> pending = new HashSet<>();

    public static boolean isEnabled() {
        return NaConfig.INSTANCE.getShowChatJoinDate().Bool();
    }

    /** True when {@code chat.date} is the date you joined rather than the creation date. */
    public static boolean isJoinDate(TLGen_Chat chat) {
        return chat != null && ChatObject.isChannel(chat) && !ChatObject.isNotInChat(chat);
    }

    /** The join date in seconds, or 0 when there is none to show. */
    public static int getJoinDate(TLGen_Chat chat) {
        if (chat == null || !isJoinDate(chat)) return 0;
        return chat.date;
    }

    /**
     * The creation date in seconds, 0 when unknown (yet). Starts a one-time fetch when it has to be
     * read from the server; {@code onLoaded} runs on the UI thread once a date was found.
     */
    public static int getCreatedDate(int account, TLGen_Chat chat, Runnable onLoaded) {
        if (chat == null) return 0;
        if (!isJoinDate(chat)) {
            return Math.max(chat.date, 0);
        }
        Integer cached = createdDates.get(chat.id);
        if (cached != null) {
            return cached;
        }
        fetchCreatedDate(account, chat, onLoaded);
        return 0;
    }

    private static void fetchCreatedDate(int account, TLGen_Chat chat, Runnable onLoaded) {
        final long chatId = chat.id;
        if (!pending.add(chatId)) return;
        TLMethod_channels_getMessages req = new TLMethod_channels_getMessages();
        req.channel = MessagesController.getInputChannel(chat);
        req.id.add(MessagesController.getInputMessage(1));
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            int date = 0;
            if (response instanceof TLGen_messages_Messages) {
                ArrayList<TLRPC.Message> messages = ((TLGen_messages_Messages) response).messages;
                for (TLRPC.Message message : messages) {
                    if (message instanceof TLRPC.TL_messageService && (message.action instanceof TLGen_MessageAction_messageActionChannelCreate || message.action instanceof TLGen_MessageAction_messageActionChannelMigrateFrom)) {
                        date = message.date;
                        break;
                    }
                }
            }
            final int found = date;
            AndroidUtilities.runOnUIThread(() -> {
                pending.remove(chatId);
                // kept for the session even when nothing was found or the request failed, so the
                // profile, which asks on every list rebuild, never repeats the request
                createdDates.put(chatId, found);
                if (found != 0 && onLoaded != null) {
                    try {
                        onLoaded.run();
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }
            });
        });
    }

    /** Full date with year and time, following the Persian calendar setting. */
    public static String formatDate(int seconds) {
        long ms = seconds * 1000L;
        try {
            String time = LocaleController.getInstance().getFormatterDay().format(new Date(ms));
            String day;
            if (LocaleController.usePersianCalendar) {
                day = new PersianDate(ms).getPersianNormalDate();
            } else {
                day = LocaleController.getInstance().getChatFullDate().format(new Date(ms));
            }
            return LocaleController.formatString(R.string.formatDateAtTime, day, time);
        } catch (Exception e) {
            FileLog.e(e);
            return LocaleController.getInstance().getFormatterStats().format(new Date(ms));
        }
    }
}
