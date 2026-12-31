package tw.nekomimi.nekogram.ui;

import org.telegram.tlgen.*;

import android.view.View;

import org.telegram.messenger.ContactsController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.HashSet;

import tw.nekomimi.nekogram.helpers.UserPrivacyExceptionsHelper;

/**
 * One screen with a person's exceptions in every privacy setting: for each setting choose
 * "Default" (no exception), "Always allow" or "Never allow" for this user.
 */
public class UserPrivacyExceptionsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_OFFSET = 1000;

    private final long userId;
    private final HashSet<Integer> busy = new HashSet<>();

    public UserPrivacyExceptionsActivity(long userId) {
        super();
        this.userId = userId;
    }

    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addObserver(this, NotificationCenter.privacyRulesUpdated);
        // read every setting fresh, so the screen starts from what the server has now
        getContactsController().loadPrivacySettings(true);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.privacyRulesUpdated);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.privacyRulesUpdated) {
            updateList();
        }
    }

    private void updateList() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private String getUserName() {
        TLGen_User user = getMessagesController().getUser(userId);
        return user != null ? UserObject.getUserName(user) : String.valueOf(userId);
    }

    @Override
    protected CharSequence getTitle() {
        return LocaleController.getString(R.string.ProfileManagePrivacy);
    }

    private static CharSequence getTypeTitle(int type) {
        switch (type) {
            case ContactsController.PRIVACY_RULES_TYPE_PHONE:
                return LocaleController.getString(R.string.PrivacyPhone);
            case ContactsController.PRIVACY_RULES_TYPE_LASTSEEN:
                return LocaleController.getString(R.string.PrivacyLastSeen);
            case ContactsController.PRIVACY_RULES_TYPE_PHOTO:
                return LocaleController.getString(R.string.PrivacyProfilePhoto);
            case ContactsController.PRIVACY_RULES_TYPE_BIO:
                return LocaleController.getString(R.string.PrivacyBio);
            case ContactsController.PRIVACY_RULES_TYPE_BIRTHDAY:
                return LocaleController.getString(R.string.PrivacyBirthday);
            case ContactsController.PRIVACY_RULES_TYPE_GIFTS:
                return LocaleController.getString(R.string.PrivacyGifts);
            case ContactsController.PRIVACY_RULES_TYPE_MUSIC:
                return LocaleController.getString(R.string.PrivacyMusic);
            case ContactsController.PRIVACY_RULES_TYPE_FORWARDS:
                return LocaleController.getString(R.string.PrivacyForwards);
            case ContactsController.PRIVACY_RULES_TYPE_CALLS:
                return LocaleController.getString(R.string.Calls);
            case ContactsController.PRIVACY_RULES_TYPE_P2P:
                return LocaleController.getString(R.string.PrivacyP2P);
            case ContactsController.PRIVACY_RULES_TYPE_VOICE_MESSAGES:
                return LocaleController.getString(R.string.PrivacyVoiceMessages);
            case ContactsController.PRIVACY_RULES_TYPE_INVITE:
                return LocaleController.getString(R.string.PrivacyInvites);
        }
        return "";
    }

    private static String getBaseTitle(int base) {
        switch (base) {
            case UserPrivacyExceptionsHelper.BASE_EVERYBODY:
                return LocaleController.getString(R.string.LastSeenEverybody);
            case UserPrivacyExceptionsHelper.BASE_CONTACTS:
                return LocaleController.getString(R.string.LastSeenContacts);
            default:
                return LocaleController.getString(R.string.LastSeenNobody);
        }
    }

    private boolean isLoading(int type) {
        return busy.contains(type) || getContactsController().getLoadingPrivacyInfo(type);
    }

    private CharSequence getValue(int type) {
        if (isLoading(type)) {
            return LocaleController.getString(R.string.Loading);
        }
        ArrayList<TLGen_PrivacyRule> rules = getContactsController().getPrivacyRules(type);
        switch (UserPrivacyExceptionsHelper.getState(rules, userId)) {
            case UserPrivacyExceptionsHelper.STATE_ALLOW:
                return LocaleController.getString(R.string.UserPrivacyStateAllow);
            case UserPrivacyExceptionsHelper.STATE_DISALLOW:
                return LocaleController.getString(R.string.UserPrivacyStateDisallow);
            default:
                return LocaleController.formatString(R.string.UserPrivacyStateDefault, getBaseTitle(UserPrivacyExceptionsHelper.getBase(rules)));
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getUserName()));
        for (int type : UserPrivacyExceptionsHelper.TYPES) {
            items.add(UItem.asButton(ID_OFFSET + type, getTypeTitle(type), getValue(type)));
        }
        items.add(UItem.asShadow(LocaleController.formatString(R.string.UserPrivacyInfo, getUserName())));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int type = item.id - ID_OFFSET;
        if (type < 0 || type >= ContactsController.PRIVACY_RULES_TYPE_COUNT || UserPrivacyExceptionsHelper.getInputKey(type) == null) {
            return;
        }
        if (isLoading(type)) {
            return;
        }
        final int current = UserPrivacyExceptionsHelper.getState(getContactsController().getPrivacyRules(type), userId);
        ItemOptions.makeOptions(this, view)
                .addChecked(current == UserPrivacyExceptionsHelper.STATE_DEFAULT, LocaleController.getString(R.string.UserPrivacyStateDefaultShort), () -> apply(type, current, UserPrivacyExceptionsHelper.STATE_DEFAULT))
                .addChecked(current == UserPrivacyExceptionsHelper.STATE_ALLOW, LocaleController.getString(R.string.UserPrivacyStateAllow), () -> apply(type, current, UserPrivacyExceptionsHelper.STATE_ALLOW))
                .addChecked(current == UserPrivacyExceptionsHelper.STATE_DISALLOW, LocaleController.getString(R.string.UserPrivacyStateDisallow), () -> apply(type, current, UserPrivacyExceptionsHelper.STATE_DISALLOW))
                .show();
    }

    private void apply(int type, int current, int state) {
        if (state == current || busy.contains(type)) {
            return;
        }
        busy.add(type);
        updateList();
        UserPrivacyExceptionsHelper.setState(currentAccount, type, userId, state, error -> {
            busy.remove(type);
            updateList();
            if (error != null && !isFinishing()) {
                BulletinFactory.of(this).createErrorBulletin(LocaleController.formatString(R.string.UserPrivacyFailed, error)).show();
            }
        });
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
