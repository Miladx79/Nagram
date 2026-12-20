package tw.nekomimi.nekogram.menu.ghostmode;

import static org.telegram.messenger.LocaleController.getString;

import com.radolyn.ayugram.utils.AyuGhostExtras;
import com.radolyn.ayugram.utils.AyuGhostPreferences;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.PopupSwipeBackLayout;

import xyz.nextalone.nagram.helper.GhostExtrasHelper;

/**
 * Per-chat ghost mode overrides in the profile ⋮ menu: read receipts and typing (Default / Always hide /
 * Never hide, as in entinyGram's per-chat overrides; "Never hide" is the old "exclude" switch), the Live
 * override for groups and channels, and "Mark as read" while reads are hidden in the chat.
 */
public class GhostModeExclusionPopupWrapper {

    private static final int[] STATES = {AyuGhostPreferences.OVERRIDE_DEFAULT, AyuGhostPreferences.OVERRIDE_ALWAYS, AyuGhostPreferences.OVERRIDE_NEVER};

    private final long chatId;
    private final ActionBarMenuSubItem[] readItems = new ActionBarMenuSubItem[3];
    private final ActionBarMenuSubItem[] typingItems = new ActionBarMenuSubItem[3];
    // per-chat "Live" exception for anonymous video chat / live stream viewing
    private final ActionBarMenuSubItem[] liveItems = new ActionBarMenuSubItem[3];
    public ActionBarPopupWindow.ActionBarPopupWindowLayout windowLayout;

    public GhostModeExclusionPopupWrapper(BaseFragment fragment, PopupSwipeBackLayout swipeBackLayout, long chatId, Theme.ResourcesProvider resourcesProvider) {
        this(fragment, swipeBackLayout, chatId, resourcesProvider, false, false);
    }

    public GhostModeExclusionPopupWrapper(BaseFragment fragment, PopupSwipeBackLayout swipeBackLayout, long chatId, Theme.ResourcesProvider resourcesProvider, boolean withLive, boolean liveOnly) {
        this(fragment, swipeBackLayout, chatId, 0, resourcesProvider, withLive, liveOnly);
    }

    /**
     * @param chatId    the key the overrides are stored under (user id, chat id, or secret chat id)
     * @param dialogId  the chat itself, for "Mark as read" (0 = no such row)
     * @param withLive  add the Live override rows (group / channel chats)
     * @param liveOnly  only the Live rows
     */
    public GhostModeExclusionPopupWrapper(BaseFragment fragment, PopupSwipeBackLayout swipeBackLayout, long chatId, long dialogId, Theme.ResourcesProvider resourcesProvider, boolean withLive, boolean liveOnly) {
        var context = fragment.getParentActivity();
        windowLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, resourcesProvider, ActionBarPopupWindow.ActionBarPopupWindowLayout.FLAG_USE_SWIPEBACK);
        windowLayout.setFitItems(true);
        this.chatId = chatId;

        if (swipeBackLayout != null) {
            var backItem = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, getString(R.string.Back), false, resourcesProvider);
            backItem.setOnClickListener(view -> swipeBackLayout.closeForeground());
            addGap(resourcesProvider);
        }

        if (!liveOnly) {
            for (int i = 0; i < STATES.length; i++) {
                final int state = STATES[i];
                ActionBarMenuSubItem item = ActionBarMenuItem.addItem(windowLayout, 0, LocaleController.formatString(R.string.GhostOverrideRead, AyuGhostExtras.overrideLabel(state)), true, resourcesProvider);
                item.setOnClickListener(view -> {
                    AyuGhostPreferences.setReadOverride(chatId, state);
                    updateItems();
                });
                readItems[i] = item;
            }
            addGap(resourcesProvider);
            for (int i = 0; i < STATES.length; i++) {
                final int state = STATES[i];
                ActionBarMenuSubItem item = ActionBarMenuItem.addItem(windowLayout, 0, LocaleController.formatString(R.string.GhostOverrideTyping, AyuGhostExtras.overrideLabel(state)), true, resourcesProvider);
                item.setOnClickListener(view -> {
                    AyuGhostPreferences.setTypingOverride(chatId, state);
                    updateItems();
                });
                typingItems[i] = item;
            }
        }

        if (withLive) {
            if (!liveOnly) {
                addGap(resourcesProvider);
            }
            for (int i = 0; i < STATES.length; i++) {
                final int state = STATES[i];
                ActionBarMenuSubItem item = ActionBarMenuItem.addItem(windowLayout, 0, LocaleController.formatString(R.string.GhostOverrideLive, GhostExtrasHelper.overrideLabel(state)), true, resourcesProvider);
                item.setOnClickListener(view -> {
                    GhostExtrasHelper.setLiveOverride(chatId, state);
                    updateItems();
                });
                liveItems[i] = item;
            }
        }

        if (dialogId != 0 && !DialogObject.isEncryptedDialog(dialogId)) {
            final int account = fragment.getCurrentAccount();
            if (AyuGhostExtras.isReadHidden(account, dialogId)) {
                addGap(resourcesProvider);
                ActionBarMenuSubItem markRead = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_markread, getString(R.string.GhostMarkChatAsRead), false, resourcesProvider);
                markRead.setOnClickListener(view -> {
                    if (AyuGhostExtras.readFeedbackEnabled()) {
                        AyuGhostExtras.markDialogAsRead(account, dialogId, 0, readOk -> AyuGhostExtras.showReadFeedback(fragment, readOk, getString(R.string.GhostMarkChatAsReadDone)));
                    } else {
                        AyuGhostExtras.markDialogAsRead(account, dialogId);
                        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, getString(R.string.GhostMarkChatAsReadDone)).show();
                    }
                    if (swipeBackLayout != null) {
                        swipeBackLayout.closeForeground();
                    }
                });
            }
        }
        updateChecks();
    }

    private void addGap(Theme.ResourcesProvider resourcesProvider) {
        windowLayout.addView(new ActionBarPopupWindow.GapView(windowLayout.getContext(), resourcesProvider), org.telegram.ui.Components.LayoutHelper.createLinear(org.telegram.ui.Components.LayoutHelper.MATCH_PARENT, 8));
    }

    private void updateChecks() {
        int read = AyuGhostPreferences.getReadOverride(chatId);
        int typing = AyuGhostPreferences.getTypingOverride(chatId);
        int live = GhostExtrasHelper.getLiveOverride(chatId);
        for (int i = 0; i < STATES.length; i++) {
            if (readItems[i] != null) readItems[i].setChecked(STATES[i] == read);
            if (typingItems[i] != null) typingItems[i].setChecked(STATES[i] == typing);
            if (liveItems[i] != null) liveItems[i].setChecked(STATES[i] == live);
        }
    }

    public void updateItems() {
        updateChecks();
        com.radolyn.ayugram.utils.AyuState.setAllowReadPacket(false, -1);
        // chat list / header ghost marks follow the per-chat overrides
        AyuGhostExtras.notifyGhostChanged(UserConfig.selectedAccount);
    }
}
