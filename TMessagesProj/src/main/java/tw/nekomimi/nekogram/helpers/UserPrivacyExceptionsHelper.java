package tw.nekomimi.nekogram.helpers;

import org.telegram.tlgen.*;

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

    public static TLGen_InputPrivacyKey getInputKey(int type) {
        switch (type) {
            case ContactsController.PRIVACY_RULES_TYPE_LASTSEEN:
                return TLGen_InputPrivacyKey.inputPrivacyKeyStatusTimestamp;
            case ContactsController.PRIVACY_RULES_TYPE_INVITE:
                return TLGen_InputPrivacyKey.inputPrivacyKeyChatInvite;
            case ContactsController.PRIVACY_RULES_TYPE_CALLS:
                return TLGen_InputPrivacyKey.inputPrivacyKeyPhoneCall;
            case ContactsController.PRIVACY_RULES_TYPE_P2P:
                return TLGen_InputPrivacyKey.inputPrivacyKeyPhoneP2P;
            case ContactsController.PRIVACY_RULES_TYPE_PHOTO:
                return TLGen_InputPrivacyKey.inputPrivacyKeyProfilePhoto;
            case ContactsController.PRIVACY_RULES_TYPE_FORWARDS:
                return TLGen_InputPrivacyKey.inputPrivacyKeyForwards;
            case ContactsController.PRIVACY_RULES_TYPE_PHONE:
                return TLGen_InputPrivacyKey.inputPrivacyKeyPhoneNumber;
            case ContactsController.PRIVACY_RULES_TYPE_VOICE_MESSAGES:
                return TLGen_InputPrivacyKey.inputPrivacyKeyVoiceMessages;
            case ContactsController.PRIVACY_RULES_TYPE_BIO:
                return TLGen_InputPrivacyKey.inputPrivacyKeyAbout;
            case ContactsController.PRIVACY_RULES_TYPE_BIRTHDAY:
                return TLGen_InputPrivacyKey.inputPrivacyKeyBirthday;
            case ContactsController.PRIVACY_RULES_TYPE_GIFTS:
                return TLGen_InputPrivacyKey.inputPrivacyKeyStarGiftsAutoSave;
            case ContactsController.PRIVACY_RULES_TYPE_MUSIC:
                return TLGen_InputPrivacyKey.inputPrivacyKeySavedMusic;
        }
        return null;
    }

    /** Whether the user is an "always" or "never" exception in these rules. */
    public static int getState(ArrayList<TLGen_PrivacyRule> rules, long userId) {
        if (rules == null) return STATE_DEFAULT;
        for (TLGen_PrivacyRule rule : rules) {
            if (rule instanceof TLGen_PrivacyRule_privacyValueAllowUsers && ((TLGen_PrivacyRule_privacyValueAllowUsers) rule).users.contains(userId)) {
                return STATE_ALLOW;
            }
            if (rule instanceof TLGen_PrivacyRule_privacyValueDisallowUsers && ((TLGen_PrivacyRule_privacyValueDisallowUsers) rule).users.contains(userId)) {
                return STATE_DISALLOW;
            }
        }
        return STATE_DEFAULT;
    }

    /** The base audience of the setting, the same way the privacy screen reads it. */
    public static int getBase(ArrayList<TLGen_PrivacyRule> rules) {
        if (rules == null) return BASE_NOBODY;
        for (TLGen_PrivacyRule rule : rules) {
            if (rule instanceof TLGen_PrivacyRule_privacyValueAllowAll) {
                return BASE_EVERYBODY;
            }
            if (rule instanceof TLGen_PrivacyRule_privacyValueDisallowAll) {
                return BASE_NOBODY;
            }
            if (rule instanceof TLGen_PrivacyRule_privacyValueAllowContacts) {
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
        final TLGen_InputPrivacyKey key = getInputKey(type);
        if (key == null) {
            done.run("UNSUPPORTED_KEY");
            return;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final TLGen_User target = controller.getUser(userId);
        if (target == null) {
            done.run("USER_NOT_FOUND");
            return;
        }
        TLMethod_account_getPrivacy getReq = new TLMethod_account_getPrivacy();
        getReq.key = key;
        ConnectionsManager.getInstance(account).sendRequest(getReq, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null || !(response instanceof TLGen_account_PrivacyRules)) {
                done.run(error != null ? error.text : "EMPTY_RESPONSE");
                return;
            }
            TLGen_account_PrivacyRules current = (TLGen_account_PrivacyRules) response;
            controller.putUsers(current.users, false);
            controller.putChats(current.chats, false);
            HashMap<Long, TLGen_User> users = new HashMap<>();
            for (TLGen_User u : current.users) {
                users.put(u.id, u);
            }
            users.put(target.id, target);

            TLMethod_account_setPrivacy setReq = new TLMethod_account_setPrivacy();
            setReq.key = getInputKey(type);
            String failure = buildRules(controller, current.rules, users, userId, state, setReq.rules);
            if (failure != null) {
                done.run(failure);
                return;
            }
            ConnectionsManager.getInstance(account).sendRequest(setReq, (response2, error2) -> AndroidUtilities.runOnUIThread(() -> {
                if (error2 != null || !(response2 instanceof TLGen_account_PrivacyRules)) {
                    done.run(error2 != null ? error2.text : "EMPTY_RESPONSE");
                    return;
                }
                TLGen_account_PrivacyRules updated = (TLGen_account_PrivacyRules) response2;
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
    private static String buildRules(MessagesController controller, ArrayList<TLGen_PrivacyRule> rules, HashMap<Long, TLGen_User> users, long userId, int state, ArrayList<TLGen_InputPrivacyRule> out) {
        TLGen_InputPrivacyRule_inputPrivacyValueAllowUsers allowUsers = new TLGen_InputPrivacyRule_inputPrivacyValueAllowUsers();
        TLGen_InputPrivacyRule_inputPrivacyValueDisallowUsers disallowUsers = new TLGen_InputPrivacyRule_inputPrivacyValueDisallowUsers();
        TLGen_InputPrivacyRule_inputPrivacyValueAllowChatParticipants allowChats = new TLGen_InputPrivacyRule_inputPrivacyValueAllowChatParticipants();
        TLGen_InputPrivacyRule_inputPrivacyValueDisallowChatParticipants disallowChats = new TLGen_InputPrivacyRule_inputPrivacyValueDisallowChatParticipants();
        ArrayList<TLGen_InputPrivacyRule> others = new ArrayList<>();
        if (rules != null) {
            for (TLGen_PrivacyRule rule : rules) {
                if (rule instanceof TLGen_PrivacyRule_privacyValueAllowUsers) {
                    for (long id : ((TLGen_PrivacyRule_privacyValueAllowUsers) rule).users) {
                        if (id == userId) continue;
                        TLGen_InputUser inputUser = toInputUser(controller, users, id);
                        if (inputUser == null) return "USER_UNRESOLVED_" + id;
                        allowUsers.users.add(inputUser);
                    }
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueDisallowUsers) {
                    for (long id : ((TLGen_PrivacyRule_privacyValueDisallowUsers) rule).users) {
                        if (id == userId) continue;
                        TLGen_InputUser inputUser = toInputUser(controller, users, id);
                        if (inputUser == null) return "USER_UNRESOLVED_" + id;
                        disallowUsers.users.add(inputUser);
                    }
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueAllowChatParticipants) {
                    allowChats.chats.addAll(((TLGen_PrivacyRule_privacyValueAllowChatParticipants) rule).chats);
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueDisallowChatParticipants) {
                    disallowChats.chats.addAll(((TLGen_PrivacyRule_privacyValueDisallowChatParticipants) rule).chats);
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueAllowAll) {
                    others.add(new TLGen_InputPrivacyRule_inputPrivacyValueAllowAll());
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueAllowContacts) {
                    others.add(new TLGen_InputPrivacyRule_inputPrivacyValueAllowContacts());
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueDisallowAll) {
                    others.add(new TLGen_InputPrivacyRule_inputPrivacyValueDisallowAll());
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueDisallowContacts) {
                    others.add(new TLGen_InputPrivacyRule_inputPrivacyValueDisallowContacts());
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueAllowCloseFriends) {
                    others.add(new TLGen_InputPrivacyRule_inputPrivacyValueAllowCloseFriends());
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueAllowPremium) {
                    others.add(new TLGen_InputPrivacyRule_inputPrivacyValueAllowPremium());
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueAllowBots) {
                    others.add(new TLGen_InputPrivacyRule_inputPrivacyValueAllowBots());
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueDisallowBots) {
                    others.add(new TLGen_InputPrivacyRule_inputPrivacyValueDisallowBots());
                } else {
                    return "UNKNOWN_RULE";
                }
            }
        }
        if (state != STATE_DEFAULT) {
            TLGen_InputUser inputUser = toInputUser(controller, users, userId);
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

    private static TLGen_InputUser toInputUser(MessagesController controller, HashMap<Long, TLGen_User> users, long id) {
        TLGen_User user = users.get(id);
        if (user == null) {
            user = controller.getUser(id);
        }
        if (user == null) return null;
        TLGen_InputUser inputUser = controller.getInputUser(user);
        if (inputUser == null || inputUser instanceof TLGen_InputUser_inputUserEmpty) return null;
        return inputUser;
    }
}
