package tw.nekomimi.nekogram.helpers;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Adds or removes one user as an exception ("always allow" / "never allow") in a privacy setting
 * while keeping everything else of that setting.
 *
 * Every change first reads the setting fresh from the server, then sends back the same rules with
 * only this user moved: the base rule (everybody / contacts / nobody), premium, mini-app, close
 * friends and chat rules and every other user exception stay exactly as they were. When any rule
 * of the setting cannot be sent back as it is (an unknown rule or a user that cannot be
 * addressed), nothing is sent at all, so a setting is never partly wiped.
 */
public class UserPrivacyExceptionsHelper {

    public static final int STATE_DEFAULT = 0;
    public static final int STATE_ALLOW = 1;
    public static final int STATE_DISALLOW = 2;

    public static final int BASE_EVERYBODY = 0;
    public static final int BASE_CONTACTS = 1;
    public static final int BASE_NOBODY = 2;

    /** The settings that take per-user exceptions, in the order of the privacy screen. */
    public static final int[] TYPES = {
            ContactsController.PRIVACY_RULES_TYPE_PHONE,
            ContactsController.PRIVACY_RULES_TYPE_LASTSEEN,
            ContactsController.PRIVACY_RULES_TYPE_PHOTO,
            ContactsController.PRIVACY_RULES_TYPE_BIO,
            ContactsController.PRIVACY_RULES_TYPE_BIRTHDAY,
            ContactsController.PRIVACY_RULES_TYPE_GIFTS,
            ContactsController.PRIVACY_RULES_TYPE_MUSIC,
            ContactsController.PRIVACY_RULES_TYPE_FORWARDS,
            ContactsController.PRIVACY_RULES_TYPE_CALLS,
            ContactsController.PRIVACY_RULES_TYPE_P2P,
            ContactsController.PRIVACY_RULES_TYPE_VOICE_MESSAGES,
            ContactsController.PRIVACY_RULES_TYPE_INVITE,
    };

    public static TLRPC.InputPrivacyKey getInputKey(int type) {
        switch (type) {
            case ContactsController.PRIVACY_RULES_TYPE_LASTSEEN:
                return new TLRPC.TL_inputPrivacyKeyStatusTimestamp();
            case ContactsController.PRIVACY_RULES_TYPE_INVITE:
                return new TLRPC.TL_inputPrivacyKeyChatInvite();
            case ContactsController.PRIVACY_RULES_TYPE_CALLS:
                return new TLRPC.TL_inputPrivacyKeyPhoneCall();
            case ContactsController.PRIVACY_RULES_TYPE_P2P:
                return new TLRPC.TL_inputPrivacyKeyPhoneP2P();
            case ContactsController.PRIVACY_RULES_TYPE_PHOTO:
                return new TLRPC.TL_inputPrivacyKeyProfilePhoto();
            case ContactsController.PRIVACY_RULES_TYPE_FORWARDS:
                return new TLRPC.TL_inputPrivacyKeyForwards();
            case ContactsController.PRIVACY_RULES_TYPE_PHONE:
                return new TLRPC.TL_inputPrivacyKeyPhoneNumber();
            case ContactsController.PRIVACY_RULES_TYPE_VOICE_MESSAGES:
                return new TLRPC.TL_inputPrivacyKeyVoiceMessages();
            case ContactsController.PRIVACY_RULES_TYPE_BIO:
                return new TLRPC.TL_inputPrivacyKeyAbout();
            case ContactsController.PRIVACY_RULES_TYPE_BIRTHDAY:
                return new TLRPC.TL_inputPrivacyKeyBirthday();
            case ContactsController.PRIVACY_RULES_TYPE_GIFTS:
                return new TLRPC.TL_inputPrivacyKeyStarGiftsAutoSave();
            case ContactsController.PRIVACY_RULES_TYPE_MUSIC:
                return new TLRPC.TL_inputPrivacyKeySavedMusic();
        }
        return null;
    }

    /** Whether the user is an "always" or "never" exception in these rules. */
    public static int getState(ArrayList<TLRPC.PrivacyRule> rules, long userId) {
        if (rules == null) return STATE_DEFAULT;
        for (TLRPC.PrivacyRule rule : rules) {
            if (rule instanceof TLRPC.TL_privacyValueAllowUsers && ((TLRPC.TL_privacyValueAllowUsers) rule).users.contains(userId)) {
                return STATE_ALLOW;
            }
            if (rule instanceof TLRPC.TL_privacyValueDisallowUsers && ((TLRPC.TL_privacyValueDisallowUsers) rule).users.contains(userId)) {
                return STATE_DISALLOW;
            }
        }
        return STATE_DEFAULT;
    }

    /** The base audience of the setting, the same way the privacy screen reads it. */
    public static int getBase(ArrayList<TLRPC.PrivacyRule> rules) {
        if (rules == null) return BASE_NOBODY;
        for (TLRPC.PrivacyRule rule : rules) {
            if (rule instanceof TLRPC.TL_privacyValueAllowAll) {
                return BASE_EVERYBODY;
            }
            if (rule instanceof TLRPC.TL_privacyValueDisallowAll) {
                return BASE_NOBODY;
            }
            if (rule instanceof TLRPC.TL_privacyValueAllowContacts) {
                return BASE_CONTACTS;
            }
        }
        return BASE_NOBODY;
    }

    /**
     * Moves {@code userId} to {@code state} in the setting {@code type}. {@code done} gets null on
     * success or the error text, on the UI thread.
     */
    public static void setState(int account, int type, long userId, int state, Utilities.Callback<String> done) {
        final TLRPC.InputPrivacyKey key = getInputKey(type);
        if (key == null) {
            done.run("UNSUPPORTED_KEY");
            return;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final TLRPC.User target = controller.getUser(userId);
        if (target == null) {
            done.run("USER_NOT_FOUND");
            return;
        }
        TL_account.getPrivacy getReq = new TL_account.getPrivacy();
        getReq.key = key;
        ConnectionsManager.getInstance(account).sendRequest(getReq, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null || !(response instanceof TL_account.privacyRules)) {
                done.run(error != null ? error.text : "EMPTY_RESPONSE");
                return;
            }
            TL_account.privacyRules current = (TL_account.privacyRules) response;
            controller.putUsers(current.users, false);
            controller.putChats(current.chats, false);
            HashMap<Long, TLRPC.User> users = new HashMap<>();
            for (TLRPC.User u : current.users) {
                users.put(u.id, u);
            }
            users.put(target.id, target);

            TL_account.setPrivacy setReq = new TL_account.setPrivacy();
            setReq.key = getInputKey(type);
            String failure = buildRules(controller, current.rules, users, userId, state, setReq.rules);
            if (failure != null) {
                done.run(failure);
                return;
            }
            ConnectionsManager.getInstance(account).sendRequest(setReq, (response2, error2) -> AndroidUtilities.runOnUIThread(() -> {
                if (error2 != null || !(response2 instanceof TL_account.privacyRules)) {
                    done.run(error2 != null ? error2.text : "EMPTY_RESPONSE");
                    return;
                }
                TL_account.privacyRules updated = (TL_account.privacyRules) response2;
                controller.putUsers(updated.users, false);
                controller.putChats(updated.chats, false);
                ContactsController.getInstance(account).setPrivacyRules(updated.rules, type);
                done.run(null);
            }), ConnectionsManager.RequestFlagFailOnServerErrors);
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    /**
     * Converts the current rules into input rules with the user moved. User and chat exceptions
     * go first, then every other rule in its original order, as the privacy screen sends them.
     * Returns an error text when a rule cannot be kept as it is.
     */
    private static String buildRules(MessagesController controller, ArrayList<TLRPC.PrivacyRule> rules, HashMap<Long, TLRPC.User> users, long userId, int state, ArrayList<TLRPC.InputPrivacyRule> out) {
        TLRPC.TL_inputPrivacyValueAllowUsers allowUsers = new TLRPC.TL_inputPrivacyValueAllowUsers();
        TLRPC.TL_inputPrivacyValueDisallowUsers disallowUsers = new TLRPC.TL_inputPrivacyValueDisallowUsers();
        TLRPC.TL_inputPrivacyValueAllowChatParticipants allowChats = new TLRPC.TL_inputPrivacyValueAllowChatParticipants();
        TLRPC.TL_inputPrivacyValueDisallowChatParticipants disallowChats = new TLRPC.TL_inputPrivacyValueDisallowChatParticipants();
        ArrayList<TLRPC.InputPrivacyRule> others = new ArrayList<>();
        if (rules != null) {
            for (TLRPC.PrivacyRule rule : rules) {
                if (rule instanceof TLRPC.TL_privacyValueAllowUsers) {
                    for (long id : ((TLRPC.TL_privacyValueAllowUsers) rule).users) {
                        if (id == userId) continue;
                        TLRPC.InputUser inputUser = toInputUser(controller, users, id);
                        if (inputUser == null) return "USER_UNRESOLVED_" + id;
                        allowUsers.users.add(inputUser);
                    }
                } else if (rule instanceof TLRPC.TL_privacyValueDisallowUsers) {
                    for (long id : ((TLRPC.TL_privacyValueDisallowUsers) rule).users) {
                        if (id == userId) continue;
                        TLRPC.InputUser inputUser = toInputUser(controller, users, id);
                        if (inputUser == null) return "USER_UNRESOLVED_" + id;
                        disallowUsers.users.add(inputUser);
                    }
                } else if (rule instanceof TLRPC.TL_privacyValueAllowChatParticipants) {
                    allowChats.chats.addAll(((TLRPC.TL_privacyValueAllowChatParticipants) rule).chats);
                } else if (rule instanceof TLRPC.TL_privacyValueDisallowChatParticipants) {
                    disallowChats.chats.addAll(((TLRPC.TL_privacyValueDisallowChatParticipants) rule).chats);
                } else if (rule instanceof TLRPC.TL_privacyValueAllowAll) {
                    others.add(new TLRPC.TL_inputPrivacyValueAllowAll());
                } else if (rule instanceof TLRPC.TL_privacyValueAllowContacts) {
                    others.add(new TLRPC.TL_inputPrivacyValueAllowContacts());
                } else if (rule instanceof TLRPC.TL_privacyValueDisallowAll) {
                    others.add(new TLRPC.TL_inputPrivacyValueDisallowAll());
                } else if (rule instanceof TLRPC.TL_privacyValueDisallowContacts) {
                    others.add(new TLRPC.TL_inputPrivacyValueDisallowContacts());
                } else if (rule instanceof TLRPC.TL_privacyValueAllowCloseFriends) {
                    others.add(new TLRPC.TL_inputPrivacyValueAllowCloseFriends());
                } else if (rule instanceof TLRPC.TL_privacyValueAllowPremium) {
                    others.add(new TLRPC.TL_inputPrivacyValueAllowPremium());
                } else if (rule instanceof TLRPC.TL_privacyValueAllowBots) {
                    others.add(new TLRPC.TL_inputPrivacyValueAllowBots());
                } else if (rule instanceof TLRPC.TL_privacyValueDisallowBots) {
                    others.add(new TLRPC.TL_inputPrivacyValueDisallowBots());
                } else {
                    return "UNKNOWN_RULE";
                }
            }
        }
        if (state != STATE_DEFAULT) {
            TLRPC.InputUser inputUser = toInputUser(controller, users, userId);
            if (inputUser == null) return "USER_UNRESOLVED_" + userId;
            if (state == STATE_ALLOW) {
                allowUsers.users.add(inputUser);
            } else {
                disallowUsers.users.add(inputUser);
            }
        }
        if (!allowUsers.users.isEmpty()) out.add(allowUsers);
        if (!allowChats.chats.isEmpty()) out.add(allowChats);
        if (!disallowUsers.users.isEmpty()) out.add(disallowUsers);
        if (!disallowChats.chats.isEmpty()) out.add(disallowChats);
        out.addAll(others);
        return null;
    }

    private static TLRPC.InputUser toInputUser(MessagesController controller, HashMap<Long, TLRPC.User> users, long id) {
        TLRPC.User user = users.get(id);
        if (user == null) {
            user = controller.getUser(id);
        }
        if (user == null) return null;
        TLRPC.InputUser inputUser = controller.getInputUser(user);
        if (inputUser == null || inputUser instanceof TLRPC.TL_inputUserEmpty) return null;
        return inputUser;
    }
}
