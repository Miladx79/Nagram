package com.radolyn.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.database.entities.DeletedMessageFull;
import com.radolyn.ayugram.messages.AyuMessagesController;
import com.radolyn.ayugram.proprietary.AyuMessageUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.ChatScrimPopupContainerLayout;
import org.telegram.ui.Components.MessageBackgroundDrawable;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SizeNotifierFrameLayout;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProviderThemed;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.ui.Components.chat.layouts.ChatActivitySideControlsButtonsLayout;
import org.telegram.ui.Components.inset.WindowInsetsStateHolder;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;

import kotlin.Unit;
import xyz.nextalone.nagram.helper.MessageHelper;
import tw.nekomimi.nekogram.transtale.Translator;
import tw.nekomimi.nekogram.ui.MessageDetailsActivity;
import tw.nekomimi.nekogram.ui.NekoDelegateFragment;
import tw.nekomimi.nekogram.ui.cells.NekoMessageCell;

public class AyuViewDeleted extends NekoDelegateFragment {
    private static final int OPTION_SHOW_IN_CHAT = 1;
    private static final int OPTION_DELETE_FROM_DATABASE = 2;
    private static final int OPTION_COPY = 3;
    private static final int OPTION_COPY_PHOTO = 4;
    private static final int OPTION_COPY_PHOTO_AS_STICKER = 5;
    private static final int OPTION_DETAILS = 6;
    private static final int OPTION_SAVE_TO_GALLERY = 7;
    private static final int OPTION_SAVE_TO_DOWNLOADS = 8;
    private static final int OPTION_TRANSLATE = 9;
    // multi-select action mode (ids of the action mode menu; the normal menu only uses 0 for search)
    private static final int ACTION_COPY = 101;
    private static final int ACTION_DELETE = 102;
    private static final int ACTION_OTHER = 103;
    private static final int ACTION_SELECT_ALL = 104;
    private static final int ACTION_TRANSLATE = 105;
    private final long dialogId;
    private final boolean isEncrypted;
    private final ArrayList<DeletedMessageFull> deletedMessages = new ArrayList<>();
    private final ArrayList<DeletedMessageFull> filteredMessages = new ArrayList<>();
    private final ArrayList<MessageObject> messageObjects = new ArrayList<>();
    private final SparseArray<DeletedMessageFull> messageIdMap = new SparseArray<>();
    private final int pageSize = 50;
    private final int pageSizeEncrypted = Integer.MAX_VALUE;
    private int rowCount;
    private RecyclerListView listView;
    private LinearLayoutManager layoutManager;
    private ChatActivitySideControlsButtonsLayout sideControlsButtonsLayout;
    private boolean pagedownButtonManuallyHidden;
    private boolean loading;
    private boolean noMoreOlder;
    private int oldestId = Integer.MAX_VALUE;
    private ActionBarPopupWindow scrimPopupWindow;
    private ChatActionCell floatingDateView;
    private TextView emptyView;
    private Runnable showEmptyViewRunnable;
    private ActionBarMenuItem searchItem;
    private String searchQuery = "";
    private AnimatorSet floatingDateAnimation;
    private boolean scrollingFloatingDate;
    private final Runnable updateFloatingDateRunnable = this::updateFloatingDateView;
    /** Selected deleted messages, by message id (stable across inserts/removals while the list changes). */
    private final LinkedHashSet<Integer> selectedIds = new LinkedHashSet<>();
    private boolean selecting;
    private AnimatedTextView selectedCountTextView;
    private ActionBar selectionActionBar;
    private org.telegram.ui.ActionBar.ActionBarMenuSubItem translateSubItem;
    /** Message objects whose text changed (bulk translate) and must be re-laid out on the next bind. */
    private final HashSet<MessageObject> needsRelayout = new HashSet<>();
    private int lastLongPressMessageId;
    private long lastLongPressTime;
    private final WindowInsetsStateHolder windowInsetsStateHolder = new WindowInsetsStateHolder(this::checkInsets);

    public AyuViewDeleted(long dialogId) {
        this.dialogId = dialogId;
        this.isEncrypted = DialogObject.isEncryptedDialog(dialogId);
    }

    /** Nagram test21: opened from a reply to a deleted message, scrolls to that saved message when it is in the loaded page. */
    private int targetMessageId;

    public AyuViewDeleted(long dialogId, int targetMessageId) {
        this(dialogId);
        this.targetMessageId = targetMessageId;
    }

    private void checkInsets() {
        if (listView != null) {
            applyMessageListNavigationBarInset(listView, windowInsetsStateHolder.getCurrentNavigationBarInset());
        }
        updatePagedownButtonPosition();
    }

    @Override
    protected int getBulletinBottomOffset() {
        return windowInsetsStateHolder.getCurrentNavigationBarInset();
    }

    private void updatePagedownButtonPosition() {
        if (sideControlsButtonsLayout == null) {
            return;
        }
        ViewGroup.LayoutParams lp = sideControlsButtonsLayout.getLayoutParams();
        if (!(lp instanceof ViewGroup.MarginLayoutParams params)) {
            return;
        }
        int bottomMargin = windowInsetsStateHolder.getCurrentNavigationBarInset() + dp(16);
        if (params.bottomMargin != bottomMargin) {
            params.bottomMargin = bottomMargin;
            sideControlsButtonsLayout.setLayoutParams(params);
        }
    }

    private void updatePagedownButtonVisibility(boolean animated) {
        if (sideControlsButtonsLayout == null || listView == null) {
            return;
        }
        boolean canScrollDown = rowCount > 0 && listView.canScrollVertically(1);
        if (!canScrollDown) {
            pagedownButtonManuallyHidden = false;
        }
        boolean show = canScrollDown && !pagedownButtonManuallyHidden;
        sideControlsButtonsLayout.showButton(ChatActivitySideControlsButtonsLayout.BUTTON_PAGE_DOWN, show, animated);
    }

    private void onPageDownClicked() {
        if (listView == null || rowCount <= 0) {
            return;
        }
        pagedownButtonManuallyHidden = true;
        updatePagedownButtonVisibility(true);
        listView.smoothScrollToPosition(rowCount - 1);
    }

    private final RecyclerView.OnScrollListener listScrollListener = new RecyclerView.OnScrollListener() {
        @Override
        public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
            if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                pagedownButtonManuallyHidden = false;
                scrollingFloatingDate = true;
                updateFloatingDateView();
                showFloatingDateView();
            } else if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                pagedownButtonManuallyHidden = false;
                scrollingFloatingDate = false;
                hideFloatingDateView(true);
            }
            updatePagedownButtonVisibility(true);
            updateVisibleMessageCells();
        }

        @Override
        public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
            if (!loading && !noMoreOlder) {
                int first = layoutManager.findFirstVisibleItemPosition();
                if (first <= 2 && !isEncrypted) {
                    loadOlder();
                }
            }
            updateFloatingDateView();
            updatePagedownButtonVisibility(true);
            updateVisibleMessageCells();
        }
    };

    private static boolean hasContent(DeletedMessageFull messageFull) {
        return messageFull != null && messageFull.message != null && (!TextUtils.isEmpty(messageFull.message.text) || !TextUtils.isEmpty(messageFull.message.mediaPath) || messageFull.message.documentSerialized != null);
    }

    private void updateVisibleMessageCells() {
        if (listView != null) {
            updateVisibleChatMessageCells(listView);
        }
    }

    private void reloadDeletedMessages(Runnable onComplete) {
        long userId = getUserConfig().getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            List<DeletedMessageFull> latest = AyuMessagesController.getInstance().getLatestMessages(userId, dialogId, isEncrypted ? pageSizeEncrypted : pageSize);
            if (latest == null) {
                latest = new ArrayList<>();
            }
            // test24: cursor and end come from the raw page, so rows without content can't stop the paging
            int rawOldestId = Integer.MAX_VALUE;
            for (DeletedMessageFull m : latest) {
                if (m != null && m.message != null && m.message.messageId < rawOldestId) {
                    rawOldestId = m.message.messageId;
                }
            }
            final int rawOldestIdFinal = rawOldestId;
            final boolean rawEnd = isEncrypted || latest.size() < pageSize;
            if (!isEncrypted) {
                Collections.reverse(latest);
            }
            ArrayList<DeletedMessageFull> filtered = new ArrayList<>(latest.size());
            for (DeletedMessageFull m : latest) {
                if (hasContent(m)) {
                    filtered.add(m);
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                deletedMessages.clear();
                messageIdMap.clear();
                deletedMessages.addAll(filtered);
                for (int i = 0; i < filtered.size(); i++) {
                    DeletedMessageFull m = filtered.get(i);
                    messageIdMap.put(m.message.messageId, m);
                }
                applySearchFilter();
                oldestId = rawOldestIdFinal;
                noMoreOlder = rawEnd;
                if (onComplete != null) {
                    onComplete.run();
                }
                scheduleFillCheck();
            });
        });
    }

    private void updateDeletedMessages(ArrayList<Integer> messageIds) {
        if (messageIds.isEmpty()) {
            return;
        }
        long userId = getUserConfig().getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            List<DeletedMessageFull> loaded = AyuMessagesController.getInstance().getMessagesByIds(userId, dialogId, messageIds);
            SparseArray<DeletedMessageFull> loadedById = new SparseArray<>();
            ArrayList<DeletedMessageFull> added = new ArrayList<>(loaded == null ? 0 : loaded.size());
            if (loaded != null) {
                for (DeletedMessageFull message : loaded) {
                    loadedById.put(message.message.messageId, message);
                    if (hasContent(message)) {
                        added.add(message);
                    }
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (listView == null || listView.getAdapter() == null) {
                    return;
                }
                boolean wasAtBottom = !listView.canScrollVertically(1);
                RecyclerView.Adapter<?> adapter = listView.getAdapter();
                boolean changed = false;
                for (int messageId : messageIds) {
                    if (loadedById.indexOfKey(messageId) >= 0) {
                        continue;
                    }
                    DeletedMessageFull removed = messageIdMap.get(messageId);
                    if (removed == null) {
                        continue;
                    }
                    int position = filteredMessages.indexOf(removed);
                    if (position >= 0) {
                        filteredMessages.remove(position);
                        messageObjects.remove(position);
                        rowCount = filteredMessages.size();
                        adapter.notifyItemRemoved(position);
                    }
                    deletedMessages.remove(removed);
                    messageIdMap.remove(messageId);
                    invalidateCachedReplyReferences(messageId);
                    changed = true;
                }

                ArrayList<DeletedMessageFull> inserted = new ArrayList<>(added.size());
                for (DeletedMessageFull message : added) {
                    int messageId = message.message.messageId;
                    if (messageIdMap.get(messageId) != null) {
                        continue;
                    }
                    deletedMessages.add(findInsertPosition(deletedMessages, messageId), message);
                    messageIdMap.put(messageId, message);
                    inserted.add(message);
                }
                if (!inserted.isEmpty()) {
                    changed = true;
                }
                if (!changed) {
                    return;
                }

                for (DeletedMessageFull message : inserted) {
                    if (!matchesSearch(message)) {
                        continue;
                    }
                    int position = findInsertPosition(filteredMessages, message.message.messageId);
                    filteredMessages.add(position, message);
                    messageObjects.add(position, createMessageObject(message, true));
                    rowCount = filteredMessages.size();
                    adapter.notifyItemInserted(position);
                }
                if (!inserted.isEmpty()) {
                    for (int i = 0; i < messageObjects.size(); i++) {
                        MessageObject messageObject = messageObjects.get(i);
                        DeletedMessageFull full = filteredMessages.get(i);
                        if (messageObject == null || messageObject.replyMessageObject != null || full.message.replyMessageId == 0 || messageIdMap.get(full.message.replyMessageId) == null) {
                            continue;
                        }
                        messageObjects.set(i, createMessageObject(full, true));
                        adapter.notifyItemChanged(i);
                    }
                }
                updateEmptyView();
                if (selecting) {
                    updateSelectionUi(false);
                }
                if (wasAtBottom && rowCount > 0) {
                    listView.scrollToPosition(rowCount - 1);
                }
                listView.post(() -> {
                    updatePagedownButtonVisibility(false);
                    updateVisibleMessageCells();
                });
            });
        });
    }

    private int findInsertPosition(List<DeletedMessageFull> messages, int messageId) {
        int low = 0;
        int high = messages.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            int middleId = messages.get(middle).message.messageId;
            if (isEncrypted ? middleId > messageId : middleId < messageId) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    @Override
    public View createView(Context context) {
        var peer = getMessagesController().getUserOrChat(dialogId);
        String name;
        if (peer instanceof TLRPC.User) {
            name = ((TLRPC.User) peer).first_name;
        } else if (peer instanceof TLRPC.Chat) {
            name = ((TLRPC.Chat) peer).title;
        } else {
            name = getString(R.string.ViewDeleted);
        }

        // BackDrawable (not the ic_ab_back bitmap) so the action bar turns it into the X of the selection mode,
        // tinted with the action mode icon color the theme binds (a color filter would not tint a BackDrawable)
        actionBar.setBackButtonDrawable(new BackDrawable(false));
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(name);
        updateActionBarCount();
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    if (selecting) {
                        clearSelection();
                    } else {
                        finishFragment();
                    }
                } else if (id == ACTION_COPY) {
                    copySelected();
                } else if (id == ACTION_DELETE) {
                    confirmDeleteSelected();
                } else if (id == ACTION_SELECT_ALL) {
                    selectAll();
                } else if (id == ACTION_TRANSLATE) {
                    translateSelected();
                }
            }
        });

        ActionBarMenu menu = actionBar.createMenu();
        searchItem = menu.addItem(0, R.drawable.outline_header_search).setIsSearchField(true);
        searchItem.setSearchPaddingStart(12);
        searchItem.setSearchFieldHint(getString(R.string.Search));
        searchItem.setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override
            public void onSearchExpand() {
                searchItem.getSearchField().setText(searchQuery);
                searchItem.getSearchField().setSelection(searchItem.getSearchField().length());
            }

            @Override
            public void onSearchCollapse() {
                searchQuery = "";
                applySearchFilter();
            }

            @Override
            public void onTextChanged(EditText editText) {
                String newQuery = editText.getText().toString();
                if (!TextUtils.equals(searchQuery, newQuery)) {
                    searchQuery = newQuery;
                    applySearchFilter();
                }
            }

            @Override
            public void onSearchPressed(EditText editText) {
                searchQuery = editText.getText().toString();
                applySearchFilter();
            }
        });

        createSelectionActionMode();

        SizeNotifierFrameLayout frameLayout = new ScrimFrameLayout(context) {
            @Override
            protected boolean isActionBarVisible() {
                return false;
            }

            @Override
            protected boolean isStatusBarVisible() {
                return false;
            }

            @Override
            protected boolean useRootView() {
                return false;
            }
        };

        fragmentView = frameLayout;
        frameLayout.setOccupyStatusBar(false);
        frameLayout.setBackgroundImage(Theme.getCachedWallpaper(), Theme.isWallpaperMotion());
        ViewCompat.setOnApplyWindowInsetsListener(fragmentView, (v, insets) -> {
            windowInsetsStateHolder.setInsets(insets);
            return WindowInsetsCompat.CONSUMED;
        });
        int actionBarOffset = getGlassActionBarOffset();

        listView = new RecyclerListView(context) {
            @Override
            protected void dispatchDraw(Canvas canvas) {
                drawSelectionBackgrounds(this, canvas);
                super.dispatchDraw(canvas);
            }

            @Override
            public boolean drawChild(Canvas canvas, View child, long drawingTime) {
                boolean result = super.drawChild(canvas, child, drawingTime);
                // same as ChatActivity's chat list: the selection check circle is drawn by the list, left of the bubble
                if (child instanceof ChatMessageCell) {
                    ChatMessageCell cell = (ChatMessageCell) child;
                    if (child.getTranslationY() != 0) {
                        canvas.save();
                        canvas.translate(0, child.getTranslationY());
                    }
                    cell.drawCheckBox(canvas);
                    if (child.getTranslationY() != 0) {
                        canvas.restore();
                    }
                }
                return result;
            }
        };
        listView.setLayoutAnimation(null);

        layoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false);
        layoutManager.setStackFromEnd(true);

        listView.setLayoutManager(layoutManager);
        listView.setVerticalScrollBarEnabled(true);
        listView.setAdapter(new ListAdapter(context, UserConfig.selectedAccount));
        setupMessageListItemAnimator(listView);
        listView.setSelectorType(9);
        listView.setSelectorDrawableColor(0);
        applyGlassMessageListPadding(listView, 0);
        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP | Gravity.LEFT));

        listView.setOnItemClickListener((view, position, x, y) -> {
            if (!(view instanceof NekoMessageCell)) {
                return;
            }
            if (selecting) {
                toggleSelection(position);
            } else {
                createMenu(view, x, y, position);
            }
        });
        // long press = Telegram's message selection (the cell reports it too, see onMessageLongPress; handleLongPress dedupes)
        listView.setOnItemLongClickListener((view, position) -> view instanceof NekoMessageCell && handleLongPress(position));
        listView.addOnScrollListener(listScrollListener);

        floatingDateView = new ChatActionCell(context) {
            @Override
            public boolean isFloating() {
                return true;
            }
        };
        floatingDateView.setCustomDate((int) (System.currentTimeMillis() / 1000), false, false);
        floatingDateView.setAlpha(0.0f);
        floatingDateView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        floatingDateView.setInvalidateColors(true);
        frameLayout.addView(floatingDateView, LayoutHelper.createFrameMarginPx(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, actionBarOffset + dp(4), 0, 0));

        emptyView = new AppCompatTextView(context) {
            @Override
            protected void onDraw(Canvas canvas) {
                Theme.applyServiceShaderMatrix(getMeasuredWidth(), frameLayout.getBackgroundSizeY(), getX(), getY());
                Paint backgroundPaint = getThemedPaint(Theme.key_paint_chatActionBackground);
                AndroidUtilities.rectTmp.set(0, 0, getWidth(), getHeight());
                canvas.drawRoundRect(AndroidUtilities.rectTmp, dp(30), dp(30), backgroundPaint);
                if (Theme.hasGradientService()) {
                    canvas.drawRoundRect(AndroidUtilities.rectTmp, dp(30), dp(30), Theme.getThemePaint(Theme.key_paint_chatActionBackgroundDarken, getResourceProvider()));
                }
                super.onDraw(canvas);
            }
        };
        emptyView.setText(getString(R.string.NoMessages));
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        emptyView.setTypeface(AndroidUtilities.bold());
        emptyView.setTextColor(Theme.getColor(Theme.key_chat_serviceText, getResourceProvider()));
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setVisibility(View.GONE);
        emptyView.setPadding(dp(20), dp(4), dp(20), dp(6));
        frameLayout.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

        GlassSourceColor pagedownSourceColor = new GlassSourceColor();
        pagedownSourceColor.setColor(Color.TRANSPARENT);
        BlurredBackgroundDrawableViewFactory pagedownBackgroundDrawableFactory = new BlurredBackgroundDrawableViewFactory(pagedownSourceColor);
        BlurredBackgroundColorProviderThemed pagedownColorProvider = new BlurredBackgroundColorProviderThemed(getResourceProvider(), Theme.key_chat_messagePanelBackground);
        sideControlsButtonsLayout = new ChatActivitySideControlsButtonsLayout(context, getResourceProvider(), pagedownColorProvider, pagedownBackgroundDrawableFactory);
        sideControlsButtonsLayout.setOnClickListener((buttonId, v) -> {
            if (buttonId == ChatActivitySideControlsButtonsLayout.BUTTON_PAGE_DOWN) {
                onPageDownClicked();
            }
        });
        frameLayout.addView(sideControlsButtonsLayout, LayoutHelper.createFrame(57, 300, Gravity.RIGHT | Gravity.BOTTOM, 0, 0, 0, 16));
        updatePagedownButtonPosition();

        listView.post(updateFloatingDateRunnable);

        reloadDeletedMessages(() -> {
            int targetPos = -1;
            if (targetMessageId != 0) {
                for (int i = 0; i < filteredMessages.size(); i++) {
                    DeletedMessageFull f = filteredMessages.get(i);
                    if (f != null && f.message != null && f.message.messageId == targetMessageId) {
                        targetPos = i;
                        break;
                    }
                }
                targetMessageId = 0;
            }
            if (targetPos >= 0 && listView != null && listView.getLayoutManager() instanceof androidx.recyclerview.widget.LinearLayoutManager) {
                ((androidx.recyclerview.widget.LinearLayoutManager) listView.getLayoutManager()).scrollToPositionWithOffset(targetPos, dp(96));
                listView.post(this::updateVisibleMessageCells);
            } else if (rowCount > 0 && listView != null) {
                listView.scrollToPosition(rowCount - 1);
                listView.post(this::updateVisibleMessageCells);
            }
            updatePagedownButtonVisibility(false);
        });

        setupGlassActionBar(frameLayout, listView);
        return fragmentView;
    }

    /**
     * test24: keeps paging while the top of the list is on screen without a scroll event (first page shorter than the
     * screen, a page whose rows were all filtered out, or a search filter hiding the new rows).
     */
    private void scheduleFillCheck() {
        if (listView == null) {
            return;
        }
        listView.post(() -> {
            if (listView == null || layoutManager == null || loading || noMoreOlder || isEncrypted) {
                return;
            }
            int first = layoutManager.findFirstVisibleItemPosition();
            if (first == RecyclerView.NO_POSITION || first <= 2) {
                loadOlder();
            }
        });
    }

    private void loadOlder() {
        if (loading) return;
        loading = true;
        long userId = getUserConfig().getClientUserId();
        int currentOldestId = oldestId;

        int firstPos = layoutManager.findFirstVisibleItemPosition();
        View firstView = layoutManager.findViewByPosition(firstPos);
        int top = firstView != null ? firstView.getTop() : 0;
        DeletedMessageFull anchorMessage = firstPos >= 0 && firstPos < filteredMessages.size() ? filteredMessages.get(firstPos) : null;

        Utilities.globalQueue.postRunnable(() -> {
            List<DeletedMessageFull> olderDesc = AyuMessagesController.getInstance().getOlderMessagesBefore(userId, dialogId, currentOldestId, isEncrypted ? pageSizeEncrypted : pageSize);
            if (olderDesc == null || olderDesc.isEmpty()) {
                AndroidUtilities.runOnUIThread(() -> {
                    noMoreOlder = true;
                    loading = false;
                });
                return;
            }

            final boolean reachedEnd = olderDesc.size() < pageSize;
            int rawOldest = currentOldestId;
            for (DeletedMessageFull m : olderDesc) {
                if (m != null && m.message != null && m.message.messageId < rawOldest) {
                    rawOldest = m.message.messageId;
                }
            }
            final int rawOldestFinal = rawOldest;
            Collections.reverse(olderDesc);
            List<DeletedMessageFull> older = new ArrayList<>(olderDesc.size());
            for (DeletedMessageFull m : olderDesc) {
                if (hasContent(m)) {
                    older.add(m);
                }
            }

            int newOldestId = rawOldestFinal;

            AndroidUtilities.runOnUIThread(() -> {
                ArrayList<DeletedMessageFull> uniqueOlder = new ArrayList<>(older.size());
                for (DeletedMessageFull message : older) {
                    if (messageIdMap.get(message.message.messageId) == null) {
                        uniqueOlder.add(message);
                    }
                }
                for (DeletedMessageFull message : uniqueOlder) {
                    deletedMessages.add(findInsertPosition(deletedMessages, message.message.messageId), message);
                    messageIdMap.put(message.message.messageId, message);
                }
                oldestId = newOldestId;

                if (TextUtils.isEmpty(searchQuery)) {
                    RecyclerView.Adapter<?> adapter = listView == null ? null : listView.getAdapter();
                    for (DeletedMessageFull message : uniqueOlder) {
                        int position = findInsertPosition(filteredMessages, message.message.messageId);
                        filteredMessages.add(position, message);
                        messageObjects.add(position, createMessageObject(message, true));
                        rowCount = filteredMessages.size();
                        if (adapter != null) {
                            adapter.notifyItemInserted(position);
                        }
                    }
                    updateActionBarCount();
                    updateEmptyView();
                } else {
                    applySearchFilter();
                }

                if (layoutManager != null) {
                    int anchorPosition = anchorMessage == null ? RecyclerView.NO_POSITION : filteredMessages.indexOf(anchorMessage);
                    if (anchorPosition != RecyclerView.NO_POSITION) {
                        layoutManager.scrollToPositionWithOffset(anchorPosition, top);
                    }
                }
                loading = false;
                if (reachedEnd) {
                    noMoreOlder = true;
                }
                scheduleFillCheck();

                if (!TextUtils.isEmpty(searchQuery)) updateActionBarCount();
                updatePagedownButtonVisibility(false);
                AndroidUtilities.runOnUIThread(updateFloatingDateRunnable);
                updateVisibleMessageCells();
            });
        });
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();

        NotificationCenter.getInstance(UserConfig.selectedAccount).addObserver(this, AyuConstants.MESSAGES_DELETED_NOTIFICATION);
        NotificationCenter.getInstance(UserConfig.selectedAccount).addObserver(this, AyuConstants.DELETED_MEDIA_LOADED_NOTIFICATION);
        NotificationCenter.getInstance(UserConfig.selectedAccount).addObserver(this, NotificationCenter.voiceTranscriptionUpdate);

        return true;
    }

    @Override
    public void onFragmentDestroy() {
        cancelBulkTranslate();
        AndroidUtilities.cancelRunOnUIThread(this::flushTranslatedRefresh);
        super.onFragmentDestroy();

        NotificationCenter.getInstance(UserConfig.selectedAccount).removeObserver(this, AyuConstants.MESSAGES_DELETED_NOTIFICATION);
        NotificationCenter.getInstance(UserConfig.selectedAccount).removeObserver(this, AyuConstants.DELETED_MEDIA_LOADED_NOTIFICATION);
        NotificationCenter.getInstance(UserConfig.selectedAccount).removeObserver(this, NotificationCenter.voiceTranscriptionUpdate);
        if (scrimPopupWindow != null) {
            scrimPopupWindow.dismiss();
            scrimPopupWindow = null;
        }

        if (floatingDateAnimation != null) {
            floatingDateAnimation.cancel();
            floatingDateAnimation = null;
        }

        if (showEmptyViewRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(showEmptyViewRunnable);
            showEmptyViewRunnable = null;
        }

        AndroidUtilities.cancelRunOnUIThread(updateFloatingDateRunnable);

        if (listView != null) {
            listView.removeCallbacks(updateFloatingDateRunnable);
            listView.removeOnScrollListener(listScrollListener);
            listView.setAdapter(null);
        }

        if (searchItem != null) {
            searchItem.setActionBarMenuItemSearchListener(null);
            searchItem = null;
        }
    }

    @Override
    public void onResume() {
        super.onResume();

        if (fragmentView instanceof SizeNotifierFrameLayout) {
            ((SizeNotifierFrameLayout) fragmentView).onResume();
        }
    }

    @Override
    public void onPause() {
        super.onPause();

        if (fragmentView instanceof SizeNotifierFrameLayout) {
            ((SizeNotifierFrameLayout) fragmentView).onPause();
        }

        if (scrimPopupWindow != null) {
            scrimPopupWindow.dismiss();
            scrimPopupWindow = null;
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    @SuppressWarnings("unchecked")
    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == AyuConstants.MESSAGES_DELETED_NOTIFICATION) {
            long did = (long) args[0];
            if (did == dialogId) {
                ArrayList<Integer> messageIds = new ArrayList<>((ArrayList<Integer>) args[1]);
                AndroidUtilities.runOnUIThread(() -> {
                    updateDeletedMessages(messageIds);
                    updateActionBarCount();
                }, 500);
            }
        } else if (id == AyuConstants.DELETED_MEDIA_LOADED_NOTIFICATION) {
            try {
                Utilities.globalQueue.postRunnable(() -> {
                    File file = (File) args[1];
                    AyuMessageUtils.saveDownloadedMedia(file);
                });
            } catch (Exception e) {
                FileLog.e(e);
            }
        } else if (id == NotificationCenter.voiceTranscriptionUpdate) {
            handleVoiceTranscriptionUpdate(args);
        }
    }

    private void createMenu(View v, float x, float y, int position) {
        final MessageObject msg = (v instanceof ChatMessageCell) ? ((ChatMessageCell) v).getMessageObject() : null;
        if (msg == null || getParentActivity() == null) {
            return;
        }

        ArrayList<CharSequence> items = new ArrayList<>();
        ArrayList<Integer> options = new ArrayList<>();
        ArrayList<Integer> icons = new ArrayList<>();

        items.add(getString(R.string.ShowInChat));
        icons.add(R.drawable.msg_openin);
        options.add(OPTION_SHOW_IN_CHAT);

        String textToCopy = msg.messageOwner != null ? msg.messageOwner.message : null;
        if (textToCopy != null && !textToCopy.isEmpty()) {
            items.add(getString(R.string.Copy));
            icons.add(R.drawable.msg_copy);
            options.add(OPTION_COPY);
        }

        boolean isStaticSticker = msg.isSticker() && !msg.isAnimatedSticker() && !msg.isVideoSticker();
        if ((msg.isPhoto() || isStaticSticker) && !msg.needDrawBluredPreview()) {
            if (msg.isPhoto()) {
                items.add(getString(R.string.CopyPhoto));
            } else {
                items.add(getString(R.string.CopySticker));
            }
            icons.add(R.drawable.msg_copy_photo);
            options.add(OPTION_COPY_PHOTO);

            if (msg.isPhoto()) {
                items.add(getString(R.string.CopyPhotoAsSticker));
                icons.add(R.drawable.msg_copy_photo);
                options.add(OPTION_COPY_PHOTO_AS_STICKER);
            }
        }

        if ((msg.isPhoto() || msg.isVideo() || msg.isGif()) && !msg.needDrawBluredPreview()) {
            items.add(getString(R.string.SaveToGallery));
            icons.add(R.drawable.msg_gallery);
            options.add(OPTION_SAVE_TO_GALLERY);
        }

        if (msg.isDocument() || msg.isMusic() || msg.isVoice()) {
            items.add(msg.isMusic() ? getString(R.string.SaveToMusic) : getString(R.string.SaveToDownloads));
            icons.add(R.drawable.msg_download);
            options.add(OPTION_SAVE_TO_DOWNLOADS);
        }

        String textToTranslate = msg.messageOwner != null ? msg.messageOwner.message : null;
        if (!TextUtils.isEmpty(textToTranslate) || msg.isPoll()) {
            boolean translated = msg.translated;
            items.add(getString(translated ? R.string.HideTranslation : R.string.Translate));
            icons.add(R.drawable.ic_translate);
            options.add(OPTION_TRANSLATE);
        }

        items.add(getString(R.string.Delete));
        icons.add(R.drawable.msg_delete);
        options.add(OPTION_DELETE_FROM_DATABASE);

        items.add(getString(R.string.MessageDetails));
        icons.add(R.drawable.msg_info);
        options.add(OPTION_DETAILS);

        ActionBarPopupWindow.ActionBarPopupWindowLayout popupLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(getParentActivity(), R.drawable.popup_fixed_alert4, getResourceProvider(), 0);
        popupLayout.setMinimumWidth(dp(200));
        popupLayout.setBackgroundColor(getThemedColor(Theme.key_actionBarDefaultSubmenuBackground));

        for (int a = 0, N = items.size(); a < N; ++a) {
            ActionBarMenuSubItem cell = new ActionBarMenuSubItem(getParentActivity(), a == 0, a == N - 1, getResourceProvider());
            cell.setMinimumWidth(dp(200));
            cell.setTextAndIcon(items.get(a), icons.get(a));
            final Integer option = options.get(a);
            popupLayout.addView(cell);
            final int pos = position;
            cell.setOnClickListener(v1 -> {
                if (option == OPTION_SHOW_IN_CHAT) {
                    Bundle args = new Bundle();
                    long did = msg.getDialogId();
                    if (DialogObject.isEncryptedDialog(did)) {
                        args.putInt("enc_id", DialogObject.getEncryptedChatId(did));
                    } else if (DialogObject.isUserDialog(did)) {
                        args.putLong("user_id", did);
                    } else {
                        TLRPC.Chat chat = getMessagesController().getChat(-did);
                        if (chat != null && chat.migrated_to != null) {
                            args.putLong("migrated_to", did);
                            did = -chat.migrated_to.channel_id;
                        }
                        args.putLong("chat_id", -did);
                    }
                    args.putInt("message_id", msg.getId());
                    NotificationCenter.getInstance(getCurrentAccount()).postNotificationName(NotificationCenter.closeChats);
                    presentFragment(new ChatActivity(args), false, false);
                } else if (option == OPTION_DELETE_FROM_DATABASE) {
                    long userId = getUserConfig().getClientUserId();
                    long dialogId = msg.getDialogId();
                    int messageId = msg.getId();
                    Utilities.globalQueue.postRunnable(() -> AyuMessagesController.getInstance().delete(userId, dialogId, messageId));
                    if (pos >= 0 && pos < filteredMessages.size()) {
                        DeletedMessageFull toRemove = filteredMessages.remove(pos);
                        int removedMessageId = toRemove != null && toRemove.message != null ? toRemove.message.messageId : 0;
                        if (pos < messageObjects.size()) {
                            messageObjects.remove(pos);
                        }
                        deletedMessages.remove(toRemove);
                        if (toRemove != null && toRemove.message != null) {
                            messageIdMap.remove(toRemove.message.messageId);
                        }
                        rowCount = filteredMessages.size();
                        if (!deletedMessages.isEmpty() && deletedMessages.get(0).message != null) {
                            oldestId = deletedMessages.get(0).message.messageId;
                        } else {
                            oldestId = Integer.MAX_VALUE;
                        }
                        notifyMessageListItemRemoved(listView, pos);
                        invalidateCachedReplyReferences(removedMessageId);
                        updateActionBarCount();
                        updateEmptyView(rowCount == 0);
                        if (listView != null) {
                            listView.post(() -> {
                                updatePagedownButtonVisibility(false);
                                updateVisibleMessageCells();
                            });
                        } else {
                            updatePagedownButtonVisibility(false);
                        }
                    } else {
                        reloadDeletedMessages(null);
                        notifyAdapterDataChanged();
                        updateActionBarCount();
                    }
                } else if (option == OPTION_COPY) {
                    String text = msg.messageOwner != null ? msg.messageOwner.message : null;
                    if (text != null && !text.isEmpty()) {
                        AndroidUtilities.addToClipboard(text);
                        BulletinFactory.of(this).createCopyBulletin(getString(R.string.MessageCopied)).show();
                    }
                } else if (option == OPTION_COPY_PHOTO) {
                    MessageHelper.INSTANCE.addMessageToClipboard(msg, () -> BulletinFactory.of(this).createCopyBulletin(getString(R.string.PhotoCopied)).show());
                } else if (option == OPTION_COPY_PHOTO_AS_STICKER) {
                    MessageHelper.INSTANCE.addMessageToClipboardAsSticker(msg, () -> BulletinFactory.of(this).createCopyBulletin(getString(R.string.PhotoCopied)).show());
                } else if (option == OPTION_SAVE_TO_GALLERY) {
                    String path = null;
                    if (!TextUtils.isEmpty(msg.messageOwner.attachPath)) {
                        File temp = new File(msg.messageOwner.attachPath);
                        if (temp.exists()) {
                            path = msg.messageOwner.attachPath;
                        }
                    }
                    if (TextUtils.isEmpty(path)) {
                        File f = FileLoader.getInstance(getCurrentAccount()).getPathToMessage(msg.messageOwner);
                        if (f != null && f.exists()) {
                            path = f.getPath();
                        }
                    }
                    if (!TextUtils.isEmpty(path)) {
                        MediaController.saveFile(path, getParentActivity(), msg.isVideo() ? 1 : 0, null, null, uri -> {
                            if (getParentActivity() != null) {
                                BulletinFactory.of(this).createDownloadBulletin(
                                        msg.isVideo() ? BulletinFactory.FileType.VIDEO : BulletinFactory.FileType.PHOTO,
                                        getResourceProvider()
                                ).show();
                            }
                        });
                    }
                } else if (option == OPTION_SAVE_TO_DOWNLOADS) {
                    ArrayList<MessageObject> messageObjects = new ArrayList<>();
                    messageObjects.add(msg);
                    MediaController.saveFilesFromMessages(getParentActivity(), getAccountInstance(), messageObjects, (count) -> {
                        if (count > 0) {
                            BulletinFactory.of(this).createDownloadBulletin(
                                    msg.isMusic() ? BulletinFactory.FileType.AUDIOS : BulletinFactory.FileType.UNKNOWNS,
                                    count,
                                    getResourceProvider()
                            ).show();
                        }
                    });
                } else if (option == OPTION_DETAILS) {
                    presentFragment(new MessageDetailsActivity(msg));
                } else if (option == OPTION_TRANSLATE) {
                    toggleOrTranslate((ChatMessageCell) v, msg, null);
                }
                if (scrimPopupWindow != null) {
                    scrimPopupWindow.dismiss();
                }
            });
            if (option == OPTION_TRANSLATE) {
                cell.setOnLongClickListener(v1 -> {
                    if (msg.translated) {
                        return true;
                    }
                    Translator.showTargetLangSelect(cell, false, false, (locale) -> {
                        if (scrimPopupWindow != null) {
                            scrimPopupWindow.dismiss();
                            scrimPopupWindow = null;
                        }
                        toggleOrTranslate((ChatMessageCell) v, msg, locale);
                        return Unit.INSTANCE;
                    });
                    return true;
                });
            }
        }

        ChatScrimPopupContainerLayout scrimPopupContainerLayout = new ChatScrimPopupContainerLayout(fragmentView.getContext()) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getRepeatCount() == 0) {
                    closeMenu();
                }
                return super.dispatchKeyEvent(event);
            }

            @Override
            public boolean dispatchTouchEvent(MotionEvent ev) {
                boolean b = super.dispatchTouchEvent(ev);
                if (ev.getAction() == MotionEvent.ACTION_DOWN && !b) {
                    closeMenu();
                }
                return b;
            }

            private void closeMenu() {
                if (scrimPopupWindow != null) {
                    scrimPopupWindow.dismiss();
                }
            }
        };
        scrimPopupContainerLayout.addView(popupLayout, LayoutHelper.createLinearRelatively(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT, 0, 0, 0, 0));
        scrimPopupContainerLayout.setPopupWindowLayout(popupLayout);

        scrimPopupWindow = new ActionBarPopupWindow(scrimPopupContainerLayout, LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT) {
            @Override
            public void dismiss() {
                super.dismiss();
                if (scrimPopupWindow != this) {
                    return;
                }
                Bulletin.hideVisible();
                scrimPopupWindow = null;
                dimBehindView(false);
            }
        };
        scrimPopupWindow.setPauseNotifications(true);
        scrimPopupWindow.setDismissAnimationDuration(220);
        scrimPopupWindow.setOutsideTouchable(true);
        scrimPopupWindow.setClippingEnabled(true);
        scrimPopupWindow.setAnimationStyle(R.style.PopupContextAnimation);
        scrimPopupWindow.setFocusable(true);
        scrimPopupContainerLayout.measure(View.MeasureSpec.makeMeasureSpec(dp(1000), View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(dp(1000), View.MeasureSpec.AT_MOST));
        scrimPopupWindow.setInputMethodMode(ActionBarPopupWindow.INPUT_METHOD_NOT_NEEDED);
        scrimPopupWindow.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        scrimPopupWindow.getContentView().setFocusableInTouchMode(true);
        popupLayout.setFitItems(true);

        int[] listLocation = new int[2];
        listView.getLocationInWindow(listLocation);

        int popupX = listLocation[0] + v.getLeft() + (int) x - scrimPopupContainerLayout.getMeasuredWidth() - dp(28);
        if (popupX < dp(6)) {
            popupX = dp(6);
        } else if (popupX > listView.getMeasuredWidth() - dp(6) - scrimPopupContainerLayout.getMeasuredWidth()) {
            popupX = listView.getMeasuredWidth() - dp(6) - scrimPopupContainerLayout.getMeasuredWidth();
        }

        int height = scrimPopupContainerLayout.getMeasuredHeight();
        int totalHeight = fragmentView.getHeight();
        int popupTopBound = getGlassActionBarBottomInWindow() + dp(8);
        int popupY;
        if (height < totalHeight) {
            popupY = listLocation[1] + v.getTop() + (int) y - height - dp(8);
            if (popupY < popupTopBound) {
                popupY = popupTopBound;
            } else if (popupY > totalHeight - height - dp(8)) {
                popupY = totalHeight - height - dp(8);
            }
        } else {
            popupY = popupTopBound;
        }

        scrimPopupContainerLayout.setMaxHeight(totalHeight - popupY);
        scrimPopupWindow.showAtLocation(listView, Gravity.LEFT | Gravity.TOP, popupX, popupY);
        dimBehindView(v, true);
    }

    // ------------------------------------------------------------------ multi-select (Telegram-style)

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (selecting) {
            if (invoked) {
                clearSelection();
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    @Override
    public boolean canPerformMessageActions() {
        return !selecting;
    }

    @Override
    public boolean onMessageLongPress(ChatMessageCell cell, float x, float y) {
        if (listView == null || scrimPopupWindow != null) {
            return false;
        }
        int position = listView.getChildAdapterPosition(cell);
        if (position == RecyclerView.NO_POSITION || position >= filteredMessages.size()) {
            return false;
        }
        if (handleLongPress(position)) {
            try {
                cell.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            } catch (Exception ignore) {
            }
        }
        return true;
    }

    /**
     * Long press from the list or from the cell. Both can report the same press, so a second report for the same
     * message within 600 ms is ignored (a real second long press takes longer than that).
     * Returns true when the press changed the selection.
     */
    private boolean handleLongPress(int position) {
        if (position < 0 || position >= filteredMessages.size()) {
            return false;
        }
        DeletedMessageFull full = filteredMessages.get(position);
        if (full == null || full.message == null) {
            return false;
        }
        int messageId = full.message.messageId;
        long now = SystemClock.elapsedRealtime();
        if (messageId == lastLongPressMessageId && now - lastLongPressTime < 600) {
            return false;
        }
        lastLongPressMessageId = messageId;
        lastLongPressTime = now;
        if (!selecting) {
            if (scrimPopupWindow != null) {
                scrimPopupWindow.dismiss();
            }
            selectedIds.clear();
            selectedIds.add(messageId);
            setSelecting(true);
        } else {
            toggleSelection(position);
        }
        return true;
    }

    private void toggleSelection(int position) {
        if (position < 0 || position >= filteredMessages.size()) {
            return;
        }
        DeletedMessageFull full = filteredMessages.get(position);
        if (full == null || full.message == null) {
            return;
        }
        int messageId = full.message.messageId;
        if (!selectedIds.remove(messageId)) {
            selectedIds.add(messageId);
        }
        if (selectedIds.isEmpty()) {
            // like Telegram: unchecking the last message leaves selection mode
            setSelecting(false);
        } else {
            updateSelectionUi(true);
        }
    }

    private void selectAll() {
        boolean allSelected = !filteredMessages.isEmpty();
        for (DeletedMessageFull full : filteredMessages) {
            if (full.message != null && !selectedIds.contains(full.message.messageId)) {
                allSelected = false;
                break;
            }
        }
        if (allSelected) {
            // second tap on Select all unselects everything, as on the archive screen
            clearSelection();
            return;
        }
        for (DeletedMessageFull full : filteredMessages) {
            if (full.message != null) {
                selectedIds.add(full.message.messageId);
            }
        }
        updateSelectionUi(true);
    }

    private void clearSelection() {
        selectedIds.clear();
        setSelecting(false);
    }

    private void setSelecting(boolean value) {
        if (actionBar == null) {
            selecting = value;
            return;
        }
        if (value) {
            createSelectionActionMode();
            selecting = true;
            updateSelectionUi(false);
            if (!actionBar.isActionModeShowed()) {
                actionBar.showActionMode(true);
            }
        } else {
            selecting = false;
            selectedIds.clear();
            if (actionBar.isActionModeShowed()) {
                actionBar.hideActionMode();
            }
            updateVisibleSelection(true);
        }
    }

    private void createSelectionActionMode() {
        if (actionBar == null || selectedCountTextView != null && selectionActionBar == actionBar) {
            return;
        }
        selectionActionBar = actionBar;
        ActionBarMenu actionMode = actionBar.createActionMode();
        selectedCountTextView = new AnimatedTextView(actionMode.getContext(), true, true, true);
        selectedCountTextView.setTextSize(dp(18));
        selectedCountTextView.setTypeface(AndroidUtilities.bold());
        ThemeBind.textColor(selectedCountTextView, Theme.key_actionBarActionModeDefaultIcon, getResourceProvider());
        selectedCountTextView.setOnTouchListener((v, event) -> true);
        selectedCountTextView.setEllipsizeByGradient(true);
        selectedCountTextView.setRightPadding(dp(8));
        actionMode.addView(selectedCountTextView, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1.0f, 72, 0, 5, 0));
        actionMode.addItemWithWidth(ACTION_COPY, R.drawable.msg_copy, dp(54), getString(R.string.Copy));
        actionMode.addItemWithWidth(ACTION_DELETE, R.drawable.msg_delete, dp(54), getString(R.string.Delete));
        ActionBarMenuItem other = actionMode.addItemWithWidth(ACTION_OTHER, R.drawable.ic_ab_other, dp(54), getString(R.string.AccDescrMoreOptions));
        other.addSubItem(ACTION_SELECT_ALL, R.drawable.msg_select, getString(R.string.SelectAll));
        translateSubItem = other.addSubItem(ACTION_TRANSLATE, R.drawable.ic_translate, getString(R.string.Translate));
    }

    /** Drops ids that are no longer in the list (removed by a notification or a delete). */
    private void pruneSelection() {
        if (selectedIds.isEmpty()) {
            return;
        }
        HashSet<Integer> present = new HashSet<>();
        for (DeletedMessageFull full : filteredMessages) {
            if (full.message != null) {
                present.add(full.message.messageId);
            }
        }
        selectedIds.retainAll(present);
    }

    private ArrayList<Integer> selectedPositions() {
        ArrayList<Integer> positions = new ArrayList<>();
        for (int i = 0; i < filteredMessages.size(); i++) {
            DeletedMessageFull full = filteredMessages.get(i);
            if (full.message != null && selectedIds.contains(full.message.messageId)) {
                positions.add(i);
            }
        }
        return positions;
    }

    private MessageObject messageObjectAt(int position) {
        if (position < 0 || position >= filteredMessages.size()) {
            return null;
        }
        MessageObject msg = position < messageObjects.size() ? messageObjects.get(position) : null;
        if (msg == null) {
            msg = createMessageObject(filteredMessages.get(position), true);
            if (position < messageObjects.size()) {
                messageObjects.set(position, msg);
            }
        }
        return msg;
    }

    private static boolean hasText(MessageObject msg) {
        return msg != null && msg.messageOwner != null && !TextUtils.isEmpty(msg.messageOwner.message);
    }

    private void updateSelectionUi(boolean animated) {
        if (!selecting) {
            return;
        }
        pruneSelection();
        if (selectedIds.isEmpty()) {
            setSelecting(false);
            return;
        }
        if (selectedCountTextView != null) {
            selectedCountTextView.setText(LocaleController.formatPluralString("MessagesSelected", selectedIds.size()), animated);
        }
        boolean anyText = false;
        boolean allTranslated = true;
        for (int position : selectedPositions()) {
            MessageObject msg = messageObjectAt(position);
            if (hasText(msg)) {
                anyText = true;
                if (!isAyuTranslated(msg)) {
                    allTranslated = false;
                }
            }
        }
        if (actionBar != null) {
            ActionBarMenu actionMode = actionBar.createActionMode();
            actionMode.setItemVisibility(ACTION_COPY, anyText ? View.VISIBLE : View.GONE);
            ActionBarMenuItem other = actionMode.getItem(ACTION_OTHER);
            if (other != null) {
                other.setSubItemVisibility(ACTION_TRANSLATE, anyText);
            }
        }
        if (translateSubItem != null) {
            translateSubItem.setTextAndIcon(getString(anyText && allTranslated ? R.string.HideTranslation : R.string.Translate), R.drawable.ic_translate);
        }
        updateVisibleSelection(animated);
    }

    private void applySelectionState(ChatMessageCell cell, DeletedMessageFull full, boolean animated) {
        boolean checked = selecting && full != null && full.message != null && selectedIds.contains(full.message.messageId);
        cell.setCheckBoxVisible(selecting, animated);
        cell.setDrawSelectionBackground(checked);
        cell.setChecked(checked, checked, animated);
        cell.setCheckPressed(!selecting, selecting && checked);
    }

    private void updateVisibleSelection(boolean animated) {
        if (listView == null) {
            return;
        }
        for (int i = 0, count = listView.getChildCount(); i < count; i++) {
            View child = listView.getChildAt(i);
            if (!(child instanceof ChatMessageCell)) {
                continue;
            }
            int position = listView.getChildAdapterPosition(child);
            DeletedMessageFull full = position >= 0 && position < filteredMessages.size() ? filteredMessages.get(position) : null;
            applySelectionState((ChatMessageCell) child, full, animated);
        }
        listView.invalidate();
    }

    /** ChatActivity's selected-message highlight: full-width band behind a checked bubble (with its ripple). */
    private void drawSelectionBackgrounds(RecyclerListView list, Canvas canvas) {
        int width = list.getMeasuredWidth();
        for (int i = 0, count = list.getChildCount(); i < count; i++) {
            View child = list.getChildAt(i);
            if (!(child instanceof ChatMessageCell)) {
                continue;
            }
            ChatMessageCell cell = (ChatMessageCell) child;
            MessageBackgroundDrawable backgroundDrawable = cell.getBackgroundDrawable();
            if (backgroundDrawable == null || !(backgroundDrawable.isAnimationInProgress() || cell.isDrawingSelectionBackground())) {
                continue;
            }
            int y = (int) cell.getY();
            int height = cell.getMeasuredHeight();
            canvas.save();
            canvas.clipRect(0, y, width, y + height);
            backgroundDrawable.setCustomPaint(null);
            backgroundDrawable.setColor(getThemedColor(Theme.key_chat_selectedBackground));
            backgroundDrawable.setBounds(0, y, width, y + height);
            backgroundDrawable.draw(canvas);
            canvas.restore();
        }
    }

    /** Telegram's multi-copy, with the time added: "Name, [date time]:" before each message when more than one is copied. */
    private void copySelected() {
        ArrayList<Integer> positions = selectedPositions();
        SpannableStringBuilder text = new SpannableStringBuilder();
        boolean withHeaders = positions.size() > 1;
        for (int position : positions) {
            MessageObject msg = messageObjectAt(position);
            if (!hasText(msg)) {
                continue;
            }
            if (text.length() != 0) {
                text.append("\n\n");
            }
            if (withHeaders) {
                String sender = senderName(msg);
                long ms = (long) msg.messageOwner.date * 1000L;
                String when = LocaleController.getInstance().getFormatterYear().format(ms) + " " + LocaleController.getInstance().getFormatterDay().format(ms);
                if (!TextUtils.isEmpty(sender)) {
                    text.append(sender).append(", ");
                }
                text.append("[").append(when).append("]:\n");
            }
            text.append(msg.messageOwner.message);
        }
        if (text.length() != 0) {
            AndroidUtilities.addToClipboard(text);
            BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
        }
        clearSelection();
    }

    private String senderName(MessageObject msg) {
        long fromId = msg.getFromChatId();
        if (fromId > 0) {
            TLRPC.User user = getMessagesController().getUser(fromId);
            if (user != null) {
                return ContactsController.formatName(user.first_name, user.last_name);
            }
        } else if (fromId < 0) {
            TLRPC.Chat chat = getMessagesController().getChat(-fromId);
            if (chat != null) {
                return chat.title;
            }
        }
        return null;
    }

    private void confirmDeleteSelected() {
        if (getParentActivity() == null || selectedIds.isEmpty()) {
            return;
        }
        int count = selectedIds.size();
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        builder.setTitle(getString(R.string.AyuViewDeletedDeleteTitle));
        builder.setMessage(LocaleController.formatString(R.string.AyuViewDeletedDeleteConfirm, count));
        builder.setPositiveButton(getString(R.string.Delete), (dialog, which) -> deleteSelected());
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        android.widget.TextView button = (android.widget.TextView) dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        if (button != null) {
            button.setTextColor(getThemedColor(Theme.key_text_RedBold));
        }
    }

    /** Removes the selected messages from the Ayu archive (rows + saved files, same helper as the single Delete). */
    private void deleteSelected() {
        ArrayList<Integer> positions = selectedPositions();
        if (positions.isEmpty()) {
            clearSelection();
            return;
        }
        long userId = getUserConfig().getClientUserId();
        ArrayList<Integer> ids = new ArrayList<>(positions.size());
        RecyclerView.Adapter<?> adapter = listView == null ? null : listView.getAdapter();
        for (int i = positions.size() - 1; i >= 0; i--) {
            int position = positions.get(i);
            DeletedMessageFull removed = filteredMessages.remove(position);
            if (position < messageObjects.size()) {
                messageObjects.remove(position);
            }
            deletedMessages.remove(removed);
            if (removed != null && removed.message != null) {
                ids.add(removed.message.messageId);
                messageIdMap.remove(removed.message.messageId);
            }
            rowCount = filteredMessages.size();
            if (adapter != null) {
                adapter.notifyItemRemoved(position);
            }
        }
        Utilities.globalQueue.postRunnable(() -> {
            for (int messageId : ids) {
                AyuMessagesController.getInstance().delete(userId, dialogId, messageId);
            }
            AndroidUtilities.runOnUIThread(this::updateActionBarCount);
        });
        for (int messageId : ids) {
            invalidateCachedReplyReferences(messageId);
        }
        if (!deletedMessages.isEmpty() && deletedMessages.get(0).message != null) {
            oldestId = deletedMessages.get(0).message.messageId;
        } else {
            oldestId = Integer.MAX_VALUE;
        }
        clearSelection();
        updateEmptyView(rowCount == 0);
        BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_delete, LocaleController.formatString(R.string.AyuViewDeletedDeletedCount, ids.size())).show();
        if (listView != null) {
            listView.post(() -> {
                updatePagedownButtonVisibility(false);
                updateVisibleMessageCells();
            });
        }
    }

    /** Translations in flight at the same time (ChatActivity's bulk translate uses the same small bound). */
    private static final int TRANSLATE_PARALLELISM = 3;
    /** Bumped to cancel a running bulk translation (dialog cancelled, fragment closed, new run). */
    private int translateGeneration;
    private AlertDialog translateProgressDialog;
    private final ArrayList<MessageObject> translatedPendingRefresh = new ArrayList<>();
    private boolean translateRefreshScheduled;

    private static final class BulkTranslateState {
        final int generation;
        final java.util.ArrayDeque<MessageObject> queue;
        final java.util.Locale target;
        final int total;
        int inFlight;
        int done;
        int translated;
        int same;
        int failed;
        String lastError;

        BulkTranslateState(int generation, ArrayList<MessageObject> messages, java.util.Locale target) {
            this.generation = generation;
            this.queue = new java.util.ArrayDeque<>(messages);
            this.target = target;
            this.total = messages.size();
        }
    }

    /**
     * Translates every selected message with text in place (same translator as the single Translate);
     * when all of them are already translated, shows the originals again.
     * Runs as a small bounded queue with a cancelable "done / total" dialog, applies results without blocking
     * the UI thread, refreshes the list in batches, and reports "already in this language" / failures once.
     */
    private void translateSelected() {
        ArrayList<MessageObject> targets = new ArrayList<>();
        boolean allTranslated = true;
        for (int position : selectedPositions()) {
            MessageObject msg = messageObjectAt(position);
            if (hasText(msg)) {
                targets.add(msg);
                if (!isAyuTranslated(msg)) {
                    allTranslated = false;
                }
            }
        }
        clearSelection();
        if (targets.isEmpty()) {
            return;
        }
        if (allTranslated) {
            for (MessageObject msg : targets) {
                try {
                    if (restoreAyuOriginal(msg)) {
                        queueTranslatedRefresh(msg);
                    }
                } catch (Throwable t) {
                    FileLog.e(t);
                }
            }
            return;
        }
        ArrayList<MessageObject> pending = new ArrayList<>();
        for (MessageObject msg : targets) {
            if (!isAyuTranslated(msg)) {
                pending.add(msg);
            }
        }
        if (pending.isEmpty()) {
            return;
        }
        cancelBulkTranslate();
        BulkTranslateState state = new BulkTranslateState(++translateGeneration, pending, resolveAyuTargetLocalePublic(null));
        showTranslateProgress(state);
        for (int i = 0; i < TRANSLATE_PARALLELISM; i++) {
            translateNext(state);
        }
    }

    private void translateNext(BulkTranslateState state) {
        if (state.generation != translateGeneration || isFinished) {
            return;
        }
        MessageObject msg = state.queue.poll();
        if (msg == null) {
            if (state.inFlight == 0) {
                finishBulkTranslate(state);
            }
            return;
        }
        state.inFlight++;
        translateAyuDetached(msg, state.target, (result, error) -> {
            state.inFlight--;
            if (state.generation != translateGeneration || isFinished) {
                return;
            }
            state.done++;
            if (result == AYU_TRANSLATE_DONE) {
                state.translated++;
                queueTranslatedRefresh(msg);
            } else if (result == AYU_TRANSLATE_SAME) {
                state.same++;
            } else if (result == AYU_TRANSLATE_FAILED) {
                state.failed++;
                if (error != null) {
                    state.lastError = error;
                }
            }
            updateTranslateProgress(state);
            // next one is posted, never chained synchronously, so a run of instant results cannot pile up the stack
            AndroidUtilities.runOnUIThread(() -> translateNext(state));
        });
    }

    private void showTranslateProgress(BulkTranslateState state) {
        if (getParentActivity() == null || state.total < 2) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        builder.setTitle(getString(R.string.Translate));
        builder.setMessage("0 / " + state.total);
        builder.setNegativeButton(getString(R.string.Cancel), (dialog, which) -> cancelBulkTranslate());
        AlertDialog dialog = builder.create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnCancelListener(d -> cancelBulkTranslate());
        translateProgressDialog = dialog;
        showDialog(dialog);
    }

    private void updateTranslateProgress(BulkTranslateState state) {
        if (translateProgressDialog != null) {
            translateProgressDialog.setMessage(state.done + " / " + state.total);
        }
    }

    private void dismissTranslateProgress() {
        AlertDialog dialog = translateProgressDialog;
        translateProgressDialog = null;
        if (dialog != null) {
            try {
                dialog.dismiss();
            } catch (Throwable ignore) {
            }
        }
    }

    private void cancelBulkTranslate() {
        translateGeneration++;
        dismissTranslateProgress();
    }

    private void finishBulkTranslate(BulkTranslateState state) {
        dismissTranslateProgress();
        flushTranslatedRefresh();
        if (isFinished) {
            return;
        }
        if (state.failed > 0) {
            String text = getString(R.string.TranslationFailedAlert2);
            if (!TextUtils.isEmpty(state.lastError)) {
                text = text + "\n" + state.lastError;
            }
            BulletinFactory.of(this).createErrorBulletin(text).show();
        } else if (state.same > 0 && state.translated == 0) {
            showAyuSameLanguageNotice();
        }
    }

    /** Collects changed messages and re-binds them together (at most every 150 ms) instead of one layout per result. */
    private void queueTranslatedRefresh(MessageObject msg) {
        needsRelayout.add(msg);
        translatedPendingRefresh.add(msg);
        if (!translateRefreshScheduled) {
            translateRefreshScheduled = true;
            AndroidUtilities.runOnUIThread(this::flushTranslatedRefresh, 150);
        }
    }

    private void flushTranslatedRefresh() {
        translateRefreshScheduled = false;
        if (translatedPendingRefresh.isEmpty()) {
            return;
        }
        ArrayList<MessageObject> changed = new ArrayList<>(translatedPendingRefresh);
        translatedPendingRefresh.clear();
        if (listView == null || listView.getAdapter() == null) {
            return;
        }
        RecyclerView.Adapter<?> adapter = listView.getAdapter();
        for (MessageObject msg : changed) {
            int position = messageObjects.indexOf(msg);
            if (position >= 0 && position < adapter.getItemCount()) {
                adapter.notifyItemChanged(position);
            }
        }
        listView.post(this::updateVisibleMessageCells);
    }

    private void onMessageTextChanged(MessageObject msg) {
        int position = messageObjects.indexOf(msg);
        if (position < 0 || listView == null || listView.getAdapter() == null) {
            return;
        }
        needsRelayout.add(msg);
        listView.getAdapter().notifyItemChanged(position);
        listView.post(this::updateVisibleMessageCells);
    }

    private void updateActionBarCount() {
        if (actionBar == null) {
            return;
        }
        long userId = getUserConfig().getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            int count = AyuMessagesController.getInstance().getDeletedCount(userId, dialogId);
            AndroidUtilities.runOnUIThread(() -> {
                if (actionBar != null) {
                    String label = getString(R.string.EventLogFilterDeletedMessages);
                    actionBar.setSubtitle(label + " (" + count + ")");
                }
            });
        });
    }

    private void updateFloatingDateView() {
        if (floatingDateView == null || listView == null) {
            return;
        }
        MessageObject messageObject = getTopVisibleMessageObject();
        if (messageObject == null || messageObject.messageOwner == null) {
            hideFloatingDateView(false);
            return;
        }
        floatingDateView.setCustomDate(messageObject.messageOwner.date, false, true);
        if (scrollingFloatingDate) {
            showFloatingDateView();
        }
    }

    private MessageObject getTopVisibleMessageObject() {
        if (listView == null) {
            return null;
        }
        MessageObject result = null;
        int minTop = Integer.MAX_VALUE;
        for (int i = 0, count = listView.getChildCount(); i < count; i++) {
            View child = listView.getChildAt(i);
            if (!(child instanceof ChatMessageCell)) {
                continue;
            }
            int top = child.getTop();
            if (top < minTop) {
                minTop = top;
                result = ((ChatMessageCell) child).getMessageObject();
            }
        }
        return result;
    }

    private void showFloatingDateView() {
        if (floatingDateView == null) {
            return;
        }
        if (floatingDateAnimation != null) {
            floatingDateAnimation.cancel();
            floatingDateAnimation = null;
        }
        if (floatingDateView.getTag() != null) {
            floatingDateView.setAlpha(1f);
            return;
        }
        floatingDateView.setTag(1);
        floatingDateAnimation = new AnimatorSet();
        floatingDateAnimation.setDuration(150);
        floatingDateAnimation.playTogether(ObjectAnimator.ofFloat(floatingDateView, View.ALPHA, 1f));
        floatingDateAnimation.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animation == floatingDateAnimation) {
                    floatingDateAnimation = null;
                }
            }
        });
        floatingDateAnimation.start();
    }

    private void hideFloatingDateView(boolean animated) {
        if (floatingDateView == null || floatingDateView.getTag() == null) {
            return;
        }
        floatingDateView.setTag(null);
        if (floatingDateAnimation != null) {
            floatingDateAnimation.cancel();
            floatingDateAnimation = null;
        }
        if (animated) {
            floatingDateAnimation = new AnimatorSet();
            floatingDateAnimation.setDuration(150);
            floatingDateAnimation.playTogether(ObjectAnimator.ofFloat(floatingDateView, View.ALPHA, 0f));
            floatingDateAnimation.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (animation == floatingDateAnimation) {
                        floatingDateAnimation = null;
                    }
                }
            });
            floatingDateAnimation.setStartDelay(200);
            floatingDateAnimation.start();
        } else {
            floatingDateView.setAlpha(0f);
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private void notifyAdapterDataChanged() {
        var adapter = listView == null ? null : listView.getAdapter();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void invalidateCachedReplyReferences(int removedMessageId) {
        if (removedMessageId == 0 || messageObjects.isEmpty()) {
            return;
        }
        RecyclerView.Adapter<?> adapter = listView == null ? null : listView.getAdapter();
        for (int i = 0; i < messageObjects.size(); i++) {
            MessageObject messageObject = messageObjects.get(i);
            if (messageObject == null || messageObject.replyMessageObject == null || messageObject.replyMessageObject == messageObject) {
                continue;
            }
            if (messageObject.replyMessageObject.getId() != removedMessageId) {
                continue;
            }
            messageObject.replyMessageObject = null;
            if (messageObject.messageOwner != null) {
                messageObject.messageOwner.replyMessage = null;
                if (messageObject.messageOwner.reply_to != null && messageObject.messageOwner.reply_to.reply_to_msg_id == removedMessageId) {
                    messageObject.messageOwner.reply_to = null;
                }
            }
            if (adapter != null && i < adapter.getItemCount()) {
                adapter.notifyItemChanged(i);
            }
        }
    }

    private void applySearchFilter() {
        filteredMessages.clear();
        for (DeletedMessageFull full : deletedMessages) {
            if (matchesSearch(full)) {
                filteredMessages.add(full);
            }
        }
        rowCount = filteredMessages.size();
        rebuildMessageObjects();
        notifyAdapterDataChanged();
        updateActionBarCount();
        updateEmptyView();
        if (listView != null) {
            listView.post(() -> {
                updatePagedownButtonVisibility(false);
                updateVisibleMessageCells();
            });
        } else {
            updatePagedownButtonVisibility(false);
        }
        scheduleFillCheck();
    }

    private boolean matchesSearch(DeletedMessageFull full) {
        if (TextUtils.isEmpty(searchQuery)) {
            return true;
        }
        String q = searchQuery.toLowerCase();
        String text = full.message != null ? full.message.text : null;
        if (!TextUtils.isEmpty(text) && text.toLowerCase().contains(q)) {
            return true;
        }
        if (full.message != null && full.message.mediaPath != null && full.message.mediaPath.toLowerCase().contains(q)) {
            return true;
        }
        return full.message != null && full.message.fwdName != null && full.message.fwdName.toLowerCase().contains(q);
    }

    private void updateEmptyView() {
        updateEmptyView(false);
    }

    private void updateEmptyView(boolean delayIfEmpty) {
        showEmptyViewRunnable = updateListEmptyView(() -> emptyView, () -> listView, rowCount == 0, delayIfEmpty, showEmptyViewRunnable, () -> showEmptyViewRunnable = null);
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;
        private final int currentAccount;

        public ListAdapter(Context context, int currentAccount) {
            this.context = context;
            this.currentAccount = currentAccount;
        }

        @Override
        public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
            if (holder.itemView instanceof NekoMessageCell) {
                ((NekoMessageCell) holder.itemView).setAyuDelegate(null);
            }
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @Override
        public int getItemCount() {
            return rowCount;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RecyclerListView.Holder(new NekoMessageCell(context, currentAccount));
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            if (holder.getItemViewType() == 1) {
                var cell = (NekoMessageCell) holder.itemView;
                var deleted = filteredMessages.get(position);
                MessageObject msg;
                if (position >= 0 && position < messageObjects.size()) {
                    msg = messageObjects.get(position);
                    if (msg == null) {
                        msg = createMessageObject(deleted, true);
                        messageObjects.set(position, msg);
                    }
                } else {
                    msg = createMessageObject(deleted, true);
                }
                msg.forceAvatar = !msg.isOutOwner();
                cell.setAyuDelegate(AyuViewDeleted.this);
                applySelectionState(cell, deleted, false);
                boolean relayout = needsRelayout.remove(msg);
                if (relayout) {
                    msg.forceUpdate = true;
                }
                cell.setMessageObject(msg, null, false, false, false);
                if (relayout) {
                    msg.forceUpdate = false;
                }
                cell.setAlpha(1f);
                cell.setId(position);
            }
        }

        @Override
        public int getItemViewType(int position) {
            return position >= 0 && position < filteredMessages.size() ? 1 : 0;
        }
    }

    private MessageObject createMessageObject(DeletedMessageFull deletedMessageFull, boolean resolveReply) {
        int currentAccount = getCurrentAccount();
        var base = deletedMessageFull.message;
        var tl = new TLRPC.TL_message();
        AyuMessageUtils.map(base, tl, currentAccount);
        AyuMessageUtils.mapMedia(base, tl, currentAccount);

        if (resolveReply && base.replyMessageId != 0) {
            boolean found = false;
            ArrayList<MessageObject> messages = MessagesController.getInstance(currentAccount).dialogMessage.get(base.dialogId);
            if (messages != null) {
                for (int i = 0; i < messages.size(); i++) {
                    MessageObject m = messages.get(i);
                    if (m.getId() == base.replyMessageId) {
                        tl.replyMessage = m.messageOwner;
                        found = true;
                        break;
                    }
                }
            }

            if (!found) {
                DeletedMessageFull m = messageIdMap.get(base.replyMessageId);
                if (m != null) {
                    tl.replyMessage = createMessageObject(m, false).messageOwner;
                }
            }
        }

        tl.ayuDeleted = true;
        if (deletedMessageFull.message != null) {
            tl.ayuDeletedDate = deletedMessageFull.message.entityCreateDate;
            tl.ayuRescued = (deletedMessageFull.message.ayuFlags & com.radolyn.ayugram.database.entities.DeletedMessage.AYU_FLAG_RESCUED) != 0;
        }
        return new MessageObject(getCurrentAccount(), tl, false, true);
    }

    private void rebuildMessageObjects() {
        messageObjects.clear();
        for (int i = 0; i < filteredMessages.size(); i++) {
            messageObjects.add(createMessageObject(filteredMessages.get(i), true));
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private void handleVoiceTranscriptionUpdate(Object... args) {
        if (listView == null || listView.getAdapter() == null || messageObjects.isEmpty()) {
            return;
        }

        MessageObject updated = args != null && args.length > 0 && args[0] instanceof MessageObject ? (MessageObject) args[0] : null;
        long transcriptionId = 0;
        String transcriptionText = null;
        if (args != null && args.length > 1 && args[1] != null) {
            transcriptionId = (Long) args[1];
            transcriptionText = (String) args[2];
        }

        int indexToUpdate = -1;
        for (int i = 0; i < messageObjects.size(); i++) {
            MessageObject local = messageObjects.get(i);
            if (local == null || local.messageOwner == null) {
                continue;
            }
            if (updated == local) {
                indexToUpdate = i;
                break;
            }
            if (transcriptionId != 0 && local.messageOwner.voiceTranscriptionId == transcriptionId) {
                indexToUpdate = i;
                break;
            }
            if (updated != null && updated.getId() == local.getId() && updated.getDialogId() == local.getDialogId()) {
                indexToUpdate = i;
                break;
            }
        }

        if (indexToUpdate >= 0) {
            MessageObject local = messageObjects.get(indexToUpdate);
            if (local != null && local.messageOwner != null) {
                if (transcriptionText != null) {
                    local.messageOwner.voiceTranscription = transcriptionText;
                }
                if (args.length > 3 && args[3] != null) {
                    local.messageOwner.voiceTranscriptionOpen = (Boolean) args[3];
                }
                if (args.length > 4 && args[4] != null) {
                    local.messageOwner.voiceTranscriptionFinal = (Boolean) args[4];
                }
            }
            listView.getAdapter().notifyItemChanged(indexToUpdate);
        } else {
            listView.getAdapter().notifyDataSetChanged();
        }
    }

}
