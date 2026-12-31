package com.radolyn.ayugram.ui;

import org.telegram.tlgen.*;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.radolyn.ayugram.messages.AyuArchive;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * The global "Deleted and edited" screen, based on ArchiveCacheActivity:
 * chats with saved deleted messages or edit history, All / Deleted / Edit history chips,
 * search, JSON export, select all and deletion of the chosen chats' archive.
 */
public class AyuArchiveActivity extends BaseFragment {
    public static final int TAB_ALL = 0;
    public static final int TAB_DELETED = 1;
    public static final int TAB_EDITED = 2;
    private static final int MENU_SELECT_ALL = 1;
    private static final int MENU_CLEAR = 2;
    private static final int MENU_SEARCH = 3;
    private static final int MENU_EXPORT = 4;

    private static class Merged {
        final long dialogId;
        final AyuArchive.DialogStat deleted;
        final AyuArchive.DialogStat edited;

        Merged(long dialogId, AyuArchive.DialogStat deleted, AyuArchive.DialogStat edited) {
            this.dialogId = dialogId;
            this.deleted = deleted;
            this.edited = edited;
        }

        AyuArchive.DialogStat stat(int tab) {
            if (tab == TAB_DELETED) {
                return deleted;
            }
            if (tab == TAB_EDITED) {
                return edited;
            }
            if (deleted != null && edited != null) {
                return deleted.lastDate >= edited.lastDate ? deleted : edited;
            }
            return deleted != null ? deleted : edited;
        }

        int count(int tab) {
            int d = deleted != null ? deleted.count : 0;
            int e = edited != null ? edited.count : 0;
            if (tab == TAB_DELETED) {
                return d;
            }
            if (tab == TAB_EDITED) {
                return e;
            }
            return d + e;
        }
    }

    private int tab;
    private List<Merged> all = new ArrayList<>();
    private List<Merged> stats = new ArrayList<>();
    private ChipsRow chips;
    private boolean loading = true;
    /** True once the first load finished: later reloads (returning from a chat) keep the rows on screen instead of blanking the list. */
    private boolean loadedOnce;
    /** Scroll anchor kept by chat id, so the list returns to the same chat even when a reload reorders or recounts rows. */
    private long anchorDialogId;
    private int anchorOffset;
    private int anchorTab = -1;
    private LinearLayoutManager layoutManager;
    private boolean clearing;
    private boolean selecting;
    private final LinkedHashSet<Long> selected = new LinkedHashSet<>();
    private RecyclerListView listView;
    private ArchiveAdapter adapter;
    private TextView emptyView;

    public AyuArchiveActivity() {
        this(TAB_ALL);
    }

    public AyuArchiveActivity(int tab) {
        this.tab = tab;
    }

    private String categoryTitle() {
        if (tab == TAB_DELETED) {
            return LocaleController.getString(R.string.AyuArchiveDeletedCategory);
        }
        if (tab == TAB_EDITED) {
            return LocaleController.getString(R.string.AyuArchiveEditsCategory);
        }
        return LocaleController.getString(R.string.AyuArchiveTitle);
    }

    private void applyTab() {
        ArrayList<Merged> filtered = new ArrayList<>();
        int withDeleted = 0;
        int withEdits = 0;
        for (Merged item : all) {
            if (item.count(tab) > 0) {
                filtered.add(item);
            }
            if (item.deleted != null) {
                withDeleted++;
            }
            if (item.edited != null) {
                withEdits++;
            }
        }
        stats = filtered;
        if (chips != null) {
            chips.bind(Arrays.asList(
                    LocaleController.getString(R.string.AyuArchiveAll) + " (" + all.size() + ")",
                    LocaleController.getString(R.string.AyuArchiveDeletedCategory) + " (" + withDeleted + ")",
                    LocaleController.getString(R.string.AyuArchiveEditsCategory) + " (" + withEdits + ")"
            ), tab, index -> {
                if (index == tab) {
                    return;
                }
                tab = index;
                anchorTab = -1;
                cancelSelection();
                if (actionBar != null) {
                    actionBar.setTitle(categoryTitle());
                }
                applyTab();
                refreshRows();
                if (listView != null) {
                    listView.scrollToPosition(0);
                }
            });
        }
    }

    /** Remembers the first visible chat and its pixel offset for the current tab. */
    private void saveAnchor() {
        if (layoutManager == null || listView == null || stats.isEmpty()) {
            return;
        }
        int first = layoutManager.findFirstVisibleItemPosition();
        if (first == RecyclerView.NO_POSITION || first >= stats.size()) {
            return;
        }
        View view = layoutManager.findViewByPosition(first);
        anchorDialogId = stats.get(first).dialogId;
        anchorOffset = view != null ? view.getTop() - listView.getPaddingTop() : 0;
        anchorTab = tab;
    }

    /** Scrolls back to the saved chat (or the row now at its old place if it disappeared). */
    private void restoreAnchor(int fallbackPosition) {
        if (layoutManager == null || anchorTab != tab || stats.isEmpty()) {
            return;
        }
        int position = -1;
        for (int i = 0; i < stats.size(); i++) {
            if (stats.get(i).dialogId == anchorDialogId) {
                position = i;
                break;
            }
        }
        if (position < 0) {
            if (fallbackPosition < 0) {
                return;
            }
            position = Math.min(fallbackPosition, stats.size() - 1);
        }
        layoutManager.scrollToPositionWithOffset(position, anchorOffset);
    }

    private String dialogTitle(long id) {
        if (id == 0L || id == getUserConfig().getClientUserId()) {
            return LocaleController.getString(R.string.SavedMessages);
        }
        TLGen_User user = id > 0 ? getMessagesController().getUser(id) : null;
        if (user != null) {
            return UserObject.getUserName(user);
        }
        TLGen_Chat chat = id < 0 ? getMessagesController().getChat(-id) : null;
        if (chat != null) {
            return chat.title;
        }
        return "ID " + id;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshStats();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (selecting) {
            if (invoked) {
                cancelSelection();
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(categoryTitle());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    if (selecting) {
                        cancelSelection();
                    } else {
                        finishFragment();
                    }
                } else if (id == MENU_SEARCH) {
                    presentFragment(new AyuArchiveSearchActivity());
                } else if (id == MENU_EXPORT) {
                    AyuArchive.export(AyuArchiveActivity.this);
                } else if (id == MENU_SELECT_ALL) {
                    selectAll();
                } else if (id == MENU_CLEAR) {
                    confirmClear();
                }
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        menu.addItem(MENU_SEARCH, R.drawable.outline_header_search).setContentDescription(LocaleController.getString(R.string.Search));
        ActionBarMenuItem other = menu.addItem(0, R.drawable.ic_ab_other);
        other.setContentDescription(LocaleController.getString(R.string.AccDescrMoreOptions));
        other.addSubItem(MENU_SELECT_ALL, R.drawable.msg_select, LocaleController.getString(R.string.SelectAll));
        other.addSubItem(MENU_EXPORT, R.drawable.msg_shareout, LocaleController.getString(R.string.AyuArchiveExport));
        other.addSubItem(MENU_CLEAR, R.drawable.msg_delete, LocaleController.getString(R.string.Delete)).setColors(Theme.getColor(Theme.key_text_RedRegular), Theme.getColor(Theme.key_text_RedRegular));

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        listView = new RecyclerListView(context);
        listView.setLayoutManager(layoutManager = new LinearLayoutManager(context));
        listView.setVerticalScrollBarEnabled(false);
        listView.setClipToPadding(false);
        adapter = new ArchiveAdapter(context);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= stats.size()) {
                return;
            }
            Merged item = stats.get(position);
            if (selecting) {
                toggleSelection(item.dialogId);
            } else {
                openArchive(item);
            }
        });
        listView.setOnItemLongClickListener((view, position) -> {
            if (position >= 0 && position < stats.size()) {
                selecting = true;
                selected.add(stats.get(position).dialogId);
                refreshRows();
            }
            return true;
        });
        chips = new ChipsRow(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(chips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52));
        column.addView(listView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
        root.addView(column, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        applyTab();

        emptyView = new TextView(context);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        emptyView.setPadding(AndroidUtilities.dp(32), AndroidUtilities.dp(24), AndroidUtilities.dp(32), AndroidUtilities.dp(24));
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
        fragmentView = root;
        refreshRows();
        if (loadedOnce) {
            // view rebuilt (theme change / activity recreation): data is kept, put the list back where it was
            restoreAnchor(-1);
        }
        return root;
    }

    @Override
    public void onPause() {
        super.onPause();
        saveAnchor();
    }

    @Override
    public void clearViews() {
        saveAnchor();
        super.clearViews();
        layoutManager = null;
    }

    private void refreshStats() {
        if (!loadedOnce) {
            loading = true;
            refreshRows();
        }
        long userId = getUserConfig().getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            List<AyuArchive.DialogStat> deleted = null;
            List<AyuArchive.DialogStat> edits = null;
            boolean failed = false;
            try {
                deleted = AyuArchive.loadStats(userId, false);
                edits = AyuArchive.loadStats(userId, true);
            } catch (Exception e) {
                failed = true;
            }
            List<AyuArchive.DialogStat> finalDeleted = deleted;
            List<AyuArchive.DialogStat> finalEdits = edits;
            boolean finalFailed = failed;
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished) {
                    return;
                }
                saveAnchor();
                int oldFirst = layoutManager != null && anchorTab == tab ? layoutManager.findFirstVisibleItemPosition() : -1;
                if (finalFailed) {
                    BulletinFactory.of(this).createErrorBulletin(LocaleController.getString(R.string.ErrorOccurred)).show();
                } else {
                    Map<Long, AyuArchive.DialogStat> deletedById = AyuArchive.byDialog(finalDeleted);
                    Map<Long, AyuArchive.DialogStat> editedById = AyuArchive.byDialog(finalEdits);
                    LinkedHashSet<Long> ids = new LinkedHashSet<>(deletedById.keySet());
                    ids.addAll(editedById.keySet());
                    ArrayList<Merged> merged = new ArrayList<>();
                    for (Long id : ids) {
                        merged.add(new Merged(id, deletedById.get(id), editedById.get(id)));
                    }
                    merged.sort((a, b) -> {
                        AyuArchive.DialogStat sa = a.stat(TAB_ALL);
                        AyuArchive.DialogStat sb = b.stat(TAB_ALL);
                        return Long.compare(sb != null ? sb.lastDate : 0L, sa != null ? sa.lastDate : 0L);
                    });
                    all = merged;
                    applyTab();
                }
                HashSet<Long> visible = new HashSet<>();
                for (Merged item : stats) {
                    visible.add(item.dialogId);
                }
                selected.retainAll(visible);
                loading = false;
                loadedOnce = true;
                refreshRows();
                restoreAnchor(oldFirst);
            });
        });
    }

    private void refreshRows() {
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        if (emptyView != null) {
            emptyView.setText(loading ? LocaleController.getString(R.string.AyuArchiveCalculating) : LocaleController.formatString(R.string.AyuArchiveEntriesShort, 0));
            emptyView.setVisibility(loading || stats.isEmpty() ? View.VISIBLE : View.GONE);
        }
        if (actionBar != null) {
            actionBar.setSubtitle(selecting ? String.valueOf(selected.size()) : null);
        }
    }

    /** opens the chat's archive; here deleted messages open the chat's deleted list and edit history opens the chat at the latest edited message. */
    private void openArchive(Merged item) {
        boolean showEdits;
        if (tab == TAB_EDITED) {
            showEdits = true;
        } else if (tab == TAB_DELETED) {
            showEdits = false;
        } else {
            showEdits = item.deleted == null;
        }
        if (!showEdits) {
            presentFragment(new AyuViewDeleted(item.dialogId));
            return;
        }
        long did = item.dialogId;
        Bundle args = new Bundle();
        if (DialogObject.isEncryptedDialog(did)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(did));
        } else if (DialogObject.isUserDialog(did)) {
            args.putLong("user_id", did == 0L ? getUserConfig().getClientUserId() : did);
        } else {
            TLGen_Chat chat = getMessagesController().getChat(-did);
            if (chat != null && chat.migrated_to != null) {
                args.putLong("migrated_to", did);
                did = -chat.migrated_to.channel_id;
            }
            args.putLong("chat_id", -did);
        }
        if (item.edited != null && item.edited.latestMessageId > 0) {
            args.putInt("message_id", item.edited.latestMessageId);
        }
        presentFragment(new ChatActivity(args));
    }

    private void toggleSelection(long dialogId) {
        if (!selected.add(dialogId)) {
            selected.remove(dialogId);
        }
        if (selected.isEmpty()) {
            selecting = false;
        }
        refreshRows();
    }

    private void selectAll() {
        if (stats.isEmpty()) {
            return;
        }
        if (selecting && selected.size() == stats.size()) {
            cancelSelection();
        } else {
            selecting = true;
            selected.clear();
            for (Merged item : stats) {
                selected.add(item.dialogId);
            }
            refreshRows();
        }
    }

    private void cancelSelection() {
        selecting = false;
        selected.clear();
        refreshRows();
    }

    private void confirmClear() {
        if (clearing || stats.isEmpty()) {
            return;
        }
        ArrayList<Long> ids = new ArrayList<>();
        if (selecting) {
            ids.addAll(selected);
        } else {
            for (Merged item : stats) {
                ids.add(item.dialogId);
            }
        }
        if (ids.isEmpty() || getParentActivity() == null) {
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(getParentActivity())
                .setTitle(LocaleController.getString(R.string.AyuArchiveClearAll))
                .setMessage(categoryTitle() + " — " + ids.size())
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .setPositiveButton(LocaleController.getString(R.string.Delete), (d, w) -> clearDialogs(ids))
                .create();
        showDialog(dialog);
    }

    private void clearDialogs(List<Long> ids) {
        clearing = true;
        refreshRows();
        Runnable done = () -> {
            clearing = false;
            cancelSelection();
            if (!isFinished) {
                refreshStats();
                BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_delete, LocaleController.getString(R.string.AyuArchiveClearAllDone)).show();
            }
        };
        boolean deleted = tab != TAB_EDITED;
        boolean edited = tab != TAB_DELETED;
        AyuArchive.clearDialogs(currentAccount, ids, deleted, edited, done);
    }

    private CharSequence previewText(AyuArchive.DialogStat stat, boolean edited) {
        String body = stat.preview;
        if (TextUtils.isEmpty(body) || edited) {
            return body;
        }
        TLGen_Chat chat = stat.dialogId < 0 ? getMessagesController().getChat(-stat.dialogId) : null;
        if (chat == null || ChatObject.isChannelAndNotMegaGroup(chat)) {
            return body;
        }
        long fromId = stat.latestFromId;
        String name = "";
        if (fromId == getUserConfig().getClientUserId()) {
            name = LocaleController.getString(R.string.FromYou);
        } else if (fromId > 0) {
            TLGen_User user = getMessagesController().getUser(fromId);
            name = user != null ? UserObject.getUserName(user) : "";
        } else if (fromId < 0) {
            TLGen_Chat from = getMessagesController().getChat(-fromId);
            name = from != null ? from.title : "";
        }
        return TextUtils.isEmpty(name) ? body : name + ": " + body;
    }

    private CharSequence lastTimeLabel(Context context, long date) {
        if (date <= 0L) {
            return "";
        }
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(date * 1000L);
        if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)) {
            String pattern = DateFormat.is24HourFormat(context) ? "HH:mm:ss" : "h:mm:ss a";
            return new SimpleDateFormat(pattern, LocaleController.getInstance().getCurrentLocale()).format(new Date(date * 1000L));
        }
        return LocaleController.stringForMessageListDate(date);
    }

    private class ArchiveAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        ArchiveAdapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return loading || stats.isEmpty() ? 0 : stats.size();
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ArchiveRow row = new ArchiveRow(context);
            row.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(row);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Merged item = stats.get(position);
            ((ArchiveRow) holder.itemView).bind(item, selecting, selected.contains(item.dialogId));
        }
    }

    private class ArchiveRow extends LinearLayout {
        private final BackupImageView avatar;
        private final CheckBox2 checkbox;
        private final TextView title;
        private final TextView time;
        private final TextView preview;
        private final TextView count;

        ArchiveRow(Context context) {
            super(context);
            setOrientation(VERTICAL);
            avatar = new BackupImageView(context);
            avatar.setRoundRadius(AndroidUtilities.dp(28));
            checkbox = new CheckBox2(context, 21, null);
            checkbox.setColor(-1, Theme.key_windowBackgroundWhite, Theme.key_checkboxCheck);
            checkbox.setVisibility(View.GONE);
            title = new TextView(context);
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            title.setTypeface(AndroidUtilities.bold());
            title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            title.setMaxLines(1);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            time = new TextView(context);
            time.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            time.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            time.setMaxLines(1);
            time.setGravity(Gravity.END);
            preview = new TextView(context);
            preview.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            preview.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            preview.setMaxLines(1);
            preview.setSingleLine(true);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            count = new TextView(context);
            count.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            count.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            count.setGravity(Gravity.CENTER);
            count.setMinWidth(AndroidUtilities.dp(24));
            count.setPadding(AndroidUtilities.dp(7), 0, AndroidUtilities.dp(7), 0);
            count.setBackground(Theme.createRoundRectDrawable(AndroidUtilities.dp(12), Theme.getColor(Theme.key_windowBackgroundGray)));

            LinearLayout line = new LinearLayout(context);
            line.setOrientation(HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(8), AndroidUtilities.dp(16), AndroidUtilities.dp(8));
            line.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ALL));
            FrameLayout avatarFrame = new FrameLayout(context);
            avatarFrame.addView(avatar, LayoutHelper.createFrame(56, 56));
            avatarFrame.addView(checkbox, LayoutHelper.createFrame(26, 26, Gravity.CENTER));
            line.addView(avatarFrame, LayoutHelper.createLinear(56, 56));

            LinearLayout content = new LinearLayout(context);
            content.setOrientation(VERTICAL);
            LinearLayout heading = new LinearLayout(context);
            heading.setOrientation(HORIZONTAL);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            heading.addView(title, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
            heading.addView(time, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 8, 0, 0, 0));
            content.addView(heading, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            LinearLayout details = new LinearLayout(context);
            details.setOrientation(HORIZONTAL);
            details.setGravity(Gravity.CENTER_VERTICAL);
            details.addView(preview, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
            details.addView(count, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 24, 0f, 8, 0, 0, 0));
            content.addView(details, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 2, 0, 0, 0));
            line.addView(content, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 12, 0, 0, 0));
            addView(line, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            View divider = new View(context);
            divider.setBackgroundColor(Theme.getColor(Theme.key_divider));
            addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 0f, 84, 0, 0, 0));
        }

        void bind(Merged item, boolean selecting, boolean isSelected) {
            AyuArchive.DialogStat stat = item.stat(tab);
            if (stat == null) {
                return;
            }
            boolean statEdited = stat == item.edited;
            TLObject peer = null;
            if (stat.dialogId > 0) {
                peer = getMessagesController().getUser(stat.dialogId);
            } else if (stat.dialogId < 0) {
                peer = getMessagesController().getChat(-stat.dialogId);
            }
            AvatarDrawable drawable = new AvatarDrawable();
            if (peer instanceof TLGen_User) {
                drawable.setInfo(currentAccount, (TLGen_User) peer);
            } else if (peer instanceof TLGen_Chat) {
                drawable.setInfo(currentAccount, (TLGen_Chat) peer);
            } else {
                drawable.setInfo(stat.dialogId, dialogTitle(stat.dialogId), null);
            }
            avatar.setForUserOrChat(peer, drawable);
            title.setText(dialogTitle(stat.dialogId));
            time.setText(lastTimeLabel(getContext(), stat.lastDate));
            preview.setText(previewText(stat, statEdited));
            count.setText(String.valueOf(item.count(tab)));
            checkbox.setVisibility(selecting ? View.VISIBLE : View.GONE);
            checkbox.setChecked(isSelected, false);
            count.setVisibility(selecting ? View.GONE : View.VISIBLE);
        }
    }

    /** ChipsRow. */
    private static class ChipsRow extends HorizontalScrollView {
        private final LinearLayout row;

        interface OnSelect {
            void run(int index);
        }

        ChipsRow(Context context) {
            super(context);
            setHorizontalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(8), AndroidUtilities.dp(12), AndroidUtilities.dp(8));
            addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        }

        void bind(List<String> labels, int selectedIndex, OnSelect onSelect) {
            row.removeAllViews();
            for (int index = 0; index < labels.size(); index++) {
                TextView chip = new TextView(getContext());
                chip.setText(labels.get(index));
                chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(AndroidUtilities.dp(14), 0, AndroidUtilities.dp(14), 0);
                boolean on = index == selectedIndex;
                chip.setTextColor(Theme.getColor(on ? Theme.key_windowBackgroundWhiteBlueText : Theme.key_windowBackgroundWhiteGrayText));
                GradientDrawable background = new GradientDrawable();
                background.setCornerRadius(AndroidUtilities.dp(18));
                background.setColor(on ? Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText), 0.15f) : 0);
                chip.setBackground(background);
                final int i = index;
                chip.setOnClickListener(v -> onSelect.run(i));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, AndroidUtilities.dp(36));
                lp.rightMargin = AndroidUtilities.dp(4);
                row.addView(chip, lp);
            }
        }
    }
}
