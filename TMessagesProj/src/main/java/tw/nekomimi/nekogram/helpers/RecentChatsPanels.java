package tw.nekomimi.nekogram.helpers;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.ProfileActivity;
import org.telegram.ui.TopicsFragment;

import java.util.ArrayList;
import java.util.List;

import tw.nekomimi.nekogram.BackButtonMenuRecent;
import tw.nekomimi.nekogram.ChatHistoryActivity;
import xyz.nextalone.nagram.NaConfig;

/**
 * entinyGram recent chats looks (RecentChatsHelper.show + RecentChatsSidebar, release.2 0f816eb2) on our recent chats
 * history (BackButtonMenuRecent): what the Recent chats entry of the main screen's menu opens. The side panel and the
 * strip under the folders live only in the main chat list and are added to it only once one of those looks is chosen.
 */
public final class RecentChatsPanels {

    public static final int STYLE_POPUP = 0;
    public static final int STYLE_SIDEBAR = 1;
    public static final int STYLE_PAGE = 2;
    public static final int STYLE_STRIP = 3;

    private static final int WIDTH_DP = 64;
    private static final int STRIP_HEIGHT_DP = 56;

    private RecentChatsPanels() {
    }

    public static int style() {
        int style = NaConfig.INSTANCE.getRecentChatsStyle().Int();
        return style < STYLE_POPUP || style > STYLE_STRIP ? STYLE_PAGE : style;
    }

    /** The picker changed the look: panels of the old look close themselves. */
    public static void styleChanged() {
        BackButtonMenuRecent.notifyRecentChanged();
    }

    /** The Recent chats entry of the main screen's menu. */
    public static void open(DialogsActivity fragment) {
        switch (style()) {
            case STYLE_POPUP:
                showPopup(fragment);
                break;
            case STYLE_SIDEBAR:
                if (!toggleSidebar(fragment)) showPopup(fragment);
                break;
            case STYLE_STRIP:
                if (!toggleStrip(fragment)) showPopup(fragment);
                break;
            default:
                fragment.presentFragment(new ChatHistoryActivity());
                break;
        }
    }

    private static void showPopup(DialogsActivity fragment) {
        if (BackButtonMenuRecent.showUnderActionBar(fragment) == null) {
            // nothing to list yet: the full page shows its empty state
            fragment.presentFragment(new ChatHistoryActivity());
        }
    }

    private static boolean isMainList(DialogsActivity fragment) {
        return !fragment.isOnlySelectMode() && fragment.nkGetFolderId() == 0;
    }

    @SuppressWarnings("unchecked")
    private static <T extends View> T find(BaseFragment fragment, Class<T> type) {
        View view = fragment.getFragmentView();
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup root = (ViewGroup) view;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (type.isInstance(child)) return (T) child;
        }
        return null;
    }

    /** Extra top padding of the chat list while the strip under the folders is open. */
    public static int stripTopPush(DialogsActivity fragment) {
        if (style() != STYLE_STRIP) return 0;
        StripView strip = find(fragment, StripView.class);
        return strip != null && strip.active() ? AndroidUtilities.dp(STRIP_HEIGHT_DP) : 0;
    }

    private static boolean toggleSidebar(DialogsActivity fragment) {
        if (!isMainList(fragment)) return false;
        SidebarView bar = find(fragment, SidebarView.class);
        if (bar == null) {
            attach(fragment);
            bar = find(fragment, SidebarView.class);
        }
        if (bar == null || (!bar.expanded && BackButtonMenuRecent.getRecentDialogs(fragment.getCurrentAccount()).isEmpty())) return false;
        bar.setExpanded(!bar.expanded);
        return true;
    }

    private static boolean toggleStrip(DialogsActivity fragment) {
        if (!isMainList(fragment)) return false;
        StripView strip = find(fragment, StripView.class);
        if (strip == null) {
            attach(fragment);
            strip = find(fragment, StripView.class);
        }
        if (strip == null || (!strip.shown && BackButtonMenuRecent.getRecentDialogs(fragment.getCurrentAccount()).isEmpty())) return false;
        strip.setShown(!strip.shown);
        return true;
    }

    private static void collapse(BaseFragment fragment) {
        SidebarView bar = find(fragment, SidebarView.class);
        if (bar != null) bar.setExpanded(false);
        StripView strip = find(fragment, StripView.class);
        if (strip != null) strip.setShown(false);
    }

    /** End of the main chat list's createView: adds the panel of the chosen look (nothing for the popup and the page). */
    public static void attach(DialogsActivity fragment) {
        final int style = style();
        if (style != STYLE_SIDEBAR && style != STYLE_STRIP) return;
        if (!isMainList(fragment)) return;
        if (!(fragment.getFragmentView() instanceof ViewGroup)) return;
        final ViewGroup root = (ViewGroup) fragment.getFragmentView();
        final Context context = fragment.getParentActivity();
        if (context == null) return;
        if (style == STYLE_SIDEBAR) {
            if (find(fragment, SidebarView.class) != null) return;
            final SidebarView bar = new SidebarView(context, fragment);
            final FrameLayout.LayoutParams params = LayoutHelper.createFrame(WIDTH_DP, LayoutHelper.MATCH_PARENT, Gravity.RIGHT | Gravity.TOP, 0, 0, 4, 80);
            root.addView(bar, params);
            root.post(() -> {
                ActionBar actionBar = fragment.getActionBar();
                int barBottom = actionBar != null ? actionBar.getBottom() : 0;
                int minTop = ActionBar.getCurrentActionBarHeight() + AndroidUtilities.statusBarHeight;
                params.topMargin = Math.max(barBottom, minTop) + AndroidUtilities.dp(108) + AndroidUtilities.dp(8);
                bar.setLayoutParams(params);
            });
        } else if (find(fragment, StripView.class) == null) {
            final StripView strip = new StripView(context, fragment, root);
            root.addView(strip, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, STRIP_HEIGHT_DP, Gravity.TOP, 8, 0, 8, 0));
        }
    }

    private static GradientDrawable bubbleBackground() {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setCornerRadius(AndroidUtilities.dp(14));
        drawable.setColor((Theme.getColor(Theme.key_windowBackgroundWhite) & 0x00FFFFFF) | (0xE0 << 24));
        return drawable;
    }

    private static void openChat(BaseFragment fragment, long dialogId) {
        Bundle bundle = new Bundle();
        if (dialogId < 0) {
            bundle.putLong("chat_id", -dialogId);
            if (MessagesController.getInstance(fragment.getCurrentAccount()).isForum(dialogId)) {
                fragment.presentFragment(new TopicsFragment(bundle));
            } else {
                fragment.presentFragment(new ChatActivity(bundle));
            }
        } else {
            bundle.putLong("user_id", dialogId);
            fragment.presentFragment(new ChatActivity(bundle));
        }
    }

    private static void openProfile(BaseFragment fragment, long dialogId) {
        Bundle bundle = new Bundle();
        if (dialogId < 0) {
            bundle.putLong("chat_id", -dialogId);
        } else {
            bundle.putLong("user_id", dialogId);
        }
        fragment.presentFragment(new ProfileActivity(bundle));
    }

    private static View avatarCell(Context context, BaseFragment fragment, long dialogId, TLObject obj, boolean withLabel) {
        LinearLayout cell = new LinearLayout(context);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(6), AndroidUtilities.dp(4), AndroidUtilities.dp(6));

        BackupImageView avatar = new BackupImageView(context);
        final float size = withLabel ? 40f : 44f;
        avatar.setRoundRadius(AndroidUtilities.dp(size / 2f));
        AvatarDrawable drawable = new AvatarDrawable();
        String name;
        if (obj instanceof TLRPC.Chat) {
            TLRPC.Chat chat = (TLRPC.Chat) obj;
            drawable.setInfo(chat);
            avatar.setForUserOrChat(chat, drawable);
            name = chat.title != null ? chat.title : "";
        } else {
            TLRPC.User user = (TLRPC.User) obj;
            drawable.setInfo(user);
            avatar.setForUserOrChat(user, drawable);
            name = UserObject.getFirstName(user);
        }
        cell.addView(avatar, new LinearLayout.LayoutParams(AndroidUtilities.dp(size), AndroidUtilities.dp(size)));

        if (withLabel) {
            TextView label = new TextView(context);
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
            label.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            label.setMaxLines(2);
            label.setGravity(Gravity.CENTER);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setText(name);
            cell.addView(label, new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        cell.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
        cell.setOnClickListener(v -> {
            collapse(fragment);
            openChat(fragment, dialogId);
        });
        cell.setOnLongClickListener(v -> {
            openProfile(fragment, dialogId);
            return true;
        });
        cell.setContentDescription(name);
        return cell;
    }

    private static List<Object[]> resolved(BaseFragment fragment) {
        MessagesController controller = MessagesController.getInstance(fragment.getCurrentAccount());
        ArrayList<Object[]> items = new ArrayList<>();
        for (Long dialogId : new ArrayList<>(BackButtonMenuRecent.getRecentDialogs(fragment.getCurrentAccount()))) {
            if (dialogId == null || dialogId == 0) continue;
            TLObject obj = dialogId < 0 ? controller.getChat(-dialogId) : controller.getUser(dialogId);
            if (obj == null) continue;
            items.add(new Object[]{dialogId, obj});
        }
        return items;
    }

    @SuppressLint("ViewConstructor")
    private static class SidebarView extends ScrollView {
        private final BaseFragment fragment;
        private final LinearLayout column;
        boolean expanded;
        private final Runnable refresh = this::rebuild;

        SidebarView(Context context, BaseFragment fragment) {
            super(context);
            this.fragment = fragment;
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            addView(column, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            setVisibility(GONE);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            BackButtonMenuRecent.addChangeListener(refresh);
            rebuild();
        }

        @Override
        protected void onDetachedFromWindow() {
            animate().cancel();
            BackButtonMenuRecent.removeChangeListener(refresh);
            super.onDetachedFromWindow();
        }

        private void rebuild() {
            if (!expanded || style() != STYLE_SIDEBAR) {
                expanded = false;
                applyState();
                return;
            }
            column.removeAllViews();
            List<Object[]> items = resolved(fragment);
            for (Object[] item : items) {
                column.addView(avatarCell(getContext(), fragment, (Long) item[0], (TLObject) item[1], true),
                        new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            }
            expanded = !items.isEmpty();
            setBackground(bubbleBackground());
            applyState();
        }

        void setExpanded(boolean value) {
            if (expanded == value) return;
            expanded = value;
            rebuild();
        }

        private void applyState() {
            animate().cancel();
            if (!isAttachedToWindow() || (!expanded && getVisibility() == GONE)) {
                setVisibility(expanded ? VISIBLE : GONE);
                setAlpha(expanded ? 1f : 0f);
                setTranslationX(0f);
                if (!expanded) column.removeAllViews();
                return;
            }
            final float offset = AndroidUtilities.dp(18);
            if (getVisibility() != VISIBLE) {
                setAlpha(0f);
                setTranslationX(offset);
                setVisibility(VISIBLE);
            }
            animate().alpha(expanded ? 1f : 0f)
                    .translationX(expanded ? 0f : offset)
                    .setDuration(expanded ? 220L : 140L)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)
                    .withEndAction(() -> {
                        if (!expanded) {
                            setVisibility(GONE);
                            column.removeAllViews();
                        }
                    }).start();
        }
    }

    @SuppressLint("ViewConstructor")
    private static class StripView extends HorizontalScrollView {
        private final DialogsActivity fragment;
        private final ViewGroup root;
        private final LinearLayout row;
        boolean shown;
        private boolean hasItems;
        private boolean wasActive;
        private final Runnable refresh = this::rebuild;
        private final int[] location = new int[2];
        private final ViewTreeObserver.OnPreDrawListener preDraw = () -> {
            reposition();
            return true;
        };

        StripView(Context context, DialogsActivity fragment, ViewGroup root) {
            super(context);
            this.fragment = fragment;
            this.root = root;
            setHorizontalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            addView(row, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
            setVisibility(GONE);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            BackButtonMenuRecent.addChangeListener(refresh);
            getViewTreeObserver().addOnPreDrawListener(preDraw);
            rebuild();
        }

        @Override
        protected void onDetachedFromWindow() {
            BackButtonMenuRecent.removeChangeListener(refresh);
            getViewTreeObserver().removeOnPreDrawListener(preDraw);
            super.onDetachedFromWindow();
        }

        private void rebuild() {
            row.removeAllViews();
            if (style() != STYLE_STRIP) shown = false;
            List<Object[]> items = shown ? resolved(fragment) : new ArrayList<>();
            for (Object[] item : items) {
                row.addView(avatarCell(getContext(), fragment, (Long) item[0], (TLObject) item[1], false),
                        new LinearLayout.LayoutParams(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT));
            }
            hasItems = !items.isEmpty();
            setBackground(bubbleBackground());
            applyState();
        }

        boolean active() {
            return shown && hasItems && style() == STYLE_STRIP;
        }

        void setShown(boolean value) {
            if (shown == value) return;
            shown = value;
            rebuild();
        }

        private void applyState() {
            final boolean now = active();
            setVisibility(now ? VISIBLE : GONE);
            if (now != wasActive) {
                wasActive = now;
                relayoutLists(root);
            }
        }

        private void relayoutLists(View view) {
            if (view instanceof androidx.recyclerview.widget.RecyclerView) view.requestLayout();
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) relayoutLists(group.getChildAt(i));
            }
        }

        private void reposition() {
            if (getVisibility() != VISIBLE) return;
            final View tabs = fragment.nkGetFilterTabsView();
            root.getLocationOnScreen(location);
            final int rootY = location[1];
            final int y;
            if (tabs != null && tabs.getVisibility() == VISIBLE && tabs.getHeight() > 0) {
                tabs.getLocationOnScreen(location);
                y = location[1] - rootY + tabs.getHeight();
            } else {
                ActionBar actionBar = fragment.getActionBar();
                y = (actionBar != null ? actionBar.getBottom() : 0) + AndroidUtilities.dp(60);
            }
            if (getTranslationY() != y) {
                setTranslationY(y);
            }
        }
    }
}
