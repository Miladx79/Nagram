package tw.nekomimi.nekogram.settings;

import org.telegram.tlgen.*;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.radolyn.ayugram.utils.AyuGhostExtras;
import com.radolyn.ayugram.utils.AyuGhostPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;

import tw.nekomimi.nekogram.ui.cells.FiltersChatCell;
import xyz.nextalone.nagram.helper.GhostExtrasHelper;

/**
 * Ghost mode per-chat overrides: every chat with a read, typing or live override, to edit or remove,
 * plus "Add chat". Ported from entinyGram's GhostChatOverridesSettingsActivity (GPL-3.0).
 */
public class GhostChatOverridesActivity extends BaseNekoSettingsActivity {

    private static final int TYPE_CHAT = 100;

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    private ArrayList<Long> keys = new ArrayList<>();
    private int headerRow;
    private int chatsStartRow;
    private int chatsEndRow;
    private int infoRow;
    private int addRow;
    private int addInfoRow;

    @Override
    protected void updateRows() {
        super.updateRows();
        keys = AyuGhostPreferences.getOverriddenKeys();
        if (!keys.isEmpty()) {
            headerRow = rowCount++;
            chatsStartRow = rowCount;
            rowCount += keys.size();
            chatsEndRow = rowCount;
            infoRow = rowCount++;
        } else {
            headerRow = -1;
            chatsStartRow = -1;
            chatsEndRow = -1;
            infoRow = rowCount++;
        }
        addRow = rowCount++;
        addInfoRow = rowCount++;
    }

    @SuppressLint("NotifyDataSetChanged")
    private void refresh() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    /**
     * Overrides are stored under the absolute chat / user / secret chat id, so find which one it is,
     * preferring a chat that is in the chat list.
     */
    private long resolveDialogId(long key) {
        MessagesController controller = getMessagesController();
        if (controller.dialogs_dict.get(key) != null) return key;
        if (controller.dialogs_dict.get(-key) != null) return -key;
        if (key <= Integer.MAX_VALUE && controller.getEncryptedChat((int) key) != null) {
            return DialogObject.makeEncryptedDialogId(key);
        }
        if (controller.getUser(key) != null) return key;
        if (controller.getChat(key) != null) return -key;
        return key;
    }

    private String dialogName(long dialogId) {
        MessagesController controller = getMessagesController();
        if (DialogObject.isEncryptedDialog(dialogId)) {
            TLRPC.EncryptedChat encryptedChat = controller.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
            if (encryptedChat != null) {
                TLGen_User user = controller.getUser(encryptedChat.user_id);
                if (user != null) return UserObject.getUserName(user);
            }
        } else if (dialogId > 0) {
            TLGen_User user = controller.getUser(dialogId);
            if (user != null) return UserObject.getUserName(user);
        } else {
            TLGen_Chat chat = controller.getChat(-dialogId);
            if (chat != null && !TextUtils.isEmpty(chat.title)) return chat.title;
        }
        return "ID " + Math.abs(dialogId);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == addRow) {
            presentFragment(createPickerActivity());
        } else if (position >= chatsStartRow && position < chatsEndRow) {
            int index = position - chatsStartRow;
            if (index < 0 || index >= keys.size()) return;
            long key = keys.get(index);
            long dialogId = resolveDialogId(key);
            ItemOptions options = ItemOptions.makeOptions(this, view);
            options.add(R.drawable.msg_edit, getString(R.string.Edit), () ->
                    AyuGhostExtras.showChatOverridesDialog(this, currentAccount, dialogId, this::refresh));
            options.add(R.drawable.msg_delete, getString(R.string.Delete), true, () -> {
                AyuGhostPreferences.clearReadTypingOverrides(key);
                GhostExtrasHelper.setLiveOverride(key, GhostExtrasHelper.OVERRIDE_DEFAULT);
                AyuGhostExtras.notifyGhostChanged(currentAccount);
                refresh();
                BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.GhostOverridesRemoved)).show();
            });
            options.show();
        }
    }

    private DialogsActivity createPickerActivity() {
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putBoolean("canSelectTopics", false);
        args.putBoolean("allowSwitchAccount", false);
        args.putBoolean("checkCanWrite", false);
        DialogsActivity dialogsActivity = new DialogsActivity(args);
        dialogsActivity.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            if (dids != null && !dids.isEmpty()) {
                long dialogId = ((MessagesStorage.TopicKey) dids.get(0)).dialogId;
                dialogsActivity.finishFragment();
                if (dialogId != 0 && dialogId != getUserConfig().getClientUserId()) {
                    // wait for the picker to close before showing the dialog on this page
                    AndroidUtilities.runOnUIThread(() -> AyuGhostExtras.showChatOverridesDialog(this, currentAccount, dialogId, this::refresh), 300);
                }
            }
            return true;
        });
        return dialogsActivity;
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.GhostOverrides);
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int type = holder.getItemViewType();
            return type == TYPE_CHAT || type == TYPE_TEXT;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == TYPE_CHAT) {
                FiltersChatCell chatCell = new FiltersChatCell(mContext);
                applyRowBackground(chatCell);
                chatCell.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new RecyclerListView.Holder(chatCell);
            }
            return super.onCreateViewHolder(parent, viewType);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_HEADER:
                    ((HeaderCell) holder.itemView).setText(getString(R.string.GhostOverrides));
                    break;
                case TYPE_CHAT: {
                    int index = position - chatsStartRow;
                    if (index < 0 || index >= keys.size()) break;
                    long dialogId = resolveDialogId(keys.get(index));
                    long cellId = DialogObject.isEncryptedDialog(dialogId) ? 0 : dialogId;
                    ((FiltersChatCell) holder.itemView).setShadowBannedPeer(cellId, dialogName(dialogId), AyuGhostExtras.overrideSummary(dialogId), position + 1 < chatsEndRow);
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    TextInfoPrivacyCell infoCell = (TextInfoPrivacyCell) holder.itemView;
                    infoCell.setBackground(Theme.getThemedDrawable(mContext, position == addInfoRow ? R.drawable.greydivider_bottom : R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    if (position == infoRow) {
                        infoCell.setText(getString(keys.isEmpty() ? R.string.GhostOverridesEmpty : R.string.GhostOverridesInfo));
                    } else {
                        infoCell.setText(getString(R.string.GhostOverridesHint));
                    }
                    break;
                }
                case TYPE_TEXT: {
                    TextCell textCell = (TextCell) holder.itemView;
                    textCell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                    textCell.setTextAndIcon(getString(R.string.GhostOverridesAdd), R.drawable.msg_add, false);
                    break;
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == headerRow) return TYPE_HEADER;
            if (position >= chatsStartRow && position < chatsEndRow) return TYPE_CHAT;
            if (position == addRow) return TYPE_TEXT;
            return TYPE_INFO_PRIVACY;
        }
    }
}
