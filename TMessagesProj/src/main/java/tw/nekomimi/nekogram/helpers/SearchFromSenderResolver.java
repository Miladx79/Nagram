package tw.nekomimi.nekogram.helpers;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.regex.Pattern;

/**
 * Resolves the sender typed into the "From:" field of chat search (an @username or a numeric user id)
 * when the group hides its members, so the member list can't offer that person.
 * messages.search filters by from_id on the server, so the search itself works once the peer is known.
 */
public class SearchFromSenderResolver {

    private static final Pattern USERNAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9_]{3,31}");
    private static final Pattern USER_ID = Pattern.compile("[1-9]\\d{0,15}");

    private SearchFromSenderResolver() {
    }

    /** The query without the leading "@" signs and spaces. */
    public static String normalize(String query) {
        if (query == null) {
            return "";
        }
        String q = query.trim();
        while (q.startsWith("@")) {
            q = q.substring(1);
        }
        return q.trim();
    }

    public static boolean isUserId(String normalizedQuery) {
        return !TextUtils.isEmpty(normalizedQuery) && USER_ID.matcher(normalizedQuery).matches();
    }

    public static boolean isUsername(String normalizedQuery) {
        return !TextUtils.isEmpty(normalizedQuery) && USERNAME.matcher(normalizedQuery).matches();
    }

    public static boolean isResolvable(String normalizedQuery) {
        return isUserId(normalizedQuery) || isUsername(normalizedQuery);
    }

    /** Whether an already listed user or chat is the one the query names. */
    public static boolean matches(TLObject object, String normalizedQuery) {
        if (TextUtils.isEmpty(normalizedQuery)) {
            return false;
        }
        if (object instanceof TLRPC.User user) {
            if (isUserId(normalizedQuery)) {
                return String.valueOf(user.id).equals(normalizedQuery);
            }
            return hasUsername(user.username, user.usernames, normalizedQuery);
        } else if (object instanceof TLRPC.Chat chat) {
            if (isUserId(normalizedQuery)) {
                return false;
            }
            return hasUsername(chat.username, chat.usernames, normalizedQuery);
        }
        return false;
    }

    private static boolean hasUsername(String username, ArrayList<TLRPC.TL_username> usernames, String query) {
        if (username != null && username.equalsIgnoreCase(query)) {
            return true;
        }
        if (usernames != null) {
            for (int i = 0; i < usernames.size(); i++) {
                TLRPC.TL_username u = usernames.get(i);
                if (u != null && u.active && u.username != null && u.username.equalsIgnoreCase(query)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Finds the user (or, for a username, the user or chat) the query names.
     * The callback runs on the UI thread with null when nothing was found.
     * A numeric id the server won't resolve is still returned when one of the loaded messages
     * comes from it, as a user bound to that message, so the search request can address it.
     *
     * @return a runnable that cancels the request, or null
     */
    public static Runnable resolve(int currentAccount, TLRPC.Chat chat, ArrayList<MessageObject> messages, String normalizedQuery, Utilities.Callback<TLObject> callback) {
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        if (isUserId(normalizedQuery)) {
            final long userId;
            try {
                userId = Long.parseLong(normalizedQuery);
            } catch (NumberFormatException e) {
                callback.run(null);
                return null;
            }
            return resolveUserId(currentAccount, chat, messages, userId, callback);
        }
        if (isUsername(normalizedQuery)) {
            return controller.getUserNameResolver().resolve(normalizedQuery, peerId -> {
                TLObject object = null;
                if (peerId != null && peerId != Long.MAX_VALUE) {
                    if (peerId > 0) {
                        object = controller.getUser(peerId);
                    } else if (peerId < 0) {
                        object = controller.getChat(-peerId);
                    }
                }
                callback.run(object);
            });
        }
        callback.run(null);
        return null;
    }

    private static Runnable resolveUserId(int currentAccount, TLRPC.Chat chat, ArrayList<MessageObject> messages, long userId, Utilities.Callback<TLObject> callback) {
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        final TLRPC.User cached = controller.getUser(userId);
        if (cached != null) {
            callback.run(cached);
            return null;
        }
        final boolean[] cancelled = new boolean[1];
        final int[] reqId = new int[1];

        TLRPC.TL_users_getUsers req = new TLRPC.TL_users_getUsers();
        TLRPC.TL_inputUser inputUser = new TLRPC.TL_inputUser();
        inputUser.user_id = userId;
        req.id.add(inputUser);
        reqId[0] = ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (cancelled[0]) {
                return;
            }
            TLRPC.User user = null;
            if (response instanceof org.telegram.tgnet.Vector) {
                ArrayList<?> objects = ((org.telegram.tgnet.Vector) response).objects;
                for (int i = 0; i < objects.size(); i++) {
                    Object o = objects.get(i);
                    if (o instanceof TLRPC.User && !(o instanceof TLRPC.TL_userEmpty) && ((TLRPC.User) o).id == userId) {
                        user = (TLRPC.User) o;
                        break;
                    }
                }
            }
            if (user != null) {
                controller.putUser(user, false);
                callback.run(user);
                return;
            }
            if (chat != null && ChatObject.isChannel(chat)) {
                TLRPC.TL_channels_getParticipant participantReq = new TLRPC.TL_channels_getParticipant();
                participantReq.channel = MessagesController.getInputChannel(chat);
                TLRPC.TL_inputPeerUser peer = new TLRPC.TL_inputPeerUser();
                peer.user_id = userId;
                participantReq.participant = peer;
                reqId[0] = ConnectionsManager.getInstance(currentAccount).sendRequest(participantReq, (response2, error2) -> AndroidUtilities.runOnUIThread(() -> {
                    if (cancelled[0]) {
                        return;
                    }
                    TLRPC.User found = null;
                    if (response2 instanceof TLRPC.TL_channels_channelParticipant) {
                        TLRPC.TL_channels_channelParticipant res = (TLRPC.TL_channels_channelParticipant) response2;
                        controller.putUsers(res.users, false);
                        controller.putChats(res.chats, false);
                        for (int i = 0; i < res.users.size(); i++) {
                            if (res.users.get(i).id == userId) {
                                found = res.users.get(i);
                                break;
                            }
                        }
                    }
                    callback.run(found != null ? found : fromLoadedMessages(messages, userId));
                }));
            } else {
                callback.run(fromLoadedMessages(messages, userId));
            }
        }));
        return () -> {
            cancelled[0] = true;
            ConnectionsManager.getInstance(currentAccount).cancelRequest(reqId[0], true);
        };
    }

    private static TLRPC.User fromLoadedMessages(ArrayList<MessageObject> messages, long userId) {
        if (messages == null) {
            return null;
        }
        for (int i = 0; i < messages.size(); i++) {
            MessageObject message = messages.get(i);
            if (message != null && message.getId() > 0 && message.getFromChatId() == userId) {
                TLRPC.User user = new TLRPC.TL_user();
                user.id = userId;
                user.first_name = String.valueOf(userId);
                user.fromMessageDialogId = message.getDialogId();
                user.fromMessageId = message.getId();
                return user;
            }
        }
        return null;
    }
}
